package com.v8td.allclear.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Кольцо качества воздуха как в WM8: светлая дорожка с разрывом снизу (100°),
 * цветная дуга-указатель. СТЫК: косой прямой срез с обеих сторон + узкий зазор
 * (срезы параллельны). Крайние концы (низ-лево у цвета, низ-право у дорожки) скруглены.
 * Внутри: число по центру чуть ниже середины, под ним AQI.
 * Подпись «Индекс качества воздуха» рисуется НЕ здесь, а TextView под кольцом.
 * null/0 = данных нет: ровная дорожка + прочерк.
 */
class AqiRingView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val d = resources.displayMetrics.density
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val trackFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val colorFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val numPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val centerRect = RectF()
    private val outerRect = RectF()
    private val innerRect = RectF()
    private val colorPath = Path()
    private val trackPath = Path()
    private var aqi: Int? = null
    private var ringColor = 0xFF4CAF50.toInt()

    companion object {
        private const val GAP_DEG = 100f
        private const val START_DEG = 90f + GAP_DEG / 2f
        private const val SWEEP_DEG = 360f - GAP_DEG
        private const val END_DEG = START_DEG + SWEEP_DEG
        /** Наклон косого среза (внутренний край отстаёт от наружного). */
        private const val SKEW_DEG = 7f
    }

    init {
        trackPaint.style = Paint.Style.STROKE
        trackPaint.strokeWidth = 4.5f * d
        trackPaint.strokeCap = Paint.Cap.ROUND
        trackPaint.color = 0xB3FFFFFF.toInt()
        trackFill.style = Paint.Style.FILL
        trackFill.color = 0xB3FFFFFF.toInt()
        colorFill.style = Paint.Style.FILL
        numPaint.textSize = 30f * d
        numPaint.textAlign = Paint.Align.CENTER
        labelPaint.textSize = 9.5f * d
        labelPaint.textAlign = Paint.Align.CENTER
        labelPaint.color = 0xFFB0BEC5.toInt()
    }

    fun setAqi(value: Int?, color: Int) {
        aqi = value?.coerceIn(0, 500)
        ringColor = color
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val s = (110f * d).toInt()
        setMeasuredDimension(resolveSize(s, widthMeasureSpec), resolveSize(s, heightMeasureSpec))
    }

    private fun px(a: Float, rad: Float, cx: Float): Float =
        cx + rad * cos(Math.toRadians(a.toDouble())).toFloat()

    private fun py(a: Float, rad: Float, cy: Float): Float =
        cy + rad * sin(Math.toRadians(a.toDouble())).toFloat()

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = min(cx, cy) - 5f * d
        if (r <= 0f) return
        val sw = 4.5f * d
        val outerR = r + sw / 2f
        val innerR = r - sw / 2f
        centerRect.set(cx - r, cy - r, cx + r, cy + r)
        outerRect.set(cx - outerR, cy - outerR, cx + outerR, cy + outerR)
        innerRect.set(cx - innerR, cy - innerR, cx + innerR, cy + innerR)

        val v = aqi
        if (v == null || v <= 0) {
            canvas.drawArc(centerRect, START_DEG, SWEEP_DEG, false, trackPaint)
        } else {
            val sweep = SWEEP_DEG * v / 500f
            val end = START_DEG + sweep
            val gapDeg = Math.toDegrees((2.2f * d / r).toDouble()).toFloat()
            val w = end + gapDeg

            // Белая дорожка: косой срез на старте, скруглённый конец справа.
            if (w < END_DEG - 1f) {
                trackPath.reset()
                trackPath.moveTo(px(w, outerR, cx), py(w, outerR, cy))
                trackPath.arcTo(outerRect, w, END_DEG - w)
                trackPath.lineTo(px(END_DEG, innerR, cx), py(END_DEG, innerR, cy))
                trackPath.arcTo(innerRect, END_DEG, -(END_DEG - (w - SKEW_DEG)))
                trackPath.close()
                canvas.drawPath(trackPath, trackFill)
                canvas.drawCircle(px(END_DEG, r, cx), py(END_DEG, r, cy), sw / 2f, trackFill)
            }

            // Цветная дуга: скруглённый старт слева, косой срез на конце.
            colorFill.color = ringColor
            colorPath.reset()
            colorPath.moveTo(px(START_DEG, outerR, cx), py(START_DEG, outerR, cy))
            colorPath.arcTo(outerRect, START_DEG, sweep)
            colorPath.lineTo(px(end - SKEW_DEG, innerR, cx), py(end - SKEW_DEG, innerR, cy))
            colorPath.arcTo(innerRect, end - SKEW_DEG, -(sweep - SKEW_DEG))
            colorPath.close()
            canvas.drawPath(colorPath, colorFill)
            canvas.drawCircle(px(START_DEG, r, cx), py(START_DEG, r, cy), sw / 2f, colorFill)
        }

        // Как в WM8: число по центру чуть ниже середины, AQI сразу под ним.
        numPaint.color = if (v != null) ringColor else 0xFFECEFF1.toInt()
        canvas.drawText(v?.toString() ?: "—", cx, cy + 15f * d, numPaint)
        canvas.drawText("AQI", cx, cy + 31f * d, labelPaint)
    }
}
