package com.v8td.allclear.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import kotlin.math.min

/**
 * Кольцо качества воздуха: серая дорожка + цветная дуга по доле индекса (0–500),
 * в центре число и подпись AQI. Цвет приходит из адаптера (категория).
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
    private var aqi = 0
    private var ringColor = 0xFF4CAF50.toInt()

    init {
        trackPaint.style = Paint.Style.STROKE
        trackPaint.strokeWidth = 5f * d
        trackPaint.color = 0x33FFFFFF
        arcPaint.style = Paint.Style.STROKE
        arcPaint.strokeWidth = 5f * d
        arcPaint.strokeCap = Paint.Cap.ROUND
        numPaint.textSize = 24f * d
        numPaint.textAlign = Paint.Align.CENTER
        numPaint.color = 0xFFFFFFFF.toInt()
        labelPaint.textSize = 9f * d
        labelPaint.textAlign = Paint.Align.CENTER
        labelPaint.color = 0xFFB0BEC5.toInt()
    }

    fun setAqi(value: Int, color: Int) {
        aqi = value.coerceIn(0, 500)
        ringColor = color
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val s = (96f * d).toInt()
        setMeasuredDimension(resolveSize(s, widthMeasureSpec), resolveSize(s, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = min(cx, cy) - 4f * d
        rect.set(cx - r, cy - r, cx + r, cy + r)
        canvas.drawArc(rect, 0f, 360f, false, trackPaint)
        arcPaint.color = ringColor
        val sweep = aqi / 500f * 360f
        if (sweep > 0.5f) canvas.drawArc(rect, -90f, sweep, false, arcPaint)
        canvas.drawText(aqi.toString(), cx, cy + 2f * d, numPaint)
        canvas.drawText("AQI", cx, cy + 15f * d, labelPaint)
    }
}
