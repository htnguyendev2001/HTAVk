package com.htanh.appvk.domain.learning

import org.junit.Assert.assertEquals
import org.junit.Test

class StudyStreakCalculatorTest {
    @Test
    fun currentStreakIncludesTodayWhenGoalReached() {
        assertEquals(3, StudyStreakCalculator.currentStreak(
            today = "2026-12-01",
            completedDays = setOf("2026-11-29", "2026-11-30", "2026-12-01")
        ))
    }

    @Test
    fun currentStreakUsesYesterdayWhenTodayIsIncomplete() {
        assertEquals(2, StudyStreakCalculator.currentStreak(
            today = "2026-12-01",
            completedDays = setOf("2026-11-29", "2026-11-30")
        ))
    }

    @Test
    fun currentStreakBreaksAfterMissedDay() {
        assertEquals(0, StudyStreakCalculator.currentStreak(
            today = "2026-12-01",
            completedDays = setOf("2026-11-28", "2026-11-30")
        ))
    }

    @Test
    fun longestStreakFindsLongestConsecutiveRun() {
        assertEquals(3, StudyStreakCalculator.longestStreak(
            setOf("2026-11-25", "2026-11-27", "2026-11-28", "2026-11-29", "2026-12-01")
        ))
    }

    @Test
    fun invalidDatesAreIgnored() {
        assertEquals(2, StudyStreakCalculator.longestStreak(
            setOf("2026-11-30", "not-a-date", "2026-12-01")
        ))
    }
}
