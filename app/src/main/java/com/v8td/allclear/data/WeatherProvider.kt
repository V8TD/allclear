package com.v8td.allclear.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit

interface WeatherProvider {
    val name: String
    suspend fun getWeather(lat: Double, lon: Double): WeatherData?
}

data class WeatherData(
    val temperature: Double,
    val feelsLike: Double,
    val conditionCode: Int,
    val description: String,
    val humidity: Int,
    val windSpeed: Double,
    val windGust: Double?,
    val windDirection: Int,
    val pressure: Double,
    val visibility: Double?,
    val uvIndex: Double?,
    val precipitationProb: Int?,
    val dewPoint: Double?,
    val sunrise: Long,
    val sunset: Long,
    val observationTime: Long,
    val dailyForecast: List<DailyForecast>,
    val hourlyForecast: List<HourlyForecast>
)

/** БЛОК C: ветер/направление/мм — nullable с default (старый кэш читается). */
data class DailyForecast(
    val date: Long,
    val tempMin: Double,
    val tempMax: Double,
    val conditionCode: Int,
    val precipProb: Int,
    val windSpeed: Double? = null,
    val windDirection: Int? = null,
    val precipMm: Double? = null
)

data class HourlyForecast(
    val time: Long,
    val temp: Double,
    val conditionCode: Int,
    val precipProb: Int,
    val isDay: Boolean,
    val windSpeed: Double? = null,
    val windDirection: Int? = null,
    val precipMm: Double? = null
)

abstract class BaseWeatherProvider : WeatherProvider {

    companion object {
        val httpClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .callTimeout(30, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .build()
        }

        fun roundCoord(value: Double): Double {
            return String.format(Locale.US, "%.4f", value).toDouble()
        }
    }

    protected suspend fun fetchJson(
        url: String,
        headers: Map<String, String> = emptyMap()
    ): JSONObject? {
        val body = fetchBody(url, headers) ?: return null
        return try { JSONObject(body) } catch (e: Exception) { null }
    }

    protected suspend fun fetchJsonArray(
        url: String,
        headers: Map<String, String> = emptyMap()
    ): JSONArray? {
        val body = fetchBody(url, headers) ?: return null
        return try { JSONArray(body) } catch (e: Exception) { null }
    }

    private suspend fun fetchBody(
        url: String,
        headers: Map<String, String>
    ): String? {
        return withContext(Dispatchers.IO) {
            try {
                val builder = Request.Builder().url(url)
                headers.forEach { (k, v) -> builder.addHeader(k, v) }
                httpClient.newCall(builder.build()).execute().use { response ->
                    if (!response.isSuccessful) return@withContext null
                    response.body?.string()?.takeIf { it.isNotBlank() }
                }
            } catch (e: Exception) {
                null
            }
        }
    }

    protected fun JSONObject.optDoubleOrNull(key: String): Double? {
        if (isNull(key)) return null
        val v = opt(key)
        return when (v) {
            is Number -> v.toDouble()
            is String -> v.replace("+", "").trim().toDoubleOrNull()
            else -> null
        }
    }
}package com.v8td.allclear.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit

interface WeatherProvider {
    val name: String
    suspend fun getWeather(lat: Double, lon: Double): WeatherData?
}

data class WeatherData(
    val temperature: Double,
    val feelsLike: Double,
    val conditionCode: Int,
    val description: String,
    val humidity: Int,
    val windSpeed: Double,
    val windGust: Double?,
    val windDirection: Int,
    val pressure: Double,
    val visibility: Double?,
    val uvIndex: Double?,
    val precipitationProb: Int?,
    val dewPoint: Double?,
    val sunrise: Long,
    val sunset: Long,
    val observationTime: Long,
    val dailyForecast: List<DailyForecast>,
    val hourlyForecast: List<HourlyForecast>
)

/** БЛОК C: ветер/направление/мм — nullable с default (старый кэш читается). */
data class DailyForecast(
    val date: Long,
    val tempMin: Double,
    val tempMax: Double,
    val conditionCode: Int,
    val precipProb: Int,
    val windSpeed: Double? = null,
    val windDirection: Int? = null,
    val precipMm: Double? = null
)

data class HourlyForecast(
    val time: Long,
    val temp: Double,
    val conditionCode: Int,
    val precipProb: Int,
    val isDay: Boolean,
    val windSpeed: Double? = null,
    val windDirection: Int? = null,
    val precipMm: Double? = null
)

abstract class BaseWeatherProvider : WeatherProvider {

    companion object {
        val httpClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .callTimeout(30, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .build()
        }

        fun roundCoord(value: Double): Double {
            return String.format(Locale.US, "%.4f", value).toDouble()
        }
    }

    protected suspend fun fetchJson(
        url: String,
        headers: Map<String, String> = emptyMap()
    ): JSONObject? {
        val body = fetchBody(url, headers) ?: return null
        return try { JSONObject(body) } catch (e: Exception) { null }
    }

    protected suspend fun fetchJsonArray(
        url: String,
        headers: Map<String, String> = emptyMap()
    ): JSONArray? {
        val body = fetchBody(url, headers) ?: return null
        return try { JSONArray(body) } catch (e: Exception) { null }
    }

    private suspend fun fetchBody(
        url: String,
        headers: Map<String, String>
    ): String? {
        return withContext(Dispatchers.IO) {
            try {
                val builder = Request.Builder().url(url)
                headers.forEach { (k, v) -> builder.addHeader(k, v) }
                httpClient.newCall(builder.build()).execute().use { response ->
                    if (!response.isSuccessful) return@withContext null
                    response.body?.string()?.takeIf { it.isNotBlank() }
                }
            } catch (e: Exception) {
                null
            }
        }
    }

    protected fun JSONObject.optDoubleOrNull(key: String): Double? {
        if (isNull(key)) return null
        val v = opt(key)
        return when (v) {
            is Number -> v.toDouble()
            is String -> v.replace("+", "").trim().toDoubleOrNull()
            else -> null
        }
    }
}
