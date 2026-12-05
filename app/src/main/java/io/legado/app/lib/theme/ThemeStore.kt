package io.legado.app.lib.theme

import android.content.Context
import androidx.annotation.ColorInt
import io.legado.app.R
import io.legado.app.utils.getCompatColor
import splitties.init.appCtx

/**
 * 全局取色。
 *
 * 这里以前是一套可持久化的主题存储：主色、强调色、背景色、底栏色全都存在
 * SharedPreferences 里，用户在设置页改一个色就会把某一页变成「黑字黑底」。
 * 现在只保留两套固定的语义色板 —— 浅色在 values/，暗色在 values-night/，
 * 系统按 night 资源自动切换，代码里不再有任何可写的颜色状态。
 *
 * 布局引用 @color/xxx 令牌；这里是 Kotlin 侧的同一份取值，
 * 供自绘控件（立体书架、自动翻页光标等）使用。
 */
@Suppress("unused")
object ThemeStore {

    fun init(context: Context) = Unit

    @ColorInt
    fun primaryColor(context: Context = appCtx): Int =
        context.getCompatColor(R.color.primary)

    @ColorInt
    fun primaryColorDark(context: Context = appCtx): Int =
        context.getCompatColor(R.color.primaryDark)

    @ColorInt
    fun accentColor(context: Context = appCtx): Int =
        context.getCompatColor(R.color.accent_system)

    @ColorInt
    fun backgroundColor(context: Context = appCtx): Int =
        context.getCompatColor(R.color.surface_page)

    @ColorInt
    fun bottomBackground(context: Context = appCtx): Int =
        context.getCompatColor(R.color.surface_grouped)

    @ColorInt
    fun statusBarColor(context: Context, transparent: Boolean): Int =
        context.getCompatColor(R.color.surface_page)

    @ColorInt
    fun navigationBarColor(context: Context): Int =
        context.getCompatColor(R.color.surface_grouped)

    @ColorInt
    fun textColorPrimary(context: Context = appCtx): Int =
        context.getCompatColor(R.color.text_primary)

    @ColorInt
    fun textColorSecondary(context: Context = appCtx): Int =
        context.getCompatColor(R.color.text_secondary)

    @ColorInt
    fun textColorPrimaryInverse(context: Context = appCtx): Int =
        context.getCompatColor(R.color.text_on_accent)

    @ColorInt
    fun textColorSecondaryInverse(context: Context = appCtx): Int =
        context.getCompatColor(R.color.text_on_accent)

    /** 底栏不再做「沉浸」，避免半透明叠色 */
    fun transparentNavBar(context: Context = appCtx): Boolean = false

    fun coloredStatusBar(context: Context = appCtx): Boolean = true

    fun coloredNavigationBar(context: Context = appCtx): Boolean = true
}
