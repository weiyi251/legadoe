package io.legado.app.lib.theme

import io.legado.app.R
import io.legado.app.help.LifecycleHelp

/**
 * 切换配色方案后要让界面真正换过来。
 *
 * 方案是 ThemeOverlay：它只影响「下一次取主题属性」的结果，
 * 已经 inflate 的视图不会自己变色。所以这里统一做一件事 ——
 * 重建所有 Activity。用 LifecycleHelp 而不是 finish/start，
 * 是因为栈里可能有阅读页，重建后要回到原来的位置。
 *
 * 这是「偶发但会被看见」的操作（用户主动改设置），
 * 用一次短动画遮住重建的空档，比让屏幕闪一下白更自然。
 */
object PaletteSwitch {

    fun apply(context: android.content.Context, scheme: Palette.Scheme) {
        if (Palette.current == scheme) return
        Palette.current = scheme
        LifecycleHelp.recreateActivities()
    }
}
