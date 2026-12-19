package com.dsa.test03

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.LayoutInflater
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import java.util.Locale

/** 서버별 체크 기록: 가동률·응답 시간 통계, 응답/리소스 추이 그래프, 최근 장애 구간. */
object HistoryDialog {

    fun show(
        activity: AppCompatActivity,
        serverName: String,
        history: List<HistorySample>
    ) {
        val view = LayoutInflater.from(activity).inflate(R.layout.dialog_history, null)
        val nameView = view.findViewById<TextView>(R.id.historyServerName)
        val statsView = view.findViewById<TextView>(R.id.historyStatsText)
        val latencySpark = view.findViewById<SparklineView>(R.id.latencySpark)
        val resourceSpark = view.findViewById<SparklineView>(R.id.resourceSpark)
        val incidentsView = view.findViewById<TextView>(R.id.historyIncidentsText)
        val closeButton = view.findViewById<View>(R.id.closeHistoryButton)

        nameView.text = serverName

        val stats = HistoryLogic.stats(history)
        if (history.isEmpty()) {
            statsView.text = "아직 기록이 없습니다.\n자동 갱신이 한 번 이상 지나면 추이가 여기에 쌓입니다."
        } else {
            val avg = stats.avgLatencyMs
            val max = stats.maxLatencyMs
            val period = if (stats.firstMs != null && stats.lastMs != null) {
                HistoryLogic.formatSpan(stats.lastMs!! - stats.firstMs!!)
            } else "0초"
            statsView.text = buildString {
                append("표본 ").append(stats.samples).append("개 · 가동률 ")
                append(String.format(Locale.US, "%.1f%%", stats.uptimePercent))
                append(" (온라인 ").append(stats.onlineSamples).append(" / ").append(stats.samples).append(")")
                if (avg != null && max != null) {
                    append("\n평균 응답 ").append(String.format(Locale.US, "%.1f", avg)).append("ms")
                    append(" · 최대 ").append(max).append("ms")
                }
                if (stats.firstMs != null && stats.lastMs != null) {
                    append("\n기간 ").append(HistoryLogic.formatClock(stats.firstMs!!))
                    append(" ~ ").append(HistoryLogic.formatClock(stats.lastMs!!))
                    append(" (").append(period).append(")")
                }
            }
        }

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
            resourceSpark.setSeries(resourceSeries, maxValue = 100f, threshold = StatusLogic.DANGER_THRESHOLD.toFloat())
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
            w.setLayout((dm.widthPixels * 0.92f).toInt(), dm.heightPixels * 82 / 100)
        }
        closeButton.setOnClickListener { dialog.dismiss() }
    }
}
