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
 * 8 делений + подписи N/NE/E/SE/S/SW/W/NW (N вверху), всё в цвет подписи плитки.
 * Стрелка МОНОХРОМНАЯ, вида «>--->», короткая (не перекрывает буквы),
 * указывает КУДА дует (направление + 180°).
 */
class CompassView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val d = resources.displayMetrics.density
    private val markPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shaftPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val headPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val needle = Path()
    private var dir = 0

    private val labels = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")

    init {
        markPaint.style = Paint.Style.STROKE
        markPaint.strokeWidth = 1.4f * d
        markPaint.strokeCap = Paint.Cap.ROUND
        markPaint.color = 0xB3FFFFFF.toInt()
        labelPaint.textSize = 6f * d
        labelPaint.textAlign = Paint.Align.CENTER
        labelPaint.color = 0xB3FFFFFF.toInt()
        shaftPaint.style = Paint.Style.STROKE
        shaftPaint.strokeWidth = 2f * d
        shaftPaint.strokeCap = Paint.Cap.ROUND
        shaftPaint.color = 0xB3FFFFFF.toInt()
        headPaint.style = Paint.Style.FILL
        headPaint.color = 0xB3FFFFFF.toInt()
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
                markPaint
            )
            val lr = r - 7f * d
            canvas.drawText(
                labels[k],
                cx + sx * lr,
                cy - cyr * lr + labelPaint.textSize / 3f,
                labelPaint
            )
        }
        // Короткая монохромная стрелка «>--->», указывает КУДА дует.
        val l = r - 13f * d
        canvas.save()
        canvas.rotate((dir + 180).toFloat(), cx, cy)
        canvas.drawLine(cx, cy + l, cx, cy - l + 4f * d, shaftPaint)
        // Оперение хвоста.
        canvas.drawLine(cx, cy + l, cx - 2.4f * d, cy + l - 4f * d, shaftPaint)
        canvas.drawLine(cx, cy + l, cx + 2.4f * d, cy + l - 4f * d, shaftPaint)
        canvas.drawLine(cx, cy + l - 3f * d, cx - 2f * d, cy + l - 6.5f * d, shaftPaint)
        canvas.drawLine(cx, cy + l - 3f * d, cx + 2f * d, cy + l - 6.5f * d, shaftPaint)
        // Остриё.
        needle.reset()
        needle.moveTo(cx, cy - l)
        needle.lineTo(cx - 2.6f * d, cy - l + 5f * d)
        needle.lineTo(cx + 2.6f * d, cy - l + 5f * d)
        needle.close()
        canvas.drawPath(needle, headPaint)
        canvas.restore()
        canvas.drawCircle(cx, cy, 1.6f * d, headPaint)
    }
}
