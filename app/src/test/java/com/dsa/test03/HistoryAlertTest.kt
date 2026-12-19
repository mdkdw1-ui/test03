package com.dsa.test03

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryAlertTest {

    private fun sample(
        t: Long,
        online: Boolean = true,
        latency: Long = 50,
        cpu: Double? = 20.0,
        mem: Double? = 40.0,
        disk: Double? = 30.0,
        rx: Double? = 1000.0,
        tx: Double? = 500.0
    ) = HistorySample(t, online, latency, cpu, mem, disk, rx, tx)

    private val server = ServerConfig("id1", "메인", "1.2.3.4", 8088, "/status", "tok")

    // ---------- HistoryLogic ----------

    @Test
    fun appendRespectsCapAndKeepsLatest() {
        val list = ArrayList<HistorySample>()
        val result = HistoryLogic.append(list, sample(1))
        assertEquals(1, result.size)
        assertEquals(1L, result[0].timestampMs)

        var acc = emptyList<HistorySample>()
        for (i in 1..5) acc = HistoryLogic.append(acc, sample(i.toLong()), max = 3)
        assertEquals(3, acc.size)
        assertEquals(listOf(3L, 4L, 5L), acc.map { it.timestampMs })

        val one = HistoryLogic.append(acc, sample(6), max = 1)
        assertEquals(listOf(6L), one.map { it.timestampMs })
    }

    @Test
    fun encodeDecodeRoundTripPreservesValuesAndNulls() {
        val original = listOf(
            sample(1000, online = true, latency = 42, cpu = 23.5, mem = null, disk = 67.8, rx = 100.0, tx = null),
            sample(2000, online = false, latency = 5000, cpu = null, mem = null, disk = null, rx = null, tx = null)
        )
        val json = HistoryLogic.encode(original)
        val decoded = HistoryLogic.decode(json)
        assertEquals(2, decoded.size)
        assertEquals(original[0], decoded[0])
        assertEquals(original[1], decoded[1])

        assertTrue(HistoryLogic.decode(null).isEmpty())
        assertTrue(HistoryLogic.decode("").isEmpty())
        assertTrue(HistoryLogic.decode("not json").isEmpty())
        assertTrue(HistoryLogic.decode("[{\"l\": 10}]").isEmpty()) // no timestamp
        assertTrue(HistoryLogic.decode("[1, 2, \"x\"]").isEmpty())

        // legacy boolean online flag also decodes
        val legacy = HistoryLogic.decode("[{\"t\":1000,\"o\":true,\"l\":12}]")
        assertEquals(1, legacy.size)
        assertTrue(legacy[0].online)

        // encode sanitizes NaN and Infinity
        val dirty = listOf(HistorySample(5000, true, 10, Double.NaN, Double.POSITIVE_INFINITY, 50.0))
        val clean = HistoryLogic.decode(HistoryLogic.encode(dirty))
        assertEquals(1, clean.size)
        assertNull(clean[0].cpuPercent)
        assertNull(clean[0].memPercent)
        assertEquals(50.0, clean[0].diskPercent!!, 0.001)
    }

    @Test
    fun decodeCapsToMaxSamples() {
        val json = StringBuilder("[")
        for (i in 1..(HistoryLogic.MAX_SAMPLES + 20)) {
            if (i > 1) json.append(",")
            json.append("{\"t\":").append(i).append(",\"o\":1,\"l\":").append(i).append("}")
        }
        json.append("]")
        val decoded = HistoryLogic.decode(json.toString())
        assertEquals(HistoryLogic.MAX_SAMPLES, decoded.size)
        assertEquals((HistoryLogic.MAX_SAMPLES + 20).toLong(), decoded.last().timestampMs)
    }

    @Test
    fun statsComputesUptimeAndLatency() {
        val empty = HistoryLogic.stats(emptyList())
        assertEquals(0, empty.samples)
        assertEquals(0.0, empty.uptimePercent, 0.001)
        assertNull(empty.avgLatencyMs)
        assertNull(empty.maxLatencyMs)

        val list = listOf(
            sample(1000, true, 40),
            sample(2000, true, 60),
            sample(3000, false, 5000),
            sample(4000, true, 80)
        )
        val stats = HistoryLogic.stats(list)
        assertEquals(4, stats.samples)
        assertEquals(3, stats.onlineSamples)
        assertEquals(75.0, stats.uptimePercent, 0.001)
        assertEquals(60.0, stats.avgLatencyMs!!, 0.001)
        assertEquals(80L, stats.maxLatencyMs)
        assertEquals(1000L, stats.firstMs)
        assertEquals(4000L, stats.lastMs)

        val allOffline = HistoryLogic.stats(listOf(sample(1, online = false, latency = 9000)))
        assertEquals(0.0, allOffline.uptimePercent, 0.001)
        assertNull(allOffline.avgLatencyMs)
        assertNull(allOffline.maxLatencyMs)
    }

    @Test
    fun incidentsDetectCompletedAndOngoingOutages() {
        assertTrue(HistoryLogic.incidents(emptyList()).isEmpty())
        assertTrue(HistoryLogic.incidents(listOf(sample(1), sample(2))).isEmpty())

        val list = listOf(
            sample(1000, true),
            sample(2000, online = false),
            sample(3000, online = false),
            sample(4000, true),
            sample(5000, online = false)
        )
        val incidents = HistoryLogic.incidents(list)
        assertEquals(2, incidents.size)
        assertEquals(2000L, incidents[0].startMs)
        assertEquals(4000L, incidents[0].endMs)
        assertFalse(incidents[0].ongoing)
        assertEquals(2000L, incidents[0].durationMs)

        assertTrue(incidents[1].ongoing)
        assertEquals(5000L, incidents[1].startMs)
        assertEquals(5000L, incidents[1].endMs)

        assertTrue(HistoryLogic.formatIncident(incidents[0]).contains("~"))
        assertTrue(HistoryLogic.formatIncident(incidents[1]).contains("진행 중"))
    }

    @Test
    fun formatSpan() {
        assertEquals("0초", HistoryLogic.formatSpan(0))
        assertEquals("0초", HistoryLogic.formatSpan(-100))
        assertEquals("45초", HistoryLogic.formatSpan(45_000))
        assertEquals("1분", HistoryLogic.formatSpan(60_000))
        assertEquals("1분 5초", HistoryLogic.formatSpan(65_000))
        assertEquals("1시간", HistoryLogic.formatSpan(3_600_000))
        assertEquals("2시간 3분", HistoryLogic.formatSpan(2 * 3_600_000 + 3 * 60_000))
    }

    @Test
    fun seriesExtraction() {
        val list = listOf(
            sample(1, cpu = 10.0, mem = 40.0, disk = 50.0, rx = 100.0, tx = 10.0),
            sample(2, online = false, cpu = null, mem = null, disk = null, rx = null, tx = null, latency = 5000),
            sample(3, cpu = 30.0, mem = 60.0, disk = 70.0, rx = 300.0, tx = 30.0, latency = 80)
        )
        assertEquals(listOf(10f, 30f), HistoryLogic.cpuSeries(list))
        assertEquals(listOf(40f, 60f), HistoryLogic.memSeries(list))
        assertEquals(listOf(50f, 70f), HistoryLogic.diskSeries(list))
        assertEquals(listOf(50f, 80f), HistoryLogic.latencySeries(list)) // offline excluded
        assertEquals(listOf(100f, 300f), HistoryLogic.rxSeries(list))
        assertEquals(listOf(10f, 30f), HistoryLogic.txSeries(list))
    }

    @Test
    fun rateFromCountersHandlesDeltasAndAnomalies() {
        assertEquals(1024.0, HistoryLogic.rateFromCounters(1000, 0.0, 2000, 1024.0)!!, 0.001)
        assertEquals(0.0, HistoryLogic.rateFromCounters(1000, 500.0, 2000, 500.0)!!, 0.001)
        assertNull(HistoryLogic.rateFromCounters(1000, 500.0, 1000, 600.0)) // dt = 0
        assertNull(HistoryLogic.rateFromCounters(2000, 500.0, 1000, 600.0)) // dt < 0
        assertNull(HistoryLogic.rateFromCounters(1000, 500.0, 2000, 499.0)) // counter reset
        assertNull(HistoryLogic.rateFromCounters(1000, -1.0, 2000, 500.0))
        assertNull(HistoryLogic.rateFromCounters(1000, 0.0, 2000, -5.0))
    }

    // ---------- AlertPolicy ----------

    @Test
    fun alertsAreSuppressedWhenDisabledOrFirstSample() {
        val offline = ServerStatus(online = false, latencyMs = 5000, error = "응답 시간 초과")
        val prev = ServerStatus(online = true, latencyMs = 20)

        val disabled = AlertPolicy.evaluate(server, prev, offline, 10_000, emptyMap(), notificationsEnabled = false)
        assertTrue(disabled.decisions.isEmpty())

        val first = AlertPolicy.evaluate(server, null, offline, 10_000, emptyMap(), notificationsEnabled = true)
        assertTrue(first.decisions.isEmpty())
    }

    @Test
    fun offlineTransitionAlertsAndCooldownPreventsSpam() {
        val prev = ServerStatus(online = true, latencyMs = 20)
        val offline = ServerStatus(online = false, latencyMs = 5000, error = "응답 시간 초과")

        val first = AlertPolicy.evaluate(server, prev, offline, 100_000, emptyMap(), true)
        assertEquals(1, first.decisions.size)
        assertEquals(AlertKind.OFFLINE, first.decisions[0].kind)
        assertEquals("서버 오프라인", first.decisions[0].title)
        assertTrue(first.decisions[0].body.contains("메인"))
        assertTrue(first.decisions[0].body.contains("응답 시간 초과"))
        assertEquals(100_000L, first.lastAlertAt[AlertKind.OFFLINE])

        // within 60s cooldown -> suppressed
        val again = AlertPolicy.evaluate(server, prev, offline, 130_000, first.lastAlertAt, true)
        assertTrue(again.decisions.isEmpty())
        assertEquals(100_000L, again.lastAlertAt[AlertKind.OFFLINE])

        // after 60s cooldown -> alerts again
        val later = AlertPolicy.evaluate(server, prev, offline, 160_000, first.lastAlertAt, true)
        assertEquals(1, later.decisions.size)
        assertEquals(160_000L, later.lastAlertAt[AlertKind.OFFLINE])

        // current clock moved backwards -> alert not stuck forever
        val rolledBack = AlertPolicy.evaluate(server, prev, offline, 50_000, first.lastAlertAt, true)
        assertEquals(1, rolledBack.decisions.size)
    }

    @Test
    fun recoveryAlertsOnlyOnTransition() {
        val prev = ServerStatus(online = false, latencyMs = 5000, error = "x")
        val cur = ServerStatus(online = true, latencyMs = 42)
        val eval = AlertPolicy.evaluate(server, prev, cur, 200_000, emptyMap(), true)
        assertEquals(1, eval.decisions.size)
        assertEquals(AlertKind.RECOVERED, eval.decisions[0].kind)
        assertEquals("서버 복구", eval.decisions[0].title)
        assertTrue(eval.decisions[0].body.contains("42ms"))

        val stillOnline = AlertPolicy.evaluate(server, cur, cur, 300_000, eval.lastAlertAt, true)
        assertTrue(stillOnline.decisions.isEmpty())
    }

    @Test
    fun overloadCombinesMetricsAndUsesCooldown() {
        val prev = ServerStatus(online = true, latencyMs = 10, cpuPercent = 20.0, memPercent = 20.0)
        val hot = ServerStatus(online = true, latencyMs = 10, cpuPercent = 93.2, memPercent = 95.0, diskPercent = 50.0)

        val eval = AlertPolicy.evaluate(server, prev, hot, 500_000, emptyMap(), true)
        assertEquals(1, eval.decisions.size)
        assertEquals(AlertKind.OVERLOAD, eval.decisions[0].kind)
        assertEquals("서버 과부하", eval.decisions[0].title)
        assertTrue(eval.decisions[0].body.contains("CPU 93.2%"))
        assertTrue(eval.decisions[0].body.contains("메모리 95.0%"))
        assertFalse(eval.decisions[0].body.contains("디스크"))
        assertEquals(500_000L, eval.lastAlertAt[AlertKind.OVERLOAD])

        // 5 min later still hot -> cooldown blocks
        val blocked = AlertPolicy.evaluate(server, hot, hot, 500_000 + 5 * 60_000L, eval.lastAlertAt, true)
        assertTrue(blocked.decisions.isEmpty())

        // 10 min later -> alerts again
        val repeat = AlertPolicy.evaluate(server, hot, hot, 500_000 + 10 * 60_000L, eval.lastAlertAt, true)
        assertEquals(1, repeat.decisions.size)
        assertEquals(AlertKind.OVERLOAD, repeat.decisions[0].kind)

        // 89.9 is not overload
        val warm = ServerStatus(online = true, latencyMs = 10, cpuPercent = 89.9, memPercent = 89.9)
        val noAlert = AlertPolicy.evaluate(server, prev, warm, 600_000, emptyMap(), true)
        assertTrue(noAlert.decisions.isEmpty())

        // disk and swap also trigger overload
        val diskHot = ServerStatus(online = true, latencyMs = 10, diskPercent = 90.0, swapPercent = 91.0)
        val diskEval = AlertPolicy.evaluate(server, prev, diskHot, 700_000, emptyMap(), true)
        assertEquals(1, diskEval.decisions.size)
        assertTrue(diskEval.decisions[0].body.contains("디스크 90.0%"))
        assertTrue(diskEval.decisions[0].body.contains("스왑 91.0%"))
    }

    @Test
    fun overloadDoesNotFireOnRecoverySample() {
        val prev = ServerStatus(online = false, latencyMs = 5000, error = "x")
        val cur = ServerStatus(online = true, latencyMs = 30, cpuPercent = 99.0)
        val eval = AlertPolicy.evaluate(server, prev, cur, 100_000, emptyMap(), true)
        assertEquals(1, eval.decisions.size)
        assertEquals(AlertKind.RECOVERED, eval.decisions[0].kind)
        assertNull(eval.lastAlertAt[AlertKind.OVERLOAD])
    }

    // ---------- ServerCodec ----------

    @Test
    fun serverCodecRoundTripAndTolerance() {
        val list = listOf(
            ServerConfig("a", "메인 오라클", "1.2.3.4", 8088, "/status", "tok"),
            ServerConfig("b", "서브", "example.com", 80, "/api/status", "")
        )
        val decoded = ServerCodec.decode(ServerCodec.encode(list))
        assertEquals(list, decoded)

        assertTrue(ServerCodec.decode(null).isEmpty())
        assertTrue(ServerCodec.decode("bad json").isEmpty())
        assertTrue(ServerCodec.decode("[1, 2]").isEmpty())

        val tolerant = ServerCodec.decode(
            """[
                {"id":"ok","name":"","host":"h","port":70000,"path":"status"},
                {"id":"","name":"nohost","host":"h"},
                {"id":"nohost","name":"x","host":""},
                {"id":"p2","host":"h2","port":0,"path":"/"}
            ]"""
        )
        assertEquals(2, tolerant.size)
        assertEquals("h", tolerant[0].name)
        assertEquals(8088, tolerant[0].port)
        assertEquals("/status", tolerant[0].path)
        assertEquals("/", tolerant[1].path)
        assertNotNull(tolerant[1].id)
    }
}
