package io.legado.app.help.config

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import io.legado.app.R
import io.legado.app.constant.EventBus
import io.legado.app.constant.Theme
import io.legado.app.help.LifecycleHelp
import io.legado.app.help.book.ResourceThemeGeneration
import io.legado.app.lib.theme.ThemeStore
import io.legado.app.model.BookCover
import io.legado.app.utils.getCompatColor
import io.legado.app.utils.postEvent
import splitties.init.appCtx

/**
 * 日夜模式。
 *
 * 之前这里管理着一整套可持久化的配色：主色 / 强调色 / 背景色 / 底栏色分开存，
 * 加上「主题列表」可以随时把任意一组色值套回来。问题就在这 —— 深色主题下
 * 用户把背景调亮、或把主色改成深色，页面上就会出现「黑字黑底」。
 *
 * 现在只保留两件事：
 *  1. 一句话决定当前是浅色还是暗色（日间 / 夜间 / 跟随系统 / 墨水屏）；
 *  2. 让 AppCompat 按这个决定去挑 values 或 values-night。
 *
 * 所有颜色都是资源里的固定令牌，代码里没有任何可写的颜色状态，
 * 因此「黑底黑字」在结构上就不可能再出现。
 */
@Suppress("unused")
object ThemeConfig {

    fun getTheme() = when {
        AppConfig.isEInkMode -> Theme.EInk
        AppConfig.isNightTheme -> Theme.Dark
        else -> Theme.Light
    }

    fun isDarkTheme(): Boolean = getTheme() == Theme.Dark

    /** 切换日夜后让窗口重新取色 */
    fun applyDayNight(context: Context, recreateAllActivities: Boolean = false) {
        applyTheme(context)
        initNightMode()
        BookCover.upDefaultCover()
        if (recreateAllActivities) {
            LifecycleHelp.recreateActivities()
        } else {
            postEvent(EventBus.RECREATE, "")
        }
    }

    /** 冷启动时调用 */
    fun applyDayNightInit(context: Context) {
        applyTheme(context)
        initNightMode()
    }

    private fun initNightMode() {
        val targetMode = if (AppConfig.isNightTheme) {
            AppCompatDelegate.MODE_NIGHT_YES
        } else {
            AppCompatDelegate.MODE_NIGHT_NO
        }
        AppCompatDelegate.setDefaultNightMode(targetMode)
    }

    /**
     * 把当前模式写进 ThemeStore 的只读缓存，并让资源重新解析一次。
     * 这里已经不再写入任何色值 —— 颜色由 values / values-night 决定。
     */
    fun applyTheme(context: Context) {
        ThemeStore.init(context)
        ResourceThemeGeneration.changed()
    }

    /** 墨水屏/夜间切换后状态栏图标的深色，由 BaseActivity 依据资源亮度自动处理 */
    fun statusBarIconLight(context: Context): Boolean =
        io.legado.app.utils.ColorUtils.isColorLight(
            context.getCompatColor(R.color.surface_page)
        )

    fun defaultSurface(): Int = appCtx.getCompatColor(R.color.surface_page)
}
