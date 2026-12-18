package com.v8td.allclear.util

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import androidx.core.content.ContextCompat
import com.v8td.allclear.data.BaseWeatherProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Request
import org.json.JSONObject
import kotlin.coroutines.resume

/**
 * Геолокация без Google Play Services (системный LocationManager).
 * Обратное геокодирование — Nominatim (OSM), лимит 1 запрос/сек, User-Agent обязателен.
 * Координаты СОХРАНЯЮТСЯ в AppSettings — фоновый воркер их видит.
 * Сначала свежая последняя локация (мгновенно, без включения GPS),
 * только если её нет/старая — одиночный запрос обновления.
 * Координаты округляются до 4 знаков.
 * Лимит Nominatim соблюдается через Mutex + delay: поток пула IO не блокируется.
 */
class LocationHelper(private val context: Context) {

    companion object {
        private const val NOMINATIM_URL = "https://nominatim.openstreetmap.org/reverse"
        private const val USER_AGENT = "AllClear/1.0 (github.com/V8TD/allclear)"
        private const val LOCATION_TIMEOUT_MS = 12_000L
        private const val LAST_KNOWN_FRESH_MS = 10 * 60 * 1000L

        // Nominatim: не чаще 1 запроса в секунду на всё приложение
        @Volatile private var lastGeocodeRequestAt = 0L
        private val geocodeMutex = Mutex()
    }

    private val settings = AppSettings(context)

    fun hasPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.ACCESS_COARSE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * Получить координаты и сохранить их в настройки.
     * Порядок: свежая последняя локация → одиночный запрос → любая последняя локация.
     */
    suspend fun obtainAndSaveLocation(): Pair<Double, Double>? {
        val loc = getCurrentLocation() ?: getLastKnownLocation() ?: run {
            val la = settings.getLastLat()
            val lo = settings.getLastLon()
            if (la != null && lo != null) Pair(la, lo) else null
        }
        if (loc != null) {
            val lat = BaseWeatherProvider.roundCoord(loc.first)
            val lon = BaseWeatherProvider.roundCoord(loc.second)
            settings.saveLocation(lat, lon, null)
            return Pair(lat, lon)
        }
        return null
    }

    /** Одиночное определение координат. null при отсутствии разрешений/таймауте. */
    @SuppressLint("MissingPermission")
    suspend fun getCurrentLocation(): Pair<Double, Double>? {
        if (!hasPermission()) return null

        // 1. Свежая последняя локация — бесплатно и мгновенно
        getLastKnownLocation()?.let { last ->
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            val fresh = bestLastKnown(lm)
            if (fresh != null &&
                System.currentTimeMillis() - fresh.time < LAST_KNOWN_FRESH_MS
            ) {
                return last
            }
        }

        // 2. Одиночный запрос обновления
        return withContext(Dispatchers.Main) {
            withTimeoutOrNull(LOCATION_TIMEOUT_MS) {
                suspendCancellableCoroutine { cont ->
                    val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
                    val provider = when {
                        lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) ->
                            LocationManager.NETWORK_PROVIDER // сеть быстрее и дешевле GPS
                        lm.isProviderEnabled(LocationManager.GPS_PROVIDER) ->
                            LocationManager.GPS_PROVIDER
                        else -> null
                    }
                    if (provider == null) {
                        cont.resume(null)
                        return@suspendCancellableCoroutine
                    }
                    val listener = object : LocationListener {
                        override fun onLocationChanged(location: Location) {
                            lm.removeUpdates(this)
                            if (!cont.isCompleted) {
                                cont.resume(Pair(location.latitude, location.longitude))
                            }
                        }
                        override fun onProviderDisabled(provider: String) {
                            lm.removeUpdates(this)
                            if (!cont.isCompleted) cont.resume(null)
                        }
                        override fun onProviderEnabled(provider: String) {}
                        @Deprecated("Deprecated in Java")
                        override fun onStatusChanged(p: String?, s: Int, e: Bundle?) {}
                    }
                    try {
                        lm.requestSingleUpdate(provider, listener, Looper.getMainLooper())
                        cont.invokeOnCancellation { lm.removeUpdates(listener) }
                    } catch (e: Exception) {
                        if (!cont.isCompleted) cont.resume(null)
                    }
                }
            }
        }
    }

    /** Последняя известная локация (без запроса к датчикам). */
    @SuppressLint("MissingPermission")
    fun getLastKnownLocation(): Pair<Double, Double>? {
        if (!hasPermission()) return null
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val loc = bestLastKnown(lm) ?: return null
        return Pair(loc.latitude, loc.longitude)
    }

    @SuppressLint("MissingPermission")
    private fun bestLastKnown(lm: LocationManager): Location? {
        var best: Location? = null
        for (provider in listOf(
            LocationManager.NETWORK_PROVIDER,
            LocationManager.GPS_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        )) {
            try {
                val loc = lm.getLastKnownLocation(provider) ?: continue
                if (best == null || loc.time > best.time) best = loc
            } catch (e: Exception) {
                continue
            }
        }
        return best
    }

    /**
     * Название города по координатам (Nominatim) с выбранной подробностью.
     * Определение по ТОЧКЕ GPS (контуры OSM), не по почтовому адресу.
     * zoom под уровень: область=10, район города=12, микрорайон=14.
     * Если выбранного уровня в ответе нет — берём более крупный
     * (микрорайон → район → область), если нет ничего — просто город.
     * Результат («Город» или «Город, Подробность») сохраняется в настройки.
     * @param showDistrict оставлен для совместимости вызовов; тумблер — этап 7.
     * @param detail уровень подробности (AppSettings.DETAIL_*), по умолчанию из настроек.
     */
    suspend fun reverseGeocode(
        lat: Double,
        lon: Double,
        showDistrict: Boolean = settings.showDistrict,
        detail: Int = settings.addressDetail
    ): String? = withContext(Dispatchers.IO) {
        // Соблюдаем лимит 1 запрос/сек, не блокируя поток пула
        geocodeMutex.withLock {
            val wait = 1100L - (System.currentTimeMillis() - lastGeocodeRequestAt)
            if (wait > 0) delay(wait)
            lastGeocodeRequestAt = System.currentTimeMillis()
        }
        try {
            val zoom = when (detail) {
                AppSettings.DETAIL_DISTRICT -> 12
                AppSettings.DETAIL_NEIGHBOURHOOD -> 14
                else -> 10
            }
            val url = "$NOMINATIM_URL?format=json&lat=$lat&lon=$lon" +
                "&zoom=$zoom&accept-language=ru,en"
            val request = Request.Builder()
                .url(url)
                .addHeader("User-Agent", USER_AGENT)
                .build()
            val body = BaseWeatherProvider.httpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                resp.body?.string()
            } ?: return@withContext null

            val address = JSONObject(body).optJSONObject("address")
                ?: return@withContext null
            val city = listOf("city", "town", "village", "hamlet", "municipality")
                .firstNotNullOfOrNull { key ->
                    address.optString(key).takeIf { it.isNotEmpty() }
                } ?: return@withContext null
            // Все уровни берём из одного ответа — лишних запросов нет.
            val district = listOf("city_district", "borough")
                .firstNotNullOfOrNull { key ->
                    address.optString(key).takeIf { it.isNotEmpty() }
                }
            val micro = listOf("suburb", "neighbourhood")
                .firstNotNullOfOrNull { key ->
                    address.optString(key).takeIf { it.isNotEmpty() }
                }
            val region = address.optString("state").takeIf { it.isNotEmpty() }
            val suffix = when (detail) {
                AppSettings.DETAIL_NONE -> null
                AppSettings.DETAIL_REGION -> region
                AppSettings.DETAIL_DISTRICT -> district ?: region
                else -> micro ?: district ?: region
            }?.takeIf { it != city }
            val result = if (suffix != null) "$city, $suffix" else city
            settings.lastCity = result
            result
        } catch (e: Exception) {
            null
        }
    }
}
