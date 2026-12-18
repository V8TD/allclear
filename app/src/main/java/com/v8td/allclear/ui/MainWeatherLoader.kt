package com.v8td.allclear.ui

import android.widget.Toast
import com.v8td.allclear.R
import com.v8td.allclear.data.City
import com.v8td.allclear.data.WeatherRepository
import com.v8td.allclear.databinding.ActivityMainBinding
import com.v8td.allclear.widget.WidgetUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Загрузка погоды для страниц (вынесено из MainActivity без изменения поведения).
 * По городу одновременно живёт один job (loadJobs): повторный запрос без force
 * игнорируется, с force — отменяет прежний.
 * FORCE-REFRESH ПРИ ОТКРЫТИИ: onOpen=true (старт приложения и возврат из фона) —
 * если сохранённым данным больше 10 минут, идём в сеть принудительно.
 * Кэш моложе 10 минут показываем сразу; при отказе сети репозиторий сам отдаёт
 * устаревший кэш с пометкой. Подгрузка соседей свайпом (onOpen=false) — по-прежнему.
 * ВРЕМЯ ОБНОВЛЕНИЯ: после запроса спрашиваем возраст кэша и передаём в адаптер
 * fetchedAt = момент, когда данные реально получены (сеть или кэш).
 * Надпись «Обновлено …» считается от fetchedAt, а НЕ от времени провайдера.
 * После обновления рассылаем виджеты (из кэша, без доп. сети).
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

    companion object {
        /** Возраст кэша, старше которого при открытии лезем в сеть. */
        private const val OPEN_FORCE_AGE_MS = 10 * 60 * 1000L
    }

    private val loadJobs = mutableMapOf<String, Job>()

    fun loadWeatherForPage(position: Int, force: Boolean = false, onOpen: Boolean = false) {
        val city = adapter.getCity(position) ?: return
        val existing = loadJobs[city.id]
        if (existing?.isActive == true) {
            if (!force) return
            existing.cancel()
        }
        val job = scope.launch {
            try {
                val effectiveForce = force || (onOpen && cacheOlderThanOpenLimit(city))
                val result = repository.getWeather(city.lat, city.lon, forceRefresh = effectiveForce)
                // Момент получения данных: возраст кэша после запроса (сеть → ~0).
                val age = repository.cacheAgeMs(city.lat, city.lon)
                val fetchedAt = if (age != null) System.currentTimeMillis() - age
                else System.currentTimeMillis()
                adapter.updateWeather(city.id, result.data, fetchedAt)
                WidgetUpdater.pushAll(activity)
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

    /** Есть ли кэш и старше ли он 10 минут. Нет кэша = false (сеть и так пойдёт). */
    private suspend fun cacheOlderThanOpenLimit(city: City): Boolean {
        val age = repository.cacheAgeMs(city.lat, city.lon) ?: return false
        return age > OPEN_FORCE_AGE_MS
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
