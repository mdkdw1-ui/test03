package com.dsa.test03

import java.util.Locale

/**
 * 화면·알림·테스트가 함께 쓰는 순수 계산/표기 로직.
 * Android 프레임워크에 의존하지 않아 JVM 단위 테스트에서 그대로 검증합니다.
 */
object StatusLogic {

    const val WARN_THRESHOLD = 75.0
    const val DANGER_THRESHOLD = 90.0

    // 색상 상수 (ARGB). 리소스 없이 어댑터/스파크라인/알림에서 공용으로 씁니다.
    const val COLOR_OK = 0xFF22C55E.toInt()
    const val COLOR_WARN = 0xFFF59E0B.toInt()
    const val COLOR_DANGER = 0xFFEF4444.toInt()
    const val COLOR_INFO = 0xFF38BDF8.toInt()
    const val COLOR_MEM = 0xFFA78BFA.toInt()
    const val COLOR_TX = 0xFFF472B6.toInt()
    const val COLOR_MUTED = 0xFF7F96BF.toInt()
    const val COLOR_TEXT = 0xFFEAF2FF.toInt()

    enum class Level { OK, WARN, DANGER }

    fun levelOf(percent: Double): Level = when {
        percent >= DANGER_THRESHOLD -> Level.DANGER
        percent >= WARN_THRESHOLD -> Level.WARN
        else -> Level.OK
    }

    fun levelLabel(level: Level): String = when (level) {
        Level.OK -> "정상"
        Level.WARN -> "주의"
        Level.DANGER -> "위험"
    }

    fun levelColor(level: Level): Int = when (level) {
        Level.OK -> COLOR_OK
        Level.WARN -> COLOR_WARN
        Level.DANGER -> COLOR_DANGER
    }

    fun clampPercent(percent: Double): Double = when {
        percent.isNaN() -> 0.0
        percent < 0.0 -> 0.0
        percent > 100.0 -> 100.0
        else -> percent
    }

    fun formatPercent(value: Double): String =
        if (value.isNaN() || value.isInfinite()) "--" else String.format(Locale.US, "%.1f%%", value)

    fun metricSummary(percent: Double?): String? {
        if (percent == null || percent.isNaN()) return null
        val p = clampPercent(percent)
        return formatPercent(p) + " · " + levelLabel(levelOf(p))
    }

    /** 초당 바이트를 사람이 읽는 속도 문자열로. (1024 기준) */
    fun formatRate(bytesPerSec: Double): String {
        if (bytesPerSec.isNaN() || bytesPerSec.isInfinite() || bytesPerSec <= 0.0) return "0 B/s"
        return formatBytes(bytesPerSec) + "/s"
    }

    /** 바이트 크기를 사람이 읽는 문자열로. (1024 기준) */
    fun formatBytes(bytes: Double): String {
        if (bytes.isNaN() || bytes.isInfinite() || bytes <= 0.0) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB", "TB", "PB")
        var value = bytes
        var unit = 0
        while (value >= 1024.0 && unit < units.size - 1) {
            value /= 1024.0
            unit++
        }
        return if (unit == 0) {
            String.format(Locale.US, "%.0f %s", value, units[unit])
        } else {
            String.format(Locale.US, "%.1f %s", value, units[unit])
        }
    }

    /** 업타임(초)을 "3일 4시간 12분" 형태로. */
    fun formatUptime(seconds: Long): String {
        if (seconds <= 0) return "0분"
        val d = seconds / 86400
        val h = (seconds % 86400) / 3600
        val m = (seconds % 3600) / 60
        val sb = StringBuilder()
        if (d > 0) sb.append(d).append("일 ")
        if (h > 0) sb.append(h).append("시간 ")
        sb.append(m).append("분")
        return sb.toString().trim()
    }

    fun errorReason(error: String?): String {
        val raw = error?.trim().orEmpty()
        if (raw.isEmpty()) return "응답 없음"
        return when {
            raw == "HTTP 401" -> "토큰 불일치 (401)"
            raw.startsWith("HTTP 403") -> "접근 거부 (403)"
            raw.startsWith("HTTP 404") -> "경로 없음 (404)"
            raw.startsWith("HTTP ") -> "서버 오류 (" + raw.removePrefix("HTTP ") + ")"
            else -> raw
        }
    }

    /** 네트워크 예외를 짧은 한국어 이유로 바꿉니다. */
    fun sanitizeError(e: Throwable?): String? {
        if (e == null) return null
        val name = e.javaClass.simpleName
        return when (name) {
            "SocketTimeoutException" -> "응답 시간 초과"
            "UnknownHostException" -> "주소를 찾을 수 없음"
            "ConnectException" -> "연결 거부"
            "NoRouteToHostException" -> "호스트 경로 없음"
            "PortUnreachableException" -> "포트 응답 없음"
            "SSLException", "SSLHandshakeException", "SSLPeerUnverifiedException" -> "보안 연결 오류"
            "EOFException" -> "연결이 끊김"
            "MalformedURLException" -> "잘못된 주소"
            "IllegalArgumentException" -> "잘못된 요청"
            else -> e.message?.takeIf { it.isNotBlank() } ?: name
        }
    }

    private val ANSI_CSI = Regex("\u001B\\[[0-9;?]*[A-Za-z]")
    private val ANSI_BRACKET = Regex("\\[[0-9;]+m")
    private val ISO_PREFIX = Regex("^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(\\.\\d+)?Z?\\s*")
    private val WHITESPACE = Regex("\\s+")

    /** 카드 미리보기용: ANSI/시각 접두사 제거, 공백 정리, 길이 제한. */
    fun cleanLogLine(line: String, maxLength: Int = 120): String {
        var text = line.replace(ANSI_CSI, "").replace(ANSI_BRACKET, "")
        text = text.replace(ISO_PREFIX, "")
        text = text.replace(WHITESPACE, " ").trim()
        val limit = maxLength.coerceAtLeast(4)
        return if (text.length > limit) text.take(limit - 1) + "…" else text
    }

    /** 로그 뷰어용: ANSI만 제거하고 원문을 유지. */
    fun rawLogLine(line: String): String =
        line.replace(ANSI_CSI, "").replace(ANSI_BRACKET, "").trimEnd()

    fun describeService(rawName: String): String {
        val name = rawName.lowercase().removeSuffix(".service")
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

    fun serviceStateLabel(state: ServiceState): String = when {
        state.isFailed() -> "실패"
        state.isRunning() -> "실행 중"
        state.active.equals("activating", true) || state.sub.equals("auto-restart", true) -> "재시작 중"
        state.active.equals("inactive", true) || state.active.equals("deactivating", true) -> "중지"
        state.active.isNotBlank() -> state.active + if (state.sub.isNotBlank()) " · " + state.sub else ""
        else -> "알 수 없음"
    }

    fun serviceStateColor(state: ServiceState): Int = when {
        state.isFailed() -> COLOR_DANGER
        state.isRunning() -> COLOR_OK
        state.active.equals("activating", true) || state.sub.equals("auto-restart", true) -> COLOR_WARN
        else -> COLOR_MUTED
    }

    fun dockerStateLabel(container: DockerContainer): String = when {
        container.isRunning() -> "실행 중"
        container.state.equals("paused", true) -> "일시중지"
        container.state.equals("restarting", true) -> "재시작 중"
        container.state.equals("exited", true) || container.state.equals("dead", true) -> "중지됨"
        container.state.isNotBlank() -> container.state
        else -> "알 수 없음"
    }

    fun dockerStateColor(container: DockerContainer): Int = when {
        container.isRunning() -> COLOR_OK
        container.state.equals("restarting", true) || container.state.equals("paused", true) -> COLOR_WARN
        else -> COLOR_DANGER
    }

    fun endpointLabel(endpoint: EndpointCheck): String = when {
        endpoint.status > 0 -> "HTTP " + endpoint.status + " · " + endpoint.latencyMs + "ms"
        else -> "응답 없음"
    }

    // ---------- 로그 필터 ----------

    data class LogEntry(val source: String, val line: String)

    const val SOURCE_ALL = "전체"
    const val SOURCE_INSTANCE = "인스턴스"
    const val SOURCE_RECENT = "최근"

    /**
     * 최근 로그와 인스턴스 생성 로그를 합쳐 source/검색어로 거릅니다.
     * 대소문자 구분 없이 원문(cleanLogLine 적용 전)에서 검색합니다.
     */
    fun filterLogs(
        recent: List<String>,
        instance: List<String>,
        source: String,
        query: String
    ): List<LogEntry> {
        val q = query.trim().lowercase()
        val out = ArrayList<LogEntry>()
        fun addAll(lines: List<String>, label: String) {
            for (line in lines) {
                val raw = rawLogLine(line)
                if (raw.isBlank()) continue
                if (q.isNotEmpty() && !raw.lowercase().contains(q)) continue
                out.add(LogEntry(label, raw))
            }
        }
        when (source) {
            SOURCE_INSTANCE -> addAll(instance, SOURCE_INSTANCE)
            SOURCE_RECENT -> addAll(recent, SOURCE_RECENT)
            else -> {
                addAll(instance, SOURCE_INSTANCE)
                addAll(recent, SOURCE_RECENT)
            }
        }
        return out
    }

    fun formatLogEntries(entries: List<LogEntry>): String {
        val lines = ArrayList<String>(entries.size)
        for (entry in entries) {
            if (entry.source == SOURCE_ALL) lines.add(entry.line) else lines.add("[" + entry.source + "] " + entry.line)
        }
        return lines.joinToString("\n")
    }

    // ---------- 요약 ----------

    data class Summary(
        val total: Int,
        val checked: Int,
        val online: Int,
        val normal: Int,
        val warn: Int,
        val offline: Int,
        val checking: Int
    )

    fun summarize(statuses: List<ServerStatus?>): Summary {
        val total = statuses.size
        val checked = statuses.count { it != null }
        var online = 0
        var normal = 0
        var warn = 0
        var offline = 0
        for (s in statuses) {
            if (s == null) continue
            if (!s.online) {
                offline++
                continue
            }
            online++
            if (s.hasWarning()) warn++ else normal++
        }
        return Summary(total, checked, online, normal, warn, offline, total - checked)
    }

    fun summaryText(s: Summary): String = when {
        s.total == 0 -> "등록된 서버가 없습니다"
        s.checked < s.total -> "확인 중 · 온라인 " + s.online + " / " + s.total
        s.offline == s.total -> "● 모두 오프라인 · 0 / " + s.total
        s.warn == 0 && s.offline == 0 -> "● 모두 정상 · " + s.normal + " / " + s.total
        else -> "● 정상 " + s.normal + " · 주의 " + s.warn + " · 오프라인 " + s.offline
    }

    // ---------- 서버가 광고한 동작 + 파생 재시작 동작 ----------

    fun actionsFor(status: ServerStatus): List<ServerAction> {
        val explicit = status.actions.filter { it.id.isNotBlank() }
        val seen = explicit.map { it.id }.toHashSet()
        val out = ArrayList<ServerAction>(explicit)
        for (svc in status.serviceStates) {
            if (!svc.restartable) continue
            val id = "restart_service:" + svc.name
            if (seen.add(id)) {
                out.add(ServerAction(id = id, label = svc.name + " 재시작", kind = "restart_service", target = svc.name))
            }
        }
        for (c in status.docker) {
            if (!c.restartable) continue
            val id = "restart_container:" + c.name
            if (seen.add(id)) {
                out.add(ServerAction(id = id, label = c.name + " 재시작", kind = "restart_container", target = c.name))
            }
        }
        return out
    }
}
