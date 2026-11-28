package com.v8td.allclear.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.SystemClock
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import com.v8td.allclear.R
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Потягиватель обновления в стиле WM8 / Telegram.
 *
 * Ощущение:
 *  - тянешь — контент едет с сопротивлением (легко, потом упирается);
 *  - шевроны проявляются каскадом, на пороге — лёгкий тик-хаптик;
 *  - отпустил ниже порога — пружина (overshoot) возвращает контент;
 *  - отпустил выше — контент плавно возвращается на 0, полоса остаётся
 *    сверху поверх сцены, шевроны бегут вниз пока идёт запрос;
 *  - завершение — 1.2 с «Обновлено только что», полоса уезжает вверх;
 *  - отмена жеста (звонок и т.п.) — всегда пружина назад, без обновления.
 *
 * Движение — ТОЛЬКО translationY ребёнка: размеры и границы прокрутки не
 * меняются никогда, залипание невозможно конструктивно.
 * Кадры перерисовки запрашиваются только в stateRefresh и только когда
 * окно видимо — в фоне батарея не расходуется.
 * Внутри должен лежать ровно один ребёнок — ViewPager2.
 */
class PullRefreshLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    var onRefresh: () -> Unit = {}
    var canScrollUp: () -> Boolean = { false }

    private val density = resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    private val barH = 56f * density       // высота полосы-индикатора
    private val threshold = 72f * density  // порог срабатывания (отдельно от полосы)
    private val maxShift = 120f * density  // предел оттягивания

    private val stateIdle = 0
    private val statePull = 1
    private val stateRefresh = 2
    private val stateDone = 3
    private var state = stateIdle

    private var downX = 0f
    private var downY = 0f
    private var pulling = false
    private var thresholdCrossed = false
    private var shift = 0f
    private var windowVisible = true
    private var animator: ValueAnimator? = null

    private val closeRunnable = Runnable {
        state = stateIdle
        animateShift(0f, overshoot = false)
    }

    private val barBgPaint = Paint()
    private val chevPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val chevPath = Path()
    private val barRect = RectF()

    init {
        barBgPaint.color = 0xCC263238.toInt()
        chevPaint.style = Paint.Style.STROKE
        chevPaint.strokeWidth = 2f * density
        chevPaint.strokeCap = Paint.Cap.ROUND
        chevPaint.strokeJoin = Paint.Join.ROUND
        chevPaint.color = 0xFF4FC3F7.toInt()
        labelPaint.textSize = 11f * density
        labelPaint.textAlign = Paint.Align.CENTER
        labelPaint.color = 0xFFB0BEC5.toInt()
    }

    /** Запуск обновления из кода (кнопка). Идемпотентен. */
    fun beginRefresh() {
        if (state == stateRefresh) return
        state = stateRefresh
        thresholdCrossed = false
        animateShift(barH, overshoot = false)
        onRefresh()
    }

    /** Вызывать по завершении загрузки (успех или ошибка). */
    fun finishRefresh() {
        if (state != stateRefresh) return
        state = stateDone
        removeCallbacks(closeRunnable)
        postDelayed(closeRunnable, 1200L)
        invalidate()
    }

    /** Нелинейное сопротивление: начало лёгкое, к концу «упирается». */
    private fun applyResistance(dy: Float): Float {
        val t = max(0f, dy)
        return maxShift * (1f - 1f / (1f + t / maxShift))
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (state == stateRefresh || state == stateDone) return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x
                downY = ev.y
                pulling = false
                if (shift > 0f) animator?.cancel()
            }
            MotionEvent.ACTION_MOVE -> {
                val dy = ev.y - downY
                val dx = ev.x - downX
                if (!pulling && dy > touchSlop * 2 && dy > abs(dx) * 1.5f && !canScrollUp()) {
                    pulling = true
                    thresholdCrossed = false
                    animator?.cancel()
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> pulling = false
        }
        return false
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x
                downY = ev.y
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                state = statePull
                setShift(applyResistance(ev.y - downY))
                val crossed = shift >= threshold
                if (crossed != thresholdCrossed) {
                    thresholdCrossed = crossed
                    if (crossed) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                pulling = false
                if (thresholdCrossed) {
                    beginRefresh()
                } else {
                    state = stateIdle
                    animateShift(0f, overshoot = true)
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                pulling = false
                thresholdCrossed = false
                state = stateIdle
                animateShift(0f, overshoot = true)
                return true
            }
        }
        return super.onTouchEvent(ev)
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        drawBar(canvas)
        if (state == stateRefresh && windowVisible) postInvalidateOnAnimation()
    }

    private fun drawBar(canvas: Canvas) {
        if (shift <= 2f * density && state == stateIdle) return
        val progress = min(1f, shift / barH)
        val base = (255 * progress).toInt()
        val cx = width / 2f
        val t = SystemClock.uptimeMillis() / 1000f

        barBgPaint.alpha = (204 * progress).toInt()
        barRect.set(0f, 0f, width.toFloat(), shift)
        canvas.drawRect(barRect, barBgPaint)

        when (state) {
            stateDone -> {
                chevPaint.alpha = base
                chevron(canvas, cx, shift * 0.30f, up = true)
                labelPaint.alpha = base
                canvas.drawText(
                    context.getString(R.string.updated_just_now), cx, shift * 0.82f, labelPaint
                )
            }
            stateRefresh -> {
                for (k in 0..2) {
                    val phase = (t * 1.1f + k * 0.33f) % 1f
                    val y = shift * 0.18f + phase * 18f * density
                    chevPaint.alpha = (base * sin(phase * Math.PI.toFloat())).toInt()
                    chevron(canvas, cx, y, up = false)
                }
                labelPaint.alpha = base
                canvas.drawText(
                    context.getString(R.string.refresh_running), cx, shift * 0.86f, labelPaint
                )
            }
            else -> {
                for (k in 0..2) {
                    val appear = ((progress - k * 0.15f) / 0.3f).coerceIn(0f, 1f)
                    chevPaint.alpha = (255 * appear).toInt()
                    chevron(canvas, cx, shift * 0.22f + k * 7f * density, up = false)
                }
                if (shift > 24f * density) {
                    labelPaint.alpha = base
                    val text = if (thresholdCrossed) R.string.refresh_release else R.string.refresh_pull
                    canvas.drawText(context.getString(text), cx, shift * 0.86f, labelPaint)
                }
            }
        }
    }

    private fun chevron(canvas: Canvas, cx: Float, y: Float, up: Boolean) {
        val w = 6f * density
        val h = 5f * density
        chevPath.reset()
        if (up) {
            chevPath.moveTo(cx - w, y + h)
            chevPath.lineTo(cx, y)
            chevPath.lineTo(cx + w, y + h)
        } else {
            chevPath.moveTo(cx - w, y)
            chevPath.lineTo(cx, y + h)
            chevPath.lineTo(cx + w, y)
        }
        canvas.drawPath(chevPath, chevPaint)
    }

    private fun setShift(v: Float) {
        shift = v
        // Контент едет только пока тянет палец; при обновлении стоит на месте.
        getChildAt(0)?.translationY = if (state == statePull) v else 0f
        invalidate()
    }

    private fun animateShift(target: Float, overshoot: Boolean) {
        animator?.cancel()
        val a = ValueAnimator.ofFloat(shift, target)
        a.duration = if (overshoot) 320L else 240L
        a.interpolator = if (overshoot) OvershootInterpolator(0.6f) else DecelerateInterpolator()
        a.addUpdateListener { setShift(it.animatedValue as Float) }
        a.start()
        animator = a
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        windowVisible = visibility == VISIBLE
        if (windowVisible) invalidate()
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        removeCallbacks(closeRunnable)
        super.onDetachedFromWindow()
    }
}
