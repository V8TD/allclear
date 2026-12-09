package com.v8td.allclear.ui

import android.content.Context
import android.content.res.ColorStateList
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.PopupMenu
import androidx.core.content.ContextCompat
import androidx.core.widget.ImageViewCompat
import androidx.recyclerview.widget.RecyclerView
import com.v8td.allclear.R
import com.v8td.allclear.data.WeatherData
import com.v8td.allclear.databinding.ItemDetailTileBinding
import com.v8td.allclear.util.WeatherFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

/**
 * Плитки «Подробности» (сетка 2 колонки).
 * ВЕТЕР — первая, на всю ширину: слева монохромный компас-указатель (куда дует),
 * в середине значение в одну строку, справа иконка ветра.
 * Остальные 12 — настраиваемый порядок; ДЛИТЕЛЬНОЕ НАЖАТИЕ = обмен местами.
 * ДАВЛЕНИЕ — две строки: число крупно, единица ниже (без многоточия).
 * Тинт иконок ставится ЯВНО в коде из R.color.tile_content (общий с компасом) —
 * это гарантирует цвет независимо от поведения XML-тинта.
 */
class DetailTilesAdapter(private val context: Context) :
    RecyclerView.Adapter<DetailTilesAdapter.Holder>() {

    private data class Tile(
        val key: String,
        val label: String,
        val value: CharSequence,
        val icon: Int
    )

    private val tiles = mutableListOf<Tile>()
    private var lastData: WeatherData? = null
    private val prefs = context.getSharedPreferences("allclear_settings", Context.MODE_PRIVATE)
    private val iconTint = ColorStateList.valueOf(
        ContextCompat.getColor(context, R.color.tile_content)
    )

    private val defaultSlots = listOf(
        "humidity", "precip", "uv", "visibility", "dewpoint", "feelslike",
        "sunrise", "sunset", "daylength", "timezone", "elevation", "pressure"
    )

    private fun slots(): MutableList<String> {
        val raw = prefs.getString("detail_tile_slots", null)
            ?: defaultSlots.joinToString(",")
        val seen = LinkedHashSet<String>()
        for (p in raw.split(",")) {
            val k = p.trim()
            if (k in defaultSlots) seen.add(k)
        }
        for (k in defaultSlots) seen.add(k)
        return seen.toMutableList()
    }

    private fun saveSlots(list: List<String>) {
        prefs.edit().putString("detail_tile_slots", list.joinToString(",")).apply()
    }

    private fun label(key: String): String = context.getString(
        when (key) {
            "wind" -> R.string.wind
            "humidity" -> R.string.humidity
            "precip" -> R.string.precipitation
            "uv" -> R.string.uv_index
            "visibility" -> R.string.visibility
            "dewpoint" -> R.string.dew_point
            "feelslike" -> R.string.feels_like
            "sunrise" -> R.string.sunrise
            "sunset" -> R.string.sunset
            "daylength" -> R.string.day_length
            "timezone" -> R.string.time_zone
            "elevation" -> R.string.elevation
            "pressure" -> R.string.pressure
            else -> R.string.wind
        }
    )

    private fun icon(key: String): Int = when (key) {
        "wind" -> R.drawable.ic_tile_wind
        "humidity" -> R.drawable.ic_tile_humidity
        "precip" -> R.drawable.ic_tile_precip
        "uv" -> R.drawable.ic_tile_uv
        "visibility" -> R.drawable.ic_tile_visibility
        "dewpoint" -> R.drawable.ic_tile_dewpoint
        "feelslike" -> R.drawable.ic_tile_feelslike
        "sunrise" -> R.drawable.ic_tile_sunrise
        "sunset" -> R.drawable.ic_tile_sunset
        "daylength" -> R.drawable.ic_tile_daylength
        "timezone" -> R.drawable.ic_tile_timezone
        "elevation" -> R.drawable.ic_tile_elevation
        "pressure" -> R.drawable.ic_tile_pressure
        else -> R.drawable.ic_tile_wind
    }

    /** Давление: число крупно (≈23sp), единица второй строкой (≈13sp) — без многоточия. */
    private fun pressureValue(hpa: Double): CharSequence {
        val mm = (hpa * 0.750062).roundToInt()
        val sb = SpannableStringBuilder("$mm")
        sb.setSpan(RelativeSizeSpan(1.3f), 0, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val start = sb.length
        sb.append("\nмм рт. ст.")
        sb.setSpan(RelativeSizeSpan(0.72f), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return sb
    }

    private fun value(key: String, d: WeatherData): CharSequence = when (key) {
        "wind" -> WeatherFormat.windCompact(context, d.windSpeed, d.windDirection) +
            (d.windGust?.let {
                " · " + context.getString(R.string.wind_gusts) + " " + WeatherFormat.wind(context, it)
            } ?: "")
        "humidity" -> WeatherFormat.percent(d.humidity)
        "precip" -> WeatherFormat.percent(d.precipitationProb)
        "uv" -> WeatherFormat.uv(context, d.uvIndex)
        "visibility" -> WeatherFormat.visibility(context, d.visibility)
        "dewpoint" -> WeatherFormat.dewPoint(context, d.dewPoint)
        "feelslike" -> WeatherFormat.temp(context, d.feelsLike)
        "sunrise" -> cityTime(d.sunrise, d)
        "sunset" -> cityTime(d.sunset, d)
        "daylength" -> dayLength(d)
        "timezone" -> utcLabel(d.utcOffsetSeconds)
        "elevation" -> elevationLabel(d.elevationMeters)
        "pressure" -> pressureValue(d.pressure)
        else -> dash()
    }

    fun submit(data: WeatherData?) {
        lastData = data
        tiles.clear()
        if (data != null) {
            tiles.add(Tile("wind", label("wind"), value("wind", data), icon("wind")))
            for (k in slots()) tiles.add(Tile(k, label(k), value(k, data), icon(k)))
        }
        notifyDataSetChanged()
    }

    private fun dash(): String = context.getString(R.string.no_data)

    private fun cityTimeZone(data: WeatherData): TimeZone {
        val off = data.utcOffsetSeconds ?: return TimeZone.getDefault()
        val abs = Math.abs(off)
        val sign = if (off < 0) "-" else "+"
        return TimeZone.getTimeZone(
            String.format(Locale.US, "GMT%s%02d:%02d", sign, abs / 3600, (abs % 3600) / 60)
        )
    }

    private fun cityTime(ms: Long, data: WeatherData): String {
        if (ms <= 0L) return dash()
        val sdf = SimpleDateFormat("HH:mm", Locale.getDefault())
        sdf.timeZone = cityTimeZone(data)
        return sdf.format(Date(ms))
    }

    private fun dayLength(data: WeatherData): String {
        if (data.sunrise <= 0L || data.sunset <= data.sunrise) return dash()
        val totalMin = Math.round((data.sunset - data.sunrise) / 60000.0).toInt()
        return context.getString(R.string.day_length_format, totalMin / 60, totalMin % 60)
    }

    private fun utcLabel(offSec: Int?): String {
        if (offSec == null) return dash()
        val abs = Math.abs(offSec)
        val h = abs / 3600
        val m = (abs % 3600) / 60
        val sign = if (offSec < 0) "-" else "+"
        return if (m == 0) "UTC$sign$h" else String.format(Locale.US, "UTC%s%d:%02d", sign, h, m)
    }

    private fun elevationLabel(meters: Double?): String {
        if (meters == null || meters.isNaN()) return dash()
        return "${Math.round(meters)} " + context.getString(R.string.unit_m)
    }

    override fun getItemCount(): Int = tiles.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        return Holder(
            ItemDetailTileBinding.inflate(LayoutInflater.from(context), parent, false)
        )
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val tile = tiles[position]
        holder.binding.tileLabel.text = tile.label
        holder.binding.tileValue.maxLines = if (tile.key == "pressure") 2 else 1
        holder.binding.tileValue.text = tile.value
        holder.binding.tileIcon.setImageResource(tile.icon)
        // Явный тинт из общего ресурса — перекрывает любые сюрпризы XML.
        ImageViewCompat.setImageTintList(holder.binding.tileIcon, iconTint)
        if (position == 0) {
            holder.binding.tileCompass.visibility = View.VISIBLE
            holder.binding.tileCompass.setDirection(lastData?.windDirection ?: 0)
        } else {
            holder.binding.tileCompass.visibility = View.GONE
        }
        holder.itemView.setOnLongClickListener(null)
        if (position > 0) {
            holder.itemView.setOnLongClickListener { anchor ->
                anchor.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                val current = slots()
                val popup = PopupMenu(context, anchor)
                for ((n, key) in defaultSlots.withIndex()) {
                    popup.menu.add(0, n, n, label(key))
                }
                popup.setOnMenuItemClickListener { item ->
                    val chosen = defaultSlots[item.itemId]
                    val from = current.indexOf(chosen)
                    val to = position - 1
                    if (from >= 0 && to in current.indices && from != to) {
                        val tmp = current[from]
                        current[from] = current[to]
                        current[to] = tmp
                        saveSlots(current)
                        submit(lastData)
                    }
                    true
                }
                popup.show()
                true
            }
        }
    }

    class Holder(val binding: ItemDetailTileBinding) :
        RecyclerView.ViewHolder(binding.root)
}
