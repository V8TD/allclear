package com.v8td.allclear.ui

import android.content.Context
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.view.HapticFeedbackConstants
import android.widget.PopupMenu
import android.widget.TextView
import com.v8td.allclear.R
import com.v8td.allclear.data.WeatherData
import com.v8td.allclear.databinding.PageCityBinding
import com.v8td.allclear.util.WeatherFormat
import kotlin.math.roundToInt

/**
Мини-строка под шапкой (вынесено из CityPagerAdapter без изменения поведения).
Четыре матовые плашки; УДЕРЖАНИЕ = выбор показателя; крупное число + мелкая единица.
Порядок/состав в mini_row_slots. onChanged вызывается после смены показателя.
*/
class MiniRowBinder(
    private val context: Context,
    private val b: PageCityBinding,
    private val onChanged: () -> Unit
) {

    private val prefs = context.getSharedPreferences("allclear_settings", Context.MODE_PRIVATE)
    private val tiles = arrayOf(b.miniTile0, b.miniTile1, b.miniTile2, b.miniTile3)
    private val labels = arrayOf(b.miniLabel0, b.miniLabel1, b.miniLabel2, b.miniLabel3)
    private val values = arrayOf(b.miniValue0, b.miniValue1, b.miniValue2, b.miniValue3)

    private fun keys(): List<String> {
        val raw = prefs.getString("mini_row_slots", null)
            ?: "wind,humidity,pressure,uv"
        val parts = raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        return (parts + listOf("wind", "humidity", "pressure", "uv")).take(4)
    }

    private fun label(key: String): String = when (key) {
        "wind" -> context.getString(R.string.wind)
        "humidity" -> context.getString(R.string.humidity)
        "pressure" -> context.getString(R.string.pressure)
        "feels" -> context.getString(R.string.feels_like)
        "uv" -> context.getString(R.string.mini_uv)
        "visibility" -> context.getString(R.string.mini_visibility)
        "dew" -> context.getString(R.string.mini_dew)
        "precip" -> context.getString(R.string.mini_precip)
        else -> context.getString(R.string.wind)
    }

    fun setup() {
        val options = listOf(
            "wind", "humidity", "pressure", "uv", "visibility", "feels", "dew", "precip"
        )
        for (i in tiles.indices) {
            tiles[i].setOnLongClickListener { anchor ->
                anchor.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                val ks = keys()
                val popup = PopupMenu(context, anchor)
                for ((n, key) in options.withIndex()) {
                    popup.menu.add(0, n, n, label(key))
                }
                popup.setOnMenuItemClickListener { item ->
                    val chosen = options[item.itemId]
                    val updated = ks.toMutableList()
                    updated[i] = chosen
                    prefs.edit().putString("mini_row_slots", updated.joinToString(",")).apply()
                    onChanged()
                    true
                }
                popup.show()
                true
            }
        }
    }

    private fun bigSmall(value: String, unit: String): CharSequence {
        if (unit.isEmpty()) return value
        val sb = SpannableStringBuilder(value)
        val start = sb.length
        sb.append(' ').append(unit)
        sb.setSpan(RelativeSizeSpan(0.62f), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return sb
    }

    fun apply(data: WeatherData?) {
        val ks = keys()
        for (i in 0..3) {
            val key = ks[i]
            val label: TextView = labels[i]
            val value: TextView = values[i]
            if (data == null) {
                label.text = label(key)
                value.text = bigSmall(WeatherFormat.DASH, "")
                continue
            }
            when (key) {
                "wind" -> {
                    label.text = context.getString(R.string.wind) + " " +
                        WeatherFormat.windDirection(context, data.windDirection)
                    val s = WeatherFormat.wind(context, data.windSpeed)
                    value.text = bigSmall(s.substringBefore(' '), s.substringAfter(' ', ""))
                }
                "humidity" -> {
                    label.text = label(key)
                    val s = WeatherFormat.percent(data.humidity)
                    value.text = bigSmall(s.dropLast(1), s.takeLast(1))
                }
                "pressure" -> {
                    label.text = label(key)
                    val s = WeatherFormat.pressure(context, data.pressure)
                    value.text = bigSmall(s.substringBefore(' '), s.substringAfter(' ', ""))
                }
                "feels" -> {
                    label.text = label(key)
                    val s = WeatherFormat.temp(context, data.feelsLike)
                    value.text = bigSmall(s.dropLast(1), s.takeLast(1))
                }
                "uv" -> {
                    label.text = label(key)
                    value.text = data.uvIndex?.roundToInt()?.toString() ?: WeatherFormat.DASH
                }
                "visibility" -> {
                    label.text = label(key)
                    val s = WeatherFormat.visibility(context, data.visibility)
                    value.text = bigSmall(s.substringBefore(' '), s.substringAfter(' ', ""))
                }
                "dew" -> {
                    label.text = label(key)
                    val s = WeatherFormat.dewPoint(context, data.dewPoint)
                    value.text = bigSmall(s.substringBefore(' '), s.substringAfter(' ', ""))
                }
                "precip" -> {
                    label.text = label(key)
                    val s = WeatherFormat.percent(data.precipitationProb)
                    value.text = bigSmall(s.dropLast(1), s.takeLast(1))
                }
                else -> {
                    label.text = label("wind")
                    value.text = bigSmall(WeatherFormat.DASH, "")
                }
            }
        }
    }
}
