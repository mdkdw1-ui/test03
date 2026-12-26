package com.dsa.test03

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews

/**
 * v1.17: 홈 화면 서버 상태 위젯.
 *
 * 앱이 마지막으로 확인한 상태를 [WidgetStore] 스냅샷에서 읽어 보여 줍니다.
 * 새로고침은 위젯을 탭해 앱을 여는 순간 일어나고(앱이 화면에 뜨면 바로
 * 다시 확인), 앱이 확인을 마칠 때마다 [publish]로 위젯을 다시 그립니다.
 * 문구·색 규칙은 [WidgetText], 저장 형식은 [WidgetSnapshotCodec]에 있습니다.
 */
class StatusWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val snapshot = WidgetStore.load(context)
        for (id in appWidgetIds) {
            appWidgetManager.updateAppWidget(id, buildViews(context, snapshot))
        }
    }

    companion object {

        /** 위젯 하나의 화면(RemoteViews)을 스냅샷으로 채웁니다. */
        fun buildViews(context: Context, snapshot: WidgetSnapshot): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.status_widget)
            views.setTextViewText(R.id.widgetTitle, WidgetText.TITLE)
            views.setTextViewText(R.id.widgetSummary, WidgetText.summary(snapshot.entries))
            views.setTextColor(R.id.widgetSummary, WidgetText.summaryColor(snapshot.entries))
            val rowIds = intArrayOf(R.id.widgetRow1, R.id.widgetRow2, R.id.widgetRow3)
            val lines = WidgetText.rows(snapshot.entries)
            for (i in rowIds.indices) {
                if (i < lines.size) {
                    views.setViewVisibility(rowIds[i], View.VISIBLE)
                    views.setTextViewText(rowIds[i], lines[i])
                    views.setTextColor(
                        rowIds[i],
                        if (i < snapshot.entries.size) {
                            WidgetText.rowColor(snapshot.entries[i])
                        } else {
                            WidgetText.COLOR_PENDING
                        }
                    )
                } else {
                    views.setViewVisibility(rowIds[i], View.GONE)
                }
            }
            views.setTextViewText(R.id.widgetFooter, WidgetText.footer(snapshot.updatedAtMs))
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val pending = PendingIntent.getActivity(
                context,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widgetRoot, pending)
            return views
        }

        /** 앱이 확인한 상태를 위젯 스냅샷에 저장하고, 홈 화면 위젯이 있으면 다시 그립니다. */
        fun publish(context: Context, snapshot: WidgetSnapshot) {
            WidgetStore.save(context, snapshot)
            refreshAll(context)
        }

        /** 홈 화면에 놓인 위젯들을 지금 스냅샷으로 다시 그립니다. */
        fun refreshAll(context: Context) {
            val app = context.applicationContext
            val manager = AppWidgetManager.getInstance(app) ?: return
            val ids = manager.getAppWidgetIds(
                ComponentName(app, StatusWidgetProvider::class.java)
            )
            if (ids.isEmpty()) return
            val views = buildViews(app, WidgetStore.load(app))
            for (id in ids) manager.updateAppWidget(id, views)
        }
    }
}

/** 위젯 스냅샷 SharedPreferences 저장소. */
object WidgetStore {
    private const val PREFS = "widget_pref"
    private const val KEY_SNAPSHOT = "snapshot_v117"

    fun load(context: Context): WidgetSnapshot {
        val prefs = context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return WidgetSnapshotCodec.decode(prefs.getString(KEY_SNAPSHOT, null))
    }

    fun save(context: Context, snapshot: WidgetSnapshot) {
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SNAPSHOT, WidgetSnapshotCodec.encode(snapshot))
            .apply()
    }
}
