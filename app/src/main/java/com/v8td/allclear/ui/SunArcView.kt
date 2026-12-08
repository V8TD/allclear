package com.v8td.allclear.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import com.v8td.allclear.util.WeatherFormat
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Дуга солнца как в WM8: пунктирная парабола от восхода до заката,
 * точка текущего положения с ЛУЧИКАМИ и ТЁПЛЫМ ОРЕОЛОМ + мягкое световое
 * пятно на карточке от положения солнца (имитация освещения).
 * Ночью — холодный едва заметный свет. Статична между привязками данных.
 */
class SunArcView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val d = resources.displayMetrics.density
    private var sunrise = 0L
    private var sunset = 0L

    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rayPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val lightPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private var shaderKey = ""

    init {
        arcPaint.style = Paint.Style.STROKE
        arcPaint.strokeWidth = 1.5f * d
        arcPaint.color = 0x66FFFFFF
        arcPaint.pathEffect = DashPathEffect(floatArrayOf(4f * d, 4f * d), 0f)
        dotPaint.style = Paint.Style.FILL
        rayPaint.style = Paint.Style.STROKE
        rayPaint.strokeWidth = 1.6f * d
        rayPaint.strokeCap = Paint.Cap.ROUND
        textPaint.textSize = 11f * d
        textPaint.color = 0xFFB0BEC5.toInt()
    }

    fun setSunTimes(riseMs: Long, setMs: Long) {
        sunrise = riseMs
        sunset = setMs
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (sunrise <= 0L || sunset <= sunrise) return
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val left = 8f * d
        val right = w - 8f * d
        val baseY = h - 18f * d
        val topY = 6f * d
        val ctrlX = w / 2f
        val ctrlY = 2f * topY - baseY
        path.reset()
        path.moveTo(left, baseY)
        path.quadTo(ctrlX, ctrlY, right, baseY)

        val now = System.currentTimeMillis()
        val t = ((now - sunrise).toDouble() / (sunset - sunrise).toDouble())
            .coerceIn(0.0, 1.0).toFloat()
        val mt = 1f - t
        val x = mt * mt * left + 2f * mt * t * ctrlX + t * t * right
        val y = mt * mt * baseY + 2f * mt * t * ctrlY + t * t * baseY
        val day = now in sunrise..sunset

        // Световое пятно + ореол: пересобираем шейдеры только при смене позиции/размера.
        val key = "$x,$y,$w,$h,$day"
        if (key != shaderKey) {
            shaderKey = key
            val lightR = max(w, h) * 0.62f
            lightPaint.shader = RadialGradient(
                x, y, lightR,
                if (day) intArrayOf(0x2EFFD54F, 0x14FFD54F, 0x00FFD54F)
                else intArrayOf(0x14B0BEC5, 0x00B0BEC5),
                if (day) floatArrayOf(0f, 0.45f, 1f) else floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
            val glowR = 13f * d
            glowPaint.shader = RadialGradient(
                x, y, glowR,
                if (day) intArrayOf(0x80FFEB3B, 0x33FFEB3B, 0x00FFEB3B)
                else intArrayOf(0x40ECEFF1, 0x00ECEFF1),
                if (day) floatArrayOf(0f, 0.5f, 1f) else floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w, h, lightPaint)
        canvas.drawPath(path, arcPaint)
        canvas.drawCircle(x, y, 13f * d, glowPaint)

        dotPaint.color = if (day) 0xFFFFEB3B.toInt() else 0xFFECEFF1.toInt()
        if (day) {
            rayPaint.color = 0xFFFFEB3B.toInt()
            val r0 = 6.5f * d
            val r1 = 9f * d
            for (k in 0 until 8) {
                val a = Math.toRadians(k * 45.0)
                val ca = cos(a).toFloat()
                val sa = sin(a).toFloat()
                val y1 = y + sa * r1
                if (y1 > baseY) continue
                canvas.drawLine(x + ca * r0, y + sa * r0, x + ca * r1, y1, rayPaint)
            }
        }
        canvas.drawCircle(x, y, 5f * d, dotPaint)

        textPaint.textAlign = Paint.Align.LEFT
        canvas.drawText(WeatherFormat.time(sunrise), left, h - 4f * d, textPaint)
        textPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText(WeatherFormat.time(sunset), right, h - 4f * d, textPaint)
    }
}
