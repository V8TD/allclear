package com.v8td.allclear.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import androidx.core.graphics.PathParser
import com.v8td.allclear.R
import kotlin.math.cos
import kotlin.math.sin

/**
 * Указатель направления ветра (левый край плитки ветра).
 * Риски ВНУТРИ шкалы, буквы СНАРУЖИ (N вверху).
 * Стрелка — сплошной навигационный указатель с разлётом хвоста 90° (выбор Виктора),
 * остриё на расстоянии 7.5 от центра viewBox 24. Цвет = R.color.tile_content (общий с иконками).
 * Показывает КУДА дует (dir + 180). Без центральной точки-«оси».
 */
class CompassView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val d = resources.displayMetrics.density
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val needlePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val needlePath: Path = PathParser.createPathFromPathData(ARROW_90)
    private var dir = 0
    private val labels = arrayOf("N ", "NE ", "E ", "SE ", "S ", "SW ", "W ", "NW ")

    companion object {
        /** Сплошной указатель, хвост 90°, остриё (12, 4.5) — радиус 7.5. Симметричный. */
        private const val ARROW_90 =
            "M12 4.5c-.1 0-.2.04-.27.11l-.08.13L6.7 17.3" +
            "c-.05.14-.02.3.09.41.13.13.34.14.49.03L12 14.8l4.72 2.94" +
            "c.15.11.36.1.49-.03.11-.11.14-.27.09-.41L12.35 4.74l-.08-.13" +
            "c-.07-.07-.17-.11-.27-.11Z"
    }

    init {
        val content = ContextCompat.getColor(context, R.color.tile_content)
        tickPaint.style = Paint.Style.STROKE
        tickPaint.strokeWidth = 1.4f * d
        tickPaint.strokeCap = Paint.Cap.ROUND
        tickPaint.color = content
        labelPaint.textSize = 6f * d
        labelPaint.textAlign = Paint.Align.CENTER
        labelPaint.color = content
        needlePaint.style = Paint.Style.FILL
        needlePaint.color = content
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

        // Стрелка: остриё на r-16dp → зазор ~5dp до внутреннего конца рисок (r-11dp).
        // Хвост 90° по радиусу равен острию (7.5/7.5) — тоже не достаёт до рисок.
        val tip = r - 16f * d
        val s = tip / 7.5f
        canvas.save()
        canvas.translate(cx, cy)
        canvas.rotate((dir + 180).toFloat())
        canvas.scale(s, s)
        canvas.translate(-12f, -12f)
        canvas.drawPath(needlePath, needlePaint)
        canvas.restore()
    }
}
