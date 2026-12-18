package com.dsa.test03

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class ServerAdapter(
private val onRefresh: (ServerConfig) -> Unit,
private val onEdit: (ServerConfig) -> Unit,
private val onDelete: (ServerConfig) -> Unit
) : RecyclerView.Adapter<ServerAdapter.VH>() {

private var items: List<Pair<ServerConfig, ServerStatus?>> = emptyList()

fun submit(newItems: List<Pair<ServerConfig, ServerStatus?>>) {
items = newItems
notifyDataSetChanged()
}

override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
val v = LayoutInflater.from(parent.context)
.inflate(R.layout.item_server, parent, false)
return VH(v)
}

override fun onBindViewHolder(holder: VH, position: Int) {
val (config, status) = items[position]
holder.bind(config, status)
}

override fun getItemCount(): Int = items.size

inner class VH(itemView: View) : RecyclerView.ViewHolder(itemView) {
private val nameText = itemView.findViewById<TextView>(R.id.nameText)
private val statusBadge = itemView.findViewById<TextView>(R.id.statusBadge)
private val latencyText = itemView.findViewById<TextView>(R.id.latencyText)
private val uptimeText = itemView.findViewById<TextView>(R.id.uptimeText)
private val statsText = itemView.findViewById<TextView>(R.id.statsText)
private val servicesText = itemView.findViewById<TextView>(R.id.servicesText)
private val logsText = itemView.findViewById<TextView>(R.id.logsText)

fun bind(config: ServerConfig, status: ServerStatus?) {
nameText.text = config.name
itemView.findViewById<Button>(R.id.refreshButton)
.setOnClickListener { onRefresh(config) }
itemView.findViewById<Button>(R.id.editButton)
.setOnClickListener { onEdit(config) }
itemView.findViewById<Button>(R.id.deleteButton)
.setOnClickListener { onDelete(config) }

if (status == null) {
statusBadge.text = "조회 중"
statusBadge.setBackgroundResource(R.drawable.badge_checking)
latencyText.text = "응답 대기중..."
uptimeText.text = ""
statsText.text = ""
servicesText.text = ""
logsText.text = ""
return
}

if (status.online) {
statusBadge.text = "온라인"
statusBadge.setBackgroundResource(R.drawable.badge_online)
} else {
statusBadge.text = "오프라인"
statusBadge.setBackgroundResource(R.drawable.badge_offline)
}

latencyText.text = if (status.online) {
status.latencyMs.toString() + "ms"
} else {
val reason = when {
status.error == "HTTP 401" -> "토큰 불일치 (401)"
status.error != null -> status.error
else -> "응답 없음"
}
status.latencyMs.toString() + "ms · " + reason
}

uptimeText.text = status.uptimeSeconds?.let { "업타임 " + formatUptime(it) } ?: ""

val stats = mutableListOf<String>()
status.cpuPercent?.let { stats.add("CPU      " + bar(it) + " " + it + "%") }
status.memPercent?.let { stats.add("메모리  " + bar(it) + " " + it + "%") }
status.diskPercent?.let { stats.add("디스크  " + bar(it) + " " + it + "%") }
statsText.text = stats.joinToString("\n")

servicesText.text = if (status.services.isNotEmpty()) {
"실행 서비스\n" + status.services.take(8).joinToString("\n") { "· " + it.removeSuffix(".service") }
} else ""

logsText.text = if (status.logs.isNotEmpty()) {
"최근 로그\n" + status.logs.take(3).joinToString("\n") { cleanLog(it) }
} else ""
}
}

private fun bar(percent: Double): String {
val filled = (percent / 10).toInt().coerceIn(0, 10)
return "█".repeat(filled) + "░".repeat(10 - filled)
}

private fun cleanLog(line: String): String {
val noAnsi = line.replace(Regex("\u001B\\[[0-9;]*m"), "")
return if (noAnsi.length > 120) noAnsi.take(120) + "…" else noAnsi
}

private fun formatUptime(sec: Long): String {
val d = sec / 86400
val h = (sec % 86400) / 3600
val m = (sec % 3600) / 60
val sb = StringBuilder()
if (d > 0) sb.append(d).append("일 ")
if (h > 0) sb.append(h).append("시간 ")
sb.append(m).append("분")
return sb.toString().trim()
}
}
