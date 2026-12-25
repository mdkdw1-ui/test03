package com.dsa.test03

/**
 * 자동 갱신 간격 정책.
 * - 평소에는 사용자가 고른 간격(15/30/60초) 그대로.
 * - 확인한 모든 서버가 오프라인이면(폰 네트워크 문제 등) 라운드마다 간격을 2배 → 4배까지 늘려
 *   배터리와 서버 부담을 줄입니다. 하나라도 온라인이 되면 즉시 원래 간격으로 돌아옵니다.
 */
object PollingLogic {

    const val MAX_BACKOFF_FACTOR = 4
    const val MAX_DELAY_MS = 240_000L

    fun nextDelayMs(intervalMs: Long, offlineRounds: Int): Long {
        val base = intervalMs.coerceAtLeast(1_000L)
        if (offlineRounds <= 0) return base
        val exponent = offlineRounds.coerceIn(1, 2)
        val factor = minOf(1L shl exponent, MAX_BACKOFF_FACTOR.toLong())
        return (base * factor).coerceAtMost(MAX_DELAY_MS)
    }

    fun isBackedOff(offlineRounds: Int): Boolean = offlineRounds > 0

    /** 라운드 결과(서버별 온라인 여부)로 연속 오프라인 라운드 수를 갱신합니다. */
    fun nextOfflineRounds(previous: Int, checked: Int, online: Int): Int {
        if (checked <= 0) return 0
        return if (online == 0) (previous.coerceAtLeast(0) + 1).coerceAtMost(8) else 0
    }

    fun delayLabel(intervalMs: Long, offlineRounds: Int): String {
        val sec = nextDelayMs(intervalMs, offlineRounds) / 1000L
        return sec.toString() + "초"
    }
}
