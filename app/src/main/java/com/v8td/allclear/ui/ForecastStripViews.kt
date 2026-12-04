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
import androidx.core.content.ContextCompat
import com.v8td.allclear.util.WeatherFormat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Колонка почасового прогноза (одна точка кривой).
 * marker: 0 = обычный час, 1 = восход, 2 = закат (колонка-маркер WM8).
 * БЛОК C: ветер (м/с), направление (градусы), мм за час — nullable.
 */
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
    val mm: Double? = null
)

/**
 * Колонка-день ежедневного прогноза (две точки: макс и мин).
 * БЛОК C: ветер (м/с), направление (градусы), мм за день — nullable.
 */
data class DailyColumn(
    val day: String,
    val date: String,
    val desc: String,
    val iconRes: Int,
    val max: Double,
    val min: Double,
    val prob: Int?,
    val windMs: Double? = null,
    val windDir: Int? = null,
    val mm: Double? = null
)

/**
 * База горизонтальных лент прогноза в стиле WM8.
 * Колонки начинаются от самого края карточки (без левого поля).
 * Кривая сплошная через всю ленту; все аллокации — в setData.
 * Защита жеста: при касании ленты горизонтальный свайп защищается от
 * старших контейнеров (ViewPager2 листал бы города вместо ленты),
 * но НЕ от собственного HorizontalScrollView. Явный вертикальный жест
 * снимает защиту — страница и потягивание работают как обычно.
 * Резина на упорах лент — штатная Android 12+ (задаётся в адаптере).
 */
open class StripView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    protected val d = resources.displayMetrics.density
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
    protected val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    protected val windPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    protected val icons = ArrayList<Drawable?>()
    protected val path = Path()
    protected val markerRect = RectF()
    protected val windArrowPath = Path()

    private var tDownX = 0f
    private var tDownY = 0f

    init {
        textSmall.textSize = 11f * d
        textSmall.textAlign = Paint.Align.CENTER
        textSmall.color = 0xFFB0BEC5.toInt()
        textValue.textSize = 13f * d
        textValue.textAlign = Paint.Align.CENTER
        textValue.color = 0xFFECEFF1.toInt()
        textTemp.textSize = 12f * d
        textTemp.textAlign = Paint.Align.CENTER
        textTemp.color = 0xFFECEFF1.toInt()
        curvePaint.style = Paint.Style.STROKE
        curvePaint.strokeWidth = 2f * d
        curvePaint.strokeCap = Paint.Cap.ROUND
        curvePaint.strokeJoin = Paint.Join.ROUND
        dotPaint.style = Paint.Style.FILL
        dotInner.style = Paint.Style.FILL
        dotInner.color = 0xFF263238.toInt()
        dashPaint.style = Paint.Style.STROKE
        dashPaint.strokeWidth = 1f * d
        dashPaint.color = 0x55FFFFFF
        dashPaint.pathEffect = DashPathEffect(floatArrayOf(3f * d, 3f * d), 0f)
        markerPaint.style = Paint.Style.FILL
        markerPaint.color = 0xFFFFC107.toInt()
        windPaint.style = Paint.Style.STROKE
        windPaint.strokeWidth = 1.6f * d
        windPaint.strokeCap = Paint.Cap.ROUND
        windPaint.strokeJoin = Paint.Join.ROUND
        windPaint.color = 0xFFB0BEC5.toInt()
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

    /**
     * Защита от старших контейнеров, минуя собственный HorizontalScrollView.
     * requestDisallowInterceptTouchEvent объявлен в ViewParent (не в View).
     */
    private fun guardHorizontal(disallow: Boolean) {
        val hsv = parent ?: return
        val above = hsv.parent ?: return
        above.requestDisallowInterceptTouchEvent(disallow)
    }

    protected fun cx(i: Int): Float = colW * i + colW / 2f

    protected fun tempLabel(v: Double): String = "${v.roundToInt()}°"

    /** Миллиметры: до 10 — один знак, дальше целое. */
    protected fun mmLabel(v: Double): String =
        if (v < 10.0) String.format(Locale.US, "%.1f", v) else v.roundToInt().toString()

    /** Обрезка длинного описания многоточием (только как страховка). */
    protected fun fit(text: String, maxW: Float, p: Paint): String {
        if (p.measureText(text) <= maxW) return text
        var t = text
        while (t.isNotEmpty() && p.measureText("$t…") > maxW) t = t.dropLast(1)
        return "$t…"
    }

    protected fun loadIcons(resIds: List<Int>) {
        icons.clear()
        for (r in resIds) icons.add(if (r == 0) null else ContextCompat.getDrawable(context, r))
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

    /**
     * Стрелка ветра: указывает, КУДА дует (направление ОТКУДА + 180°).
     * Рисуется канвасом с поворотом, без аллокаций в onDraw.
     */
    protected fun drawWindArrow(canvas: Canvas, x: Float, y: Float, dirDeg: Int, size: Float) {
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
        canvas.drawPath(windArrowPath, windPaint)
        canvas.restore()
    }

    /** Сплошная сглаженная кривая через точки колонок + точки-маркеры. */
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
            val c2y = y2 - (ys[i3] - y1) / 6f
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

    /** Пунктирная вертикаль колонки (Сейчас / восход / закат). */
    protected fun drawDash(canvas: Canvas, i: Int, fromY: Float, toY: Float) {
        val x = cx(i)
        canvas.drawLine(x, fromY, x, toY, dashPaint)
    }

    /** Маркер восхода/заката: половинка солнца с лучами и стрелкой вверх/вниз. */
    protected fun drawSunMarker(canvas: Canvas, i: Int, y: Float, rise: Boolean) {
        val x = cx(i)
        val r = 5f * d
        markerRect.set(x - r, y - r, x + r, y + r)
        canvas.drawArc(markerRect, 180f, 180f, true, markerPaint)
        canvas.drawLine(x - r - 3f * d, y, x - r - 1f * d, y, markerPaint)
        canvas.drawLine(x + r + 1f * d, y, x + r + 3f * d, y, markerPaint)
        canvas.drawLine(x, y - r - 3f * d, x, y - r - 1f * d, markerPaint)
        val ay = y - r - 6f * d
        val tip = if (rise) ay - 5f * d else ay + 5f * d
        canvas.drawLine(x, ay, x, tip, markerPaint)
        canvas.drawLine(x, tip, x - 2.5f * d, tip + (if (rise) 2.5f * d else -2.5f * d), markerPaint)
        canvas.drawLine(x, tip, x + 2.5f * d, tip + (if (rise) 2.5f * d else -2.5f * d), markerPaint)
    }
}

/**
 * ПОЧАСОВОЙ ПРОГНОЗ WM8 + БЛОК C: % / кривая / иконка в КАЖДОЙ колонке (живая,
 * мягко дрейфует) / время / дата / строка мм / строка ветра со стрелкой-канвасом.
 * Высота 186dp (было 150): добавлены две строки снизу.
 * Анимация включается только для видимой страницы активного приложения.
 */
class HourlyStripView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : StripView(context, attrs) {

    override val colW = 58f * d
    override val stripH = 186f * d

    private var cols: List<HourlyColumn> = emptyList()
    private var ys = FloatArray(0)
    private var animating = false

    fun setAnimating(on: Boolean) {
        if (on == animating) return
        animating = on
        if (on) postInvalidateOnAnimation() else invalidate()
    }

    fun setData(list: List<HourlyColumn>) {
        cols = list
        columns = list.size
        loadIcons(list.map { it.iconRes })
        var mn = Double.MAX_VALUE
        var mx = -Double.MAX_VALUE
        for (c in list) { mn = min(mn, c.temp); mx = max(mx, c.temp) }
        if (list.isEmpty()) { mn = 0.0; mx = 1.0 }
        if (mx - mn < 1.0) { mn -= 1.0; mx += 1.0 }
        ys = FloatArray(list.size) { i -> bandY(list[i].temp, mn, mx, 46f * d, 78f * d) }
        requestLayout()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (cols.isEmpty()) return
        for (i in cols.indices) {
            val c = cols[i]
            val x = cx(i)
            if (i == 0 || c.marker != 0) drawDash(canvas, i, 40f * d, 176f * d)
            if (c.marker == 0) {
                textSmall.color = if ((c.prob ?: 0) > 0) 0xFF4FC3F7.toInt() else 0xFF78909C.toInt()
                canvas.drawText(if (c.prob != null) "${c.prob}%" else "—", x, 18f * d, textSmall)
                textTemp.color = 0xFFECEFF1.toInt()
                canvas.drawText(tempLabel(c.temp), x, ys[i] - 8f * d, textTemp)
            } else {
                drawSunMarker(canvas, i, ys[i] - 10f * d, rise = c.marker == 1)
            }
        }
        drawCurve(canvas, ys, 0xFF4FC3F7.toInt())
        val t = SystemClock.uptimeMillis() / 1000f
        for (i in cols.indices) {
            val c = cols[i]
            val x = cx(i)
            if (c.marker == 0) {
                // Иконка в каждой колонке; лёгкий живой дрейф, свой у каждой.
                val dx = if (animating) sin(t * 0.9f + i * 0.6f) * 2f * d else 0f
                val dy = if (animating) sin(t * 1.4f + i * 0.9f) * 1.5f * d else 0f
                drawIcon(canvas, i, 98f * d, 22f * d, dx, dy)
            }
            textValue.color = 0xFFECEFF1.toInt()
            canvas.drawText(c.time, x, 122f * d, textValue)
            if (c.date != null) {
                textSmall.color = 0xFF78909C.toInt()
                canvas.drawText(c.date, x, 136f * d, textSmall)
            }
            if (c.marker == 0) {
                // БЛОК C: строка мм (показываем количество, когда оно есть).
                val mm = c.mm
                textSmall.color = if (mm != null && mm > 0.0) 0xFF4FC3F7.toInt() else 0xFF78909C.toInt()
                canvas.drawText(
                    if (mm != null) "${mmLabel(mm)} мм" else "—",
                    x, 152f * d, textSmall
                )
                // БЛОК C: строка ветра — стрелка-канвас + скорость.
                val ws = c.windMs
                if (ws != null) {
                    drawWindArrow(canvas, x - 12f * d, 166f * d, c.windDir ?: 0, 5f * d)
                    textSmall.color = 0xFFB0BEC5.toInt()
                    canvas.drawText(ws.roundToInt().toString(), x + 6f * d, 170f * d, textSmall)
                } else {
                    textSmall.color = 0xFF78909C.toInt()
                    canvas.drawText("—", x, 170f * d, textSmall)
                }
            }
        }
        if (animating) postInvalidateOnAnimation()
    }
}

/**
 * ЕЖЕДНЕВНЫЙ ПРОГНОЗ WM8 + БЛОК C: день / дата / иконка (живая, дрейфует) /
 * описание / кривые макс и мин / строка ветра буквой (С/ЮВ) /
 * мм ВМЕСТО процентов, когда мм > 0 (иначе проценты с каплей).
 * Высота 242dp (было 226): добавлена строка ветра; зазоры сохранены.
 * Ширина колонки: ровно 5 дней от края до края.
 */
class DailyStripView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : StripView(context, attrs) {

    override var colW = 72f * d
    override val stripH = 242f * d

    private var cols: List<DailyColumn> = emptyList()
    private var ysMax = FloatArray(0)
    private var ysMin = FloatArray(0)
    private val dropPath = Path()
    private var animating = false

    fun setAnimating(on: Boolean) {
        if (on == animating) return
        animating = on
        if (on) postInvalidateOnAnimation() else invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // Ширина видимой области (карточки) делится на 5 колонок.
        val viewport = (parent as? View)?.width?.takeIf { it > 0 }
            ?: (resources.displayMetrics.widthPixels - (20f * d).toInt())
        colW = viewport / 5f
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    fun setData(list: List<DailyColumn>) {
        cols = list
        columns = list.size
        loadIcons(list.map { it.iconRes })
        var mnMax = Double.MAX_VALUE; var mxMax = -Double.MAX_VALUE
        var mnMin = Double.MAX_VALUE; var mxMin = -Double.MAX_VALUE
        for (c in list) {
            mnMax = min(mnMax, c.max); mxMax = max(mxMax, c.max)
            mnMin = min(mnMin, c.min); mxMin = max(mxMin, c.min)
        }
        if (list.isEmpty()) { mnMax = 0.0; mxMax = 1.0; mnMin = 0.0; mxMin = 1.0 }
        if (mxMax - mnMax < 1.0) { mnMax -= 1.0; mxMax += 1.0 }
        if (mxMin - mnMin < 1.0) { mnMin -= 1.0; mxMin += 1.0 }
        ysMax = FloatArray(list.size) { i -> bandY(list[i].max, mnMax, mxMax, 100f * d, 128f * d) }
        ysMin = FloatArray(list.size) { i -> bandY(list[i].min, mnMin, mxMin, 152f * d, 180f * d) }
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
            canvas.drawText(c.day, x, 18f * d, textValue)
            textSmall.color = 0xFF78909C.toInt()
            canvas.drawText(c.date, x, 32f * d, textSmall)
            // Лёгкий живой дрейф иконки, свой у каждого дня (как в почасовой).
            val dx = if (animating) sin(t * 0.8f + i * 0.7f) * 2f * d else 0f
            val dy = if (animating) sin(t * 1.3f + i * 1.1f) * 1.5f * d else 0f
            drawIcon(canvas, i, 52f * d, 26f * d, dx, dy)
            textSmall.color = 0xFFB0BEC5.toInt()
            canvas.drawText(fit(c.desc, colW - 6f * d, textSmall), x, 78f * d, textSmall)
            textTemp.color = 0xFFECEFF1.toInt()
            canvas.drawText(tempLabel(c.max), x, ysMax[i] - 6f * d, textTemp)
            textTemp.color = 0xFFB0BEC5.toInt()
            canvas.drawText(tempLabel(c.min), x, ysMin[i] + 14f * d, textTemp)
        }
        drawCurve(canvas, ysMax, 0xFFFF9800.toInt())
        drawCurve(canvas, ysMin, 0xFF4FC3F7.toInt())
        for (i in cols.indices) {
            val c = cols[i]
            val x = cx(i)
            // БЛОК C: строка ветра буквой (С/ЮВ…), направление ОТКУДА.
            textSmall.color = 0xFFB0BEC5.toInt()
            canvas.drawText(
                if (c.windDir != null) WeatherFormat.windDirection(context, c.windDir) else "—",
                x, 208f * d, textSmall
            )
            // Нижняя строка: мм ВМЕСТО процентов, когда мм > 0; иначе % + капля.
            val mm = c.mm
            if (mm != null && mm > 0.0) {
                textSmall.color = 0xFF4FC3F7.toInt()
                val mmText = "${mmLabel(mm)} мм"
                val textW = textSmall.measureText(mmText)
                val dropX = x + textW / 2f + 8f * d
                val dropY = 222f * d
                val r = 4.6f * d
                dropPath.reset()
                dropPath.moveTo(dropX, dropY - r * 1.2f)
                dropPath.cubicTo(dropX + r, dropY - r * 0.2f, dropX + r, dropY + r * 0.8f, dropX, dropY + r)
                dropPath.cubicTo(dropX - r, dropY + r * 0.8f, dropX - r, dropY - r * 0.2f, dropX, dropY - r * 1.2f)
                dropPath.close()
                canvas.drawPath(dropPath, textSmall)
                canvas.drawText(mmText, x, 226f * d, textSmall)
            } else if (c.prob != null) {
                textSmall.color = if (c.prob > 0) 0xFF4FC3F7.toInt() else 0xFF78909C.toInt()
                val probText = "${c.prob}%"
                val textW = textSmall.measureText(probText)
                val dropX = x + textW / 2f + 8f * d
                val dropY = 222f * d
                val r = 4.6f * d
                dropPath.reset()
                dropPath.moveTo(dropX, dropY - r * 1.2f)
                dropPath.cubicTo(dropX + r, dropY - r * 0.2f, dropX + r, dropY + r * 0.8f, dropX, dropY + r)
                dropPath.cubicTo(dropX - r, dropY + r * 0.8f, dropX - r, dropY - r * 0.2f, dropX, dropY - r * 1.2f)
                dropPath.close()
                canvas.drawPath(dropPath, textSmall)
                canvas.drawText(probText, x, 226f * d, textSmall)
            } else {
                textSmall.color = 0xFF78909C.toInt()
                canvas.drawText("—", x, 226f * d, textSmall)
            }
        }
        if (animating) postInvalidateOnAnimation()
    }
}

/**
 * Стрелка-подсказка прокрутки ленты возле заголовка карточки.
 * Одно семейство знаков: линия с наконечниками.
 * mode 0 = вправо (короткая линия), 1 = двусторонняя (УДЛИНЁННАЯ линия,
 * две стрелки встык), 2 = влево (короткая линия).
 * Если лента помещается целиком — вид скрыт. Без аллокаций в onDraw.
 * Цвет — тон заголовков карточек (#B0BEC5), контрастнее прежнего.
 */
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
        // Двусторонняя — длиннее, чтобы две стрелки читались раздельно.
        val half = if (mode == 1) 7.5f * d else 5f * d
        val hw = 3f * d
        val hh = 2.6f * d
        path.reset()
        // Хвостик (линия) — всегда.
        path.moveTo(cx - half, cy)
        path.lineTo(cx + half, cy)
        // Наконечник вправо.
        if (mode == 0 || mode == 1) {
            path.moveTo(cx + half - hw, cy - hh)
            path.lineTo(cx + half, cy)
            path.lineTo(cx + half - hw, cy + hh)
        }
        // Наконечник влево.
        if (mode == 2 || mode == 1) {
            path.moveTo(cx - half + hw, cy - hh)
            path.lineTo(cx - half, cy)
            path.lineTo(cx - half + hw, cy + hh)
        }
        canvas.drawPath(path, paint)
    }
}
