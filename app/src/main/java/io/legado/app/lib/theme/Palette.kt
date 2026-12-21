package io.legado.app.lib.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.ContextThemeWrapper
import androidx.annotation.StyleRes
import io.legado.app.R
import io.legado.app.constant.PreferKey
import io.legado.app.utils.getPrefString
import io.legado.app.utils.putPrefString
import splitties.init.appCtx

/**
 * 配色方案。
 *
 * 之前颜色只能整套搬（浅色一套 / 暗色一套），想换个色调就得改代码重新打包。
 * 现在每一套方案都是一个 ThemeOverlay，只覆盖 12 个 dsColorXxx 主题属性；
 * 布局与 drawable 引用的是属性而不是具体色值，所以切换时不需要重建资源，
 * 也不需要重启进程 —— 重建一次窗口就够了。
 *
 * 强调色、文本对比度由每套 overlay 自己保证，代码里不再有第二套取色逻辑。
 */
object Palette {

    /** 顺序即设置页里的顺序 */
    enum class Scheme(
        val key: String,
        @StyleRes val overlay: Int,
    ) {
        Graphite("graphite", R.style.ThemeOverlay_Palette_Graphite),
        Sea("sea", R.style.ThemeOverlay_Palette_Sea),
        Moss("moss", R.style.ThemeOverlay_Palette_Moss),
        Clay("clay", R.style.ThemeOverlay_Palette_Clay),
        Classic("classic", R.style.ThemeOverlay_Palette_Classic),
    }

    private val schemes get() = Scheme.entries

    /** 当前方案。落盘的是一个字符串 key，读不到就退回默认的 graphite。 */
    var current: Scheme
        get() {
            val key = appCtx.getPrefString(PreferKey.paletteScheme)
            return schemes.firstOrNull { it.key == key } ?: Scheme.Graphite
        }
        set(value) = appCtx.putPrefString(PreferKey.paletteScheme, value.key)

    fun indexOf(scheme: Scheme): Int = schemes.indexOf(scheme)

    fun at(index: Int): Scheme = schemes.getOrElse(index) { Scheme.Graphite }

    /**
     * 在 Activity 真正 attach 之前套上 overlay。
     *
     * 必须在 setTheme() 之后、super.onCreate() 之前调用：那时窗口还没建，
     * 主题属性会被所有后续 inflate 的视图读到，不会出现「先按默认色画一帧再变色」。
     */
    fun apply(activity: Activity) {
        val scheme = current
        if (scheme == Scheme.Graphite) return // 默认值已写在 Base.AppTheme 里
        activity.theme.applyStyle(scheme.overlay, true)
    }

    /** 给 Dialog / PopupMenu 这类不在 Activity 上的窗口用 */
    fun wrap(context: Context): Context {
        val scheme = current
        if (scheme == Scheme.Graphite) return context
        return ContextThemeWrapper(context, context.theme).also {
            it.theme.applyStyle(scheme.overlay, true)
        }
    }

    /** 从任意 Context 找到 Theme 再套一次，供自绘控件与 Dialog 使用 */
    fun applyTo(context: Context) {
        val scheme = current
        if (scheme == Scheme.Graphite) return
        var ctx: Context? = context
        while (ctx is ContextWrapper) {
            if (ctx is Activity) {
                ctx.theme.applyStyle(scheme.overlay, true)
                return
            }
            ctx = ctx.baseContext
        }
    }
}
