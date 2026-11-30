package com.htanh.appvk.ui.learning

import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.appbar.MaterialToolbar
import com.htanh.appvk.HtavkApplication
import com.htanh.appvk.R
import com.htanh.appvk.data.repository.ExamHistoryItem
import com.htanh.appvk.data.repository.CloudAttemptDetail
import com.htanh.appvk.ui.applySystemBarInsets
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class LearningProgressActivity : AppCompatActivity() {
    private val dateFormat = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale("vi", "VN"))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_learning_progress)
        applySystemBarInsets(findViewById(R.id.progressRoot))

        findViewById<MaterialToolbar>(R.id.progressToolbar)
            .setNavigationOnClickListener { finish() }
        val summary = findViewById<TextView>(R.id.tvProgressSummary)
        val notice = findViewById<TextView>(R.id.tvProgressNotice)
        var cloudHistory: List<CloudAttemptDetail> = emptyList()

        val app = application as HtavkApplication
        lifecycleScope.launch {
            app.learningContentRepository.observeCatalog().collect { catalog ->
                summary.text = getString(
                    R.string.progress_catalog_summary,
                    catalog.subjects.count { it.isActive },
                    catalog.chapters.count { it.isActive },
                    catalog.topics.count { it.isActive },
                    catalog.questions.count { it.isActive }
                )
                notice.text = buildHistoryText(app.examHistoryStore.all(), cloudHistory)
                notice.visibility = View.VISIBLE
            }
        }
        lifecycleScope.launch {
            val historyResult = runCatching { app.examAttemptRepository.loadOwnCloudHistory() }
            cloudHistory = historyResult.getOrDefault(emptyList())
            notice.text = buildHistoryText(app.examHistoryStore.all(), cloudHistory)
            historyResult.exceptionOrNull()?.let { error ->
                Log.e(TAG, "Unable to load student's cloud exam history", error)
                notice.append("\n\nKhông thể tải lịch sử từ máy chủ. Vui lòng kiểm tra kết nối và thử mở lại màn hình.\n")
                notice.append("Chi tiết kỹ thuật: " + (error.localizedMessage ?: error.javaClass.simpleName))
            }
        }
    }

    companion object {
        private const val TAG = "LearningProgress"
    }

    private fun buildHistoryText(
        items: List<ExamHistoryItem>,
        cloudItems: List<CloudAttemptDetail>
    ): String = buildString {
        val cloudAttemptIds = cloudItems.map { it.attemptId }.toSet()
        val localItems = items.filter { it.status != "SUBMITTED" || it.attemptId !in cloudAttemptIds }
        append(getString(R.string.progress_history_heading))
        append("\n\n")
        if (localItems.isEmpty() && cloudItems.isEmpty()) {
            append(getString(R.string.progress_history_empty))
            append("\n")
        }
        if (cloudItems.isNotEmpty()) {
            append("\n\n")
            append("BÀI ĐÃ ĐỒNG BỘ VÀ KẾT QUẢ GIÁO VIÊN")
            append("\n\n")
            cloudItems.forEachIndexed { index, item ->
                append(index + 1)
                append(". ")
                append(item.examName.ifBlank { item.examId })
                append("\n")
                append("   Nộp lúc: ")
                append(if (item.submittedAtMillis > 0L) dateFormat.format(Date(item.submittedAtMillis)) else "Chưa rõ thời gian")
                append("\n")
                append("   Điểm hiện tại: %.2f / %.2f".format(Locale("vi", "VN"), item.finalScore, item.maximumScore))
                append(" • ")
                append(item.gradingStatus.ifBlank { item.status })
                item.answers.forEach { answer ->
                    append("\n   • Câu ${answer.questionId}: ")
                    if (answer.questionContent.isNotBlank()) append(answer.questionContent + " — ")
                    append(answer.essayText?.takeIf(String::isNotBlank) ?: answer.selectedOptionId.orEmpty())
                }
                item.essays.forEach { essay ->
                    append("\n   Tự luận ${essay.questionId}: ")
                    if (essay.questionContent.isNotBlank()) append(essay.questionContent + " — ")
                    append(if (essay.status == "GRADED") "Đã chấm %.2f / %.2f".format(Locale("vi", "VN"), essay.awardedScore ?: 0.0, essay.maximumScore) else "Đang chờ chấm")
                    essay.teacherFeedback?.takeIf(String::isNotBlank)?.let {
                        append("\n   Nhận xét: ")
                        append(it)
                    }
                }
                if (index < cloudItems.lastIndex) append("\n\n")
            }
        }
        if (localItems.isNotEmpty()) {
            if (cloudItems.isNotEmpty()) append("\n\n")
            append("LỊCH SỬ CHƯA ĐỒNG BỘ TRÊN THIẾT BỊ")
            append("\n\n")
        }
        localItems.forEachIndexed { index, item ->
            append(index + 1)
            append(". ")
            append(item.examName.ifBlank { item.examId })
            append(" • ")
            append(if (item.sessionType == "PRACTICE") "Luyện tập" else "Kiểm tra")
            append("\n")
            append("   ")
            append(if (item.submittedAtMillis > 0L) dateFormat.format(Date(item.submittedAtMillis)) else dateFormat.format(Date(item.startedAtMillis)))
            append(" • ")
            append(
                if (item.status == "SUBMITTED") {
                    "Đã nộp: %.2f / %.2f".format(Locale("vi", "VN"), item.earnedScore, item.maximumScore)
                } else {
                    "Đang thực hiện"
                }
            )
            append("\n")
            if (item.pendingEssayCount > 0) {
                append("   ")
                append("Tự luận chờ chấm: ")
                append(item.pendingEssayCount)
                append("\n")
            }
            append("   ")
            append(
                when (item.syncStatus) {
                    "SYNCED" -> "Đã đồng bộ lên Firebase"
                    "PENDING" -> "Đang chờ xác nhận đồng bộ"
                    else -> "Đã lưu trên thiết bị"
                }
            )
            if (item.autoSubmitted) {
                append(" • Tự động nộp")
            }
            if (index < localItems.lastIndex) append("\n\n")
        }
    }
}
