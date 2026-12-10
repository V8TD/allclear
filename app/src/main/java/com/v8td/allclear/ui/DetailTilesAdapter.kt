package com.v8td.allclear.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.text.style.ReplacementSpan
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.PopupWindow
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
 * ВЕТЕР — первая, на всю ширину: компас слева, значение в одну строку, иконка справа.
 * Подпись «Ветер» — по центру свободной середины (без растягивания).
 * Направление ветра — светлый скруглённый квадрат с «прорезанными» буквами (крупный, под 2 буквы).
 * ДЛИТЕЛЬНОЕ НАЖАТИЕ на ветровую плитку = меню указателей (иконки, НЕПРОЗРАЧНЫЙ фон).
 * ДЛИТЕЛЬНОЕ НАЖАТИЕ на остальные = обмен местами.
 * Оборот компаса запускается явно при каждой выдаче данных (submit).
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
    private var spinNext = false
    private val prefs = context.getSharedPreferences("allclear_settings", Context.MODE_PRIVATE)
    private val iconTint = ColorStateList.valueOf(
        ContextCompat.getColor(context, R.color.tile_content)
    )
    private val badgeBg = ContextCompat.getColor(context, R.color.tile_content)
    private val badgeText = ContextCompat.getColor(context, R.color.card_background)
    private val d = context.resources.displayMetrics.density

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

    /** Ветер: направление в светлом квадрате с прорезанными буквами + скорость + порывы. */
    private fun windValue(d: WeatherData): CharSequence {
        val compact = WeatherFormat.windCompact(context, d.windSpeed, d.windDirection)
        val gust = d.windGust?.let {
            " · " + context.getString(R.string.wind_gusts) + " " + WeatherFormat.wind(context, it)
        } ?: ""
        val sp = compact.indexOf(' ')
        if (sp <= 0) return compact + gust
        val dirText = compact.substring(0, sp)
        val rest = compact.substring(sp)
        val sb = SpannableStringBuilder(dirText)
        sb.setSpan(
            DirectionBadgeSpan(dirText, badgeBg, badgeText),
            0, dirText.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        sb.append(rest)
        sb.append(gust)
        return sb
    }

    private fun value(key: String, d: WeatherData): CharSequence = when (key) {
        "wind" -> windValue(d)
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
        spinNext = data != null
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

    /** Меню указателей: иконки на НЕПРОЗРАЧНОМ фоне (bg_tile полупрозрачный, не годится). */
    private fun showPointerMenu(anchor: View, compass: CompassView) {
        val menuBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 12f * d
            setColor(ContextCompat.getColor(context, R.color.card_background))
            setStroke((1f * d).toInt(), ContextCompat.getColor(context, R.color.card_divider))
        }
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((6 * d).toInt(), (6 * d).toInt(), (6 * d).toInt(), (6 * d).toInt())
            background = menuBg
        }
        val popup = PopupWindow(
            row,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            true
        )
        popup.elevation = 8f * d
        val current = compass.currentStyle()
        for (key in CompassView.STYLES) {
            val iv = ImageView(context).apply {
                layoutParams = LinearLayout.LayoutParams((44 * d).toInt(), (44 * d).toInt())
                setPadding((7 * d).toInt(), (7 * d).toInt(), (7 * d).toInt(), (7 * d).toInt())
                setImageDrawable(CompassView.createPointerDrawable(key, badgeBg))
                alpha = if (key == current) 1f else 0.45f
                contentDescription = key
                setOnClickListener {
                    prefs.edit().putString("compass_pointer", key).apply()
                    compass.setStyle(key)
                    anchor.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    popup.dismiss()
                }
            }
            row.addView(iv)
        }
        row.measure(
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val dx = (anchor.width - row.measuredWidth) / 2
        popup.showAsDropDown(anchor, dx, (4 * d).toInt())
    }

    override fun getItemCount(): Int = tiles.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        return Holder(
            ItemDetailTileBinding.inflate(LayoutInflater.from(context), parent, false)
        )
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val tile = tiles[position]
        val labelLp = holder.binding.tileLabel.layoutParams as LinearLayout.LayoutParams
        labelLp.gravity = if (position == 0) Gravity.CENTER_HORIZONTAL else Gravity.START
        holder.binding.tileLabel.layoutParams = labelLp
        holder.binding.tileLabel.text = tile.label
        holder.binding.tileValue.maxLines = if (tile.key == "pressure") 2 else 1
        holder.binding.tileValue.text = tile.value
        holder.binding.tileIcon.setImageResource(tile.icon)
        ImageViewCompat.setImageTintList(holder.binding.tileIcon, iconTint)
        if (position == 0) {
            holder.binding.tileCompass.visibility = View.VISIBLE
            holder.binding.tileCompass.setDirection(lastData?.windDirection ?: 0)
            if (spinNext) {
                spinNext = false
                holder.binding.tileCompass.spinOnce()
            }
        } else {
            holder.binding.tileCompass.visibility = View.GONE
        }
        holder.itemView.setOnLongClickListener(null)
        if (position == 0) {
            holder.itemView.setOnLongClickListener { anchor ->
                anchor.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                showPointerMenu(anchor, holder.binding.tileCompass)
                true
            }
        } else {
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

/** Светлый скруглённый квадрат с буквами цвета фона карточки. Крупный, под две буквы. */
private class DirectionBadgeSpan(
    private val text: String,
    bg: Int,
    textColor: Int
) : ReplacementSpan() {

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = bg
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = textColor
        textAlign = Paint.Align.LEFT
    }
    private var padH = 0f
    private var padV = 0f
    private var radius = 0f
    private var sized = false

    private fun ensureSize(source: Paint) {
        if (sized) return
        sized = true
        textPaint.textSize = source.textSize * 0.9f
        padH = textPaint.textSize * 0.45f
        padV = textPaint.textSize * 0.22f
        radius = textPaint.textSize * 0.3f
    }

    override fun getSize(
        paint: Paint, text: CharSequence?, start: Int, end: Int,
        fm: Paint.FontMetricsInt?
    ): Int {
        ensureSize(paint)
        if (fm != null) {
            val bfm = textPaint.fontMetricsInt
            fm.ascent = (bfm.ascent - padV).toInt()
            fm.descent = (bfm.descent + padV).toInt()
            fm.top = fm.ascent
            fm.bottom = fm.descent
        }
        return (textPaint.measureText(this.text) + padH * 2f).toInt()
    }

    override fun draw(
        canvas: Canvas, text: CharSequence?, start: Int, end: Int,
        x: Float, top: Int, y: Int, bottom: Int, paint: Paint
    ) {
        ensureSize(paint)
        val fm = textPaint.fontMetrics
        val w = textPaint.measureText(this.text) + padH * 2f
        canvas.drawRoundRect(
            x, y + fm.ascent - padV, x + w, y + fm.descent + padV,
            radius, radius, bgPaint
        )
        canvas.drawText(this.text, x + padH, y.toFloat(), textPaint)
    }
}
