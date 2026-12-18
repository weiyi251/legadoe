package io.legado.app.study.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface StudyWordDao {

    @Query("select * from studyWords where state = 1 order by nextReviewTime, addTime desc")
    fun flowLearning(): Flow<List<StudyWord>>

    @Query("select * from studyWords where state = 2 order by updateTime desc")
    fun flowMastered(): Flow<List<StudyWord>>

    @Query("select * from studyWords order by addTime desc")
    fun flowAll(): Flow<List<StudyWord>>

    @Query("select word from studyWords where state = 2")
    suspend fun masteredWords(): List<String>

    /** 生词本里正在学的词，排版时优先替换 */
    @Query("select word from studyWords where state = 1")
    suspend fun learningWords(): List<String>

    @Query("select * from studyWords where word = :word")
    suspend fun getWord(word: String): StudyWord?

    @Query("select * from studyWords where state = 1 and nextReviewTime <= :time order by nextReviewTime")
    suspend fun dueWords(time: Long): List<StudyWord>

    @Query("select count(*) from studyWords where state = :state")
    fun flowCount(state: Int): Flow<Int>

    @Query("select count(*) from studyWords where state = 1 and nextReviewTime <= :time")
    suspend fun dueCount(time: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(word: StudyWord)

    @Query("update studyWords set state = :state, updateTime = :time, nextReviewTime = :nextReview where word = :word")
    suspend fun setState(word: String, state: Int, time: Long, nextReview: Long)

    @Query("update studyWords set hitCount = hitCount + 1, updateTime = :time where word = :word")
    suspend fun increaseHit(word: String, time: Long)

    @Query("update studyWords set state = :state, reviewStage = :stage, nextReviewTime = :nextReview, updateTime = :time where word = :word")
    suspend fun updateSchedule(word: String, state: Int, stage: Int, nextReview: Long, time: Long)

    @Query("delete from studyWords where word = :word")
    suspend fun delete(word: String)

    @Query("delete from studyWords where state = 2")
    suspend fun clearMastered()
}
