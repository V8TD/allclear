package com.v8td.allclear.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import kotlin.math.cos
import kotlin.math.sin

/**
 * Указатель направления ветра (левый край плитки ветра).
 * Без внешнего круга: 8 делений + крупные подписи N/NE/E/SE/S/SW/W/NW (N вверху),
 * стрелка поворачивается по направлению ветра (откуда дует).
 */
class CompassView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val d = resources.displayMetrics.density
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val northPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val southPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val needle = Path()
    private var dir = 0

    private val labels = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")

    init {
        tickPaint.style = Paint.Style.STROKE
        tickPaint.strokeWidth = 1.4f * d
        tickPaint.strokeCap = Paint.Cap.ROUND
        tickPaint.color = 0xB3FFFFFF.toInt()
        labelPaint.textSize = 6f * d
        labelPaint.textAlign = Paint.Align.CENTER
        labelPaint.color = 0xB3FFFFFF.toInt()
        northPaint.style = Paint.Style.FILL
        northPaint.color = 0xFFFF9800.toInt()
        southPaint.style = Paint.Style.STROKE
        southPaint.strokeWidth = 2f * d
        southPaint.strokeCap = Paint.Cap.ROUND
        southPaint.color = 0xB3FFFFFF.toInt()
    }

    fun setDirection(deg: Int) {
        dir = deg
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val s = (48f * d).toInt()
        setMeasuredDimension(resolveSize(s, widthMeasureSpec), resolveSize(s, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = minOf(cx, cy) - 1f * d
        for (k in 0 until 8) {
            val a = Math.toRadians(k * 45.0)
            val sx = sin(a).toFloat()
            val cyr = cos(a).toFloat()
            canvas.drawLine(
                cx + sx * r, cy - cyr * r,
                cx + sx * (r - 2.5f * d), cy - cyr * (r - 2.5f * d),
                tickPaint
            )
            val lr = r - 7f * d
            canvas.drawText(
                labels[k],
                cx + sx * lr,
                cy - cyr * lr + labelPaint.textSize / 3f,
                labelPaint
            )
        }
        canvas.save()
        canvas.rotate(dir.toFloat(), cx, cy)
        // Хвост стрелки.
        canvas.drawLine(cx, cy, cx, cy + r - 4f * d, southPaint)
        // Остриё (оранжевое) указывает направление.
        needle.reset()
        needle.moveTo(cx, cy - r + 3f * d)
        needle.lineTo(cx - 3f * d, cy - 2f * d)
        needle.lineTo(cx + 3f * d, cy - 2f * d)
        needle.close()
        canvas.drawPath(needle, northPaint)
        canvas.restore()
        canvas.drawCircle(cx, cy, 2f * d, northPaint)
    }
}
