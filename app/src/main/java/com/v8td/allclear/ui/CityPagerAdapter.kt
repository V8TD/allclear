package com.v8td.allclear.ui

import android.content.Context
import android.content.res.ColorStateList
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.PopupMenu
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.v8td.allclear.R
import com.v8td.allclear.data.City
import com.v8td.allclear.data.WeatherData
import com.v8td.allclear.databinding.PageCityBinding
import com.v8td.allclear.util.WeatherFormat
import java.util.Calendar

/**
 * Страницы городов. ПОСЛЕ РАЗДЕЛЕНИЯ: здесь только каркас страниц и шапка/астрономия.
 * Вынесено дословно (поведение не меняется):
 * AqiCardBinder — карточка воздуха (бинд, легенда, фикс-геометрия, время города);
 * MiniRowBinder — мини-строка под шапкой;
 * PageScrollRig — крюки, тяга сцены, insets, вибро, подсказки, пробег солнца;
 * HourlyColumnsBuilder — колонки почасовой ленты с маркерами.
 * РАЗДЕЛЕНИЕ page_city.xml: пять карточек уехали в отдельные файлы разметки и
 * подключены через include; адреса стали на уровень глубже:
 * binding.cardHourly.hourlyStrip, binding.cardAstronomy.sunArcView и т.д.
 * Геометрия AQI больше НЕ выравнивается замерами: слушателей layout на «Единицы»
 * и подпись нет, отступы ставит AqiCard.setup() один раз (константы).
 * Роли карточек: три точки перед названием = меню ролей; занятая роль = обмен;
 * порядок в card_slots; textAsOf всегда последний.
 * ШАПКА: полное имя погоды по WMO (градации); ленты/иконки/сцена — короткие имена.
 * ДВЕ РАЗНЫЕ НАДПИСИ ВРЕМЕНИ:
 * «Обновлено …» = fetchedAt (когда МЫ получили данные: сеть или кэш), из загрузчика;
 * «По состоянию на …» = observationTime провайдера (расчёт/наблюдение, может быть старше).
 * hourlyColumns строится ОДИН раз и переиспользуется для ленты и сцены;
 * мм/ч первой колонки («Сейчас») уходит в сцену как precipMm.
 */
class CityPagerAdapter(
    private val context: Context
) : RecyclerView.Adapter<CityPagerAdapter.PageHolder>() {

    private val cities = mutableListOf<City>()
    private val weatherMap = mutableMapOf<String, WeatherData?>()
    private val fetchedAtMap = mutableMapOf<String, Long>()
    private val holders = mutableMapOf<Int, PageHolder>()
    private var activePosition = 0
    private var resumed = false
    private var diagnosticText: String? = null

    init { setHasStableIds(true) }

    fun submitCities(list: List<City>) {
        cities.clear(); cities.addAll(list); notifyDataSetChanged()
    }

    fun getCity(position: Int): City? = cities.getOrNull(position)

    fun updateWeather(cityId: String, data: WeatherData?, fetchedAt: Long = 0L) {
        weatherMap[cityId] = data
        if (fetchedAt > 0L) fetchedAtMap[cityId] = fetchedAt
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
            holder.binding.cardHourly.hourlyStrip.setAnimating(live)
            holder.binding.cardDaily.dailyStrip.setAnimating(live)
            if (live) holder.binding.cardAstronomy.sunArcView.replay()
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
        binding.cardDetails.detailsGrid.layoutManager = lm
        binding.cardDetails.detailsGrid.adapter = holder.tilesAdapter
        return holder
    }

    override fun onViewAttachedToWindow(holder: PageHolder) {
        super.onViewAttachedToWindow(holder)
        holders[holder.bindingAdapterPosition] = holder
        val live = holder.bindingAdapterPosition == activePosition && resumed
        holder.binding.sceneView.setRunning(live)
        holder.binding.cardHourly.hourlyStrip.setAnimating(live)
        holder.binding.cardDaily.dailyStrip.setAnimating(live)
    }

    override fun onViewDetachedFromWindow(holder: PageHolder) {
        val pos = holder.bindingAdapterPosition
        if (pos != RecyclerView.NO_POSITION) holders.remove(pos)
        holder.binding.sceneView.setRunning(false)
        holder.binding.cardHourly.hourlyStrip.setAnimating(false)
        holder.binding.cardDaily.dailyStrip.setAnimating(false)
        super.onViewDetachedFromWindow(holder)
    }

    override fun onBindViewHolder(holder: PageHolder, position: Int) {
        val city = cities[position]
        val data = weatherMap[city.id]
        holder.bind(city, data)
        holders[position] = holder
        val live = position == activePosition && resumed
        holder.binding.sceneView.setRunning(live)
        holder.binding.cardHourly.hourlyStrip.setAnimating(live)
        holder.binding.cardDaily.dailyStrip.setAnimating(live)
    }

    inner class PageHolder(val binding: PageCityBinding) :
        RecyclerView.ViewHolder(binding.root) {

        val tilesAdapter = DetailTilesAdapter(context)
        private val prefs = context.getSharedPreferences("allclear_settings", Context.MODE_PRIVATE)
        private var lastData: WeatherData? = null
        private val rig = PageScrollRig(binding)
        private val aqiCard = AqiCardBinder(context, binding.cardAqi)
        private val miniRow = MiniRowBinder(context, binding) { applyMiniRow(lastData) }

        private fun applyMiniRow(data: WeatherData?) {
            miniRow.apply(data)
        }

        /** Порядок ролей карточек по умолчанию (AQI после ежедневной, как WM8). */
        private val cardRoleKeys = listOf("hourly", "daily", "aqi", "details", "astronomy")

        init {
            rig.setup()
            miniRow.setup()
            setupCardChoosers()
            aqiCard.setup()
            ensureCardOrder()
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
            "hourly" -> binding.cardHourly.root
            "daily" -> binding.cardDaily.root
            "aqi" -> binding.cardAqi.root
            "details" -> binding.cardDetails.root
            else -> binding.cardAstronomy.root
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
                binding.cardHourly.headerHourly to "hourly",
                binding.cardDaily.headerDaily to "daily",
                binding.cardAqi.headerAqi to "aqi",
                binding.cardDetails.headerDetails to "details",
                binding.cardAstronomy.headerAstronomy to "astronomy"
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
                applyMiniRow(null)
                b.sceneView.setWeather(3200, true, 0.0, 0)
                b.cardHourly.hourlyStrip.setData(emptyList())
                b.cardDaily.dailyStrip.setData(emptyList())
                b.cardAstronomy.sunArcView.setSunTimes(0L, 0L)
                tilesAdapter.submit(null)
                bindAstronomy(null)
                aqiCard.bind(null)
                b.textAsOf.text = diagnosticText ?: ""
                b.root.post { rig.syncHeaderHeight() }
                return
            }
            val day = isDayNow(data)
            b.textBigTemp.text = WeatherFormat.temp(context, data.temperature)
            // ШАПКА: полное имя по WMO (градации); при null — короткое.
            b.textCondition.text = WeatherIcons.conditionNameDetailed(
                context, data.conditionCode, data.wmoCode
            )
            b.textFeelsLike.text = context.getString(R.string.feels_like) + " " +
                WeatherFormat.temp(context, data.feelsLike)
            // «Обновлено» = когда МЫ получили данные (сеть или кэш), не время провайдера.
            val fetchedAt = fetchedAtMap[city.id] ?: 0L
            b.textUpdated.text = WeatherFormat.updatedAgo(
                context,
                if (fetchedAt > 0L) fetchedAt else System.currentTimeMillis()
            )
            applyMiniRow(data)
            // Колонки почасовой ленты строим ОДИН раз: лента + мм/ч для сцены.
            val hourlyColumns = HourlyColumnsBuilder.build(context, data)
            b.sceneView.setWeather(
                data.conditionCode, day, data.windSpeed,
                data.windDirection.takeIf { it >= 0 } ?: 0,
                hourlyColumns.firstOrNull()?.mm ?: 0.0
            )
            b.cardHourly.hourlyStrip.setData(hourlyColumns)
            b.cardDaily.dailyStrip.setData(data.dailyForecast.map { d ->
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
            aqiCard.bind(data)
            // «По состоянию на» = время расчёта/наблюдения провайдера.
            val asOfTime = if (data.observationTime > 0) data.observationTime
            else System.currentTimeMillis()
            b.textAsOf.text = context.getString(
                R.string.as_of,
                WeatherFormat.shortDate(asOfTime) + ", " + WeatherFormat.time(asOfTime)
            )
            b.root.post { rig.syncHeaderHeight() }
        }

        private fun bindAstronomy(data: WeatherData?) {
            val b = binding
            if (data == null) {
                b.cardAstronomy.textDayLength.text = ""
                b.cardAstronomy.textMoonPhase.text = WeatherFormat.moonPhaseName(context)
                b.cardAstronomy.moonView.setPhase(WeatherFormat.moonIllumination(), waxing = true)
                b.cardAstronomy.sunArcView.setSunTimes(0L, 0L)
                return
            }
            b.cardAstronomy.textDayLength.text = context.getString(R.string.day_length) + ": " +
                WeatherFormat.dayLength(context, data.sunrise, data.sunset)
            b.cardAstronomy.textMoonPhase.text = WeatherFormat.moonPhaseName(context)
            val phaseIndex = WeatherFormat.moonPhaseIndex()
            b.cardAstronomy.moonView.setPhase(
                WeatherFormat.moonIllumination(), waxing = phaseIndex in 1..3
            )
            b.cardAstronomy.sunArcView.setSunTimes(data.sunrise, data.sunset)
            b.cardAstronomy.sunArcView.replay()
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
