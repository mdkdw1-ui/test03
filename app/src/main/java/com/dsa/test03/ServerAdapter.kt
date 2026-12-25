package com.dsa.test03

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import java.util.Locale
import kotlin.math.roundToInt

data class ServerRow(
    val config: ServerConfig,
    val status: ServerStatus?,
    val history: List<HistorySample>,
    val stats: HistoryStats
)

class ServerAdapter(
    private val onRefresh: (ServerConfig) -> Unit,
    private val onEdit: (ServerConfig) -> Unit,
    private val onDelete: (ServerConfig) -> Unit,
    private val onLogs: (ServerConfig, ServerStatus?) -> Unit,
    private val onHistory: (ServerConfig, List<HistorySample>) -> Unit,
    private val onAction: (ServerConfig, ServerAction) -> Unit
) : RecyclerView.Adapter<ServerAdapter.VH>() {

    private var items: List<ServerRow> = emptyList()

    fun submit(newItems: List<ServerRow>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_server, parent, false)
        return VH(v)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    inner class VH(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val card = itemView as MaterialCardView
        private val statusStrip = itemView.findViewById<View>(R.id.statusStrip)
        private val nameText = itemView.findViewById<TextView>(R.id.nameText)
        private val statusBadge = itemView.findViewById<TextView>(R.id.statusBadge)
        private val hostText = itemView.findViewById<TextView>(R.id.hostText)
        private val latencyText = itemView.findViewById<TextView>(R.id.latencyText)
        private val uptimeText = itemView.findViewById<TextView>(R.id.uptimeText)
        private val statsText = itemView.findViewById<TextView>(R.id.statsText)
        private val loadText = itemView.findViewById<TextView>(R.id.loadText)
        private val metricPanel = itemView.findViewById<View>(R.id.metricPanel)
        private val metricLegend = itemView.findViewById<TextView>(R.id.metricLegend)
        private val diagPanel = itemView.findViewById<View>(R.id.diagPanel)
        private val diagTitle = itemView.findViewById<TextView>(R.id.diagTitle)
        private val diagHint = itemView.findViewById<TextView>(R.id.diagHint)

        private val cpuRow = itemView.findViewById<View>(R.id.cpuRow)
        private val memRow = itemView.findViewById<View>(R.id.memRow)
        private val diskRow = itemView.findViewById<View>(R.id.diskRow)
        private val netRow = itemView.findViewById<View>(R.id.netRow)
        private val cpuValue = itemView.findViewById<TextView>(R.id.cpuValue)
        private val memValue = itemView.findViewById<TextView>(R.id.memValue)
        private val diskValue = itemView.findViewById<TextView>(R.id.diskValue)
        private val cpuBar = itemView.findViewById<GaugeBarView>(R.id.cpuBar)
        private val memBar = itemView.findViewById<GaugeBarView>(R.id.memBar)
        private val diskBar = itemView.findViewById<GaugeBarView>(R.id.diskBar)
        private val cpuSpark = itemView.findViewById<SparklineView>(R.id.cpuSpark)
        private val memSpark = itemView.findViewById<SparklineView>(R.id.memSpark)
        private val diskSpark = itemView.findViewById<SparklineView>(R.id.diskSpark)
        private val netSpark = itemView.findViewById<SparklineView>(R.id.netSpark)
        private val netRateText = itemView.findViewById<TextView>(R.id.netRateText)
        private val netTotalText = itemView.findViewById<TextView>(R.id.netTotalText)

        private val endpointsTitle = itemView.findViewById<TextView>(R.id.endpointsTitle)
        private val endpointsText = itemView.findViewById<TextView>(R.id.endpointsText)
        private val servicesTitle = itemView.findViewById<TextView>(R.id.servicesTitle)
        private val servicesSummary = itemView.findViewById<TextView>(R.id.servicesSummary)
        private val servicesText = itemView.findViewById<TextView>(R.id.servicesText)
        private val dockerTitle = itemView.findViewById<TextView>(R.id.dockerTitle)
        private val dockerText = itemView.findViewById<TextView>(R.id.dockerText)
        private val portsTitle = itemView.findViewById<TextView>(R.id.portsTitle)
        private val portsText = itemView.findViewById<TextView>(R.id.portsText)
        private val actionScroll = itemView.findViewById<View>(R.id.actionScroll)
        private val actionContainer = itemView.findViewById<LinearLayout>(R.id.actionContainer)

        private val logsTitle = itemView.findViewById<TextView>(R.id.logsTitle)
        private val logsText = itemView.findViewById<TextView>(R.id.logsText)

        private val density = itemView.resources.displayMetrics.density

        fun bind(row: ServerRow) {
            val config = row.config
            val status = row.status
            val history = row.history
            val stats = row.stats

            nameText.text = config.name
            hostText.text = config.host + ":" + config.port + config.path

            itemView.findViewById<View>(R.id.refreshButton).setOnClickListener { onRefresh(config) }
            itemView.findViewById<View>(R.id.editButton).setOnClickListener { onEdit(config) }
            itemView.findViewById<View>(R.id.deleteButton).setOnClickListener { onDelete(config) }
            itemView.findViewById<View>(R.id.logsButton).setOnClickListener { onLogs(config, status) }
            itemView.findViewById<View>(R.id.historyButton).setOnClickListener { onHistory(config, history) }
            itemView.findViewById<View>(R.id.copyButton).setOnClickListener {
                val sb = buildCopyText(config, status, stats)
                val cm = itemView.context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("server", sb))
                Toast.makeText(itemView.context, "복사했습니다", Toast.LENGTH_SHORT).show()
            }

            bindLegend()
            bindHistoryStats(stats)

            if (status == null) {
                bindChecking()
                return
            }

            val lookup = StatusLogic.actionsFor(status)
            // --- 상태별 색/문구 ---
            if (!status.online) {
                statusStrip.setBackgroundResource(R.drawable.strip_offline)
                statusBadge.text = "● 오프라인"
                statusBadge.setBackgroundResource(R.drawable.badge_offline)
                statusBadge.setTextColor(COLOR_BADGE_OFFLINE)
                card.strokeColor = Color.parseColor("#9F2A2A")
                card.strokeWidth = (1.5f * density).roundToInt()
                latencyText.text = StatusLogic.errorReason(status.error) + " · " + status.latencyMs + "ms"
                latencyText.setTextColor(COLOR_TEXT_DANGER)
                val diagnosis = StatusLogic.diagnose(status.error)
                diagPanel.visibility = View.VISIBLE
                diagTitle.text = "진단 · " + diagnosis.title
                diagHint.text = diagnosis.hint
            } else {
                val danger = status.hasDanger()
                val warn = !danger && (status.hasWarning() || status.hasFailedChecks())
                when {
                    danger -> {
                        statusStrip.setBackgroundResource(R.drawable.strip_offline)
                        statusBadge.text = "● 위험"
                        statusBadge.setBackgroundResource(R.drawable.badge_offline)
                        statusBadge.setTextColor(COLOR_BADGE_OFFLINE)
                        card.strokeColor = Color.parseColor("#9F2A2A")
                        card.strokeWidth = (1.5f * density).roundToInt()
                    }
                    warn -> {
                        statusStrip.setBackgroundResource(R.drawable.strip_warn)
                        statusBadge.text = "● 주의"
                        statusBadge.setBackgroundResource(R.drawable.badge_warn)
                        statusBadge.setTextColor(COLOR_BADGE_WARN)
                        card.strokeColor = Color.parseColor("#8A5A12")
                        card.strokeWidth = (1.5f * density).roundToInt()
                    }
                    else -> {
                        statusStrip.setBackgroundResource(R.drawable.strip_online)
                        statusBadge.text = "● 온라인"
                        statusBadge.setBackgroundResource(R.drawable.badge_online)
                        statusBadge.setTextColor(COLOR_BADGE_ONLINE)
                        card.strokeColor = Color.parseColor("#2A4168")
                        card.strokeWidth = density.roundToInt().coerceAtLeast(1)
                    }
                }
                diagPanel.visibility = View.GONE
                latencyText.text = "응답 " + status.latencyMs + "ms"
                latencyText.setTextColor(0xFFEAF2FF.toInt())
                uptimeText.text = status.uptimeSeconds?.let { "업타임 " + StatusLogic.formatUptime(it) } ?: ""
            }
            if (!status.online) uptimeText.text = ""

            // --- 추가 상세(코어/부하/RAM/디스크/스왑) ---
            val loadParts = ArrayList<String>(5)
            status.cpuCores?.let { loadParts.add(it.toString() + "코어") }
            if (status.loadAvg.isNotEmpty()) {
                loadParts.add("부하 " + status.loadAvg.joinToString(" / ") { String.format(Locale.US, "%.2f", it) })
            }
            if (status.memUsedMb != null && status.memTotalMb != null) {
                loadParts.add(String.format(Locale.US, "RAM %.0f / %.0f MB", status.memUsedMb, status.memTotalMb))
            }
            if (status.diskUsedGb != null && status.diskTotalGb != null) {
                loadParts.add(String.format(Locale.US, "디스크 %.1f / %.1f GB", status.diskUsedGb, status.diskTotalGb))
            }
            status.swapPercent?.let { loadParts.add("스왑 " + StatusLogic.formatPercent(it)) }
            if (loadParts.isEmpty()) {
                loadText.visibility = View.GONE
            } else {
                loadText.visibility = View.VISIBLE
                loadText.text = loadParts.joinToString(" · ")
            }

            // --- 리소스 계기판 ---
            val anyMetric = status.cpuPercent != null || status.memPercent != null || status.diskPercent != null ||
                status.netRxBps != null || status.netTxBps != null ||
                status.netRxTotal != null || status.netTxTotal != null
            metricPanel.visibility = if (status.online && anyMetric) View.VISIBLE else View.GONE

            val cpuHist = HistoryLogic.cpuSeries(history)
            val memHist = HistoryLogic.memSeries(history)
            val diskHist = HistoryLogic.diskSeries(history)
            bindMetric(cpuRow, cpuValue, cpuBar, cpuSpark, "CPU", status.cpuPercent, cpuHist)
            bindMetric(memRow, memValue, memBar, memSpark, "메모리", status.memPercent, memHist)
            bindMetric(diskRow, diskValue, diskBar, diskSpark, "디스크", status.diskPercent, diskHist)
            bindNetwork(status, history)

            // --- 엔드포인트 (실패한 것 먼저) ---
            val endpoints = StatusLogic.sortEndpoints(status.endpoints)
            if (status.online && endpoints.isNotEmpty()) {
                endpointsTitle.visibility = View.VISIBLE
                endpointsText.visibility = View.VISIBLE
                endpointsText.text = buildEndpointsText(endpoints)
            } else {
                endpointsTitle.visibility = View.GONE
                endpointsText.visibility = View.GONE
            }

            // --- 실행 서비스 (실패 → 재시작 중 → 실행 → 중지 순) ---
            val sortedServices = StatusLogic.sortServiceStates(status.serviceStates)
            val hasServices = status.online && (status.serviceStates.isNotEmpty() || status.services.isNotEmpty())
            if (hasServices) {
                servicesTitle.visibility = View.VISIBLE
                servicesSummary.visibility = View.VISIBLE
                servicesText.visibility = View.VISIBLE
                if (sortedServices.isNotEmpty()) {
                    val shownCount = minOf(sortedServices.size, MAX_SERVICES_SHOWN)
                    val summary = StatusLogic.serviceSummary(sortedServices)
                    servicesSummary.text = if (sortedServices.size > shownCount) {
                        summary + " · " + shownCount + "개 표시"
                    } else {
                        summary
                    }
                    servicesSummary.setTextColor(
                        if (sortedServices.any { it.isFailed() }) COLOR_TEXT_DANGER else COLOR_MUTED
                    )
                } else {
                    servicesSummary.text = "서비스 " + minOf(status.services.size, MAX_V1_SERVICES_SHOWN) + "개"
                    servicesSummary.setTextColor(COLOR_MUTED)
                }
                servicesText.text = buildServicesText(status, sortedServices)
            } else {
                servicesTitle.visibility = View.GONE
                servicesSummary.visibility = View.GONE
                servicesText.visibility = View.GONE
            }

            // --- Docker (재시작 중·비정상 먼저) ---
            if (status.online && status.docker.isNotEmpty()) {
                dockerTitle.visibility = View.VISIBLE
                dockerText.visibility = View.VISIBLE
                dockerText.text = buildDockerText(StatusLogic.sortDockerContainers(status.docker))
            } else {
                dockerTitle.visibility = View.GONE
                dockerText.visibility = View.GONE
            }

            // --- 포트 ---
            if (status.online && status.ports.isNotEmpty()) {
                portsTitle.visibility = View.VISIBLE
                portsText.visibility = View.VISIBLE
                portsText.text = buildPortsText(status.ports)
            } else {
                portsTitle.visibility = View.GONE
                portsText.visibility = View.GONE
            }

            // --- 원격 동작 ---
            actionContainer.removeAllViews()
            if (status.online && lookup.isNotEmpty()) {
                actionScroll.visibility = View.VISIBLE
                for (action in lookup) {
                    actionContainer.addView(buildActionButton(action, config))
                }
            } else {
                actionScroll.visibility = View.GONE
            }

            // --- 로그 미리보기 ---
            val hasInstance = status.instanceLogs.isNotEmpty()
            val hasRecent = status.logs.isNotEmpty()
            if (status.online && (hasInstance || hasRecent)) {
                logsTitle.visibility = View.VISIBLE
                logsText.visibility = View.VISIBLE
                val sb = StringBuilder()
                if (hasInstance) {
                    sb.append(status.instanceLogs.joinToString("\n") { StatusLogic.cleanLogLine(it) })
                }
                if (hasRecent) {
                    if (sb.isNotEmpty()) sb.append("\n\n최근 로그\n")
                    sb.append(status.logs.take(3).joinToString("\n") { StatusLogic.cleanLogLine(it) })
                }
                logsText.text = sb.toString()
            } else {
                logsTitle.visibility = View.GONE
                logsText.visibility = View.GONE
            }
        }

        /** 계기판 제목 옆에 주의·위험 임계치를 항상 보여 줍니다. */
        private fun bindLegend() {
            val sb = SpannableStringBuilder()
            appendStyled(sb, "▮", StatusLogic.COLOR_WARN, bold = false)
            appendStyled(sb, " 주의 " + StatusLogic.WARN_THRESHOLD.toInt() + "%  ", COLOR_MUTED, bold = false)
            appendStyled(sb, "▮", StatusLogic.COLOR_DANGER, bold = false)
            appendStyled(sb, " 위험 " + StatusLogic.DANGER_THRESHOLD.toInt() + "%", COLOR_MUTED, bold = false)
            metricLegend.text = sb
        }

        private fun bindChecking() {
            statusStrip.setBackgroundResource(R.drawable.strip_checking)
            statusBadge.text = "● 조회 중"
            statusBadge.setBackgroundResource(R.drawable.badge_checking)
            statusBadge.setTextColor(COLOR_BADGE_CHECKING)
            card.strokeColor = Color.parseColor("#2A4168")
            card.strokeWidth = density.roundToInt().coerceAtLeast(1)
            latencyText.text = "응답 대기중..."
            latencyText.setTextColor(0xFFBFD4FF.toInt())
            uptimeText.text = ""
            loadText.visibility = View.GONE
            diagPanel.visibility = View.GONE
            metricPanel.visibility = View.GONE
            endpointsTitle.visibility = View.GONE
            endpointsText.visibility = View.GONE
            servicesTitle.visibility = View.GONE
            servicesSummary.visibility = View.GONE
            servicesText.visibility = View.GONE
            dockerTitle.visibility = View.GONE
            dockerText.visibility = View.GONE
            portsTitle.visibility = View.GONE
            portsText.visibility = View.GONE
            actionScroll.visibility = View.GONE
            actionContainer.removeAllViews()
            logsTitle.visibility = View.GONE
            logsText.visibility = View.GONE
        }

        private fun bindHistoryStats(stats: HistoryStats) {
            if (stats.samples <= 0) {
                statsText.visibility = View.GONE
                return
            }
            statsText.visibility = View.VISIBLE
            val parts = ArrayList<String>(4)
            parts.add("최근 가동률 " + String.format(Locale.US, "%.1f%%", stats.uptimePercent))
            stats.avgLatencyMs?.let { parts.add("평균 " + String.format(Locale.US, "%.0fms", it)) }
            stats.maxLatencyMs?.let { parts.add("최대 " + it + "ms") }
            parts.add(stats.samples.toString() + "표본")
            statsText.text = parts.joinToString(" · ")
        }

        private fun bindMetric(
            row: View,
            valueView: TextView,
            barView: GaugeBarView,
            sparkView: SparklineView,
            label: String,
            percent: Double?,
            series: List<Float>
        ) {
            if (percent == null || percent.isNaN()) {
                row.visibility = View.GONE
                return
            }
            row.visibility = View.VISIBLE
            val p = StatusLogic.clampPercent(percent)
            val level = StatusLogic.levelOf(p)
            val color = StatusLogic.levelColor(level)
            valueView.text = StatusLogic.formatPercent(p) + " · " + StatusLogic.levelLabel(level)
            valueView.setTextColor(color)
            barView.setProgress(p.toFloat(), color)
            barView.contentDescription = label + " " + valueView.text
            if (series.isEmpty()) {
                sparkView.visibility = View.GONE
            } else {
                sparkView.visibility = View.VISIBLE
                sparkView.setSeries(
                    listOf(SparklineView.Series(series, color, fill = true)),
                    maxValue = 100f,
                    threshold = StatusLogic.DANGER_THRESHOLD.toFloat(),
                    warnThreshold = StatusLogic.WARN_THRESHOLD.toFloat()
                )
            }
        }

        private fun bindNetwork(status: ServerStatus, history: List<HistorySample>) {
            val hasNet = status.online && (
                status.netRxBps != null || status.netTxBps != null ||
                    status.netRxTotal != null || status.netTxTotal != null
                )
            if (!hasNet) {
                netRow.visibility = View.GONE
                return
            }
            netRow.visibility = View.VISIBLE
            val rx = status.netRxBps
            val tx = status.netTxBps
            if (rx != null || tx != null) {
                netRateText.visibility = View.VISIBLE
                netRateText.text = "↓ " + StatusLogic.formatRate(rx ?: 0.0) + "  ↑ " + StatusLogic.formatRate(tx ?: 0.0)
            } else {
                netRateText.visibility = View.GONE
            }
            val rxTotal = status.netRxTotal
            val txTotal = status.netTxTotal
            if (rxTotal != null || txTotal != null) {
                netTotalText.visibility = View.VISIBLE
                netTotalText.text = "누적 ↓ " + StatusLogic.formatBytes(rxTotal ?: 0.0) +
                    " · ↑ " + StatusLogic.formatBytes(txTotal ?: 0.0)
            } else {
                netTotalText.visibility = View.GONE
            }
            val rxHist = HistoryLogic.rxSeries(history)
            val txHist = HistoryLogic.txSeries(history)
            val series = ArrayList<SparklineView.Series>(2)
            if (rxHist.isNotEmpty()) series.add(SparklineView.Series(rxHist, StatusLogic.COLOR_INFO, fill = true))
            if (txHist.isNotEmpty()) series.add(SparklineView.Series(txHist, StatusLogic.COLOR_TX, fill = false))
            if (series.isEmpty()) {
                netSpark.visibility = View.GONE
            } else {
                netSpark.visibility = View.VISIBLE
                netSpark.setSeries(series)
            }
        }

        private fun buildActionButton(action: ServerAction, config: ServerConfig): View {
            val ctx = itemView.context
            val btn = MaterialButton(ctx)
            btn.text = (if (action.label.startsWith("↻")) "" else "↻ ") + action.label
            btn.textSize = 12.5f
            btn.isAllCaps = false
            btn.cornerRadius = (12f * density).roundToInt()
            btn.insetTop = 0
            btn.insetBottom = 0
            btn.minHeight = (40f * density).roundToInt()
            btn.minimumHeight = (40f * density).roundToInt()
            btn.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#1B3C61"))
            btn.setTextColor(Color.parseColor("#E6F4FF"))
            btn.strokeColor = ColorStateList.valueOf(Color.parseColor("#3B6EA8"))
            btn.strokeWidth = (1f * density).roundToInt()
            btn.setPadding((12f * density).roundToInt(), 0, (12f * density).roundToInt(), 0)
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = (8f * density).roundToInt() }
            btn.layoutParams = lp
            btn.setOnClickListener { onAction(config, action) }
            return btn
        }

        private fun buildEndpointsText(endpoints: List<EndpointCheck>): CharSequence {
            val sb = SpannableStringBuilder()
            endpoints.forEachIndexed { idx, ep ->
                if (idx > 0) sb.append("\n")
                appendDot(sb, if (ep.ok) StatusLogic.COLOR_OK else StatusLogic.COLOR_DANGER)
                appendStyled(sb, ep.name, StatusLogic.COLOR_TEXT, bold = true)
                sb.append("  ")
                appendStyled(
                    sb,
                    StatusLogic.endpointLabel(ep),
                    if (ep.ok) StatusLogic.COLOR_OK else StatusLogic.COLOR_DANGER,
                    bold = false
                )
            }
            return sb
        }

        private fun buildServicesText(status: ServerStatus, sortedServices: List<ServiceState>): CharSequence {
            val sb = SpannableStringBuilder()
            if (sortedServices.isNotEmpty()) {
                val shown = sortedServices.take(MAX_SERVICES_SHOWN)
                shown.forEachIndexed { idx, svc ->
                    if (idx > 0) sb.append("\n")
                    appendDot(sb, StatusLogic.serviceStateColor(svc))
                    appendStyled(sb, svc.name, StatusLogic.COLOR_TEXT, bold = true)
                    sb.append("  ")
                    appendStyled(sb, StatusLogic.serviceStateLabel(svc), StatusLogic.serviceStateColor(svc), bold = true)
                    val desc = svc.description.ifBlank { StatusLogic.describeService(svc.name) }
                    sb.append("\n   ")
                    appendStyled(sb, desc, StatusLogic.COLOR_MUTED, bold = false)
                }
                val overflow = sortedServices.size - shown.size
                if (overflow > 0) {
                    sb.append("\n")
                    appendStyled(sb, "… 외 " + overflow + "개 (전체 " + sortedServices.size + "개)", StatusLogic.COLOR_MUTED, bold = false)
                }
            } else {
                status.services.take(MAX_V1_SERVICES_SHOWN).forEachIndexed { idx, raw ->
                    if (idx > 0) sb.append("\n")
                    val name = raw.removeSuffix(".service")
                    appendStyled(sb, "• " + name, StatusLogic.COLOR_TEXT, bold = true)
                    sb.append("\n   ")
                    appendStyled(sb, StatusLogic.describeService(name), StatusLogic.COLOR_MUTED, bold = false)
                }
            }
            return sb
        }

        private fun buildDockerText(containers: List<DockerContainer>): CharSequence {
            val sb = SpannableStringBuilder()
            containers.take(MAX_CONTAINERS_SHOWN).forEachIndexed { idx, c ->
                if (idx > 0) sb.append("\n")
                appendDot(sb, StatusLogic.dockerStateColor(c))
                appendStyled(sb, c.name, StatusLogic.COLOR_TEXT, bold = true)
                sb.append("  ")
                appendStyled(sb, StatusLogic.dockerStateLabel(c), StatusLogic.dockerStateColor(c), bold = true)
                if (c.status.isNotBlank()) {
                    appendStyled(sb, " · " + c.status, StatusLogic.COLOR_MUTED, bold = false)
                }
                if (c.image.isNotBlank()) {
                    sb.append("\n   ")
                    appendStyled(sb, c.image, StatusLogic.COLOR_MUTED, bold = false)
                }
            }
            return sb
        }

        private fun buildPortsText(ports: List<ListeningPort>): String {
            return ports.take(MAX_PORTS_SHOWN).joinToString("  ·  ") { p ->
                val label = p.name.ifBlank { p.process }
                if (label.isBlank()) ":" + p.port else ":" + p.port + " " + label
            }
        }

        private fun buildCopyText(
            config: ServerConfig,
            status: ServerStatus?,
            stats: HistoryStats
        ): String {
            val sb = StringBuilder()
            sb.append(config.name).append(" ").append(config.host).append(":").append(config.port).append(config.path)
            if (stats.samples > 0) {
                sb.append("\n최근 가동률 ")
                    .append(String.format(Locale.US, "%.1f%%", stats.uptimePercent))
                    .append(" · ").append(stats.samples).append("표본")
            }
            if (status != null) {
                sb.append("\n").append(if (status.online) "온라인" else "오프라인").append(" · ").append(status.latencyMs).append("ms")
                if (!status.online) {
                    val d = StatusLogic.diagnose(status.error)
                    sb.append(" · ").append(d.title)
                    sb.append("\n진단: ").append(d.hint)
                }
                status.uptimeSeconds?.takeIf { status.online }?.let { sb.append("\n업타임 ").append(StatusLogic.formatUptime(it)) }
                status.cpuPercent?.let { sb.append("\nCPU ").append(StatusLogic.metricSummary(it)) }
                status.memPercent?.let { sb.append("\n메모리 ").append(StatusLogic.metricSummary(it)) }
                status.diskPercent?.let { sb.append("\n디스크 ").append(StatusLogic.metricSummary(it)) }
                if (status.netRxBps != null || status.netTxBps != null) {
                    sb.append("\n네트워크 ↓ ").append(StatusLogic.formatRate(status.netRxBps ?: 0.0))
                        .append(" ↑ ").append(StatusLogic.formatRate(status.netTxBps ?: 0.0))
                }
                if (status.loadAvg.isNotEmpty()) {
                    sb.append("\n부하 ").append(status.loadAvg.joinToString(" / ") { String.format(Locale.US, "%.2f", it) })
                }
                if (status.endpoints.isNotEmpty()) {
                    sb.append("\n\n[엔드포인트]")
                    StatusLogic.sortEndpoints(status.endpoints).forEach {
                        sb.append("\n").append(if (it.ok) "● " else "○ ").append(it.name).append(" · ").append(StatusLogic.endpointLabel(it))
                    }
                }
                if (status.serviceStates.isNotEmpty()) {
                    sb.append("\n\n[서비스] ").append(StatusLogic.serviceSummary(status.serviceStates))
                    StatusLogic.sortServiceStates(status.serviceStates).forEach {
                        sb.append("\n● ").append(it.name).append(" · ").append(StatusLogic.serviceStateLabel(it))
                    }
                }
                if (status.docker.isNotEmpty()) {
                    sb.append("\n\n[Docker]")
                    StatusLogic.sortDockerContainers(status.docker).forEach {
                        sb.append("\n● ").append(it.name).append(" · ").append(StatusLogic.dockerStateLabel(it))
                            .append(if (it.status.isNotBlank()) " · " + it.status else "")
                    }
                }
                if (status.ports.isNotEmpty()) {
                    sb.append("\n\n[포트]\n").append(buildPortsText(status.ports))
                }
                val previewLines = ArrayList<String>()
                status.instanceLogs.take(5).forEach { previewLines.add(StatusLogic.cleanLogLine(it)) }
                status.logs.take(3).forEach { previewLines.add(StatusLogic.cleanLogLine(it)) }
                if (previewLines.isNotEmpty()) sb.append("\n\n").append(previewLines.joinToString("\n"))
            }
            return sb.toString()
        }

        private fun appendDot(sb: SpannableStringBuilder, color: Int) {
            val start = sb.length
            sb.append("● ")
            sb.setSpan(ForegroundColorSpan(color), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }

        private fun appendStyled(sb: SpannableStringBuilder, text: String, color: Int, bold: Boolean) {
            val start = sb.length
            sb.append(text)
            val end = sb.length
            if (end > start) {
                sb.setSpan(ForegroundColorSpan(color), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                if (bold) {
                    sb.setSpan(StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
        }
    }

    companion object {
        private const val MAX_SERVICES_SHOWN = 10
        private const val MAX_V1_SERVICES_SHOWN = 8
        private const val MAX_CONTAINERS_SHOWN = 10
        private const val MAX_PORTS_SHOWN = 20

        private val COLOR_MUTED = 0xFF8FA9CF.toInt()
        private val COLOR_BADGE_ONLINE = 0xFFA7F3D0.toInt()
        private val COLOR_BADGE_WARN = 0xFFFDE68A.toInt()
        private val COLOR_BADGE_OFFLINE = 0xFFFECACA.toInt()
        private val COLOR_BADGE_CHECKING = 0xFFBFDBFE.toInt()
        private val COLOR_TEXT_DANGER = 0xFFFCA5A5.toInt()
    }
}
