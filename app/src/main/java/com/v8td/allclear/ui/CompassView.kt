package com.v8td.allclear.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import androidx.core.graphics.PathParser
import kotlin.math.cos
import kotlin.math.sin

/**
 * Указатель направления ветра (левый край плитки ветра).
 * Как у приборов: риски ВНУТРИ шкалы, буквы СНАРУЖИ (N вверху).
 * Стрелка — закрашенный «навигационный» указатель (точный путь из SVG),
 * монохромная в цвет подписи, показывает КУДА дует (направление + 180°).
 */
class CompassView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val d = resources.displayMetrics.density
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val needlePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val needlePath: Path = PathParser.createPathFromPathData(ARROW_SOLID)
    private var dir = 0

    private val labels = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")

    companion object {
        /** Закрашенный навигационный указатель (вариант 2), viewBox 24x24, остриё вверх. */
        private const val ARROW_SOLID =
            "M12 2c-.13 0-.26.05-.36.15-.05.05-.08.11-.11.17L3.95 21.26" +
            "c-.07.19-.03.4.12.55.17.17.45.19.65.04L12 16.4l7.28 5.45" +
            "c.18.14.42.14.6 0 .02-.01.04-.03.05-.04.15-.15.19-.36.12-.54" +
            "L12.47 2.32c-.03-.06-.06-.12-.11-.17-.1-.1-.23-.15-.36-.15Z"
    }

    init {
        tickPaint.style = Paint.Style.STROKE
        tickPaint.strokeWidth = 1.4f * d
        tickPaint.strokeCap = Paint.Cap.ROUND
        tickPaint.color = 0xB3FFFFFF.toInt()
        labelPaint.textSize = 6f * d
        labelPaint.textAlign = Paint.Align.CENTER
        labelPaint.color = 0xB3FFFFFF.toInt()
        needlePaint.style = Paint.Style.FILL
        needlePaint.color = 0xB3FFFFFF.toInt()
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
            // Риски ВНУТРИ шкалы.
            canvas.drawLine(
                cx + sx * (r - 8f * d), cy - cyr * (r - 8f * d),
                cx + sx * (r - 11f * d), cy - cyr * (r - 11f * d),
                tickPaint
            )
            // Буквы СНАРУЖИ.
            val lr = r - 3f * d
            canvas.drawText(
                labels[k],
                cx + sx * lr,
                cy - cyr * lr + labelPaint.textSize / 3f,
                labelPaint
            )
        }

        // Стрелка между рисками и центром, остриём КУДА дует.
        val tip = r - 12f * d
        val s = tip / 10f   // остриё SVG на (12,2): расстояние от центра 10
        canvas.save()
        canvas.translate(cx, cy)
        canvas.rotate((dir + 180).toFloat())
        canvas.scale(s, s)
        canvas.translate(-12f, -12f)
        canvas.drawPath(needlePath, needlePaint)
        canvas.restore()
        canvas.drawCircle(cx, cy, 1.6f * d, needlePaint)
    }
}
