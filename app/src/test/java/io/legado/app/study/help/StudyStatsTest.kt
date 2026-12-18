package io.legado.app.study.help

import org.junit.Assert.assertEquals
import org.junit.Test

class StudyStatsTest {

    private val today = "2026-12-18"

    @Test
    fun `short reading sessions accumulate millis across stops`() {
        var state = StudyStatsCalc.addReadMillis(StudyStatsCalc.empty(today), 59_000L, today)
        state = StudyStatsCalc.addReadMillis(state, 59_000L, today)

        assertEquals(118_000L, state.millis)
        assertEquals(1L, StudyStatsCalc.minutes(state.millis))
        assertEquals(today, state.date)
    }

    @Test
    fun `reading millis are retained below one minute`() {
        val state = StudyStatsCalc.addReadMillis(StudyStatsCalc.empty(today), 59_000L, today)

        assertEquals(59_000L, state.millis)
        assertEquals(0L, StudyStatsCalc.minutes(state.millis))
    }

    @Test
    fun `non positive elapsed time does not change stats`() {
        val start = StudyStatsCalc.addWord(StudyStatsCalc.empty(today), 2, today)
        val after = StudyStatsCalc.addReadMillis(start, 0L, today)

        assertEquals(start, after)
        assertEquals(2, after.words)
    }

    @Test
    fun `new day resets words and reading time`() {
        val yesterday = "2026-12-17"
        val old = StudyStatsCalc.addReadMillis(
            StudyStatsCalc.addWord(StudyStatsCalc.empty(yesterday), 5, yesterday),
            90_000L,
            yesterday
        )
        val fresh = StudyStatsCalc.addReadMillis(old, 30_000L, today)

        assertEquals(today, fresh.date)
        assertEquals(0, fresh.words)
        assertEquals(30_000L, fresh.millis)
    }

    @Test
    fun `adding a word on a new day starts from zero`() {
        val yesterday = StudyStatsCalc.addWord(
            StudyStatsCalc.empty("2026-12-17"),
            3,
            "2026-12-17"
        )
        val added = StudyStatsCalc.addWord(yesterday, 1, today)

        assertEquals(today, added.date)
        assertEquals(1, added.words)
        assertEquals(0L, added.millis)
    }

    @Test
    fun `legacy minute preference migrates to millis`() {
        assertEquals(120_000L, StudyStatsCalc.legacyMillis(false, 0L, 2L))
        assertEquals(45_000L, StudyStatsCalc.legacyMillis(true, 45_000L, 99L))
    }
}
