package io.legado.app.study.help

import android.content.Context
import io.legado.app.constant.PreferKey
import io.legado.app.utils.getPrefInt
import io.legado.app.utils.getPrefLong
import io.legado.app.utils.getPrefString
import io.legado.app.utils.putPrefInt
import io.legado.app.utils.putPrefLong
import io.legado.app.utils.putPrefString
import splitties.init.appCtx
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 今日统计：识词数、阅读时长（分钟）。
 * 跨天自动清零，数据落在 SharedPreferences，避免额外表。
 */
object StudyStats {

    private val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    private fun today(): String = dateFormat.format(Date())

    private fun context(): Context = appCtx

    private fun ensureToday() {
        val today = today()
        val saved = context().getPrefString(PreferKey.studyTodayDate)
        if (saved != today) {
            context().putPrefString(PreferKey.studyTodayDate, today)
            context().putPrefInt(PreferKey.studyTodayWords, 0)
            context().putPrefLong(PreferKey.studyTodayMinutes, 0L)
        }
    }

    val todayWords: Int
        get() {
            ensureToday()
            return context().getPrefInt(PreferKey.studyTodayWords, 0)
        }

    val todayMinutes: Long
        get() {
            ensureToday()
            return context().getPrefLong(PreferKey.studyTodayMinutes, 0L)
        }

    fun addWord(count: Int = 1) {
        ensureToday()
        context().putPrefInt(PreferKey.studyTodayWords, todayWords + count)
    }

    private var sessionStart = 0L

    fun onReaderStart() {
        sessionStart = System.currentTimeMillis()
    }

    /** 退出阅读时结算时长 */
    fun onReaderStop() {
        if (sessionStart <= 0L) return
        val minutes = (System.currentTimeMillis() - sessionStart) / 60_000
        sessionStart = 0L
        if (minutes <= 0) return
        ensureToday()
        context().putPrefLong(PreferKey.studyTodayMinutes, todayMinutes + minutes)
    }
}
