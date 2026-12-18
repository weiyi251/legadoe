package io.legado.app.study.help

import android.content.SharedPreferences
import io.legado.app.constant.PreferKey
import io.legado.app.utils.defaultSharedPreferences
import splitties.init.appCtx
import java.time.LocalDate

/** 某一天的阅读统计快照，纯数据便于单元测试 */
internal data class StudyDay(
    val date: String,
    val words: Int,
    val millis: Long,
)

/** 今日统计的纯计算部分：跨天清零、毫秒累计与旧分钟字段迁移 */
internal object StudyStatsCalc {

    fun empty(today: String): StudyDay = StudyDay(today, 0, 0L)

    /** 兼容旧版只存整分钟的字段：首次读取时按毫秒迁移 */
    fun legacyMillis(hasMillis: Boolean, millis: Long, legacyMinutes: Long): Long =
        if (hasMillis) millis else legacyMinutes * 60_000L

    /** 日期不是今天时清零，否则沿用原计数 */
    fun normalize(date: String?, words: Int, millis: Long, today: String): StudyDay =
        if (date == today) StudyDay(today, words, millis) else empty(today)

    fun addWord(current: StudyDay, count: Int, today: String): StudyDay {
        val base = normalize(current.date, current.words, current.millis, today)
        return base.copy(words = base.words + count)
    }

    fun addReadMillis(current: StudyDay, elapsed: Long, today: String): StudyDay {
        if (elapsed <= 0L) return current
        val base = normalize(current.date, current.words, current.millis, today)
        return base.copy(millis = base.millis + elapsed)
    }

    fun minutes(millis: Long): Long = millis / 60_000L
}

/**
 * 今日统计：识词数、阅读时长（分钟）。
 * 跨天自动清零，数据落在 SharedPreferences，避免额外表。
 */
object StudyStats {

    private fun today(): String = LocalDate.now().toString()

    private fun readMillis(prefs: SharedPreferences): Long =
        StudyStatsCalc.legacyMillis(
            hasMillis = prefs.contains(PreferKey.studyTodayMillis),
            millis = prefs.getLong(PreferKey.studyTodayMillis, 0L),
            legacyMinutes = prefs.getLong(PreferKey.studyTodayMinutes, 0L),
        )

    private fun readDay(prefs: SharedPreferences): StudyDay = StudyDay(
        date = prefs.getString(PreferKey.studyTodayDate, null).orEmpty(),
        words = prefs.getInt(PreferKey.studyTodayWords, 0),
        millis = readMillis(prefs),
    )

    private fun writeDay(prefs: SharedPreferences, day: StudyDay) {
        prefs.edit().apply {
            putString(PreferKey.studyTodayDate, day.date)
            putInt(PreferKey.studyTodayWords, day.words)
            putLong(PreferKey.studyTodayMinutes, 0L)
            putLong(PreferKey.studyTodayMillis, day.millis)
        }.apply()
    }

    /** 读取今日状态；跨天时一次性清零并写回 */
    private fun state(): StudyDay {
        val prefs = appCtx.defaultSharedPreferences
        val today = today()
        val stored = readDay(prefs)
        if (stored.date != today) {
            val fresh = StudyStatsCalc.empty(today)
            writeDay(prefs, fresh)
            return fresh
        }
        return stored
    }

    val todayWords: Int
        get() = synchronized(this) { state().words }

    val todayMinutes: Long
        get() = synchronized(this) { StudyStatsCalc.minutes(state().millis) }

    @Synchronized
    fun addWord(count: Int = 1) {
        val prefs = appCtx.defaultSharedPreferences
        val next = StudyStatsCalc.addWord(readDay(prefs), count, today())
        writeDay(prefs, next)
    }

    /** 累加阅读毫秒数：不足一分钟的零头也保留，多次短读不会丢失时长 */
    @Synchronized
    private fun addReadMillis(elapsed: Long) {
        if (elapsed <= 0L) return
        val prefs = appCtx.defaultSharedPreferences
        val next = StudyStatsCalc.addReadMillis(readDay(prefs), elapsed, today())
        writeDay(prefs, next)
    }

    private var sessionStart = 0L

    @Synchronized
    fun onReaderStart() {
        if (sessionStart <= 0L) {
            sessionStart = System.currentTimeMillis()
        }
    }

    /** 退出阅读时结算时长 */
    @Synchronized
    fun onReaderStop() {
        val start = sessionStart
        if (start <= 0L) return
        sessionStart = 0L
        addReadMillis(System.currentTimeMillis() - start)
    }
}
