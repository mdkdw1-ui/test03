package com.dsa.test03

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** 체크 히스토리 한 표본. */
data class HistorySample(
    val timestampMs: Long,
    val online: Boolean,
    val latencyMs: Long,
    val cpuPercent: Double? = null,
    val memPercent: Double? = null,
    val diskPercent: Double? = null,
    val netRxBps: Double? = null,
    val netTxBps: Double? = null
)

/** 연속 오프라인 구간. */
data class Incident(val startMs: Long, val endMs: Long, val ongoing: Boolean = false) {
    val durationMs: Long get() = (endMs - startMs).coerceAtLeast(0L)
}

data class HistoryStats(
    val samples: Int,
    val onlineSamples: Int,
    val uptimePercent: Double,
    val avgLatencyMs: Double?,
    val maxLatencyMs: Long?,
    val firstMs: Long?,
    val lastMs: Long?
)

/**
 * 히스토리 저장/집계/네트워크 속도 계산 순수 로직.
 * Android 프레임워크 없이 JVM 테스트로 검증합니다.
 */
object HistoryLogic {

    /** 서버당 보관하는 최대 표본 수. 15초 간격이면 약 37분, 30초면 약 75분, 60초면 약 2.5시간. */
    const val MAX_SAMPLES = 150

    fun append(
        existing: List<HistorySample>,
        sample: HistorySample,
        max: Int = MAX_SAMPLES
    ): List<HistorySample> {
        val limit = max.coerceAtLeast(1)
        val out = ArrayList<HistorySample>(existing.size + 1)
        out.addAll(existing)
        // 시계가 뒤로 가는 표본(기기 시각 보정 등)은 뒤에 붙이되 정렬은 유지하지 않고 보관만 합니다.
        out.add(sample)
        while (out.size > limit) out.removeAt(0)
        return out
    }

    private fun finiteOrNull(value: Double?): Double? =
        if (value == null || value.isNaN() || value.isInfinite()) null else value

    fun encode(samples: List<HistorySample>): String {
        val arr = JSONArray()
        for (s in samples) {
            val o = JSONObject()
            o.put("t", s.timestampMs)
            o.put("o", if (s.online) 1 else 0)
            o.put("l", s.latencyMs.coerceAtLeast(0L))
            finiteOrNull(s.cpuPercent)?.let { o.put("c", it) }
            finiteOrNull(s.memPercent)?.let { o.put("m", it) }
            finiteOrNull(s.diskPercent)?.let { o.put("d", it) }
            finiteOrNull(s.netRxBps)?.let { o.put("r", it) }
            finiteOrNull(s.netTxBps)?.let { o.put("x", it) }
            arr.put(o)
        }
        return arr.toString()
    }

    fun decode(json: String?): List<HistorySample> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(json)
            val out = ArrayList<HistorySample>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val t = o.optLong("t", -1L)
                if (t <= 0L) continue
                val latency = o.optLong("l", 0L).coerceAtLeast(0L)
                out.add(
                    HistorySample(
                        timestampMs = t,
                        online = o.optInt("o", 0) != 0 || o.optBoolean("o", false),
                        latencyMs = latency,
                        cpuPercent = optFiniteDouble(o, "c"),
                        memPercent = optFiniteDouble(o, "m"),
                        diskPercent = optFiniteDouble(o, "d"),
                        netRxBps = optFiniteDouble(o, "r"),
                        netTxBps = optFiniteDouble(o, "x")
                    )
                )
            }
            out.takeLast(MAX_SAMPLES)
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun optFiniteDouble(o: JSONObject, key: String): Double? {
        if (!o.has(key) || o.isNull(key)) return null
        val v = o.optDouble(key, Double.NaN)
        return if (v.isNaN() || v.isInfinite()) null else v
    }

    fun stats(samples: List<HistorySample>): HistoryStats {
        if (samples.isEmpty()) {
            return HistoryStats(0, 0, 0.0, null, null, null, null)
        }
        val online = samples.filter { it.online }
        val latencies = online.map { it.latencyMs }
        val uptime = online.size * 100.0 / samples.size
        return HistoryStats(
            samples = samples.size,
            onlineSamples = online.size,
            uptimePercent = uptime,
            avgLatencyMs = if (latencies.isEmpty()) null else latencies.average(),
            maxLatencyMs = latencies.maxOrNull(),
            firstMs = samples.first().timestampMs,
            lastMs = samples.last().timestampMs
        )
    }

    /** 연속 오프라인 구간 목록 (최신이 뒤). 표본이 아닌 시간 구간은 추정하지 않습니다. */
    fun incidents(samples: List<HistorySample>): List<Incident> {
        val out = ArrayList<Incident>()
        if (samples.isEmpty()) return out
        var start: Long? = null
        for (i in samples.indices) {
            val s = samples[i]
            if (!s.online) {
                if (start == null) start = s.timestampMs
            } else if (start != null) {
                out.add(Incident(startMs = start, endMs = s.timestampMs, ongoing = false))
                start = null
            }
        }
        val open = start
        if (open != null) {
            out.add(Incident(startMs = open, endMs = samples.last().timestampMs, ongoing = true))
        }
        return out
    }

    fun formatIncident(incident: Incident): String {
        val span = formatSpan(incident.durationMs)
        val endLabel = if (incident.ongoing) "진행 중" else formatClock(incident.endMs)
        return formatClock(incident.startMs) + " ~ " + endLabel + " (" + span + ")"
    }

    fun formatSpan(durationMs: Long): String {
        val totalSec = (durationMs.coerceAtLeast(0L) / 1000L)
        val h = totalSec / 3600
        val m = (totalSec % 3600) / 60
        val s = totalSec % 60
        val sb = StringBuilder()
        if (h > 0) sb.append(h).append("시간 ")
        if (m > 0) sb.append(m).append("분 ")
        if (h == 0L && (s > 0 || m == 0L)) sb.append(s).append("초")
        return sb.toString().trim()
    }

    fun formatClock(timestampMs: Long): String =
        java.text.SimpleDateFormat("HH:mm:ss", Locale.KOREA).format(java.util.Date(timestampMs))

    fun cpuSeries(samples: List<HistorySample>): List<Float> =
        samples.mapNotNull { finiteOrNull(it.cpuPercent)?.toFloat() }

    fun memSeries(samples: List<HistorySample>): List<Float> =
        samples.mapNotNull { finiteOrNull(it.memPercent)?.toFloat() }

    fun diskSeries(samples: List<HistorySample>): List<Float> =
        samples.mapNotNull { finiteOrNull(it.diskPercent)?.toFloat() }

    fun latencySeries(samples: List<HistorySample>): List<Float> =
        samples.filter { it.online }.map { it.latencyMs.toFloat() }

    fun rxSeries(samples: List<HistorySample>): List<Float> =
        samples.mapNotNull { finiteOrNull(it.netRxBps)?.toFloat() }

    fun txSeries(samples: List<HistorySample>): List<Float> =
        samples.mapNotNull { finiteOrNull(it.netTxBps)?.toFloat() }

    /**
     * 서버가 속도(net_rx_bps)를 안 주고 누적 바이트만 줄 때, 이전 표본과의 차이로 초당 속도를 계산합니다.
     * 카운터가 줄었거나(재부팅/래핑) 시간차가 0 이하이면 null.
     */
    fun rateFromCounters(
        prevTimeMs: Long,
        prevBytes: Double,
        nowTimeMs: Long,
        nowBytes: Double
    ): Double? {
        if (prevBytes < 0.0 || nowBytes < 0.0) return null
        val dt = nowTimeMs - prevTimeMs
        if (dt <= 0L) return null
        val delta = nowBytes - prevBytes
        if (delta < 0.0) return null
        val rate = delta * 1000.0 / dt.toDouble()
        if (rate.isNaN() || rate.isInfinite() || rate < 0.0) return null
        return rate
    }
}
