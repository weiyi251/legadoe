package io.legado.app.study.ui

import io.legado.app.R
import io.legado.app.data.appDb
import io.legado.app.study.data.StudyWord
import io.legado.app.study.help.StudyDict
import io.legado.app.study.help.StudyEngine
import io.legado.app.study.help.StudyScheduler
import io.legado.app.study.help.StudyStats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 词卡与单词详情页共用的生词本 / 已掌握操作，避免两处各维护一份状态机。
 */
object StudyWordActions {

    /** [message] 是要提示的文案资源，null 表示无需提示；[changed] 为 false 时调用方不需要刷新界面 */
    data class Outcome(val message: Int?, val changed: Boolean)

    /** 加入 / 移出生词本；已掌握的词会重新回到学习中 */
    suspend fun toggleNotebook(
        word: String,
        bookName: String,
        bookAuthor: String = "",
    ): Outcome {
        val saved = appDb.studyWordDao.getWord(word)
        val message: Int? = when {
            saved == null -> {
                val entity = withContext(Dispatchers.IO) {
                    StudyDict.toStudyWord(word, bookName, bookAuthor)
                } ?: return Outcome(R.string.study_empty, changed = false)
                StudyScheduler.addWord(entity)
                StudyStats.addWord()
                R.string.study_added
            }

            saved.state == StudyWord.STATE_MASTERED -> {
                // 已掌握词加入生词本：取消已掌握并回到学习中
                StudyScheduler.markLearning(word)
                R.string.study_added
            }

            else -> {
                appDb.studyWordDao.delete(word)
                null
            }
        }
        StudyEngine.refreshWordBook()
        return Outcome(message, changed = true)
    }

    /** 标记已掌握 / 撤销已掌握；不在生词本里的词直接记录为已掌握 */
    suspend fun toggleMastered(
        word: String,
        bookName: String,
        bookAuthor: String = "",
    ): Outcome {
        val saved = appDb.studyWordDao.getWord(word)
        val message: Int = when {
            saved == null -> {
                // 直接标记掌握：只建已掌握记录，不进生词本
                val entity = withContext(Dispatchers.IO) {
                    StudyDict.toStudyWord(word, bookName, bookAuthor)
                } ?: return Outcome(R.string.study_empty, changed = false)
                appDb.studyWordDao.upsert(
                    entity.copy(
                        state = StudyWord.STATE_MASTERED,
                        nextReviewTime = 0L,
                    )
                )
                R.string.study_marked_mastered
            }

            saved.state == StudyWord.STATE_MASTERED -> {
                // 再点一次取消已掌握
                appDb.studyWordDao.delete(word)
                R.string.study_mastered_canceled
            }

            else -> {
                StudyScheduler.markMastered(word)
                R.string.study_marked_mastered
            }
        }
        StudyEngine.refreshWordBook()
        return Outcome(message, changed = true)
    }
}
