package com.v8td.allclear.ui

import android.content.Context
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.ScrollView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.v8td.allclear.R
import com.v8td.allclear.data.City
import com.v8td.allclear.data.HourlyForecast
import com.v8td.allclear.data.WeatherData
import com.v8td.allclear.databinding.PageCityBinding
import com.v8td.allclear.util.WeatherFormat
import java.util.Calendar
import kotlin.math.max

/**
 * Страницы городов для ViewPager2.
 * Стабильные ID — страницы не пересоздаются при обновлении данных.
 * Прогнозы — горизонтальные ленты WM8; в почасовой ленте между часами
 * вставляются колонки-маркеры восхода и заката (как в WM8).
 * Дни недели — короткие (Пн, Вт…), без многоточий.
 * Виброотклик на краях прокрутки — системный VIRTUAL_KEY
 * (проверено на Poco X6 Pro: лёгкий чёткий тик, как переключатели Q-battery).
 * Сжатие-пружина на упорах (EdgeSpring): ленты — левый/правый край,
 * страница — только нижний край (верх занят потягиванием).
 * Живой дрейф иконок — в ОБЕИХ лентах, только на видимой странице
 * активного приложения; иначе полностью остановлен.
 * Стрелка-подсказка у заголовка карточки показывает направление продолжения ленты.
 * ИСПРАВЛЕНО: стрелка пересчитывается при каждой смене размеров ленты и окна
 * (слушатели разметки), поэтому видна С ПЕРВОГО ЗАПУСКА, а не после первой прокрутки.
 * Мини-строка: значение = цифра крупно + единица мелко (spannable), как в WM8.
 * Шапка: регион мелко сверху → город крупно (поднят) → район мелко под городом.
 * Район берётся из имени «Город, Район» (тумблер района), регион — из city.region.
 * Edge-to-edge: шапка = 320dp сцены НИЖЕ строки состояния + сама строка состояния;
 * текст шапки начинается ниже иконок; низ страницы учитывает жестовую полосу.
 */
class CityPagerAdapter(
    private val context: Context
) : RecyclerView.Adapter<CityPagerAdapter.PageHolder>() {

    private val cities = mutableListOf<City>()
    private val weatherMap = mutableMapOf<String, WeatherData?>()
    private val holders = mutableMapOf<Int, PageHolder>()
    private var activePosition = 0
    private var resumed = false
    private var diagnosticText: String? = null

    init {
        setHasStableIds(true)
    }

    fun submitCities(list: List<City>) {
        cities.clear()
        cities.addAll(list)
        notifyDataSetChanged()
    }

    fun getCity(position: Int): City? = cities.getOrNull(position)

    fun updateWeather(cityId: String, data: WeatherData?) {
        weatherMap[cityId] = data
        val index = cities.indexOfFirst { it.id == cityId }
        if (index >= 0) notifyItemChanged(index)
    }

    /** Может ли текущая страница прокручиваться вверх (для потягивателя). */
    fun canCurrentPageScrollUp(): Boolean {
        val holder = holders[activePosition] ?: return false
        return holder.binding.scrollContent.canScrollVertically(-1)
    }

    /** Какая страница видима и активно ли приложение — сцена и живые иконки обеих лент. */
    fun setActivePage(position: Int, isResumed: Boolean) {
        activePosition = position
        resumed = isResumed
        holders.values.forEach { holder ->
            val pos = holder.bindingAdapterPosition
            val live = pos == position && isResumed
            holder.binding.sceneView.setRunning(live)
            holder.binding.hourlyStrip.setAnimating(live)
            holder.binding.dailyStrip.setAnimating(live)
        }
    }

    /** Диагностика от репозитория: показывается в textAsOf при отсутствии данных. */
    fun setDiagnostic(text: String?) {
        diagnosticText = text
        val holder = holders[activePosition] ?: return
        holder.binding.textAsOf.text = text ?: " "
    }

    override fun getItemCount(): Int = cities.size

    override fun getItemId(position: Int): Long = cities[position].id.hashCode().toLong()

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageHolder {
        val binding = PageCityBinding.inflate(LayoutInflater.from(context), parent, false)
        val holder = PageHolder(binding)
        binding.detailsGrid.layoutManager = GridLayoutManager(context, 2)
        binding.detailsGrid.adapter = holder.tilesAdapter
        return holder
    }

    override fun onViewAttachedToWindow(holder: PageHolder) {
        super.onViewAttachedToWindow(holder)
        holders[holder.bindingAdapterPosition] = holder
        val live = holder.bindingAdapterPosition == activePosition && resumed
        holder.binding.sceneView.setRunning(live)
        holder.binding.hourlyStrip.setAnimating(live)
        holder.binding.dailyStrip.setAnimating(live)
    }

    override fun onViewDetachedFromWindow(holder: PageHolder) {
        holders.remove(holder.bindingAdapterPosition)
        holder.binding.sceneView.setRunning(false)
        holder.binding.hourlyStrip.setAnimating(false)
        holder.binding.dailyStrip.setAnimating(false)
        super.onViewDetachedFromWindow(holder)
    }

    override fun onBindViewHolder(holder: PageHolder, position: Int) {
        val city = cities[position]
        val data = weatherMap[city.id]
        holder.bind(city, data)
        holders[position] = holder
        val live = position == activePosition && resumed
        holder.binding.sceneView.setRunning(live)
        holder.binding.hourlyStrip.setAnimating(live)
        holder.binding.dailyStrip.setAnimating(live)
    }

    /** Часы + маркеры восхода/заката в хронологическом порядке. */
    private fun buildHourlyColumns(data: WeatherData): List<HourlyColumn> {
        val hours = data.hourlyForecast
        if (hours.isEmpty()) return emptyList()
        val start = hours.first().time
        val end = hours.last().time
        val points = ArrayList<Triple<Long, Int, HourlyForecast?>>()
        for (h in hours) points.add(Triple(h.time, 0, h))
        if (data.sunrise in start..end) points.add(Triple(data.sunrise, 1, null))
        if (data.sunset in start..end && data.sunset > data.sunrise) {
            points.add(Triple(data.sunset, 2, null))
        }
        points.sortBy { it.first }
        val result = ArrayList<HourlyColumn>(points.size)
        var lastCode = hours.first().conditionCode
        for ((idx, p) in points.withIndex()) {
            val (t, marker, h) = p
            val temp = h?.temp ?: interpolatedTemp(points, idx)
            val code = h?.conditionCode ?: lastCode
            lastCode = code
            result.add(
                HourlyColumn(
                    time = if (idx == 0 && marker == 0) context.getString(R.string.now)
                    else WeatherFormat.time(t),
                    date = WeatherFormat.shortDate(t),
                    prob = h?.precipProb?.takeIf { it >= 0 },
                    temp = temp,
                    iconRes = if (h != null) WeatherIcons.iconFor(code, h.isDay) else 0,
                    code = code,
                    marker = marker
                )
            )
        }
        return result
    }

    /** Температура маркера — линейно между соседними часами. */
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

    inner class PageHolder(val binding: PageCityBinding) :
        RecyclerView.ViewHolder(binding.root) {

        val tilesAdapter = DetailTilesAdapter(context)
        private var scrollListenersAttached = false

        init {
            setupScrollHaptics()
            setupInsets()
        }

        /**
         * Системные отступы: сцена шапки уходит под строку состояния,
         * поэтому высота шапки = 320dp + строка состояния, текст начинается
         * ниже иконок, а низ страницы не заезжает под жестовую полосу.
         */
        private fun setupInsets() {
            val dens = binding.root.resources.displayMetrics.density
            val baseHeader = (320f * dens).toInt()
            val baseTextTop = (6f * dens).toInt()
            ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
                val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
                val hb = binding.headerBlock
                val lp = hb.layoutParams
                val target = baseHeader + bars.top
                if (lp.height != target) {
                    lp.height = target
                    hb.layoutParams = lp
                }
                val ht = binding.headerText
                ht.setPaddingRelative(
                    ht.paddingStart, bars.top + baseTextTop, ht.paddingEnd, ht.paddingBottom
                )
                v.setPadding(v.paddingLeft, v.paddingTop, v.paddingRight, bars.bottom)
                insets
            }
            binding.root.post { ViewCompat.requestApplyInsets(binding.root) }
        }

        /**
         * Лёгкий чёткий тик на краю прокрутки — системный UI-канал
         * (тот же, что у переключателей и ползунков). Сила настроена
         * производителем телефона, разрешение VIBRATE не нужно.
         */
        private fun triggerEdgeHaptic() {
            binding.root.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        }

        /** Направление стрелки-подсказки по текущему положению ленты. */
        private fun refreshHint(hsv: HorizontalScrollView, hint: ScrollHintArrowView) {
            val maxScroll = max(0, (hsv.getChildAt(0)?.width ?: 0) - hsv.width)
            if (maxScroll <= 0) {
                hint.visibility = View.GONE
                return
            }
            hint.visibility = View.VISIBLE
            val x = hsv.scrollX
            hint.mode = when {
                x <= 0 -> 0
                x >= maxScroll - 1 -> 2
                else -> 1
            }
        }

        /**
         * Вибро-тик И сжатие-пружина на упорах прокрутки.
         * Флаги «уведомлён о крае» — один удар/одна пружина на упор,
         * сброс при отходе от края. Пружина: ленты — левый/правый край,
         * страница — только низ (верх занят потягиванием).
         * Стрелка пересчитывается и при смене размеров (первый запуск).
         */
        private fun setupScrollHaptics() {
            if (scrollListenersAttached) return
            scrollListenersAttached = true
            val haptic = { triggerEdgeHaptic() }
            fun attachHorizontal(
                hsv: HorizontalScrollView,
                hint: ScrollHintArrowView,
                strip: View
            ) {
                var leftNotified = false
                var rightNotified = false
                hsv.setOnScrollChangeListener { v, scrollX, _, _, _ ->
                    val maxScroll = max(0, (v as ViewGroup).getChildAt(0).width - v.width)
                    val isLeft = scrollX <= 0
                    val isRight = scrollX >= maxScroll - 1
                    if (isLeft && !leftNotified) {
                        haptic()
                        EdgeSpring.squashHorizontal(strip, -1)
                        leftNotified = true
                    } else if (!isLeft) leftNotified = false
                    if (isRight && !rightNotified) {
                        haptic()
                        EdgeSpring.squashHorizontal(strip, 1)
                        rightNotified = true
                    } else if (!isRight) rightNotified = false
                    refreshHint(hsv, hint)
                }
                // ИСПРАВЛЕНИЕ первого запуска: лента приходит с данными ПОЗЖЕ
                // создания страницы; пересчитываем стрелку при каждой смене
                // размеров окна и самой ленты, а не только при прокрутке.
                hsv.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                    refreshHint(hsv, hint)
                }
                strip.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                    refreshHint(hsv, hint)
                }
                hsv.post { refreshHint(hsv, hint) }
            }
            fun attachVertical(sv: ScrollView) {
                var topNotified = false
                var bottomNotified = false
                sv.setOnScrollChangeListener { v, _, scrollY, _, _ ->
                    val maxScroll = max(0, (v as ViewGroup).getChildAt(0).height - v.height)
                    val isTop = scrollY <= 0
                    val isBottom = scrollY >= maxScroll - 1
                    // Верхний упор: только тик, без пружины (верх занят потягиванием).
                    if (isTop && !topNotified) { haptic(); topNotified = true }
                    else if (!isTop) topNotified = false
                    if (isBottom && !bottomNotified) {
                        haptic()
                        EdgeSpring.squashBottom(sv)
                        bottomNotified = true
                    } else if (!isBottom) bottomNotified = false
                }
            }
            attachHorizontal(binding.hourlyScroll, binding.hourlyHint, binding.hourlyStrip)
            attachHorizontal(binding.dailyScroll, binding.dailyHint, binding.dailyStrip)
            attachVertical(binding.scrollContent)
        }

        /** Значение мини-строки: цифра крупно + единица мелко (как в WM8). */
        private fun bigSmall(value: String, unit: String): CharSequence {
            if (unit.isEmpty()) return value
            val sb = SpannableStringBuilder(value)
            val start = sb.length
            sb.append(' ').append(unit)
            sb.setSpan(RelativeSizeSpan(0.62f), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            return sb
        }

        fun bind(city: City, data: WeatherData?) {
            val b = binding
            // Имя может быть «Город, Район»: город отдельно, район мелкой строкой ниже.
            val rawName = city.name
            val comma = rawName.indexOf(',')
            b.textCity.text = if (comma > 0) rawName.substring(0, comma).trim() else rawName
            val district = if (comma > 0) rawName.substring(comma + 1).trim() else null
            if (district != null) {
                b.textDistrict.visibility = View.VISIBLE
                b.textDistrict.text = district
            } else {
                b.textDistrict.visibility = View.GONE
            }
            if (city.region != null) {
                b.textRegion.visibility = View.VISIBLE
                b.textRegion.text = city.region
            } else {
                b.textRegion.visibility = View.GONE
            }
            if (data == null) {
                b.textBigTemp.text = WeatherFormat.DASH
                b.textCondition.text = context.getString(R.string.no_data)
                b.textFeelsLike.text = ""
                b.textUpdated.text = context.getString(R.string.loading)
                b.miniWindLabel.text = context.getString(R.string.wind)
                b.miniWind.text = bigSmall(WeatherFormat.DASH, "")
                b.miniHumidity.text = bigSmall(WeatherFormat.DASH, "")
                b.miniPressure.text = bigSmall(WeatherFormat.DASH, "")
                b.miniFeels.text = bigSmall(WeatherFormat.DASH, "")
                b.sceneView.setWeather(3200, true, 0.0, 0)
                b.hourlyStrip.setData(emptyList())
                b.dailyStrip.setData(emptyList())
                b.sunArcView.setSunTimes(0L, 0L)
                tilesAdapter.submit(null)
                bindAstronomy(null)
                b.textAsOf.text = diagnosticText ?: ""
                return
            }
            val day = isDayNow(data)
            b.textBigTemp.text = WeatherFormat.temp(context, data.temperature)
            b.textCondition.text = data.description
            b.textFeelsLike.text = context.getString(R.string.feels_like) + " " +
                WeatherFormat.temp(context, data.feelsLike)
            b.textUpdated.text = WeatherFormat.updatedAgo(
                context,
                if (data.observationTime > 0) data.observationTime else System.currentTimeMillis()
            )
            // Мини-строка WM8: направление ветра — в надпись, скорость — крупно, единица — мелко.
            b.miniWindLabel.text = context.getString(R.string.wind) + " " +
                WeatherFormat.windDirection(context, data.windDirection)
            val windStr = WeatherFormat.wind(context, data.windSpeed)
            b.miniWind.text = bigSmall(windStr.substringBefore(' '), windStr.substringAfter(' ', ""))
            val humStr = WeatherFormat.percent(data.humidity)
            b.miniHumidity.text = bigSmall(humStr.dropLast(1), humStr.takeLast(1))
            val pressStr = WeatherFormat.pressure(context, data.pressure)
            b.miniPressure.text = bigSmall(pressStr.substringBefore(' '), pressStr.substringAfter(' ', ""))
            val feelsStr = WeatherFormat.temp(context, data.feelsLike)
            b.miniFeels.text = bigSmall(feelsStr.dropLast(1), feelsStr.takeLast(1))
            b.sceneView.setWeather(data.conditionCode, day, data.windSpeed, data.windDirection)
            b.hourlyStrip.setData(buildHourlyColumns(data))
            b.dailyStrip.setData(data.dailyForecast.map { d ->
                DailyColumn(
                    day = WeatherFormat.dayLabel(context, d.date),
                    date = WeatherFormat.shortDate(d.date),
                    desc = WeatherIcons.conditionName(context, d.conditionCode),
                    iconRes = WeatherIcons.iconFor(d.conditionCode, true),
                    max = d.tempMax,
                    min = d.tempMin,
                    prob = if (d.precipProb >= 0) d.precipProb else null
                )
            })
            tilesAdapter.submit(data)
            bindAstronomy(data)
            val asOfTime = if (data.observationTime > 0) data.observationTime
                else System.currentTimeMillis()
            b.textAsOf.text = context.getString(
                R.string.as_of,
                WeatherFormat.shortDate(asOfTime) + ", " + WeatherFormat.time(asOfTime)
            )
        }

        private fun bindAstronomy(data: WeatherData?) {
            val b = binding
            if (data == null) {
                b.textSunrise.text = WeatherFormat.DASH
                b.textSunset.text = WeatherFormat.DASH
                b.textDayLength.text = ""
                b.textMoonPhase.text = WeatherFormat.moonPhaseName(context)
                b.moonView.setPhase(WeatherFormat.moonIllumination(), waxing = true)
                b.sunArcView.setSunTimes(0L, 0L)
                return
            }
            b.textSunrise.text = context.getString(R.string.sunrise) + " " +
                WeatherFormat.time(data.sunrise)
            b.textSunset.text = context.getString(R.string.sunset) + " " +
                WeatherFormat.time(data.sunset)
            b.textDayLength.text = context.getString(R.string.day_length) + ": " +
                WeatherFormat.dayLength(context, data.sunrise, data.sunset)
            b.textMoonPhase.text = WeatherFormat.moonPhaseName(context)
            val phaseIndex = WeatherFormat.moonPhaseIndex()
            b.moonView.setPhase(WeatherFormat.moonIllumination(), waxing = phaseIndex in 1..3)
            b.sunArcView.setSunTimes(data.sunrise, data.sunset)
        }

        /** День сейчас: по восходу/закату, иначе по почасовому флагу, иначе по часам. */
        private fun isDayNow(data: WeatherData): Boolean {
            val now = System.currentTimeMillis()
            if (data.sunrise > 0 && data.sunset > data.sunrise) {
                return now in data.sunrise..data.sunset
            }
            data.hourlyForecast.firstOrNull()?.let { return it.isDay }
            val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            return hour in 7..20
        }
    }
}
