package com.v8td.allclear.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import com.v8td.allclear.R
import com.v8td.allclear.data.CityStore
import com.v8td.allclear.data.WeatherCache
import com.v8td.allclear.data.WeatherData
import com.v8td.allclear.data.WeatherRepository
import com.v8td.allclear.ui.MainActivity
import com.v8td.allclear.ui.WeatherIcons
import com.v8td.allclear.util.AppSettings
import com.v8td.allclear.util.WeatherFormat

/**
 * Сборка и рассылка RemoteViews виджетов из КЭША (без сети).
 * Вызывается: при добавлении виджета (onUpdate), после фонового воркера,
 * после загрузки в приложении и по кнопке обновления.
 * Город = первый из CityStore (авто-город). Регион НЕ показываем.
 */
object WidgetUpdater {

    private data class Cached(val data: WeatherData, val ageMs: Long)

    /** Прочитать кэш выбранного провайдера (запас OM/MET Norway), без сети. */
    private suspend fun readCache(context: Context, lat: Double, lon: Double): Cached? {
        val cache = WeatherCache(context)
        val selected = WeatherRepository(context).getSelectedProviderId()
        val ids = listOf(selected, WeatherRepository.PROVIDER_OPEN_METEO, WeatherRepository.PROVIDER_MET_NORWAY).distinct()
        for (id in ids) {
            val data = cache.load(id, lat, lon, WeatherCache.STALE_CACHE_AGE_MS) ?: continue
            val age = cache.ageMs(id, lat, lon) ?: 0L
            return Cached(data, age)
        }
        return null
    }

    private fun isDayNow(data: WeatherData): Boolean {
        val now = System.currentTimeMillis()
        if (data.sunrise > 0 && data.sunset > data.sunrise) return now in data.sunrise..data.sunset
        data.hourlyForecast.firstOrNull()?.let { return it.isDay }
        return true
    }

    /** Разослать актуальные RemoteViews всем экземплярам 4x2. */
    suspend fun pushAll(context: Context) {
        val mgr = AppWidgetManager.getInstance(context)
        val ids = mgr.getAppWidgetIds(ComponentName(context, WeatherWidget4x2::class.java))
        if (ids.isEmpty()) return
        val views = build(context)
        for (id in ids) mgr.updateAppWidget(id, views)
    }

    private suspend fun build(context: Context): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_4x2)
        val settings = AppSettings(context)

        val openPi = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val refreshPi = PendingIntent.getBroadcast(
            context, 1,
            Intent(context, WeatherWidget4x2::class.java).setAction(WeatherWidget4x2.ACTION_REFRESH),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widgetRoot, openPi)
        views.setOnClickPendingIntent(R.id.btnWidgetRefresh, refreshPi)

        val city = CityStore(context).load().firstOrNull()
        val cityName = city?.name ?: settings.lastCity ?: context.getString(R.string.current_location)
        views.setTextViewText(R.id.wCity, cityName)

        val cached = if (city != null) readCache(context, city.lat, city.lon) else null
        val groupIds = listOf(R.id.hGroup0, R.id.hGroup1, R.id.hGroup2, R.id.hGroup3)
        val timeIds = listOf(R.id.hTime0, R.id.hTime1, R.id.hTime2, R.id.hTime3)
        val iconIds = listOf(R.id.hIcon0, R.id.hIcon1, R.id.hIcon2, R.id.hIcon3)
        val tempIds = listOf(R.id.hTemp0, R.id.hTemp1, R.id.hTemp2, R.id.hTemp3)

        if (cached == null) {
            views.setTextViewText(R.id.wTemp, WeatherFormat.DASH)
            views.setTextViewText(R.id.wHi, "")
            views.setTextViewText(R.id.wLo, "")
            views.setTextViewText(R.id.wCondition, context.getString(R.string.no_data))
            views.setTextViewText(R.id.wUpdated, "")
            views.setImageViewResource(R.id.wIcon, R.drawable.ic_weather_sun)
            groupIds.forEach { views.setViewVisibility(it, View.GONE) }
            return views
        }

        val data = cached.data
        val day = isDayNow(data)
        views.setImageViewResource(R.id.wIcon, WeatherIcons.iconFor(data.conditionCode, day))
        views.setTextViewText(R.id.wTemp, WeatherFormat.temp(context, data.temperature))
        val today = data.dailyForecast.firstOrNull()
        views.setTextViewText(R.id.wHi, if (today != null) WeatherFormat.temp(context, today.tempMax) else "")
        views.setTextViewText(R.id.wLo, if (today != null) WeatherFormat.temp(context, today.tempMin) else "")
        views.setTextViewText(R.id.wCondition, WeatherIcons.conditionName(context, data.conditionCode))

        val now = System.currentTimeMillis()
        val upcoming = data.hourlyForecast.filter { it.time >= now }.take(4)
        for (i in 0..3) {
            val f = upcoming.getOrNull(i)
            if (f == null) {
                views.setViewVisibility(groupIds[i], View.GONE)
            } else {
                views.setViewVisibility(groupIds[i], View.VISIBLE)
                views.setTextViewText(timeIds[i], WeatherFormat.time(f.time))
                views.setImageViewResource(iconIds[i], WeatherIcons.iconFor(f.conditionCode, f.isDay))
                views.setTextViewText(tempIds[i], WeatherFormat.temp(context, f.temp))
            }
        }

        val fetchedAt = now - cached.ageMs
        views.setTextViewText(
            R.id.wUpdated,
            context.getString(R.string.widget_updated, WeatherFormat.shortDate(fetchedAt) + ", " + WeatherFormat.time(fetchedAt))
        )
        return views
    }

    /** Кнопка обновления: разовый сетевой запрос по первому городу, затем рассылка. */
    suspend fun refreshNow(context: Context) {
        val city = CityStore(context).load().firstOrNull() ?: return
        WeatherRepository(context).getWeather(city.lat, city.lon, forceRefresh = true)
        pushAll(context)
    }
}
