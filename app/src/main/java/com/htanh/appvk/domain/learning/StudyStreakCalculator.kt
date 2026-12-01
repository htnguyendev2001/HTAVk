package com.htanh.appvk.domain.learning

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Pure calendar-day streak calculation. Dates use yyyy-MM-dd and UTC arithmetic
 * so daylight-saving transitions cannot create or skip a streak day.
 */
object StudyStreakCalculator {
    private val formatter = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
        isLenient = false
        timeZone = TimeZone.getTimeZone("UTC")
    }

    fun currentStreak(today: String, completedDays: Set<String>): Int {
        val cursor = parseDay(today) ?: return 0
        if (today !in completedDays) cursor.add(Calendar.DAY_OF_YEAR, -1)
        var count = 0
        while (formatter.format(cursor.time) in completedDays) {
            count++
            cursor.add(Calendar.DAY_OF_YEAR, -1)
        }
        return count
    }

    fun longestStreak(completedDays: Set<String>): Int {
        var longest = 0
        var current = 0
        var previous: Calendar? = null
        completedDays.mapNotNull(::parseDay).sortedBy { it.timeInMillis }.forEach { day ->
            val prior = previous
            if (prior == null) {
                current = 1
            } else {
                val expected = (prior.clone() as Calendar).apply {
                    add(Calendar.DAY_OF_YEAR, 1)
                }
                current = if (formatter.format(expected.time) == formatter.format(day.time)) current + 1 else 1
            }
            longest = maxOf(longest, current)
            previous = day
        }
        return longest
    }

    private fun parseDay(value: String): Calendar? = runCatching {
        val parsed: Date = formatter.parse(value) ?: return null
        Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.US).apply {
            time = parsed
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
    }.getOrNull()
}
