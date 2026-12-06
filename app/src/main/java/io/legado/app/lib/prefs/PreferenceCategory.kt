package io.legado.app.lib.prefs

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import io.legado.app.lib.theme.ThemeUtils
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceViewHolder
import io.legado.app.R
import io.legado.app.lib.theme.accentColor

/**
 * 设置页小节标题。
 *
 * 原来标题用 accentColor，一屏十几个小节就是一片粉/橙色噪音，违反
 * HIG color「别把同一个颜色用在不同含义上」—— accent 在这套界面里只代表可点与主操作。
 * 现在固定用三级文字色，分组靠留白与字号表达。
 */
class PreferenceCategory(context: Context, attrs: AttributeSet) :
    PreferenceCategory(context, attrs) {

    init {
        isPersistent = true
        layoutResource = R.layout.view_preference_category
    }

    override fun onBindViewHolder(holder: PreferenceViewHolder) {
        super.onBindViewHolder(holder)
        val view = holder.findViewById(R.id.preference_title)
        if (view is TextView) {
            view.text = title
            if (view.isInEditMode) return
            // 走主题属性而不是固定令牌：配色方案换掉时这里也要跟着变
            view.setTextColor(
                ThemeUtils.resolveColor(
                    context, R.attr.dsColorTextTertiary,
                    ContextCompat.getColor(context, R.color.text_tertiary)
                )
            )
            view.isVisible = !title.isNullOrEmpty()

            val da = holder.findViewById(R.id.preference_divider_above)
            if (da is View) da.isVisible = holder.isDividerAllowedAbove
            val db = holder.findViewById(R.id.preference_divider_below)
            if (db is View) db.isVisible = holder.isDividerAllowedBelow
        }
    }

}
