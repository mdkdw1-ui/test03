package com.dsa.test03

import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

class ServerEditActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_ID = "id"
        const val EXTRA_NAME = "name"
        const val EXTRA_HOST = "host"
        const val EXTRA_PORT = "port"
        const val EXTRA_PATH = "path"
        const val EXTRA_TOKEN = "token"
    }

    private lateinit var store: ServerStore
    private var editId: String? = null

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
