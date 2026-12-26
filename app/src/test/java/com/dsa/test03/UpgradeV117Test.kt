package com.dsa.test03

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v1.17: 홈 화면 서버 상태 위젯 — 스냅샷 저장(JSON), 위젯 문구·색·줄 규칙,
 * 매니페스트·레이아웃·MainActivity 배선 검사.
 */
class UpgradeV117Test {

    private fun entry(
        name: String,
        online: Boolean?,
        cpu: Double? = null,
        mem: Double? = null,
        disk: Double? = null,
        latency: Long? = null,
        error: String? = null,
        level: Int = 0
    ) = WidgetSnapshot.Entry(name, online, cpu, mem, disk, latency, error, level)

    // ---------- 서버 상태 → 위젯 항목 ----------

    @Test
    fun entryOfMapsPendingOfflineAndLevels() {
        val pending = WidgetSnapshot.entryOf("  ", null)
        assertTrue(pending.isPending())
        assertEquals("서버", pending.name)
        assertNull(pending.online)

        val offline = WidgetSnapshot.entryOf("oravm1", ServerStatus(online = false, latencyMs = 5000, error = "연결 거부"))
        assertTrue(offline.isOffline())
        assertEquals("연결 거부", offline.error)
        assertEquals(5000L, offline.latencyMs)

        val normal = WidgetSnapshot.entryOf(
            "oravm1",
            ServerStatus(online = true, latencyMs = 42, cpuPercent = 12.0, memPercent = 40.0, diskPercent = 55.0)
        )
        assertTrue(normal.isNormal())
        assertEquals(12.0, normal.cpuPercent!!, 1e-9)
        assertEquals(55.0, normal.diskPercent!!, 1e-9)
        assertFalse(normal.isWarn())
        assertFalse(normal.isDanger())

        val warn = WidgetSnapshot.entryOf("oravm1", ServerStatus(online = true, latencyMs = 30, cpuPercent = 80.0))
        assertTrue(warn.isWarn())
        assertEquals(WidgetSnapshot.LEVEL_WARN, warn.level)

        // 실패한 엔드포인트가 있으면 지표가 낮아도 주의.
        val failedCheck = WidgetSnapshot.entryOf(
            "oravm1",
            ServerStatus(
                online = true, latencyMs = 30, cpuPercent = 5.0,
                endpoints = listOf(EndpointCheck("api", ok = false))
            )
        )
        assertTrue(failedCheck.isWarn())

        val danger = WidgetSnapshot.entryOf(
            "oravm1",
            ServerStatus(online = true, latencyMs = 30, cpuPercent = 10.0, diskPercent = 95.0)
        )
        assertTrue(danger.isDanger())
        assertEquals(WidgetSnapshot.LEVEL_DANGER, danger.level)
    }

    // ---------- 요약·줄·색 ----------

    @Test
    fun summaryCoversAllStateCombinations() {
        assertEquals(WidgetText.EMPTY, WidgetText.summary(emptyList()))
        assertEquals("확인 중 2대", WidgetText.summary(listOf(entry("a", null), entry("b", null))))
        assertEquals("확인 중 1대", WidgetText.summary(listOf(entry("a", null))))
        assertEquals(
            "모두 정상 · 2대",
            WidgetText.summary(listOf(entry("a", true), entry("b", true, cpu = 10.0)))
        )
        assertEquals(
            "오프라인 1대 · 주의 1대 · 정상 1대",
            WidgetText.summary(listOf(entry("a", false), entry("b", true, level = 1), entry("c", true)))
        )
        assertEquals(
            "위험 1대 · 확인 중 1대",
            WidgetText.summary(listOf(entry("a", true, level = 2), entry("b", null)))
        )
        assertEquals("주의 1대", WidgetText.summary(listOf(entry("a", true, level = 1))))
    }

    @Test
    fun summaryColorFollowsWorstState() {
        assertEquals(WidgetText.COLOR_WHITE, WidgetText.summaryColor(emptyList()))
        assertEquals(WidgetText.COLOR_NORMAL, WidgetText.summaryColor(listOf(entry("a", true))))
        assertEquals(WidgetText.COLOR_WARN, WidgetText.summaryColor(listOf(entry("a", true), entry("b", true, level = 1))))
        assertEquals(WidgetText.COLOR_DANGER, WidgetText.summaryColor(listOf(entry("a", true, level = 1), entry("b", true, level = 2))))
        assertEquals(WidgetText.COLOR_DANGER, WidgetText.summaryColor(listOf(entry("a", true), entry("b", false))))
        assertEquals(WidgetText.COLOR_PENDING, WidgetText.summaryColor(listOf(entry("a", null))))
        assertEquals(WidgetText.COLOR_PENDING, WidgetText.summaryColor(listOf(entry("a", null), entry("b", true))))
    }

    @Test
    fun rowLineFormatsPendingOfflineAndMetrics() {
        assertEquals("○ oravm1 — 확인 중…", WidgetText.rowLine(entry("oravm1", null)))
        assertEquals("● oravm1 — 오프라인", WidgetText.rowLine(entry("oravm1", false)))
        assertEquals(
            "● oravm1 — 오프라인 (연결 거부)",
            WidgetText.rowLine(entry("oravm1", false, error = "연결 거부"))
        )
        // 지표 2개까지는 CPU·메모리를, 그다음 응답 시간.
        assertEquals(
            "● oravm1 — CPU 12% · 메모리 40% · 45ms",
            WidgetText.rowLine(entry("oravm1", true, cpu = 12.4, mem = 40.2, disk = 55.0, latency = 45))
        )
        // 메모리가 없으면 디스크가 두 번째 자리를 채웁니다.
        assertEquals(
            "● oravm1 — CPU 12% · 디스크 55% · 45ms",
            WidgetText.rowLine(entry("oravm1", true, cpu = 12.0, disk = 55.0, latency = 45))
        )
        assertEquals("● oravm1 — 45ms", WidgetText.rowLine(entry("oravm1", true, latency = 45)))
        assertEquals("● oravm1 — 온라인", WidgetText.rowLine(entry("oravm1", true)))
        assertTrue(WidgetText.rowLine(entry("oravm1", true, level = 1)).startsWith("▲ oravm1 — "))
        assertTrue(WidgetText.rowLine(entry("oravm1", true, level = 2)).startsWith("■ oravm1 — "))
        // 이름·오류가 길면 잘라 말줄임표를 붙입니다.
        val longName = WidgetText.rowLine(entry("아주긴이름의서버01", null))
        assertTrue(longName.contains("…"))
        val longErr = WidgetText.rowLine(entry("s", false, error = "아주 긴 오류 메시지입니다 정말로"))
        assertTrue(longErr.contains("…"))
        // 비율은 0~100으로 다듬습니다.
        assertTrue(WidgetText.rowLine(entry("s", true, cpu = 140.0)).contains("CPU 100%"))
    }

    @Test
    fun rowColorFollowsEntryState() {
        assertEquals(WidgetText.COLOR_PENDING, WidgetText.rowColor(entry("a", null)))
        assertEquals(WidgetText.COLOR_DANGER, WidgetText.rowColor(entry("a", false)))
        assertEquals(WidgetText.COLOR_DANGER, WidgetText.rowColor(entry("a", true, level = 2)))
        assertEquals(WidgetText.COLOR_WARN, WidgetText.rowColor(entry("a", true, level = 1)))
        assertEquals(WidgetText.COLOR_NORMAL, WidgetText.rowColor(entry("a", true)))
    }

    @Test
    fun rowsLimitToThreeAndCollapseRest() {
        assertEquals(listOf(WidgetText.EMPTY), WidgetText.rows(emptyList()))
        val two = listOf(entry("a", true), entry("b", false))
        assertEquals(2, WidgetText.rows(two).size)
        assertEquals("● a — 온라인", WidgetText.rows(two)[0])

        val three = listOf(entry("a", true), entry("b", true), entry("c", true))
        assertEquals(3, WidgetText.rows(three).size)

        val five = (1..5).map { entry("s$it", true) }
        val rows = WidgetText.rows(five)
        assertEquals(3, rows.size)
        assertEquals("● s1 — 온라인", rows[0])
        assertEquals("● s2 — 온라인", rows[1])
        assertEquals("+3대 더 — 앱에서 보기", rows[2])
    }

    @Test
    fun footerShowsPendingOrTimestamp() {
        assertEquals("아직 확인 전 · 탭하면 새로고침", WidgetText.footer(0L))
        assertEquals("아직 확인 전 · 탭하면 새로고침", WidgetText.footer(-5L))
        val footer = WidgetText.footer(1_700_000_000_000L)
        assertTrue(Regex("\\d{2}:\\d{2}:\\d{2} 갱신 · 탭하면 새로고침").matches(footer))
    }

    // ---------- 스냅샷 JSON ----------

    @Test
    fun snapshotRoundTripsThroughJson() {
        val snapshot = WidgetSnapshot(
            updatedAtMs = 1_700_000_123_000L,
            entries = listOf(
                entry("oravm1", true, cpu = 12.5, mem = 40.0, disk = null, latency = 45, level = 0),
                entry("oravm2", false, latency = 5000, error = "HTTP 401"),
                entry("새서버", null)
            )
        )
        val decoded = WidgetSnapshotCodec.decode(WidgetSnapshotCodec.encode(snapshot))
        assertEquals(snapshot.updatedAtMs, decoded.updatedAtMs)
        assertEquals(3, decoded.entries.size)
        assertEquals(snapshot.entries[0], decoded.entries[0])
        assertEquals(snapshot.entries[1], decoded.entries[1])
        assertEquals(snapshot.entries[2], decoded.entries[2])
        assertNull(decoded.entries[0].error)
        assertNull(decoded.entries[2].online)
        assertNull(decoded.entries[2].cpuPercent)
    }

    @Test
    fun snapshotCodecToleratesBrokenData() {
        assertTrue(WidgetSnapshotCodec.decode(null).entries.isEmpty())
        assertEquals(0L, WidgetSnapshotCodec.decode("").updatedAtMs)
        assertTrue(WidgetSnapshotCodec.decode("not json").entries.isEmpty())
        assertTrue(WidgetSnapshotCodec.decode("{\"entries\":\"x\"}").entries.isEmpty())

        // 이름이 없는 항목은 건너뛰고, level 은 0..2 로 다듬습니다.
        val lenient = WidgetSnapshotCodec.decode(
            """{"updatedAt":-10,"entries":[
                {"name":"","online":true},
                {"name":"ok","online":true,"cpu":33.3,"level":9},
                {"name":"neg","online":false,"latency":-1,"level":-4}
            ]}"""
        )
        assertEquals(0L, lenient.updatedAtMs)
        assertEquals(2, lenient.entries.size)
        assertEquals(WidgetSnapshot.LEVEL_DANGER, lenient.entries[0].level)
        assertEquals(33.3, lenient.entries[0].cpuPercent!!, 1e-9)
        assertEquals(0, lenient.entries[1].level)
        assertNull(lenient.entries[1].latencyMs)
    }

    @Test
    fun snapshotCodecKeepsAtMostSixEntries() {
        val many = (1..9).map { entry("s$it", true) }
        val decoded = WidgetSnapshotCodec.decode(WidgetSnapshotCodec.encode(WidgetSnapshot(1L, many)))
        assertEquals(WidgetSnapshotCodec.MAX_ENTRIES, decoded.entries.size)
        assertEquals("s1", decoded.entries.first().name)
    }

    // ---------- 버전·매니페스트·배선 ----------

    @Test
    fun versionIs117() {
        val gradle = source("build.gradle.kts")
        assertTrue("app/build.gradle.kts 를 찾지 못했습니다", gradle.isNotEmpty())
        assertTrue(gradle.contains("versionCode = 117"))
        assertTrue(gradle.contains("versionName = \"1.17\""))
    }

    @Test
    fun manifestDeclaresWidgetReceiverAndProviderInfo() {
        val manifest = source("src/main/AndroidManifest.xml")
        assertTrue(manifest.contains("StatusWidgetProvider"))
        assertTrue(manifest.contains("android.appwidget.action.APPWIDGET_UPDATE"))
        assertTrue(manifest.contains("android.appwidget.provider"))
        assertTrue(manifest.contains("@xml/status_widget_info"))
        assertTrue(manifest.contains("android:exported=\"true\""))
    }

    @Test
    fun widgetInfoAndLayoutHaveRequiredIds() {
        val info = source("src/main/res/xml/status_widget_info.xml")
        for (token in listOf(
            "appwidget-provider", "@layout/status_widget", "android:minWidth", "android:minHeight",
            "android:updatePeriodMillis=\"0\"", "home_screen", "targetCellWidth"
        )) {
            assertTrue("status_widget_info.xml 에 '$token' 이 필요합니다", info.contains(token))
        }
        val layout = source("src/main/res/layout/status_widget.xml")
        for (id in listOf(
            "widgetRoot", "widgetTitle", "widgetSummary", "widgetRow1", "widgetRow2", "widgetRow3",
            "widgetFooter"
        )) {
            assertTrue("status_widget.xml 에 @+id/$id 가 필요합니다", layout.contains("@+id/$id"))
        }
        val strings = source("src/main/res/values/strings.xml")
        assertTrue(strings.contains("name=\"widget_description\""))
        assertTrue(strings.contains("name=\"widget_title\""))
        assertTrue(source("src/main/res/drawable/widget_bg.xml").contains("<gradient"))
    }

    @Test
    fun providerAndMainActivityAreWired() {
        val provider = source("src/main/java/com/dsa/test03/StatusWidgetProvider.kt")
        for (token in listOf(
            "class StatusWidgetProvider : AppWidgetProvider()",
            "fun buildViews(context: Context, snapshot: WidgetSnapshot): RemoteViews",
            "fun publish(context: Context, snapshot: WidgetSnapshot)",
            "fun refreshAll(context: Context)",
            "RemoteViews(context.packageName, R.layout.status_widget)",
            "setOnClickPendingIntent(R.id.widgetRoot, pending)",
            "PendingIntent.getActivity(",
            "MainActivity::class.java",
            "WidgetText.summary(",
            "WidgetText.rows(",
            "WidgetText.footer(",
            "WidgetSnapshotCodec.decode(",
            "WidgetSnapshotCodec.encode("
        )) {
            assertTrue("StatusWidgetProvider.kt 에 '$token' 배선이 필요합니다", provider.contains(token))
        }
        val activity = source("src/main/java/com/dsa/test03/MainActivity.kt")
        assertTrue(activity.contains("StatusWidgetProvider.publish(this, snapshot)"))
        assertTrue(activity.contains("WidgetSnapshot.entryOf("))
    }

    // ---------- 도우미 ----------

    private fun source(relative: String): String {
        val dir = moduleDir() ?: return ""
        val file = File(dir, relative)
        return if (file.exists()) file.readText() else ""
    }

    private fun moduleDir(): File? {
        var current: File? = File(".").absoluteFile
        var guard = 0
        while (current != null && guard < 8) {
            if (File(current, "src/main/AndroidManifest.xml").exists()) return current
            val nested = File(current, "app/src/main/AndroidManifest.xml")
            if (nested.exists()) return File(current, "app")
            current = current.parentFile
            guard++
        }
        return null
    }
}
