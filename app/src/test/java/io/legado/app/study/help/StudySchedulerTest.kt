package io.legado.app.study.help

import io.legado.app.study.data.StudyWord
import org.junit.Assert.assertEquals
import org.junit.Test

class StudySchedulerTest {

    private val minute = 60_000L

    @Test
    fun `new word is scheduled ten minutes later`() {
        val now = 1_000L
        val schedule = StudyScheduler.scheduleNew(now)

        assertEquals(StudyWord.STATE_LEARNING, schedule.state)
        assertEquals(0, schedule.stage)
        assertEquals(now + 10 * minute, schedule.nextReviewTime)
    }

    @Test
    fun `review advances stage and interval`() {
        val now = 2_000L
        val first = StudyScheduler.scheduleReview(0, now)

        assertEquals(StudyWord.STATE_LEARNING, first.state)
        assertEquals(1, first.stage)
        assertEquals(now + 24 * 60 * minute, first.nextReviewTime)

        val last = StudyScheduler.INTERVALS_MINUTES.size - 2
        val secondLast = StudyScheduler.scheduleReview(last, now)
        assertEquals(StudyWord.STATE_LEARNING, secondLast.state)
        assertEquals(last + 1, secondLast.stage)
        assertEquals(
            now + StudyScheduler.INTERVALS_MINUTES.last() * minute,
            secondLast.nextReviewTime
        )
    }

    @Test
    fun `review after last stage marks word mastered`() {
        val now = 3_000L
        val result = StudyScheduler.scheduleReview(
            StudyScheduler.INTERVALS_MINUTES.size - 1,
            now
        )

        assertEquals(StudyWord.STATE_MASTERED, result.state)
        assertEquals(StudyScheduler.INTERVALS_MINUTES.size, result.stage)
        assertEquals(0L, result.nextReviewTime)
    }

    @Test
    fun `again steps back one stage and never below zero`() {
        val now = 4_000L
        val back = StudyScheduler.scheduleAgain(3, now)

        assertEquals(StudyWord.STATE_LEARNING, back.state)
        assertEquals(2, back.stage)
        assertEquals(now + 10 * minute, back.nextReviewTime)

        val floor = StudyScheduler.scheduleAgain(0, now)
        assertEquals(0, floor.stage)
        assertEquals(now + 10 * minute, floor.nextReviewTime)
    }
}
