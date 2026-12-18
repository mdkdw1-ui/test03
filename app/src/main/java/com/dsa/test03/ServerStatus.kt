package com.dsa.test03

data class ServerStatus(
val online: Boolean,
val latencyMs: Long,
val cpuPercent: Double? = null,
val memPercent: Double? = null,
val diskPercent: Double? = null,
val uptimeSeconds: Long? = null,
val services: List<String> = emptyList(),
val logs: List<String> = emptyList(),
val instanceLogs: List<String> = emptyList(),
val error: String? = null
)
