package io.legado.app.study.help

import io.legado.app.data.appDb
import io.legado.app.study.data.StudyWord
import io.legado.app.study.data.StudyWordDao

/**
 * 复习调度：简化版艾宾浩斯。
 *
 * 阶段间隔（分钟）: 10, 1440(1天), 2880(2天), 5760(4天), 10080(7天), 20160(14天), 43200(30天)
 * 走完全部阶段后标记为已掌握。
 */
object StudyScheduler {

    private val INTERVALS_MINUTES = longArrayOf(
        10L,          // 10 分钟
        24L * 60,     // 1 天
        2 * 24L * 60, // 2 天
        4 * 24L * 60, // 4 天
        7 * 24L * 60, // 7 天
        14 * 24L * 60,// 14 天
        30 * 24L * 60 // 30 天
    )

    private val dao: StudyWordDao get() = appDb.studyWordDao

    /** 记住一个词：加入生词本并排第一次复习 */
    suspend fun addWord(word: StudyWord) {
        val now = System.currentTimeMillis()
        val exists = dao.getWord(word.word)
        if (exists != null) {
            // 已存在则重置为学习中，重新排队
            dao.schedule(word.word, 0, now + INTERVALS_MINUTES[0] * 60_000, now)
            dao.setState(word.word, StudyWord.STATE_LEARNING, now, now + INTERVALS_MINUTES[0] * 60_000)
        } else {
            dao.upsert(
                word.copy(
                    state = StudyWord.STATE_LEARNING,
                    reviewStage = 0,
                    nextReviewTime = now + INTERVALS_MINUTES[0] * 60_000,
                )
            )
        }
    }

    /** 复习一次，按当前阶段推进 */
    suspend fun review(word: String) {
        val entity = dao.getWord(word) ?: return
        val now = System.currentTimeMillis()
        val nextStage = entity.reviewStage + 1
        if (nextStage >= INTERVALS_MINUTES.size) {
            dao.setState(word, StudyWord.STATE_MASTERED, now, 0L)
            dao.schedule(word, nextStage, 0L, now)
        } else {
            dao.schedule(word, nextStage, now + INTERVALS_MINUTES[nextStage] * 60_000, now)
        }
    }

    /** "还没记住"：阶段回退一级，十分钟后再出现 */
    suspend fun again(word: String) {
        val entity = dao.getWord(word) ?: return
        val now = System.currentTimeMillis()
        val backStage = (entity.reviewStage - 1).coerceAtLeast(0)
        dao.schedule(word, backStage, now + INTERVALS_MINUTES[0] * 60_000, now)
        dao.setState(word, StudyWord.STATE_LEARNING, now, now + INTERVALS_MINUTES[0] * 60_000)
    }

    /** 标记已掌握（不再替换、不再复习） */
    suspend fun markMastered(word: String) {
        dao.setState(word, StudyWord.STATE_MASTERED, System.currentTimeMillis(), 0L)
    }

    /** 重新回到学习中 */
    suspend fun markLearning(word: String) {
        val now = System.currentTimeMillis()
        dao.schedule(word, 0, now + INTERVALS_MINUTES[0] * 60_000, now)
        dao.setState(word, StudyWord.STATE_LEARNING, now, now + INTERVALS_MINUTES[0] * 60_000)
    }

    suspend fun dueCount(): Int = dao.dueCount(System.currentTimeMillis())

    suspend fun dueWords(): List<StudyWord> = dao.dueWords(System.currentTimeMillis())

    /** 把已掌握列表与生词本同步给替换引擎 */
    suspend fun syncMasteredToEngine() {
        StudyEngine.updateMastered(dao.masteredWords())
        StudyEngine.updateWordBook(dao.learningWords())
    }

    fun stageLabel(stage: Int): String = when {
        stage <= 0 -> "新词"
        stage >= INTERVALS_MINUTES.size -> "已掌握"
        else -> "第 ${stage} 阶段"
    }

    /** 下次复习还有多久，列表里直接显示「3 天后」比「第 2 阶段」直观 */
    fun nextReviewLabel(nextTime: Long): String {
        if (nextTime <= 0L) return ""
        val delta = nextTime - System.currentTimeMillis()
        if (delta <= 0L) return "该复习了"
        val minutes = delta / 60_000
        return when {
            minutes < 60 -> "${minutes.coerceAtLeast(1)} 分钟后"
            minutes < 24 * 60 -> "${minutes / 60} 小时后"
            else -> "${minutes / (24 * 60)} 天后"
        }
    }
}
