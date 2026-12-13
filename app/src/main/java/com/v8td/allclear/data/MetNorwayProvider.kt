package com.v8td.allclear.data

import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
MET Norway (complete). UA обязателен; координаты ≤4 знаков; в фоне запрещён.
БЛОК C: ветер/направление из instant.details, мм из precipitation_amount;
дневные агрегируются (макс ветра, направление при максимуме, сумма мм).
Комплект 3:
- вероятности осадков провайдер НЕ даёт → -1 / null (прочерк), не выдумываем 100/0;
- UV clear_sky — теоретический при ясном небе, не текущий → null;
- день/ночь: суффикс символа, иначе оценка по времени и долготе;
- сутки группируются по МЕСТНОМУ дню города (пояс приблизительно по долготе),
  чтобы «Сегодня» начиналось в 00:00, а не в UTC-полуночь.
*/
class MetNorwayProvider : BaseWeatherProvider() {

    override val name: String = "MET Norway"

    companion object {
        const val USER_AGENT = "AllClear/1.0 github.com/V8TD/allclear"
        private const val BASE_URL =
            "https://api.met.no/weatherapi/locationforecast/2.0/complete"
        private const val MAX_DAILY_DAYS = 10
    }

    override suspend fun getWeather(lat: Double, lon: Double): WeatherData? {
        val url = "$BASE_URL?lat=${roundCoord(lat)}&lon=${roundCoord(lon)}"
        val json = fetchJson(url, mapOf("User-Agent" to USER_AGENT)) ?: return null
        return try {
            parseResponse(json, lon)
        } catch (e: Exception) {
            null
        }
    }

    private fun parseResponse(json: JSONObject, lon: Double): WeatherData? {
        val properties = json.getJSONObject("properties")
        val timeseries = properties.getJSONArray("timeseries")
        if (timeseries.length() == 0) return null
        val currentEntry = timeseries.getJSONObject(0)
        val currentData = currentEntry.getJSONObject("data")
        val details = currentData.getJSONObject("instant").getJSONObject("details")
        val temperature = details.getDouble("air_temperature")
        val feelsLike = details.optDouble("apparent_air_temperature", temperature)
        val humidity = details.optDouble("relative_humidity", 0.0).toInt()
        val windSpeed = details.optDouble("wind_speed", 0.0)
        val windDirection = details.optDouble("wind_from_direction", 0.0).toInt()
        val pressure = details.optDouble("air_pressure_at_sea_level", 0.0)
        val dewPoint = details.optDoubleOrNull("dew_point_temperature")
        val windGust = details.optDoubleOrNull("wind_speed_of_gust")
        val next1h = currentData.optJSONObject("next_1_hours")
        val symbolCode = next1h?.optJSONObject("summary")?.optString("symbol_code", "") ?: ""
        val precipAmount = next1h?.optJSONObject("details")
            ?.optDouble("precipitation_amount", -1.0) ?: -1.0
        val effectiveSymbol = symbolCode.ifEmpty {
            currentData.optJSONObject("next_6_hours")
                ?.optJSONObject("summary")?.optString("symbol_code", "") ?: ""
        }
        val currentTime = parseUtcTime(currentEntry.getString("time"))
        // Приблизительный местный пояс города: 15 градусов долготы = 1 час.
        val offsetMs = Math.round(lon / 15.0) * 3_600_000L
        val hourlyList = mutableListOf<HourlyForecast>()
        for (i in 0 until timeseries.length()) {
            if (hourlyList.size >= 24) break
            val entry = timeseries.getJSONObject(i)
            val data = entry.getJSONObject("data")
            val d = data.getJSONObject("instant").getJSONObject("details")
            val n1 = data.optJSONObject("next_1_hours")
            val sym = n1?.optJSONObject("summary")?.optString("symbol_code", "")
                ?: data.optJSONObject("next_6_hours")
                    ?.optJSONObject("summary")?.optString("symbol_code", "") ?: ""
            val amount = n1?.optJSONObject("details")
                ?.optDouble("precipitation_amount", -1.0) ?: -1.0
            val time = parseUtcTime(entry.getString("time"))
            hourlyList.add(
                HourlyForecast(
                    time = time,
                    temp = d.getDouble("air_temperature"),
                    conditionCode = metSymbolToYahoo(sym),
                    // Вероятности осадков MET Norway не отдаёт: прочерк, а не 100/0.
                    precipProb = -1,
                    isDay = isDayAt(time, lon, sym),
                    windSpeed = d.optDoubleOrNull("wind_speed"),
                    windDirection = d.optDouble("wind_from_direction", Double.NaN).let {
                        if (it.isNaN()) null else it.toInt()
                    },
                    precipMm = if (amount >= 0.0) amount else null
                )
            )
        }
        data class DayAgg(
            var min: Double = Double.MAX_VALUE,
            var max: Double = -Double.MAX_VALUE,
            val codes: MutableList<Int> = mutableListOf(),
            var windMax: Double = -1.0,
            var windDirAtMax: Int? = null,
            var mmSum: Double = 0.0,
            var mmHad: Boolean = false
        )
        val dayMap = linkedMapOf<String, DayAgg>()
        for (i in 0 until timeseries.length()) {
            val entry = timeseries.getJSONObject(i)
            val timeMs = parseUtcTime(entry.getString("time"))
            // Ключ суток — МЕСТНАЯ дата города, а не UTC.
            val dateStr = utcDateStr(timeMs + offsetMs)
            val agg = dayMap.getOrPut(dateStr) { DayAgg() }
            val data = entry.getJSONObject("data")
            val inst = data.getJSONObject("instant").getJSONObject("details")
            val temp = inst.getDouble("air_temperature")
            agg.min = minOf(agg.min, temp)
            agg.max = maxOf(agg.max, temp)
            val ws = inst.optDouble("wind_speed", Double.NaN)
            if (!ws.isNaN() && ws > agg.windMax) {
                agg.windMax = ws
                agg.windDirAtMax = inst.optDouble("wind_from_direction", Double.NaN).let {
                    if (it.isNaN()) null else it.toInt()
                }
            }
            val n1 = data.optJSONObject("next_1_hours")
            val amount = n1?.optJSONObject("details")
                ?.optDouble("precipitation_amount", -1.0) ?: -1.0
            if (amount >= 0.0) { agg.mmSum += amount; agg.mmHad = true }
            val n6 = data.optJSONObject("next_6_hours")
            val n6details = n6?.optJSONObject("details")
            if (n6details != null) {
                val bMin = n6details.optDouble("air_temperature_min", Double.NaN)
                val bMax = n6details.optDouble("air_temperature_max", Double.NaN)
                if (!bMin.isNaN()) agg.min = minOf(agg.min, bMin)
                if (!bMax.isNaN()) agg.max = maxOf(agg.max, bMax)
            }
            val sym = n6?.optJSONObject("summary")?.optString("symbol_code", "")
                ?: n1?.optJSONObject("summary")?.optString("symbol_code", "") ?: ""
            if (sym.isNotEmpty()) agg.codes.add(metSymbolToYahoo(sym))
        }
        val dailyList = dayMap.entries.take(MAX_DAILY_DAYS).mapNotNull { (dateStr, agg) ->
            if (agg.min == Double.MAX_VALUE) return@mapNotNull null
            val dominant = agg.codes.groupingBy { it }.eachCount()
                .maxByOrNull { it.value }?.key ?: 3200
            DailyForecast(
                // Местная полночь города: UTC-полночь местной даты минус смещение.
                date = parseUtcDate(dateStr) - offsetMs,
                tempMin = agg.min,
                tempMax = agg.max,
                conditionCode = dominant,
                precipProb = -1,
                windSpeed = if (agg.windMax >= 0.0) agg.windMax else null,
                windDirection = agg.windDirAtMax,
                precipMm = if (agg.mmHad) agg.mmSum else null
            )
        }
        return WeatherData(
            temperature = temperature,
            feelsLike = feelsLike,
            conditionCode = metSymbolToYahoo(effectiveSymbol),
            description = metSymbolToDescription(effectiveSymbol),
            humidity = humidity,
            windSpeed = windSpeed,
            windGust = windGust,
            windDirection = windDirection,
            pressure = pressure,
            visibility = null,
            // clear_sky UV — не текущий: не показываем.
            uvIndex = null,
            // Вероятности нет; количество осадков (мм) остаётся в лентах.
            precipitationProb = null,
            dewPoint = dewPoint,
            sunrise = 0L,
            sunset = 0L,
            observationTime = currentTime,
            dailyForecast = dailyList,
            hourlyForecast = hourlyList
        )
    }

    /**
    День/ночь для иконки. Суффикс символа главнее; если его нет
    (пусто или «cloudy» без суффикса) — грубая оценка по солнечному часу:
    UTC-час + долгота/15, день = 6..18.
    */
    private fun isDayAt(timeMs: Long, lon: Double, symbol: String): Boolean {
        if (symbol.contains("_day")) return true
        if (symbol.contains("_night")) return false
        val utcHour = (timeMs / 3_600_000L) % 24
        val solar = ((utcHour + lon / 15.0) % 24.0 + 24.0) % 24.0
        return solar >= 6.0 && solar < 18.0
    }

    private fun utcDateStr(timeMs: Long): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("UTC")
        return sdf.format(Date(timeMs))
    }

    private fun metSymbolToYahoo(symbol: String): Int {
        if (symbol.isEmpty()) return 3200
        val isNight = symbol.contains("_night")
        val base = symbol.substringBefore("_")
        return when (base) {
            "clearsky" -> if (isNight) 31 else 32
            "fair" -> if (isNight) 33 else 34
            "partlycloudy" -> if (isNight) 29 else 30
            "cloudy" -> 26
            "fog" -> 20
            "lightrainshowers", "rainshowers", "heavyrainshowers" -> 11
            "lightrain", "rain", "heavyrain" -> 12
            "lightrainandthunder", "rainandthunder", "heavyrainandthunder",
            "lightrainshowersandthunder", "rainshowersandthunder",
            "heavyrainshowersandthunder" -> 4
            "lightsleet", "sleet", "heavysleet" -> 18
            "lightsleetshowers", "sleetshowers", "heavysleetshowers" -> 6
            "lightsleetandthunder", "sleetandthunder", "heavysleetandthunder",
            "lightsleetshowersandthunder", "sleetshowersandthunder",
            "heavysleetshowersandthunder" -> 4
            "lightsnow", "snow", "heavysnow" -> 16
            "lightsnowshowers", "snowshowers", "heavysnowshowers" -> 14
            "lightsnowandthunder", "snowandthunder", "heavysnowandthunder",
            "lightsnowshowersandthunder", "snowshowersandthunder",
            "heavysnowshowersandthunder" -> 4
            else -> 3200
        }
    }

    private fun metSymbolToDescription(symbol: String): String {
        if (symbol.isEmpty()) return "Нет данных"
        return when (symbol.substringBefore("_")) {
            "clearsky" -> "Ясно"
            "fair" -> "Малооблачно"
            "partlycloudy" -> "Переменная облачность"
            "cloudy" -> "Пасмурно"
            "fog" -> "Туман"
            "lightrainshowers" -> "Небольшой ливень"
            "rainshowers" -> "Ливень"
            "heavyrainshowers" -> "Сильный ливень"
            "lightrain" -> "Небольшой дождь"
            "rain" -> "Дождь"
            "heavyrain" -> "Сильный дождь"
            "lightsleet", "sleet", "heavysleet",
            "lightsleetshowers", "sleetshowers", "heavysleetshowers" -> "Мокрый снег"
            "lightsnow" -> "Небольшой снег"
            "snow" -> "Снег"
            "heavysnow" -> "Сильный снег"
            "lightsnowshowers", "snowshowers", "heavysnowshowers" -> "Снегопад"
            else -> if (symbol.contains("thunder")) "Гроза" else "Нет данных"
        }
    }

    private fun parseUtcTime(iso: String): Long {
        return try {
            val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
            sdf.timeZone = TimeZone.getTimeZone("UTC")
            sdf.parse(iso)?.time ?: 0L
        } catch (e: Exception) {
            0L
        }
    }

    private fun parseUtcDate(date: String): Long {
        return try {
            val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            sdf.timeZone = TimeZone.getTimeZone("UTC")
            sdf.parse(date)?.time ?: 0L
        } catch (e: Exception) {
            0L
        }
    }
}
