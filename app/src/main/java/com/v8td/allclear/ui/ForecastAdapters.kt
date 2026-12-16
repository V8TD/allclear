package com.v8td.allclear.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import com.v8td.allclear.R
import com.v8td.allclear.util.WeatherFormat

/**
 * Временный маппинг кодов Yahoo/Chronus на встроенные иконки-заглушки.
 * Полные наборы (0–47, Chronus-паки) — Этап 6.
 * ГРАДАЦИИ: conditionNameDetailed — полное локализованное имя по коду WMO (шапка);
 * conditionName остаётся коротким (ленты/иконки/сцена).
 */
object WeatherIcons {
    fun iconFor(code: Int, isDay: Boolean): Int = when (code) {
        31 -> R.drawable.ic_weather_moon
        32, 36 -> R.drawable.ic_weather_sun
        33, 34 -> if (isDay) R.drawable.ic_weather_cloud_sun else R.drawable.ic_weather_cloud_moon
        29, 30, 44 -> if (isDay) R.drawable.ic_weather_cloud_sun else R.drawable.ic_weather_cloud_moon
        27, 28 -> R.drawable.ic_weather_cloud
        26 -> R.drawable.ic_weather_cloud
        0, 1, 2, 3, 4, 35, 37, 38, 39, 45, 47 -> R.drawable.ic_weather_thunder
        in 5..12, 17, 18, 40 -> R.drawable.ic_weather_rain
        in 13..16, 41, 42, 43, 46 -> R.drawable.ic_weather_snow
        in 19..22, 23, 24 -> R.drawable.ic_weather_fog
        else -> R.drawable.ic_weather_na
    }

    fun conditionName(context: Context, code: Int): String = when (code) {
        31, 32, 36 -> context.getString(R.string.cond_clear)
        33, 34 -> context.getString(R.string.cond_fair)
        29, 30, 44 -> context.getString(R.string.cond_partly)
        27, 28 -> context.getString(R.string.cond_cloudy)
        26 -> context.getString(R.string.cond_overcast)
        0, 1, 2, 3, 4, 35, 37, 38, 39, 45, 47 -> context.getString(R.string.cond_thunder)
        in 5..8, 17, 18 -> context.getString(R.string.cond_sleet)
        in 9..12, 40 -> context.getString(R.string.cond_rain)
        in 13..16, 41, 42, 43, 46 -> context.getString(R.string.cond_snow)
        in 19..22 -> context.getString(R.string.cond_fog)
        else -> WeatherFormat.DASH
    }

    /**
     * Полное имя погоды для ШАПКИ по коду WMO (градации дождя/снега/ливня/грозы).
     * wmo == null (провайдер не отдаёт / старый кэш) → короткое имя conditionName.
     */
    fun conditionNameDetailed(context: Context, code: Int, wmo: Int?): String {
        if (wmo == null) return conditionName(context, code)
        val res = when (wmo) {
            0 -> R.string.cond_wmo_clear
            1 -> R.string.cond_wmo_mainly_clear
            2 -> R.string.cond_wmo_partly
            3 -> R.string.cond_wmo_overcast
            45, 48 -> R.string.cond_wmo_fog
            51 -> R.string.cond_wmo_drizzle_light
            53 -> R.string.cond_wmo_drizzle
            55 -> R.string.cond_wmo_drizzle_heavy
            56, 57 -> R.string.cond_wmo_drizzle_freezing
            61 -> R.string.cond_wmo_rain_light
            63 -> R.string.cond_wmo_rain
            65 -> R.string.cond_wmo_rain_heavy
            66, 67 -> R.string.cond_wmo_rain_freezing
            71 -> R.string.cond_wmo_snow_light
            73 -> R.string.cond_wmo_snow
            75 -> R.string.cond_wmo_snow_heavy
            77 -> R.string.cond_wmo_snow_grains
            80 -> R.string.cond_wmo_shower_light
            81 -> R.string.cond_wmo_shower
            82 -> R.string.cond_wmo_shower_heavy
            85 -> R.string.cond_wmo_snow_shower_light
            86 -> R.string.cond_wmo_snow_shower_heavy
            95 -> R.string.cond_wmo_thunder
            96, 99 -> R.string.cond_wmo_thunder_hail
            97 -> R.string.cond_wmo_thunder_severe
            else -> 0
        }
        return if (res != 0) context.getString(res) else conditionName(context, code)
    }
}

/**
 * Фаза луны. Если в res есть drawable moon_photo (фото ПОЛНОЙ луны) —
 * рисуем фото диска, поверх него тень терминатора (с пепельным светом)
 * и потемнение по краю (limb). Без фото — прежний плоский рисунок.
 * Серп вырезается с ТОЙ ЖЕ стороны, что и светлая половина.
 * Без аллокаций в onDraw при неизменном размере.
 */
class MoonPhaseView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val litPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#ECEFF1")
    }
    private val darkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#37474F")
    }
    /** Тень поверх фото: не глухая, остаётся пепельный свет. */
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xEE1A222C.toInt()
    }
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val limbPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val clipCircle = Path()
    private val oval = RectF()
    private val dst = RectF()
    private var illumination = 0.5f
    private var waxing = true
    private var photo: Bitmap? = null
    private var photoChecked = false
    private var limbKey = ""

    fun setPhase(illum: Double, waxing: Boolean) {
        this.illumination = illum.coerceIn(0.0, 1.0).toFloat()
        this.waxing = waxing
        invalidate()
    }

    private fun ensurePhoto(targetPx: Int) {
        if (photoChecked || targetPx <= 0) return
        photoChecked = true
        val id = resources.getIdentifier("moon_photo", "drawable", context.packageName)
        if (id == 0) return
        try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeResource(resources, id, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= targetPx &&
                bounds.outHeight / (sample * 2) >= targetPx
            ) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            photo = BitmapFactory.decodeResource(resources, id, opts)
        } catch (e: Exception) {
            photo = null
        }
    }

    /** Светлая область: половина диска ± полуэллипс терминатора (evenOdd). */
    private fun buildLitPath(cx: Float, cy: Float, r: Float, k: Float) {
        path.reset()
        path.fillType = Path.FillType.EVEN_ODD
        oval.set(cx - r, cy - r, cx + r, cy + r)
        if (waxing) path.addArc(oval, -90f, 180f) else path.addArc(oval, 90f, 180f)
        path.close()
        val termR = r * kotlin.math.abs(1f - 2f * k)
        oval.set(cx - termR, cy - r, cx + termR, cy + r)
        if (k > 0.5f) {
            if (waxing) path.addArc(oval, -90f, -180f) else path.addArc(oval, 90f, -180f)
        } else {
            if (waxing) path.addArc(oval, -90f, 180f) else path.addArc(oval, 90f, 180f)
        }
        path.close()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0 || h <= 0) return
        val r = minOf(w, h) / 2f - 2f
        val cx = w / 2f
        val cy = h / 2f
        val k = illumination
        ensurePhoto((2f * r).toInt())
        val bmp = photo
        if (bmp != null) {
            dst.set(cx - r, cy - r, cx + r, cy + r)
            clipCircle.reset()
            clipCircle.addCircle(cx, cy, r, Path.Direction.CW)
            canvas.save()
            canvas.clipPath(clipCircle)
            canvas.drawBitmap(bmp, null, dst, bitmapPaint)
            canvas.restore()
            val key = "$cx,$cy,$r"
            if (key != limbKey) {
                limbKey = key
                limbPaint.shader = RadialGradient(
                    cx, cy, r,
                    intArrayOf(0x00000000, 0x00000000, 0x59000000),
                    floatArrayOf(0f, 0.72f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawCircle(cx, cy, r, limbPaint)
            if (k <= 0.02f) {
                canvas.drawCircle(cx, cy, r, shadowPaint)
            } else if (k < 0.98f) {
                buildLitPath(cx, cy, r, k)
                canvas.save()
                canvas.clipOutPath(path)
                canvas.drawCircle(cx, cy, r, shadowPaint)
                canvas.restore()
            }
            return
        }
        // Плоский fallback (без фото).
        canvas.drawCircle(cx, cy, r, darkPaint)
        if (k <= 0.02f) return
        if (k >= 0.98f) {
            canvas.drawCircle(cx, cy, r, litPaint)
            return
        }
        buildLitPath(cx, cy, r, k)
        canvas.drawPath(path, litPaint)
    }

    override fun onDetachedFromWindow() {
        photo?.recycle()
        photo = null
        photoChecked = false
        limbKey = ""
        super.onDetachedFromWindow()
    }
}
