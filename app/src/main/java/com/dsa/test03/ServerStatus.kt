package com.dsa.test03

/** 원격 재시작 같은 서버 동작(서버 스크립트가 actions 로 광고하는 것만 표시). */
data class ServerAction(
    val id: String,
    val label: String,
    val kind: String = "",
    val target: String = ""
)

/** systemd 서비스 상태 (v2 스크립트의 service_states). */
data class ServiceState(
    val name: String,
    val active: String = "",
    val sub: String = "",
    val description: String = "",
    val restartable: Boolean = false
) {
    fun isRunning(): Boolean = active.equals("active", ignoreCase = true) &&
        (sub.isBlank() || sub.equals("running", ignoreCase = true))

    fun isFailed(): Boolean = active.equals("failed", ignoreCase = true) || sub.equals("failed", ignoreCase = true)

    fun isRestarting(): Boolean = !isFailed() && !isRunning() &&
        (active.equals("activating", ignoreCase = true) || sub.equals("auto-restart", ignoreCase = true))

    fun isStopped(): Boolean = !isFailed() && !isRestarting() &&
        (active.equals("inactive", ignoreCase = true) || active.equals("deactivating", ignoreCase = true))
}

/** Docker 컨테이너 상태 (v2 스크립트의 docker). */
data class DockerContainer(
    val name: String,
    val image: String = "",
    val state: String = "",
    val status: String = "",
    val restartable: Boolean = false
) {
    fun isRunning(): Boolean = state.equals("running", ignoreCase = true)

    fun isUnhealthy(): Boolean = state.equals("restarting", ignoreCase = true) ||
        state.equals("dead", ignoreCase = true) || state.equals("paused", ignoreCase = true)
}

/** 열린 포트 (v2 스크립트의 ports). */
data class ListeningPort(
    val port: Int,
    val name: String = "",
    val process: String = ""
)

/** API 엔드포인트 응답 점검 결과 (v2 스크립트의 endpoints). */
data class EndpointCheck(
    val name: String,
    val url: String = "",
    val ok: Boolean = false,
    val status: Int = 0,
    val latencyMs: Long = 0L
)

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
    val error: String? = null,
    // ---- v1.15 추가 (구버전 스크립트에서는 모두 비어 있음) ----
    val cpuCores: Int? = null,
    val loadAvg: List<Double> = emptyList(),
    val memTotalMb: Double? = null,
    val memUsedMb: Double? = null,
    val swapPercent: Double? = null,
    val diskTotalGb: Double? = null,
    val diskUsedGb: Double? = null,
    val netRxBps: Double? = null,
    val netTxBps: Double? = null,
    val netRxTotal: Double? = null,
    val netTxTotal: Double? = null,
    val serviceStates: List<ServiceState> = emptyList(),
    val docker: List<DockerContainer> = emptyList(),
    val ports: List<ListeningPort> = emptyList(),
    val endpoints: List<EndpointCheck> = emptyList(),
    val actions: List<ServerAction> = emptyList(),
    val scriptVersion: Int = 1
) {
    /** 리소스 사용률 중 하나라도 주의(75%) 이상인지. */
    fun hasWarning(): Boolean = listOfNotNull(cpuPercent, memPercent, diskPercent, swapPercent)
        .any { it >= StatusLogic.WARN_THRESHOLD }

    /** 리소스 사용률 중 하나라도 위험(90%) 이상인지. */
    fun hasDanger(): Boolean = listOfNotNull(cpuPercent, memPercent, diskPercent, swapPercent)
        .any { it >= StatusLogic.DANGER_THRESHOLD }

    /** 실패한 엔드포인트나 서비스/컨테이너가 있는지. (의도적으로 멈춘 컨테이너는 경고로 세지 않음) */
    fun hasFailedChecks(): Boolean = endpoints.any { !it.ok } ||
        serviceStates.any { it.isFailed() } ||
        docker.any {
            it.state.equals("restarting", ignoreCase = true) || it.state.equals("dead", ignoreCase = true)
        }
}
