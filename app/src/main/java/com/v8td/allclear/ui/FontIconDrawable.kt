package com.v8td.allclear.ui

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.Drawable

/**
 * Значок-буква иконочного шрифта (Erik Flowers / QWeather) как обычный Drawable.
 * Рисует один глиф по центру bounds, монохромно (цвет = tile_content).
 * Вписывается в ленты без переделки отрисовки: ленты рисуют Drawable как раньше.
 */
class FontIconDrawable(
    typeface: Typeface,
    private val glyph: String,
    color: Int
) : Drawable() {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.typeface = typeface
        this.color = color
        textAlign = Paint.Align.CENTER
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        paint.textSize = b.height().toFloat()
        val fm = paint.fontMetrics
        val y = b.exactCenterY() - (fm.ascent + fm.descent) / 2f
        canvas.drawText(glyph, b.exactCenterX(), y, paint)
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
