package com.v8td.allclear.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import com.v8td.allclear.R
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/**
 * Живая сцена погоды в стиле MIUI 8: небо, холмы, флюгер и ветровой мешок,
 * осадки частицами. Всё рисуется примитивами Canvas — без картинок и библиотек.
 * ПОСЛЕ РАЗДЕЛЕНИЯ: здесь только каркас кадра, небо, солнце/луна, туман,
 * молния, силуэты холмов и растворение низа в фон страницы.
 * Вынесено дословно (поведение не меняется):
 * SceneParticles — дождь, снег, звёзды (в т.ч. в полосе обновления);
 * SceneWindProps — ветровой мешок и флюгер;
 * ScenePalette — цвета неба/холмов по погоде и день/ночь + группы погоды.
 * v13: setWeather принимает precipMm (мм/ч текущего часа, дефолт 0.0) —
 * гуща и скорость частиц зависят от осадков: дождь полный при ≥4 мм/ч,
 * снег при ≥2 мм/ч; при 0 мм — минимум частиц. Снос ветром не менялся.
 * Сцена занимает только шапку экрана и закреплена фоном (два слоя).
 * Низ сцены плавно растворяется в тёмном фоне страницы (#1A222C).
 * Энергоэффективность:
 * все объекты созданы заранее, в onDraw нет выделения памяти;
 * перерисовка ~30 раз/с через postDelayed;
 * setRunning(false) полностью останавливает анимацию.
 * ДЛЯ ПОЛОСЫ ОБНОВЛЕНИЯ: skyTopColor() отдаёт текущий цвет неба (верх градиента),
 * drawExtensionStars() рисует несколько ТЕХ ЖЕ звёзд в выезжающем продолжении
 * ночью — без второй сцены и без новых зависимостей.
 */
class WeatherSceneView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    companion object {
        private const val FRAME_DELAY_MS = 33L   // ~30 FPS
        // Цвет фона страницы — в него растворяется низ сцены
        private val PAGE_BACKGROUND = Color.parseColor("#FF1A222C")
    }

    // --- Состояние погоды ---
    private var conditionCode = 3200
    private var isDay = true
    private var windMs = 0.0
    private var windDirDeg = 0
    private var precipMm = 0.0
    private var running = false
    private var lastFrameTime = 0L
    private var animTime = 0f
    private var lightningTimer = 0f
    private var lightningFlash = 0f

    // --- Помощники (вынесено дословно) ---
    private val palette = ScenePalette(context)
    private val particles = SceneParticles(context)
    private val windProps = SceneWindProps(context)

    // --- Краски (создаются один раз) ---
    private val skyPaint = Paint()
    private val fadePaint = Paint()
    private val sunPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.scene_sun)
    }
    private val moonPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.scene_moon)
    }
    private val fogPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#66CFD8DC")
    }
    private val flashPaint = Paint().apply { color = Color.WHITE }

    // --- Геометрия ---
    private val hillFarPath = Path()
    private val hillNearPath = Path()
    private val frameRunnable = Runnable { invalidate() }

    init {
        palette.apply(conditionCode, isDay)
    }

    /** Установить погоду для сцены. precipMm — мм/ч текущего часа (дефолт 0.0). */
    fun setWeather(
        code: Int,
        day: Boolean,
        windSpeedMs: Double,
        windDirectionDeg: Int,
        precipMm: Double = 0.0
    ) {
        val changed = code != conditionCode || day != isDay
        conditionCode = code
        isDay = day
        windMs = windSpeedMs
        windDirDeg = windDirectionDeg
        this.precipMm = precipMm
        if (changed) {
            palette.apply(conditionCode, isDay)
            rebuildShaders()
        }
        invalidate()
    }

    /** Включить/выключить анимацию. */
    fun setRunning(value: Boolean) {
        if (running == value) return
        running = value
        removeCallbacks(frameRunnable)
        if (value && isAttachedToWindow) {
            lastFrameTime = SystemClock.uptimeMillis()
            postDelayed(frameRunnable, FRAME_DELAY_MS)
        }
    }

    /**
     * Текущий цвет неба (ВЕРХ градиента) — для бесшовного продолжения
     * в обнажающейся полосе обновления. Живой: ночь/день/гроза/облака.
     */
    fun skyTopColor(): Int = palette.skyTop

    /**
     * Несколько ТЕХ ЖЕ звёзд в выезжающем продолжении неба (ночь, ясно/
     * малооблачно), чтобы над звёздным небом не было «лысой» полосы.
     * Днём и в пасмурную ночь не рисует ничего. Без аллокаций.
     */
    fun drawExtensionStars(canvas: Canvas, w: Float, h: Float) {
        if (isDay) return
        if (!(palette.isClear(conditionCode) || conditionCode == 29 || conditionCode == 30)) return
        if (w <= 0f || h <= 0f) return
        particles.drawExtensionStars(canvas, w, h)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (running) {
            lastFrameTime = SystemClock.uptimeMillis()
            postDelayed(frameRunnable, FRAME_DELAY_MS)
        }
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(frameRunnable)
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        buildHills(w, h)
        rebuildShaders()
        particles.init(w, h)
    }

    private fun rebuildShaders() {
        if (width <= 0 || height <= 0) return
        skyPaint.shader = LinearGradient(
            0f, 0f, 0f, height.toFloat(),
            palette.skyTop, palette.skyBottom, Shader.TileMode.CLAMP
        )
        // Растворение низа сцены в фоне страницы
        fadePaint.shader = LinearGradient(
            0f, height * 0.78f, 0f, height.toFloat(),
            Color.TRANSPARENT, PAGE_BACKGROUND, Shader.TileMode.CLAMP
        )
    }

    private fun buildHills(w: Int, h: Int) {
        // Дальний холм: гребень ~66% высоты шапки
        hillFarPath.reset()
        hillFarPath.moveTo(0f, h * 0.66f)
        val steps = 24
        for (i in 0..steps) {
            val x = w.toFloat() * i / steps
            val y = h * 0.66f - sin(i.toFloat() / steps * PI * 1.3 + 0.4).toFloat() * h * 0.06f
            hillFarPath.lineTo(x, y)
        }
        hillFarPath.lineTo(w.toFloat(), h.toFloat())
        hillFarPath.lineTo(0f, h.toFloat())
        hillFarPath.close()
        // Ближний холм: гребень ~82%
        hillNearPath.reset()
        hillNearPath.moveTo(0f, h * 0.82f)
        for (i in 0..steps) {
            val x = w.toFloat() * i / steps
            val y = h * 0.82f - sin(i.toFloat() / steps * PI * 1.1 + 2.2).toFloat() * h * 0.05f
            hillNearPath.lineTo(x, y)
        }
        hillNearPath.lineTo(w.toFloat(), h.toFloat())
        hillNearPath.lineTo(0f, h.toFloat())
        hillNearPath.close()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0 || h <= 0) return
        val now = SystemClock.uptimeMillis()
        val dt = min((now - lastFrameTime) / 1000f, 0.05f)
        lastFrameTime = now
        if (running) animTime += dt
        // Небо
        canvas.drawRect(0f, 0f, w, h, skyPaint)
        // Звёзды
        if (!isDay && (palette.isClear(conditionCode) || conditionCode == 29 || conditionCode == 30)) {
            particles.drawStars(canvas, w, h)
        }
        // Солнце или луна
        if (palette.isClear(conditionCode) || conditionCode == 29 || conditionCode == 30 ||
            conditionCode == 27 || conditionCode == 28
        ) {
            if (isDay) {
                canvas.drawCircle(w * 0.80f, h * 0.14f, h * 0.05f, sunPaint)
            } else {
                canvas.drawCircle(w * 0.80f, h * 0.14f, h * 0.04f, moonPaint)
            }
        }
        // Холмы, мешок на дальнем, флюгер на ближнем (оба справа от текста)
        canvas.drawPath(hillFarPath, palette.hillFarPaint)
        windProps.drawWindsock(canvas, w, h, windMs, windDirDeg, animTime)
        canvas.drawPath(hillNearPath, palette.hillNearPaint)
        windProps.drawVane(canvas, w, h, windMs, windDirDeg, animTime)
        // Туман
        if (palette.isFog(conditionCode)) {
            val drift = sin(animTime * 0.15f) * w * 0.04f
            canvas.drawOval(-w * 0.2f + drift, h * 0.45f, w * 0.8f + drift, h * 0.60f, fogPaint)
            canvas.drawOval(w * 0.3f - drift, h * 0.60f, w * 1.2f - drift, h * 0.75f, fogPaint)
            canvas.drawOval(-w * 0.1f + drift * 0.5f, h * 0.75f, w * 0.9f + drift * 0.5f, h * 0.92f, fogPaint)
        }
        // Осадки: гуща и скорость от мм/ч текущего часа
        if (particles.ready) {
            if (palette.isRain(conditionCode) || palette.isThunder(conditionCode)) {
                val rainIntensity = (precipMm / 4.0).coerceIn(0.0, 1.0).toFloat()
                particles.drawRain(canvas, w, h, dt, windMs, windDirDeg, running, rainIntensity)
            }
            if (palette.isSnow(conditionCode)) {
                val snowIntensity = (precipMm / 2.0).coerceIn(0.0, 1.0).toFloat()
                particles.drawSnow(canvas, w, h, dt, windMs, windDirDeg, running, animTime, snowIntensity)
            }
        }
        // Гроза
        if (palette.isThunder(conditionCode) && running) {
            lightningTimer += dt
            if (lightningTimer > 7f) {
                lightningTimer = 0f
                lightningFlash = 0.55f
            }
            if (lightningFlash > 0f) {
                flashPaint.alpha = (lightningFlash * 255).toInt()
                canvas.drawRect(0f, 0f, w, h, flashPaint)
                lightningFlash -= dt * 3f
            }
        }
        // Растворение низа в фоне страницы
        canvas.drawRect(0f, h * 0.78f, w, h, fadePaint)
        // Следующий кадр
        if (running && isAttachedToWindow) {
            removeCallbacks(frameRunnable)
            postDelayed(frameRunnable, FRAME_DELAY_MS)
        }
    }
}
