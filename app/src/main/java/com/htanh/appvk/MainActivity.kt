package com.htanh.appvk

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import android.widget.TextView
import com.htanh.appvk.HtavkApplication
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import com.htanh.appvk.ui.applySystemBarInsets
import com.htanh.appvk.ui.learning.LearningActivity
import com.htanh.appvk.ui.learning.LearningProgressActivity

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        applySystemBarInsets(findViewById(R.id.mainRoot))

        renderStudyStreak()

        findViewById<MaterialButton>(R.id.btnOpenLearning).setOnClickListener {
            startActivity(Intent(this, LearningActivity::class.java))
        }
        findViewById<View>(R.id.cardLearning).setOnClickListener {
            startActivity(Intent(this, LearningActivity::class.java))
        }
        findViewById<View>(R.id.cardPractice).setOnClickListener {
            startActivity(
                Intent(this, LearningActivity::class.java)
                    .putExtra(LearningActivity.EXTRA_QUESTION_FILTER, LearningActivity.FILTER_MCQ)
            )
        }
        findViewById<View>(R.id.cardEssay).setOnClickListener {
            startActivity(
                Intent(this, LearningActivity::class.java)
                    .putExtra(LearningActivity.EXTRA_QUESTION_FILTER, LearningActivity.FILTER_ESSAY)
            )
        }
        findViewById<View>(R.id.cardProgress).setOnClickListener {
            startActivity(Intent(this, LearningProgressActivity::class.java))
        }
    }
    override fun onResume() {
        super.onResume()
        lifecycleScope.launch {
            runCatching { (application as HtavkApplication).studyStreakRepository.refreshFromCloud() }
            renderStudyStreak()
        }
    }

    private fun renderStudyStreak() {
        val summary = (application as HtavkApplication).studyStreakRepository.summary()
        val minutes = summary.todaySeconds / 60L
        findViewById<TextView>(R.id.tvStudyStreakSummary).text =
            getString(R.string.study_streak_summary, minutes, summary.currentStreak, summary.longestStreak)
        findViewById<TextView>(R.id.tvStudyStreakProgress).text =
            getString(R.string.study_streak_progress, (summary.progress * 100).toInt(), 180 - minutes.coerceAtMost(180))
    }
}

