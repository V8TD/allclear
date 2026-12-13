package com.v8td.allclear.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import androidx.core.content.ContextCompat
import com.v8td.allclear.R

/**
 * Палитра сцены: цвета неба и холмов по погоде и день/ночь + краски холмов.
 * Вынесено дословно из WeatherSceneView (поведение не меняется):
 * группы погоды и applyPalette стали методами этого класса.
 */
class ScenePalette(private val context: Context) {

    companion object {
        // Коды Yahoo/Chronus, которые показываем как грозу
        private val THUNDER_CODES = intArrayOf(0, 1, 2, 3, 4, 35, 37, 38, 39, 45, 47)
    }

    var skyTop = Color.parseColor("#4A90D9")
        private set
    var skyBottom = Color.parseColor("#A8D0F0")
        private set
    var hillFar = Color.parseColor("#7FB2E5")
        private set
    var hillNear = Color.parseColor("#5E97D1")
        private set

    val hillFarPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    val hillNearPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    // --- Группы погоды (дословно из сцены) ---
    fun isThunder(code: Int): Boolean = code in THUNDER_CODES
    fun isRain(code: Int): Boolean =
        code in 5..12 || code == 17 || code == 18 || code == 40
    fun isSnow(code: Int): Boolean =
        code in 13..16 || code in 41..43 || code == 46
    fun isFog(code: Int): Boolean = code in 19..22
    fun isClear(code: Int): Boolean =
        code == 31 || code == 32 || code == 33 || code == 34 || code == 36

    /** Выбор палитры по погоде и день/ночь (дословно applyPalette). */
    fun apply(code: Int, day: Boolean) {
        val night = !day
        fun c(id: Int) = ContextCompat.getColor(context, id)
        when {
            night && isClear(code) -> {
                skyTop = c(R.color.scene_clear_night_top); skyBottom = c(R.color.scene_clear_night_bottom)
                hillFar = c(R.color.scene_clear_night_hill_far); hillNear = c(R.color.scene_clear_night_hill_near)
            }
            night -> {
                skyTop = c(R.color.scene_cloudy_night_top); skyBottom = c(R.color.scene_cloudy_night_bottom)
                hillFar = c(R.color.scene_cloudy_night_hill_far); hillNear = c(R.color.scene_cloudy_night_hill_near)
            }
            isSnow(code) -> {
                skyTop = c(R.color.scene_snow_day_top); skyBottom = c(R.color.scene_snow_day_bottom)
                hillFar = c(R.color.scene_snow_day_hill_far); hillNear = c(R.color.scene_snow_day_hill_near)
            }
            isRain(code) || isThunder(code) -> {
                skyTop = c(R.color.scene_rain_day_top); skyBottom = c(R.color.scene_rain_day_bottom)
                hillFar = c(R.color.scene_rain_day_hill_far); hillNear = c(R.color.scene_rain_day_hill_near)
            }
            isClear(code) -> {
                skyTop = c(R.color.scene_clear_day_top); skyBottom = c(R.color.scene_clear_day_bottom)
                hillFar = c(R.color.scene_clear_day_hill_far); hillNear = c(R.color.scene_clear_day_hill_near)
            }
            else -> {
                skyTop = c(R.color.scene_cloudy_day_top); skyBottom = c(R.color.scene_cloudy_day_bottom)
                hillFar = c(R.color.scene_cloudy_day_hill_far); hillNear = c(R.color.scene_cloudy_day_hill_near)
            }
        }
        hillFarPaint.color = hillFar
        hillNearPaint.color = hillNear
    }
}
