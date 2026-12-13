package com.v8td.allclear.ui

import android.graphics.Rect
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.OvershootInterpolator
import android.widget.HorizontalScrollView
import android.widget.ScrollView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.v8td.allclear.databinding.PageCityBinding
import kotlin.math.max

/**
 * Прокрутка/тяги страницы (вынесено из CityPagerAdapter без изменения поведения).
 * УМНАЯ ШАПКА: высота растёт под фактический текст + мини-строку при любом шрифте.
 * КРЮКИ: спейсер высотой с шапку; passThroughBottom для DeckScrollView.
 * ТЯГА СЦЕНЫ: зона над мини-строкой, упругий squash + возврат, вибро на пределе.
 * Инсеты статус-бара/нав-бара; вибро на краях лент/колоды; стрелки-подсказки;
 * пробег солнца при возврате астрономии в поле зрения.
 * ПОСЛЕ РАЗДЕЛЕНИЯ page_city.xml: ленты, подсказки и астрономия адресуются
 * через include-биндинги карточек (cardHourly/cardDaily/cardAstronomy).
 */
class PageScrollRig(private val b: PageCityBinding) {

    private var scrollListenersAttached = false
    private val pushCap = 28f * b.root.resources.displayMetrics.density
    private val pushSlop = ViewConfiguration.get(b.root.context).scaledTouchSlop
    private var statusInset = 0
    private var astronomyWasVisible = false
    private val visibleRect = Rect()

    fun setup() {
        setupScrollHaptics()
        setupInsets()
        setupScenePush()
        syncPushZone()
        b.headerText.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            syncHeaderHeight()
        }
        b.miniRow.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            syncHeaderHeight()
            syncPushZone()
        }
    }

    fun syncHeaderHeight() {
        val dens = b.root.resources.displayMetrics.density
        val base = (320f * dens).toInt() + statusInset
        val gap = (10f * dens).toInt()
        val miniBottom = (8f * dens).toInt()
        val needed = b.headerText.height + b.miniRow.height + gap + miniBottom
        val target = max(base, needed)
        val hb = b.headerBlock
        if (hb.layoutParams.height != target) {
            hb.layoutParams.height = target
            hb.layoutParams = hb.layoutParams
        }
        val sp = b.cardsSpacer
        if (sp.layoutParams.height != target) {
            sp.layoutParams.height = target
            sp.layoutParams = sp.layoutParams
        }
        b.scrollContent.passThroughBottom = target
    }

    fun syncPushZone() {
        val top = b.miniRow.top
        if (top <= 0) return
        val zn = b.sceneTouchZone
        if (zn.layoutParams.height != top) {
            zn.layoutParams.height = top
            zn.layoutParams = zn.layoutParams
        }
    }

    private fun setupInsets() {
        val dens = b.root.resources.displayMetrics.density
        val baseTextTop = (6f * dens).toInt()
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            statusInset = bars.top
            val ht = b.headerText
            ht.setPaddingRelative(
                ht.paddingStart, bars.top + baseTextTop, ht.paddingEnd, ht.paddingBottom
            )
            v.setPadding(v.paddingLeft, v.paddingTop, v.paddingRight, bars.bottom)
            syncHeaderHeight()
            b.root.post { syncPushZone() }
            insets
        }
        b.root.post { ViewCompat.requestApplyInsets(b.root) }
    }

    private fun setupScenePush() {
        val zone = b.sceneTouchZone
        val scene = b.headerBlock
        val cards = b.cardsDeck
        var downY = 0f
        var pushing = false
        var disallowed = false
        var capTicked = false
        var push = 0f
        zone.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downY = ev.y
                    pushing = false
                    disallowed = false
                    capTicked = false
                    push = 0f
                    applyPush(0f, scene, cards)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dy = ev.y - downY
                    if (!pushing && dy < -pushSlop) {
                        pushing = true
                        disallowed = true
                        zone.parent?.requestDisallowInterceptTouchEvent(true)
                    }
                    if (pushing) {
                        val target = if (dy < 0f) {
                            val t = -dy
                            pushCap * (1f - 1f / (1f + t / pushCap))
                        } else 0f
                        push += (target - push) * 0.35f
                        applyPush(push, scene, cards)
                        if (push >= pushCap * 0.98f && !capTicked) {
                            capTicked = true
                            triggerEdgeHaptic()
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (disallowed) {
                        disallowed = false
                        zone.parent?.requestDisallowInterceptTouchEvent(false)
                    }
                    if (pushing) {
                        pushing = false
                        push = 0f
                        scene.animate().scaleY(1f)
                            .setDuration(300L)
                            .setInterpolator(OvershootInterpolator(1.2f))
                            .start()
                        cards.animate().translationY(0f)
                            .setDuration(300L)
                            .setInterpolator(OvershootInterpolator(1.2f))
                            .start()
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun applyPush(push: Float, scene: View, cards: View) {
        if (scene.height <= 0) return
        if (scene.pivotY != 0f) scene.pivotY = 0f
        scene.scaleY = (1f - push / scene.height).coerceAtLeast(0f)
        cards.translationY = -push
    }

    private fun triggerEdgeHaptic() {
        b.root.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
    }

    private fun refreshHint(hsv: HorizontalScrollView, hint: ScrollHintArrowView) {
        val maxScroll = max(0, (hsv.getChildAt(0)?.width ?: 0) - hsv.width)
        if (maxScroll <= 0) {
            hint.visibility = View.GONE
            return
        }
        hint.visibility = View.VISIBLE
        val x = hsv.scrollX
        hint.mode = when {
            x <= 0 -> 0
            x >= maxScroll - 1 -> 2
            else -> 1
        }
    }

    private fun checkAstronomyVisibility() {
        val card = b.cardAstronomy.root
        if (card.height <= 0) return
        val vis = card.getGlobalVisibleRect(visibleRect) &&
            visibleRect.height() > card.height / 3
        if (vis && !astronomyWasVisible) b.cardAstronomy.sunArcView.replay()
        astronomyWasVisible = vis
    }

    private fun setupScrollHaptics() {
        if (scrollListenersAttached) return
        scrollListenersAttached = true
        val rubber = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            View.OVER_SCROLL_ALWAYS
        } else {
            View.OVER_SCROLL_NEVER
        }
        b.scrollContent.overScrollMode = rubber
        b.cardHourly.hourlyScroll.overScrollMode = rubber
        b.cardDaily.dailyScroll.overScrollMode = rubber
        val haptic = { triggerEdgeHaptic() }
        fun attachHorizontal(
            hsv: HorizontalScrollView,
            hint: ScrollHintArrowView,
            strip: View
        ) {
            var leftNotified = false
            var rightNotified = false
            hsv.setOnScrollChangeListener { v, scrollX, _, _, _ ->
                val maxScroll = max(0, (v as ViewGroup).getChildAt(0).width - v.width)
                val isLeft = scrollX <= 0
                val isRight = scrollX >= maxScroll - 1
                if (isLeft && !leftNotified) { haptic(); leftNotified = true }
                else if (!isLeft) leftNotified = false
                if (isRight && !rightNotified) { haptic(); rightNotified = true }
                else if (!isRight) rightNotified = false
                refreshHint(hsv, hint)
            }
            hsv.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                refreshHint(hsv, hint)
            }
            strip.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                refreshHint(hsv, hint)
            }
            hsv.post { refreshHint(hsv, hint) }
        }
        fun attachVertical(sv: ScrollView) {
            var topNotified = false
            var bottomNotified = false
            sv.setOnScrollChangeListener { v, _, scrollY, _, _ ->
                val maxScroll = max(0, (v as ViewGroup).getChildAt(0).height - v.height)
                val isTop = scrollY <= 0
                val isBottom = scrollY >= maxScroll - 1
                if (isTop && !topNotified) { haptic(); topNotified = true }
                else if (!isTop) topNotified = false
                if (isBottom && !bottomNotified) { haptic(); bottomNotified = true }
                else if (!isBottom) bottomNotified = false
                b.sceneTouchZone.visibility = if (isTop) View.VISIBLE else View.GONE
                checkAstronomyVisibility()
            }
        }
        attachHorizontal(
            b.cardHourly.hourlyScroll, b.cardHourly.hourlyHint, b.cardHourly.hourlyStrip
        )
        attachHorizontal(
            b.cardDaily.dailyScroll, b.cardDaily.dailyHint, b.cardDaily.dailyStrip
        )
        attachVertical(b.scrollContent)
    }
}
