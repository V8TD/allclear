package com.v8td.allclear.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Виджет 4x2. ОбновлениеPeriodMillis=0 — систему не будим;
 * данные шлём сами (воркер/приложение/кнопка). Часы живут сами (TextClock).
 */
class WeatherWidget4x2 : AppWidgetProvider() {

    companion object {
        const val ACTION_REFRESH = "com.v8td.allclear.widget.REFRESH"
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                WidgetUpdater.pushAll(context)
            } finally {
                pending.finish()
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_REFRESH) {
            val pending = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    WidgetUpdater.refreshNow(context)
                } finally {
                    pending.finish()
                }
            }
        }
    }
}
