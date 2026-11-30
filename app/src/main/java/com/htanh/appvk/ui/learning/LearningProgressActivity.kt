package com.htanh.appvk.ui.learning

import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.util.Log
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.card.MaterialCardView
import com.google.android.material.button.MaterialButton
import com.htanh.appvk.HtavkApplication
import com.htanh.appvk.R
import com.htanh.appvk.data.repository.CloudAttemptDetail
import com.htanh.appvk.data.repository.ExamHistoryItem
import com.htanh.appvk.ui.applySystemBarInsets
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class LearningProgressActivity : AppCompatActivity() {
    private val dateFormat = SimpleDateFormat("dd/MM/yyyy • HH:mm", Locale("vi", "VN"))
    private lateinit var listContainer: LinearLayout
    private lateinit var searchInput: EditText
    private lateinit var statusText: TextView
    private lateinit var summaryText: TextView
    private var cloudHistory: List<CloudAttemptDetail> = emptyList()
    private var localHistory: List<ExamHistoryItem> = emptyList()
    private var filter = Filter.ALL

    private enum class Filter { ALL, GRADED, PENDING }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_learning_progress)
        applySystemBarInsets(findViewById(R.id.progressRoot))
        findViewById<MaterialToolbar>(R.id.progressToolbar)
            .setNavigationOnClickListener { finish() }

        listContainer = findViewById(R.id.progressHistoryList)
        searchInput = findViewById(R.id.progressSearch)
        statusText = findViewById(R.id.progressStatus)
        summaryText = findViewById(R.id.tvProgressSummary)

        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = renderHistory()
            override fun afterTextChanged(s: Editable?) = Unit
        })
        setupFilters()

        val app = application as HtavkApplication
        lifecycleScope.launch {
            statusText.text = "Đang tải lịch sử bài làm…"
            val result = runCatching { app.examAttemptRepository.loadOwnCloudHistory() }
            cloudHistory = result.getOrDefault(emptyList())
            localHistory = app.examHistoryStore.all()
            result.exceptionOrNull()?.let { error ->
                Log.e(TAG, "Unable to load student's cloud exam history", error)
                statusText.text = "Chưa tải được lịch sử từ máy chủ. Kiểm tra kết nối rồi thử mở lại màn hình.\n${error.localizedMessage ?: error.javaClass.simpleName}"
            } ?: run {
                statusText.text = if (cloudHistory.isEmpty() && localHistory.isEmpty()) "Chưa có bài làm nào. Khi hoàn thành bài kiểm tra, lịch sử sẽ xuất hiện tại đây." else ""
            }
            updateSummary()
            renderHistory()
        }
    }

    private fun updateSummary() {
        val graded = cloudHistory.count { it.gradingStatus == "GRADED" || it.gradingStatus == "NOT_REQUIRED" || it.gradingStatus == "NO_SUBMISSIONS" }
        val pending = cloudHistory.size - graded
        summaryText.text = "${cloudHistory.size + localHistory.size} lượt làm bài  •  ${graded} đã có kết quả  •  ${pending} chờ chấm"
    }

    private fun setupFilters() {
        val group = findViewById<LinearLayout>(R.id.progressFilters)
        val options = listOf("Tất cả" to Filter.ALL, "Đã chấm" to Filter.GRADED, "Chờ chấm" to Filter.PENDING)
        options.forEach { (label, value) ->
            val button = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                text = label
                isAllCaps = false
                textSize = 13f
                cornerRadius = dp(18)
                setOnClickListener {
                    filter = value
                    group.tag = value
                    group.childrenButtons().forEach { child ->
                        child.alpha = if (child.text == label) 1f else 0.65f
                    }
                    renderHistory()
                }
                alpha = if (value == Filter.ALL) 1f else 0.65f
            }
            group.addView(button, LinearLayout.LayoutParams(0, dp(42), 1f).apply {
                marginEnd = dp(6)
            })
        }
    }

    private fun LinearLayout.childrenButtons(): List<MaterialButton> =
        (0 until childCount).mapNotNull { getChildAt(it) as? MaterialButton }

    private fun renderHistory() {
        if (!::listContainer.isInitialized) return
        listContainer.removeAllViews()
        val query = searchInput.text?.toString()?.trim()?.lowercase(Locale.getDefault()).orEmpty()
        val cloudIds = cloudHistory.map { it.attemptId }.toSet()
        val local = localHistory.filter { it.status != "SUBMITTED" || it.attemptId !in cloudIds }
        val cards = mutableListOf<View>()

        cloudHistory.filter { item ->
            val graded = item.gradingStatus == "GRADED" || item.gradingStatus == "NOT_REQUIRED" || item.gradingStatus == "NO_SUBMISSIONS"
            val matchesFilter = when (filter) {
                Filter.ALL -> true
                Filter.GRADED -> graded
                Filter.PENDING -> !graded
            }
            matchesFilter && (query.isBlank() || item.examName.lowercase().contains(query) || item.examId.lowercase().contains(query))
        }.forEach { cards += cloudCard(it) }

        local.filter { item ->
            val matchesFilter = when (filter) {
                Filter.ALL -> true
                Filter.GRADED -> false
                Filter.PENDING -> item.pendingEssayCount > 0
            }
            matchesFilter && (query.isBlank() || item.examName.lowercase().contains(query) || item.examId.lowercase().contains(query))
        }.forEach { cards += localCard(it) }

        cards.forEach { listContainer.addView(it) }
        if (cards.isEmpty()) {
            val empty = TextView(this).apply {
                text = if (query.isNotBlank()) "Không tìm thấy bài làm phù hợp." else "Không có bài làm trong bộ lọc này."
                setTextColor(Color.rgb(102, 112, 133))
                textSize = 14f
                gravity = Gravity.CENTER
                setPadding(dp(20), dp(28), dp(20), dp(28))
            }
            listContainer.addView(empty)
        }
    }

    private fun cloudCard(item: CloudAttemptDetail): View {
        val graded = item.gradingStatus == "GRADED" || item.gradingStatus == "NOT_REQUIRED" || item.gradingStatus == "NO_SUBMISSIONS"
        val scoreLabel = if (graded) "%.2f / %.2f điểm".format(Locale("vi", "VN"), item.finalScore, item.maximumScore)
            else "Điểm tự động %.2f / %.2f • Chờ chấm".format(Locale("vi", "VN"), item.automaticScore, item.maximumScore)
        return card {
            text(item.examName.ifBlank { item.examId }, 17, Color.rgb(23, 32, 51), true)
            text(dateFormat.format(Date(item.submittedAtMillis)), 12, Color.rgb(102, 112, 133))
            row {
                text(scoreLabel, 14, if (graded) Color.rgb(22, 128, 60) else Color.rgb(180, 83, 9), true, 1f)
                text(if (graded) "ĐÃ CHẤM" else "CHỜ CHẤM", 10, if (graded) Color.rgb(22, 128, 60) else Color.rgb(180, 83, 9), true)
            }
            text(if (item.status == "SUBMITTED") "Đã nộp bài  •  Nhấn để xem chi tiết →" else "Đang thực hiện  •  Nhấn để xem chi tiết →", 12, Color.rgb(102, 112, 133))
        }.apply { setOnClickListener { showCloudDetail(item) } }
    }

    private fun localCard(item: ExamHistoryItem): View {
        val date = if (item.submittedAtMillis > 0L) item.submittedAtMillis else item.startedAtMillis
        return card {
            text(item.examName.ifBlank { item.examId }, 16, Color.rgb(23, 32, 51), true)
            text(dateFormat.format(Date(date)), 12, Color.rgb(102, 112, 133))
            text(if (item.status == "SUBMITTED") "Đã nộp • %.2f / %.2f điểm".format(Locale("vi", "VN"), item.earnedScore, item.maximumScore) else "Đang thực hiện", 14, Color.rgb(180, 83, 9), true)
            text(if (item.syncStatus == "SYNCED") "Đã đồng bộ" else "Lịch sử trên thiết bị", 12, Color.rgb(102, 112, 133))
        }
    }

    private fun showCloudDetail(item: CloudAttemptDetail) {
        val body = buildString {
            append("KẾT QUẢ\n")
            append(if (item.gradingStatus == "GRADED" || item.gradingStatus == "NOT_REQUIRED") "%.2f / %.2f điểm".format(Locale("vi", "VN"), item.finalScore, item.maximumScore) else "Điểm tự động: %.2f / %.2f\nĐang chờ giáo viên chấm tự luận".format(Locale("vi", "VN"), item.automaticScore, item.maximumScore))
            append("\n\nTRẠNG THÁI: ").append(item.gradingStatus.ifBlank { item.status })
            append("\n\nCHI TIẾT CÂU TRẢ LỜI")
            if (item.answers.isEmpty()) append("\nChưa có dữ liệu câu trả lời.")
            item.answers.forEachIndexed { index, answer ->
                append("\n\nCâu ${index + 1}: ")
                append(answer.questionContent.ifBlank { answer.questionId })
                append("\nBài làm: ")
                append(answer.essayText?.takeIf(String::isNotBlank) ?: answer.selectedOptionId.orEmpty().ifBlank { "Chưa trả lời" })
            }
            item.essays.forEach { essay ->
                append("\n\nTỰ LUẬN • ").append(essay.questionContent.ifBlank { essay.questionId })
                append("\nTrả lời: ").append(essay.answerText.ifBlank { "Không có nội dung" })
                append("\nKết quả: ")
                append(if (essay.status == "GRADED") "%.2f / %.2f điểm".format(Locale("vi", "VN"), essay.awardedScore ?: 0.0, essay.maximumScore) else "Đang chờ chấm")
                essay.teacherFeedback?.takeIf(String::isNotBlank)?.let { append("\nNhận xét giáo viên: ").append(it) }
            }
        }
        AlertDialog.Builder(this)
            .setTitle(item.examName.ifBlank { "Chi tiết bài làm" })
            .setMessage(body)
            .setPositiveButton("Đóng", null)
            .show()
    }

    private fun card(content: ColumnBuilder.() -> Unit): MaterialCardView {
        val builder = ColumnBuilder()
        builder.content()
        return MaterialCardView(this).apply {
            radius = dp(16).toFloat()
            cardElevation = dp(1).toFloat()
            strokeWidth = dp(1)
            setStrokeColor(Color.rgb(232, 235, 242))
            setCardBackgroundColor(Color.WHITE)
            val inner = LinearLayout(this@LearningProgressActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(14), dp(16), dp(14))
            }
            builder.views.forEach { inner.addView(it) }
            addView(inner)
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
        }
    }

    private inner class ColumnBuilder {
        val views = mutableListOf<View>()
        fun text(value: String, size: Int, color: Int, bold: Boolean = false) {
            views += TextView(this@LearningProgressActivity).apply {
                text = value
                textSize = size.toFloat()
                setTextColor(color)
                if (bold) setTypeface(typeface, Typeface.BOLD)
                setPadding(0, dp(2), 0, dp(5))
            }
        }
        fun row(content: RowBuilder.() -> Unit) {
            val builder = RowBuilder()
            builder.content()
            val row = LinearLayout(this@LearningProgressActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            builder.views.forEach { (view, weight) ->
                row.addView(view, LinearLayout.LayoutParams(0, -2, weight))
            }
            views += row
        }
    }

    private inner class RowBuilder {
        val views = mutableListOf<Pair<View, Float>>()
        fun text(value: String, size: Int, color: Int, bold: Boolean = false, weight: Float = 0f) {
            val view = TextView(this@LearningProgressActivity).apply {
                text = value
                textSize = size.toFloat()
                setTextColor(color)
                if (bold) setTypeface(typeface, Typeface.BOLD)
            }
            views += view to if (weight > 0f) weight else 0.001f
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object { private const val TAG = "LearningProgress" }
}
