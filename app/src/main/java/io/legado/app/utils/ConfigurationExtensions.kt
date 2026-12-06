@file:Suppress("unused")

package io.legado.app.utils

import android.content.res.Configuration
import android.content.res.Resources

val sysConfiguration: Configuration = Resources.getSystem().configuration

val Configuration.isNightMode: Boolean
    get() {
        val mode = uiMode and Configuration.UI_MODE_NIGHT_MASK
        return mode == Configuration.UI_MODE_NIGHT_YES
    }
/** 资源侧当前是否暗色：与资源系统挑 values-night 用的是同一个判断 */
val Resources.isNightMode: Boolean
    get() = configuration.isNightMode
