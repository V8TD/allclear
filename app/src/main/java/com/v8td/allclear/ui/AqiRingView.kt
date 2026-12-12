package com.v8td.allclear.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.AttributeSet
import android.view.View
import com.v8td.allclear.R
import kotlin.math.min

/**
 * Кольцо качества воздуха: светлая дорожка с РАЗРЫВОМ СНИЗУ (100°),
 * цветная дуга от левого нижнего конца по доле индекса (0–500).
 * В центре число (цвет категории) и AQI, в разрыве снизу — подпись
 * «Индекс качества воздуха» в две строки (StaticLayout, строится один раз).
 * null = данных нет: дорожка + прочерк.
 * Размер 132dp, линия дорожки 4dp / дуги 5.6dp (толще, ближе к WM8).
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
    private val captionPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private var aqi: Int? = null
    private var ringColor = 0xFF4CAF50.toInt()
    private val caption: String = context.getString(R.string.aqi_ring_caption)
    private var captionLayout: StaticLayout? = null
    private var captionKey = ""

    companion object {
        private const val GAP_DEG = 100f
        private const val START_DEG = 90f + GAP_DEG / 2f
        private const val SWEEP_DEG = 360f - GAP_DEG
    }

    init {
        trackPaint.style = Paint.Style.STROKE
        trackPaint.strokeWidth = 4f * d
        trackPaint.strokeCap = Paint.Cap.ROUND
        trackPaint.color = 0xB3FFFFFF.toInt()
        arcPaint.style = Paint.Style.STROKE
        arcPaint.strokeWidth = 5.6f * d
        arcPaint.strokeCap = Paint.Cap.ROUND
        numPaint.textSize = 30f * d
        numPaint.textAlign = Paint.Align.CENTER
        labelPaint.textSize = 10f * d
        labelPaint.textAlign = Paint.Align.CENTER
        labelPaint.color = 0xFFB0BEC5.toInt()
        captionPaint.textSize = 10.5f * d
        captionPaint.color = 0xFFB0BEC5.toInt()
    }

    fun setAqi(value: Int?, color: Int) {
        aqi = value?.coerceIn(0, 500)
        ringColor = color
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val s = (132f * d).toInt()
        setMeasuredDimension(resolveSize(s, widthMeasureSpec), resolveSize(s, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = min(cx, cy) - 5f * d
        if (r <= 0f) return
        rect.set(cx - r, cy - r, cx + r, cy + r)

        canvas.drawArc(rect, START_DEG, SWEEP_DEG, false, trackPaint)
        val v = aqi
        if (v != null && v > 0) {
            arcPaint.color = ringColor
            canvas.drawArc(rect, START_DEG, SWEEP_DEG * v / 500f, false, arcPaint)
        }

        numPaint.color = if (v != null) ringColor else 0xFFECEFF1.toInt()
        canvas.drawText(v?.toString() ?: "—", cx, cy - 2f * d, numPaint)
        canvas.drawText("AQI", cx, cy + 12f * d, labelPaint)

        // Подпись в разрыве снизу: две строки, по центру, внутри габарита кольца.
        val w = (2f * r * 0.8f).toInt()
        if (w <= 0) return
        val key = "$w|$caption"
        if (key != captionKey || captionLayout == null) {
            captionKey = key
            captionLayout = StaticLayout.Builder
                .obtain(caption, 0, caption.length, captionPaint, w)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setLineSpacing(0f, 1f)
                .build()
        }
        val cl = captionLayout ?: return
        canvas.save()
        canvas.translate(cx - cl.width / 2f, cy + 24f * d)
        cl.draw(canvas)
        canvas.restore()
    }
}
