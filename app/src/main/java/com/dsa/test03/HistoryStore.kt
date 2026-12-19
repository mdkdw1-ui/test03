package com.dsa.test03

import android.content.Context

/** 서버별 체크 히스토리를 SharedPreferences 에 저장합니다. 값이 작아(최대 150표본) apply 로 충분합니다. */
class HistoryStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("history_pref", Context.MODE_PRIVATE)

    fun load(serverId: String): List<HistorySample> {
        val key = keyOf(serverId)
        return HistoryLogic.decode(prefs.getString(key, null))
    }

    fun save(serverId: String, samples: List<HistorySample>) {
        val key = keyOf(serverId)
        if (samples.isEmpty()) {
            prefs.edit().remove(key).apply()
        } else {
            prefs.edit().putString(key, HistoryLogic.encode(samples)).apply()
        }
    }

    fun remove(serverId: String) {
        prefs.edit().remove(keyOf(serverId)).apply()
    }

    private fun keyOf(serverId: String): String = "h_" + serverId
}
