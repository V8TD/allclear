package com.v8td.allclear.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import androidx.core.content.ContextCompat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

data class HourlyColumn(
    val time: String,
    val date: String?,
    val prob: Int?,
    val temp: Double,
    val iconRes: Int,
    val code: Int,
    val marker: Int = 0,
    val windMs: Double? = null,
    val windDir: Int? = null,
    val mm: Double? = null,
    val wmo: Int? = null
)

data class DailyColumn(
    val day: String,
    val date: String,
    val desc: String,
    val iconRes: Int,
    val max: Double,
    val min: Double,
    val prob: Int?,
    val code: Int = 3200,
    val windMs: Double? = null,
    val windDir: Int? = null,
    val mm: Double? = null,
    val wmo: Int? = null
)

/**
 * База лент WM8. Масштаб 1.25 + увеличенные базовые шрифты/иконки. ОБЕ ленты: 5 колонок.
 * Маркер восхода/заката: горизонт + половинка солнца + лучики + треугольник с просветом.
 * Кисть зонтика и контур капли создаются один раз (поля класса).
 * ИКОНКИ ИНТЕНСИВНОСТИ (стандарт): схема-знаки поверх облака —
 * 1/2/3 капли (дождь/морось/ливень), 1/2/3 снежинки (снег/снегопад),
 * солнце выглядывает у ливня/снегопада, облако темнее при сильном,
 * молния у грозы (+град), капля+снежинка у мокрого/ледяного.
 * Рисуются только при наличии wmo; иначе прежняя векторная иконка.
 * Цикл покачивания продолжается только пока вид показан (isShown).
 */
open class StripView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    companion object {
        private const val SCALE = 1.25f
    }

    protected val d = resources.displayMetrics.density * SCALE
    protected val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    protected var columns = 0
    protected open val colW = 58f * d
    protected open val stripH = 150f * d

    protected val textSmall = Paint(Paint.ANTI_ALIAS_FLAG)
    protected val textValue = Paint(Paint.ANTI_ALIAS_FLAG)
    protected val textTemp = Paint(Paint.ANTI_ALIAS_FLAG)
    protected val curvePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    protected val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    protected val dotInner = Paint(Paint.ANTI_ALIAS_FLAG)
    protected val dashPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    protected val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    protected val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    protected val markerStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    protected val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    protected val barOutlinePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    protected val barFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    protected val umbrellaFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    protected val cloudPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    protected val dropMarkPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    protected val flakePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    protected val boltPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    protected val sunPeekPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    protected val icons = ArrayList<Drawable?>()
    protected val path = Path()
    protected val markerRect = RectF()
    protected val markerTriPath = Path()
    protected val glyphRect = RectF()
    protected val barRect = RectF()
    protected val windArrowPath = Path()
    protected val dropPath = Path()
    protected val cloudPath = Path()
    protected val flakePath = Path()
    protected val boltPath = Path()

    private var tDownX = 0f
    private var tDownY = 0f

    init {
        textSmall.textSize = 12f * d
        textSmall.textAlign = Paint.Align.CENTER
        textSmall.color = 0xFF90A4AE.toInt()
        textValue.textSize = 15f * d
        textValue.textAlign = Paint.Align.CENTER
        textValue.color = 0xFFECEFF1.toInt()
        textTemp.textSize = 14f * d
        textTemp.textAlign = Paint.Align.CENTER
        textTemp.color = 0xFFECEFF1.toInt()
        curvePaint.style = Paint.Style.STROKE
        curvePaint.strokeWidth = 2.2f * d
        curvePaint.strokeCap = Paint.Cap.ROUND
        curvePaint.strokeJoin = Paint.Join.ROUND
        dotPaint.style = Paint.Style.FILL
        dotInner.style = Paint.Style.FILL
        dotInner.color = 0xFF263238.toInt()
        dashPaint.style = Paint.Style.STROKE
        dashPaint.strokeWidth = 1f * d
        dashPaint.color = 0x40FFFFFF
        dashPaint.pathEffect = DashPathEffect(floatArrayOf(3f * d, 3f * d), 0f)
        dividerPaint.style = Paint.Style.STROKE
        dividerPaint.strokeWidth = 1f * d
        dividerPaint.color = 0x33FFFFFF
        markerPaint.style = Paint.Style.FILL
        markerPaint.color = 0xFFFFE082.toInt()
        markerStrokePaint.style = Paint.Style.STROKE
        markerStrokePaint.strokeWidth = 2f * d
        markerStrokePaint.strokeCap = Paint.Cap.ROUND
        markerStrokePaint.strokeJoin = Paint.Join.ROUND
        markerStrokePaint.color = 0xFFFFE082.toInt()
        glyphPaint.style = Paint.Style.STROKE
        glyphPaint.strokeWidth = 1.6f * d
        glyphPaint.strokeCap = Paint.Cap.ROUND
        glyphPaint.strokeJoin = Paint.Join.ROUND
        barOutlinePaint.style = Paint.Style.STROKE
        barOutlinePaint.strokeWidth = 1f * d
        barOutlinePaint.color = 0x5578909C
        barFillPaint.style = Paint.Style.FILL
        barFillPaint.color = 0xFF4FC3F7.toInt()
        umbrellaFillPaint.style = Paint.Style.FILL
        cloudPaint.style = Paint.Style.FILL
        dropMarkPaint.style = Paint.Style.FILL
        dropMarkPaint.color = 0xFF4FC3F7.toInt()
        flakePaint.style = Paint.Style.STROKE
        flakePaint.strokeWidth = 1.4f * d
        flakePaint.strokeCap = Paint.Cap.ROUND
        flakePaint.color = 0xFFECEFF1.toInt()
        boltPaint.style = Paint.Style.FILL
        boltPaint.color = 0xFFFFE082.toInt()
        sunPeekPaint.style = Paint.Style.FILL
        sunPeekPaint.color = 0xFFFFE082.toInt()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = (columns * colW).toInt()
        val h = stripH.toInt()
        setMeasuredDimension(resolveSize(w, widthMeasureSpec), resolveSize(h, heightMeasureSpec))
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                tDownX = ev.x
                tDownY = ev.y
                guardHorizontal(true)
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = ev.x - tDownX
                val dy = ev.y - tDownY
                if (abs(dy) > abs(dx) * 1.2f && abs(dy) > touchSlop) guardHorizontal(false)
            }
        }
        return true
    }

    private fun guardHorizontal(disallow: Boolean) {
        val hsv = parent ?: return
        val above = hsv.parent ?: return
        above.requestDisallowInterceptTouchEvent(disallow)
    }

    protected fun cx(i: Int): Float = colW * i + colW / 2f
    protected fun tempLabel(v: Double): String = "${v.roundToInt()}°"
    protected fun mmLabel(v: Double): String =
        if (v < 10.0) String.format(Locale.US, "%.1f", v) else v.roundToInt().toString()
    protected fun mmText(mm: Double?): String =
        if (mm != null) "${mmLabel(mm)} мм" else "—"
    protected fun mmColor(mm: Double?): Int =
        if (mm != null && mm > 0.0) 0xFF4FC3F7.toInt() else 0xFF78909C.toInt()

    protected fun fit(text: String, maxW: Float, p: Paint): String {
        if (p.measureText(text) <= maxW) return text
        var t = text
        while (t.isNotEmpty() && p.measureText("$t…") > maxW) t = t.dropLast(1)
        return "$t…"
    }

    protected fun loadColumnIcons(codes: List<Int>, fallbacks: List<Int>) {
        icons.clear()
        for (i in codes.indices) {
            icons.add(WeatherIconPacks.drawableFor(context, codes[i], fallbacks.getOrNull(i) ?: 0))
        }
    }

    protected fun drawIcon(
        canvas: Canvas,
        i: Int,
        centerY: Float,
        size: Float,
        dx: Float = 0f,
        dy: Float = 0f
    ) {
        val dr = icons.getOrNull(i) ?: return
        val x = cx(i) + dx
        val y = centerY + dy
        dr.setBounds(
            (x - size / 2f).toInt(), (y - size / 2f).toInt(),
            (x + size / 2f).toInt(), (y + size / 2f).toInt()
        )
        dr.draw(canvas)
    }

    protected fun drawUmbrella(canvas: Canvas, x: Float, y: Float, r: Float, color: Int) {
        umbrellaFillPaint.color = color
        glyphRect.set(x - r, y - r, x + r, y + r)
        canvas.drawArc(glyphRect, 180f, 180f, true, umbrellaFillPaint)
        glyphPaint.color = color
        canvas.drawLine(x, y, x, y + r * 1.3f, glyphPaint)
        canvas.drawLine(x, y + r * 1.3f, x + r * 0.4f, y + r * 1.3f, glyphPaint)
    }

    protected fun drawDrop(canvas: Canvas, x: Float, y: Float, r: Float, paint: Paint) {
        dropPath.reset()
        dropPath.moveTo(x, y - r * 1.2f)
        dropPath.cubicTo(x + r, y - r * 0.2f, x + r, y + r * 0.8f, x, y + r)
        dropPath.cubicTo(x - r, y + r * 0.8f, x - r, y - r * 0.2f, x, y - r * 1.2f)
        dropPath.close()
        canvas.drawPath(dropPath, paint)
    }

    protected fun drawAmountBar(canvas: Canvas, x: Float, topY: Float, h: Float, w: Float, mm: Double?) {
        barRect.set(x - w / 2f, topY, x + w / 2f, topY + h)
        canvas.drawRect(barRect, barOutlinePaint)
        if (mm != null && mm > 0.0) {
            val frac = (mm / 5.0).coerceIn(0.0, 1.0).toFloat()
            val fh = h * frac
            barRect.set(x - w / 2f, topY + h - fh, x + w / 2f, topY + h)
            canvas.drawRect(barRect, barFillPaint)
        }
    }

    protected fun drawWindArrow(canvas: Canvas, x: Float, y: Float, dirDeg: Int, size: Float, color: Int) {
        glyphPaint.color = color
        canvas.save()
        canvas.translate(x, y)
        canvas.rotate((dirDeg + 180).toFloat())
        windArrowPath.reset()
        windArrowPath.moveTo(0f, -size)
        windArrowPath.lineTo(0f, size)
        windArrowPath.moveTo(0f, -size)
        windArrowPath.lineTo(-size * 0.5f, -size * 0.3f)
        windArrowPath.moveTo(0f, -size)
        windArrowPath.lineTo(size * 0.5f, -size * 0.3f)
        canvas.drawPath(windArrowPath, glyphPaint)
        canvas.restore()
    }

    protected fun drawCurve(canvas: Canvas, ys: FloatArray, color: Int) {
        if (ys.isEmpty()) return
        curvePaint.color = color
        path.reset()
        path.moveTo(cx(0), ys[0])
        for (i in 0 until ys.size - 1) {
            val i0 = if (i > 0) i - 1 else i
            val i3 = if (i + 2 < ys.size) i + 2 else i + 1
            val x1 = cx(i); val y1 = ys[i]
            val x2 = cx(i + 1); val y2 = ys[i + 1]
            val c1x = x1 + (x2 - cx(i0)) / 6f
            val c1y = y1 + (y2 - ys[i0]) / 6f
            val c2x = x2 - (cx(i3) - x1) / 6f
            val c2y = y2 - (ys[i3] - ys[i0]) / 6f
            path.cubicTo(c1x, c1y, c2x, c2y, x2, y2)
        }
        canvas.drawPath(path, curvePaint)
        dotPaint.color = color
        for (i in ys.indices) {
            canvas.drawCircle(cx(i), ys[i], 3.2f * d, dotPaint)
            canvas.drawCircle(cx(i), ys[i], 1.6f * d, dotInner)
        }
    }

    protected fun bandY(value: Double, mn: Double, mx: Double, top: Float, bottom: Float): Float {
        val span = if (mx - mn < 0.001) 1.0 else mx - mn
        return (bottom - ((value - mn) / span) * (bottom - top)).toFloat()
    }

    protected fun drawDash(canvas: Canvas, i: Int, fromY: Float, toY: Float) {
        val x = cx(i)
        canvas.drawLine(x, fromY, x, toY, dashPaint)
    }

    protected fun drawSunMarker(canvas: Canvas, i: Int, y: Float, rise: Boolean) {
        val x = cx(i)
        val r = 6f * d
        canvas.drawLine(x - 8f * d, y, x + 8f * d, y, markerStrokePaint)
        markerRect.set(x - r, y - r, x + r, y + r)
        canvas.drawArc(markerRect, 180f, 180f, true, markerPaint)
        canvas.drawLine(x, y - r - 1f * d, x, y - r - 3.5f * d, markerStrokePaint)
        canvas.drawLine(x - r * 0.7f - 1f * d, y - r * 0.7f - 1f * d,
            x - r * 0.7f - 3f * d, y - r * 0.7f - 3f * d, markerStrokePaint)
        canvas.drawLine(x + r * 0.7f + 1f * d, y - r * 0.7f + 1f * d,
            x + r * 0.7f + 3f * d, y - r * 0.7f - 3f * d, markerStrokePaint)
        val tw = 5f * d
        val th = 6f * d
        val top = y + 2.5f * d
        markerTriPath.reset()
        if (rise) {
            markerTriPath.moveTo(x, top)
            markerTriPath.lineTo(x - tw, top + th)
            markerTriPath.lineTo(x + tw, top + th)
        } else {
            markerTriPath.moveTo(x - tw, top)
            markerTriPath.lineTo(x + tw, top)
            markerTriPath.lineTo(x, top + th)
        }
        markerTriPath.close()
        canvas.drawPath(markerTriPath, markerPaint)
    }

    // --- ИКОНКИ ИНТЕНСИВНОСТИ (схема-знаки, без новых ассетов) ---

    private fun drawCloud(canvas: Canvas, x: Float, y: Float, w: Float, h: Float, color: Int) {
        cloudPaint.color = color
        cloudPath.reset()
        cloudPath.moveTo(x - w * 0.5f, y + h * 0.5f)
        cloudPath.cubicTo(x - w * 0.5f, y - h * 0.1f, x - w * 0.25f, y - h * 0.35f, x - w * 0.05f, y - h * 0.25f)
        cloudPath.cubicTo(x + w * 0.05f, y - h * 0.6f, x + w * 0.35f, y - h * 0.5f, x + w * 0.38f, y - h * 0.15f)
        cloudPath.cubicTo(x + w * 0.5f, y - h * 0.1f, x + w * 0.5f, y + h * 0.5f, x + w * 0.35f, y + h * 0.5f)
        cloudPath.lineTo(x - w * 0.5f, y + h * 0.5f)
        cloudPath.close()
        canvas.drawPath(cloudPath, cloudPaint)
    }

    private fun drawFlake(canvas: Canvas, x: Float, y: Float, r: Float) {
        flakePath.reset()
        for (a in 0..2) {
            val ang = Math.toRadians((a * 60).toDouble())
            val sx = sin(ang).toFloat() * r
            val cy = cos(ang).toFloat() * r
            flakePath.moveTo(x - sx, y - cy)
            flakePath.lineTo(x + sx, y + cy)
        }
        canvas.drawPath(flakePath, flakePaint)
    }

    private fun drawBolt(canvas: Canvas, x: Float, y: Float, r: Float) {
        boltPath.reset()
        boltPath.moveTo(x, y - r)
        boltPath.lineTo(x - r * 0.35f, y + r * 0.1f)
        boltPath.lineTo(x - r * 0.05f, y + r * 0.1f)
        boltPath.lineTo(x - r * 0.2f, y + r)
        boltPath.lineTo(x + r * 0.35f, y - r * 0.1f)
        boltPath.lineTo(x + r * 0.05f, y - r * 0.1f)
        boltPath.close()
        canvas.drawPath(boltPath, boltPaint)
    }

    /**
     * Схема-иконка осадков по WMO. Возвращает true если нарисовано;
     * false (wmo null / не осадки) → вызывающий рисует обычную векторную иконку.
     * kind: 1 морось, 2 дождь, 3 ливень, 4 снег, 5 снегопад, 6 крупа, 7 мокрый/ледяной, 8 гроза.
     */
    protected fun drawPrecipGlyph(
        canvas: Canvas,
        i: Int,
        centerY: Float,
        size: Float,
        wmo: Int?,
        dx: Float,
        dy: Float
    ): Boolean {
        if (wmo == null) return false
        val kind = when (wmo) {
            51, 53, 55 -> 1
            61, 63, 65 -> 2
            80, 81, 82 -> 3
            71, 73, 75 -> 4
            85, 86 -> 5
            77 -> 6
            56, 57, 66, 67 -> 7
            95, 96, 97, 99 -> 8
            else -> 0
        }
        if (kind == 0) return false
        val level = when (wmo) {
            51, 61, 71, 80, 85 -> 1
            53, 63, 73, 81 -> 2
            else -> 3
        }
        val x = cx(i) + dx
        val y = centerY + dy
        val s = size
        val cloudW = s * 0.9f
        val cloudH = s * 0.5f
        val cloudY = y - s * 0.18f
        if (kind == 3 || kind == 5) {
            canvas.drawCircle(x - cloudW * 0.32f, cloudY - cloudH * 0.35f, s * 0.16f, sunPeekPaint)
        }
        val cloudColor = when (level) {
            1 -> 0xFFCFD8DC.toInt()
            2 -> 0xFFB0BEC5.toInt()
            else -> 0xFF78909C.toInt()
        }
        drawCloud(canvas, x, cloudY, cloudW, cloudH, cloudColor)
        val markY = y + s * 0.28f
        val gap = s * 0.22f
        val startX = x - gap * (level - 1) / 2f
        when (kind) {
            1, 2, 3 -> {
                val r = if (kind == 1) s * 0.06f else s * 0.09f
                for (k in 0 until level) drawDrop(canvas, startX + gap * k, markY, r, dropMarkPaint)
            }
            4, 5 -> for (k in 0 until level) drawFlake(canvas, startX + gap * k, markY, s * 0.10f)
            6 -> for (k in 0 until 3) canvas.drawCircle(startX + gap * k, markY, s * 0.05f, dropMarkPaint)
            7 -> {
                drawDrop(canvas, x - gap * 0.5f, markY, s * 0.09f, dropMarkPaint)
                drawFlake(canvas, x + gap * 0.5f, markY, s * 0.10f)
            }
            8 -> {
                drawBolt(canvas, x, markY, s * 0.30f)
                if (wmo == 96 || wmo == 99) {
                    canvas.drawCircle(x - gap, markY, s * 0.05f, dropMarkPaint)
                    canvas.drawCircle(x + gap, markY, s * 0.05f, dropMarkPaint)
                }
            }
        }
        return true
    }
}

/** ПОЧАСОВОЙ: 5 колонок, крупные иконки/шрифты. Высота 232dp (×1.25). */
class HourlyStripView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : StripView(context, attrs) {

    override var colW = 58f * d
    override val stripH = 232f * d
    private var cols: List<HourlyColumn> = emptyList()
    private var ys = FloatArray(0)
    private var animating = false

    fun setAnimating(on: Boolean) {
        if (on == animating) return
        animating = on
        if (on) {
            if (isShown) postInvalidateOnAnimation()
        } else {
            invalidate()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (animating && isShown) postInvalidateOnAnimation()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val viewport = (parent as? View)?.width?.takeIf { it > 0 }
            ?: (resources.displayMetrics.widthPixels - (20f * d).toInt())
        colW = viewport / 5f
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    fun setData(list: List<HourlyColumn>) {
        cols = list
        columns = list.size
        loadColumnIcons(list.map { it.code }, list.map { it.iconRes })
        var mn = Double.MAX_VALUE
        var mx = -Double.MAX_VALUE
        for (c in list) { mn = min(mn, c.temp); mx = max(mx, c.temp) }
        if (list.isEmpty()) { mn = 0.0; mx = 1.0 }
        if (mx - mn < 1.0) { mn -= 1.0; mx += 1.0 }
        ys = FloatArray(list.size) { i -> bandY(list[i].temp, mn, mx, 128f * d, 160f * d) }
        requestLayout()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (cols.isEmpty()) return
        canvas.drawLine(0f, 88f * d, width.toFloat(), 88f * d, dividerPaint)
        for (i in cols.indices) {
            val c = cols[i]
            val x = cx(i)
            if (c.marker != 0) {
                drawDash(canvas, i, 98f * d, 226f * d)
            } else if (i == 0) {
                drawDash(canvas, i, 124f * d, 226f * d)
            }
            val probColor = if ((c.prob ?: 0) > 0) 0xFF4FC3F7.toInt() else 0xFF78909C.toInt()
            textSmall.color = probColor
            val probText = if (c.prob != null) "${c.prob}%" else "—"
            canvas.drawText(probText, x - 4f * d, 18f * d, textSmall)
            drawUmbrella(canvas, x + textSmall.measureText(probText) / 2f + 4f * d, 12f * d, 4.2f * d, probColor)
            drawAmountBar(canvas, x, 26f * d, 20f * d, 15f * d, c.mm)
            textSmall.color = mmColor(c.mm)
            val mmT = mmText(c.mm)
            canvas.drawText(mmT, x - 4f * d, 58f * d, textSmall)
            drawDrop(canvas, x + textSmall.measureText(mmT) / 2f + 2f * d, 54f * d, 3.6f * d, textSmall)
            textSmall.color = 0xFF90A4AE.toInt()
            val windT = if (c.windMs != null) "${c.windMs.roundToInt()} м/с " else "— "
            canvas.drawText(windT, x - 4f * d, 74f * d, textSmall)
            if (c.windMs != null) {
                drawWindArrow(
                    canvas, x + textSmall.measureText(windT) / 2f + 3f * d, 70f * d,
                    c.windDir ?: 0, 4.5f * d, 0xFF90A4AE.toInt()
                )
            }
            textTemp.color = 0xFFECEFF1.toInt()
            canvas.drawText(tempLabel(c.temp), x, ys[i] - 8f * d, textTemp)
            if (c.marker != 0) {
                drawSunMarker(canvas, i, 88f * d, rise = c.marker == 1)
            }
        }
        drawCurve(canvas, ys, 0xFF4FC3F7.toInt())
        val t = SystemClock.uptimeMillis() / 1000f
        for (i in cols.indices) {
            val c = cols[i]
            val x = cx(i)
            if (c.iconRes != 0 || c.wmo != null) {
                val dx = if (animating) sin(t * 0.9f + i * 0.6f) * 2f * d else 0f
                val dy = if (animating) sin(t * 1.4f + i * 0.9f) * 1.5f * d else 0f
                if (!drawPrecipGlyph(canvas, i, 180f * d, 26f * d, c.wmo, dx, dy)) {
                    drawIcon(canvas, i, 180f * d, 26f * d, dx, dy)
                }
            }
            textValue.color = 0xFFECEFF1.toInt()
            canvas.drawText(c.time, x, 206f * d, textValue)
            if (c.date != null) {
                textSmall.color = 0xFF78909C.toInt()
                canvas.drawText(c.date, x, 222f * d, textSmall)
            }
        }
        if (animating && isShown) postInvalidateOnAnimation()
    }
}

/** ЕЖЕДНЕВНЫЙ: 5 колонок, крупные иконки/шрифты. Высота 252dp (×1.25). */
class DailyStripView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : StripView(context, attrs) {

    override var colW = 72f * d
    override val stripH = 252f * d
    private var cols: List<DailyColumn> = emptyList()
    private var ysMax = FloatArray(0)
    private var ysMin = FloatArray(0)
    private var animating = false

    fun setAnimating(on: Boolean) {
        if (on == animating) return
        animating = on
        if (on) {
            if (isShown) postInvalidateOnAnimation()
        } else {
            invalidate()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (animating && isShown) postInvalidateOnAnimation()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val viewport = (parent as? View)?.width?.takeIf { it > 0 }
            ?: (resources.displayMetrics.widthPixels - (20f * d).toInt())
        colW = viewport / 5f
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    fun setData(list: List<DailyColumn>) {
        cols = list
        columns = list.size
        loadColumnIcons(list.map { it.code }, list.map { it.iconRes })
        var mnMax = Double.MAX_VALUE; var mxMax = -Double.MAX_VALUE
        var mnMin = Double.MAX_VALUE; var mxMin = -Double.MAX_VALUE
        for (c in list) {
            mnMax = min(mnMax, c.max); mxMax = max(mxMax, c.max)
            mnMin = min(mnMin, c.min); mxMin = max(mxMin, c.min)
        }
        if (list.isEmpty()) { mnMax = 0.0; mxMax = 1.0; mnMin = 0.0; mxMin = 1.0 }
        if (mxMax - mnMax < 1.0) { mnMax -= 1.0; mxMax += 1.0 }
        if (mxMin - mnMin < 1.0) { mnMin -= 1.0; mxMin += 1.0 }
        ysMax = FloatArray(list.size) { i -> bandY(list[i].max, mnMax, mxMax, 104f * d, 132f * d) }
        ysMin = FloatArray(list.size) { i -> bandY(list[i].min, mnMin, mxMin, 172f * d, 200f * d) }
        requestLayout()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (cols.isEmpty()) return
        val t = SystemClock.uptimeMillis() / 1000f
        for (i in cols.indices) {
            val c = cols[i]
            val x = cx(i)
            textValue.color = if (i < 2) 0xFF4FC3F7.toInt() else 0xFFECEFF1.toInt()
            canvas.drawText(c.day, x, 20f * d, textValue)
            textSmall.color = 0xFF78909C.toInt()
            canvas.drawText(c.date, x, 36f * d, textSmall)
            val dx = if (animating) sin(t * 0.8f + i * 0.7f) * 2f * d else 0f
            val dy = if (animating) sin(t * 1.3f + i * 1.1f) * 1.5f * d else 0f
            if (!drawPrecipGlyph(canvas, i, 56f * d, 30f * d, c.wmo, dx, dy)) {
                drawIcon(canvas, i, 56f * d, 30f * d, dx, dy)
            }
            textSmall.color = 0xFF90A4AE.toInt()
            canvas.drawText(fit(c.desc, colW - 6f * d, textSmall), x, 82f * d, textSmall)
            textTemp.color = 0xFFECEFF1.toInt()
            canvas.drawText(tempLabel(c.max), x, ysMax[i] - 6f * d, textTemp)
            textTemp.color = 0xFF90A4AE.toInt()
            canvas.drawText(tempLabel(c.min), x, ysMin[i] + 16f * d, textTemp)
        }
        drawCurve(canvas, ysMax, 0xFFFF9800.toInt())
        drawCurve(canvas, ysMin, 0xFF4FC3F7.toInt())
        for (i in cols.indices) {
            val c = cols[i]
            val x = cx(i)
            textSmall.color = if ((c.prob ?: 0) > 0) 0xFF4FC3F7.toInt() else 0xFF78909C.toInt()
            if (c.prob != null) {
                val probText = "${c.prob}%"
                val textW = textSmall.measureText(probText)
                drawUmbrella(canvas, x + textW / 2f + 8f * d, 232f * d, 4.2f * d, textSmall.color)
                canvas.drawText(probText, x, 238f * d, textSmall)
            } else {
                canvas.drawText("—", x, 238f * d, textSmall)
            }
        }
        if (animating && isShown) postInvalidateOnAnimation()
    }
}

class ScrollHintArrowView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    var mode = 0
        set(v) {
            if (field != v) {
                field = v
                invalidate()
            }
        }

    init {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.6f * d
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        paint.color = 0xFFB0BEC5.toInt()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val s = (16f * d).toInt()
        setMeasuredDimension(resolveSize(s, widthMeasureSpec), resolveSize(s, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val half = if (mode == 1) 7.5f * d else 5f * d
        val hw = 3f * d
        val hh = 2.6f * d
        path.reset()
        path.moveTo(cx - half, cy)
        path.lineTo(cx + half, cy)
        if (mode == 0 || mode == 1) {
            path.moveTo(cx + half - hw, cy - hh)
            path.lineTo(cx + half, cy)
            path.lineTo(cx + half - hw, cy + hh)
        }
        if (mode == 2 || mode == 1) {
            path.moveTo(cx - half + hw, cy - hh)
            path.lineTo(cx - half, cy)
            path.lineTo(cx - half + hw, cy + hh)
        }
        canvas.drawPath(path, paint)
    }
}

object EdgeSpring {
    private const val SQUASH_H = 0.985f
    private const val SQUASH_V = 0.99f
    private const val SQUASH_MS = 90L
    private const val RETURN_MS = 260L

    fun squashHorizontal(view: View, edgeSign: Int) {
        if (view.scaleX != 1f) return
        if (view.width == 0) return
        val px = if (edgeSign < 0) 0f else view.width.toFloat()
        if (view.pivotX != px) view.pivotX = px
        view.animate()
            .scaleX(SQUASH_H)
            .setDuration(SQUASH_MS)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                view.animate()
                    .scaleX(1f)
                    .setDuration(RETURN_MS)
                    .setInterpolator(OvershootInterpolator(3f))
                    .start()
            }
            .start()
    }

    fun squashBottom(view: View) {
        if (view.scaleY != 1f) return
        if (view.height == 0) return
        val py = view.height.toFloat()
        if (view.pivotY != py) view.pivotY = py
        view.animate()
            .scaleY(SQUASH_V)
            .setDuration(SQUASH_MS)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                view.animate()
                    .scaleY(1f)
                    .setDuration(RETURN_MS)
                    .setInterpolator(OvershootInterpolator(3f))
                    .start()
            }
            .start()
    }
}
