package com.dsa.test03

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * v1.17: 홈 화면 위젯(`StatusWidgetProvider`)이 마지막으로 받은 서버 상태를
 * 보여 주기 위한 스냅샷입니다. 순수 Kotlin + JSON 직렬화만 써서 JVM 단위
 * 테스트로 검증합니다.
 *
 * state: null = 아직 확인 전, true = 온라인, false = 오프라인.
 * level: 0 = 정상, 1 = 주의(75% 이상 또는 실패한 점검), 2 = 위험(90% 이상).
 */
data class WidgetSnapshot(
    val updatedAtMs: Long = 0L,
    val entries: List<Entry> = emptyList()
) {
    data class Entry(
        val name: String,
        val online: Boolean? = null,
        val cpuPercent: Double? = null,
        val memPercent: Double? = null,
        val diskPercent: Double? = null,
        val latencyMs: Long? = null,
        val error: String? = null,
        val level: Int = 0
    ) {
        fun isPending(): Boolean = online == null
        fun isOffline(): Boolean = online == false
        fun isWarn(): Boolean = online == true && level == 1
        fun isDanger(): Boolean = online == true && level >= 2
        fun isNormal(): Boolean = online == true && level <= 0
    }

    companion object {
        const val LEVEL_NORMAL = 0
        const val LEVEL_WARN = 1
        const val LEVEL_DANGER = 2

        /** 화면의 [ServerStatus]에서 위젯용 항목을 만듭니다. status 가 null 이면 '확인 중'. */
        fun entryOf(name: String, status: ServerStatus?): Entry {
            val safeName = name.trim().ifEmpty { "서버" }
            if (status == null) return Entry(name = safeName)
            if (!status.online) {
                return Entry(
                    name = safeName,
                    online = false,
                    latencyMs = status.latencyMs,
                    error = status.error
                )
            }
            val level = when {
                status.hasDanger() -> LEVEL_DANGER
                status.hasWarning() || status.hasFailedChecks() -> LEVEL_WARN
                else -> LEVEL_NORMAL
            }
            return Entry(
                name = safeName,
                online = true,
                cpuPercent = status.cpuPercent,
                memPercent = status.memPercent,
                diskPercent = status.diskPercent,
                latencyMs = status.latencyMs,
                level = level
            )
        }
    }
}

/** 위젯 스냅샷 SharedPreferences 저장용 JSON 직렬화. 깨진 값은 빈 스냅샷으로 돌려줍니다. */
object WidgetSnapshotCodec {

    fun encode(snapshot: WidgetSnapshot): String {
        val arr = JSONArray()
        for (e in snapshot.entries) {
            arr.put(
                JSONObject().apply {
                    put("name", e.name)
                    if (e.online == null) put("online", JSONObject.NULL) else put("online", e.online)
                    e.cpuPercent?.let { put("cpu", it) }
                    e.memPercent?.let { put("mem", it) }
                    e.diskPercent?.let { put("disk", it) }
                    e.latencyMs?.let { put("latency", it) }
                    e.error?.let { put("error", it) }
                    put("level", e.level)
                }
            )
        }
        return JSONObject().apply {
            put("updatedAt", snapshot.updatedAtMs)
            put("entries", arr)
        }.toString()
    }

    fun decode(json: String?): WidgetSnapshot {
        if (json.isNullOrBlank()) return WidgetSnapshot()
        return try {
            val root = JSONObject(json)
            val updatedAt = root.optLong("updatedAt", 0L)
            val arr = root.optJSONArray("entries") ?: JSONArray()
            val entries = ArrayList<WidgetSnapshot.Entry>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val name = o.optString("name").trim()
                if (name.isEmpty()) continue
                val online = when {
                    !o.has("online") || o.isNull("online") -> null
                    else -> o.optBoolean("online")
                }
                val latency = if (o.has("latency")) o.optLong("latency").takeIf { it >= 0 } else null
                entries.add(
                    WidgetSnapshot.Entry(
                        name = name,
                        online = online,
                        cpuPercent = optDoubleOrNull(o, "cpu"),
                        memPercent = optDoubleOrNull(o, "mem"),
                        diskPercent = optDoubleOrNull(o, "disk"),
                        latencyMs = latency,
                        error = o.optString("error").ifBlank { null },
                        level = o.optInt("level", 0).coerceIn(0, 2)
                    )
                )
            }
            WidgetSnapshot(updatedAtMs = updatedAt.coerceAtLeast(0L), entries = entries.take(MAX_ENTRIES))
        } catch (e: Exception) {
            WidgetSnapshot()
        }
    }

    private fun optDoubleOrNull(o: JSONObject, key: String): Double? {
        if (!o.has(key) || o.isNull(key)) return null
        val v = o.optDouble(key, Double.NaN)
        return if (v.isNaN()) null else v
    }

    /** 위젯에 보여 줄 수 있는 최대 서버 수. 앱이 더 많이 갖고 있으면 앞의 것만 보입니다. */
    const val MAX_ENTRIES = 6
}

/** 위젯에 그릴 문구·색을 정하는 순수 로직. */
object WidgetText {

    const val TITLE = "오라클 서버확인"
    const val EMPTY = "앱에서 서버를 추가하세요"
    const val PENDING = "확인 중…"
    const val ROWS_MAX = 3

    const val COLOR_NORMAL = 0xFF6EE7B7.toInt()
    const val COLOR_WARN = 0xFFFCD34D.toInt()
    const val COLOR_DANGER = 0xFFFCA5A5.toInt()
    const val COLOR_PENDING = 0xFFBFD4FF.toInt()
    const val COLOR_WHITE = 0xFFFFFFFF.toInt()

    data class Counts(val total: Int, val normal: Int, val warn: Int, val danger: Int, val offline: Int, val pending: Int)

    fun counts(entries: List<WidgetSnapshot.Entry>): Counts {
        var normal = 0; var warn = 0; var danger = 0; var offline = 0; var pending = 0
        for (e in entries) {
            when {
                e.isPending() -> pending++
                e.isOffline() -> offline++
                e.isDanger() -> danger++
                e.isWarn() -> warn++
                else -> normal++
            }
        }
        return Counts(entries.size, normal, warn, danger, offline, pending)
    }

    /**
     * 헤더 한 줄 요약.
     * 예: "모두 정상 · 2대", "오프라인 1대 · 주의 1대 · 정상 1대", "확인 중…"
     */
    fun summary(entries: List<WidgetSnapshot.Entry>): String {
        if (entries.isEmpty()) return EMPTY
        val c = counts(entries)
        if (c.offline == 0 && c.danger == 0 && c.warn == 0 && c.pending == 0) {
            return "모두 정상 · ${c.normal}대"
        }
        val parts = ArrayList<String>(4)
        if (c.offline > 0) parts.add("오프라인 ${c.offline}대")
        if (c.danger > 0) parts.add("위험 ${c.danger}대")
        if (c.warn > 0) parts.add("주의 ${c.warn}대")
        if (c.normal > 0) parts.add("정상 ${c.normal}대")
        if (c.pending > 0) parts.add("확인 중 ${c.pending}대")
        return parts.joinToString(" · ")
    }

    fun summaryColor(entries: List<WidgetSnapshot.Entry>): Int {
        if (entries.isEmpty()) return COLOR_WHITE
        val c = counts(entries)
        return when {
            c.offline > 0 || c.danger > 0 -> COLOR_DANGER
            c.warn > 0 -> COLOR_WARN
            c.pending > 0 && c.normal == 0 -> COLOR_PENDING
            c.pending > 0 -> COLOR_PENDING
            else -> COLOR_NORMAL
        }
    }

    /** 서버 한 줄. 예: "● oravm1 — CPU 12% · 메모리 40% · 45ms" / "● oravm1 — 오프라인 (연결 거부)" */
    fun rowLine(e: WidgetSnapshot.Entry, maxName: Int = 12): String {
        val name = if (e.name.length > maxName) e.name.take(maxName - 1) + "…" else e.name
        if (e.isPending()) return "○ $name — $PENDING"
        if (e.isOffline()) {
            val err = e.error?.trim()?.takeIf { it.isNotEmpty() }?.let {
                if (it.length > 14) it.take(13) + "…" else it
            }
            return "● $name — 오프라인" + (if (err != null) " ($err)" else "")
        }
        val metrics = ArrayList<String>(4)
        e.cpuPercent?.let { metrics.add("CPU " + percent(it)) }
        e.memPercent?.let { metrics.add("메모리 " + percent(it)) }
        if (metrics.size < 2) e.diskPercent?.let { metrics.add("디스크 " + percent(it)) }
        e.latencyMs?.let { metrics.add("${it}ms") }
        val prefix = when {
            e.isDanger() -> "■"
            e.isWarn() -> "▲"
            else -> "●"
        }
        val tail = if (metrics.isEmpty()) "온라인" else metrics.joinToString(" · ")
        return "$prefix $name — $tail"
    }

    fun rowColor(e: WidgetSnapshot.Entry): Int = when {
        e.isPending() -> COLOR_PENDING
        e.isOffline() || e.isDanger() -> COLOR_DANGER
        e.isWarn() -> COLOR_WARN
        else -> COLOR_NORMAL
    }

    /** 위젯에 보여 줄 서버 줄들. 최대 [ROWS_MAX]개이고, 넘치면 마지막 줄을 "+N대 더"로 바꿉니다. */
    fun rows(entries: List<WidgetSnapshot.Entry>): List<String> {
        if (entries.isEmpty()) return listOf(EMPTY)
        if (entries.size <= ROWS_MAX) return entries.map { rowLine(it) }
        val shown = entries.take(ROWS_MAX - 1).map { rowLine(it) }
        val rest = entries.size - (ROWS_MAX - 1)
        return shown + "+${rest}대 더 — 앱에서 보기"
    }

    /** 아래 줄: 마지막 갱신 시각과 탭하면 새로고침된다는 안내. */
    fun footer(updatedAtMs: Long): String {
        if (updatedAtMs <= 0L) return "아직 확인 전 · 탭하면 새로고침"
        val stamp = SimpleDateFormat("HH:mm:ss", Locale.KOREA).format(Date(updatedAtMs))
        return "$stamp 갱신 · 탭하면 새로고침"
    }

    private fun percent(v: Double): String = "${v.coerceIn(0.0, 100.0).roundToInt()}%"
}
