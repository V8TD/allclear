package com.v8td.allclear.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.shapes.RoundRectShape
import android.os.Build
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.ImageSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.OvershootInterpolator
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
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
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.max
import kotlin.math.roundToInt

/**
Страницы городов. ДВА СЛОЯ + КРЮКИ + УМНАЯ ШАПКА + настраиваемая мини-строка.
Плитки: ветер на всю ширину (span 2), остальные 2 колонки.
Маркеры восхода/заката: только БУДУЩИЕ, по всем суткам прогноза в 24-часовом окне.
Астрономия: пробег солнца при возврате карточки в поле зрения и при смене города.
РОЛИ КАРТОЧЕК: три точки перед названием = меню ролей; занятая роль = обмен местами;
порядок в card_slots; textAsOf всегда последний.
AQI: карточка ВСЕГДА видна; верх кольца = верх содержимого карточки.
ГЕОМЕТРИЯ AQI (как в эталоне 0001): «Единицы:…» стоит на штатном месте (8dp под
таблицей) и НЕ двигается по вертикали; ПОДПИСЬ под кольцом сдвигается так, чтобы её
вторая строка («воздуха») легла на базовую линию «Единицы». Отступ подписи считается
ФОРМУЛОЙ один раз (может быть отрицательным — подпись вплотную к дуге), НЕ
накапливается → не «уплывает».
ГОРИЗОНТАЛЬ «Единицы»: ширина = ВИДИМАЯ часть таблицы (от левого края PM2.5 до
правого края последнего числа O₃/PM10/SO₂, по фактическому тексту чисел), текст по
центру этой ширины. Всё задаётся В КОДЕ — page_city.xml не участвует и не «плывёт».
Тап по кольцу/категории/подписи = легенда.
Время AQI в поясе города; надпись шапки из словаря ru/en; цвета AQI из colors.xml;
CO целым (µg/m³). Сцена при неизвестном направлении (-1) получает 0.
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

    init { setHasStableIds(true) }

    fun submitCities(list: List<City>) {
        cities.clear(); cities.addAll(list); notifyDataSetChanged()
    }

    fun getCity(position: Int): City? = cities.getOrNull(position)

    fun updateWeather(cityId: String, data: WeatherData?) {
        weatherMap[cityId] = data
        val index = cities.indexOfFirst { it.id == cityId }
        if (index >= 0) notifyItemChanged(index)
    }

    fun canCurrentPageScrollUp(): Boolean {
        val holder = holders[activePosition] ?: return false
        return holder.binding.scrollContent.canScrollVertically(-1)
    }

    fun setActivePage(position: Int, isResumed: Boolean) {
        activePosition = position
        resumed = isResumed
        holders.values.forEach { holder ->
            val pos = holder.bindingAdapterPosition
            val live = pos == position && isResumed
            holder.binding.sceneView.setRunning(live)
            holder.binding.hourlyStrip.setAnimating(live)
            holder.binding.dailyStrip.setAnimating(live)
            if (live) holder.binding.sunArcView.replay()
        }
    }

    fun setDiagnostic(text: String?) {
        diagnosticText = text
        val holder = holders[activePosition] ?: return
        holder.binding.textAsOf.text = text ?: ""
    }

    override fun getItemCount(): Int = cities.size

    override fun getItemId(position: Int): Long = cities[position].id.hashCode().toLong()

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageHolder {
        val binding = PageCityBinding.inflate(LayoutInflater.from(context), parent, false)
        val holder = PageHolder(binding)
        val lm = GridLayoutManager(context, 2)
        lm.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
            override fun getSpanSize(position: Int): Int = if (position == 0) 2 else 1
        }
        binding.detailsGrid.layoutManager = lm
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
        val pos = holder.bindingAdapterPosition
        if (pos != RecyclerView.NO_POSITION) holders.remove(pos)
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

    private fun buildHourlyColumns(data: WeatherData): List<HourlyColumn> {
        val hours = data.hourlyForecast
        if (hours.isEmpty()) return emptyList()
        val start = hours.first().time
        val end = hours.last().time
        val now = System.currentTimeMillis()
        val points = ArrayList<Triple<Long, Int, HourlyForecast?>>()
        for (h in hours) points.add(Triple(h.time, 0, h))
        // Маркеры: только БУДУЩИЕ восходы/закаты в окне (прошедшие не показываем).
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

    inner class PageHolder(val binding: PageCityBinding) :
        RecyclerView.ViewHolder(binding.root) {

        val tilesAdapter = DetailTilesAdapter(context)
        private var scrollListenersAttached = false
        private val pushCap = 28f * binding.root.resources.displayMetrics.density
        private val pushSlop = ViewConfiguration.get(binding.root.context).scaledTouchSlop
        private val prefs = context.getSharedPreferences("allclear_settings", Context.MODE_PRIVATE)
        private var lastData: WeatherData? = null
        private var statusInset = 0
        private var astronomyWasVisible = false
        private val visibleRect = Rect()
        private val miniTiles = arrayOf(
            binding.miniTile0, binding.miniTile1, binding.miniTile2, binding.miniTile3
        )
        private val miniLabels = arrayOf(
            binding.miniLabel0, binding.miniLabel1, binding.miniLabel2, binding.miniLabel3
        )
        private val miniValues = arrayOf(
            binding.miniValue0, binding.miniValue1, binding.miniValue2, binding.miniValue3
        )

        /** Порядок ролей карточек по умолчанию (AQI после ежедневной, как WM8). */
        private val cardRoleKeys = listOf("hourly", "daily", "aqi", "details", "astronomy")

        init {
            setupScrollHaptics()
            setupInsets()
            setupScenePush()
            setupMiniChooser()
            setupCardChoosers()
            setupAqiInfo()
            ensureCardOrder()
            syncPushZone()
            binding.headerText.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                syncHeaderHeight()
            }
            binding.miniRow.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                syncHeaderHeight()
                syncPushZone()
            }
            binding.aqiUnits.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                alignAqiColumn()
            }
            binding.aqiRingCaption.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                alignAqiColumn()
            }
        }

        private fun cardKeys(): MutableList<String> {
            val raw = prefs.getString("card_slots", null)
                ?: cardRoleKeys.joinToString(",")
            val seen = LinkedHashSet<String>()
            for (p in raw.split(",")) {
                val k = p.trim()
                if (k in cardRoleKeys) seen.add(k)
            }
            for (k in cardRoleKeys) seen.add(k)
            return seen.toMutableList()
        }

        private fun saveCardKeys(list: List<String>) {
            prefs.edit().putString("card_slots", list.joinToString(",")).apply()
        }

        private fun cardView(key: String): View = when (key) {
            "hourly" -> binding.cardHourly
            "daily" -> binding.cardDaily
            "aqi" -> binding.cardAqi
            "details" -> binding.cardDetails
            else -> binding.cardAstronomy
        }

        private fun roleLabel(key: String): String = context.getString(
            when (key) {
                "hourly" -> R.string.hourly_forecast
                "daily" -> R.string.daily_forecast
                "aqi" -> R.string.aqi_title
                "details" -> R.string.details
                else -> R.string.astronomy
            }
        )

        /** Ставит карточки в порядке card_slots; textAsOf остаётся последним. */
        private fun ensureCardOrder() {
            val keys = cardKeys()
            for (i in keys.indices) {
                val v = cardView(keys[i])
                val target = 1 + i
                if (binding.cardsDeck.indexOfChild(v) != target) {
                    binding.cardsDeck.removeView(v)
                    binding.cardsDeck.addView(v, target)
                }
            }
        }

        /** Три точки перед названием + тап по названию = меню ролей; занятая роль = обмен. */
        private fun setupCardChoosers() {
            val dens = binding.root.resources.displayMetrics.density
            val headers = listOf(
                binding.headerHourly to "hourly",
                binding.headerDaily to "daily",
                binding.headerAqi to "aqi",
                binding.headerDetails to "details",
                binding.headerAstronomy to "astronomy"
            )
            for ((header, key) in headers) {
                header.setCompoundDrawablesRelativeWithIntrinsicBounds(
                    R.drawable.ic_card_menu, 0, 0, 0
                )
                header.compoundDrawablePadding = (6f * dens).toInt()
                header.setCompoundDrawableTintList(
                    ColorStateList.valueOf(context.getColor(R.color.card_header_text))
                )
                header.setOnClickListener { anchor ->
                    val slot = binding.cardsDeck.indexOfChild(cardView(key)) - 1
                    if (slot < 0) return@setOnClickListener
                    val keys = cardKeys()
                    val popup = PopupMenu(context, anchor)
                    // Заголовок меню: у PopupMenu нет setHeaderTitle → приглушённая строка.
                    val titleItem = popup.menu.add(0, 999, 0, R.string.card_role_title)
                    titleItem.isEnabled = false
                    for ((n, k) in cardRoleKeys.withIndex()) {
                        val item = popup.menu.add(0, n, n + 1, roleLabel(k))
                        item.isEnabled = k != keys[slot]
                    }
                    popup.setOnMenuItemClickListener { item ->
                        if (item.itemId == 999) return@setOnMenuItemClickListener true
                        val chosen = cardRoleKeys[item.itemId]
                        val cur = cardKeys()
                        val from = cur.indexOf(chosen)
                        if (from >= 0 && from != slot) {
                            val tmp = cur[from]
                            cur[from] = cur[slot]
                            cur[slot] = tmp
                            saveCardKeys(cur)
                            ensureCardOrder()
                            anchor.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        }
                        true
                    }
                    popup.show()
                }
            }
        }

        /** Тап по кольцу / слову категории / подписи под кольцом = легенда шкалы. */
        private fun setupAqiInfo() {
            val click = View.OnClickListener { showAqiScale() }
            binding.aqiRing.setOnClickListener(click)
            binding.aqiCategory.setOnClickListener(click)
            binding.aqiRingCaption.setOnClickListener(click)
            binding.aqiRing.contentDescription = context.getString(R.string.aqi_scale_title)
        }

        /**
         * Правый край ВИДИМОЙ части таблицы в пикселях: максимум по всем шести
         * значениям (левый край значения + ширина его фактического текста).
         * Левый край таблицы = 0 (лейблы PM2.5/NO₂/CO начинаются с нуля столбика).
         */
        private fun tableInkRight(): Int {
            val b = binding
            var right = 0f
            for (tv in arrayOf(b.aqiPm25, b.aqiNo2, b.aqiCo, b.aqiPm10, b.aqiSo2, b.aqiO3)) {
                val w = tv.paint.measureText(tv.text.toString())
                right = maxOf(right, tv.left + w)
            }
            return right.toInt()
        }

        /**
         * Геометрия AQI — как в эталоне 0001, одним расчётом, без накопления:
         * 1) «Единицы:…» по вертикали стоит на штатных 8dp под таблицей (не двигаем);
         *    по горизонтали ширина = видимая часть таблицы (tableInkRight), текст по
         *    центру этой ширины (gravity задаётся здесь, в коде; page_city не участвует).
         * 2) ПОДПИСЬ под кольцом получает отступ, вычисленный ФОРМУЛОЙ:
         *    отступ = (базовая линия «Единицы» в координатах строки)
         *             − (высота кольца) − (базовая линия 2-й строки подписи).
         *    Отступ может быть отрицательным: подпись садится вплотную к дуге,
         *    а «воздуха» ложится ровно на линию «Единицы». Значение присваивается
         *    АБСОЛЮТНО (не «+=») → повторные проходы layout не «уплывают».
         * Обе колонки прижаты к верху строки (gravity top) → локальных top/baseline
         * достаточно, экранные координаты не нужны.
         */
        private fun alignAqiColumn() {
            val b = binding
            val dens = b.root.resources.displayMetrics.density
            val units = b.aqiUnits
            val uLp = units.layoutParams as? LinearLayout.LayoutParams ?: return
            var unitsChanged = false
            val ink = tableInkRight()
            if (ink > 0 && uLp.width != ink) {
                uLp.width = ink
                unitsChanged = true
            }
            if (units.gravity != Gravity.CENTER_HORIZONTAL) {
                units.gravity = Gravity.CENTER_HORIZONTAL
            }
            val uDefault = (8f * dens).toInt()
            if (uLp.topMargin != uDefault) {
                uLp.topMargin = uDefault
                unitsChanged = true
            }
            if (unitsChanged) units.layoutParams = uLp

            val cap = b.aqiRingCaption
            val layout = cap.layout ?: return
            if (layout.lineCount < 2) return
            if (units.height == 0 || cap.height == 0 || b.aqiRing.height == 0) return
            val unitsLine = units.top + units.baseline
            val target = unitsLine - b.aqiRing.height - layout.getLineBaseline(1)
            val cLp = cap.layoutParams as? LinearLayout.LayoutParams ?: return
            if (cLp.topMargin != target) {
                cLp.topMargin = target
                cap.layoutParams = cLp
            }
        }

        /** Цветной квадратик для легенды (скруглённый, размер в px). */
        private fun colorSquare(size: Int, color: Int): ShapeDrawable {
            val radii = FloatArray(8) { 3f * context.resources.displayMetrics.density }
            return ShapeDrawable(RoundRectShape(radii, null, null)).apply {
                paint.color = color
                intrinsicWidth = size
                intrinsicHeight = size
                setBounds(0, 0, size, size)
            }
        }

        /** Легенда: цветные квадратики + белый текст на тёмном фоне. Цвета — из colors.xml. */
        private fun showAqiScale() {
            val dens = context.resources.displayMetrics.density
            val sq = (12f * dens).toInt()
            val sb = SpannableStringBuilder()
            val title = context.getString(R.string.aqi_scale_title)
            sb.append(title).append("\n\n")
            sb.setSpan(StyleSpan(Typeface.BOLD), 0, title.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.setSpan(RelativeSizeSpan(1.15f), 0, title.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            fun row(range: String, nameRes: Int, meanRes: Int, color: Int) {
                val sqStart = sb.length
                sb.append(' ')
                sb.setSpan(
                    ImageSpan(colorSquare(sq, color), ImageSpan.ALIGN_CENTER),
                    sqStart, sqStart + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
                sb.append(' ')
                val headStart = sb.length
                sb.append(range).append(" · ").append(context.getString(nameRes))
                sb.setSpan(
                    StyleSpan(Typeface.BOLD), headStart, sb.length,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
                sb.append(" — ").append(context.getString(meanRes)).append('\n')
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
            val dialog = AlertDialog.Builder(context)
                .setMessage(sb)
                .setPositiveButton(android.R.string.ok, null)
                .create()
            dialog.window?.setBackgroundDrawable(
                GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 16f * dens
                    setColor(context.getColor(R.color.card_background))
                }
            )
            dialog.show()
            dialog.findViewById<TextView>(android.R.id.message)
                ?.setTextColor(0xFFFFFFFF.toInt())
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                ?.setTextColor(context.getColor(R.color.accent_blue))
        }

        private fun syncHeaderHeight() {
            val dens = binding.root.resources.displayMetrics.density
            val base = (320f * dens).toInt() + statusInset
            val gap = (10f * dens).toInt()
            val miniBottom = (8f * dens).toInt()
            val needed = binding.headerText.height + binding.miniRow.height + gap + miniBottom
            val target = max(base, needed)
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
            binding.scrollContent.passThroughBottom = target
        }

        private fun syncPushZone() {
            val top = binding.miniRow.top
            if (top <= 0) return
            val zn = binding.sceneTouchZone
            if (zn.layoutParams.height != top) {
                zn.layoutParams.height = top
                zn.layoutParams = zn.layoutParams
            }
        }

        private fun setupInsets() {
            val dens = binding.root.resources.displayMetrics.density
            val baseTextTop = (6f * dens).toInt()
            ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
                val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
                statusInset = bars.top
                val ht = binding.headerText
                ht.setPaddingRelative(
                    ht.paddingStart, bars.top + baseTextTop, ht.paddingEnd, ht.paddingBottom
                )
                v.setPadding(v.paddingLeft, v.paddingTop, v.paddingRight, bars.bottom)
                syncHeaderHeight()
                binding.root.post { syncPushZone() }
                insets
            }
            binding.root.post { ViewCompat.requestApplyInsets(binding.root) }
        }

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
            scene.scaleY = (1f - push / scene.height).coerceAtLeast(0f)
            cards.translationY = -push
        }

        private fun miniKeys(): List<String> {
            val raw = prefs.getString("mini_row_slots", null)
                ?: "wind,humidity,pressure,uv"
            val parts = raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }
            return (parts + listOf("wind", "humidity", "pressure", "uv")).take(4)
        }

        private fun miniLabel(key: String): String = when (key) {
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

        private fun setupMiniChooser() {
            val options = listOf(
                "wind", "humidity", "pressure", "uv", "visibility", "feels", "dew", "precip"
            )
            for (i in miniTiles.indices) {
                miniTiles[i].setOnLongClickListener { anchor ->
                    anchor.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    val keys = miniKeys()
                    val popup = PopupMenu(context, anchor)
                    for ((n, key) in options.withIndex()) {
                        popup.menu.add(0, n, n, miniLabel(key))
                    }
                    popup.setOnMenuItemClickListener { item ->
                        val chosen = options[item.itemId]
                        val updated = keys.toMutableList()
                        updated[i] = chosen
                        prefs.edit().putString("mini_row_slots", updated.joinToString(",")).apply()
                        applyMini(lastData)
                        true
                    }
                    popup.show()
                    true
                }
            }
        }

        private fun applyMini(data: WeatherData?) {
            val keys = miniKeys()
            for (i in 0..3) {
                val key = keys[i]
                val label: TextView = miniLabels[i]
                val value: TextView = miniValues[i]
                if (data == null) {
                    label.text = miniLabel(key)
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
                        label.text = miniLabel(key)
                        val s = WeatherFormat.percent(data.humidity)
                        value.text = bigSmall(s.dropLast(1), s.takeLast(1))
                    }
                    "pressure" -> {
                        label.text = miniLabel(key)
                        val s = WeatherFormat.pressure(context, data.pressure)
                        value.text = bigSmall(s.substringBefore(' '), s.substringAfter(' ', ""))
                    }
                    "feels" -> {
                        label.text = miniLabel(key)
                        val s = WeatherFormat.temp(context, data.feelsLike)
                        value.text = bigSmall(s.dropLast(1), s.takeLast(1))
                    }
                    "uv" -> {
                        label.text = miniLabel(key)
                        value.text = data.uvIndex?.roundToInt()?.toString() ?: WeatherFormat.DASH
                    }
                    "visibility" -> {
                        label.text = miniLabel(key)
                        val s = WeatherFormat.visibility(context, data.visibility)
                        value.text = bigSmall(s.substringBefore(' '), s.substringAfter(' ', ""))
                    }
                    "dew" -> {
                        label.text = miniLabel(key)
                        val s = WeatherFormat.dewPoint(context, data.dewPoint)
                        value.text = bigSmall(s.substringBefore(' '), s.substringAfter(' ', ""))
                    }
                    "precip" -> {
                        label.text = miniLabel(key)
                        val s = WeatherFormat.percent(data.precipitationProb)
                        value.text = bigSmall(s.dropLast(1), s.takeLast(1))
                    }
                    else -> {
                        label.text = miniLabel("wind")
                        value.text = bigSmall(WeatherFormat.DASH, "")
                    }
                }
            }
        }

        private fun triggerEdgeHaptic() {
            binding.root.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        }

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

        private fun checkAstronomyVisibility() {
            val card = binding.cardAstronomy
            if (card.height <= 0) return
            val vis = card.getGlobalVisibleRect(visibleRect) &&
                visibleRect.height() > card.height / 3
            if (vis && !astronomyWasVisible) binding.sunArcView.replay()
            astronomyWasVisible = vis
        }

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
                    binding.sceneTouchZone.visibility = if (isTop) View.VISIBLE else View.GONE
                    checkAstronomyVisibility()
                }
            }
            attachHorizontal(binding.hourlyScroll, binding.hourlyHint, binding.hourlyStrip)
            attachHorizontal(binding.dailyScroll, binding.dailyHint, binding.dailyStrip)
            attachVertical(binding.scrollContent)
        }

        private fun bigSmall(value: String, unit: String): CharSequence {
            if (unit.isEmpty()) return value
            val sb = SpannableStringBuilder(value)
            val start = sb.length
            sb.append(' ').append(unit)
            sb.setSpan(RelativeSizeSpan(0.62f), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            return sb
        }

        /** Категория US AQI: строка + цвет из colors.xml (один источник). */
        private fun aqiCategory(aqi: Int): Pair<Int, Int> = when {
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

        /** Пояс города: из utcOffsetSeconds провайдера; иначе пояс телефона. */
        private fun cityTimeZone(data: WeatherData?): TimeZone {
            val off = data?.utcOffsetSeconds ?: return TimeZone.getDefault()
            val abs = Math.abs(off)
            val sign = if (off < 0) "-" else "+"
            return TimeZone.getTimeZone(
                String.format(Locale.US, "GMT%s%02d:%02d", sign, abs / 3600, (abs % 3600) / 60)
            )
        }

        /** Время в поясе города (как восход/закат в плитках). 0 = неизвестно → прочерк. */
        private fun cityTime(ms: Long, data: WeatherData?): String {
            if (ms <= 0L) return WeatherFormat.DASH
            val sdf = SimpleDateFormat("HH:mm", Locale.getDefault())
            sdf.timeZone = cityTimeZone(data)
            return sdf.format(Date(ms))
        }

        /** Карточка ВСЕГДА видна: без данных = «Нет данных» + прочерки. CO — целое (µg/m³). */
        private fun bindAqi(data: WeatherData?) {
            val b = binding
            val aq = data?.airQuality
            b.cardAqi.visibility = View.VISIBLE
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
                return
            }
            b.aqiUpdated.text = if (aq.time > 0L) {
                context.getString(R.string.aqi_updated_at, cityTime(aq.time, data))
            } else ""
            val (catRes, color) = aqiCategory(aq.usAqi)
            b.aqiCategory.text = context.getString(catRes)
            b.aqiCategory.setTextColor(0xFFFFFFFF.toInt())
            b.aqiRing.setAqi(aq.usAqi, color)
            setPollutant(b.aqiPm25, aq.pm25, 0)
            setPollutant(b.aqiPm10, aq.pm10, 0)
            setPollutant(b.aqiNo2, aq.no2, 0)
            setPollutant(b.aqiSo2, aq.so2, 0)
            setPollutant(b.aqiCo, aq.co, 0)
            setPollutant(b.aqiO3, aq.o3, 0)
        }

        fun bind(city: City, data: WeatherData?) {
            val b = binding
            lastData = data
            ensureCardOrder()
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
                applyMini(null)
                b.sceneView.setWeather(3200, true, 0.0, 0)
                b.hourlyStrip.setData(emptyList())
                b.dailyStrip.setData(emptyList())
                b.sunArcView.setSunTimes(0L, 0L)
                tilesAdapter.submit(null)
                bindAstronomy(null)
                bindAqi(null)
                b.textAsOf.text = diagnosticText ?: ""
                b.root.post { syncHeaderHeight(); alignAqiColumn() }
                return
            }
            val day = isDayNow(data)
            b.textBigTemp.text = WeatherFormat.temp(context, data.temperature)
            // Надпись погоды — из словаря ru/en, а не из текста провайдера.
            b.textCondition.text = WeatherIcons.conditionName(context, data.conditionCode)
            b.textFeelsLike.text = context.getString(R.string.feels_like) + " " +
                WeatherFormat.temp(context, data.feelsLike)
            b.textUpdated.text = WeatherFormat.updatedAgo(
                context,
                if (data.observationTime > 0) data.observationTime else System.currentTimeMillis()
            )
            applyMini(data)
            // Сцена не знает про метку -1: при неизвестном направлении даём 0.
            b.sceneView.setWeather(
                data.conditionCode, day, data.windSpeed,
                data.windDirection.takeIf { it >= 0 } ?: 0
            )
            b.hourlyStrip.setData(buildHourlyColumns(data))
            b.dailyStrip.setData(data.dailyForecast.map { d ->
                DailyColumn(
                    day = WeatherFormat.dayLabel(context, d.date),
                    date = WeatherFormat.shortDate(d.date),
                    desc = WeatherIcons.conditionName(context, d.conditionCode),
                    iconRes = WeatherIcons.iconFor(d.conditionCode, true),
                    max = d.tempMax,
                    min = d.tempMin,
                    prob = if (d.precipProb >= 0) d.precipProb else null,
                    code = d.conditionCode,
                    windMs = d.windSpeed,
                    windDir = d.windDirection,
                    mm = d.precipMm
                )
            })
            tilesAdapter.submit(data)
            bindAstronomy(data)
            bindAqi(data)
            val asOfTime = if (data.observationTime > 0) data.observationTime
            else System.currentTimeMillis()
            b.textAsOf.text = context.getString(
                R.string.as_of,
                WeatherFormat.shortDate(asOfTime) + ", " + WeatherFormat.time(asOfTime)
            )
            b.root.post { syncHeaderHeight(); alignAqiColumn() }
        }

        private fun bindAstronomy(data: WeatherData?) {
            val b = binding
            if (data == null) {
                b.textDayLength.text = ""
                b.textMoonPhase.text = WeatherFormat.moonPhaseName(context)
                b.moonView.setPhase(WeatherFormat.moonIllumination(), waxing = true)
                b.sunArcView.setSunTimes(0L, 0L)
                return
            }
            b.textDayLength.text = context.getString(R.string.day_length) + ": " +
                WeatherFormat.dayLength(context, data.sunrise, data.sunset)
            b.textMoonPhase.text = WeatherFormat.moonPhaseName(context)
            val phaseIndex = WeatherFormat.moonPhaseIndex()
            b.moonView.setPhase(WeatherFormat.moonIllumination(), waxing = phaseIndex in 1..3)
            b.sunArcView.setSunTimes(data.sunrise, data.sunset)
            b.sunArcView.replay()
        }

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
