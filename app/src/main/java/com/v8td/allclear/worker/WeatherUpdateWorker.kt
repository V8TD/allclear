package com.v8td.allclear.worker

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.v8td.allclear.data.CityStore
import com.v8td.allclear.data.WeatherRepository
import com.v8td.allclear.util.AppSettings
import com.v8td.allclear.widget.WidgetUpdater
import kotlinx.coroutines.delay
import java.util.Calendar

/**
 * Фоновое обновление погоды (WorkManager, период ~60 мин).
 * Соблюдает тихие часы и режим «только Wi-Fi».
 * Тихие часы проверяются ПЕРЕД КАЖДЫМ городом: если ночь наступила уже во время
 * работы, оставшиеся города не трогаем.
 * MET Norway в фоне репозиторий сам заменяет на Open-Meteo.
 * Обновляет ВСЕ сохранённые города (включая ручные), а не только авто-город:
 * иначе при выключенном автоопределении фон всегда пропускал работу.
 * Между городами пауза 1.2 с — вежливая нагрузка на API.
 * Частичный успех (обновилась хотя бы часть городов) считаем успехом:
 * система не наказывает приложение и не отключает фоновые обновления.
 * После успеха рассылаем виджеты (из кэша, без доп. сети).
 */
class WeatherUpdateWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    companion object {
        const val WORK_NAME = "allclear_weather_update"
        private const val PAUSE_BETWEEN_CITIES_MS = 1200L
    }

    override suspend fun doWork(): Result {
        val settings = AppSettings(applicationContext)
        if (settings.wifiOnly && !isOnWifi()) {
            settings.lastSkipReason = "Ожидание Wi-Fi"
            return Result.success()
        }
        val cities = CityStore(applicationContext).load()
        if (cities.isEmpty()) {
            settings.lastSkipReason = "Список городов пуст"
            return Result.success()
        }
        val repository = WeatherRepository(applicationContext)
        var anySuccess = false
        for ((index, city) in cities.withIndex()) {
            if (index > 0) delay(PAUSE_BETWEEN_CITIES_MS)
            val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            if (settings.isQuietHoursNow(hour)) {
                settings.lastSkipReason = "Тихие часы"
                return Result.success()
            }
            val result = repository.getWeather(
                city.lat, city.lon,
                forceRefresh = true,
                isBackground = true
            )
            if (result.data != null) anySuccess = true
        }
        return if (anySuccess) {
            settings.lastSkipReason = null
            WidgetUpdater.pushAll(applicationContext)
            Result.success()
        } else {
            Result.retry()
        }
    }

    private fun isOnWifi(): Boolean {
        return try {
            val cm = applicationContext
                .getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        } catch (e: Exception) {
            false
        }
    }
}
