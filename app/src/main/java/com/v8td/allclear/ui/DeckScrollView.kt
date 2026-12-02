package com.v8td.allclear.ui

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.widget.ScrollView

/**
 * Прокрутка колоды плашек поверх закреплённой сцены.
 * ОСОБЕННОСТЬ: в покое (scrollY == 0) верхняя прозрачная зона высотой
 * passThroughBottom (высота шапки, задаётся адаптером) НЕ потребляет касания —
 * они проходят НИЖЕ, к мини-плашкам сцены (тап/удержание = выбор показателя).
 * Выше мини-строки касания принимает зона толчка сцены (sceneTouchZone),
 * тягу вниз на обновление перехватывает PullRefreshLayout (старший контейнер).
 * Как только колода прокручена (scrollY > 0) — обычное поведение ScrollView.
 */
class DeckScrollView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : ScrollView(context, attrs, defStyleAttr) {

    /** Высота прозрачной зоны пропуска касаний в покое (высота шапки). */
    var passThroughBottom: Int = 0

    private fun inPassZone(ev: MotionEvent): Boolean =
        scrollY == 0 && passThroughBottom > 0 && ev.y < passThroughBottom

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (inPassZone(ev)) return false
        return super.onInterceptTouchEvent(ev)
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (inPassZone(ev)) return false
        return super.onTouchEvent(ev)
    }
}
