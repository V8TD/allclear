package com.v8td.allclear.ui

import android.content.Context
import android.os.Build
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.OvershootInterpolator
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
 * Страницы городов для ViewPager2. ДВА СЛОЯ + КРЮКИ.
 * Сцена закреплена фоном; плашки (cardsDeck) висят на ней крюками-упорами:
 * в покое верх плашек = низ сцены (прозрачный спейсер cardsSpacer).
 * - Толчок ВВЕРХ по сцене (зона sceneTouchZone): сцена сжимается и ровно на
 *   эту величину тянет плашки за собой — крюки держат. Как только толчок
 *   распознан, зона ЗАПРЕЩАЕТ старшим контейнерам перехватывать жест
 *   (requestDisallowInterceptTouchEvent) — сжатие ДЕРЖИТСЯ, пока давим,
 *   без срывов; отпустил — оба слоя пружинят обратно. На прокрутку не влияет.
 * - Прокрутка ВВЕРХ по плашкам: плашки сходят с крюков и скользят поверх
 *   сцены сами по себе; сцена не деформируется; зона толчка прячется.
 * - Тяга ВНИЗ из покоя: перехватывает PullRefreshLayout; режим зависит от
 *   точки начала: по плашкам — едет вся конструкция; по сцене — сцена
 *   относительно плашек (см. PullRefreshLayout).
 * Резина на упорах — ШТАТНАЯ Android 12+ (overScrollMode always), на более
 * старых — never (без свечения).
 * Вибро-тики VIRTUAL_KEY на упорах, стрелки-подсказки (видны с первого
 * запуска: пересчёт при смене размеров), живой дрейф иконок обеих лент —
 * только на видимой странице активного приложения.
 * Мини-строка: цифра крупно + единица мелко (spannable bigSmall).
 * Шапка: регион мелко → город крупно → район мелко → температура.
 * Edge-to-edge: шапка = 320dp + строка состояния; спейсер и зона толчка
 * получают ту же высоту; низ страницы учитывает жестовую полосу.
 * ЗАДАЧА НА ПОТОМ (этап настроек): регулятор прозрачности плашек.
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
        private val pushCap = 28f * binding.root.resources.displayMetrics.density
        private val pushSlop = ViewConfiguration.get(binding.root.context).scaledTouchSlop

        init {
            setupScrollHaptics()
            setupInsets()
            setupScenePush()
        }

        /**
         * Системные отступы: шапка = 320dp + строка состояния; спейсер крюков
         * и зона толчка получают ту же высоту; текст ниже иконок; низ — жестовая полоса.
         */
        private fun setupInsets() {
            val dens = binding.root.resources.displayMetrics.density
            val baseHeader = (320f * dens).toInt()
            val baseTextTop = (6f * dens).toInt()
            ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
                val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
                val target = baseHeader + bars.top
                val hb = binding.headerBlock
                if (hb.layoutParams.height != target) {
                    hb.layoutParams.height = target
                    hb.layoutParams = hb.layoutParams
                }
                val sp = binding.cardsSpacer
                if (sp.layoutParams.height != target) {
                    sp.layoutParams.height = target
                    sp.layoutParams = sp.layoutParams
                }
                val zn = binding.sceneTouchZone
                if (zn.layoutParams.height != target) {
                    zn.layoutParams.height = target
                    zn.layoutParams = zn.layoutParams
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
         * Толчок ВВЕРХ по сцене из покоя: сцена сжимается (pivot верх) и ровно
         * на величину сжатия тянет плашки (translationY = -push) — крюки держат.
         * Распознав толчок (dy < -slop), зона запрещает старшим перехватывать
         * жест до отпускания — сжатие ДЕРЖИТСЯ, пока давим, без срывов.
         * Значение сглаживается (низкочастотный фильтр) от дрожания пальца.
         * Отпустил — оба слоя пружинят обратно. Прокрутку не трогает.
         */
        private fun setupScenePush() {
            val zone = binding.sceneTouchZone
            val scene = binding.headerBlock
            val cards = binding.cardsDeck
            var downY = 0f
            var pushing = false
            var disallowed = false
            var capTicked = false
            var push = 0f
            zone.setOnTouchListener { _, ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downY = ev.y
                        pushing = false
                        disallowed = false
                        capTicked = false
                        push = 0f
                        applyPush(0f, scene, cards)
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dy = ev.y - downY
                        if (!pushing && dy < -pushSlop) {
                            pushing = true
                            disallowed = true
                            zone.parent?.requestDisallowInterceptTouchEvent(true)
                        }
                        if (pushing) {
                            val target = if (dy < 0f) {
                                val t = -dy
                                pushCap * (1f - 1f / (1f + t / pushCap))
                            } else 0f
                            // Сглаживание: держим сжатие, пока давим; без срывов.
                            push += (target - push) * 0.35f
                            applyPush(push, scene, cards)
                            if (push >= pushCap * 0.98f && !capTicked) {
                                capTicked = true
                                triggerEdgeHaptic()
                            }
                        }
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        if (disallowed) {
                            disallowed = false
                            zone.parent?.requestDisallowInterceptTouchEvent(false)
                        }
                        if (pushing) {
                            pushing = false
                            push = 0f
                            scene.animate().scaleY(1f)
                                .setDuration(300L)
                                .setInterpolator(OvershootInterpolator(1.2f))
                                .start()
                            cards.animate().translationY(0f)
                                .setDuration(300L)
                                .setInterpolator(OvershootInterpolator(1.2f))
                                .start()
                        }
                        true
                    }
                    else -> false
                }
            }
        }

        private fun applyPush(push: Float, scene: View, cards: View) {
            if (scene.height <= 0) return
            if (scene.pivotY != 0f) scene.pivotY = 0f
            scene.scaleY = 1f - push / scene.height
            cards.translationY = -push
        }

        /**
         * Лёгкий чёткий тик на краю прокрутки — системный UI-канал.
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
         * Вибро-тики на упорах + штатная резина Android 12+.
         * Стрелка пересчитывается при смене размеров (видна с первого запуска).
         * Зона толчка сцены живёт только в покое (scrollY == 0).
         */
        private fun setupScrollHaptics() {
            if (scrollListenersAttached) return
            scrollListenersAttached = true
            val rubber = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                View.OVER_SCROLL_ALWAYS
            } else {
                View.OVER_SCROLL_NEVER
            }
            binding.scrollContent.overScrollMode = rubber
            binding.hourlyScroll.overScrollMode = rubber
            binding.dailyScroll.overScrollMode = rubber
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
                    if (isLeft && !leftNotified) { haptic(); leftNotified = true }
                    else if (!isLeft) leftNotified = false
                    if (isRight && !rightNotified) { haptic(); rightNotified = true }
                    else if (!isRight) rightNotified = false
                    refreshHint(hsv, hint)
                }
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
                    if (isTop && !topNotified) { haptic(); topNotified = true }
                    else if (!isTop) topNotified = false
                    if (isBottom && !bottomNotified) { haptic(); bottomNotified = true }
                    else if (!isBottom) bottomNotified = false
                    // Плашки сошли с крюков — зона толчка сцены не нужна.
                    binding.sceneTouchZone.visibility = if (isTop) View.VISIBLE else View.GONE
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
