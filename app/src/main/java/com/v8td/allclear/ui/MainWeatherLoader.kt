package com.v8td.allclear.ui

import android.widget.Toast
import com.v8td.allclear.R
import com.v8td.allclear.data.WeatherRepository
import com.v8td.allclear.databinding.ActivityMainBinding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Загрузка погоды для страниц (вынесено из MainActivity без изменения поведения).
 * По городу одновременно живёт один job (loadJobs): повторный запрос без force
 * игнорируется, с force — отменяет прежний.
 * Полная причина отсутствия данных показывается ВНИЗУ страницы (многострочно),
 * тост — короткий (HyperOS обрезает длинные тосты в одну строку).
 * Тосты: сеть недоступна / данные устарели — только для текущей страницы.
 */
class MainWeatherLoader(
    private val activity: MainActivity,
    private val binding: ActivityMainBinding,
    private val adapter: CityPagerAdapter,
    private val repository: WeatherRepository,
    private val scope: CoroutineScope
) {

    private val loadJobs = mutableMapOf<String, Job>()

    fun loadWeatherForPage(position: Int, force: Boolean = false) {
        val city = adapter.getCity(position) ?: return
        val existing = loadJobs[city.id]
        if (existing?.isActive == true) {
            if (!force) return
            existing.cancel()
        }
        val job = scope.launch {
            try {
                val result = repository.getWeather(city.lat, city.lon, forceRefresh = force)
                adapter.updateWeather(city.id, result.data)
                if (position == binding.cityPager.currentItem) {
                    binding.pullRefresh.finishRefresh()
                    // Полная причина — внизу страницы; тост короткий.
                    adapter.setDiagnostic(result.error)
                    if (result.data == null) {
                        Toast.makeText(activity, R.string.network_error, Toast.LENGTH_SHORT).show()
                    } else if (result.isStale) {
                        Toast.makeText(activity, R.string.stale_data_notice, Toast.LENGTH_SHORT).show()
                    }
                }
            } finally {
                if (loadJobs[city.id] === coroutineContext[Job]) loadJobs.remove(city.id)
            }
        }
        loadJobs[city.id] = job
    }

    fun refreshCurrent(force: Boolean) {
        val position = binding.cityPager.currentItem
        if (adapter.getCity(position) == null) {
            binding.pullRefresh.finishRefresh()
            return
        }
        binding.pullRefresh.beginRefresh()
        loadWeatherForPage(position, force)
    }
}
