package com.v8td.allclear.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import com.v8td.allclear.util.WeatherFormat
import kotlin.math.cos
import kotlin.math.sin

/**
 * ПОЛУКРУГ солнца (правая половина «Астрономии»), как в WM8.
 * ШЛЕЙФ СВЕТА: освещение только под ПРОЙДЕННОЙ частью дуги (тянется за солнцем).
 * На концах дуги точки-ограничители (толще линии).
 * Ночью после заката белый кружок лежит на ПРАВОМ конце; после полуночи — на ЛЕВОМ;
 * днём — солнце с лучиками и ореолом (запас 6%..94%).
 * Пройденный путь сплошной, остаток пунктиром; времена внутри арки у краёв.
 * Одноразовый пробег ~2 с при возврате карточки, затем статика.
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
    private val stopPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val domePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rayPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val domePath = Path()
    private val arcRect = RectF()
    private var domeKey = ""
    private var glowKey = ""

    private var animating = false
    private var animStart = 0L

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
        stopPaint.style = Paint.Style.FILL
        stopPaint.color = 0x99FFFFFF.toInt()
        domePaint.style = Paint.Style.FILL
        dotPaint.style = Paint.Style.FILL
        rayPaint.style = Paint.Style.STROKE
        rayPaint.strokeWidth = 1.6f * d
        rayPaint.strokeCap = Paint.Cap.ROUND
        glowPaint.style = Paint.Style.FILL
        textPaint.textSize = 18f * d
        textPaint.color = 0xFFECEFF1.toInt()
    }

    fun setSunTimes(riseMs: Long, setMs: Long) {
        sunrise = riseMs
        sunset = setMs
        invalidate()
    }

    fun replay() {
        if (sunrise <= 0L || sunset <= sunrise) return
        animStart = SystemClock.uptimeMillis()
        animating = true
        postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (sunrise <= 0L || sunset <= sunrise) return
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val pad = 6f * d
        val baseY = h - 14f * d
        val r = minOf((w - 2f * pad) / 2f, baseY - pad)
        if (r <= 0f) return
        val cx = w / 2f
        val left = cx - r
        val right = cx + r
        arcRect.set(cx - r, baseY - r, cx + r, baseY + r)

        val now = System.currentTimeMillis()
        val day = now in sunrise..sunset
        val afterSunset = now > sunset
        val targetT = ((now - sunrise).toDouble() / (sunset - sunrise).toDouble())
            .coerceIn(0.0, 1.0).toFloat()
        val displayT = if (animating && day) {
            val k = ((SystemClock.uptimeMillis() - animStart) / 2000f).coerceIn(0f, 1f)
            if (k >= 1f) animating = false
            val ease = 1f - (1f - k) * (1f - k) * (1f - k)
            targetT * ease
        } else targetT
        val sunT = 0.06f + 0.88f * displayT

        // Шлейф света: только под пройденной частью (днём), ночью — тусклый полный купол.
        val dk = "$w,$h,$day"
        if (dk != domeKey) {
            domeKey = dk
            domePaint.shader = LinearGradient(
                0f, baseY - r, 0f, baseY,
                if (day) intArrayOf(0x1FFFD54F, 0x10FFD54F, 0x05FFD54F)
                else intArrayOf(0x0DB0BEC5, 0x04B0BEC5, 0x00B0BEC5),
                floatArrayOf(0f, 0.6f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        domePath.reset()
        if (day) {
            domePath.moveTo(left, baseY)
            domePath.arcTo(arcRect, 180f, 180f * sunT)
            val ang0 = Math.toRadians((180f + 180f * sunT).toDouble())
            domePath.lineTo(cx + (r * cos(ang0)).toFloat(), baseY)
            domePath.close()
        } else {
            domePath.addArc(arcRect, 180f, 180f)
            domePath.close()
        }
        canvas.drawPath(domePath, domePaint)

        // Пройденный путь сплошной, остаток пунктиром; ночью — целиком соответственно.
        val solidT = if (day) sunT else if (afterSunset) 1f else 0f
        if (solidT > 0f) canvas.drawArc(arcRect, 180f, 180f * solidT, false, arcSolidPaint)
        if (solidT < 1f) canvas.drawArc(arcRect, 180f + 180f * solidT, 180f * (1f - solidT), false, arcDashPaint)

        // Точки-ограничители на концах дуги.
        canvas.drawCircle(left, baseY, 2.5f * d, stopPaint)
        canvas.drawCircle(right, baseY, 2.5f * d, stopPaint)

        // Положение: днём солнце с запасом; ночью белый кружок на конце шкалы.
        val ang = Math.toRadians(
            (if (day) 180f + 180f * sunT else if (afterSunset) 360f else 180f).toDouble()
        )
        val x = cx + (r * cos(ang)).toFloat()
        val y = baseY + (r * sin(ang)).toFloat()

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

        // Времена внутри арки, раздвинуты к краям.
        textPaint.textAlign = Paint.Align.LEFT
        canvas.drawText(WeatherFormat.time(sunrise), left + 18f * d, baseY - 6f * d, textPaint)
        textPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText(WeatherFormat.time(sunset), right - 18f * d, baseY - 6f * d, textPaint)

        if (animating) postInvalidateOnAnimation()
    }
}
