package com.v8td.allclear.ui

import android.content.Context
import com.v8td.allclear.R
import com.v8td.allclear.data.HourlyForecast
import com.v8td.allclear.data.WeatherData
import com.v8td.allclear.util.WeatherFormat

/**
Колонки почасовой ленты (вынесено из CityPagerAdapter без изменения поведения).
Маркеры восхода/заката: только БУДУЩИЕ, по всем суткам прогноза в 24-часовом окне;
температура в точках маркеров интерполируется между соседними часами.
*/
object HourlyColumnsBuilder {

    fun build(context: Context, data: WeatherData): List<HourlyColumn> {
        val hours = data.hourlyForecast
        if (hours.isEmpty()) return emptyList()
        val start = hours.first().time
        val end = hours.last().time
        val now = System.currentTimeMillis()
        val points = ArrayList<Triple<Long, Int, HourlyForecast?>>()
        for (h in hours) points.add(Triple(h.time, 0, h))
        val marks = ArrayList<Pair<Long, Int>>()
        if (data.sunrise in start..end && data.sunrise >= now) marks.add(data.sunrise to 1)
        if (data.sunset in start..end && data.sunset > data.sunrise && data.sunset >= now)
            marks.add(data.sunset to 2)
        for (d in data.dailyForecast) {
            if (d.sunrise > 0L && d.sunrise in start..end && d.sunrise >= now &&
                marks.none { it.first == d.sunrise }
            ) marks.add(d.sunrise to 1)
            if (d.sunset > 0L && d.sunset in start..end && d.sunset > d.sunrise &&
                d.sunset >= now && marks.none { it.first == d.sunset }
            ) marks.add(d.sunset to 2)
        }
        for ((t, m) in marks) points.add(Triple(t, m, null))
        points.sortBy { it.first }
        val result = ArrayList<HourlyColumn>(points.size)
        var lastCode = hours.first().conditionCode
        for ((idx, p) in points.withIndex()) {
            val (t, marker, h) = p
            val temp = h?.temp ?: interpolatedTemp(points, idx)
            val code = h?.conditionCode ?: lastCode
            lastCode = code
            val near = h ?: nearestHour(points, idx)
            val iconRes = if (h != null) WeatherIcons.iconFor(code, h.isDay)
            else WeatherIcons.iconFor(code, marker == 1)
            result.add(
                HourlyColumn(
                    time = if (idx == 0 && marker == 0) context.getString(R.string.now)
                    else WeatherFormat.time(t),
                    date = WeatherFormat.shortDate(t),
                    prob = near?.precipProb?.takeIf { it >= 0 },
                    temp = temp,
                    iconRes = iconRes,
                    code = code,
                    marker = marker,
                    windMs = near?.windSpeed,
                    windDir = near?.windDirection,
                    mm = near?.precipMm
                )
            )
        }
        return result
    }

    private fun nearestHour(
        points: List<Triple<Long, Int, HourlyForecast?>>,
        idx: Int
    ): HourlyForecast? {
        for (i in idx - 1 downTo 0) {
            val h = points[i].third
            if (h != null) return h
        }
        for (i in idx + 1 until points.size) {
            val h = points[i].third
            if (h != null) return h
        }
        return null
    }

    private fun interpolatedTemp(
        points: List<Triple<Long, Int, HourlyForecast?>>,
        idx: Int
    ): Double {
        val t = points[idx].first
        var before: HourlyForecast? = null
        var after: HourlyForecast? = null
        for (i in idx - 1 downTo 0) {
            val h = points[i].third
            if (h != null) { before = h; break }
        }
        for (i in idx + 1 until points.size) {
            val h = points[i].third
            if (h != null) { after = h; break }
        }
        if (before == null && after == null) return 0.0
        if (before == null) return after!!.temp
        if (after == null) return before.temp
        val span = (after.time - before.time).toDouble()
        if (span <= 0.0) return before.temp
        val k = (t - before.time) / span
        return before.temp + (after.temp - before.temp) * k
    }
}
