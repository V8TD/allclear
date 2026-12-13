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
Страницы городов. ПОСЛЕ РАЗДЕЛЕНИЯ: здесь только каркас страниц и шапка/астрономия.
Вынесено дословно (поведение не меняется):
- AqiCardBinder — карточка воздуха (бинд, легенда, геометрия, время города);
- MiniRowBinder — мини-строка под шапкой;
- PageScrollRig — крюки, тяга сцены, insets, вибро, подсказки, пробег солнца;
- HourlyColumnsBuilder — колонки почасовой ленты с маркерами.
Роли карточек: три точки перед названием = меню ролей; занятая роль = обмен;
порядок в card_slots; textAsOf всегда последний.
Надпись погоды в шапке — из словаря ru/en; сцена при неизвестном направлении (-1)
получает 0.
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

    inner class PageHolder(val binding: PageCityBinding) :
        RecyclerView.ViewHolder(binding.root) {

        val tilesAdapter = DetailTilesAdapter(context)
        private val prefs = context.getSharedPreferences("allclear_settings", Context.MODE_PRIVATE)
        private var lastData: WeatherData? = null
        private val rig = PageScrollRig(binding)
        private val aqiCard = AqiCardBinder(context, binding)
        private val miniRow = MiniRowBinder(context, binding) { miniRow.apply(lastData) }

        /** Порядок ролей карточек по умолчанию (AQI после ежедневной, как WM8). */
        private val cardRoleKeys = listOf("hourly", "daily", "aqi", "details", "astronomy")

        init {
            rig.setup()
            miniRow.setup()
            setupCardChoosers()
            aqiCard.setup()
            ensureCardOrder()
            binding.aqiUnits.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                aqiCard.align()
            }
            binding.aqiRingCaption.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                aqiCard.align()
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
                miniRow.apply(null)
                b.sceneView.setWeather(3200, true, 0.0, 0)
                b.hourlyStrip.setData(emptyList())
                b.dailyStrip.setData(emptyList())
                b.sunArcView.setSunTimes(0L, 0L)
                tilesAdapter.submit(null)
                bindAstronomy(null)
                aqiCard.bind(null)
                b.textAsOf.text = diagnosticText ?: ""
                b.root.post { rig.syncHeaderHeight(); aqiCard.align() }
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
            miniRow.apply(data)
            // Сцена не знает про метку -1: при неизвестном направлении даём 0.
            b.sceneView.setWeather(
                data.conditionCode, day, data.windSpeed,
                data.windDirection.takeIf { it >= 0 } ?: 0
            )
            b.hourlyStrip.setData(HourlyColumnsBuilder.build(context, data))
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
            aqiCard.bind(data)
            val asOfTime = if (data.observationTime > 0) data.observationTime
            else System.currentTimeMillis()
            b.textAsOf.text = context.getString(
                R.string.as_of,
                WeatherFormat.shortDate(asOfTime) + ", " + WeatherFormat.time(asOfTime)
            )
            b.root.post { rig.syncHeaderHeight(); aqiCard.align() }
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
