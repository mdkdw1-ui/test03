package com.dsa.test03

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.text.Editable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.chip.ChipGroup

/** 로그 뷰어: 전체/인스턴스/최근 필터, 레벨 필터, 검색어 강조, 표시 로그 복사. */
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
        val clearSearchButton = view.findViewById<View>(R.id.clearSearchButton)
        val sourceGroup = view.findViewById<ChipGroup>(R.id.logSourceGroup)
        val levelGroup = view.findViewById<ChipGroup>(R.id.logLevelGroup)
        val countText = view.findViewById<TextView>(R.id.logCountText)
        val levelCountsText = view.findViewById<TextView>(R.id.logLevelCountsText)
        val contentText = view.findViewById<TextView>(R.id.logContentText)
        val closeButton = view.findViewById<View>(R.id.closeLogsButton)
        val copyButton = view.findViewById<View>(R.id.copyLogsButton)

        serverNameView.text = serverName

        val dialog = AlertDialog.Builder(activity).setView(view).create()
        dialog.show()
        dialog.window?.let { w ->
            w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            val dm = activity.resources.displayMetrics
            w.setLayout((dm.widthPixels * 0.94f).toInt(), (dm.heightPixels * 0.86f).toInt())
        }

        var source = initialSource
        var level: StatusLogic.LogLevel? = null
        var currentText = ""

        when (initialSource) {
            StatusLogic.SOURCE_INSTANCE -> sourceGroup.check(R.id.chipInstance)
            StatusLogic.SOURCE_RECENT -> sourceGroup.check(R.id.chipRecent)
            else -> sourceGroup.check(R.id.chipAll)
        }
        levelGroup.check(R.id.chipLevelAll)

        fun render() {
            val query = searchEdit.text?.toString().orEmpty()
            clearSearchButton.visibility = if (query.isBlank()) View.GONE else View.VISIBLE
            val baseEntries = StatusLogic.filterLogs(recentLogs, instanceLogs, source, query, null)
            val entries = StatusLogic.filterLogs(recentLogs, instanceLogs, source, query, level)
            val totalForSource = StatusLogic.filterLogs(recentLogs, instanceLogs, source, "", null).size
            val levelSummary = StatusLogic.logLevelSummary(baseEntries)
            levelCountsText.text = if (levelSummary.isEmpty()) "" else levelSummary

            if (totalForSource == 0) {
                countText.text = "0줄"
                contentText.text = "표시할 로그가 없습니다."
                currentText = ""
                return
            }
            val filtered = query.isNotBlank() || level != null
            countText.text = if (!filtered) {
                entries.size.toString() + "줄"
            } else {
                entries.size.toString() + " / " + totalForSource + "줄"
            }
            if (entries.isEmpty()) {
                contentText.text = if (level != null) "이 레벨의 로그가 없습니다." else "검색 결과가 없습니다."
                currentText = ""
            } else {
                currentText = StatusLogic.formatLogEntries(entries)
                contentText.text = buildStyledLogs(entries, query)
            }
        }

        sourceGroup.setOnCheckedStateChangeListener { _, checkedIds ->
            source = when (checkedIds.firstOrNull()) {
                R.id.chipInstance -> StatusLogic.SOURCE_INSTANCE
                R.id.chipRecent -> StatusLogic.SOURCE_RECENT
                else -> StatusLogic.SOURCE_ALL
            }
            render()
        }
        levelGroup.setOnCheckedStateChangeListener { _, checkedIds ->
            level = when (checkedIds.firstOrNull()) {
                R.id.chipLevelError -> StatusLogic.LogLevel.ERROR
                R.id.chipLevelWarn -> StatusLogic.LogLevel.WARN
                R.id.chipLevelInfo -> StatusLogic.LogLevel.INFO
                else -> null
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
        clearSearchButton.setOnClickListener {
            searchEdit.setText("")
            searchEdit.requestFocus()
        }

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

    /** 줄 단위로 레벨 색을 입히고 검색어를 강조한 스팬 텍스트를 만듭니다. */
    private fun buildStyledLogs(entries: List<StatusLogic.LogEntry>, query: String): CharSequence {
        val sb = SpannableStringBuilder()
        val q = query.trim().lowercase()
        val highlightBg = 0x5538BDF8
        val highlightFg = 0xFFFFFFFF.toInt()
        entries.forEachIndexed { idx, entry ->
            if (idx > 0) sb.append("\n")
            val prefix = "[" + entry.source + "] "
            val prefixStart = sb.length
            sb.append(prefix)
            sb.setSpan(
                ForegroundColorSpan(0xFF7F96BF.toInt()),
                prefixStart, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            val lineStart = sb.length
            sb.append(entry.line)
            val level = StatusLogic.logLevel(entry.line)
            sb.setSpan(
                ForegroundColorSpan(StatusLogic.logLevelColor(level)),
                lineStart, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            if (level == StatusLogic.LogLevel.ERROR) {
                sb.setSpan(StyleSpan(Typeface.BOLD), lineStart, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            if (q.isNotEmpty()) {
                val lower = entry.line.lowercase()
                var from = 0
                while (from < lower.length) {
                    val at = lower.indexOf(q, from)
                    if (at < 0) break
                    val s = lineStart + at
                    val e = (s + q.length).coerceAtMost(sb.length)
                    sb.setSpan(BackgroundColorSpan(highlightBg), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sb.setSpan(ForegroundColorSpan(highlightFg), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    from = at + q.length
                }
            }
        }
        return sb
    }
}
