package com.dsa.test03

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.SocketTimeoutException

/** v1.16: 연결 실패 진단, 로그 레벨 필터, 서비스 정렬, 자동 갱신 완화, URL 미리보기. */
class UpgradeV116Test {

    // ---------- 연결 실패 진단 ----------

    @Test
    fun diagnoseMapsFailureToActionableHint() {
        val timeout = StatusLogic.diagnose("응답 시간 초과")
        assertEquals(StatusLogic.DiagnosisKind.TIMEOUT, timeout.kind)
        assertEquals("응답 시간 초과", timeout.title)
        assertTrue(timeout.hint.contains("oracle-status"))

        val connect = StatusLogic.diagnose("연결 시간 초과")
        assertEquals(StatusLogic.DiagnosisKind.CONNECT_TIMEOUT, connect.kind)
        assertTrue(connect.hint.contains("포트"))

        assertEquals(StatusLogic.DiagnosisKind.REFUSED, StatusLogic.diagnose("연결 거부").kind)
        assertEquals(StatusLogic.DiagnosisKind.DNS, StatusLogic.diagnose("주소를 찾을 수 없음").kind)
        assertEquals(StatusLogic.DiagnosisKind.NETWORK, StatusLogic.diagnose("호스트 경로 없음").kind)
        assertEquals(StatusLogic.DiagnosisKind.NETWORK, StatusLogic.diagnose("포트 응답 없음").kind)
        assertEquals(StatusLogic.DiagnosisKind.SSL, StatusLogic.diagnose("보안 연결 오류").kind)
        assertEquals(StatusLogic.DiagnosisKind.DISCONNECTED, StatusLogic.diagnose("연결이 끊김").kind)

        val auth = StatusLogic.diagnose("HTTP 401")
        assertEquals(StatusLogic.DiagnosisKind.AUTH, auth.kind)
        assertEquals("토큰 불일치 (401)", auth.title)
        assertTrue(auth.hint.contains("TOKEN"))

        assertEquals(StatusLogic.DiagnosisKind.FORBIDDEN, StatusLogic.diagnose("HTTP 403").kind)
        assertEquals(StatusLogic.DiagnosisKind.NOT_FOUND, StatusLogic.diagnose("HTTP 404").kind)
        assertEquals(StatusLogic.DiagnosisKind.SERVER_ERROR, StatusLogic.diagnose("HTTP 500").kind)
        assertEquals(StatusLogic.DiagnosisKind.SERVER_ERROR, StatusLogic.diagnose("HTTP 429").kind)
        assertEquals(StatusLogic.DiagnosisKind.BAD_REQUEST, StatusLogic.diagnose("잘못된 주소").kind)

        val empty = StatusLogic.diagnose(null)
        assertEquals(StatusLogic.DiagnosisKind.UNKNOWN, empty.kind)
        assertEquals("응답 없음", empty.title)
        assertTrue(empty.hint.isNotBlank())

        for (err in listOf("응답 시간 초과", "연결 거부", "HTTP 401", "HTTP 502", "보안 연결 오류", "???")) {
            assertTrue(StatusLogic.diagnose(err).hint.isNotBlank())
        }
    }

    @Test
    fun connectTimeoutIsDistinguishedFromReadTimeout() {
        assertEquals("연결 시간 초과", StatusLogic.sanitizeError(SocketTimeoutException("connect timed out")))
        assertEquals(
            "연결 시간 초과",
            StatusLogic.sanitizeError(SocketTimeoutException("failed to connect to /1.2.3.4 (port 8088) after 5000ms"))
        )
        assertEquals("응답 시간 초과", StatusLogic.sanitizeError(SocketTimeoutException("Read timed out")))
        assertEquals("응답 시간 초과", StatusLogic.sanitizeError(SocketTimeoutException()))
        assertNull(StatusLogic.sanitizeError(null))
    }

    @Test
    fun errorReasonHandlesNewHttpCodes() {
        assertEquals("요청 과다 (429)", StatusLogic.errorReason("HTTP 429"))
        assertEquals("응답 시간 초과", StatusLogic.errorReason("HTTP 408"))
        assertEquals("서버 오류 (502)", StatusLogic.errorReason("HTTP 502"))
    }

    @Test
    fun connectionTestTextSuccessAndFailure() {
        val ok = ServerStatus(online = true, latencyMs = 42, cpuPercent = 12.5, memPercent = 40.0, scriptVersion = 2)
        val text = StatusLogic.connectionTestText(ok)
        assertTrue(text.startsWith("연결 성공 · 응답 42ms"))
        assertTrue(text.contains("CPU 12.5%"))
        assertTrue(text.contains("v2"))

        val plain = ServerStatus(online = true, latencyMs = 15)
        assertTrue(StatusLogic.connectionTestText(plain).contains("지표 없음"))

        val failText = StatusLogic.connectionTestText(ServerStatus(online = false, latencyMs = 5000, error = "HTTP 401"))
        assertTrue(failText.startsWith("연결 실패 · 토큰 불일치 (401)"))
        assertTrue(failText.contains("TOKEN"))
    }

    // ---------- 로그 레벨 ----------

    @Test
    fun logLevelClassification() {
        assertEquals(StatusLogic.LogLevel.ERROR, StatusLogic.logLevel("2026-12-20 ERROR myapi boom"))
        assertEquals(StatusLogic.LogLevel.ERROR, StatusLogic.logLevel("Traceback (most recent call last)"))
        assertEquals(StatusLogic.LogLevel.ERROR, StatusLogic.logLevel("\u001B[31mFAILED\u001B[0m restart"))
        assertEquals(StatusLogic.LogLevel.WARN, StatusLogic.logLevel("WARNING disk almost full"))
        assertEquals(StatusLogic.LogLevel.INFO, StatusLogic.logLevel("[INFO] server started"))
        assertEquals(StatusLogic.LogLevel.DEBUG, StatusLogic.logLevel("debug: cache hit"))
        assertEquals(StatusLogic.LogLevel.OTHER, StatusLogic.logLevel("oci.log: attempt 1"))
        assertEquals(StatusLogic.LogLevel.OTHER, StatusLogic.logLevel("   "))
        // 오류가 같은 줄의 경고보다 우선
        assertEquals(StatusLogic.LogLevel.ERROR, StatusLogic.logLevel("WARN retry -> ERROR failed"))
    }

    @Test
    fun filterLogsByLevelAndQuery() {
        val recent = listOf(
            "INFO started",
            "ERROR myapi timeout",
            "\u001B[33mWARN slow response\u001B[0m",
            "plain line",
            "error again"
        )
        val instance = listOf("INFO instance requested", "ERROR capacity")

        val errors = StatusLogic.filterLogs(recent, instance, StatusLogic.SOURCE_ALL, "", StatusLogic.LogLevel.ERROR)
        assertEquals(3, errors.size)
        assertTrue(errors.all { StatusLogic.logLevel(it.line) == StatusLogic.LogLevel.ERROR })

        val myapiErrors = StatusLogic.filterLogs(recent, instance, StatusLogic.SOURCE_ALL, "myapi", StatusLogic.LogLevel.ERROR)
        assertEquals(1, myapiErrors.size)
        assertEquals("ERROR myapi timeout", myapiErrors[0].line)

        val warnRecent = StatusLogic.filterLogs(recent, instance, StatusLogic.SOURCE_RECENT, "", StatusLogic.LogLevel.WARN)
        assertEquals(1, warnRecent.size)
        assertEquals(StatusLogic.SOURCE_RECENT, warnRecent[0].source)

        // level = null keeps v1.15 behavior
        assertEquals(7, StatusLogic.filterLogs(recent, instance, StatusLogic.SOURCE_ALL, "", null).size)
    }

    @Test
    fun logLevelCountsAndSummary() {
        val entries = listOf(
            StatusLogic.LogEntry("최근", "ERROR a"),
            StatusLogic.LogEntry("최근", "error b"),
            StatusLogic.LogEntry("최근", "WARN c"),
            StatusLogic.LogEntry("최근", "plain d")
        )
        val counts = StatusLogic.logLevelCounts(entries)
        assertEquals(2, counts[StatusLogic.LogLevel.ERROR])
        assertEquals(1, counts[StatusLogic.LogLevel.WARN])
        assertEquals(0, counts[StatusLogic.LogLevel.INFO])
        assertEquals(1, counts[StatusLogic.LogLevel.OTHER])
        assertEquals("오류 2 · 경고 1", StatusLogic.logLevelSummary(entries))
        assertEquals("", StatusLogic.logLevelSummary(emptyList()))
        assertEquals(StatusLogic.COLOR_LOG_ERROR, StatusLogic.logLevelColor(StatusLogic.LogLevel.ERROR))
        assertEquals(StatusLogic.COLOR_LOG_WARN, StatusLogic.logLevelColor(StatusLogic.LogLevel.WARN))
    }

    // ---------- 서비스 · Docker · 엔드포인트 정렬 ----------

    private fun svc(name: String, active: String = "", sub: String = "") = ServiceState(name, active, sub)

    @Test
    fun sortServiceStatesPutsProblemsFirstAndSortsByName() {
        val states = listOf(
            svc("cron", "inactive", "dead"),
            svc("myapi", "active", "running"),
            svc("zeta", "activating", "auto-restart"),
            svc("alpha", "failed", "failed"),
            svc("unknown"),
            svc("nginx", "active", "running"),
            svc("beta", "failed", "failed")
        )
        val sorted = StatusLogic.sortServiceStates(states)
        assertEquals(listOf("alpha", "beta", "zeta", "myapi", "nginx", "cron", "unknown"), sorted.map { it.name })
        assertEquals(0, StatusLogic.servicePriority(sorted[0]))
        assertEquals(1, StatusLogic.servicePriority(sorted[2]))
        assertEquals(2, StatusLogic.servicePriority(sorted[3]))
        assertEquals(3, StatusLogic.servicePriority(sorted[5]))
        assertEquals(4, StatusLogic.servicePriority(sorted[6]))
        // 원본 목록은 그대로
        assertEquals("cron", states[0].name)
    }

    @Test
    fun serviceStateHelperFlags() {
        assertTrue(svc("a", "failed", "failed").isFailed())
        assertTrue(svc("a", "activating", "auto-restart").isRestarting())
        assertTrue(svc("a", "active", "auto-restart").isRestarting())
        assertTrue(svc("a", "inactive", "dead").isStopped())
        assertTrue(svc("a", "deactivating", "").isStopped())
        assertFalse(svc("a", "active", "running").isStopped())
        assertFalse(svc("a", "active", "running").isRestarting())
    }

    @Test
    fun serviceSummaryCounts() {
        val states = listOf(
            svc("a", "failed", "failed"),
            svc("b", "activating", "auto-restart"),
            svc("c", "active", "running"),
            svc("d", "active", "running"),
            svc("e", "inactive", "dead"),
            svc("f")
        )
        assertEquals(
            "서비스 6개 · 실패 1 · 재시작 중 1 · 실행 2 · 중지 1 · 확인 중 1",
            StatusLogic.serviceSummary(states)
        )
        assertEquals("", StatusLogic.serviceSummary(emptyList()))
        assertEquals(
            "서비스 2개 · 실행 2",
            StatusLogic.serviceSummary(listOf(svc("a", "active", "running"), svc("b", "active", "")))
        )
    }

    @Test
    fun sortDockerAndEndpoints() {
        val containers = listOf(
            DockerContainer("redis", state = "exited"),
            DockerContainer("nginx", state = "running"),
            DockerContainer("api", state = "restarting"),
            DockerContainer("db", state = "paused"),
            DockerContainer("dead1", state = "dead"),
            DockerContainer("alpha", state = "running")
        )
        val sorted = StatusLogic.sortDockerContainers(containers)
        assertEquals(listOf("api", "db", "dead1", "alpha", "nginx", "redis"), sorted.map { it.name })
        assertTrue(DockerContainer("x", state = "dead").isUnhealthy())
        assertFalse(DockerContainer("x", state = "running").isUnhealthy())

        val eps = listOf(
            EndpointCheck("ok-b", ok = true, status = 200),
            EndpointCheck("bad-b", ok = false, status = 0),
            EndpointCheck("ok-a", ok = true, status = 400),
            EndpointCheck("bad-a", ok = false, status = 500)
        )
        assertEquals(listOf("bad-a", "bad-b", "ok-a", "ok-b"), StatusLogic.sortEndpoints(eps).map { it.name })
    }

    // ---------- 자동 갱신 완화 ----------

    @Test
    fun pollingBacksOffWhenEveryRoundIsOffline() {
        assertEquals(30_000L, PollingLogic.nextDelayMs(30_000L, 0))
        assertEquals(60_000L, PollingLogic.nextDelayMs(30_000L, 1))
        assertEquals(120_000L, PollingLogic.nextDelayMs(30_000L, 2))
        assertEquals(120_000L, PollingLogic.nextDelayMs(30_000L, 5))
        assertEquals(30_000L, PollingLogic.nextDelayMs(15_000L, 1))
        assertEquals(60_000L, PollingLogic.nextDelayMs(15_000L, 2))
        assertEquals(240_000L, PollingLogic.nextDelayMs(60_000L, 2))
        assertEquals(240_000L, PollingLogic.nextDelayMs(200_000L, 3))
        assertFalse(PollingLogic.isBackedOff(0))
        assertTrue(PollingLogic.isBackedOff(1))
        assertEquals("60초", PollingLogic.delayLabel(30_000L, 1))
    }

    @Test
    fun offlineRoundsTrackOnlyWhenAllCheckedServersAreOffline() {
        assertEquals(0, PollingLogic.nextOfflineRounds(3, 0, 0))
        assertEquals(1, PollingLogic.nextOfflineRounds(0, 2, 0))
        assertEquals(2, PollingLogic.nextOfflineRounds(1, 2, 0))
        assertEquals(0, PollingLogic.nextOfflineRounds(2, 2, 1))
        assertEquals(8, PollingLogic.nextOfflineRounds(8, 2, 0))
    }

    // ---------- 가동률 등급 ----------

    @Test
    fun uptimeLevelThresholds() {
        assertEquals(StatusLogic.Level.OK, StatusLogic.uptimeLevel(100.0))
        assertEquals(StatusLogic.Level.OK, StatusLogic.uptimeLevel(99.0))
        assertEquals(StatusLogic.Level.WARN, StatusLogic.uptimeLevel(98.9))
        assertEquals(StatusLogic.Level.WARN, StatusLogic.uptimeLevel(90.0))
        assertEquals(StatusLogic.Level.DANGER, StatusLogic.uptimeLevel(89.9))
        assertEquals(StatusLogic.COLOR_OK, StatusLogic.uptimeColor(99.5))
        assertEquals(StatusLogic.COLOR_WARN, StatusLogic.uptimeColor(95.0))
        assertEquals(StatusLogic.COLOR_DANGER, StatusLogic.uptimeColor(50.0))
    }

    // ---------- URL 미리보기 ----------

    @Test
    fun previewUrlBuildsNormalizedAddress() {
        assertEquals("http://1.2.3.4:8088/status", ServerConfig.previewUrl(" 1.2.3.4 ", "8088", "status"))
        assertEquals("http://example.com:8088/api/status", ServerConfig.previewUrl("https://example.com/", "8088", "/api/status"))
        assertEquals("http://example.com/status", ServerConfig.previewUrl("example.com", "abc", ""))
        assertEquals("http://[::1]:8088/status", ServerConfig.previewUrl("[::1]", "8088", "/status"))
        assertTrue(ServerConfig.previewUrl("", "8088", "/status").contains("주소를 입력"))
    }
}
