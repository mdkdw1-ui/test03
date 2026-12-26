package com.dsa.test03

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

class MainActivity : AppCompatActivity() {

    companion object {
        private const val CHANNEL_ID = "server_status"
        private const val REQ_NOTIF = 1001
        private const val NOTIFY_ID_STRIDE = 31
    }

    private lateinit var store: ServerStore
    private lateinit var historyStore: HistoryStore
    private lateinit var settings: AppSettings
    private lateinit var adapter: ServerAdapter
    private lateinit var recyclerView: RecyclerView
    private lateinit var emptyText: TextView
    private lateinit var summaryText: TextView
    private lateinit var lastUpdatedText: TextView

    private val statusMap = mutableMapOf<String, ServerStatus>()
    private val historyMap = mutableMapOf<String, List<HistorySample>>()
    private val lastAlertAtMap = mutableMapOf<String, Map<AlertKind, Long>>()
    private val netCounters = mutableMapOf<String, NetCounters>()

    private data class NetCounters(val timeMs: Long, val rxTotal: Double, val txTotal: Double)

    private val inFlight = HashSet<String>()
    private val inFlightLock = Any()
    private val netLock = Any()

    private val handler = Handler(Looper.getMainLooper())
    private val executor = Executors.newFixedThreadPool(4)
    private var resumed = false

    /** 모든 서버가 연속으로 오프라인인 라운드 수. 1 이상이면 자동 갱신 간격을 완화합니다. */
    private var offlineRounds = 0
    private var lastUpdatedAtMs: Long? = null

    private val refreshRunnable = object : Runnable {
        override fun run() {
            if (!resumed) return
            val servers = store.loadAll()
            val checked = servers.count { statusMap.containsKey(it.id) }
            val online = servers.count { statusMap[it.id]?.online == true }
            offlineRounds = PollingLogic.nextOfflineRounds(offlineRounds, checked, online)
            refreshAll()
            updateStatusLine(lastUpdatedAtMs)
            handler.postDelayed(this, PollingLogic.nextDelayMs(settings.pollIntervalMs, offlineRounds))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        setupInsets()
        createNotificationChannel()

        store = ServerStore(this)
        historyStore = HistoryStore(this)
        settings = AppSettings(this)
        if (settings.notificationsEnabled) requestNotificationPermission()

        recyclerView = findViewById(R.id.recyclerView)
        emptyText = findViewById(R.id.emptyText)
        summaryText = findViewById(R.id.summaryText)
        lastUpdatedText = findViewById(R.id.lastUpdatedText)

        adapter = ServerAdapter(
            onRefresh = { refreshOne(it) },
            onEdit = { openEdit(it) },
            onDelete = { confirmDelete(it) },
            onLogs = { config, status ->
                LogViewerDialog.show(
                    this,
                    config.name,
                    status?.logs ?: emptyList(),
                    status?.instanceLogs ?: emptyList()
                )
            },
            onHistory = { config, history ->
                HistoryDialog.show(this, config.name, historyMap[config.id] ?: history)
            },
            onAction = { config, action -> confirmAction(config, action) }
        )
        recyclerView.layoutManager = LinearLayoutManager(this)
        recyclerView.adapter = adapter
        recyclerView.itemAnimator = null

        findViewById<View>(R.id.refreshAllButton).setOnClickListener {
            // 수동 새로고침은 완화된 간격을 풀고 원래 주기로 돌아갑니다.
            offlineRounds = 0
            refreshAll()
            updateStatusLine(lastUpdatedAtMs)
            handler.removeCallbacks(refreshRunnable)
            if (resumed) handler.postDelayed(refreshRunnable, settings.pollIntervalMs)
        }
        findViewById<View>(R.id.addButton).setOnClickListener {
            startActivity(Intent(this, ServerEditActivity::class.java))
        }
        findViewById<View>(R.id.guideButton).setOnClickListener {
            startActivity(Intent(this, SetupGuideActivity::class.java))
        }

        setupIntervalChips()
        setupNotifyChip()
        lastUpdatedText.text = "자동 갱신 " + intervalLabel() + " · 아직 확인 전"
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        offlineRounds = 0
        handler.removeCallbacks(refreshRunnable)
        handler.post(refreshRunnable)
    }

    override fun onPause() {
        super.onPause()
        resumed = false
        handler.removeCallbacks(refreshRunnable)
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacksAndMessages(null)
        executor.shutdownNow()
    }

    private fun setupIntervalChips() {
        val group = findViewById<ChipGroup>(R.id.intervalChipGroup)
        val chip15 = findViewById<Chip>(R.id.chip15)
        val chip30 = findViewById<Chip>(R.id.chip30)
        val chip60 = findViewById<Chip>(R.id.chip60)
        when (settings.pollIntervalMs) {
            15_000L -> chip15.isChecked = true
            60_000L -> chip60.isChecked = true
            else -> chip30.isChecked = true
        }
        group.setOnCheckedStateChangeListener { _, checkedIds ->
            val ms = when (checkedIds.firstOrNull()) {
                R.id.chip15 -> 15_000L
                R.id.chip60 -> 60_000L
                else -> 30_000L
            }
            if (ms != settings.pollIntervalMs) {
                settings.pollIntervalMs = ms
                offlineRounds = 0
                lastUpdatedText.text = "자동 갱신 " + intervalLabel() + "로 변경"
                handler.removeCallbacks(refreshRunnable)
                if (resumed) handler.postDelayed(refreshRunnable, ms)
            }
        }
    }

    private fun setupNotifyChip() {
        val chip = findViewById<Chip>(R.id.notifyChip)
        chip.isChecked = settings.notificationsEnabled
        updateNotifyChipText(chip)
        chip.setOnCheckedChangeListener { _, isChecked ->
            settings.notificationsEnabled = isChecked
            updateNotifyChipText(chip)
            if (isChecked) requestNotificationPermission()
        }
    }

    private fun updateNotifyChipText(chip: Chip) {
        chip.text = if (settings.notificationsEnabled) "🔔 알림" else "🔕 알림"
    }

    private fun intervalLabel(): String = (settings.pollIntervalMs / 1000L).toString() + "초"

    /** 마지막 갱신 시각과 현재 자동 갱신 간격(완화 상태 포함)을 헤더에 표시합니다. */
    private fun updateStatusLine(lastAtMs: Long?) {
        val intervalPart = if (PollingLogic.isBackedOff(offlineRounds)) {
            "연결 실패로 " + PollingLogic.delayLabel(settings.pollIntervalMs, offlineRounds) + " 간격 완화"
        } else {
            "자동 갱신 " + intervalLabel()
        }
        lastUpdatedText.text = if (lastAtMs != null) {
            "마지막 갱신 " + SimpleDateFormat("HH:mm:ss", Locale.KOREA).format(Date(lastAtMs)) + " · " + intervalPart
        } else {
            intervalPart
        }
    }

    private fun setupInsets() {
        val root = findViewById<View>(R.id.rootLayout)
        val basePadding = (16 * resources.displayMetrics.density).toInt()
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime()
            )
            view.setPadding(
                basePadding + bars.left,
                basePadding + bars.top,
                basePadding + bars.right,
                basePadding + bars.bottom
            )
            insets
        }
    }

    private fun refreshAll() {
        val servers = store.loadAll()
        for (s in servers) {
            if (!historyMap.containsKey(s.id)) {
                historyMap[s.id] = historyStore.load(s.id)
            }
        }
        updateAdapter(servers)
        servers.forEach { refreshOne(it) }
    }

    private fun refreshOne(server: ServerConfig) {
        synchronized(inFlightLock) {
            if (server.id in inFlight) return
            inFlight.add(server.id)
        }
        if (executor.isShutdown) {
            synchronized(inFlightLock) { inFlight.remove(server.id) }
            return
        }
        try {
            executor.execute {
                try {
                    val fetched = ServerApi.fetch(server)
                    val now = System.currentTimeMillis()
                    val status = enrichNetRate(server, fetched, now)
                    val sample = HistorySample(
                        timestampMs = now,
                        online = status.online,
                        latencyMs = status.latencyMs,
                        cpuPercent = status.cpuPercent,
                        memPercent = status.memPercent,
                        diskPercent = status.diskPercent,
                        netRxBps = status.netRxBps,
                        netTxBps = status.netTxBps
                    )
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        // 요청 도중 삭제된 서버라면 결과를 버립니다.
                        val latestServers = store.loadAll()
                        if (latestServers.none { it.id == server.id }) return@runOnUiThread
                        val prev = statusMap[server.id]
                        statusMap[server.id] = status
                        val updatedHistory = HistoryLogic.append(
                            historyMap[server.id] ?: emptyList(),
                            sample,
                            HistoryLogic.MAX_SAMPLES
                        )
                        historyMap[server.id] = updatedHistory
                        historyStore.save(server.id, updatedHistory)
                        evaluateAlerts(server, prev, status, now)
                        if (status.online) {
                            val wasBackedOff = PollingLogic.isBackedOff(offlineRounds)
                            offlineRounds = 0
                            if (wasBackedOff && resumed) {
                                // 복구되면 완화된 간격을 풀고 원래 주기로 되돌립니다.
                                handler.removeCallbacks(refreshRunnable)
                                handler.postDelayed(refreshRunnable, settings.pollIntervalMs)
                            }
                        }
                        lastUpdatedAtMs = now
                        updateStatusLine(now)
                        updateAdapter(latestServers)
                    }
                } catch (e: Exception) {
                    // ServerApi 가 예외를 내부에서 처리하지만, 혹시 새어 나와도 스레드가 죽지 않게 합니다.
                } finally {
                    synchronized(inFlightLock) { inFlight.remove(server.id) }
                }
            }
        } catch (e: RejectedExecutionException) {
            synchronized(inFlightLock) { inFlight.remove(server.id) }
        }
    }

    /**
     * 서버가 net_rx_bps 를 안 주는(v1 또는 첫 표본) 경우 누적 바이트 차이로 속도를 계산합니다.
     * 계산한 속도는 ServerStatus 에 넣어 카드와 히스토리에 반영합니다.
     */
    private fun enrichNetRate(server: ServerConfig, status: ServerStatus, nowMs: Long): ServerStatus {
        if (!status.online) return status
        val rxTotal = status.netRxTotal
        val txTotal = status.netTxTotal
        if (rxTotal == null || txTotal == null) return status
        synchronized(netLock) {
            val prev = netCounters[server.id]
            var result = status
            if (prev != null) {
                val rx = status.netRxBps
                    ?: HistoryLogic.rateFromCounters(prev.timeMs, prev.rxTotal, nowMs, rxTotal)
                val tx = status.netTxBps
                    ?: HistoryLogic.rateFromCounters(prev.timeMs, prev.txTotal, nowMs, txTotal)
                if (rx != status.netRxBps || tx != status.netTxBps) {
                    result = status.copy(netRxBps = rx, netTxBps = tx)
                }
            }
            netCounters[server.id] = NetCounters(nowMs, rxTotal, txTotal)
            return result
        }
    }

    private fun evaluateAlerts(server: ServerConfig, prev: ServerStatus?, cur: ServerStatus, nowMs: Long) {
        val evaluation = AlertPolicy.evaluate(
            server = server,
            prev = prev,
            cur = cur,
            nowMs = nowMs,
            lastAlertAt = lastAlertAtMap[server.id].orEmpty(),
            notificationsEnabled = settings.notificationsEnabled
        )
        if (evaluation.lastAlertAt.isNotEmpty()) {
            lastAlertAtMap[server.id] = evaluation.lastAlertAt
        }
        for (decision in evaluation.decisions) {
            postAlertNotification(server, decision)
        }
    }

    private fun updateAdapter(servers: List<ServerConfig>) {
        emptyText.visibility = if (servers.isEmpty()) View.VISIBLE else View.GONE
        recyclerView.visibility = if (servers.isEmpty()) View.GONE else View.VISIBLE
        val rows = servers.map { s ->
            val history = historyMap[s.id] ?: emptyList()
            ServerRow(
                config = s,
                status = statusMap[s.id],
                history = history,
                stats = HistoryLogic.stats(history)
            )
        }
        adapter.submit(rows)
        val summary = StatusLogic.summarize(servers.map { statusMap[it.id] })
        summaryText.text = StatusLogic.summaryText(summary)
        summaryText.setTextColor(
            when {
                summary.total == 0 -> 0xFFFFFFFF.toInt()
                summary.checked < summary.total -> 0xFFBFD4FF.toInt()
                summary.offline > 0 -> 0xFFFCA5A5.toInt()
                summary.warn > 0 -> 0xFFFCD34D.toInt()
                else -> 0xFF6EE7B7.toInt()
            }
        )
        // v1.17: 홈 화면 위젯에도 지금 상태를 저장하고 다시 그립니다.
        runCatching {
            val snapshot = WidgetSnapshot(
                updatedAtMs = lastUpdatedAtMs ?: 0L,
                entries = servers.map { s ->
                    WidgetSnapshot.entryOf(s.name, statusMap[s.id])
                }
            )
            StatusWidgetProvider.publish(this, snapshot)
        }
    }

    private fun openEdit(config: ServerConfig) {
        val intent = Intent(this, ServerEditActivity::class.java).apply {
            putExtra(ServerEditActivity.EXTRA_ID, config.id)
            putExtra(ServerEditActivity.EXTRA_NAME, config.name)
            putExtra(ServerEditActivity.EXTRA_HOST, config.host)
            putExtra(ServerEditActivity.EXTRA_PORT, config.port)
            putExtra(ServerEditActivity.EXTRA_PATH, config.path)
            putExtra(ServerEditActivity.EXTRA_TOKEN, config.token)
        }
        startActivity(intent)
    }

    private fun confirmDelete(config: ServerConfig) {
        AlertDialog.Builder(this)
            .setTitle("서버 삭제")
            .setMessage("'" + config.name + "' 서버를 삭제할까요?\n점검 기록도 함께 지워집니다.")
            .setPositiveButton("삭제") { _, _ ->
                store.delete(config.id)
                statusMap.remove(config.id)
                historyMap.remove(config.id)
                historyStore.remove(config.id)
                lastAlertAtMap.remove(config.id)
                synchronized(netLock) { netCounters.remove(config.id) }
                val nm = getSystemService(NotificationManager::class.java)
                for (kind in AlertKind.values()) {
                    nm.cancel(config.id.hashCode() * NOTIFY_ID_STRIDE + kind.ordinal)
                }
                updateAdapter(store.loadAll())
            }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun confirmAction(server: ServerConfig, action: ServerAction) {
        AlertDialog.Builder(this)
            .setTitle("원격 동작")
            .setMessage("'" + server.name + "' 서버에서\n'" + action.label + "' 을(를) 실행할까요?\n\n서버에 즉시 반영됩니다.")
            .setPositiveButton("실행") { _, _ -> runAction(server, action) }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun runAction(server: ServerConfig, action: ServerAction) {
        if (executor.isShutdown) return
        Toast.makeText(this, action.label + " 요청 중…", Toast.LENGTH_SHORT).show()
        try {
            executor.execute {
                val result = ServerApi.executeAction(server, action.id)
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    AlertDialog.Builder(this)
                        .setTitle(if (result.ok) "완료" else "실패")
                        .setMessage(result.message)
                        .setPositiveButton("확인", null)
                        .show()
                    if (result.ok) {
                        val latest = store.loadAll().firstOrNull { it.id == server.id }
                        if (latest != null) {
                            handler.postDelayed({ if (resumed) refreshOne(latest) }, 1500L)
                        }
                    }
                }
            }
        } catch (e: RejectedExecutionException) {
            Toast.makeText(this, "요청을 보낼 수 없습니다", Toast.LENGTH_SHORT).show()
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "서버 상태 알림",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "서버 오프라인·복구·과부하 알림을 보냅니다."
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIF)
            }
        }
    }

    private fun canNotify(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        }
        return true
    }

    private fun postAlertNotification(server: ServerConfig, decision: AlertDecision) {
        if (!canNotify()) return
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val requestCode = server.id.hashCode() * NOTIFY_ID_STRIDE + decision.kind.ordinal
        val pi = PendingIntent.getActivity(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notif = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle(decision.title)
            .setContentText(decision.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(decision.body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(requestCode, notif)
        // 복구 알림이 오면 같은 서버의 오프라인 알림은 정리합니다.
        if (decision.kind == AlertKind.RECOVERED) {
            nm.cancel(server.id.hashCode() * NOTIFY_ID_STRIDE + AlertKind.OFFLINE.ordinal)
        }
    }
}
