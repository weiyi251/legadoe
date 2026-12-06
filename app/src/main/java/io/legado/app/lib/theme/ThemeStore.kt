package io.legado.app.lib.theme

import android.content.Context
import androidx.annotation.AttrRes
import androidx.annotation.ColorInt
import io.legado.app.R
import io.legado.app.utils.getCompatColor
import splitties.init.appCtx

/**
 * 全局取色。
 *
 * 这里以前是一套可持久化的主题存储：主色、强调色、背景色、底栏色全都存在
 * SharedPreferences 里，用户在设置页改一个色就会把某一页变成「黑字黑底」。
 * 现在颜色只有一份来源：主题属性 dsColorXxx。
 *
 *   values/ + values-night/ 决定浅色还是暗色（系统按 uiMode 自动挑）；
 *   Palette 的 ThemeOverlay 决定采用哪一套配色方案。
 *
 * 代码里没有任何可写的颜色状态，所以「代码取色」和「资源取色」不可能再打架。
 */
@Suppress("unused")
object ThemeStore {

    fun init(context: Context) = Unit

    /**
     * 读主题属性。属性没定义时退回语义色令牌 —— 正常情况走不到，
     * 但 Dialog / Popup 这类窗口如果用了裸 Context 就会缺属性，不能直接崩。
     */
    @ColorInt
    private fun color(context: Context, @AttrRes attr: Int, @ColorInt fallback: Int): Int =
        ThemeUtils.resolveColor(context, attr, fallback)

    @ColorInt
    fun primaryColor(context: Context = appCtx): Int =
        color(context, R.attr.dsColorSurfacePage, context.getCompatColor(R.color.surface_page))

    @ColorInt
    fun primaryColorDark(context: Context = appCtx): Int =
        color(context, R.attr.dsColorSurfaceGrouped, context.getCompatColor(R.color.surface_grouped))

    @ColorInt
    fun accentColor(context: Context = appCtx): Int =
        color(context, R.attr.dsColorAccent, context.getCompatColor(R.color.accent_system))

    @ColorInt
    fun backgroundColor(context: Context = appCtx): Int =
        color(context, R.attr.dsColorSurfacePage, context.getCompatColor(R.color.surface_page))

    @ColorInt
    fun bottomBackground(context: Context = appCtx): Int =
        color(context, R.attr.dsColorSurfaceGrouped, context.getCompatColor(R.color.surface_grouped))

    @ColorInt
    fun statusBarColor(context: Context, transparent: Boolean): Int = backgroundColor(context)

    @ColorInt
    fun navigationBarColor(context: Context): Int = backgroundColor(context)

    @ColorInt
    fun textColorPrimary(context: Context = appCtx): Int =
        color(context, R.attr.dsColorTextPrimary, context.getCompatColor(R.color.text_primary))

    @ColorInt
    fun textColorSecondary(context: Context = appCtx): Int =
        color(context, R.attr.dsColorTextSecondary, context.getCompatColor(R.color.text_secondary))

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
