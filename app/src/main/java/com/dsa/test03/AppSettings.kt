package com.dsa.test03

import android.content.Context

/** 앱 설정: 자동 갱신 주기(15/30/60초)와 알림 사용 여부. */
class AppSettings(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("settings_pref", Context.MODE_PRIVATE)

    var pollIntervalMs: Long
        get() = prefs.getLong(KEY_INTERVAL, DEFAULT_INTERVAL_MS).let { ms ->
            if (ms in ALLOWED_INTERVALS) ms else DEFAULT_INTERVAL_MS
        }
        set(value) {
            val safe = if (value in ALLOWED_INTERVALS) value else DEFAULT_INTERVAL_MS
            prefs.edit().putLong(KEY_INTERVAL, safe).apply()
        }

    var notificationsEnabled: Boolean
        get() = prefs.getBoolean(KEY_NOTIFY, true)
        set(value) {
            prefs.edit().putBoolean(KEY_NOTIFY, value).apply()
        }

    companion object {
        const val KEY_INTERVAL = "poll_interval_ms"
        const val KEY_NOTIFY = "notifications_enabled"
        const val DEFAULT_INTERVAL_MS = 30_000L
        val ALLOWED_INTERVALS = setOf(15_000L, 30_000L, 60_000L)
    }
}
