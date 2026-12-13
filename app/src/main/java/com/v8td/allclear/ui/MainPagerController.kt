package com.v8td.allclear.ui

import android.view.View
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.v8td.allclear.R
import com.v8td.allclear.databinding.ActivityMainBinding

/**
 * Свайп городов и индикатор точек (вынесено из MainActivity без изменения поведения).
 * У внутреннего RecyclerView ViewPager2 выключены анимации изменений и overscroll.
 * О выборе страницы сообщает наружу через onPageSelectedListener —
 * активность сама решает, что обновлять (страницы, точки, соседние города).
 * Индикатор: точки 6dp с полями 3dp, активная ярче (alpha 1 / 0.35);
 * при одном городе точек нет.
 */
class MainPagerController(
    private val binding: ActivityMainBinding,
    private val adapter: CityPagerAdapter
) {

    var onPageSelectedListener: ((Int) -> Unit)? = null

    /** Привязать адаптер и крюки прокрутки. Вызывать один раз из onCreate. */
    fun attach() {
        binding.cityPager.adapter = adapter
        (binding.cityPager.getChildAt(0) as? RecyclerView)?.let { inner ->
            inner.itemAnimator = null
            inner.overScrollMode = View.OVER_SCROLL_NEVER
        }
        binding.cityPager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                onPageSelectedListener?.invoke(position)
            }
        })
    }

    /** Построить точки заново под новое число городов. */
    fun buildIndicator(count: Int) {
        binding.pageIndicator.removeAllViews()
        if (count <= 1) return
        val res = binding.root.resources
        val size = (6 * res.displayMetrics.density).toInt()
        val margin = (3 * res.displayMetrics.density).toInt()
        repeat(count) {
            val dot = View(binding.root.context)
            val params = android.widget.LinearLayout.LayoutParams(size, size)
            params.setMargins(margin, 0, margin, 0)
            dot.layoutParams = params
            dot.setBackgroundResource(R.drawable.bg_tile)
            binding.pageIndicator.addView(dot)
        }
        updateIndicator(binding.cityPager.currentItem)
    }

    /** Подсветить точку активной страницы. */
    fun updateIndicator(active: Int) {
        for (i in 0 until binding.pageIndicator.childCount) {
            binding.pageIndicator.getChildAt(i).alpha = if (i == active) 1f else 0.35f
        }
    }
}
