package com.dsa.test03

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.LayoutInflater
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import java.util.Locale

/** 서버별 체크 기록: 가동률·응답 시간 통계 타일, 응답/리소스 추이 그래프, 최근 장애 구간. */
object HistoryDialog {

    fun show(
        activity: AppCompatActivity,
        serverName: String,
        history: List<HistorySample>
    ) {
        val view = LayoutInflater.from(activity).inflate(R.layout.dialog_history, null)
        val nameView = view.findViewById<TextView>(R.id.historyServerName)
        val statsView = view.findViewById<TextView>(R.id.historyStatsText)
        val uptimeValue = view.findViewById<TextView>(R.id.histUptimeValue)
        val uptimeSub = view.findViewById<TextView>(R.id.histUptimeSub)
        val avgValue = view.findViewById<TextView>(R.id.histAvgValue)
        val avgSub = view.findViewById<TextView>(R.id.histAvgSub)
        val maxValue = view.findViewById<TextView>(R.id.histMaxValue)
        val samplesValue = view.findViewById<TextView>(R.id.histSamplesValue)
        val latencyLegend = view.findViewById<TextView>(R.id.latencyLegend)
        val resourceLegend = view.findViewById<TextView>(R.id.resourceLegend)
        val latencySpark = view.findViewById<SparklineView>(R.id.latencySpark)
        val resourceSpark = view.findViewById<SparklineView>(R.id.resourceSpark)
        val incidentsView = view.findViewById<TextView>(R.id.historyIncidentsText)
        val closeButton = view.findViewById<View>(R.id.closeHistoryButton)

        nameView.text = serverName

        val stats = HistoryLogic.stats(history)
        if (history.isEmpty()) {
            uptimeValue.text = "—"
            uptimeSub.text = "기록 없음"
            avgValue.text = "—"
            avgSub.text = ""
            maxValue.text = "—"
            samplesValue.text = "0"
            statsView.text = "아직 기록이 없습니다.\n자동 갱신이 한 번 이상 지나면 추이가 여기에 쌓입니다."
        } else {
            val avg = stats.avgLatencyMs
            val max = stats.maxLatencyMs
            val period = if (stats.firstMs != null && stats.lastMs != null) {
                HistoryLogic.formatSpan(stats.lastMs!! - stats.firstMs!!)
            } else "0초"
            uptimeValue.text = String.format(Locale.US, "%.1f%%", stats.uptimePercent)
            uptimeValue.setTextColor(StatusLogic.uptimeColor(stats.uptimePercent))
            uptimeSub.text = "온라인 " + stats.onlineSamples + " / " + stats.samples
            avgValue.text = if (avg != null) String.format(Locale.US, "%.0fms", avg) else "—"
            avgSub.text = if (avg != null) "온라인 응답 기준" else "온라인 표본 없음"
            maxValue.text = if (max != null) max.toString() + "ms" else "—"
            samplesValue.text = stats.samples.toString()
            statsView.text = buildString {
                append("기간 ").append(HistoryLogic.formatClock(stats.firstMs!!))
                append(" ~ ").append(HistoryLogic.formatClock(stats.lastMs!!))
                append(" (").append(period).append(")")
                append(" · 가동률 등급 ").append(StatusLogic.levelLabel(StatusLogic.uptimeLevel(stats.uptimePercent)))
                if (stats.uptimePercent < 99.0) append(" (99% 이상 정상)")
            }
        }

        latencyLegend.text = styledLegend(
            listOf(
                Triple("● ", StatusLogic.COLOR_INFO, false),
                Triple("응답 시간  ", 0xFF9FB6DA.toInt(), false)
            )
        )

        resourceLegend.text = styledLegend(
            listOf(
                Triple("● CPU ", StatusLogic.COLOR_INFO, false),
                Triple("  ● 메모리 ", StatusLogic.COLOR_MEM, false),
                Triple("  ┆ 위험 " + StatusLogic.DANGER_THRESHOLD.toInt() + "%", StatusLogic.COLOR_DANGER, false)
            )
        )

        val latencies = HistoryLogic.latencySeries(history)
        if (latencies.isEmpty()) {
            latencySpark.visibility = View.GONE
        } else {
            latencySpark.visibility = View.VISIBLE
            latencySpark.setSeries(
                listOf(SparklineView.Series(latencies, StatusLogic.COLOR_INFO, fill = true))
            )
        }

        val cpu = HistoryLogic.cpuSeries(history)
        val mem = HistoryLogic.memSeries(history)
        val resourceSeries = ArrayList<SparklineView.Series>(2)
        if (cpu.isNotEmpty()) resourceSeries.add(SparklineView.Series(cpu, StatusLogic.COLOR_INFO, fill = true))
        if (mem.isNotEmpty()) resourceSeries.add(SparklineView.Series(mem, StatusLogic.COLOR_MEM, fill = false))
        if (resourceSeries.isEmpty()) {
            resourceSpark.visibility = View.GONE
        } else {
            resourceSpark.visibility = View.VISIBLE
            resourceSpark.setSeries(
                resourceSeries,
                maxValue = 100f,
                threshold = StatusLogic.DANGER_THRESHOLD.toFloat(),
                warnThreshold = StatusLogic.WARN_THRESHOLD.toFloat()
            )
        }

        val incidents = HistoryLogic.incidents(history)
        incidentsView.text = if (incidents.isEmpty()) {
            "기록된 오프라인 구간이 없습니다."
        } else {
            incidents.takeLast(8).reversed().joinToString("\n") { "• " + HistoryLogic.formatIncident(it) }
        }

        val dialog = AlertDialog.Builder(activity).setView(view).create()
        dialog.show()
        dialog.window?.let { w ->
            w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            val dm = activity.resources.displayMetrics
            w.setLayout((dm.widthPixels * 0.94f).toInt(), dm.heightPixels * 86 / 100)
        }
        closeButton.setOnClickListener { dialog.dismiss() }
    }

    private fun styledLegend(parts: List<Triple<String, Int, Boolean>>): CharSequence {
        val sb = SpannableStringBuilder()
        for ((text, color, bold) in parts) {
            val start = sb.length
            sb.append(text)
            sb.setSpan(ForegroundColorSpan(color), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (bold) {
                sb.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        return sb
    }
}
