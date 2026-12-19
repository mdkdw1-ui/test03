package com.dsa.test03

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

data class ActionResult(val ok: Boolean, val message: String)

object ServerApi {

    const val CONNECT_TIMEOUT_MS = 5_000
    const val READ_TIMEOUT_MS = 8_000
    const val ACTION_CONNECT_TIMEOUT_MS = 5_000
    const val ACTION_READ_TIMEOUT_MS = 20_000

    private const val MAX_BODY_BYTES = 512 * 1024
    private const val MAX_LOG_LINES = 300
    private const val MAX_LOG_LINE_CHARS = 4000

    fun fetch(
        config: ServerConfig,
        connectTimeoutMs: Int = CONNECT_TIMEOUT_MS,
        readTimeoutMs: Int = READ_TIMEOUT_MS
    ): ServerStatus {
        val start = System.currentTimeMillis()
        var conn: HttpURLConnection? = null
        try {
            val url = URL(config.statusUrl())
            conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = connectTimeoutMs.coerceAtLeast(100)
                readTimeout = readTimeoutMs.coerceAtLeast(100)
                requestMethod = "GET"
                useCaches = false
                instanceFollowRedirects = true
                setRequestProperty("Connection", "close")
                setRequestProperty("Accept", "application/json")
                if (config.token.isNotBlank()) setRequestProperty("X-Status-Token", config.token)
            }
            val code = conn.responseCode
            val latency = System.currentTimeMillis() - start
            if (code in 200..299) {
                val body = conn.inputStream.use { readLimited(it, MAX_BODY_BYTES) }
                return parseStatus(body, latency)
            }
            // 오류 응답 본문을 비워 연결을 정리합니다.
            runCatching { conn.errorStream?.use { readLimited(it, 2048) } }
            return ServerStatus(online = false, latencyMs = latency, error = "HTTP $code")
        } catch (e: Exception) {
            val latency = System.currentTimeMillis() - start
            return ServerStatus(online = false, latencyMs = latency, error = StatusLogic.sanitizeError(e))
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    /** 서버 스크립트의 POST /action 에 원격 재시작 요청을 보냅니다. */
    fun executeAction(
        config: ServerConfig,
        actionId: String,
        connectTimeoutMs: Int = ACTION_CONNECT_TIMEOUT_MS,
        readTimeoutMs: Int = ACTION_READ_TIMEOUT_MS
    ): ActionResult {
        if (actionId.isBlank()) return ActionResult(false, "동작 이름이 비어 있습니다")
        var conn: HttpURLConnection? = null
        try {
            val bodyBytes = JSONObject().put("id", actionId).toString().toByteArray(Charsets.UTF_8)
            val url = URL(config.actionUrl())
            conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = connectTimeoutMs.coerceAtLeast(100)
                readTimeout = readTimeoutMs.coerceAtLeast(100)
                requestMethod = "POST"
                doOutput = true
                useCaches = false
                instanceFollowRedirects = false
                setRequestProperty("Connection", "close")
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
                if (config.token.isNotBlank()) setRequestProperty("X-Status-Token", config.token)
                setFixedLengthStreamingMode(bodyBytes.size)
            }
            conn.outputStream.use { it.write(bodyBytes) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.use { readLimited(it, 16 * 1024) }
            return parseActionResult(code, text)
        } catch (e: Exception) {
            return ActionResult(false, StatusLogic.sanitizeError(e) ?: "요청 실패")
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    fun parseActionResult(code: Int, body: String?): ActionResult {
        if (code == 401) return ActionResult(false, "토큰 불일치 (401)")
        val trimmed = body?.trim().orEmpty()
        if (trimmed.isNotEmpty()) {
            try {
                val o = JSONObject(trimmed)
                val ok = o.optBoolean("ok", code in 200..299)
                val msg = o.optString("message", "").trim()
                if (msg.isNotEmpty()) return ActionResult(ok, msg)
                return ActionResult(ok, if (ok) "완료했습니다" else "실패했습니다 (HTTP $code)")
            } catch (e: Exception) {
                // JSON 이 아니면 아래 기본 메시지로
            }
        }
        return if (code in 200..299) {
            ActionResult(true, "요청을 보냈습니다 (HTTP $code)")
        } else {
            ActionResult(false, StatusLogic.errorReason("HTTP $code"))
        }
    }

    private fun readLimited(input: InputStream, maxBytes: Int): String {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (total < maxBytes) {
            val read = input.read(buf)
            if (read <= 0) break
            val take = minOf(read, maxBytes - total)
            out.write(buf, 0, take)
            total += take
            if (take < read) break
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }

    /** /status JSON 을 ServerStatus 로. v1(기존)·v2(확장) 모두 지원하고 깨진 본문은 온라인으로 처리합니다. */
    fun parseStatus(body: String, latency: Long): ServerStatus {
        return try {
            val o = JSONObject(body)
            ServerStatus(
                online = o.optBoolean("online", true),
                latencyMs = latency,
                cpuPercent = optPercent(o, "cpu_percent"),
                memPercent = optPercent(o, "mem_percent"),
                diskPercent = optPercent(o, "disk_percent"),
                uptimeSeconds = optNonNegativeLong(o, "uptime_seconds"),
                services = stringList(o, "services"),
                logs = stringList(o, "logs"),
                instanceLogs = stringList(o, "instance_logs"),
                error = null,
                cpuCores = optPositiveInt(o, "cpu_cores"),
                loadAvg = optLoadAvg(o, "load_avg"),
                memTotalMb = optNonNegativeDouble(o, "mem_total_mb"),
                memUsedMb = optNonNegativeDouble(o, "mem_used_mb"),
                swapPercent = optPercent(o, "swap_percent"),
                diskTotalGb = optNonNegativeDouble(o, "disk_total_gb"),
                diskUsedGb = optNonNegativeDouble(o, "disk_used_gb"),
                netRxBps = optNonNegativeDouble(o, "net_rx_bps"),
                netTxBps = optNonNegativeDouble(o, "net_tx_bps"),
                netRxTotal = optNonNegativeDouble(o, "net_rx_total"),
                netTxTotal = optNonNegativeDouble(o, "net_tx_total"),
                serviceStates = parseServiceStates(o.optJSONArray("service_states")),
                docker = parseDocker(o.optJSONArray("docker")),
                ports = parsePorts(o.optJSONArray("ports")),
                endpoints = parseEndpoints(o.optJSONArray("endpoints")),
                actions = parseActions(o.optJSONArray("actions")),
                scriptVersion = o.optInt("version", 1).coerceAtLeast(1)
            )
        } catch (e: Exception) {
            // JSON 이 아니어도 HTTP 응답이 왔으므로 온라인으로 처리합니다 (기존 동작 유지).
            ServerStatus(online = true, latencyMs = latency)
        }
    }

    private fun optPercent(o: JSONObject, key: String): Double? {
        val v = optNonNegativeDouble(o, key) ?: return null
        return v.coerceIn(0.0, 100.0)
    }

    private fun optNonNegativeDouble(o: JSONObject, key: String): Double? {
        if (!o.has(key) || o.isNull(key)) return null
        val v = o.optDouble(key, Double.NaN)
        if (v.isNaN() || v.isInfinite() || v < 0.0) return null
        return v
    }

    private fun optNonNegativeLong(o: JSONObject, key: String): Long? {
        if (!o.has(key) || o.isNull(key)) return null
        val v = o.optLong(key, -1L)
        return if (v >= 0L) v else null
    }

    private fun optPositiveInt(o: JSONObject, key: String): Int? {
        if (!o.has(key) || o.isNull(key)) return null
        val v = o.optInt(key, -1)
        return if (v > 0) v else null
    }

    private fun optLoadAvg(o: JSONObject, key: String): List<Double> {
        val arr = o.optJSONArray(key) ?: return emptyList()
        val out = ArrayList<Double>(3)
        for (i in 0 until minOf(arr.length(), 3)) {
            val v = arr.optDouble(i, Double.NaN)
            if (!v.isNaN() && !v.isInfinite() && v >= 0.0) out.add(v)
        }
        return out
    }

    private fun stringList(o: JSONObject, key: String): List<String> {
        val arr = o.optJSONArray(key) ?: return emptyList()
        val out = ArrayList<String>(minOf(arr.length(), MAX_LOG_LINES))
        for (i in 0 until arr.length()) {
            if (out.size >= MAX_LOG_LINES) break
            val raw = arr.opt(i)
            if (raw is String && raw.isNotBlank()) out.add(raw.take(MAX_LOG_LINE_CHARS))
        }
        return out
    }

    private fun parseServiceStates(arr: JSONArray?): List<ServiceState> {
        if (arr == null) return emptyList()
        val out = ArrayList<ServiceState>()
        for (i in 0 until minOf(arr.length(), 60)) {
            val o = arr.optJSONObject(i)
            if (o == null) {
                val raw = arr.opt(i)
                if (raw is String && raw.isNotBlank()) {
                    // 문자열 배열만 보내는 변형도 허용
                    out.add(ServiceState(name = raw.removeSuffix(".service")))
                }
                continue
            }
            val name = o.optString("name", "").removeSuffix(".service").trim()
            if (name.isEmpty()) continue
            out.add(
                ServiceState(
                    name = name,
                    active = o.optString("active", ""),
                    sub = o.optString("sub", ""),
                    description = o.optString("description", "").take(120),
                    restartable = o.optBoolean("restartable", false)
                )
            )
        }
        return out
    }

    private fun parseDocker(arr: JSONArray?): List<DockerContainer> {
        if (arr == null) return emptyList()
        val out = ArrayList<DockerContainer>()
        for (i in 0 until minOf(arr.length(), 60)) {
            val o = arr.optJSONObject(i)
            if (o == null) {
                val raw = arr.opt(i)
                if (raw is String && raw.isNotBlank()) {
                    out.add(DockerContainer(name = raw, state = "running"))
                }
                continue
            }
            val name = o.optString("name", "").trim()
            if (name.isEmpty()) continue
            out.add(
                DockerContainer(
                    name = name,
                    image = o.optString("image", "").take(80),
                    state = o.optString("state", ""),
                    status = o.optString("status", "").take(80),
                    restartable = o.optBoolean("restartable", false)
                )
            )
        }
        return out
    }

    private fun parsePorts(arr: JSONArray?): List<ListeningPort> {
        if (arr == null) return emptyList()
        val out = ArrayList<ListeningPort>()
        for (i in 0 until minOf(arr.length(), 60)) {
            val o = arr.optJSONObject(i)
            if (o != null) {
                val port = o.optInt("port", -1)
                if (port !in 1..65535) continue
                out.add(
                    ListeningPort(
                        port = port,
                        name = o.optString("name", "").take(40),
                        process = o.optString("process", "").take(40)
                    )
                )
            } else {
                val port = arr.optInt(i, -1)
                if (port in 1..65535) out.add(ListeningPort(port = port))
            }
        }
        return out
    }

    private fun parseEndpoints(arr: JSONArray?): List<EndpointCheck> {
        if (arr == null) return emptyList()
        val out = ArrayList<EndpointCheck>()
        for (i in 0 until minOf(arr.length(), 30)) {
            val o = arr.optJSONObject(i) ?: continue
            val url = o.optString("url", "")
            val name = o.optString("name", "").ifBlank { url }.take(80)
            if (name.isEmpty()) continue
            val status = o.optInt("status", 0).let { if (it in 0..999) it else 0 }
            out.add(
                EndpointCheck(
                    name = name,
                    url = url.take(300),
                    ok = o.optBoolean("ok", status in 200..499),
                    status = status,
                    latencyMs = o.optLong("latency_ms", 0L).coerceIn(0L, 600_000L)
                )
            )
        }
        return out
    }

    private fun parseActions(arr: JSONArray?): List<ServerAction> {
        if (arr == null) return emptyList()
        val out = ArrayList<ServerAction>()
        for (i in 0 until minOf(arr.length(), 20)) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id", "").trim()
            if (id.isEmpty()) continue
            val kind = o.optString("kind", "")
            val target = o.optString("target", "")
            out.add(
                ServerAction(
                    id = id.take(120),
                    label = o.optString("label", "").ifBlank { target.ifBlank { id.substringAfter(":", id) } }.take(40),
                    kind = kind.take(40),
                    target = target.take(80)
                )
            )
        }
        return out
    }
}
