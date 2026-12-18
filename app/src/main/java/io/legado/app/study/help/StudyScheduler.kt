package io.legado.app.study.help

import io.legado.app.R
import io.legado.app.data.appDb
import io.legado.app.study.data.StudyWord
import io.legado.app.study.data.StudyWordDao
import splitties.init.appCtx

/**
 * 复习调度：简化版艾宾浩斯。
 *
 * 阶段间隔（分钟）: 10, 1440(1天), 2880(2天), 5760(4天), 10080(7天), 20160(14天), 43200(30天)
 * 走完全部阶段后标记为已掌握。
 */
object StudyScheduler {

    internal val INTERVALS_MINUTES = longArrayOf(
        10L,          // 10 分钟
        24L * 60,     // 1 天
        2 * 24L * 60, // 2 天
        4 * 24L * 60, // 4 天
        7 * 24L * 60, // 7 天
        14 * 24L * 60,// 14 天
        30 * 24L * 60 // 30 天
    )

    /** 一次调度计算的结果，纯数据便于单元测试 */
    internal data class Schedule(val state: Int, val stage: Int, val nextReviewTime: Long)

    /** 新词 / 重新学习：排第一次复习（10 分钟后） */
    internal fun scheduleNew(now: Long): Schedule = Schedule(
        state = StudyWord.STATE_LEARNING,
        stage = 0,
        nextReviewTime = now + INTERVALS_MINUTES[0] * 60_000L,
    )

    /** 记住了：推进一个阶段；走完全部阶段后标记为已掌握 */
    internal fun scheduleReview(currentStage: Int, now: Long): Schedule {
        val nextStage = currentStage + 1
        return if (nextStage >= INTERVALS_MINUTES.size) {
            Schedule(StudyWord.STATE_MASTERED, nextStage, 0L)
        } else {
            Schedule(
                StudyWord.STATE_LEARNING,
                nextStage,
                now + INTERVALS_MINUTES[nextStage] * 60_000L,
            )
        }
    }

    /** 还没记住：阶段回退一级（不低于 0），十分钟后再出现 */
    internal fun scheduleAgain(currentStage: Int, now: Long): Schedule {
        val backStage = (currentStage - 1).coerceAtLeast(0)
        return Schedule(
            StudyWord.STATE_LEARNING,
            backStage,
            now + INTERVALS_MINUTES[0] * 60_000L,
        )
    }

    private val dao: StudyWordDao get() = appDb.studyWordDao

    /** 记住一个词：加入生词本并排第一次复习 */
    suspend fun addWord(word: StudyWord) {
        val now = System.currentTimeMillis()
        val schedule = scheduleNew(now)
        val exists = dao.getWord(word.word)
        if (exists != null) {
            // 已存在则重置为学习中，重新排队（单条 SQL 同时更新状态、阶段与时间）
            dao.updateSchedule(
                word.word,
                schedule.state,
                schedule.stage,
                schedule.nextReviewTime,
                now
            )
        } else {
            dao.upsert(
                word.copy(
                    state = schedule.state,
                    reviewStage = schedule.stage,
                    nextReviewTime = schedule.nextReviewTime,
                )
            )
        }
    }

    /** 复习一次，按当前阶段推进 */
    suspend fun review(word: String) {
        val entity = dao.getWord(word) ?: return
        val now = System.currentTimeMillis()
        val schedule = scheduleReview(entity.reviewStage, now)
        dao.updateSchedule(word, schedule.state, schedule.stage, schedule.nextReviewTime, now)
    }

    /** "还没记住"：阶段回退一级，十分钟后再出现 */
    suspend fun again(word: String) {
        val entity = dao.getWord(word) ?: return
        val now = System.currentTimeMillis()
        val schedule = scheduleAgain(entity.reviewStage, now)
        dao.updateSchedule(word, schedule.state, schedule.stage, schedule.nextReviewTime, now)
    }

    /** 标记已掌握（不再替换、不再复习） */
    suspend fun markMastered(word: String) {
        dao.setState(word, StudyWord.STATE_MASTERED, System.currentTimeMillis(), 0L)
    }

    /** 重新回到学习中 */
    suspend fun markLearning(word: String) {
        val now = System.currentTimeMillis()
        val schedule = scheduleNew(now)
        dao.updateSchedule(word, schedule.state, schedule.stage, schedule.nextReviewTime, now)
    }

    suspend fun dueCount(): Int = dao.dueCount(System.currentTimeMillis())

    suspend fun dueWords(): List<StudyWord> = dao.dueWords(System.currentTimeMillis())

    /** 把已掌握列表与生词本同步给替换引擎 */
    suspend fun syncMasteredToEngine() {
        StudyEngine.updateMastered(dao.masteredWords())
        StudyEngine.updateWordBook(dao.learningWords())
    }

    fun stageLabel(stage: Int): String = when {
        stage <= 0 -> appCtx.getString(R.string.study_stage_new)
        stage >= INTERVALS_MINUTES.size -> appCtx.getString(R.string.study_mastered)
        else -> appCtx.getString(R.string.study_stage_n, stage)
    }

    /** 下次复习还有多久，列表里直接显示「3 天后」比「第 2 阶段」直观 */
    fun nextReviewLabel(nextTime: Long): String {
        if (nextTime <= 0L) return ""
        val delta = nextTime - System.currentTimeMillis()
        if (delta <= 0L) return appCtx.getString(R.string.study_due_now)
        val minutes = delta / 60_000
        return when {
            minutes < 60 -> appCtx.getString(
                R.string.study_next_minutes,
                minutes.coerceAtLeast(1).toInt()
            )
            minutes < 24 * 60 -> appCtx.getString(
                R.string.study_next_hours,
                (minutes / 60).toInt()
            )
            else -> appCtx.getString(
                R.string.study_next_days,
                (minutes / (24 * 60)).toInt()
            )
        }
    }
}
