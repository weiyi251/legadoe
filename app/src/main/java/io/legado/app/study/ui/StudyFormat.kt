package io.legado.app.study.ui

import android.content.Context
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import io.legado.app.R
import io.legado.app.study.help.StudyDict
import java.util.Locale

/**
 * 词卡与详情页共用的展示格式化，避免两处各写一份导致文案/格式漂移。
 */
object StudyFormat {

    /** 词频排名压缩显示；单位与除数随语言资源变化（英文 k / 中文 万） */
    fun freq(context: Context, frq: Int): String {
        if (frq <= 0) return "—"
        if (frq < 10_000) return frq.toString()
        val divisor = context.resources.getInteger(R.integer.study_freq_unit_divisor)
        if (frq < 100_000) {
            val value = String.format(Locale.getDefault(), "%.1f", frq.toFloat() / divisor)
            return context.getString(R.string.study_freq_unit, value)
        }
        return context.getString(R.string.study_freq_unit_plus, (frq / divisor).toString())
    }

    /** 每条释义单独一行：斜体灰色词性 + 完整中文释义 */
    fun senses(
        context: Context,
        senses: List<StudyDict.Sense>,
        secondary: Int,
        primary: Int,
    ): CharSequence {
        if (senses.isEmpty()) return context.getString(R.string.study_empty)
        val fallbackPos = context.getString(R.string.study_pos_default)
        val sb = SpannableStringBuilder()
        senses.forEachIndexed { index, sense ->
            if (index > 0) sb.append('\n')
            val pos = sense.pos.ifEmpty { fallbackPos }
            val posStart = sb.length
            sb.append(pos).append("  ")
            sb.setSpan(
                StyleSpan(Typeface.ITALIC),
                posStart, posStart + pos.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            sb.setSpan(
                ForegroundColorSpan(secondary),
                posStart, posStart + pos.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            val textStart = sb.length
            sb.append(sense.text.ifEmpty { sense.zh.joinToString("，") })
            sb.setSpan(
                ForegroundColorSpan(primary),
                textStart, sb.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        return sb
    }
}
