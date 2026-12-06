@file:Suppress("unused")

package io.legado.app.lib.theme

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.GradientDrawable
import androidx.annotation.ColorInt
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import io.legado.app.R
import io.legado.app.help.config.AppConfig
import io.legado.app.utils.ColorUtils
import io.legado.app.utils.dpToPx
import io.legado.app.utils.getCompatColor

/**
 * 文本色与控件色。
 *
 * 全部走语义令牌，深浅两套由 values / values-night 提供，
 * 不再用「主色是不是浅色」反推当前是日间还是夜间 ——
 * 那个判断在 primary 变成白色之后会把日间算成夜间，于是黑字配黑底。
 */
@ColorInt
fun Context.getPrimaryTextColor(@Suppress("UNUSED_PARAMETER") dark: Boolean): Int =
    ThemeUtils.resolveColor(this, R.attr.dsColorTextPrimary, getCompatColor(R.color.text_primary))

@ColorInt
fun Context.getSecondaryTextColor(@Suppress("UNUSED_PARAMETER") dark: Boolean): Int =
    ThemeUtils.resolveColor(this, R.attr.dsColorTextSecondary, getCompatColor(R.color.text_secondary))

@ColorInt
fun Context.getPrimaryDisabledTextColor(@Suppress("UNUSED_PARAMETER") dark: Boolean): Int =
    ThemeUtils.resolveColor(this, R.attr.dsColorTextTertiary, getCompatColor(R.color.text_tertiary))

@ColorInt
fun Context.getSecondaryDisabledTextColor(@Suppress("UNUSED_PARAMETER") dark: Boolean): Int =
    ThemeUtils.resolveColor(this, R.attr.dsColorTextTertiary, getCompatColor(R.color.text_tertiary))

val Context.primaryColor: Int
    get() = ThemeStore.primaryColor(this)

val Context.primaryColorDark: Int
    get() = ThemeStore.primaryColorDark(this)

val Context.accentColor: Int
    get() = ThemeStore.accentColor(this)

val Context.backgroundColor: Int
    get() = ThemeStore.backgroundColor(this)

val Context.bottomBackground: Int
    get() = ThemeStore.bottomBackground(this)

val Context.primaryTextColor: Int
    get() = getPrimaryTextColor(isDarkTheme)

@ColorInt
fun Context.getToolbarTextColor(transparentBar: Boolean): Int {
    val barColor = toolbarBackgroundColor(transparentBar, primaryColor, backgroundColor)
    return getPrimaryTextColor(ColorUtils.isColorLight(barColor))
}

@ColorInt
internal fun toolbarBackgroundColor(
    transparentBar: Boolean,
    @ColorInt primaryColor: Int,
    @ColorInt backgroundColor: Int
): Int = if (transparentBar) backgroundColor else primaryColor

val Context.transparentNavBar: Boolean
    get() = ThemeStore.transparentNavBar(this)

val Context.secondaryTextColor: Int
    get() = getSecondaryTextColor(isDarkTheme)

val Context.primaryDisabledTextColor: Int
    get() = getPrimaryDisabledTextColor(isDarkTheme)

val Context.secondaryDisabledTextColor: Int
    get() = getSecondaryDisabledTextColor(isDarkTheme)

val Fragment.primaryColor: Int
    get() = ThemeStore.primaryColor(requireContext())

val Fragment.primaryColorDark: Int
    get() = ThemeStore.primaryColorDark(requireContext())

val Fragment.accentColor: Int
    get() = ThemeStore.accentColor(requireContext())

val Fragment.backgroundColor: Int
    get() = ThemeStore.backgroundColor(requireContext())

val Fragment.bottomBackground: Int
    get() = ThemeStore.bottomBackground(requireContext())

val Fragment.primaryTextColor: Int
    get() = requireContext().getPrimaryTextColor(isDarkTheme)

val Fragment.secondaryTextColor: Int
    get() = requireContext().getSecondaryTextColor(isDarkTheme)

val Fragment.primaryDisabledTextColor: Int
    get() = requireContext().getPrimaryDisabledTextColor(isDarkTheme)

val Fragment.secondaryDisabledTextColor: Int
    get() = requireContext().getSecondaryDisabledTextColor(isDarkTheme)

val Context.buttonDisabledColor: Int
    get() = ThemeUtils.resolveColor(this, R.attr.dsColorTextTertiary, getCompatColor(R.color.text_tertiary))

/**
 * 当前是否暗色。
 *
 * 以配置里的 uiMode 为准：资源系统就是按它挑选 values-night 的，
 * 颜色和这个布尔值因此永远一致。以前用「主色亮度」反推，主色一改就全反了。
 */
val Context.isDarkTheme: Boolean
    @SuppressLint("DiscouragedApi")
    get() = (resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES

val Fragment.isDarkTheme: Boolean
    get() = requireContext().isDarkTheme

val Context.elevation: Float
    @SuppressLint("PrivateResource")
    get() {
        return if (AppConfig.elevation < 0) {
            ThemeUtils.resolveFloat(
                this,
                android.R.attr.elevation,
                resources.getDimension(com.google.android.material.R.dimen.design_appbar_elevation)
            )
        } else {
            AppConfig.elevation.toFloat().dpToPx()
        }
    }

val Context.filletBackground: GradientDrawable
    get() {
        val background = GradientDrawable()
        background.cornerRadius = 3f.dpToPx()
        background.setColor(backgroundColor)
        return background
    }

val Context.popupBackground: GradientDrawable
    get() {
        val background = GradientDrawable()
        background.cornerRadius = 12f.dpToPx()
        background.setColor(bottomBackground)
        return background
    }
