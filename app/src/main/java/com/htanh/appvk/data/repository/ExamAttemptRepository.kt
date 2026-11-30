package com.htanh.appvk.data.repository

import android.content.Context
import android.content.Context.MODE_PRIVATE
import android.util.Log
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await
import java.util.concurrent.ConcurrentHashMap
import com.htanh.appvk.domain.learning.ExamSessionResult
import com.htanh.appvk.domain.learning.LearningExam
import com.htanh.appvk.domain.learning.SessionAnswer
import java.util.Date
import java.util.UUID

data class CloudAnswerDetail(val questionId: String, val questionType: String, val questionContent: String, val selectedOptionId: String?, val essayText: String?)

data class CloudEssayDetail(val questionId: String, val questionContent: String, val answerText: String, val maximumScore: Double, val awardedScore: Double?, val status: String, val teacherFeedback: String?)

data class CloudAttemptDetail(
    val attemptId: String,
    val examId: String,
    val examName: String,
    val status: String,
    val gradingStatus: String,
    val submittedAtMillis: Long,
    val automaticScore: Double,
    val maximumScore: Double,
    val finalScore: Double,
    val answers: List<CloudAnswerDetail>,
    val essays: List<CloudEssayDetail>
)
data class StartedExamAttempt(
    val id: String,
    val deadlineAtEpochMillis: Long?,
    val persistenceTask: Task<Void>?
)

class ExamAttemptRepository(
    context: Context,
    private val firestore: FirebaseFirestore?,
    private val firebaseAuth: FirebaseAuth?,
    private val historyStore: ExamHistoryStore
) {
    private val preferences = context.applicationContext.getSharedPreferences(IDENTITY_PREFERENCES, MODE_PRIVATE)
    private val attemptCreationTasks = ConcurrentHashMap<String, Task<Void>>()
    @Volatile private var studentUidTask: Task<String>? = null

    val deviceId: String
        get() {
            val existing = preferences.getString(KEY_DEVICE_ID, null)
            if (!existing.isNullOrBlank()) return existing
            val created = UUID.randomUUID().toString()
            preferences.edit().putString(KEY_DEVICE_ID, created).apply()
            return created
        }

    @Synchronized
    private fun ensureStudentUid(): Task<String>? {
        val auth = firebaseAuth ?: return null
        auth.currentUser?.let { current ->
            if (!current.isAnonymous) throw IllegalStateException("HTVA Vk requires Firebase Anonymous Authentication.")
            return com.google.android.gms.tasks.Tasks.forResult(current.uid)
        }
        studentUidTask?.let { return it }
        val task = auth.signInAnonymously().continueWith { result ->
            if (!result.isSuccessful) {
                throw result.exception ?: IllegalStateException("Anonymous authentication failed.")
            }
            requireNotNull(result.result?.user?.uid) { "Anonymous Firebase user is unavailable." }
        }
        studentUidTask = task
        task.addOnFailureListener {
            synchronized(this) {
                if (studentUidTask === task) studentUidTask = null
            }
        }
        return task
    }

    private fun afterAttemptCreated(attemptId: String, write: () -> Task<Void>): Task<Void> {
        val creationTask = attemptCreationTasks[attemptId] ?: return write()
        return creationTask.continueWithTask { result ->
            if (!result.isSuccessful) {
                throw result.exception ?: IllegalStateException("Attempt creation failed.")
            }
            write()
        }
    }

    fun createAttempt(
        exam: LearningExam,
        questionIds: List<String>,
        questionScores: Map<String, Double>,
        questionTypes: Map<String, String>,
        sessionEndAtEpochMillis: Long? = null,
        startedAtEpochMillis: Long = System.currentTimeMillis()
    ): StartedExamAttempt {
        val attemptId = UUID.randomUUID().toString()
        val durationDeadline = if (exam.type.name == "EXAM" && exam.durationMinutes > 0) {
            startedAtEpochMillis + exam.durationMinutes * 60_000L
        } else null
        val deadline = listOfNotNull(durationDeadline, sessionEndAtEpochMillis).minOrNull()
        val hasEssay = questionTypes.values.any { it == "ESSAY" }

        historyStore.upsert(
            ExamHistoryItem(
                attemptId = attemptId,
                examId = exam.id,
                examName = exam.name,
                sessionType = exam.type.name,
                startedAtMillis = startedAtEpochMillis,
                syncStatus = if (firestore == null) "LOCAL_ONLY" else "PENDING"
            )
        )

        val database = firestore ?: return StartedExamAttempt(attemptId, deadline, null)
        val authTask = ensureStudentUid() ?: return StartedExamAttempt(attemptId, deadline, null)
        val task = authTask.continueWithTask { authResult ->
            val ownerUid = authResult.result
            val data = hashMapOf<String, Any?>(
                "attempt_id" to attemptId,
                "owner_uid" to ownerUid,
                "device_id" to deviceId,
                "exam_id" to exam.id,
                "exam_name" to exam.name,
                "exam_type" to exam.type.name,
                "status" to "IN_PROGRESS",
                "started_at" to FieldValue.serverTimestamp(),
                "started_at_client_ms" to startedAtEpochMillis,
                "deadline_at" to deadline?.let(::Date),
                "question_ids" to questionIds,
                "question_scores" to questionScores,
                "maximum_score" to exam.totalScore,
                "grading_status" to if (hasEssay) "PENDING_REVIEW" else "NOT_REQUIRED"
            )
            val root = database.collection(ROOT_COLLECTION).document(ownerUid)
            val batch = database.batch()
            batch.set(root.collection(ATTEMPTS).document(attemptId), data)
            if (hasEssay) {
                batch.set(root.collection(ESSAY_ATTEMPTS).document(attemptId), hashMapOf(
                    "attempt_id" to attemptId,
                    "owner_uid" to ownerUid,
                    "device_id" to deviceId,
                    "exam_id" to exam.id,
                    "exam_name" to exam.name,
                    "status" to "IN_PROGRESS",
                    "started_at" to FieldValue.serverTimestamp(),
                    "submitted_at" to null,
                    "grading_status" to "NOT_SUBMITTED"
                ))
            }
            batch.commit()
        }
        attemptCreationTasks[attemptId] = task
        task.addOnSuccessListener {
            val saved = historyStore.all().firstOrNull { it.attemptId == attemptId } ?: return@addOnSuccessListener
            historyStore.upsert(saved.copy(syncStatus = "SYNCED"))
        }
        task.addOnFailureListener { error ->
            Log.e(TAG, "createAttempt failed (examId=${exam.id}, hasEssay=${hasEssay})", error)
            val saved = historyStore.all().firstOrNull { it.attemptId == attemptId } ?: return@addOnFailureListener
            historyStore.upsert(saved.copy(syncStatus = "LOCAL_ONLY"))
        }
        return StartedExamAttempt(attemptId, deadline, task)
    }

    fun saveAnswer(
        attemptId: String,
        examId: String,
        answer: SessionAnswer,
        questionType: String,
        maximumScore: Double
    ): Task<Void>? {
        val database = firestore ?: return null
        val authTask = ensureStudentUid() ?: return null
        return authTask.continueWithTask { authResult ->
            val ownerUid = authResult.result
            afterAttemptCreated(attemptId) {
            val answerData = hashMapOf<String, Any?>(
                "question_id" to answer.questionId,
                "owner_uid" to ownerUid,
                "device_id" to deviceId,
                "question_type" to questionType,
                "selected_option_id" to answer.selectedOptionId,
                "essay_text" to answer.essayText,
                "maximum_score" to maximumScore,
                "updated_at" to FieldValue.serverTimestamp()
            )
            val root = database.collection(ROOT_COLLECTION).document(ownerUid)
            val attempt = root.collection(ATTEMPTS).document(attemptId)
            val batch = database.batch()
            batch.set(attempt.collection(ANSWERS).document(answer.questionId), answerData)
            if (questionType == "ESSAY") {
                val submissionId = "${attemptId}_${answer.questionId}"
                batch.set(root.collection(ESSAY_SUBMISSIONS).document(submissionId), hashMapOf(
                    "submission_id" to submissionId,
                    "attempt_id" to attemptId,
                    "owner_uid" to ownerUid,
                    "device_id" to deviceId,
                    "exam_id" to examId,
                    "question_id" to answer.questionId,
                    "answer_text" to answer.essayText.orEmpty(),
                    "maximum_score" to maximumScore,
                    "awarded_score" to null,
                    "status" to "DRAFT",
                    "updated_at" to FieldValue.serverTimestamp(),
                    "graded_at" to null,
                    "teacher_feedback" to null
                ))
            }
            batch.commit()
            }
        }
    }
    fun submitAttempt(
        attemptId: String,
        examId: String,
        answers: List<SessionAnswer>,
        questionTypes: Map<String, String>,
        questionContents: Map<String, String>,
        questionScores: Map<String, Double>,
        result: ExamSessionResult,
        autoSubmitted: Boolean
    ): Task<Void>? {
        val submittedAt = System.currentTimeMillis()
        val previous = historyStore.all().firstOrNull { it.attemptId == attemptId }
        historyStore.upsert(
            ExamHistoryItem(
                attemptId = attemptId,
                examId = examId,
                examName = previous?.examName.orEmpty(),
                sessionType = previous?.sessionType ?: "EXAM",
                startedAtMillis = previous?.startedAtMillis ?: submittedAt,
                submittedAtMillis = submittedAt,
                status = "SUBMITTED",
                syncStatus = if (firestore == null || firebaseAuth == null) "LOCAL_ONLY" else "PENDING",
                maximumScore = result.maximumScore,
                earnedScore = result.earnedAutomaticScore,
                correctCount = result.correctCount,
                incorrectCount = result.incorrectCount,
                unansweredCount = result.unansweredCount,
                pendingEssayCount = result.pendingEssayCount,
                autoSubmitted = autoSubmitted
            )
        )

        val database = firestore ?: return null
        val authTask = ensureStudentUid() ?: return null
        val task = authTask.continueWithTask { authResult ->
            val ownerUid = authResult.result
            afterAttemptCreated(attemptId) {
            val root = database.collection(ROOT_COLLECTION).document(ownerUid)
            val batch = database.batch()
            val attempt = root.collection(ATTEMPTS).document(attemptId)
            answers.forEach { answer ->
                val type = questionTypes[answer.questionId] ?: "MCQ"
                val maxScore = questionScores[answer.questionId] ?: 0.0
                batch.set(
                    attempt.collection(ANSWERS).document(answer.questionId),
                    hashMapOf(
                        "question_id" to answer.questionId,
                        "question_content" to questionContents[answer.questionId].orEmpty(),
                        "owner_uid" to ownerUid,
                        "device_id" to deviceId,
                        "question_type" to type,
                        "selected_option_id" to answer.selectedOptionId,
                        "essay_text" to answer.essayText,
                        "maximum_score" to maxScore,
                        "updated_at" to FieldValue.serverTimestamp()
                    )
                )
                if (type == "ESSAY") {
                    val hasAnswer = !answer.essayText.isNullOrBlank()
                    val submissionId = "${attemptId}_${answer.questionId}"
                    batch.set(root.collection(ESSAY_SUBMISSIONS).document(submissionId), hashMapOf(
                        "submission_id" to submissionId,
                        "attempt_id" to attemptId,
                        "owner_uid" to ownerUid,
                        "device_id" to deviceId,
                        "exam_id" to examId,
                        "question_id" to answer.questionId,
                        "question_content" to questionContents[answer.questionId].orEmpty(),
                        "answer_text" to answer.essayText.orEmpty(),
                        "maximum_score" to maxScore,
                        "awarded_score" to null,
                        "status" to if (hasAnswer) "PENDING_REVIEW" else "NOT_SUBMITTED",
                        "submitted_at" to if (hasAnswer) FieldValue.serverTimestamp() else null,
                        "graded_at" to null,
                        "teacher_feedback" to null,
                        "updated_at" to FieldValue.serverTimestamp()
                    ))
                }
            }
            batch.update(attempt, mapOf(
                "status" to "SUBMITTED",
                "submitted_at" to FieldValue.serverTimestamp(),
                "auto_submitted" to autoSubmitted,
                "earned_automatic_score" to result.earnedAutomaticScore,
                "correct_count" to result.correctCount,
                "incorrect_count" to result.incorrectCount,
                "unanswered_count" to result.unansweredCount,
                "pending_essay_count" to result.pendingEssayCount,
                "updated_at" to FieldValue.serverTimestamp()
            ))
            if (questionTypes.values.any { it == "ESSAY" }) {
                batch.update(root.collection(ESSAY_ATTEMPTS).document(attemptId), mapOf(
                    "status" to "SUBMITTED",
                    "submitted_at" to FieldValue.serverTimestamp(),
                ))
            }
            batch.commit()
            }
        }
        task.addOnSuccessListener {
            val saved = historyStore.all().firstOrNull { it.attemptId == attemptId } ?: return@addOnSuccessListener
            historyStore.upsert(saved.copy(syncStatus = "SYNCED"))
        }
        task.addOnFailureListener {
            val saved = historyStore.all().firstOrNull { it.attemptId == attemptId } ?: return@addOnFailureListener
            historyStore.upsert(saved.copy(syncStatus = "LOCAL_ONLY"))
        }
        return task
    }
    suspend fun loadOwnCloudHistory(): List<CloudAttemptDetail> {
        if (firestore == null) return emptyList()
        val uid = ensureStudentUid()?.await() ?: return emptyList()
        val database = requireNotNull(firestore)
        // Read only the authenticated student's own subcollection. This avoids
        // collection-group query/rules ambiguity and keeps the UID boundary explicit.
        val attemptSnapshot = database.collection(ROOT_COLLECTION)
            .document(uid)
            .collection(ATTEMPTS)
            .get()
            .await()
        return attemptSnapshot.documents.map { attempt ->
            val answerSnapshot = attempt.reference.collection(ANSWERS).get().await()
            val studentRoot = requireNotNull(attempt.reference.parent.parent)
            val essaySnapshot = studentRoot.collection(ESSAY_SUBMISSIONS)
                .whereEqualTo("owner_uid", uid)
                .get()
                .await()
            val essaysForAttempt = essaySnapshot.documents.filter {
                it.getString("attempt_id") == attempt.id
                    && it.getString("device_id") == attempt.getString("device_id")
            }
            val answers = answerSnapshot.documents.map { answer ->
                CloudAnswerDetail(
                    questionId = answer.getString("question_id").orEmpty(),
                    questionType = answer.getString("question_type").orEmpty(),
                    questionContent = answer.getString("question_content").orEmpty(),
                    selectedOptionId = answer.getString("selected_option_id"),
                    essayText = answer.getString("essay_text")
                )
            }
            val essays = essaysForAttempt.map { essay ->
                CloudEssayDetail(
                    questionId = essay.getString("question_id").orEmpty(),
                    questionContent = essay.getString("question_content").orEmpty(),
                    answerText = essay.getString("answer_text").orEmpty(),
                    maximumScore = essay.getDouble("maximum_score") ?: 0.0,
                    awardedScore = essay.getDouble("awarded_score"),
                    status = essay.getString("status").orEmpty(),
                    teacherFeedback = essay.getString("teacher_feedback")
                )
            }
            val automaticScore = attempt.getDouble("earned_automatic_score") ?: 0.0
            val gradedEssayScore = essays.filter { it.status == "GRADED" }.sumOf { it.awardedScore ?: 0.0 }
            val storedFinalScore = attempt.getDouble("earned_final_score")
            val submittedAt = attempt.getTimestamp("submitted_at")?.toDate()?.time
                ?: attempt.getTimestamp("started_at")?.toDate()?.time ?: 0L
            CloudAttemptDetail(
                attemptId = attempt.id,
                examId = attempt.getString("exam_id").orEmpty(),
                examName = attempt.getString("exam_name").orEmpty(),
                status = attempt.getString("status").orEmpty(),
                gradingStatus = when {
                    essays.any { it.status == "PENDING_REVIEW" } -> "PENDING_REVIEW"
                    essays.any { it.status == "GRADED" } -> "GRADED"
                    essays.isNotEmpty() && essays.all { it.status == "NOT_SUBMITTED" } -> "NO_SUBMISSIONS"
                    else -> attempt.getString("grading_status").orEmpty()
                },
                submittedAtMillis = submittedAt,
                automaticScore = automaticScore,
                maximumScore = attempt.getDouble("maximum_score") ?: 0.0,
                finalScore = storedFinalScore ?: (automaticScore + gradedEssayScore),
                answers = answers,
                essays = essays
            )
        }.sortedByDescending { it.submittedAtMillis }
    }

    companion object {
        const val ROOT_COLLECTION = "HTVAData"
        const val ATTEMPTS = "LEARNING_ATTEMPTS"
        const val ESSAY_ATTEMPTS = "ESSAY_ATTEMPTS"
        const val ESSAY_SUBMISSIONS = "ESSAY_SUBMISSIONS"
        const val ANSWERS = "ANSWERS"
        private const val TAG = "ExamAttemptRepository"
        private const val IDENTITY_PREFERENCES = "htavk_device_identity"
        private const val KEY_DEVICE_ID = "device_id"
    }
}
