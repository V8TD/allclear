package com.v8td.allclear.ui

import android.Manifest
import android.graphics.Color
import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.PopupMenu
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import androidx.lifecycle.lifecycleScope
import com.v8td.allclear.R
import com.v8td.allclear.data.City
import com.v8td.allclear.data.CityStore
import com.v8td.allclear.data.WeatherRepository
import com.v8td.allclear.databinding.ActivityMainBinding
import com.v8td.allclear.util.AppSettings
import com.v8td.allclear.util.LocationHelper
import com.v8td.allclear.worker.WorkScheduler
import kotlinx.coroutines.launch

/**
 * Главный экран: страницы городов (свайп), потянуть-обновить, живая сцена.
 * Полная причина отсутствия данных показывается ВНИЗУ страницы (многострочно),
 * тост — короткий (HyperOS обрезает длинные тосты в одну строку).
 * Edge-to-edge: сцена шапки идёт подложкой под строку состояния (как WM8);
 * системные отступы розданы вручную: кнопки и полоса обновления — ниже иконок.
 * Кнопка обновления убрана (обновление — потягиванием); меню — «три точки».
 * FORCE-REFRESH ПРИ ОТКРЫТИИ: старт и возврат из фона грузят текущую страницу
 * с onOpen=true — кэш старше 10 минут обновляется из сети сразу.
 * МЕНЮ ИСТОЧНИКА: подменю «Источник погоды» с галочкой у текущего провайдера;
 * выбор сохраняет providerId и сразу принудительно обновляет текущую страницу.
 * METAR = наблюдение аэропорта (подписан «аэропорт»), прогноз доливается Open-Meteo.
 * МЕНЮ ПОДРОБНОСТИ: подменю «Строка под городом» (область/район/микрорайон/ничего);
 * выбор сохраняется и сразу переспрашивает имя авто-города (один запрос Nominatim).
 * ПОСЛЕ РАЗДЕЛЕНИЯ: здесь только каркас — инсеты, меню, старт геолокации,
 * жизненный цикл и фикс масштаба шрифта.
 * Вынесено дословно (поведение не меняется):
 * MainPagerController — привязка ViewPager2 и индикатор точек;
 * MainWeatherLoader — загрузка погоды с отменой job и тостами.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var cityStore: CityStore
    private lateinit var repository: WeatherRepository
    private lateinit var locationHelper: LocationHelper
    private lateinit var settings: AppSettings
    private lateinit var adapter: CityPagerAdapter
    private lateinit var pager: MainPagerController
    private lateinit var loader: MainWeatherLoader
    private var resumed = false

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val granted = result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            result[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            locateAndLoad()
        } else {
            showHint(getString(R.string.location_permission_needed))
        }
    }

    /**
     * Фикс масштаба системного шрифта: дизайн экрана нарисован под fontScale 1.0.
     * При системных 150–200% надписи раздувались и наезжали друг на друга
     * (Poco X3 NFC). Ограничиваем fontScale приложения сверху единицей:
     * размеры надписей больше не зависят от системной настройки,
     * а уменьшенный системный шрифт по-прежнему уважается.
     */
    override fun attachBaseContext(newBase: Context) {
        val config = Configuration(newBase.resources.configuration)
        config.fontScale = 1.0f
        super.attachBaseContext(newBase.createConfigurationContext(config))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Сцена под строкой состояния: окно не режет контент, отступы розданы вручную.
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        binding.rootLayout.fitsSystemWindows = false

        ViewCompat.setOnApplyWindowInsetsListener(binding.topBar) { v, insets ->
            val top = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top
            v.updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = top }
            insets
        }
        ViewCompat.setOnApplyWindowInsetsListener(binding.pullRefresh) { v, insets ->
            (v as PullRefreshLayout).topInset =
                insets.getInsets(WindowInsetsCompat.Type.statusBars()).top
            insets
        }

        // Обновление — только потягиванием; меню — одна кнопка «три точки» (WM8).
        binding.btnRefresh.visibility = View.GONE
        binding.btnMenu.setImageResource(R.drawable.ic_menu_dots)

        cityStore = CityStore(this)
        repository = WeatherRepository(this)
        locationHelper = LocationHelper(this)
        settings = AppSettings(this)
        adapter = CityPagerAdapter(this)
        loader = MainWeatherLoader(this, binding, adapter, repository, lifecycleScope)
        pager = MainPagerController(binding, adapter)
        pager.attach()
        pager.onPageSelectedListener = { position ->
            adapter.setActivePage(position, resumed)
            pager.updateIndicator(position)
            loader.loadWeatherForPage(position)
            loader.loadWeatherForPage(position + 1)
            loader.loadWeatherForPage(position - 1)
        }

        binding.pullRefresh.canScrollUp = { adapter.canCurrentPageScrollUp() }
        binding.pullRefresh.onRefresh = { loader.refreshCurrent(force = true) }

        binding.btnMenu.setOnClickListener { view ->
            PopupMenu(this, view).apply {
                menu.add(0, 1, 0, R.string.refresh)
                // Подменю источника: галочка у текущего, выбор = сразу принудительное обновление.
                val sources = listOf(
                    WeatherRepository.PROVIDER_OPEN_METEO to "Open-Meteo",
                    WeatherRepository.PROVIDER_MET_NORWAY to "MET Norway",
                    WeatherRepository.PROVIDER_METAR to getString(R.string.provider_metar),
                    WeatherRepository.PROVIDER_OWM to "OpenWeatherMap"
                )
                val current = repository.getSelectedProviderId()
                val sub = menu.addSubMenu(0, 3, 1, R.string.provider_source)
                for ((n, pair) in sources.withIndex()) {
                    val item = sub.add(1, 100 + n, n, pair.second)
                    item.isCheckable = true
                    item.isChecked = pair.first == current
                }
                sub.setGroupCheckable(1, true, true)
                // Подменю подробности строки под городом: галочка у текущего уровня.
                val detailOptions = listOf(
                    AppSettings.DETAIL_REGION to R.string.detail_region,
                    AppSettings.DETAIL_DISTRICT to R.string.detail_district,
                    AppSettings.DETAIL_NEIGHBOURHOOD to R.string.detail_neighbourhood,
                    AppSettings.DETAIL_NONE to R.string.detail_none
                )
                val currentDetail = settings.addressDetail
                val detailSub = menu.addSubMenu(0, 4, 2, R.string.address_detail_title)
                for ((n, pair) in detailOptions.withIndex()) {
                    val item = detailSub.add(2, 200 + n, n, pair.second)
                    item.isCheckable = true
                    item.isChecked = pair.first == currentDetail
                }
                detailSub.setGroupCheckable(2, true, true)
                menu.add(0, 2, 3, R.string.settings)
                setOnMenuItemClickListener { item ->
                    when {
                        item.itemId == 1 -> {
                            loader.refreshCurrent(force = true); true
                        }
                        item.itemId == 2 -> {
                            Toast.makeText(this@MainActivity, R.string.settings, Toast.LENGTH_SHORT).show()
                            true
                        }
                        item.itemId >= 200 -> {
                            val chosen = detailOptions[item.itemId - 200].first
                            if (chosen != settings.addressDetail) {
                                settings.addressDetail = chosen
                                applyAddressDetail(chosen)
                            }
                            true
                        }
                        item.itemId >= 100 -> {
                            val chosen = sources[item.itemId - 100].first
                            if (chosen != repository.getSelectedProviderId()) {
                                repository.setSelectedProvider(chosen)
                                loader.refreshCurrent(force = true)
                            }
                            true
                        }
                        else -> false
                    }
                }
                show()
            }
        }

        WorkScheduler.schedule(this)

        lifecycleScope.launch {
            val cities = cityStore.load()
            if (cities.isNotEmpty()) {
                showCities(cities)
                loader.loadWeatherForPage(binding.cityPager.currentItem, onOpen = true)
            } else if (settings.autoLocationEnabled) {
                if (locationHelper.hasPermission()) {
                    locateAndLoad()
                } else {
                    permissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                        )
                    )
                }
            } else {
                showHint(getString(R.string.location_unavailable))
            }
        }
    }

    private fun locateAndLoad() {
        showHint(getString(R.string.loading))
        lifecycleScope.launch {
            val coords = locationHelper.obtainAndSaveLocation()
            if (coords == null) {
                showHint(getString(R.string.location_unavailable))
                return@launch
            }
            val cityName = locationHelper.reverseGeocode(coords.first, coords.second)
                ?: getString(R.string.current_location)
            cityStore.upsertAutoCity(cityName, null, coords.first, coords.second)
            showCities(cityStore.getAll())
            loader.loadWeatherForPage(0)
        }
    }

    /**
     * Смена подробности строки под городом: один повторный запрос Nominatim
     * по сохранённым координатам авто-города; имя обновляется сразу, без переустановки.
     * Если авто-города нет или сеть не ответила — настройка сохранена,
     * применится при следующем определении.
     */
    private fun applyAddressDetail(detail: Int) {
        lifecycleScope.launch {
            val auto = cityStore.getAutoCity() ?: return@launch
            val name = locationHelper.reverseGeocode(auto.lat, auto.lon, detail = detail)
            if (name != null) {
                cityStore.upsertAutoCity(name, null, auto.lat, auto.lon)
                showCities(cityStore.getAll())
            }
        }
    }

    private fun showCities(cities: List<City>) {
        binding.emptyHint.visibility = View.GONE
        adapter.submitCities(cities)
        pager.buildIndicator(cities.size)
        adapter.setActivePage(binding.cityPager.currentItem, resumed)
    }

    private fun showHint(text: String) {
        binding.emptyHint.text = text
        binding.emptyHint.visibility = View.VISIBLE
    }

    // --- Жизненный цикл ---
    override fun onResume() {
        super.onResume()
        resumed = true
        adapter.setActivePage(binding.cityPager.currentItem, true)
        loader.loadWeatherForPage(binding.cityPager.currentItem, onOpen = true)
    }

    override fun onPause() {
        resumed = false
        adapter.setActivePage(binding.cityPager.currentItem, false)
        super.onPause()
    }
}
