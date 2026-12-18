package com.dsa.test03

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object ServerApi {

fun fetch(config: ServerConfig): ServerStatus {
val start = System.currentTimeMillis()
try {
val url = URL(config.statusUrl())
val conn = (url.openConnection() as HttpURLConnection).apply {
connectTimeout = 5000
readTimeout = 5000
requestMethod = "GET"
setRequestProperty("Connection", "close")
if (config.token.isNotBlank()) setRequestProperty("X-Status-Token", config.token)
}
val code = conn.responseCode
val latency = System.currentTimeMillis() - start
if (code in 200..299) {
val body = conn.inputStream.bufferedReader().use { it.readText() }
conn.disconnect()
return parseJson(body, latency)
}
conn.disconnect()
return ServerStatus(online = false, latencyMs = latency, error = "HTTP $code")
} catch (e: Exception) {
val latency = System.currentTimeMillis() - start
return ServerStatus(online = false, latencyMs = latency, error = e.message)
}
}

private fun parseJson(body: String, latency: Long): ServerStatus {
return try {
val o = JSONObject(body)
ServerStatus(
online = o.optBoolean("online", true),
latencyMs = latency,
cpuPercent = o.optDouble("cpu_percent", -1.0).takeIf { it >= 0 },
memPercent = o.optDouble("mem_percent", -1.0).takeIf { it >= 0 },
diskPercent = o.optDouble("disk_percent", -1.0).takeIf { it >= 0 },
uptimeSeconds = o.optLong("uptime_seconds", -1).takeIf { it >= 0 },
services = o.optJSONArray("services")?.let { arr ->
(0 until arr.length())
.map { arr.optString(it) }
.filter { it.isNotBlank() }
} ?: emptyList(),
logs = o.optJSONArray("logs")?.let { arr ->
(0 until arr.length())
.map { arr.optString(it) }
.filter { it.isNotBlank() }
} ?: emptyList(),
instanceLogs = o.optJSONArray("instance_logs")?.let { arr ->
(0 until arr.length())
.map { arr.optString(it) }
.filter { it.isNotBlank() }
} ?: emptyList()
)
} catch (e: Exception) {
// JSON이 아니어도 HTTP 응답이 왔으므로 온라인으로 처리
ServerStatus(online = true, latencyMs = latency)
}
}
}
