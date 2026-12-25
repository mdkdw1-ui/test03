package com.dsa.test03

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View

/**
 * 임계치 눈금이 있는 가벼운 게이지 바.
 * LinearProgressIndicator 대신 Canvas 로 직접 그려 주의(75%)·위험(90%) 눈금을 항상 보여 줍니다.
 */
class GaugeBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val density = resources.displayMetrics.density
    private val barHeight = 10f * density

    private var progress: Float = 0f
    private var fillColor: Int = StatusLogic.COLOR_OK
    private var warnThreshold: Float = StatusLogic.WARN_THRESHOLD.toFloat()
    private var dangerThreshold: Float = StatusLogic.DANGER_THRESHOLD.toFloat()

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF1B2B49.toInt()
        style = Paint.Style.FILL
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.4f * density
        strokeCap = Paint.Cap.ROUND
        color = 0xCCEAF2FF.toInt()
    }
    private val rect = RectF()

    fun setProgress(percent: Float, color: Int) {
        val p = if (percent.isNaN()) 0f else percent.coerceIn(0f, 100f)
        contentDescription = "게이지 " + String.format(java.util.Locale.US, "%.1f%%", p)
        if (p == progress && color == fillColor) return
        progress = p
        fillColor = color
        invalidate()
    }

    fun setThresholds(warn: Float, danger: Float) {
        warnThreshold = warn.coerceIn(0f, 100f)
        dangerThreshold = danger.coerceIn(0f, 100f)
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desiredHeight = (barHeight + 6f * density).toInt() + paddingTop + paddingBottom
        val w = getDefaultSize(suggestedMinimumWidth, widthMeasureSpec)
        val h = resolveSize(desiredHeight, heightMeasureSpec)
        setMeasuredDimension(w, h)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val left = paddingLeft.toFloat()
        val right = width.toFloat() - paddingRight
        val usableW = right - left
        if (usableW <= 1f) return
        val centerY = height / 2f
        val top = centerY - barHeight / 2f
        val bottom = centerY + barHeight / 2f
        val radius = barHeight / 2f

        rect.set(left, top, right, bottom)
        canvas.drawRoundRect(rect, radius, radius, trackPaint)

        val fillRight = left + usableW * (progress / 100f)
        if (fillRight > left + 0.5f) {
            rect.set(left, top, fillRight, bottom)
            fillPaint.shader = LinearGradient(
                left, 0f, maxOf(fillRight, left + 1f), 0f,
                withAlpha(fillColor, 150), fillColor,
                Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(rect, radius, radius, fillPaint)
        }

        // 임계치 눈금: 바 위를 가로지르는 짧은 세로선
        val tickTop = top - 2f * density
        val tickBottom = bottom + 2f * density
        for (t in floatArrayOf(warnThreshold, dangerThreshold)) {
            val x = left + usableW * (t / 100f)
            canvas.drawLine(x, tickTop, x, tickBottom, tickPaint)
        }
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        (color and 0x00FFFFFF) or ((alpha.coerceIn(0, 255)) shl 24)
}
