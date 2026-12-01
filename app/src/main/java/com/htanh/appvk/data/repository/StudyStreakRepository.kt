package com.htanh.appvk.data.repository

import android.content.Context
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FieldValue
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class StudyStreakSummary(
    val todaySeconds: Long,
    val currentStreak: Int,
    val longestStreak: Int,
    val goalSeconds: Long = 10_800L
) {
    val progress: Float get() = (todaySeconds.toFloat() / goalSeconds).coerceIn(0f, 1f)
    val goalReached: Boolean get() = todaySeconds >= goalSeconds
}

class StudyStreakRepository(
    context: Context,
    private val auth: FirebaseAuth?,
    private val firestore: FirebaseFirestore?
) {
    private val prefs = context.applicationContext.getSharedPreferences("htavk_study_streak", Context.MODE_PRIVATE)
    private val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
        timeZone = TimeZone.getDefault()
    }

    @Synchronized
    fun recordActiveSeconds(seconds: Long) {
        if (seconds <= 0L) return
        val day = dateFormat.format(Date())
        val total = (prefs.getLong(key(day), 0L) + seconds).coerceAtMost(24L * 60L * 60L)
        prefs.edit().putLong(key(day), total).apply()
        syncDay(day, total)
    }

    fun summary(): StudyStreakSummary {
        val today = dateFormat.format(Date())
        val todaySeconds = prefs.getLong(key(today), 0L)
        val days = prefs.all.keys.filter { it.startsWith(PREFIX) }
            .mapNotNull { it.removePrefix(PREFIX).takeIf { date -> date.matches(Regex("\\d{4}-\\d{2}-\\d{2}")) } }
            .filter { prefs.getLong(key(it), 0L) >= DAILY_GOAL_SECONDS }
            .toSet()
        var streak = 0
        val cursor = Calendar.getInstance()
        if (today !in days) cursor.add(Calendar.DAY_OF_YEAR, -1)
        while (true) {
            val date = dateFormat.format(cursor.time)
            if (date !in days) break
            streak++
            cursor.add(Calendar.DAY_OF_YEAR, -1)
        }
        var longest = 0
        var run = 0
        val sorted = days.sorted()
        var previous: Calendar? = null
        for (date in sorted) {
            val current = Calendar.getInstance().apply { time = dateFormat.parse(date) ?: Date() }
            val prior = previous
            if (prior != null) {
                val expected = (prior.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, 1) }
                if (dateFormat.format(expected.time) != date) run = 0
            }
            run++
            longest = maxOf(longest, run)
            previous = current
        }
        return StudyStreakSummary(todaySeconds, streak, longest)
    }

    suspend fun refreshFromCloud() {
        val uid = ensureUid() ?: return
        val db = firestore ?: return
        val snapshot = db.collection(ROOT).document(uid).collection(STUDY_DAYS).get().await()
        snapshot.documents.forEach { doc ->
            val seconds = doc.getLong("active_seconds") ?: return@forEach
            if (!doc.id.matches(Regex("\\d{4}-\\d{2}-\\d{2}"))) return@forEach
            val local = prefs.getLong(key(doc.id), 0L)
            if (seconds > local) prefs.edit().putLong(key(doc.id), seconds).apply()
        }

        // Retry local aggregates that may have been recorded before anonymous auth
        // was ready or while the device was offline.
        prefs.all.keys.filter { it.startsWith(PREFIX) }.forEach { storedKey ->
            val day = storedKey.removePrefix(PREFIX)
            val seconds = prefs.getLong(storedKey, 0L)
            if (day.matches(Regex("\\d{4}-\\d{2}-\\d{2}")) && seconds > 0L) {
                syncDay(day, seconds)
            }
        }
    }

    private fun syncDay(day: String, seconds: Long) {
        val db = firestore ?: return
        val user = auth?.currentUser ?: return
        if (!user.isAnonymous) return
        val uid = user.uid
        db.collection(ROOT).document(uid).collection(STUDY_DAYS).document(day)
            .set(mapOf(
                "owner_uid" to uid,
                "date" to day,
                "active_seconds" to seconds,
                "goal_seconds" to DAILY_GOAL_SECONDS,
                "updated_at" to FieldValue.serverTimestamp()
            ))
    }

    private suspend fun ensureUid(): String? {
        val firebaseAuth = auth ?: return null
        firebaseAuth.currentUser?.let { current ->
            return current.uid.takeIf { current.isAnonymous }
        }
        return runCatching { firebaseAuth.signInAnonymously().await().user?.uid }.getOrNull()
    }

    private fun key(day: String) = PREFIX + day

    companion object {
        const val DAILY_GOAL_SECONDS = 180L * 60L
        const val ROOT = "HTVAData"
        const val STUDY_DAYS = "STUDY_DAYS"
        private const val PREFIX = "day_"
    }
}
