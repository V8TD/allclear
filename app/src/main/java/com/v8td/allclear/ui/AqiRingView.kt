package com.v8td.allclear.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import kotlin.math.min

/**
 * Кольцо качества воздуха как в WM8: тонкая светлая дорожка,
 * цветная дуга от низа по доле индекса (0–500), внутри цветное число и AQI.
 * null = данных нет: только дорожка и прочерк.
 */
class AqiRingView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val d = resources.displayMetrics.density
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val numPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private var aqi: Int? = null
    private var ringColor = 0xFF4CAF50.toInt()

    init {
        trackPaint.style = Paint.Style.STROKE
        trackPaint.strokeWidth = 2.2f * d
        trackPaint.color = 0xB3FFFFFF.toInt()
        arcPaint.style = Paint.Style.STROKE
        arcPaint.strokeWidth = 3.2f * d
        arcPaint.strokeCap = Paint.Cap.ROUND
        numPaint.textSize = 30f * d
        numPaint.textAlign = Paint.Align.CENTER
        labelPaint.textSize = 10f * d
        labelPaint.textAlign = Paint.Align.CENTER
        labelPaint.color = 0xFFB0BEC5.toInt()
    }

    fun setAqi(value: Int?, color: Int) {
        aqi = value?.coerceIn(0, 500)
        ringColor = color
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val s = (120f * d).toInt()
        setMeasuredDimension(resolveSize(s, widthMeasureSpec), resolveSize(s, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = min(cx, cy) - 3f * d
        rect.set(cx - r, cy - r, cx + r, cy + r)
        canvas.drawArc(rect, 0f, 360f, false, trackPaint)
        val v = aqi
        if (v != null && v > 0) {
            arcPaint.color = ringColor
            canvas.drawArc(rect, 90f, v / 500f * 360f, false, arcPaint)
        }
        numPaint.color = if (v != null) ringColor else 0xFFECEFF1.toInt()
        canvas.drawText(v?.toString() ?: "—", cx, cy + 6f * d, numPaint)
        canvas.drawText("AQI", cx, cy + 20f * d, labelPaint)
    }
}
