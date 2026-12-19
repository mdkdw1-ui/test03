package com.dsa.test03

enum class AlertKind { OFFLINE, RECOVERED, OVERLOAD }

data class AlertDecision(val kind: AlertKind, val title: String, val body: String)

data class AlertEvaluation(
    val decisions: List<AlertDecision>,
    val lastAlertAt: Map<AlertKind, Long>
)

/**
 * 오프라인 / 복구 / 과부하 알림을 결정하는 순수 정책.
 * - 오프라인: 온라인 → 오프라인 전이 시(쿨다운으로 연속 중복 방지)
 * - 복구: 오프라인 → 온라인 전이 시
 * - 과부하: CPU·메모리·디스크·스왑 중 90% 이상, 같은 유형은 10분 쿨다운
 * 첫 표본(prev == null)에서는 알림을 보내지 않습니다.
 */
object AlertPolicy {

    const val OFFLINE_COOLDOWN_MS = 60_000L
    const val OVERLOAD_COOLDOWN_MS = 10 * 60_000L

    fun evaluate(
        server: ServerConfig,
        prev: ServerStatus?,
        cur: ServerStatus,
        nowMs: Long,
        lastAlertAt: Map<AlertKind, Long>,
        notificationsEnabled: Boolean
    ): AlertEvaluation {
        val updated = lastAlertAt.toMutableMap()
        if (!notificationsEnabled || prev == null) {
            return AlertEvaluation(emptyList(), updated)
        }
        val decisions = ArrayList<AlertDecision>(2)
        val label = server.name + " (" + server.host + ":" + server.port + ")"

        if (prev.online && !cur.online) {
            if (cooldownElapsed(updated[AlertKind.OFFLINE], nowMs, OFFLINE_COOLDOWN_MS)) {
                val reason = StatusLogic.errorReason(cur.error)
                decisions.add(
                    AlertDecision(
                        kind = AlertKind.OFFLINE,
                        title = "서버 오프라인",
                        body = label + " 응답 없음 · " + reason
                    )
                )
                updated[AlertKind.OFFLINE] = nowMs
            }
        } else if (!prev.online && cur.online) {
            decisions.add(
                AlertDecision(
                    kind = AlertKind.RECOVERED,
                    title = "서버 복구",
                    body = label + " 다시 온라인 · 응답 " + cur.latencyMs + "ms"
                )
            )
        }

        if (prev.online && cur.online) {
            val overloaded = ArrayList<String>(4)
            cur.cpuPercent?.takeIf { it >= StatusLogic.DANGER_THRESHOLD }?.let {
                overloaded.add("CPU " + StatusLogic.formatPercent(it))
            }
            cur.memPercent?.takeIf { it >= StatusLogic.DANGER_THRESHOLD }?.let {
                overloaded.add("메모리 " + StatusLogic.formatPercent(it))
            }
            cur.diskPercent?.takeIf { it >= StatusLogic.DANGER_THRESHOLD }?.let {
                overloaded.add("디스크 " + StatusLogic.formatPercent(it))
            }
            cur.swapPercent?.takeIf { it >= StatusLogic.DANGER_THRESHOLD }?.let {
                overloaded.add("스왑 " + StatusLogic.formatPercent(it))
            }
            if (overloaded.isNotEmpty() &&
                cooldownElapsed(updated[AlertKind.OVERLOAD], nowMs, OVERLOAD_COOLDOWN_MS)
            ) {
                decisions.add(
                    AlertDecision(
                        kind = AlertKind.OVERLOAD,
                        title = "서버 과부하",
                        body = label + " · " + overloaded.joinToString(" · ")
                    )
                )
                updated[AlertKind.OVERLOAD] = nowMs
            }
        }

        return AlertEvaluation(decisions, updated)
    }

    private fun cooldownElapsed(lastMs: Long?, nowMs: Long, cooldownMs: Long): Boolean {
        if (lastMs == null) return true
        // 기기 시각이 뒤로 조정된 경우에도 알림이 영원히 막히지 않게 합니다.
        if (nowMs < lastMs) return true
        return nowMs - lastMs >= cooldownMs
    }
}
