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
 * Компас плитки ветра: кольцо + 8 делений с подписями (N вверху),
 * стрелка поворачивается по направлению ветра (откуда дует).
 * Подписи и кольцо — в цвет подписи плитки; стрелка — акцентная.
 */
class CompassView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val d = resources.displayMetrics.density
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val northPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val southPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val needle = Path()
    private var dir = 0

    private val labels = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")

    init {
        ringPaint.style = Paint.Style.STROKE
        ringPaint.strokeWidth = 1.2f * d
        ringPaint.color = 0xB3FFFFFF.toInt()
        tickPaint.style = Paint.Style.STROKE
        tickPaint.strokeWidth = 1.2f * d
        tickPaint.strokeCap = Paint.Cap.ROUND
        tickPaint.color = 0xB3FFFFFF.toInt()
        labelPaint.textSize = 4.5f * d
        labelPaint.textAlign = Paint.Align.CENTER
        labelPaint.color = 0xB3FFFFFF.toInt()
        northPaint.style = Paint.Style.FILL
        northPaint.color = 0xFFFF9800.toInt()
        southPaint.style = Paint.Style.FILL
        southPaint.color = 0xB3FFFFFF.toInt()
    }

    fun setDirection(deg: Int) {
        dir = deg
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val s = (40f * d).toInt()
        setMeasuredDimension(resolveSize(s, widthMeasureSpec), resolveSize(s, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = minOf(cx, cy) - 1f * d
        canvas.drawCircle(cx, cy, r, ringPaint)
        for (k in 0 until 8) {
            val a = Math.toRadians(k * 45.0)
            val sx = sin(a).toFloat()
            val cyr = cos(a).toFloat()
            canvas.drawLine(
                cx + sx * r, cy - cyr * r,
                cx + sx * (r - 2f * d), cy - cyr * (r - 2f * d),
                tickPaint
            )
            val lr = r - 5.5f * d
            canvas.drawText(
                labels[k],
                cx + sx * lr,
                cy - cyr * lr + labelPaint.textSize / 3f,
                labelPaint
            )
        }
        canvas.save()
        canvas.rotate(dir.toFloat(), cx, cy)
        needle.reset()
        needle.moveTo(cx, cy - r + 3f * d)
        needle.lineTo(cx - 2f * d, cy)
        needle.lineTo(cx + 2f * d, cy)
        needle.close()
        canvas.drawPath(needle, northPaint)
        needle.reset()
        needle.moveTo(cx, cy + r - 3f * d)
        needle.lineTo(cx - 2f * d, cy)
        needle.lineTo(cx + 2f * d, cy)
        needle.close()
        canvas.drawPath(needle, southPaint)
        canvas.restore()
        canvas.drawCircle(cx, cy, 1.5f * d, ringPaint)
    }
}
