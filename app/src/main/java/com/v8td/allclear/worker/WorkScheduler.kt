package com.v8td.allclear.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.v8td.allclear.util.AppSettings
import java.util.concurrent.TimeUnit

/**
 * Планирование фонового обновления.
 * Случайная начальная задержка (0–20 мин) и гибкое окно 10 мин —
 * запросы разных устройств не бьют в API одновременно ровно в начале часа
 * (требование MET Norway о равномерной нагрузке, плюс просто вежливость).
 *
 * schedule() — при старте приложения, политика KEEP: существующее задание
 * и его таймер НЕ сдвигаются (иначе частые запуски приложения уводили бы
 * обновление всё дальше).
 * reschedule() — при изменении настроек обновления, политика UPDATE.
 */
object WorkScheduler {

    /** Поставить задание, если его ещё нет (старт приложения). */
    fun schedule(context: Context) {
        enqueue(context, ExistingPeriodicWorkPolicy.KEEP)
    }

    /** Пересоздать задание по текущим настройкам (смена интервала и т.п.). */
    fun reschedule(context: Context) {
        enqueue(context, ExistingPeriodicWorkPolicy.UPDATE)
    }

    private fun enqueue(context: Context, policy: ExistingPeriodicWorkPolicy) {
        val settings = AppSettings(context)
        val intervalMin = settings.updateIntervalMin.toLong()
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .setRequiresBatteryNotLow(true)
            .build()
        val request = PeriodicWorkRequestBuilder<WeatherUpdateWorker>(
            intervalMin, TimeUnit.MINUTES,
            10, TimeUnit.MINUTES
        )
            .setConstraints(constraints)
            .setInitialDelay((0..20).random().toLong(), TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WeatherUpdateWorker.WORK_NAME,
            policy,
            request
        )
    }

    /** Отменить фоновые обновления (если пользователь выключит их в настройках). */
    fun cancel(context: Context) {
        WorkManager.getInstance(context)
            .cancelUniqueWork(WeatherUpdateWorker.WORK_NAME)
    }
}
