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
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

companion object {
private const val CHANNEL_ID = "server_status"
private const val REFRESH_INTERVAL_MS = 30_000L
private const val REQ_NOTIF = 1001
}

private lateinit var store: ServerStore
private lateinit var adapter: ServerAdapter
private lateinit var recyclerView: RecyclerView
private lateinit var emptyText: TextView
private lateinit var summaryText: TextView
private lateinit var lastUpdatedText: TextView

private val statusMap = mutableMapOf<String, ServerStatus>()
private val onlineMap = mutableMapOf<String, Boolean>()
private val handler = Handler(Looper.getMainLooper())
private val executor = Executors.newFixedThreadPool(4)

private val refreshRunnable = object : Runnable {
override fun run() {
refreshAll()
handler.postDelayed(this, REFRESH_INTERVAL_MS)
}
}

override fun onCreate(savedInstanceState: Bundle?) {
super.onCreate(savedInstanceState)
setContentView(R.layout.activity_main)
setupInsets()
createNotificationChannel()
requestNotificationPermission()

store = ServerStore(this)
recyclerView = findViewById(R.id.recyclerView)
emptyText = findViewById(R.id.emptyText)
summaryText = findViewById(R.id.summaryText)
lastUpdatedText = findViewById(R.id.lastUpdatedText)

adapter = ServerAdapter(
onRefresh = { refreshOne(it) },
onEdit = { openEdit(it) },
onDelete = { confirmDelete(it) }
)
recyclerView.layoutManager = LinearLayoutManager(this)
recyclerView.adapter = adapter

findViewById<View>(R.id.refreshAllButton).setOnClickListener { refreshAll() }
findViewById<View>(R.id.addButton).setOnClickListener {
startActivity(Intent(this, ServerEditActivity::class.java))
}
findViewById<View>(R.id.guideButton).setOnClickListener {
startActivity(Intent(this, SetupGuideActivity::class.java))
}
}

override fun onResume() {
super.onResume()
handler.removeCallbacks(refreshRunnable)
handler.post(refreshRunnable)
}

override fun onPause() {
super.onPause()
handler.removeCallbacks(refreshRunnable)
}

override fun onDestroy() {
super.onDestroy()
executor.shutdownNow()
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
updateAdapter(servers)
servers.forEach { refreshOne(it) }
}

private fun refreshOne(server: ServerConfig) {
executor.execute {
val status = ServerApi.fetch(server)
runOnUiThread {
if (isFinishing || isDestroyed) return@runOnUiThread
val wasOnline = onlineMap[server.id]
statusMap[server.id] = status
if (wasOnline == true && !status.online) {
notifyOffline(server)
}
onlineMap[server.id] = status.online
lastUpdatedText.text = "마지막 갱신 " + java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.KOREA).format(java.util.Date()) + " · 30초마다 자동 갱신"
updateAdapter(store.loadAll())
}
}
}

private fun updateAdapter(servers: List<ServerConfig>) {
emptyText.visibility = if (servers.isEmpty()) View.VISIBLE else View.GONE
recyclerView.visibility = if (servers.isEmpty()) View.GONE else View.VISIBLE
adapter.submit(servers.map { it to statusMap[it.id] })
val online = servers.count { statusMap[it.id]?.online == true }
val checked = servers.count { statusMap.containsKey(it.id) }
summaryText.text = when {
servers.isEmpty() -> "등록된 서버가 없습니다"
checked < servers.size -> "확인 중 · 온라인 " + online + " / " + servers.size
online == servers.size -> "● 모두 온라인 · " + online + " / " + servers.size
online == 0 -> "● 모두 오프라인 · 0 / " + servers.size
else -> "● 온라인 " + online + " / " + servers.size + " · 오프라인 " + (servers.size - online)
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
.setMessage("'" + config.name + "' 서버를 삭제할까요?")
.setPositiveButton("삭제") { _, _ ->
store.delete(config.id)
statusMap.remove(config.id)
onlineMap.remove(config.id)
updateAdapter(store.loadAll())
}
.setNegativeButton("취소", null)
.show()
}

private fun createNotificationChannel() {
if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
val channel = NotificationChannel(
CHANNEL_ID,
"서버 상태 알림",
NotificationManager.IMPORTANCE_DEFAULT
).apply {
description = "서버가 오프라인이 되면 알림을 보냅니다."
}
getSystemService(NotificationManager::class.java)
.createNotificationChannel(channel)
}
}

private fun requestNotificationPermission() {
if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
!= PackageManager.PERMISSION_GRANTED
) {
requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIF)
}
}
}

private fun notifyOffline(server: ServerConfig) {
if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
!= PackageManager.PERMISSION_GRANTED
) return
}
val intent = Intent(this, MainActivity::class.java).apply {
flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
}
val pi = PendingIntent.getActivity(
this,
server.id.hashCode(),
intent,
PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
)
val body = server.name + " (" + server.host + ":" + server.port + ") 응답 없음"
val notif = NotificationCompat.Builder(this, CHANNEL_ID)
.setSmallIcon(android.R.drawable.stat_sys_warning)
.setContentTitle("서버 오프라인")
.setContentText(body)
.setPriority(NotificationCompat.PRIORITY_DEFAULT)
.setContentIntent(pi)
.setAutoCancel(true)
.build()
getSystemService(NotificationManager::class.java)
.notify(server.id.hashCode(), notif)
}
}
