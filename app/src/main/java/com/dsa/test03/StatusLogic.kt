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
            raw.startsWith("HTTP 429") -> "요청 과다 (429)"
            raw == "HTTP 408" -> "응답 시간 초과"
            raw.startsWith("HTTP ") -> "서버 오류 (" + raw.removePrefix("HTTP ") + ")"
            else -> raw
        }
    }

    /** 연결 단계에서 시간이 다한 것인지, 연결 후 응답을 기다리다 다한 것인지 구분합니다. */
    private fun isConnectTimeout(e: Throwable): Boolean {
        val msg = e.message?.lowercase(Locale.US) ?: return false
        return msg.contains("connect timed out") || msg.contains("failed to connect") || msg.startsWith("connect")
    }

    /** 네트워크 예외를 짧은 한국어 이유로 바꿉니다. */
    fun sanitizeError(e: Throwable?): String? {
        if (e == null) return null
        val name = e.javaClass.simpleName
        return when (name) {
            "SocketTimeoutException" -> if (isConnectTimeout(e)) "연결 시간 초과" else "응답 시간 초과"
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

    // ---------- 연결 실패 진단 ----------

    enum class DiagnosisKind {
        TIMEOUT, CONNECT_TIMEOUT, REFUSED, DNS, NETWORK, SSL, DISCONNECTED,
        AUTH, FORBIDDEN, NOT_FOUND, SERVER_ERROR, BAD_REQUEST, UNKNOWN
    }

    /** 실패 이유(제목)와 사용자가 다음에 확인할 일(힌트). */
    data class Diagnosis(val kind: DiagnosisKind, val title: String, val hint: String)

    fun diagnose(error: String?): Diagnosis {
        val reason = errorReason(error)
        val kind = when {
            reason == "응답 시간 초과" -> DiagnosisKind.TIMEOUT
            reason == "연결 시간 초과" -> DiagnosisKind.CONNECT_TIMEOUT
            reason == "연결 거부" -> DiagnosisKind.REFUSED
            reason == "주소를 찾을 수 없음" -> DiagnosisKind.DNS
            reason == "호스트 경로 없음" || reason == "포트 응답 없음" -> DiagnosisKind.NETWORK
            reason == "보안 연결 오류" -> DiagnosisKind.SSL
            reason == "연결이 끊김" -> DiagnosisKind.DISCONNECTED
            reason == "토큰 불일치 (401)" -> DiagnosisKind.AUTH
            reason == "접근 거부 (403)" -> DiagnosisKind.FORBIDDEN
            reason == "경로 없음 (404)" -> DiagnosisKind.NOT_FOUND
            reason.startsWith("서버 오류") || reason.startsWith("요청 과다") -> DiagnosisKind.SERVER_ERROR
            reason == "잘못된 주소" || reason == "잘못된 요청" -> DiagnosisKind.BAD_REQUEST
            else -> DiagnosisKind.UNKNOWN
        }
        val hint = when (kind) {
            DiagnosisKind.TIMEOUT -> "서버와 연결은 됐지만 제때 응답하지 않았습니다. 서버 부하나 oracle-status가 멈추지 않았는지 확인하세요."
            DiagnosisKind.CONNECT_TIMEOUT -> "서버 주소·포트로 연결하지 못했습니다. 서버가 켜져 있는지, 보안 그룹·방화벽에서 포트가 열려 있는지 확인하세요."
            DiagnosisKind.REFUSED -> "이 주소·포트에서 응답을 거부했습니다. 서버에서 oracle-status가 실행 중인지 확인하세요."
            DiagnosisKind.DNS -> "주소(도메인)를 찾을 수 없습니다. 서버 주소의 철자와 DNS 설정을 확인하세요."
            DiagnosisKind.NETWORK -> "서버로 가는 네트워크 경로가 없습니다. 폰의 인터넷 연결(와이파이·데이터)을 확인하세요."
            DiagnosisKind.SSL -> "보안 연결을 맺지 못했습니다. 주소와 인증서 설정을 확인하세요."
            DiagnosisKind.DISCONNECTED -> "응답을 받는 도중 연결이 끊겼습니다. 잠시 후 다시 확인해 주세요."
            DiagnosisKind.AUTH -> "토큰이 서버 스크립트의 TOKEN 값과 다릅니다. 서버를 수정해 토큰을 맞추세요."
            DiagnosisKind.FORBIDDEN -> "서버가 이 요청을 거부했습니다. 방화벽이나 IP 허용 목록을 확인하세요."
            DiagnosisKind.NOT_FOUND -> "상태 조회 경로를 찾을 수 없습니다. 경로(기본 /status)를 확인하세요."
            DiagnosisKind.SERVER_ERROR -> "서버 스크립트가 오류를 냈습니다. 서버에서 oracle-status 로그를 확인하세요."
            DiagnosisKind.BAD_REQUEST -> "서버 주소 형식이 올바르지 않습니다. 주소와 포트를 확인하세요."
            DiagnosisKind.UNKNOWN -> "서버가 켜져 있고 oracle-status가 실행 중인지 확인하세요."
        }
        return Diagnosis(kind, reason, hint)
    }

    /** 서버 편집 화면의 연결 테스트 결과 문구. */
    fun connectionTestText(status: ServerStatus): String {
        if (!status.online) {
            val d = diagnose(status.error)
            return "연결 실패 · " + d.title + "\n" + d.hint
        }
        val sb = StringBuilder("연결 성공 · 응답 ").append(status.latencyMs).append("ms")
        val metrics = ArrayList<String>(3)
        status.cpuPercent?.let { metrics.add("CPU " + formatPercent(it)) }
        status.memPercent?.let { metrics.add("메모리 " + formatPercent(it)) }
        status.diskPercent?.let { metrics.add("디스크 " + formatPercent(it)) }
        if (metrics.isNotEmpty()) {
            sb.append(" · ").append(metrics.joinToString(" · "))
            sb.append("\n서버 스크립트 v").append(status.scriptVersion).append(" 응답")
        } else {
            sb.append("\n기본 상태 응답을 받았습니다 (지표 없음 · v1 스크립트일 수 있음)")
        }
        return sb.toString()
    }

    // ---------- 로그 레벨 ----------

    enum class LogLevel(val label: String) { ERROR("오류"), WARN("경고"), INFO("정보"), DEBUG("디버그"), OTHER("기타") }

    const val COLOR_LOG_ERROR = 0xFFFCA5A5.toInt()
    const val COLOR_LOG_WARN = 0xFFFCD34D.toInt()
    const val COLOR_LOG_INFO = 0xFFA7F3D0.toInt()
    const val COLOR_LOG_DEBUG = 0xFF9FB6DA.toInt()
    const val COLOR_LOG_OTHER = 0xFFC9F7D4.toInt()

    private val LEVEL_ERROR = Regex("\\b(error|err|fatal|critical|exception|traceback|failed|failure|panic)\\b", RegexOption.IGNORE_CASE)
    private val LEVEL_WARN = Regex("\\b(warn|warning|wrn)\\b", RegexOption.IGNORE_CASE)
    private val LEVEL_INFO = Regex("\\b(info|notice)\\b", RegexOption.IGNORE_CASE)
    private val LEVEL_DEBUG = Regex("\\b(debug|trace|verbose|dbg)\\b", RegexOption.IGNORE_CASE)

    fun logLevel(line: String): LogLevel {
        val text = rawLogLine(line)
        if (text.isBlank()) return LogLevel.OTHER
        return when {
            LEVEL_ERROR.containsMatchIn(text) -> LogLevel.ERROR
            LEVEL_WARN.containsMatchIn(text) -> LogLevel.WARN
            LEVEL_INFO.containsMatchIn(text) -> LogLevel.INFO
            LEVEL_DEBUG.containsMatchIn(text) -> LogLevel.DEBUG
            else -> LogLevel.OTHER
        }
    }

    fun logLevelColor(level: LogLevel): Int = when (level) {
        LogLevel.ERROR -> COLOR_LOG_ERROR
        LogLevel.WARN -> COLOR_LOG_WARN
        LogLevel.INFO -> COLOR_LOG_INFO
        LogLevel.DEBUG -> COLOR_LOG_DEBUG
        LogLevel.OTHER -> COLOR_LOG_OTHER
    }

    fun logLevelCounts(entries: List<LogEntry>): Map<LogLevel, Int> {
        val counts = LinkedHashMap<LogLevel, Int>()
        for (l in LogLevel.values()) counts[l] = 0
        for (e in entries) {
            val lv = logLevel(e.line)
            counts[lv] = (counts[lv] ?: 0) + 1
        }
        return counts
    }

    /** 로그 레벨 요약: "오류 2 · 경고 1" (0인 항목은 생략). */
    fun logLevelSummary(entries: List<LogEntry>): String {
        val counts = logLevelCounts(entries)
        val parts = ArrayList<String>(3)
        for (lv in listOf(LogLevel.ERROR, LogLevel.WARN, LogLevel.INFO)) {
            val n = counts[lv] ?: 0
            if (n > 0) parts.add(lv.label + " " + n)
        }
        return parts.joinToString(" · ")
    }

    // ---------- 서비스·Docker·엔드포인트 정렬 ----------

    fun servicePriority(state: ServiceState): Int = when {
        state.isFailed() -> 0
        state.isRestarting() -> 1
        state.isRunning() -> 2
        state.isStopped() -> 3
        else -> 4
    }

    fun sortServiceStates(states: List<ServiceState>): List<ServiceState> =
        states.sortedWith(compareBy<ServiceState>({ servicePriority(it) }, { it.name.lowercase(Locale.US) }))

    fun serviceSummary(states: List<ServiceState>): String {
        if (states.isEmpty()) return ""
        val failed = states.count { it.isFailed() }
        val restarting = states.count { it.isRestarting() }
        val running = states.count { it.isRunning() }
        val stopped = states.count { it.isStopped() && !it.isFailed() && !it.isRestarting() }
        val other = states.size - failed - restarting - running - stopped
        val parts = ArrayList<String>(6)
        parts.add("서비스 " + states.size + "개")
        if (failed > 0) parts.add("실패 " + failed)
        if (restarting > 0) parts.add("재시작 중 " + restarting)
        parts.add("실행 " + running)
        if (stopped > 0) parts.add("중지 " + stopped)
        if (other > 0) parts.add("확인 중 " + other)
        return parts.joinToString(" · ")
    }

    fun dockerPriority(c: DockerContainer): Int = when {
        c.state.equals("restarting", true) || c.state.equals("dead", true) || c.state.equals("paused", true) -> 0
        c.isRunning() -> 1
        else -> 2
    }

    fun sortDockerContainers(list: List<DockerContainer>): List<DockerContainer> =
        list.sortedWith(compareBy<DockerContainer>({ dockerPriority(it) }, { it.name.lowercase(Locale.US) }))

    fun sortEndpoints(list: List<EndpointCheck>): List<EndpointCheck> =
        list.sortedWith(compareBy<EndpointCheck>({ if (it.ok) 1 else 0 }, { it.name.lowercase(Locale.US) }))

    // ---------- 가동률 등급 ----------

    /** 가동률은 높을수록 좋으므로 사용률 임계치와 반대 기준을 씁니다. */
    fun uptimeLevel(percent: Double): Level = when {
        percent >= 99.0 -> Level.OK
        percent >= 90.0 -> Level.WARN
        else -> Level.DANGER
    }

    fun uptimeColor(percent: Double): Int = levelColor(uptimeLevel(percent))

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
        query: String,
        level: LogLevel? = null
    ): List<LogEntry> {
        val q = query.trim().lowercase()
        val out = ArrayList<LogEntry>()
        fun addAll(lines: List<String>, label: String) {
            for (line in lines) {
                val raw = rawLogLine(line)
                if (raw.isBlank()) continue
                if (q.isNotEmpty() && !raw.lowercase().contains(q)) continue
                if (level != null && logLevel(raw) != level) continue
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
