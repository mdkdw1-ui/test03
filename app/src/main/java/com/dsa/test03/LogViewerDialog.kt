package com.dsa.test03

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.chip.ChipGroup

/** 로그 뷰어: 전체/인스턴스/최근 필터, 검색어 필터, 표시 로그 복사. */
object LogViewerDialog {

    fun show(
        activity: AppCompatActivity,
        serverName: String,
        recentLogs: List<String>,
        instanceLogs: List<String>,
        initialSource: String = StatusLogic.SOURCE_ALL
    ) {
        val view = LayoutInflater.from(activity).inflate(R.layout.dialog_logs, null)
        val serverNameView = view.findViewById<TextView>(R.id.logServerName)
        val searchEdit = view.findViewById<EditText>(R.id.logSearchEdit)
        val sourceGroup = view.findViewById<ChipGroup>(R.id.logSourceGroup)
        val countText = view.findViewById<TextView>(R.id.logCountText)
        val contentText = view.findViewById<TextView>(R.id.logContentText)
        val closeButton = view.findViewById<android.view.View>(R.id.closeLogsButton)
        val copyButton = view.findViewById<android.view.View>(R.id.copyLogsButton)

        serverNameView.text = serverName

        val dialog = AlertDialog.Builder(activity).setView(view).create()
        dialog.show()
        dialog.window?.let { w ->
            w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            val dm = activity.resources.displayMetrics
            w.setLayout((dm.widthPixels * 0.94f).toInt(), (dm.heightPixels * 0.82f).toInt())
        }

        var source = initialSource
        var currentText = ""

        fun render() {
            val query = searchEdit.text?.toString().orEmpty()
            val entries = StatusLogic.filterLogs(recentLogs, instanceLogs, source, query)
            val totalForSource = StatusLogic.filterLogs(recentLogs, instanceLogs, source, "").size
            if (totalForSource == 0) {
                countText.text = "0줄"
                contentText.text = "표시할 로그가 없습니다."
                currentText = ""
                return
            }
            countText.text = if (query.isBlank()) {
                entries.size.toString() + "줄"
            } else {
                entries.size.toString() + " / " + totalForSource + "줄"
            }
            if (entries.isEmpty()) {
                contentText.text = "검색 결과가 없습니다."
                currentText = ""
            } else {
                currentText = StatusLogic.formatLogEntries(entries)
                contentText.text = currentText
            }
        }

        when (initialSource) {
            StatusLogic.SOURCE_INSTANCE -> sourceGroup.check(R.id.chipInstance)
            StatusLogic.SOURCE_RECENT -> sourceGroup.check(R.id.chipRecent)
            else -> sourceGroup.check(R.id.chipAll)
        }
        sourceGroup.setOnCheckedStateChangeListener { _, checkedIds ->
            source = when (checkedIds.firstOrNull()) {
                R.id.chipInstance -> StatusLogic.SOURCE_INSTANCE
                R.id.chipRecent -> StatusLogic.SOURCE_RECENT
                else -> StatusLogic.SOURCE_ALL
            }
            render()
        }
        searchEdit.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                render()
            }
        })

        closeButton.setOnClickListener { dialog.dismiss() }
        copyButton.setOnClickListener {
            if (currentText.isBlank()) {
                Toast.makeText(activity, "복사할 로그가 없습니다", Toast.LENGTH_SHORT).show()
            } else {
                val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("server-log", currentText))
                Toast.makeText(activity, currentText.lines().size.toString() + "줄을 복사했습니다", Toast.LENGTH_SHORT).show()
            }
        }

        render()
    }
}
