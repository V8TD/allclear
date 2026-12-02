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
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.v8td.allclear.R
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Потягиватель обновления в стиле WM8 / Telegram. ДВА СЛОЯ + КРЮКИ.
 * Тяга ВНИЗ из покоя (за сцену ИЛИ за плашки): едет ВСЯ конструкция
 * (translationY ребёнка), сверху обнажается полоса; за порогом — обновление.
 * Растягиваются ОБА слоя: плашки ~3.5% и сцена ~2% от верхнего края;
 * крюки не рвутся — плашки дополнительно следуют за вытянувшимся низом
 * сцены (translationY = высота сцены * её растяжение).
 * Отпустил ниже порога — пружина назад; выше — контент плавно возвращается
 * отдельной анимацией, полоса остаётся сверху поверх сцены.
 * Завершение — 1.2 с «Обновлено только что», полоса уезжает.
 * Кадры перерисовки — только в stateRefresh и только когда окно видимо.
 * Внутри должен лежать ровно один ребёнок — ViewPager2.
 * Защита от зависания полосы: касание во время «готово» уводит полосу
 * плавно; таймер скрытия восстанавливается при возврате окна.
 * topInset — высота строки состояния: подложка полосы от самого верха,
 * шевроны и надпись НИЖЕ системных иконок.
 */
class PullRefreshLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    var onRefresh: () -> Unit = {}
    var canScrollUp: () -> Boolean = { false }
    var topInset: Int = 0

    private val density = resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val barHBase = 56f * density
    private val barH: Float get() = barHBase + topInset
    private val threshold = 72f * density
    private val maxShift = 120f * density
    // Растяжение при потягивании: плашки заметнее, сцена мягче.
    private val cardsStretch = 0.035f
    private val sceneStretch = 0.02f

    private val stateIdle = 0
    private val statePull = 1
    private val stateRefresh = 2
    private val stateDone = 3
    private var state = stateIdle

    private var downX = 0f
    private var downY = 0f
    private var pulling = false
    private var thresholdCrossed = false
    private var shift = 0f        // высота полосы
    private var childShift = 0f   // сдвиг содержимого (отдельная анимация)
    private var windowVisible = true
    private var closePosted = false
    private var animator: ValueAnimator? = null
    private var childAnimator: ValueAnimator? = null
    private var pullScene: View? = null
    private var pullCards: View? = null

    private val closeRunnable = Runnable {
        closePosted = false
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
        removeCallbacks(closeRunnable)
        closePosted = false
        state = stateRefresh
        thresholdCrossed = false
        resolveTargets()
        animateChildTo(0f, overshoot = false)
        animateShift(barH, overshoot = false)
        onRefresh()
    }

    /** Вызывать по завершении загрузки (успех или ошибка). */
    fun finishRefresh() {
        if (state != stateRefresh) return
        state = stateDone
        removeCallbacks(closeRunnable)
        postDelayed(closeRunnable, 1200L)
        closePosted = true
        invalidate()
    }

    /** Нелинейное сопротивление: начало лёгкое, к концу «упирается». */
    private fun applyResistance(dy: Float): Float {
        val t = max(0f, dy)
        return maxShift * (1f - 1f / (1f + t / maxShift))
    }

    /** Слои текущей страницы: сцена и колода плашек (для растяжения и крюков). */
    private fun resolveTargets() {
        val vp = getChildAt(0) as? ViewPager2 ?: return
        val rv = vp.getChildAt(0) as? RecyclerView ?: return
        val page = rv.layoutManager?.findViewByPosition(vp.currentItem) ?: return
        pullScene = page.findViewById(R.id.headerBlock)
        pullCards = page.findViewById(R.id.cardsDeck)
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (state == stateRefresh) return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x
                downY = ev.y
                pulling = false
                if (state == stateDone) {
                    // Касание во время «готово»: не бросаем полосу, а плавно уводим.
                    removeCallbacks(closeRunnable)
                    closePosted = false
                    state = stateIdle
                    animateShift(0f, overshoot = false)
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val dy = ev.y - downY
                val dx = ev.x - downX
                if (!pulling && dy > touchSlop && dy > abs(dx) * 1.2f && !canScrollUp()) {
                    pulling = true
                    thresholdCrossed = false
                    resolveTargets()
                    animator?.cancel()
                    childAnimator?.cancel()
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
                val v = applyResistance(ev.y - downY)
                shift = v
                childShift = v
                applyChild()
                invalidate()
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
                    animateChildTo(0f, overshoot = true)
                    animateShift(0f, overshoot = true)
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                pulling = false
                thresholdCrossed = false
                state = stateIdle
                animateChildTo(0f, overshoot = true)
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
        // Содержимое полосы — ниже строки состояния.
        val inner = shift - topInset
        if (inner <= 4f * density) return
        val y0 = topInset.toFloat()
        when (state) {
            stateDone -> {
                chevPaint.alpha = base
                chevron(canvas, cx, y0 + inner * 0.30f, up = true)
                labelPaint.alpha = base
                canvas.drawText(
                    context.getString(R.string.updated_just_now), cx, y0 + inner * 0.82f, labelPaint
                )
            }
            stateRefresh -> {
                for (k in 0..2) {
                    val phase = (t * 1.1f + k * 0.33f) % 1f
                    val y = y0 + inner * 0.18f + phase * 18f * density
                    chevPaint.alpha = (base * sin(phase * Math.PI.toFloat())).toInt()
                    chevron(canvas, cx, y, up = false)
                }
                labelPaint.alpha = base
                canvas.drawText(
                    context.getString(R.string.refresh_running), cx, y0 + inner * 0.86f, labelPaint
                )
            }
            else -> {
                for (k in 0..2) {
                    val appear = ((progress - k * 0.15f) / 0.3f).coerceIn(0f, 1f)
                    chevPaint.alpha = (255 * appear).toInt()
                    chevron(canvas, cx, y0 + inner * 0.22f + k * 7f * density, up = false)
                }
                if (shift > 24f * density + topInset) {
                    labelPaint.alpha = base
                    val text = if (thresholdCrossed) R.string.refresh_release else R.string.refresh_pull
                    canvas.drawText(context.getString(text), cx, y0 + inner * 0.86f, labelPaint)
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

    /**
     * Сдвиг всей конструкции + растяжение ОБЕИХ слоёв от верхнего края.
     * Крюки: плашки следуют за вытянувшимся низом сцены (translationY),
     * плюс собственное растяжение плашек. Только translation и scale.
     */
    private fun applyChild() {
        val child = getChildAt(0) ?: return
        child.translationY = childShift
        val t = (childShift / maxShift).coerceIn(0f, 1f)
        val scene = pullScene
        val cards = pullCards
        if (scene != null && cards != null && scene.height > 0) {
            if (scene.pivotY != 0f) scene.pivotY = 0f
            val s = 1f + sceneStretch * t
            scene.scaleY = s
            if (cards.pivotY != 0f) cards.pivotY = 0f
            cards.scaleY = 1f + cardsStretch * t
            cards.translationY = scene.height * (s - 1f)
        } else {
            // Страховка: слои не найдены — тянем ребёнка целиком, как раньше.
            if (child.pivotY != 0f) child.pivotY = 0f
            child.scaleY = 1f + sceneStretch * t
        }
    }

    private fun animateShift(target: Float, overshoot: Boolean) {
        animator?.cancel()
        val a = ValueAnimator.ofFloat(shift, target)
        a.duration = if (overshoot) 320L else 240L
        a.interpolator = if (overshoot) OvershootInterpolator(0.6f) else DecelerateInterpolator()
        a.addUpdateListener {
            shift = it.animatedValue as Float
            invalidate()
        }
        a.start()
        animator = a
    }

    private fun animateChildTo(target: Float, overshoot: Boolean) {
        childAnimator?.cancel()
        val a = ValueAnimator.ofFloat(childShift, target)
        a.duration = if (overshoot) 320L else 240L
        a.interpolator = if (overshoot) OvershootInterpolator(0.6f) else DecelerateInterpolator()
        a.addUpdateListener {
            childShift = it.animatedValue as Float
            applyChild()
        }
        a.start()
        childAnimator = a
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        windowVisible = visibility == VISIBLE
        if (windowVisible) invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // Возврат окна: восстанавливаем потерянный таймер скрытия
        // и доводим до нуля любую зависшую полосу в покое.
        if (state == stateDone && !closePosted) {
            postDelayed(closeRunnable, 1200L)
            closePosted = true
        } else if (state == stateIdle && shift > 0f && animator?.isRunning != true) {
            animateShift(0f, overshoot = false)
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        childAnimator?.cancel()
        childAnimator = null
        removeCallbacks(closeRunnable)
        closePosted = false
        super.onDetachedFromWindow()
    }
}
