package com.v8td.allclear.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import androidx.core.content.ContextCompat
import com.v8td.allclear.R
import kotlin.math.sin
import kotlin.random.Random

/**
 * Частицы сцены: дождь, снег, звёзды.
 * v13: ИНТЕНСИВНОСТЬ от мм/ч (intensity 0..1): рисуется и обновляется только
 * часть массива (дождь 12..70, снег 10..50), скорость чуть растёт с intensity.
 * Массивы фиксированные, аллокаций в кадре нет. Снос ветром — как раньше.
 * Звёзды и их цикл в полосе обновления — без изменений.
 */
class SceneParticles(context: Context) {

    companion object {
        private const val RAIN_COUNT = 70
        private const val SNOW_COUNT = 50
        private const val STAR_COUNT = 40
    }

    private val rainPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.scene_rain_drop)
        strokeWidth = 2.5f
        strokeCap = Paint.Cap.ROUND
    }
    private val snowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.scene_snow_flake)
    }
    private val starPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.scene_star)
    }

    private val rainX = FloatArray(RAIN_COUNT)
    private val rainY = FloatArray(RAIN_COUNT)
    private val rainSpeed = FloatArray(RAIN_COUNT)
    private val rainLen = FloatArray(RAIN_COUNT)
    private val snowX = FloatArray(SNOW_COUNT)
    private val snowY = FloatArray(SNOW_COUNT)
    private val snowSpeed = FloatArray(SNOW_COUNT)
    private val snowSize = FloatArray(SNOW_COUNT)
    private val snowPhase = FloatArray(SNOW_COUNT)
    private val starX = FloatArray(STAR_COUNT)
    private val starY = FloatArray(STAR_COUNT)
    private val starSize = FloatArray(STAR_COUNT)

    var ready = false
        private set

    init {
        val rnd = Random(42)
        for (i in 0 until STAR_COUNT) {
            starX[i] = rnd.nextFloat()
            starY[i] = rnd.nextFloat() * 0.45f
            starSize[i] = 1f + rnd.nextFloat() * 1.8f
        }
    }

    /** Рассыпать дождь и снег при получении размера (дословно initParticles). */
    fun init(w: Int, h: Int) {
        val rnd = Random(7)
        for (i in 0 until RAIN_COUNT) {
            rainX[i] = rnd.nextFloat() * w
            rainY[i] = rnd.nextFloat() * h
            rainSpeed[i] = h * (0.9f + rnd.nextFloat() * 0.6f)
            rainLen[i] = h * 0.02f + rnd.nextFloat() * h * 0.015f
        }
        for (i in 0 until SNOW_COUNT) {
            snowX[i] = rnd.nextFloat() * w
            snowY[i] = rnd.nextFloat() * h
            snowSpeed[i] = h * (0.08f + rnd.nextFloat() * 0.08f)
            snowSize[i] = 2f + rnd.nextFloat() * 3.5f
            snowPhase[i] = rnd.nextFloat() * 6.28f
        }
        ready = true
    }

    /** Все звёзды сцены (дословно цикл из onDraw). */
    fun drawStars(canvas: Canvas, w: Float, h: Float) {
        for (i in 0 until STAR_COUNT) {
            canvas.drawCircle(starX[i] * w, starY[i] * h, starSize[i], starPaint)
        }
    }

    /**
     * Несколько ТЕХ ЖЕ звёзд в выезжающем продолжении неба
     * (дословно цикл из drawExtensionStars). Проверки ночь/ясно — в сцене.
     */
    fun drawExtensionStars(canvas: Canvas, w: Float, h: Float) {
        for (i in 0 until STAR_COUNT step 3) {
            val fy = starY[i] / 0.45f
            canvas.drawCircle(starX[i] * w, h * (0.12f + 0.76f * fy), starSize[i], starPaint)
        }
    }

    /**
     * Дождь с учётом ветра. intensity 0..1 от мм/ч:
     * 0 → ~12 капель (морось), 1 → все 70; скорость ×(0.8+0.5·intensity).
     */
    fun drawRain(
        canvas: Canvas,
        w: Float,
        h: Float,
        dt: Float,
        windMs: Double,
        windDirDeg: Int,
        running: Boolean,
        intensity: Float
    ) {
        val k = intensity.coerceIn(0f, 1f)
        val active = (RAIN_COUNT * (0.18f + 0.82f * k)).toInt().coerceIn(1, RAIN_COUNT)
        val speedK = 0.8f + 0.5f * k
        val slant = (windMs.toFloat().coerceIn(0f, 15f) / 15f) * 14f *
            (if (windDirDeg in 90..270) -1f else 1f)
        for (i in 0 until active) {
            if (running) {
                rainY[i] += rainSpeed[i] * speedK * dt
                rainX[i] += slant * dt * 12f
                if (rainY[i] > h) {
                    rainY[i] = -rainLen[i]
                    rainX[i] = (rainX[i] + w * 0.37f) % w
                }
                if (rainX[i] > w) rainX[i] -= w
                if (rainX[i] < 0) rainX[i] += w
            }
            canvas.drawLine(rainX[i], rainY[i], rainX[i] + slant, rainY[i] + rainLen[i], rainPaint)
        }
    }

    /**
     * Снег с учётом ветра и покачиванием. intensity 0..1 от мм/ч:
     * 0 → ~10 снежинок, 1 → все 50; скорость ×(0.8+0.4·intensity).
     */
    fun drawSnow(
        canvas: Canvas,
        w: Float,
        h: Float,
        dt: Float,
        windMs: Double,
        windDirDeg: Int,
        running: Boolean,
        animTime: Float,
        intensity: Float
    ) {
        val k = intensity.coerceIn(0f, 1f)
        val active = (SNOW_COUNT * (0.2f + 0.8f * k)).toInt().coerceIn(1, SNOW_COUNT)
        val speedK = 0.8f + 0.4f * k
        val drift = (windMs.toFloat().coerceIn(0f, 10f) / 10f) * 30f *
            (if (windDirDeg in 90..270) -1f else 1f)
        for (i in 0 until active) {
            if (running) {
                snowY[i] += snowSpeed[i] * speedK * dt
                snowX[i] += (sin(animTime * 1.2f + snowPhase[i]) * 12f + drift) * dt
                if (snowY[i] > h) {
                    snowY[i] = -6f
                    snowX[i] = (snowX[i] + w * 0.61f) % w
                }
                if (snowX[i] > w) snowX[i] -= w
                if (snowX[i] < 0) snowX[i] += w
            }
            canvas.drawCircle(snowX[i], snowY[i], snowSize[i], snowPaint)
        }
    }
}
