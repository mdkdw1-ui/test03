package com.dsa.test03

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import kotlin.math.max

/**
 * 가벼운 스파크라인(추이 그래프) 뷰. 외부 라이브러리 없이 Canvas 로 그립니다.
 * - 단일/다중 시리즈(네트워크 수신·송신)
 * - 위험 임계치 점선
 * - 마지막 값 강조 점
 */
class SparklineView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    data class Series(
        val values: List<Float>,
        val color: Int,
        val fill: Boolean = false
    )

    private var series: List<Series> = emptyList()
    private var fixedMax: Float = 0f
    private var threshold: Float? = null
    private var warnThreshold: Float? = null
    private var autoMax: Float = 1f

    private val density = resources.displayMetrics.density
    private val pad = 4f * density

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.1f * density
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val baselinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        color = 0x333B5A8A
    }
    private val thresholdPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.1f * density
        color = 0xCCEF4444.toInt()
        pathEffect = DashPathEffect(floatArrayOf(4f * density, 3f * density), 0f)
    }
    private val warnPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.0f * density
        color = 0x99F59E0B.toInt()
        pathEffect = DashPathEffect(floatArrayOf(2.5f * density, 3f * density), 0f)
    }
    private val midGridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 0.8f * density
        color = 0x223B5A8A
    }
    private val path = Path()
    private val fillPath = Path()

    fun setSeries(
        newSeries: List<Series>,
        maxValue: Float = 0f,
        threshold: Float? = null,
        warnThreshold: Float? = null
    ) {
        val cleaned = ArrayList<Series>(newSeries.size)
        var maxSeen = 0f
        for (s in newSeries) {
            val vals = ArrayList<Float>(s.values.size)
            for (v in s.values) {
                if (v.isFinite() && v >= 0f) {
                    vals.add(v)
                    if (v > maxSeen) maxSeen = v
                }
            }
            if (vals.isNotEmpty()) cleaned.add(Series(vals, s.color, s.fill))
        }
        series = cleaned
        fixedMax = if (maxValue > 0f) maxValue else 0f
        this.threshold = threshold
        this.warnThreshold = warnThreshold
        autoMax = max(1f, maxSeen * 1.15f)
        contentDescription = if (cleaned.isEmpty()) null else "추이 그래프"
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desiredHeight = (38f * density).toInt() + paddingTop + paddingBottom
        val w = getDefaultSize(suggestedMinimumWidth, widthMeasureSpec)
        val h = resolveSize(desiredHeight, heightMeasureSpec)
        setMeasuredDimension(w, h)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val viewW = width.toFloat()
        val viewH = height.toFloat()
        if (viewW <= 1f || viewH <= 1f) return
        val left = pad + paddingLeft
        val right = viewW - pad - paddingRight
        val top = pad + paddingTop
        val bottom = viewH - pad - paddingBottom
        val usableW = right - left
        val usableH = bottom - top
        if (usableW <= 1f || usableH <= 1f) return

        // 바닥 기준선과 가운데 안내선
        canvas.drawLine(left, bottom, right, bottom, baselinePaint)
        val topValue = if (fixedMax > 0f) fixedMax else autoMax
        if (fixedMax > 0f) {
            val midY = bottom - usableH * 0.5f
            canvas.drawLine(left, midY, right, midY, midGridPaint)
        }

        // 임계치 점선 (0~100% 같은 고정 스케일에서만): 주의=앰버, 위험=레드
        val warnThr = warnThreshold
        if (warnThr != null && topValue > 0f && warnThr <= topValue) {
            val y = bottom - usableH * (warnThr / topValue).coerceIn(0f, 1f)
            canvas.drawLine(left, y, right, y, warnPaint)
        }
        val thr = threshold
        if (thr != null && topValue > 0f && thr <= topValue) {
            val y = bottom - usableH * (thr / topValue).coerceIn(0f, 1f)
            canvas.drawLine(left, y, right, y, thresholdPaint)
        }

        if (series.isEmpty()) return

        for (s in series) {
            val vals = s.values
            val n = vals.size
            val step = if (n > 1) usableW / (n - 1) else 0f
            path.rewind()

            if (s.fill) {
                fillPath.rewind()
                fillPath.moveTo(left, bottom)
            }
            var lastX = right
            var lastY = bottom
            for (i in 0 until n) {
                val x = if (n > 1) left + step * i else right
                val v = vals[i].coerceIn(0f, topValue)
                val y = bottom - usableH * (v / topValue)
                if (i == 0) {
                    path.moveTo(x, y)
                    if (s.fill) fillPath.lineTo(x, y)
                } else {
                    path.lineTo(x, y)
                    if (s.fill) fillPath.lineTo(x, y)
                }
                lastX = x
                lastY = y
            }
            if (n == 1) {
                // 표본이 하나면 같은 높이의 짧은 선으로 보여 줍니다.
                path.rewind()
                path.moveTo(left, lastY)
                path.lineTo(right, lastY)
                lastX = right
            }
            if (s.fill) {
                fillPath.lineTo(lastX, bottom)
                fillPath.close()
                fillPaint.shader = LinearGradient(
                    0f, top, 0f, bottom,
                    withAlpha(s.color, 90), withAlpha(s.color, 0),
                    Shader.TileMode.CLAMP
                )
                canvas.drawPath(fillPath, fillPaint)
            }
            linePaint.color = s.color
            canvas.drawPath(path, linePaint)

            // 마지막 값 강조 점: 진한 테두리 + 밝은 중심
            dotPaint.color = 0xDD0B1730.toInt()
            canvas.drawCircle(lastX, lastY, 4.0f * density, dotPaint)
            dotPaint.color = s.color
            canvas.drawCircle(lastX, lastY, 2.8f * density, dotPaint)
            dotPaint.color = 0xCCFFFFFF.toInt()
            canvas.drawCircle(lastX, lastY, 1.0f * density, dotPaint)
        }
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        (color and 0x00FFFFFF) or ((alpha.coerceIn(0, 255)) shl 24)

    companion object {
        fun alphaColor(color: Int, alpha: Float): Int =
            (color and 0x00FFFFFF) or ((alpha.coerceIn(0f, 1f) * 255f).toInt() shl 24)

        @Suppress("unused")
        fun blend(a: Int, b: Int, ratio: Float): Int {
            val r = ratio.coerceIn(0f, 1f)
            val ar = (Color.red(a) * (1 - r) + Color.red(b) * r).toInt()
            val ag = (Color.green(a) * (1 - r) + Color.green(b) * r).toInt()
            val ab = (Color.blue(a) * (1 - r) + Color.blue(b) * r).toInt()
            return Color.rgb(ar, ag, ab)
        }
    }
}
