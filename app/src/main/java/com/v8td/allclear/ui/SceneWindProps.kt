package com.v8td.allclear.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.core.content.ContextCompat
import com.v8td.allclear.R
import kotlin.math.cos
import kotlin.math.sin

/**
 * Ветровые атрибуты сцены: мешок на дальнем холме и флюгер на ближнем.
 * Вынесено дословно из WeatherSceneView (поведение не меняется):
 * их краски, пути и обе функции рисования.
 */
class SceneWindProps(context: Context) {

    private val polePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.scene_pole)
        strokeWidth = 4f
        strokeCap = Paint.Cap.ROUND
        style = Paint.Style.STROKE
    }
    private val sockOrangePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.scene_sock_orange)
    }
    private val sockWhitePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.scene_sock_white)
    }
    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.scene_pole)
        style = Paint.Style.FILL
    }

    private val sockPath = Path()
    private val arrowPath = Path()

    /**
     * Ветровой мешок на дальнем холме, справа от текста.
     * Штиль — висит, 15 м/с — почти горизонтален. Ветер с востока — мешок влево.
     */
    fun drawWindsock(
        canvas: Canvas,
        w: Float,
        h: Float,
        windMs: Double,
        windDirDeg: Int,
        animTime: Float
    ) {
        val baseX = w * 0.60f
        val baseY = h * 0.64f
        val poleH = h * 0.15f
        val topY = baseY - poleH
        canvas.drawLine(baseX, baseY, baseX, topY, polePaint)
        val strength = (windMs.toFloat().coerceIn(0f, 15f) / 15f)
        val sway = sin(animTime * 2.2f) * (3f + strength * 4f)
        val angleDeg = 90f - strength * 85f + sway * (1f - strength * 0.6f)
        val toLeft = windDirDeg in 90..270
        val dirSign = if (toLeft) -1f else 1f
        val angleRad = Math.toRadians(angleDeg.toDouble())
        val sockLen = h * 0.10f
        val segCount = 5
        val startRadius = h * 0.016f
        val dx = (cos(angleRad).toFloat()) * dirSign
        val dy = sin(angleRad).toFloat()
        for (s in 0 until segCount) {
            val t0 = s.toFloat() / segCount
            val t1 = (s + 1).toFloat() / segCount
            val r0 = startRadius * (1f - t0 * 0.55f)
            val r1 = startRadius * (1f - t1 * 0.55f)
            val x0 = baseX + dx * sockLen * t0
            val y0 = topY + dy * sockLen * t0
            val x1 = baseX + dx * sockLen * t1
            val y1 = topY + dy * sockLen * t1
            val px = -dy
            val py = dx
            sockPath.reset()
            sockPath.moveTo(x0 + px * r0, y0 + py * r0)
            sockPath.lineTo(x1 + px * r1, y1 + py * r1)
            sockPath.lineTo(x1 - px * r1, y1 - py * r1)
            sockPath.lineTo(x0 - px * r0, y0 - py * r0)
            sockPath.close()
            canvas.drawPath(sockPath, if (s % 2 == 0) sockOrangePaint else sockWhitePaint)
        }
    }

    /**
     * Флюгер на ближнем холме, у правого края.
     * Стрелка указывает, ОТКУДА дует ветер.
     */
    fun drawVane(
        canvas: Canvas,
        w: Float,
        h: Float,
        windMs: Double,
        windDirDeg: Int,
        animTime: Float
    ) {
        val baseX = w * 0.85f
        val baseY = h * 0.80f
        val poleH = h * 0.12f
        val topY = baseY - poleH
        canvas.drawLine(baseX, baseY, baseX, topY, polePaint)
        val horizontal = sin(Math.toRadians(windDirDeg.toDouble())).toFloat()
        val len = h * 0.045f
        val tailLen = len * 0.6f
        canvas.save()
        canvas.translate(baseX, topY)
        val jitter = if (windMs > 8) sin(animTime * 9f) * 2f else 0f
        canvas.rotate(jitter)
        arrowPath.reset()
        arrowPath.moveTo(horizontal * len, -len * 0.18f)
        arrowPath.lineTo(horizontal * len * 0.55f, -len * 0.30f)
        arrowPath.lineTo(horizontal * len * 0.55f, -len * 0.06f)
        arrowPath.lineTo(-horizontal * tailLen, -len * 0.06f)
        arrowPath.lineTo(-horizontal * tailLen, -len * 0.34f)
        arrowPath.lineTo(-horizontal * tailLen * 1.35f, -len * 0.12f)
        arrowPath.lineTo(-horizontal * tailLen, len * 0.10f)
        arrowPath.lineTo(-horizontal * tailLen, -len * 0.02f)
        arrowPath.lineTo(horizontal * len * 0.55f, -len * 0.02f)
        arrowPath.lineTo(horizontal * len * 0.55f, len * 0.06f)
        arrowPath.close()
        canvas.drawPath(arrowPath, arrowPaint)
        canvas.restore()
    }
}
