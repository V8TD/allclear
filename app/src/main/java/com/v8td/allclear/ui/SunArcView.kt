package com.v8td.allclear.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import com.v8td.allclear.util.WeatherFormat
import kotlin.math.cos
import kotlin.math.sin

/**
 * Дуга солнца как в WM8: парабола от восхода (слева) до заката (справа).
 * Световой купол под дугой — ПРИГЛУШЁННЫЙ; пройденный путь сплошной,
 * оставшийся пунктиром; у точки мягкий ореол и лучики.
 * Времена восхода/заката — ВНУТРИ арки у краёв.
 * Ночью купол холодный и едва заметный. Статична между привязками данных.
 */
class SunArcView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val d = resources.displayMetrics.density
    private var sunrise = 0L
    private var sunset = 0L

    private val arcSolidPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val arcDashPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val domePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rayPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val domePath = Path()
    private val solidPath = Path()
    private val dashPath = Path()
    private var domeKey = ""
    private var glowKey = ""

    init {
        arcSolidPaint.style = Paint.Style.STROKE
        arcSolidPaint.strokeWidth = 1.5f * d
        arcSolidPaint.color = 0x66FFFFFF
        arcSolidPaint.strokeCap = Paint.Cap.ROUND
        arcDashPaint.style = Paint.Style.STROKE
        arcDashPaint.strokeWidth = 1.5f * d
        arcDashPaint.color = 0x66FFFFFF
        arcDashPaint.strokeCap = Paint.Cap.ROUND
        arcDashPaint.pathEffect = DashPathEffect(floatArrayOf(4f * d, 4f * d), 0f)
        domePaint.style = Paint.Style.FILL
        dotPaint.style = Paint.Style.FILL
        rayPaint.style = Paint.Style.STROKE
        rayPaint.strokeWidth = 1.6f * d
        rayPaint.strokeCap = Paint.Cap.ROUND
        glowPaint.style = Paint.Style.FILL
        textPaint.textSize = 10.5f * d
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
        val baseY = h - 10f * d
        val topY = 6f * d
        val ctrlX = w / 2f
        val ctrlY = 2f * topY - baseY

        val now = System.currentTimeMillis()
        val t = ((now - sunrise).toDouble() / (sunset - sunrise).toDouble())
            .coerceIn(0.0, 1.0).toFloat()
        val mt = 1f - t
        val x = mt * mt * left + 2f * mt * t * ctrlX + t * t * right
        val y = mt * mt * baseY + 2f * mt * t * ctrlY + t * t * baseY
        val day = now in sunrise..sunset

        // Приглушённый световой купол под параболой.
        val dk = "$w,$h,$day"
        if (dk != domeKey) {
            domeKey = dk
            domePaint.shader = LinearGradient(
                0f, topY, 0f, baseY,
                if (day) intArrayOf(0x1FFFD54F, 0x10FFD54F, 0x05FFD54F)
                else intArrayOf(0x10B0BEC5, 0x05B0BEC5, 0x00B0BEC5),
                floatArrayOf(0f, 0.6f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        domePath.reset()
        domePath.moveTo(left, baseY)
        domePath.quadTo(ctrlX, ctrlY, right, baseY)
        domePath.close()
        canvas.drawPath(domePath, domePaint)

        // Пройденный путь — сплошной; остаток — пунктир (де Кастельжо).
        val q1x = left + (ctrlX - left) * t
        val q1y = baseY + (ctrlY - baseY) * t
        val r1x = ctrlX + (right - ctrlX) * t
        val r1y = ctrlY + (baseY - ctrlY) * t
        solidPath.reset()
        solidPath.moveTo(left, baseY)
        solidPath.quadTo(q1x, q1y, x, y)
        canvas.drawPath(solidPath, arcSolidPaint)
        dashPath.reset()
        dashPath.moveTo(x, y)
        dashPath.quadTo(r1x, r1y, right, baseY)
        canvas.drawPath(dashPath, arcDashPaint)

        // Мягкий ореол у точки. 0x59FFEB3B < Int.MAX_VALUE, но .toInt() для единообразия.
        val gk = "$x,$y,$day"
        if (gk != glowKey) {
            glowKey = gk
            glowPaint.shader = RadialGradient(
                x, y, 12f * d,
                if (day) intArrayOf(0x59FFEB3B, 0x26FFEB3B, 0x00FFEB3B)
                else intArrayOf(0x30ECEFF1, 0x00ECEFF1),
                if (day) floatArrayOf(0f, 0.5f, 1f) else floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(x, y, 12f * d, glowPaint)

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

        // Времена ВНУТРИ арки у краёв: восход слева, закат справа.
        textPaint.textAlign = Paint.Align.LEFT
        canvas.drawText(WeatherFormat.time(sunrise), left + 26f * d, baseY - 5f * d, textPaint)
        textPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText(WeatherFormat.time(sunset), right - 26f * d, baseY - 5f * d, textPaint)
    }
}
