package com.dsa.test03

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ConnectException
import java.net.MalformedURLException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class StatusLogicTest {

    @Test
    fun levelThresholdsAndColors() {
        assertEquals(StatusLogic.Level.OK, StatusLogic.levelOf(0.0))
        assertEquals(StatusLogic.Level.OK, StatusLogic.levelOf(74.9))
        assertEquals(StatusLogic.Level.WARN, StatusLogic.levelOf(75.0))
        assertEquals(StatusLogic.Level.WARN, StatusLogic.levelOf(89.9))
        assertEquals(StatusLogic.Level.DANGER, StatusLogic.levelOf(90.0))
        assertEquals(StatusLogic.Level.DANGER, StatusLogic.levelOf(100.0))

        assertEquals("정상", StatusLogic.levelLabel(StatusLogic.Level.OK))
        assertEquals("주의", StatusLogic.levelLabel(StatusLogic.Level.WARN))
        assertEquals("위험", StatusLogic.levelLabel(StatusLogic.Level.DANGER))

        assertEquals(StatusLogic.COLOR_OK, StatusLogic.levelColor(StatusLogic.Level.OK))
        assertEquals(StatusLogic.COLOR_WARN, StatusLogic.levelColor(StatusLogic.Level.WARN))
        assertEquals(StatusLogic.COLOR_DANGER, StatusLogic.levelColor(StatusLogic.Level.DANGER))
    }

    @Test
    fun clampAndPercentFormat() {
        assertEquals(0.0, StatusLogic.clampPercent(Double.NaN), 0.0)
        assertEquals(0.0, StatusLogic.clampPercent(-3.0), 0.0)
        assertEquals(100.0, StatusLogic.clampPercent(130.0), 0.0)
        assertEquals(42.5, StatusLogic.clampPercent(42.5), 0.0)

        assertEquals("23.5%", StatusLogic.formatPercent(23.456))
        assertEquals("--", StatusLogic.formatPercent(Double.NaN))
        assertEquals("--", StatusLogic.formatPercent(Double.POSITIVE_INFINITY))

        assertNull(StatusLogic.metricSummary(null))
        assertNull(StatusLogic.metricSummary(Double.NaN))
        assertEquals("23.5% · 정상", StatusLogic.metricSummary(23.456))
        assertEquals("80.0% · 주의", StatusLogic.metricSummary(80.0))
        assertEquals("100.0% · 위험", StatusLogic.metricSummary(150.0))
    }

    @Test
    fun formatBytesAndRate() {
        assertEquals("0 B", StatusLogic.formatBytes(0.0))
        assertEquals("0 B", StatusLogic.formatBytes(-5.0))
        assertEquals("0 B", StatusLogic.formatBytes(Double.NaN))
        assertEquals("1023 B", StatusLogic.formatBytes(1023.0))
        assertEquals("1.0 KB", StatusLogic.formatBytes(1024.0))
        assertEquals("1.5 KB", StatusLogic.formatBytes(1536.0))
        assertEquals("5.0 MB", StatusLogic.formatBytes(5.0 * 1024 * 1024))
        assertEquals("1.5 GB", StatusLogic.formatBytes(1.5 * 1024 * 1024 * 1024))

        assertEquals("0 B/s", StatusLogic.formatRate(0.0))
        assertEquals("0 B/s", StatusLogic.formatRate(-10.0))
        assertEquals("0 B/s", StatusLogic.formatRate(Double.NaN))
        assertEquals("2.0 KB/s", StatusLogic.formatRate(2048.0))
        assertEquals("1.5 MB/s", StatusLogic.formatRate(1.5 * 1024 * 1024))
    }

    @Test
    fun formatUptime() {
        assertEquals("0분", StatusLogic.formatUptime(0))
        assertEquals("0분", StatusLogic.formatUptime(-5))
        assertEquals("0분", StatusLogic.formatUptime(59))
        assertEquals("1분", StatusLogic.formatUptime(60))
        assertEquals("1시간 1분", StatusLogic.formatUptime(3661))
        assertEquals("1일 1시간 1분", StatusLogic.formatUptime(90061))
        assertEquals("2일 0분", StatusLogic.formatUptime(2 * 86400))
    }

    @Test
    fun errorReasonAndSanitize() {
        assertEquals("응답 없음", StatusLogic.errorReason(null))
        assertEquals("응답 없음", StatusLogic.errorReason("  "))
        assertEquals("토큰 불일치 (401)", StatusLogic.errorReason("HTTP 401"))
        assertEquals("접근 거부 (403)", StatusLogic.errorReason("HTTP 403"))
        assertEquals("경로 없음 (404)", StatusLogic.errorReason("HTTP 404"))
        assertEquals("서버 오류 (500)", StatusLogic.errorReason("HTTP 500"))
        assertEquals("응답 시간 초과", StatusLogic.errorReason("응답 시간 초과"))

        assertEquals("응답 시간 초과", StatusLogic.sanitizeError(SocketTimeoutException("read timed out")))
        assertEquals("주소를 찾을 수 없음", StatusLogic.sanitizeError(UnknownHostException("no.such.host")))
        assertEquals("연결 거부", StatusLogic.sanitizeError(ConnectException("Connection refused")))
        assertEquals("잘못된 주소", StatusLogic.sanitizeError(MalformedURLException("bad url")))
        assertEquals("boom", StatusLogic.sanitizeError(RuntimeException("boom")))
        assertEquals("RuntimeException", StatusLogic.sanitizeError(RuntimeException()))
        assertNull(StatusLogic.sanitizeError(null))
    }

    @Test
    fun logCleaningAndFiltering() {
        val raw = "\u001B[31m2026-12-20T01:02:03.123Z\u001B[0m  [myapi]   started\tok\u001B[0m"
        val cleaned = StatusLogic.cleanLogLine(raw, maxLength = 120)
        assertEquals("[myapi] started ok", cleaned)
        val truncated = StatusLogic.cleanLogLine("abcdefghijklmnopqrstuvwxyz", maxLength = 10)
        assertEquals(10, truncated.length)
        assertTrue(truncated.endsWith("…"))

        val rawLine = StatusLogic.rawLogLine("\u001B[32mhello  world \u001B[0m")
        assertEquals("hello  world", rawLine)

        val recent = listOf("recent one", "  ", "myapi error occurred")
        val instance = listOf("oci.log: attempt 1", "capacity error")
        val all = StatusLogic.filterLogs(recent, instance, StatusLogic.SOURCE_ALL, "")
        assertEquals(listOf("인스턴스", "인스턴스", "최근", "최근"), all.map { it.source })
        assertEquals("oci.log: attempt 1", all[0].line)

        val onlyInstance = StatusLogic.filterLogs(recent, instance, StatusLogic.SOURCE_INSTANCE, "")
        assertEquals(2, onlyInstance.size)
        assertTrue(onlyInstance.all { it.source == StatusLogic.SOURCE_INSTANCE })

        val onlyRecent = StatusLogic.filterLogs(recent, instance, StatusLogic.SOURCE_RECENT, "")
        assertEquals(2, onlyRecent.size)

        val query = StatusLogic.filterLogs(recent, instance, StatusLogic.SOURCE_ALL, "ERROR")
        assertEquals(2, query.size)
        assertTrue(query[0].line.contains("capacity error"))
        assertTrue(query[1].line.contains("myapi error"))

        val none = StatusLogic.filterLogs(recent, instance, StatusLogic.SOURCE_ALL, "zzz")
        assertTrue(none.isEmpty())

        val formatted = StatusLogic.formatLogEntries(all)
        assertTrue(formatted.startsWith("[인스턴스] oci.log: attempt 1"))
        assertTrue(formatted.contains("\n[최근] recent one"))
    }

    @Test
    fun serviceDescriptionsAndStateLabels() {
        assertEquals("내 프로그램 · MyPlayer 서버", StatusLogic.describeService("myapi.service"))
        assertEquals("내 프로그램 · 이 앱의 서버 상태 조회", StatusLogic.describeService("oracle-status"))
        assertEquals("상태 점검 프로그램", StatusLogic.describeService("my-health"))
        assertEquals("설명 없음 · 직접 설치했거나 시스템 프로그램", StatusLogic.describeService("randomthing"))

        val running = ServiceState("myapi", "active", "running")
        assertEquals("실행 중", StatusLogic.serviceStateLabel(running))
        assertEquals(StatusLogic.COLOR_OK, StatusLogic.serviceStateColor(running))

        val failed = ServiceState("myapi", "failed", "failed")
        assertEquals("실패", StatusLogic.serviceStateLabel(failed))
        assertEquals(StatusLogic.COLOR_DANGER, StatusLogic.serviceStateColor(failed))

        val restarting = ServiceState("myapi", "activating", "auto-restart")
        assertEquals("재시작 중", StatusLogic.serviceStateLabel(restarting))
        assertEquals(StatusLogic.COLOR_WARN, StatusLogic.serviceStateColor(restarting))

        val stopped = ServiceState("myapi", "inactive", "dead")
        assertEquals("중지", StatusLogic.serviceStateLabel(stopped))
        assertEquals(StatusLogic.COLOR_MUTED, StatusLogic.serviceStateColor(stopped))

        val unknown = ServiceState("myapi")
        assertEquals("알 수 없음", StatusLogic.serviceStateLabel(unknown))

        val activeRun = DockerContainer("nginx", state = "running", status = "Up 2 hours")
        assertEquals("실행 중", StatusLogic.dockerStateLabel(activeRun))
        assertEquals(StatusLogic.COLOR_OK, StatusLogic.dockerStateColor(activeRun))
        val exit = DockerContainer("redis", state = "exited")
        assertEquals("중지됨", StatusLogic.dockerStateLabel(exit))
        assertEquals(StatusLogic.COLOR_DANGER, StatusLogic.dockerStateColor(exit))
        val restartingC = DockerContainer("app", state = "restarting")
        assertEquals("재시작 중", StatusLogic.dockerStateLabel(restartingC))
        assertEquals(StatusLogic.COLOR_WARN, StatusLogic.dockerStateColor(restartingC))

        assertEquals("HTTP 400 · 8ms", StatusLogic.endpointLabel(EndpointCheck("x", ok = true, status = 400, latencyMs = 8)))
        assertEquals("응답 없음", StatusLogic.endpointLabel(EndpointCheck("x", ok = false, status = 0)))
    }

    @Test
    fun summarizeAndSummaryText() {
        val normal = ServerStatus(online = true, latencyMs = 10, cpuPercent = 10.0, memPercent = 20.0)
        val warn = ServerStatus(online = true, latencyMs = 10, cpuPercent = 80.0)
        val danger = ServerStatus(online = true, latencyMs = 10, diskPercent = 95.0)
        val offline = ServerStatus(online = false, latencyMs = 10, error = "응답 시간 초과")

        val empty = StatusLogic.summarize(emptyList())
        assertEquals("등록된 서버가 없습니다", StatusLogic.summaryText(empty))

        val checking = StatusLogic.summarize(listOf(null, normal))
        assertEquals(1, checking.checked)
        assertEquals(1, checking.checking)
        assertEquals("확인 중 · 온라인 1 / 2", StatusLogic.summaryText(checking))

        val allNormal = StatusLogic.summarize(listOf(normal, normal))
        assertEquals(2, allNormal.normal)
        assertEquals("● 모두 정상 · 2 / 2", StatusLogic.summaryText(allNormal))

        val mixed = StatusLogic.summarize(listOf(normal, warn, danger, offline))
        assertEquals(1, mixed.normal)
        assertEquals(2, mixed.warn)
        assertEquals(1, mixed.offline)
        assertEquals("● 정상 1 · 주의 2 · 오프라인 1", StatusLogic.summaryText(mixed))

        val allOffline = StatusLogic.summarize(listOf(offline, offline))
        assertEquals("● 모두 오프라인 · 0 / 2", StatusLogic.summaryText(allOffline))

        // failed endpoint marks a server as having failed checks, not "normal"
        val endpointFail = normal.copy(endpoints = listOf(EndpointCheck("x", ok = false, status = 0)))
        assertTrue(endpointFail.hasFailedChecks())
        assertFalse(endpointFail.hasWarning())

        // an intentionally exited container should not turn the server badge amber
        val stoppedContainer = normal.copy(docker = listOf(DockerContainer("backup", state = "exited")))
        assertFalse(stoppedContainer.hasFailedChecks())
        val deadContainer = normal.copy(docker = listOf(DockerContainer("app", state = "dead")))
        assertTrue(deadContainer.hasFailedChecks())
        val failedService = normal.copy(serviceStates = listOf(ServiceState("myapi", "failed", "failed")))
        assertTrue(failedService.hasFailedChecks())
    }

    @Test
    fun actionsForMergesExplicitAndDerivedWithoutDuplicates() {
        val status = ServerStatus(
            online = true,
            latencyMs = 10,
            serviceStates = listOf(
                ServiceState("myapi", "active", "running", restartable = true),
                ServiceState("cron", "active", "running", restartable = false)
            ),
            docker = listOf(
                DockerContainer("nginx", state = "running", restartable = true),
                DockerContainer("redis", state = "running", restartable = false)
            ),
            actions = listOf(ServerAction("restart_service:myapi", "내 myapi 재시작", "restart_service", "myapi"))
        )
        val actions = StatusLogic.actionsFor(status)
        assertEquals(2, actions.size)
        assertEquals("내 myapi 재시작", actions[0].label)
        assertEquals("restart_container:nginx", actions[1].id)
        assertEquals("nginx 재시작", actions[1].label)
        assertNotEquals(actions[0].id, actions[1].id)
    }
}
