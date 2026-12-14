package com.v8td.allclear.ui

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.shapes.RoundRectShape
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.style.ForegroundColorSpan
import android.text.style.ImageSpan
import android.text.style.LeadingMarginSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.text.style.TabStopSpan
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import com.v8td.allclear.R
import com.v8td.allclear.data.WeatherData
import com.v8td.allclear.databinding.CardAqiBinding
import com.v8td.allclear.util.WeatherFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Карточка качества воздуха (вынесено из CityPagerAdapter).
 * Карточка ВСЕГДА видна; без данных = «Нет данных» + прочерки. CO целым (µg/m³).
 * Время «Обновлено в…» — в поясе города. Цвета категорий — из colors.xml.
 * ГЕОМЕТРИЯ БЕЗ ЗАМЕРОВ (фиксированные константы, не зависят от порядка layout):
 * подпись под кольцом: отступ -14dp (вплотную к дуге, в зону разрыва);
 * строка «Единицы:…»: отступ 8dp под таблицей, по горизонтали центрируется по
 * ВИДИМОЙ части таблицы (ширина = правый край чисел, считается после заполнения).
 * При шрифтах 13sp/22sp вторая строка «воздуха» совпадает с линией «Единицы»
 * по построению. Тап по кольцу/категории/подписи = легенда.
 * ЛЕГЕНДА (окно шкалы): квадратики 14dp ровной колонкой; цифры диапазонов своей
 * колонкой шириной с самую широкую строку «201–300»; имя категории с одной
 * вертикали во всех строках; переносы (2-я/3-я строки) начинаются от левого края
 * цифр (висячий отступ), а не от края окна. Колонки считываются ОДИН раз из
 * шрифта самого окна после показа.
 * ОКНО ЛЕГЕНДЫ СОЗДАЁТСЯ С ЗАГЛУШКОЙ " ": поле текста создаётся и видимо сразу;
 * готовый текст пишется НАПРЯМУЮ в поле текста (ищется по обоим именам id),
 * запасная ветка — пересоздание окна с готовым текстом. Пустое окно исключено.
 * ПОСЛЕ РАЗДЕЛЕНИЯ page_city.xml: работает с адресной книгой самой карточки
 * (CardAqiBinding), внутренний код не менялся.
 */
class AqiCardBinder(
    private val context: Context,
    private val b: CardAqiBinding
) {
    companion object {
        /** Подпись вплотную к дуге: единственное число, которое может понадобиться крутить. */
        private const val CAPTION_MARGIN_DP = -14f
        private const val UNITS_MARGIN_DP = 8f
    }

    fun setup() {
        val click = View.OnClickListener { showScale() }
        b.aqiRing.setOnClickListener(click)
        b.aqiCategory.setOnClickListener(click)
        b.aqiRingCaption.setOnClickListener(click)
        b.aqiRing.contentDescription = context.getString(R.string.aqi_scale_title)
        applyFixedGeometry()
    }

    /** Фиксированные отступы: ставятся один раз, никаких замеров и слушателей. */
    private fun applyFixedGeometry() {
        val dens = b.root.resources.displayMetrics.density
        val capLp = b.aqiRingCaption.layoutParams as? LinearLayout.LayoutParams ?: return
        val capTarget = (CAPTION_MARGIN_DP * dens).toInt()
        if (capLp.topMargin != capTarget) {
            capLp.topMargin = capTarget
            b.aqiRingCaption.layoutParams = capLp
        }
        val uLp = b.aqiUnits.layoutParams as? LinearLayout.LayoutParams ?: return
        val uTarget = (UNITS_MARGIN_DP * dens).toInt()
        if (uLp.topMargin != uTarget) {
            uLp.topMargin = uTarget
            b.aqiUnits.layoutParams = uLp
        }
        if (b.aqiUnits.gravity != Gravity.CENTER_HORIZONTAL) {
            b.aqiUnits.gravity = Gravity.CENTER_HORIZONTAL
        }
    }

    /** Правый край ВИДИМОЙ таблицы: максимум (левый край значения + ширина его текста). */
    private fun tableInkRight(): Int {
        var right = 0f
        for (tv in arrayOf(b.aqiPm25, b.aqiNo2, b.aqiCo, b.aqiPm10, b.aqiSo2, b.aqiO3)) {
            val w = tv.paint.measureText(tv.text.toString())
            right = maxOf(right, tv.left + w)
        }
        return right.toInt()
    }

    /** Центрирование «Единицы» по видимой таблице; вызывается после заполнения значений. */
    private fun centerUnits() {
        val ink = tableInkRight()
        if (ink <= 0) return
        val uLp = b.aqiUnits.layoutParams as? LinearLayout.LayoutParams ?: return
        if (uLp.width != ink) {
            uLp.width = ink
            b.aqiUnits.layoutParams = uLp
        }
        if (b.aqiUnits.gravity != Gravity.CENTER_HORIZONTAL) {
            b.aqiUnits.gravity = Gravity.CENTER_HORIZONTAL
        }
    }

    private fun colorSquare(size: Int, color: Int): ShapeDrawable {
        val radii = FloatArray(8) { 3f * context.resources.displayMetrics.density }
        return ShapeDrawable(RoundRectShape(radii, null, null)).apply {
            paint.color = color
            intrinsicWidth = size
            intrinsicHeight = size
            setBounds(0, 0, size, size)
        }
    }

    /** Скруглённый фон окна легенды (общий для основной и запасной ветки). */
    private fun roundedBackground(dens: Float): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = 16f * dens
        setColor(context.getColor(R.color.card_background))
    }

    /** Поле текста окна-подсказки: ищем по обоим известным именам id. */
    private fun messageView(d: AlertDialog): TextView? =
        d.findViewById<TextView>(android.R.id.message)
            ?: d.findViewById<TextView>(androidx.appcompat.R.id.message)

    /** Окно шкалы AQI: колонки квадратиков/цифр/имён + висячий отступ переносов. */
    private fun showScale() {
        val dens = context.resources.displayMetrics.density
        val sq = (14f * dens).toInt()
        val gapPx = (6f * dens).toInt()
        // Заглушка " ": поле текста создаётся и видимо сразу, окно не пустое.
        val dialog = AlertDialog.Builder(context)
            .setMessage(" ")
            .setPositiveButton(android.R.string.ok, null)
            .create()
        dialog.window?.setBackgroundDrawable(roundedBackground(dens))
        dialog.show()
        val tv = messageView(dialog)
        // Колонки считаем ОДИН раз из шрифта самого окна: детерминировано.
        val bold = if (tv != null) {
            TextPaint(tv.paint).apply { typeface = Typeface.create(tv.typeface, Typeface.BOLD) }
        } else {
            TextPaint().apply {
                textSize = 16f * context.resources.displayMetrics.scaledDensity
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
        }
        val sb = buildScaleText(bold, sq, gapPx)
        if (tv != null) {
            // Пишем легенду прямо в поле текста, в обход механизмов окна.
            tv.text = sb
            tv.setTextColor(0xFFFFFFFF.toInt())
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                ?.setTextColor(context.getColor(R.color.accent_blue))
            return
        }
        // Запасная ветка (поля текста нет ни по одному имени): пересоздаём окно
        // с готовым текстом легенды. Пустое окно исключено в любом случае.
        dialog.dismiss()
        val d2 = AlertDialog.Builder(context)
            .setMessage(sb)
            .setPositiveButton(android.R.string.ok, null)
            .create()
        d2.window?.setBackgroundDrawable(roundedBackground(dens))
        d2.show()
        messageView(d2)?.setTextColor(0xFFFFFFFF.toInt())
        d2.getButton(AlertDialog.BUTTON_POSITIVE)
            ?.setTextColor(context.getColor(R.color.accent_blue))
    }

    /** Текст легенды: заголовок, шесть строк шкалы с колонками, приписка внизу. */
    private fun buildScaleText(bold: TextPaint, sq: Int, gapPx: Int): SpannableStringBuilder {
        val ranges = listOf("0–50", "51–100", "101–150", "151–200", "201–300", "301+")
        var rangeColW = 0f
        for (r in ranges) rangeColW = maxOf(rangeColW, bold.measureText(r))
        val x0 = sq + gapPx                                            // левый край цифр
        val x1 = x0 + Math.ceil(rangeColW.toDouble()).toInt() + gapPx  // левый край имён
        val sb = SpannableStringBuilder()
        val title = context.getString(R.string.aqi_scale_title)
        sb.append(title).append("\n\n")
        sb.setSpan(StyleSpan(Typeface.BOLD), 0, title.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.setSpan(RelativeSizeSpan(1.15f), 0, title.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        fun row(range: String, nameRes: Int, meanRes: Int, color: Int) {
            val start = sb.length
            val sqStart = sb.length
            sb.append(' ')
            sb.setSpan(
                ImageSpan(colorSquare(sq, color), ImageSpan.ALIGN_CENTER),
                sqStart, sqStart + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            sb.append('\t')
            val headStart = sb.length
            sb.append(range).append('\t')
            sb.append("· ").append(context.getString(nameRes))
            sb.setSpan(
                StyleSpan(Typeface.BOLD), headStart, sb.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            sb.append(" — ").append(context.getString(meanRes)).append('\n')
            val end = sb.length
            // Две остановки табуляции на строку: колонка цифр и колонка имён.
            sb.setSpan(TabStopSpan.Standard(x0), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.setSpan(TabStopSpan.Standard(x1), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            // Висячий отступ: переносы (2-я/3-я строки) начинаются от края цифр.
            sb.setSpan(
                LeadingMarginSpan.Standard(0, x0), start, end,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        row("0–50", R.string.aqi_good, R.string.aqi_mean_good, context.getColor(R.color.aqi_good))
        row("51–100", R.string.aqi_moderate, R.string.aqi_mean_moderate, context.getColor(R.color.aqi_moderate))
        row("101–150", R.string.aqi_sensitive, R.string.aqi_mean_sensitive, context.getColor(R.color.aqi_sensitive))
        row("151–200", R.string.aqi_unhealthy, R.string.aqi_mean_unhealthy, context.getColor(R.color.aqi_unhealthy))
        row("201–300", R.string.aqi_very_unhealthy, R.string.aqi_mean_very, context.getColor(R.color.aqi_very_unhealthy))
        row("301+", R.string.aqi_hazardous, R.string.aqi_mean_hazardous, context.getColor(R.color.aqi_hazardous))
        sb.append('\n').append(context.getString(R.string.aqi_scale_note))
        sb.setSpan(
            ForegroundColorSpan(0xFFFFFFFF.toInt()), 0, sb.length,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        return sb
    }

    private fun category(aqi: Int): Pair<Int, Int> = when {
        aqi <= 50 -> R.string.aqi_good to context.getColor(R.color.aqi_good)
        aqi <= 100 -> R.string.aqi_moderate to context.getColor(R.color.aqi_moderate)
        aqi <= 150 -> R.string.aqi_sensitive to context.getColor(R.color.aqi_sensitive)
        aqi <= 200 -> R.string.aqi_unhealthy to context.getColor(R.color.aqi_unhealthy)
        aqi <= 300 -> R.string.aqi_very_unhealthy to context.getColor(R.color.aqi_very_unhealthy)
        else -> R.string.aqi_hazardous to context.getColor(R.color.aqi_hazardous)
    }

    private fun setPollutant(tv: TextView, v: Double?, decimals: Int) {
        tv.text = if (v == null) WeatherFormat.DASH
        else String.format(Locale.US, if (decimals == 0) "%.0f" else "%.1f", v)
    }

    private fun cityTimeZone(data: WeatherData?): TimeZone {
        val off = data?.utcOffsetSeconds ?: return TimeZone.getDefault()
        val abs = Math.abs(off)
        val sign = if (off < 0) "-" else "+"
        return TimeZone.getTimeZone(
            String.format(Locale.US, "GMT%s%02d:%02d", sign, abs / 3600, (abs % 3600) / 60)
        )
    }

    private fun cityTime(ms: Long, data: WeatherData?): String {
        if (ms <= 0L) return WeatherFormat.DASH
        val sdf = SimpleDateFormat("HH:mm", Locale.getDefault())
        sdf.timeZone = cityTimeZone(data)
        return sdf.format(Date(ms))
    }

    fun bind(data: WeatherData?) {
        val aq = data?.airQuality
        b.root.visibility = View.VISIBLE
        if (aq == null) {
            b.aqiUpdated.text = ""
            b.aqiCategory.text = context.getString(R.string.aqi_no_data)
            b.aqiCategory.setTextColor(0xFFFFFFFF.toInt())
            b.aqiRing.setAqi(null, context.getColor(R.color.aqi_no_data))
            setPollutant(b.aqiPm25, null, 0)
            setPollutant(b.aqiPm10, null, 0)
            setPollutant(b.aqiNo2, null, 0)
            setPollutant(b.aqiSo2, null, 0)
            setPollutant(b.aqiCo, null, 0)
            setPollutant(b.aqiO3, null, 0)
            centerUnits()
            return
        }
        b.aqiUpdated.text = if (aq.time > 0L) {
            context.getString(R.string.aqi_updated_at, cityTime(aq.time, data))
        } else ""
        val (catRes, color) = category(aq.usAqi)
        b.aqiCategory.text = context.getString(catRes)
        b.aqiCategory.setTextColor(0xFFFFFFFF.toInt())
        b.aqiRing.setAqi(aq.usAqi, color)
        setPollutant(b.aqiPm25, aq.pm25, 0)
        setPollutant(b.aqiPm10, aq.pm10, 0)
        setPollutant(b.aqiNo2, aq.no2, 0)
        setPollutant(b.aqiSo2, aq.so2, 0)
        setPollutant(b.aqiCo, aq.co, 0)
        setPollutant(b.aqiO3, aq.o3, 0)
        centerUnits()
    }
}
