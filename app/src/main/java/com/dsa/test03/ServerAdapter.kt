package com.dsa.test03

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.widget.TextView
import android.widget.Toast
import com.google.android.material.progressindicator.LinearProgressIndicator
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
private val hostText = itemView.findViewById<TextView>(R.id.hostText)
private val cpuRow = itemView.findViewById<View>(R.id.cpuRow)
private val memRow = itemView.findViewById<View>(R.id.memRow)
private val diskRow = itemView.findViewById<View>(R.id.diskRow)
private val cpuValue = itemView.findViewById<TextView>(R.id.cpuValue)
private val memValue = itemView.findViewById<TextView>(R.id.memValue)
private val diskValue = itemView.findViewById<TextView>(R.id.diskValue)
private val cpuBar = itemView.findViewById<LinearProgressIndicator>(R.id.cpuBar)
private val memBar = itemView.findViewById<LinearProgressIndicator>(R.id.memBar)
private val diskBar = itemView.findViewById<LinearProgressIndicator>(R.id.diskBar)
private val servicesTitle = itemView.findViewById<TextView>(R.id.servicesTitle)
private val logsTitle = itemView.findViewById<TextView>(R.id.logsTitle)
private val servicesText = itemView.findViewById<TextView>(R.id.servicesText)
private val logsText = itemView.findViewById<TextView>(R.id.logsText)

fun bind(config: ServerConfig, status: ServerStatus?) {
nameText.text = config.name
hostText.text = config.host + ":" + config.port + config.path
itemView.findViewById<Button>(R.id.refreshButton)
.setOnClickListener { onRefresh(config) }
itemView.findViewById<Button>(R.id.editButton)
.setOnClickListener { onEdit(config) }
itemView.findViewById<Button>(R.id.deleteButton)
.setOnClickListener { onDelete(config) }
itemView.findViewById<Button>(R.id.copyButton)
.setOnClickListener {
val sb = StringBuilder()
sb.append(config.name).append(" ").append(config.host).append(":").append(config.port).append(config.path)
if (status != null) {
sb.append("\n").append(if (status.online) "온라인" else "오프라인").append(" · ").append(status.latencyMs).append("ms")
status.cpuPercent?.let { sb.append("\nCPU ").append(it).append("%") }
status.memPercent?.let { sb.append("\n메모리 ").append(it).append("%") }
status.diskPercent?.let { sb.append("\n디스크 ").append(it).append("%") }
if (servicesText.text.isNotBlank()) sb.append("\n\n").append(servicesText.text)
if (logsText.text.isNotBlank()) sb.append("\n\n").append(logsText.text)
}
val cm = itemView.context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
cm.setPrimaryClip(ClipData.newPlainText("server", sb.toString()))
Toast.makeText(itemView.context, "복사했습니다", Toast.LENGTH_SHORT).show()
}

if (status == null) {
statusBadge.text = "● 조회 중"
statusBadge.setBackgroundResource(R.drawable.badge_checking)
latencyText.text = "응답 대기중..."
uptimeText.text = ""
cpuRow.visibility = View.GONE
memRow.visibility = View.GONE
diskRow.visibility = View.GONE
servicesTitle.visibility = View.GONE
servicesText.visibility = View.GONE
logsTitle.visibility = View.GONE
logsText.visibility = View.GONE
return
}

if (status.online) {
statusBadge.text = "● 온라인"
statusBadge.setBackgroundResource(R.drawable.badge_online)
} else {
statusBadge.text = "● 오프라인"
statusBadge.setBackgroundResource(R.drawable.badge_offline)
}

latencyText.text = if (status.online) {
"응답 " + status.latencyMs.toString() + "ms"
} else {
val reason = when {
status.error == "HTTP 401" -> "토큰 불일치 (401)"
status.error != null -> status.error
else -> "응답 없음"
}
status.latencyMs.toString() + "ms · " + reason
}

uptimeText.text = status.uptimeSeconds?.let { "업타임 " + formatUptime(it) } ?: ""

bindMetric(cpuRow, cpuValue, cpuBar, status.cpuPercent)
bindMetric(memRow, memValue, memBar, status.memPercent)
bindMetric(diskRow, diskValue, diskBar, status.diskPercent)

servicesTitle.visibility = if (status.services.isNotEmpty()) View.VISIBLE else View.GONE
servicesText.visibility = if (status.services.isNotEmpty()) View.VISIBLE else View.GONE
servicesText.text = if (status.services.isNotEmpty()) {
status.services.take(8).joinToString("\n") {
val name = it.removeSuffix(".service")
"• " + name + "\n   " + describeService(name)
}
} else ""

logsTitle.text = if (status.instanceLogs.isNotEmpty()) "인스턴스 생성 시도 로그" else "최근 로그"
val hasLogs = status.instanceLogs.isNotEmpty() || status.logs.isNotEmpty()
logsTitle.visibility = if (hasLogs) View.VISIBLE else View.GONE
logsText.visibility = if (hasLogs) View.VISIBLE else View.GONE
logsText.text = if (status.instanceLogs.isNotEmpty()) {
status.instanceLogs.joinToString("\n") { cleanLog(it) } +
if (status.logs.isNotEmpty()) "\n\n최근 로그\n" + status.logs.take(3).joinToString("\n") { cleanLog(it) } else ""
} else if (status.logs.isNotEmpty()) {
status.logs.take(3).joinToString("\n") { cleanLog(it) }
} else ""
}
}

private fun bindMetric(row: View, value: TextView, barView: LinearProgressIndicator, percent: Double?) {
if (percent == null) { row.visibility = View.GONE; return }
row.visibility = View.VISIBLE
val p = percent.coerceIn(0.0, 100.0)
value.text = String.format(java.util.Locale.US, "%.1f%% · %s", p, level(p))
barView.progress = p.toInt()
barView.setIndicatorColor(when {
p >= 90 -> Color.parseColor("#C62828")
p >= 75 -> Color.parseColor("#E65100")
else -> Color.parseColor("#12805C")
})
}

private fun bar(percent: Double): String {
val filled = (percent / 10).toInt().coerceIn(0, 10)
return "█".repeat(filled) + "░".repeat(10 - filled)
}

private fun level(percent: Double): String = when {
percent >= 90 -> "위험"
percent >= 75 -> "주의"
else -> "정상"
}

private fun describeService(rawName: String): String {
val name = rawName.lowercase()
val known = mapOf(
"royal2" to "내 프로그램 · 로얄매치 도우미 서버",
"myapi" to "내 프로그램 · MyPlayer 서버",
"innertube-service" to "내 프로그램 · MyPlayer 유튜브 연결",
"innertube" to "내 프로그램 · MyPlayer 유튜브 연결",
"oracle-status" to "내 프로그램 · 이 앱의 서버 상태 조회",
"server-health" to "내 프로그램 · 서버 상태 점검과 알림",
"docker" to "컨테이너 실행과 관리",
"containerd" to "도커 컨테이너 실행 기반",
"dnsmasq" to "DNS 이름 풀이와 주소 배정",
"fail2ban" to "로그인 공격 IP 자동 차단",
"fleet-telemetry" to "서버 모니터링 정보 전송",
"iscsid" to "iSCSI 네트워크 디스크 연결",
"rpcbind" to "RPC 서비스 연결 중개",
"ssh" to "SSH 원격 접속",
"sshd" to "SSH 원격 접속",
"cron" to "정해진 시간에 작업 실행",
"nginx" to "웹 서버",
"apache2" to "웹 서버",
"mysql" to "데이터베이스",
"mariadb" to "데이터베이스",
"postgresql" to "데이터베이스",
"redis-server" to "캐시 데이터베이스",
"mongodb" to "데이터베이스",
"ufw" to "방화벽",
"dbus" to "프로그램끼리 메시지 전달",
"systemd-journald" to "시스템 로그 기록",
"systemd-logind" to "로그인 세션 관리",
"systemd-udevd" to "장치 인식과 관리",
"systemd-networkd" to "네트워크 연결 관리",
"systemd-resolved" to "DNS 이름 풀이",
"snapd" to "Snap 프로그램 관리",
"rsyslog" to "시스템 로그 기록",
"unattended-upgrades" to "보안 업데이트 자동 설치",
"multipathd" to "디스크 다중 경로 관리",
"oracle-cloud-agent" to "오라클 클라우드 관리 에이전트",
"tailscaled" to "Tailscale 가상 네트워크",
"openvpn" to "VPN 연결",
"postfix" to "메일 발송",
"dovecot" to "메일 수신",
"php-fpm" to "PHP 웹 프로그램 실행"
)
known[name]?.let { return it }
return when {
name.contains("health") -> "상태 점검 프로그램"
name.contains("status") -> "상태 조회 프로그램"
name.contains("telemetry") -> "모니터링 정보 전송"
name.contains("agent") -> "관리 에이전트"
name.contains("proxy") -> "연결 중개 프로그램"
name.contains("backup") -> "백업 프로그램"
else -> "설명 없음 · 직접 설치했거나 시스템 프로그램"
}
}

private fun cleanLog(line: String): String {
var text = line.replace(Regex("\u001B\\[[0-9;]*[A-Za-z]"), "")
text = text.replace(Regex("\\[[0-9;]*m"), "")
text = text.replace(Regex("^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(\\.\\d+)?Z?\\s*"), "")
text = text.replace(Regex("\\s+"), " ").trim()
return if (text.length > 100) text.take(100) + "…" else text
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
