package com.v8td.allclear.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.AttributeSet
import android.view.View
import com.v8td.allclear.R
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Кольцо качества воздуха: светлая дорожка с РАЗРЫВОМ СНИЗУ (100°).
 * Цветная дуга = указатель: заканчивается ЗАОСТРЁННЫМ кончиком (жало),
 * белая дорожка начинается с ОТВЕТНОГО V-выреза, зазор между ними ~1dp.
 * В центре крупное число (42dp, цвет категории) и AQI;
 * в разрыве снизу — подпись «Индекс качества воздуха» в две строки.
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
    private val captionPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val centerRect = RectF()
    private val outerRect = RectF()
    private val innerRect = RectF()
    private val colorPath = Path()
    private val trackPath = Path()
    private var aqi: Int? = null
    private var ringColor = 0xFF4CAF50.toInt()
    private val caption: String = context.getString(R.string.aqi_ring_caption)
    private var captionLayout: StaticLayout? = null
    private var captionKey = ""

    companion object {
        private const val GAP_DEG = 100f
        private const val START_DEG = 90f + GAP_DEG / 2f
        private const val SWEEP_DEG = 360f - GAP_DEG
        private const val END_DEG = START_DEG + SWEEP_DEG
    }

    init {
        trackPaint.style = Paint.Style.STROKE
        trackPaint.strokeWidth = 5f * d
        trackPaint.strokeCap = Paint.Cap.ROUND
        trackPaint.color = 0xB3FFFFFF.toInt()
        trackFill.style = Paint.Style.FILL
        trackFill.color = 0xB3FFFFFF.toInt()
        colorFill.style = Paint.Style.FILL
        numPaint.textSize = 42f * d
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

    private fun px(a: Float, rad: Float, cx: Float): Float =
        cx + rad * cos(Math.toRadians(a.toDouble())).toFloat()

    private fun py(a: Float, rad: Float, cy: Float): Float =
        cy + rad * sin(Math.toRadians(a.toDouble())).toFloat()

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = min(cx, cy) - 5f * d
        if (r <= 0f) return
        val sw = 5f * d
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
            // Жало указателя и ответный вырез белой дорожки, зазор ~1dp.
            val tipAng = Math.toDegrees((sw * 2.2f / r).toDouble()).toFloat()
            val gapAng = Math.toDegrees((1.2f * d / r).toDouble()).toFloat()
            val notchAng = tipAng
            val w = end + tipAng + gapAng + notchAng

            if (w < END_DEG - 0.5f) {
                trackPath.reset()
                trackPath.moveTo(px(w, outerR, cx), py(w, outerR, cy))
                trackPath.arcTo(outerRect, w, END_DEG - w)
                trackPath.lineTo(px(END_DEG, innerR, cx), py(END_DEG, innerR, cy))
                trackPath.arcTo(innerRect, END_DEG, -(END_DEG - w))
                trackPath.lineTo(px(w - notchAng, r, cx), py(w - notchAng, r, cy))
                trackPath.close()
                canvas.drawPath(trackPath, trackFill)
                canvas.drawCircle(px(END_DEG, r, cx), py(END_DEG, r, cy), sw / 2f, trackFill)
            }

            colorFill.color = ringColor
            colorPath.reset()
            colorPath.moveTo(px(START_DEG, outerR, cx), py(START_DEG, outerR, cy))
            colorPath.arcTo(outerRect, START_DEG, sweep)
            colorPath.lineTo(px(end + tipAng, r, cx), py(end + tipAng, r, cy))
            colorPath.lineTo(px(end, innerR, cx), py(end, innerR, cy))
            colorPath.arcTo(innerRect, end, -sweep)
            colorPath.close()
            canvas.drawPath(colorPath, colorFill)
            canvas.drawCircle(px(START_DEG, r, cx), py(START_DEG, r, cy), sw / 2f, colorFill)
        }

        numPaint.color = if (v != null) ringColor else 0xFFECEFF1.toInt()
        canvas.drawText(v?.toString() ?: "—", cx, cy - 6f * d, numPaint)
        canvas.drawText("AQI", cx, cy + 16f * d, labelPaint)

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
