package com.v8td.allclear.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

/** Качество воздуха: индекс US AQI + шесть примесей. null = данных нет. */
data class AirQualityData(
    val usAqi: Int,
    val pm25: Double?,
    val pm10: Double?,
    val no2: Double?,
    val so2: Double?,
    val co: Double?,
    val o3: Double?,
    val time: Long
)

private fun JSONObject.num(key: String): Double? {
    if (isNull(key)) return null
    val v = opt(key)
    return if (v is Number) v.toDouble() else null
}

/**
Open-Meteo Air Quality (CAMS). Отдельный запрос к тому же обновлению погоды.
Любая ошибка/отказ = null (карточка с прочерками), погоду НЕ ломает.
Время: просим timeformat=unixtime (секунды UTC) — не зависит от пояса телефона;
запасной путь: текст местного времени города разбираем как UTC минус utc_offset_seconds.
time = 0 = время неизвестно (UI скрывает строку «Обновлено в…»).
*/
class AirQualityProvider {

    suspend fun getAirQuality(lat: Double, lon: Double): AirQualityData? {
        val url = "https://air-quality-api.open-meteo.com/v1/air-quality" +
            "?latitude=" + BaseWeatherProvider.roundCoord(lat) +
            "&longitude=" + BaseWeatherProvider.roundCoord(lon) +
            "&current=us_aqi,pm2_5,pm10,nitrogen_dioxide,sulphur_dioxide,carbon_monoxide,ozone" +
            "&timezone=auto&timeformat=unixtime"
        val body = withContext(Dispatchers.IO) {
            try {
                val req = Request.Builder().url(url).build()
                BaseWeatherProvider.httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) null else resp.body?.string()
                }
            } catch (e: Exception) {
                null
            }
        } ?: return null
        return try {
            val root = JSONObject(body)
            val cur = root.optJSONObject("current") ?: return null
            val aqi = cur.num("us_aqi") ?: return null
            val offsetSec = root.optInt("utc_offset_seconds", 0)
            AirQualityData(
                usAqi = aqi.roundToInt(),
                pm25 = cur.num("pm2_5"),
                pm10 = cur.num("pm10"),
                no2 = cur.num("nitrogen_dioxide"),
                so2 = cur.num("sulphur_dioxide"),
                co = cur.num("carbon_monoxide"),
                o3 = cur.num("ozone"),
                time = parseTime(cur.opt("time"), offsetSec)
            )
        } catch (e: Exception) {
            null
        }
    }

    /** Число = секунды UTC (unixtime). Текст = местное время города → UTC минус смещение. */
    private fun parseTime(v: Any?, offsetSec: Int): Long {
        if (v is Number) return v.toLong() * 1000L
        val s = v?.toString().orEmpty()
        if (s.isBlank()) return 0L
        return try {
            val clean = s.substringBefore('.')
            val pattern = if (clean.length > 16) "yyyy-MM-dd'T'HH:mm:ss" else "yyyy-MM-dd'T'HH:mm"
            val sdf = SimpleDateFormat(pattern, Locale.US)
            sdf.timeZone = TimeZone.getTimeZone("UTC")
            (sdf.parse(clean)?.time ?: 0L) - offsetSec * 1000L
        } catch (e: Exception) {
            0L
        }
    }
}
