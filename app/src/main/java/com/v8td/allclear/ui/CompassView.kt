package com.v8td.allclear.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import android.view.ViewTreeObserver
import android.view.animation.DecelerateInterpolator
import androidx.core.content.ContextCompat
import androidx.core.graphics.PathParser
import com.v8td.allclear.R
import kotlin.math.cos
import kotlin.math.sin

/**
 * Компас-указатель ветра. Риски ВНУТРИ, буквы СНАРУЖИ (N вверху).
 * 4 стиля указателя (ключ в настройках compass_pointer).
 * ПО УМОЛЧАНИЮ и ПЕРВЫМ в меню — стрелка (fletched), далее nav90 / tri60 / tri45.
 * Показывает КУДА дует (dir + 180). Цвет = R.color.tile_content (общий с иконками).
 * Оборот ~0.7с при ПОЯВЛЕНИИ в кадре (≥60%): видимость проверяется слушателем
 * прокрутки + post, НЕ в onDraw (скролл не перерисовывает виды).
 * Совсем ушёл (<20%) → взвод снова. За экраном не крутится.
 * Направление оборота — по чёт/нечёт секунде.
 * При отсоединении снимаем callbacks и слушатель (если наблюдатель ещё жив).
 * Отрицательное направление (-1 = переменный/нет данных): риски и буквы рисуем,
 * стрелку НЕ рисуем и оборот не запускаем.
 */
class CompassView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val d = resources.displayMetrics.density
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val needlePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var needlePath: Path = Path()
    private var tipRadius = 8f
    private var dir = -1
    private var styleKey = "fletched"
    private val labels = arrayOf("N ", "NE ", "E ", "SE ", "S ", "SW ", "W ", "NW ")
    private val spinInterpolator = DecelerateInterpolator()
    private var spinStart = -1L
    private var spinFrom = 0f
    private var spinTo = 0f
    private var seenSpin = false
    private val visRect = Rect()
    private val spinCheck = Runnable { maybeSpin() }
    private val scrollListener = ViewTreeObserver.OnScrollChangedListener { maybeSpin() }

    companion object {
        /** Порядок стилей в меню выбора: стрелка первая. */
        val STYLES = listOf("fletched", "nav90", "tri60", "tri45")
        private const val SPIN_MS = 700f
        private const val NAV90 =
            "M12 4.5c-.1 0-.2.04-.27.11l-.08.13L6.7 17.3" +
            "c-.05.14-.02.3.09.41.13.13.34.14.49.03L12 14.8l4.72 2.94" +
            "c.15.11.36.1.49-.03.11-.11.14-.27.09-.41L12.35 4.74l-.08-.13" +
            "c-.07-.07-.17-.11-.27-.11Z"
        private const val FLETCHED =
            "M12 4 8.8 9.2h2.3v6.6l-2.3 1.8V20l3.2-2.2 3.2 2.2v-2.4l-2.3-1.8V9.2h2.3L12 4Z"
        private const val TRI60 =
            "M12 4.5c-.09 0-.18.04-.25.11l-.07.13L8.25 18.5" +
            "c-.05.14-.02.3.08.41.12.13.31.14.44.03L12 13.8l3.23 5.14" +
            "c.13.11.32.1.44-.03.1-.11.13-.27.08-.41L12.32 4.74l-.07-.13" +
            "c-.07-.07-.16-.11-.25-.11Z"
        private const val TRI45 =
            "M12 4.5c-.08 0-.16.04-.22.11l-.06.13L9.13 18.93" +
            "c-.04.14-.01.3.07.41.1.13.26.14.38.03L12 14.0l2.42 5.37" +
            "c.12.11.28.1.38-.03.08-.11.11-.27.07-.41L12.28 4.74l-.06-.13" +
            "c-.06-.07-.14-.11-.22-.11Z"

        private fun build(key: String): Pair<Path, Float> {
            val data = when (key) {
                "fletched" -> FLETCHED
                "tri60" -> TRI60
                "tri45" -> TRI45
                else -> NAV90
            }
            val tip = if (key == "fletched") 8f else 7.5f
            return Pair(PathParser.createPathFromPathData(data), tip)
        }

        /** Иконка для меню выбора: тот же путь, что рисует компас. Остриём вверх. */
        fun createPointerDrawable(key: String, color: Int): Drawable {
            val (p, tr) = build(key)
            return PointerDrawable(p, tr, color)
        }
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
        styleKey = context
            .getSharedPreferences("allclear_settings", Context.MODE_PRIVATE)
            .getString("compass_pointer", "fletched") ?: "fletched"
        applyStyle()
    }

    private fun applyStyle() {
        val (p, tr) = build(styleKey)
        needlePath = p
        tipRadius = tr
    }

    fun setStyle(key: String) {
        if (key == styleKey) return
        styleKey = key
        applyStyle()
        seenSpin = false
        invalidate()
        post(spinCheck)
    }

    fun currentStyle(): String = styleKey

    fun setDirection(deg: Int) {
        dir = deg
        seenSpin = false
        invalidate()
        post(spinCheck)
    }

    /** Просьба прокрутить оборот при следующем появлении в кадре. */
    fun spinOnce() {
        seenSpin = false
        post(spinCheck)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        seenSpin = false
        viewTreeObserver.addOnScrollChangedListener(scrollListener)
        post(spinCheck)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(spinCheck)
        if (viewTreeObserver.isAlive) {
            viewTreeObserver.removeOnScrollChangedListener(scrollListener)
        }
        spinStart = -1L
        super.onDetachedFromWindow()
    }

    private fun maybeSpin() {
        val ok = getGlobalVisibleRect(visRect)
        val h = if (ok) visRect.height() else 0
        if (h < height * 0.6f) {
            if (h < height * 0.2f) seenSpin = false
            return
        }
        if (seenSpin || spinStart >= 0L) return
        seenSpin = true
        startSpin()
    }

    private fun startSpin() {
        if (dir < 0) return // направление неизвестно: стрелки нет, крутить нечего
        val target = ((dir + 180) % 360).toFloat()
        val clockwise = (SystemClock.uptimeMillis() / 1000L) % 2L == 0L
        spinFrom = target + if (clockwise) -360f else 360f
        spinTo = target
        spinStart = SystemClock.uptimeMillis()
        postInvalidateOnAnimation()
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
                cx + sx * (r - 8f * d), cy - cyr * (r - 8f * d),
                cx + sx * (r - 11f * d), cy - cyr * (r - 11f * d),
                tickPaint
            )
            val lr = r - 3f * d
            canvas.drawText(
                labels[k],
                cx + sx * lr,
                cy - cyr * lr + labelPaint.textSize / 3f,
                labelPaint
            )
        }
        if (dir < 0) return // прочерк направления: только риски и буквы, без стрелки
        var angle = ((dir + 180) % 360).toFloat()
        var spinning = false
        if (spinStart >= 0L) {
            val t = (SystemClock.uptimeMillis() - spinStart) / SPIN_MS
            if (t >= 1f) {
                spinStart = -1L
                angle = spinTo
            } else {
                spinning = true
                angle = spinFrom + (spinTo - spinFrom) * spinInterpolator.getInterpolation(t)
            }
        }
        val tip = r - 16f * d
        val s = tip / tipRadius
        canvas.save()
        canvas.translate(cx, cy)
        canvas.rotate(angle)
        canvas.scale(s, s)
        canvas.translate(-12f, -12f)
        canvas.drawPath(needlePath, needlePaint)
        canvas.restore()
        if (spinning) postInvalidateOnAnimation()
    }
}

/** Иконка указателя для меню: масштабирует тот же путь в свои bounds, остриём вверх. */
private class PointerDrawable(
    private val path: Path,
    private val tipRadius: Float,
    color: Int
) : Drawable() {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        this.color = color
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val tip = minOf(b.width(), b.height()) / 2f - 1f
        if (tip <= 0f) return
        val s = tip / tipRadius
        canvas.save()
        canvas.translate(b.exactCenterX(), b.exactCenterY())
        canvas.scale(s, s)
        canvas.translate(-12f, -12f)
        canvas.drawPath(path, paint)
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
