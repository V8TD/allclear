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
import android.widget.ScrollView
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.v8td.allclear.R
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Потягиватель обновления в стиле WM8 / Telegram. ДВА СЛОЯ, ДВА РЕЖИМА ТЯГИ.
 * Режим зависит от ТОЧКИ НАЧАЛА жеста:
 *  - начали ПО ПЛАШКАМ (ниже сцены): едет и тянется ВСЯ конструкция;
 *  - начали ПО СЦЕНЕ: сцена едет ВНИЗ ОТНОСИТЕЛЬНО плашек (плашки держит
 *    нижний упор), сцена уезжает ПОД колоду, сверху обнажается полоса.
 * ПОЛОСА-ПРОДОЛЖЕНИЕ НЕБА рисуется СТРОГО ПОЗАДИ детей (до super.dispatchDraw):
 * она видна ТОЛЬКО в обнажённом зазоре и НИКОГДА не лежит пластом поверх
 * сцены/карточек — поэтому никакой «тени» сверху при обновлении и закрытии.
 * Цвет полосы = точный цвет верха неба сцены (без затемнения, без шва);
 * ночью в зазоре — несколько тех же звёзд.
 * КАПСУЛА ФИКСИРОВАННОЙ ШИРИНЫ (по самой длинной из четырёх надписей),
 * выезжает из-за верхней кромки телефона вместе с тягой и уезжает за кромку
 * при закрытии — размер не прыгает от сообщения к сообщению.
 * Внутри капсулы: каскад шевронов при тяге / кометное кольцо при обновлении /
 * кольцо с галочкой по завершении + надпись.
 * За порогом — обновление в обоих режимах.
 * Отпустил ниже порога — пружина назад; выше — контент плавно возвращается
 * отдельной анимацией, полоса остаётся сверху поверх сцены.
 * Завершение — 1.2 с «Обновлено только что», полоса уезжает.
 * Кадры перерисовки — только в stateRefresh и только когда окно видимо.
 * Внутри должен лежать ровно один ребёнок — ViewPager2.
 * Защита от зависания полосы: касание во время «готово» уводит полосу плавно.
 * topInset — высота строки состояния: в покое обновления капсула стоит ниже иконок.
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
    private var pullWhole = true   // true = тянем всю конструкцию (начали по плашкам)
    private var shift = 0f        // высота полосы
    private var childShift = 0f   // сдвиг (отдельная анимация)
    private var windowVisible = true
    private var closePosted = false
    private var animator: ValueAnimator? = null
    private var childAnimator: ValueAnimator? = null
    private var pullScene: View? = null
    private var pullCards: View? = null
    private var pullSceneView: WeatherSceneView? = null

    private val closeRunnable = Runnable {
        closePosted = false
        state = stateIdle
        animateShift(0f, overshoot = false)
    }

    private val skyExtPaint = Paint()         // продолжение неба: ТОТ ЖЕ цвет, позади детей
    private val chevPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val capFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val capStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val markPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val chevPath = Path()
    private val markPath = Path()
    private val skyRect = RectF()
    private val capRect = RectF()
    private val ringRect = RectF()

    // Геометрия матовой капсулы ФИКСИРОВАННОЙ ширины.
    private val capH = 34f * density
    private val capPad = 14f * density
    private val iconBox = 22f * density
    private val iconGap = 8f * density
    private val capGap = 10f * density
    private var capTextW = 0f     // максимум из четырёх надписей (считается один раз)

    init {
        chevPaint.style = Paint.Style.STROKE
        chevPaint.strokeWidth = 2f * density
        chevPaint.strokeCap = Paint.Cap.ROUND
        chevPaint.strokeJoin = Paint.Join.ROUND
        chevPaint.color = 0xFF4FC3F7.toInt()
        labelPaint.textSize = 11f * density
        labelPaint.textAlign = Paint.Align.LEFT
        labelPaint.color = 0xFFECEFF1.toInt()
        capFillPaint.color = 0x2EFFFFFF   // матовое светлое стекло
        capStrokePaint.style = Paint.Style.STROKE
        capStrokePaint.strokeWidth = 1f * density
        capStrokePaint.color = 0x55FFFFFF
        ringPaint.style = Paint.Style.STROKE
        ringPaint.strokeWidth = 2.5f * density
        ringPaint.strokeCap = Paint.Cap.ROUND
        ringPaint.color = 0xFF4FC3F7.toInt()
        markPaint.style = Paint.Style.STROKE
        markPaint.strokeWidth = 2.2f * density
        markPaint.strokeCap = Paint.Cap.ROUND
        markPaint.strokeJoin = Paint.Join.ROUND
        markPaint.color = 0xFFECEFF1.toInt()
        // Фиксированная ширина капсулы = самая длинная надпись из всех состояний.
        capTextW = max(
            max(
                labelPaint.measureText(context.getString(R.string.refresh_pull)),
                labelPaint.measureText(context.getString(R.string.refresh_release))
            ),
            max(
                labelPaint.measureText(context.getString(R.string.refresh_running)),
                labelPaint.measureText(context.getString(R.string.updated_just_now))
            )
        )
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

    /**
     * Слои текущей страницы + РЕЖИМ тяги по точке начала жеста:
     * начали выше низа сцены (по сцене) → относительный сдвиг сцены;
     * начали ниже (по плашкам) → вся конструкция.
     */
    private fun resolveTargets() {
        val vp = getChildAt(0) as? ViewPager2 ?: return
        val rv = vp.getChildAt(0) as? RecyclerView ?: return
        val page = rv.layoutManager?.findViewByPosition(vp.currentItem) ?: return
        pullScene = page.findViewById(R.id.headerBlock)
        pullCards = page.findViewById(R.id.cardsDeck)
        pullSceneView = page.findViewById(R.id.sceneView)
        val sv = page.findViewById<ScrollView>(R.id.scrollContent)
        val scene = pullScene
        pullWhole = !(scene != null && sv != null && downY < scene.height - sv.scrollY)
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

    /**
     * ПОРЯДОК СЛОЁВ: сначала продолжение неба (ПОЗАДИ детей), затем дети,
     * затем капсула (поверх). Полоса не может накрыть сцену или карточки.
     */
    override fun dispatchDraw(canvas: Canvas) {
        drawSkyExtension(canvas)
        super.dispatchDraw(canvas)
        drawCapsule(canvas)
        if (state == stateRefresh && windowVisible) postInvalidateOnAnimation()
    }

    /** Продолжение неба в обнажённом зазоре — ПОЗАДИ детей, без затемнения. */
    private fun drawSkyExtension(canvas: Canvas) {
        if (shift <= 2f * density && state == stateIdle) return
        val sceneView = pullSceneView ?: return
        skyExtPaint.color = sceneView.skyTopColor()
        skyRect.set(0f, 0f, width.toFloat(), shift)
        canvas.drawRect(skyRect, skyExtPaint)
        // Ночью — несколько тех же звёзд в зазоре; днём ничего лишнего.
        sceneView.drawExtensionStars(canvas, width.toFloat(), shift)
    }

    /** Матовая капсула фиксированной ширины, выезжающая из-за кромки. */
    private fun drawCapsule(canvas: Canvas) {
        if (shift <= 2f * density && state == stateIdle) return
        val cx = width / 2f
        val t = SystemClock.uptimeMillis() / 1000f
        val text = when (state) {
            stateDone -> context.getString(R.string.updated_just_now)
            stateRefresh -> context.getString(R.string.refresh_running)
            else -> context.getString(
                if (thresholdCrossed) R.string.refresh_release else R.string.refresh_pull
            )
        }
        // Ширина НЕ зависит от текущей надписи — только от максимума (init).
        val capW = capPad * 2f + iconBox + iconGap + capTextW
        val capTop = shift - capH - capGap
        val left = cx - capW / 2f
        capRect.set(left, capTop, left + capW, capTop + capH)
        val r = capH / 2f
        canvas.drawRoundRect(capRect, r, r, capFillPaint)
        canvas.drawRoundRect(capRect, r, r, capStrokePaint)

        val ix = left + capPad + iconBox / 2f
        val iy = capTop + capH / 2f
        when (state) {
            stateDone -> {
                ringRect.set(ix - 8f * density, iy - 8f * density, ix + 8f * density, iy + 8f * density)
                canvas.drawArc(ringRect, 0f, 360f, false, ringPaint)
                markPath.reset()
                markPath.moveTo(ix - 4f * density, iy)
                markPath.lineTo(ix - 1f * density, iy + 3f * density)
                markPath.lineTo(ix + 5f * density, iy - 4f * density)
                canvas.drawPath(markPath, markPaint)
            }
            stateRefresh -> {
                // Кометное кольцо: 24 сегмента с затухающим хвостом.
                val rot = (t * 320f) % 360f
                ringRect.set(ix - 8f * density, iy - 8f * density, ix + 8f * density, iy + 8f * density)
                for (s in 0..23) {
                    val k = s / 23f
                    ringPaint.alpha = (255 * k * k).toInt()
                    canvas.drawArc(ringRect, rot + s * 15f, 16f, false, ringPaint)
                }
                ringPaint.alpha = 255
            }
            else -> {
                for (k in 0..2) {
                    val appear = ((shift / barH - k * 0.15f) / 0.3f).coerceIn(0f, 1f)
                    chevPaint.alpha = (255 * appear).toInt()
                    chevron(canvas, ix, iy - 5f * density + k * 5f * density, up = thresholdCrossed)
                }
                chevPaint.alpha = 255
            }
        }
        canvas.drawText(text, left + capPad + iconBox + iconGap, iy + labelPaint.textSize * 0.35f, labelPaint)
    }

    private fun chevron(canvas: Canvas, cx: Float, y: Float, up: Boolean) {
        val w = 4.5f * density
        val h = 3.5f * density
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
     * ДВА РЕЖИМА: pullWhole — едет вся конструкция (ребёнок) + растяжение
     * обоих слоёв; иначе — сцена едет относительно плашек (плашки на месте).
     * Только translation и scale, без пересчёта разметки.
     */
    private fun applyChild() {
        val child = getChildAt(0) ?: return
        val t = (childShift / maxShift).coerceIn(0f, 1f)
        val scene = pullScene
        val cards = pullCards
        if (scene != null && cards != null && scene.height > 0) {
            if (pullWhole) {
                child.translationY = childShift
                scene.translationY = 0f
            } else {
                child.translationY = 0f
                scene.translationY = childShift
            }
            if (scene.pivotY != 0f) scene.pivotY = 0f
            scene.scaleY = 1f + sceneStretch * t
            if (cards.pivotY != 0f) cards.pivotY = 0f
            cards.translationY = 0f
            cards.scaleY = 1f + cardsStretch * t
        } else {
            // Страховка: слои не найдены — тянем ребёнка целиком, как раньше.
            child.translationY = childShift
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
