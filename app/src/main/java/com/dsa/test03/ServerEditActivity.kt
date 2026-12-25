package com.dsa.test03

import android.graphics.Color
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

class ServerEditActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_ID = "id"
        const val EXTRA_NAME = "name"
        const val EXTRA_HOST = "host"
        const val EXTRA_PORT = "port"
        const val EXTRA_PATH = "path"
        const val EXTRA_TOKEN = "token"
        private const val TEST_CONNECT_TIMEOUT_MS = 3_500
        private const val TEST_READ_TIMEOUT_MS = 5_000
    }

    private lateinit var store: ServerStore
    private var editId: String? = null
    private val testExecutor = Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_server_edit)
        setupInsets()

        store = ServerStore(this)

        val titleView = findViewById<TextView>(R.id.editTitle)
        val nameEdit = findViewById<EditText>(R.id.nameEdit)
        val hostEdit = findViewById<EditText>(R.id.hostEdit)
        val portEdit = findViewById<EditText>(R.id.portEdit)
        val pathEdit = findViewById<EditText>(R.id.pathEdit)
        val tokenEdit = findViewById<EditText>(R.id.tokenEdit)
        val urlPreview = findViewById<TextView>(R.id.urlPreviewText)
        val testBtn = findViewById<Button>(R.id.testButton)
        val testResult = findViewById<TextView>(R.id.testResultText)
        val saveBtn = findViewById<Button>(R.id.saveButton)
        val cancelBtn = findViewById<Button>(R.id.cancelButton)

        editId = intent.getStringExtra(EXTRA_ID)
        if (editId != null) {
            titleView.text = "서버 수정"
            nameEdit.setText(intent.getStringExtra(EXTRA_NAME) ?: "")
            hostEdit.setText(intent.getStringExtra(EXTRA_HOST) ?: "")
            portEdit.setText(intent.getIntExtra(EXTRA_PORT, 8088).toString())
            pathEdit.setText(intent.getStringExtra(EXTRA_PATH) ?: "/status")
            tokenEdit.setText(intent.getStringExtra(EXTRA_TOKEN) ?: "")
        } else {
            titleView.text = "서버 추가"
            portEdit.setText("8088")
            pathEdit.setText("/status")
        }

        fun refreshPreview() {
            urlPreview.text = ServerConfig.previewUrl(
                hostEdit.text.toString(),
                portEdit.text.toString(),
                pathEdit.text.toString()
            )
        }
        val previewWatcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                refreshPreview()
            }
        }
        hostEdit.addTextChangedListener(previewWatcher)
        portEdit.addTextChangedListener(previewWatcher)
        pathEdit.addTextChangedListener(previewWatcher)
        refreshPreview()

        /** 입력값으로 서버 설정을 만듭니다. 형식이 틀리면 null. */
        fun buildConfig(): ServerConfig? {
            val host = ServerConfig.normalizeHost(hostEdit.text.toString())
            val port = portEdit.text.toString().trim().toIntOrNull()
            if (host.isBlank() || host.contains(" ")) return null
            if (port == null || port !in 1..65535) return null
            return ServerConfig(
                id = "test",
                name = nameEdit.text.toString().trim().ifBlank { host },
                host = host,
                port = port,
                path = ServerConfig.normalizePath(pathEdit.text.toString()),
                token = tokenEdit.text.toString().trim()
            )
        }

        testBtn.setOnClickListener {
            val cfg = buildConfig()
            if (cfg == null) {
                testResult.visibility = View.VISIBLE
                testResult.text = "주소와 포트(1~65535)를 먼저 올바르게 입력하세요."
                testResult.setTextColor(Color.parseColor("#FCA5A5"))
                return@setOnClickListener
            }
            testBtn.isEnabled = false
            testBtn.text = "연결 확인 중…"
            testResult.visibility = View.VISIBLE
            testResult.text = "GET " + cfg.statusUrl() + " 요청 중…"
            testResult.setTextColor(Color.parseColor("#BFD4FF"))
            try {
                testExecutor.execute {
                    val status = ServerApi.fetch(cfg, TEST_CONNECT_TIMEOUT_MS, TEST_READ_TIMEOUT_MS)
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        testBtn.isEnabled = true
                        testBtn.text = "연결 테스트"
                        testResult.text = StatusLogic.connectionTestText(status)
                        testResult.setTextColor(
                            if (status.online) StatusLogic.COLOR_OK else StatusLogic.COLOR_DANGER
                        )
                    }
                }
            } catch (e: RejectedExecutionException) {
                testBtn.isEnabled = true
                testBtn.text = "연결 테스트"
                testResult.text = "요청을 보낼 수 없습니다"
            }
        }

        saveBtn.setOnClickListener {
            val name = nameEdit.text.toString().trim()
            val host = ServerConfig.normalizeHost(hostEdit.text.toString())
            val port = portEdit.text.toString().trim().toIntOrNull()
            val path = ServerConfig.normalizePath(pathEdit.text.toString())
            val token = tokenEdit.text.toString().trim()

            if (name.isBlank() || host.isBlank()) {
                Toast.makeText(this, "이름과 주소를 입력하세요", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (host.contains(" ")) {
                Toast.makeText(this, "주소에 공백이 없어야 합니다", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (port == null || port !in 1..65535) {
                Toast.makeText(this, "포트는 1~65535 사이여야 합니다", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            val cfg = ServerConfig(
                id = editId ?: store.createId(),
                name = name,
                host = host,
                port = port,
                path = path,
                token = token
            )
            if (editId != null) store.update(cfg) else store.add(cfg)
            setResult(RESULT_OK)
            finish()
        }
        cancelBtn.setOnClickListener { finish() }
    }

    override fun onDestroy() {
        super.onDestroy()
        testExecutor.shutdownNow()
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
}
