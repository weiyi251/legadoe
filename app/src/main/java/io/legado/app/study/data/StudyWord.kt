package io.legado.app.study.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 生词本条目。单词本身是主键，跨书共享。
 *
 * state: 0 未学 / 1 学习中 / 2 已掌握
 */
@Entity(
    tableName = "studyWords",
    indices = [Index(value = ["state"]), Index(value = ["nextReviewTime"])]
)
data class StudyWord(
    @PrimaryKey
    var word: String = "",
    @ColumnInfo(defaultValue = "''")
    var phonetic: String = "",
    /** 释义用 | 分隔，顺序取自词典 */
    @ColumnInfo(defaultValue = "''")
    var translation: String = "",
    @ColumnInfo(defaultValue = "''")
    var tag: String = "",
    @ColumnInfo(defaultValue = "0")
    var state: Int = STATE_LEARNING,
    @ColumnInfo(defaultValue = "0")
    var addTime: Long = System.currentTimeMillis(),
    @ColumnInfo(defaultValue = "0")
    var updateTime: Long = System.currentTimeMillis(),
    /** 下次复习时间，0 表示不参与调度 */
    @ColumnInfo(defaultValue = "0")
    var nextReviewTime: Long = 0L,
    /** 已完成的复习阶段，用于艾宾浩斯间隔 */
    @ColumnInfo(defaultValue = "0")
    var reviewStage: Int = 0,
    /** 在正文中被点击/出现的次数 */
    @ColumnInfo(defaultValue = "0")
    var hitCount: Int = 0,
    @ColumnInfo(defaultValue = "''")
    var bookName: String = "",
    @ColumnInfo(defaultValue = "''")
    var bookAuthor: String = "",
) {

    val translationList: List<String>
        get() = translation.split('|').map { it.trim() }.filter { it.isNotEmpty() }

    val tagList: List<String>
        get() = tag.split(' ').filter { it.isNotEmpty() }

    companion object {
        const val STATE_LEARNING = 1
        const val STATE_MASTERED = 2
    }
}
