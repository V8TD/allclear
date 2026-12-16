package com.v8td.allclear.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Кэш погоды; БЛОК C: ветер/мм; ПЛИТКИ +5: пояс/высота; СУТКИ+: восход/закат по дням.
 * AQI сохраняется вместе с погодой (карточка не пустеет при возврате из кэша).
 * ГРАДАЦИИ: wmoCode текущей погоды + по часам/дням (опционально, старый кэш = null).
 * ФИКС: фильтр очистки clearProvider теперь с подчёркиванием после «cache».
 * Версия схемы: старые файлы без версии инвалидируются, а не ломают чтение.
 */
class WeatherCache(private val context: Context) {

    companion object {
        private const val CACHE_DIR = "weather_cache"
        private const val KEY_TIMESTAMP = "_cache_timestamp"
        private const val KEY_DATA = "_cache_data"
        private const val KEY_SCHEMA = "_schema_version"
        private const val SCHEMA_VERSION = 2
        const val MAX_CACHE_AGE_MS = 30 * 60 * 1000L
        const val STALE_CACHE_AGE_MS = 6 * 60 * 60 * 1000L
    }

    private fun cacheDir(): File =
        File(context.filesDir, CACHE_DIR).apply { if (!exists()) mkdirs() }

    private fun cacheFile(providerName: String, lat: Double, lon: Double): File {
        val la = BaseWeatherProvider.roundCoord(lat).toString().replace(".", "_").replace("-", "m")
        val lo = BaseWeatherProvider.roundCoord(lon).toString().replace(".", "_").replace("-", "m")
        val safeProvider = providerName.replace(Regex("[^A-Za-z0-9_]"), "")
        return File(cacheDir(), "cache_${safeProvider}_${la}_${lo}.json")
    }

    suspend fun save(providerName: String, lat: Double, lon: Double, data: WeatherData) {
        withContext(Dispatchers.IO) {
            try {
                val wrapper = JSONObject().apply {
                    put(KEY_TIMESTAMP, System.currentTimeMillis())
                    put(KEY_SCHEMA, SCHEMA_VERSION)
                    put(KEY_DATA, toJson(data))
                }
                cacheFile(providerName, lat, lon).writeText(wrapper.toString())
            } catch (e: Exception) { }
        }
    }

    suspend fun load(
        providerName: String,
        lat: Double,
        lon: Double,
        maxAgeMs: Long = MAX_CACHE_AGE_MS
    ): WeatherData? {
        return withContext(Dispatchers.IO) {
            try {
                val file = cacheFile(providerName, lat, lon)
                if (!file.exists()) return@withContext null
                val wrapper = JSONObject(file.readText())
                if (wrapper.optInt(KEY_SCHEMA, 1) != SCHEMA_VERSION) return@withContext null
                val age = System.currentTimeMillis() - wrapper.getLong(KEY_TIMESTAMP)
                if (age > maxAgeMs || age < 0) return@withContext null
                fromJson(wrapper.getJSONObject(KEY_DATA))
            } catch (e: Exception) {
                null
            }
        }
    }

    suspend fun ageMs(providerName: String, lat: Double, lon: Double): Long? {
        return withContext(Dispatchers.IO) {
            try {
                val file = cacheFile(providerName, lat, lon)
                if (!file.exists()) return@withContext null
                System.currentTimeMillis() - JSONObject(file.readText()).getLong(KEY_TIMESTAMP)
            } catch (e: Exception) {
                null
            }
        }
    }

    suspend fun clearAll() {
        withContext(Dispatchers.IO) {
            try { cacheDir().deleteRecursively() } catch (e: Exception) { }
        }
    }

    suspend fun clearProvider(providerName: String) {
        withContext(Dispatchers.IO) {
            try {
                val safe = providerName.replace(Regex("[^A-Za-z0-9_]"), "")
                cacheDir().listFiles()
                    ?.filter { it.name.startsWith("cache_${safe}_") }
                    ?.forEach { it.delete() }
            } catch (e: Exception) { }
        }
    }

    private fun toJson(d: WeatherData): JSONObject = JSONObject().apply {
        put("temperature", d.temperature)
        put("feelsLike", d.feelsLike)
        put("conditionCode", d.conditionCode)
        put("description", d.description)
        put("humidity", d.humidity)
        put("windSpeed", d.windSpeed)
        put("windGust", d.windGust ?: JSONObject.NULL)
        put("windDirection", d.windDirection)
        put("pressure", d.pressure)
        put("visibility", d.visibility ?: JSONObject.NULL)
        put("uvIndex", d.uvIndex ?: JSONObject.NULL)
        put("precipitationProb", d.precipitationProb ?: JSONObject.NULL)
        put("dewPoint", d.dewPoint ?: JSONObject.NULL)
        put("sunrise", d.sunrise)
        put("sunset", d.sunset)
        put("observationTime", d.observationTime)
        put("utcOffsetSeconds", d.utcOffsetSeconds ?: JSONObject.NULL)
        put("elevationMeters", d.elevationMeters ?: JSONObject.NULL)
        put("wmoCode", d.wmoCode ?: JSONObject.NULL)
        put("airQuality", d.airQuality?.let { a ->
            JSONObject().apply {
                put("usAqi", a.usAqi)
                put("pm25", a.pm25 ?: JSONObject.NULL)
                put("pm10", a.pm10 ?: JSONObject.NULL)
                put("no2", a.no2 ?: JSONObject.NULL)
                put("so2", a.so2 ?: JSONObject.NULL)
                put("co", a.co ?: JSONObject.NULL)
                put("o3", a.o3 ?: JSONObject.NULL)
                put("time", a.time)
            }
        } ?: JSONObject.NULL)
        put("dailyForecast", JSONArray().apply {
            d.dailyForecast.forEach { f ->
                put(JSONObject().apply {
                    put("date", f.date)
                    put("tempMin", f.tempMin)
                    put("tempMax", f.tempMax)
                    put("conditionCode", f.conditionCode)
                    put("precipProb", f.precipProb)
                    put("windSpeed", f.windSpeed ?: JSONObject.NULL)
                    put("windDirection", f.windDirection ?: JSONObject.NULL)
                    put("precipMm", f.precipMm ?: JSONObject.NULL)
                    put("sunrise", f.sunrise)
                    put("sunset", f.sunset)
                    put("wmoCode", f.wmoCode ?: JSONObject.NULL)
                })
            }
        })
        put("hourlyForecast", JSONArray().apply {
            d.hourlyForecast.forEach { f ->
                put(JSONObject().apply {
                    put("time", f.time)
                    put("temp", f.temp)
                    put("conditionCode", f.conditionCode)
                    put("precipProb", f.precipProb)
                    put("isDay", f.isDay)
                    put("windSpeed", f.windSpeed ?: JSONObject.NULL)
                    put("windDirection", f.windDirection ?: JSONObject.NULL)
                    put("precipMm", f.precipMm ?: JSONObject.NULL)
                    put("wmoCode", f.wmoCode ?: JSONObject.NULL)
                })
            }
        })
    }

    private fun fromJson(j: JSONObject): WeatherData {
        val daily = mutableListOf<DailyForecast>()
        j.optJSONArray("dailyForecast")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                daily.add(
                    DailyForecast(
                        date = o.getLong("date"),
                        tempMin = o.getDouble("tempMin"),
                        tempMax = o.getDouble("tempMax"),
                        conditionCode = o.getInt("conditionCode"),
                        precipProb = o.optInt("precipProb", -1),
                        windSpeed = nullableDouble(o, "windSpeed"),
                        windDirection = nullableInt(o, "windDirection"),
                        precipMm = nullableDouble(o, "precipMm"),
                        sunrise = o.optLong("sunrise", 0L),
                        sunset = o.optLong("sunset", 0L),
                        wmoCode = nullableInt(o, "wmoCode")
                    )
                )
            }
        }
        val hourly = mutableListOf<HourlyForecast>()
        j.optJSONArray("hourlyForecast")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                hourly.add(
                    HourlyForecast(
                        time = o.getLong("time"),
                        temp = o.getDouble("temp"),
                        conditionCode = o.getInt("conditionCode"),
                        precipProb = o.optInt("precipProb", -1),
                        isDay = o.optBoolean("isDay", true),
                        windSpeed = nullableDouble(o, "windSpeed"),
                        windDirection = nullableInt(o, "windDirection"),
                        precipMm = nullableDouble(o, "precipMm"),
                        wmoCode = nullableInt(o, "wmoCode")
                    )
                )
            }
        }
        val airQuality = j.optJSONObject("airQuality")?.let { a ->
            AirQualityData(
                usAqi = a.getInt("usAqi"),
                pm25 = nullableDouble(a, "pm25"),
                pm10 = nullableDouble(a, "pm10"),
                no2 = nullableDouble(a, "no2"),
                so2 = nullableDouble(a, "so2"),
                co = nullableDouble(a, "co"),
                o3 = nullableDouble(a, "o3"),
                time = a.optLong("time", 0L)
            )
        }
        return WeatherData(
            temperature = j.getDouble("temperature"),
            feelsLike = j.getDouble("feelsLike"),
            conditionCode = j.getInt("conditionCode"),
            description = j.getString("description"),
            humidity = j.getInt("humidity"),
            windSpeed = j.getDouble("windSpeed"),
            windGust = nullableDouble(j, "windGust"),
            windDirection = j.getInt("windDirection"),
            pressure = j.getDouble("pressure"),
            visibility = nullableDouble(j, "visibility"),
            uvIndex = nullableDouble(j, "uvIndex"),
            precipitationProb = j.optInt("precipitationProb", -1).let { if (it < 0) null else it },
            dewPoint = nullableDouble(j, "dewPoint"),
            sunrise = j.getLong("sunrise"),
            sunset = j.getLong("sunset"),
            observationTime = j.optLong("observationTime", 0L),
            dailyForecast = daily,
            hourlyForecast = hourly,
            utcOffsetSeconds = nullableIntRaw(j, "utcOffsetSeconds"),
            elevationMeters = nullableDouble(j, "elevationMeters"),
            airQuality = airQuality,
            wmoCode = nullableInt(j, "wmoCode")
        )
    }

    private fun nullableDouble(j: JSONObject, key: String): Double? {
        if (!j.has(key) || j.isNull(key)) return null
        val v = j.optDouble(key, Double.NaN)
        return if (v.isNaN()) null else v
    }

    private fun nullableInt(j: JSONObject, key: String): Int? {
        if (!j.has(key) || j.isNull(key)) return null
        return j.optInt(key, -1).let { if (it < 0) null else it }
    }

    /** Как nullableInt, но БЕЗ отсечения минусов: часовые пояса бывают отрицательные (UTC-5). */
    private fun nullableIntRaw(j: JSONObject, key: String): Int? {
        if (!j.has(key) || j.isNull(key)) return null
        return j.optInt(key, 0)
    }
}
