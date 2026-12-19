package com.dsa.test03

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StatusParsingTest {

    @Test
    fun legacyV1Json_parsesAllExistingFields() {
        val json = """
            {
              "online": true,
              "cpu_percent": 23.5,
              "mem_percent": 45.2,
              "disk_percent": 67.8,
              "uptime_seconds": 86400,
              "services": ["myapi", "nginx", ""],
              "logs": ["log line 1", "log line 2"],
              "instance_logs": ["oci.log: attempt"]
            }
        """.trimIndent()
        val s = ServerApi.parseStatus(json, 42L)
        assertTrue(s.online)
        assertEquals(42L, s.latencyMs)
        assertEquals(23.5, s.cpuPercent!!, 0.001)
        assertEquals(45.2, s.memPercent!!, 0.001)
        assertEquals(67.8, s.diskPercent!!, 0.001)
        assertEquals(86400L, s.uptimeSeconds)
        assertEquals(listOf("myapi", "nginx"), s.services)
        assertEquals(2, s.logs.size)
        assertEquals(listOf("oci.log: attempt"), s.instanceLogs)
        assertEquals(1, s.scriptVersion)
        // v2 fields are absent on legacy responses
        assertNull(s.cpuCores)
        assertNull(s.memTotalMb)
        assertNull(s.netRxBps)
        assertNull(s.netRxTotal)
        assertTrue(s.loadAvg.isEmpty())
        assertTrue(s.serviceStates.isEmpty())
        assertTrue(s.docker.isEmpty())
        assertTrue(s.ports.isEmpty())
        assertTrue(s.endpoints.isEmpty())
        assertTrue(s.actions.isEmpty())
        assertFalse(s.hasWarning())
        assertFalse(s.hasFailedChecks())
    }

    @Test
    fun fullV2Json_parsesExtendedFields() {
        val json = """
            {
              "online": true, "version": 2,
              "cpu_percent": 81.2, "cpu_cores": 4, "load_avg": [0.52, 0.41, 0.33],
              "mem_percent": 91.5, "mem_used_mb": 435, "mem_total_mb": 963, "swap_percent": 0.0,
              "disk_percent": 67.8, "disk_used_gb": 31.5, "disk_total_gb": 46.5,
              "uptime_seconds": 90061,
              "net_rx_bps": 10240, "net_tx_bps": 2048, "net_rx_total": 123456789, "net_tx_total": 9876543,
              "services": ["myapi", "oracle-status"],
              "service_states": [
                {"name": "myapi.service", "active": "active", "sub": "running", "description": "MyPlayer server", "restartable": true},
                {"name": "innertube-service", "active": "failed", "sub": "failed", "description": "", "restartable": true}
              ],
              "docker": [
                {"name": "nginx", "image": "nginx:alpine", "state": "running", "status": "Up 2 hours", "restartable": true},
                {"name": "redis", "image": "redis:7", "state": "exited", "status": "Exited (0) 1h ago", "restartable": false}
              ],
              "ports": [{"port": 5000, "name": "myapi", "process": ""}, {"port": 8088, "name": "oracle-status"}],
              "endpoints": [
                {"name": "myapi /translate", "url": "http://127.0.0.1:5000/translate", "ok": true, "status": 400, "latency_ms": 8},
                {"name": "innertube /resolve", "url": "http://127.0.0.1:8787/resolve", "ok": false, "status": 0, "latency_ms": 1500}
              ],
              "actions": [
                {"id": "restart_service:myapi", "label": "myapi 재시작", "kind": "restart_service", "target": "myapi"},
                {"id": "restart_container:nginx", "label": "nginx 재시작", "kind": "restart_container", "target": "nginx"}
              ],
              "logs": ["recent"], "instance_logs": ["inst"]
            }
        """.trimIndent()
        val s = ServerApi.parseStatus(json, 17L)
        assertEquals(2, s.scriptVersion)
        assertEquals(4, s.cpuCores)
        assertEquals(listOf(0.52, 0.41, 0.33), s.loadAvg)
        assertEquals(435.0, s.memUsedMb!!, 0.001)
        assertEquals(963.0, s.memTotalMb!!, 0.001)
        assertEquals(0.0, s.swapPercent!!, 0.001)
        assertEquals(31.5, s.diskUsedGb!!, 0.001)
        assertEquals(46.5, s.diskTotalGb!!, 0.001)
        assertEquals(10240.0, s.netRxBps!!, 0.001)
        assertEquals(2048.0, s.netTxBps!!, 0.001)
        assertEquals(123456789.0, s.netRxTotal!!, 0.001)
        assertEquals(9876543.0, s.netTxTotal!!, 0.001)

        assertEquals(2, s.serviceStates.size)
        val svc = s.serviceStates[0]
        assertEquals("myapi", svc.name)
        assertEquals("active", svc.active)
        assertEquals("running", svc.sub)
        assertTrue(svc.isRunning())
        assertTrue(svc.restartable)
        assertEquals("MyPlayer server", svc.description)
        assertTrue(s.serviceStates[1].isFailed())
        assertFalse(s.serviceStates[1].isRunning())

        assertEquals(2, s.docker.size)
        assertTrue(s.docker[0].isRunning())
        assertEquals("Up 2 hours", s.docker[0].status)
        assertFalse(s.docker[1].isRunning())

        assertEquals(listOf(5000, 8088), s.ports.map { it.port })
        assertEquals("myapi", s.ports[0].name)

        assertEquals(2, s.endpoints.size)
        assertTrue(s.endpoints[0].ok)
        assertEquals(400, s.endpoints[0].status)
        assertFalse(s.endpoints[1].ok)
        assertEquals(1500L, s.endpoints[1].latencyMs)

        assertEquals(2, s.actions.size)
        assertEquals("restart_service:myapi", s.actions[0].id)
        assertEquals("restart_container:nginx", s.actions[1].id)

        // mem 91.5 >= 90 -> danger, cpu 81.2 -> warn, failed service exists
        assertTrue(s.hasDanger())
        assertTrue(s.hasWarning())
        assertTrue(s.hasFailedChecks())
    }

    @Test
    fun nonJsonBody_isTreatedAsOnlineWithNoMetrics() {
        val s = ServerApi.parseStatus("<html>OK</html>", 12L)
        assertTrue(s.online)
        assertEquals(12L, s.latencyMs)
        assertNull(s.cpuPercent)
        assertNull(s.error)
    }

    @Test
    fun onlineFalseInJson_isHonored() {
        val s = ServerApi.parseStatus("{\"online\": false}", 5L)
        assertFalse(s.online)
    }

    @Test
    fun invalidNumbers_areDroppedOrClamped() {
        val json = """
            {
              "cpu_percent": -5,
              "mem_percent": 150,
              "disk_percent": "not-a-number",
              "uptime_seconds": -1,
              "cpu_cores": 0,
              "load_avg": [0.5, -1, "x"],
              "swap_percent": null,
              "mem_total_mb": null,
              "disk_used_gb": -3
            }
        """.trimIndent()
        val s = ServerApi.parseStatus(json, 1L)
        assertNull(s.cpuPercent)
        assertEquals(100.0, s.memPercent!!, 0.001)
        assertNull(s.diskPercent)
        assertNull(s.uptimeSeconds)
        assertNull(s.cpuCores)
        assertEquals(listOf(0.5), s.loadAvg)
        assertNull(s.swapPercent)
        assertNull(s.memTotalMb)
        assertNull(s.diskUsedGb)
    }

    @Test
    fun stringArrayVariants_areAcceptedForServicesDockerPorts() {
        val json = """
            {
              "online": true,
              "services": ["nginx", {"ignored": true}, 3],
              "service_states": ["myapi.service", {"name": ""}, {"name": "cron", "active": "active", "sub": "running"}],
              "docker": ["nginx", {"name": ""}, {"name": "redis", "state": "exited"}],
              "ports": [5000, {"port": 70000}, {"port": 0}, {"port": 8088, "name": "status"}],
              "endpoints": [{"url": "http://127.0.0.1:5000/translate", "status": 200}, {"name": "", "status": 200}, "junk"],
              "actions": [{"label": "no id"}, {"id": "restart_service:myapi"}, {"id": ""}]
            }
        """.trimIndent()
        val s = ServerApi.parseStatus(json, 1L)
        assertEquals(listOf("nginx"), s.services)
        assertEquals(listOf("myapi", "cron"), s.serviceStates.map { it.name })
        assertTrue(s.serviceStates[0].active.isEmpty())
        assertTrue(s.serviceStates[1].isRunning())
        assertEquals(listOf("nginx", "redis"), s.docker.map { it.name })
        assertTrue(s.docker[0].isRunning())
        assertFalse(s.docker[1].isRunning())
        assertEquals(listOf(5000, 8088), s.ports.map { it.port })
        assertEquals(1, s.endpoints.size)
        assertEquals("http://127.0.0.1:5000/translate", s.endpoints[0].name)
        assertTrue(s.endpoints[0].ok)
        assertEquals(1, s.actions.size)
        assertEquals("restart_service:myapi", s.actions[0].id)
        assertEquals("myapi", s.actions[0].label)
    }

    @Test
    fun parseActionResult_coversAllStatusShapes() {
        val ok = ServerApi.parseActionResult(200, "{\"ok\": true, \"message\": \"myapi 재시작 완료\"}")
        assertTrue(ok.ok)
        assertEquals("myapi 재시작 완료", ok.message)

        val failed = ServerApi.parseActionResult(502, "{\"ok\": false, \"message\": \"sudo 권한 필요\"}")
        assertFalse(failed.ok)
        assertEquals("sudo 권한 필요", failed.message)

        val unauthorized = ServerApi.parseActionResult(401, "{\"ok\": true}")
        assertFalse(unauthorized.ok)
        assertEquals("토큰 불일치 (401)", unauthorized.message)

        val nonJsonOk = ServerApi.parseActionResult(200, "OK")
        assertTrue(nonJsonOk.ok)
        assertTrue(nonJsonOk.message.contains("200"))

        val nonJsonErr = ServerApi.parseActionResult(500, null)
        assertFalse(nonJsonErr.ok)
        assertTrue(nonJsonErr.message.contains("500"))

        val okWithoutMessage = ServerApi.parseActionResult(200, "{\"ok\": true}")
        assertTrue(okWithoutMessage.ok)
        assertNotNull(okWithoutMessage.message)
    }

    @Test
    fun serverConfigUrlAndNormalization() {
        val cfg = ServerConfig("id1", "main", " 1.2.3.4 ", 8088, "status", "tok")
        assertEquals("http://1.2.3.4:8088/status", cfg.statusUrl())
        assertEquals("http://1.2.3.4:8088/action", cfg.actionUrl())

        val root = cfg.copy(path = "/")
        assertEquals("http://1.2.3.4:8088/", root.statusUrl())
        val blank = cfg.copy(path = "   ")
        assertEquals("http://1.2.3.4:8088/status", blank.statusUrl())

        assertEquals("host.com", ServerConfig.normalizeHost("http://host.com/"))
        assertEquals("host.com", ServerConfig.normalizeHost("https://host.com/api"))
        assertEquals("10.0.0.5", ServerConfig.normalizeHost(" 10.0.0.5 "))
        assertEquals("[::1]", ServerConfig.normalizeHost("[::1]"))
        assertEquals("", ServerConfig.normalizeHost("   "))
    }
}
