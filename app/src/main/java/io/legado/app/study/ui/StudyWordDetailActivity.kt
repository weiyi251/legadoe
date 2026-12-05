package io.legado.app.study.ui

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import io.legado.app.R
import io.legado.app.base.BaseActivity
import io.legado.app.constant.AppConst
import io.legado.app.data.appDb
import io.legado.app.databinding.ActivityStudyWordDetailBinding
import io.legado.app.help.TTS
import io.legado.app.study.data.StudyWord
import io.legado.app.study.help.StudyContextStore
import io.legado.app.study.help.StudyDict
import io.legado.app.study.help.StudyEngine
import io.legado.app.study.help.StudyExamples
import io.legado.app.study.help.StudyScheduler
import io.legado.app.study.help.StudyStats
import io.legado.app.utils.dpToPx
import io.legado.app.utils.toastOnUi
import io.legado.app.utils.viewbindingdelegate.viewBinding
import kotlinx.coroutines.launch
import java.util.Date

/**
 * 单词详情：完整释义、词频/词库标签、其它译法、情景例句、学习记录。
 *
 * 从阅读页词卡里点单词进入，入口只带单词本身，其余信息都从词典与本地记录现取。
 */
class StudyWordDetailActivity :
    BaseActivity<ActivityStudyWordDetailBinding>() {

    override val binding by viewBinding(ActivityStudyWordDetailBinding::inflate)

    private var tts: TTS? = null
    private var word: String = ""
    private var info: StudyEngine.WordInfo? = null

    private val bookName: String get() = intent.getStringExtra("bookName").orEmpty()

    override fun onActivityCreated(savedInstanceState: Bundle?) {
        word = intent.getStringExtra("word").orEmpty().lowercase()
        if (word.isEmpty()) {
            finish()
            return
        }
        binding.titleBar.title = getString(R.string.study_word_detail)
        // 标签间距统一 8dp：同一个 4pt 网格，跨页面看起来是同一套排版
        val gap = resources.getDimensionPixelSize(R.dimen.space_8)
        binding.flexTags.horizontalGap = gap
        binding.flexTags.verticalGap = gap
        binding.flexForms.horizontalGap = gap
        binding.flexForms.verticalGap = gap
        binding.flexAlts.horizontalGap = gap
        binding.flexAlts.verticalGap = gap
        binding.tvSpeak.setOnClickListener { speak() }
        // 卡片里点单词进这里，这里点单词也能再朗读一遍
        binding.tvWord.setOnClickListener { speak() }
        binding.btnPrimary.setOnClickListener { toggleNotebook() }
        binding.btnSecondary.setOnClickListener { markMastered() }
        bindWord()
        refreshState()
    }

    private fun speak() {
        if (word.isEmpty()) return
        if (tts == null) tts = TTS()
        tts?.speak(word)
    }

    private fun bindWord() {
        binding.tvWord.text = word
        val entry = StudyDict.entry(word)
        binding.tvPhonetic.text =
            entry?.phonetic?.takeIf { it.isNotEmpty() }?.let { "/$it/" }.orEmpty()
        binding.tvTranslation.text = buildSenses(entry?.senses.orEmpty())
        renderTags(entry)
        renderAlternatives()
        renderContexts()
    }

    /** 每条释义单独一行：斜体灰色词性 + 完整中文释义 */
    private fun buildSenses(senses: List<StudyDict.Sense>): CharSequence {
        if (senses.isEmpty()) return getString(R.string.study_empty)
        val secondary = ContextCompat.getColor(this, R.color.text_tertiary)
        val primary = ContextCompat.getColor(this, R.color.text_primary)
        val sb = SpannableStringBuilder()
        senses.forEachIndexed { index, sense ->
            if (index > 0) sb.append('\n')
            val pos = sense.pos.ifEmpty { "释义" }
            val posStart = sb.length
            sb.append(pos).append("  ")
            sb.setSpan(
                StyleSpan(Typeface.ITALIC), posStart, posStart + pos.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            sb.setSpan(
                ForegroundColorSpan(secondary), posStart, posStart + pos.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            val textStart = sb.length
            sb.append(sense.text.ifEmpty { sense.zh.joinToString("，") })
            sb.setSpan(
                ForegroundColorSpan(primary), textStart, sb.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        return sb
    }

    /** 词频 + 词库标签 + 掌握状态 */
    private fun renderTags(entry: StudyDict.Entry?) {
        val flex = binding.flexTags
        flex.removeAllViews()
        val frq = StudyDict.frequency(word)
        if (frq > 0) {
            val high = StudyDict.isHighFreq(frq)
            addChip(
                flex,
                getString(
                    if (high) R.string.study_freq_high else R.string.study_freq,
                    formatFrq(frq)
                ),
                R.drawable.bg_study_chip_high,
                R.color.accent_system
            )
        }
        entry?.tag?.forEach { tag ->
            addChip(
                flex,
                StudyDict.tagLabel(tag),
                R.drawable.bg_study_chip_new,
                R.color.text_secondary
            )
        }
    }

    /** 统一胶囊：字号、内边距、圆角都取自设计令牌，各处以一样的大小出现 */
    private fun addChip(flex: StudyTagLayout, text: String, background: Int, colorRes: Int) {
        val tv = TextView(this).apply {
            this.text = text
            textSize = 12f
            setPadding(10.dpToPx(), 5.dpToPx(), 10.dpToPx(), 5.dpToPx())
            setTextColor(ContextCompat.getColor(context, colorRes))
            setBackgroundResource(background)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        flex.addView(tv)
    }

    /** 排名压缩显示 */
    private fun formatFrq(frq: Int): String = when {
        frq < 10_000 -> frq.toString()
        frq < 100_000 -> String.format("%.1f万", frq / 10_000f)
        else -> (frq / 10_000).toString() + "万+"
    }

    private fun renderAlternatives() {
        val current = StudyEngine.infoFor(word)
        info = current
        val words = current?.candidates?.map { it.word }.orEmpty()
        if (words.size <= 1) {
            // 整张卡片一起收掉，否则会留下一块空白分组
            binding.llAlts.visibility = View.GONE
            return
        }
        binding.llAlts.visibility = View.VISIBLE
        binding.tvAltLabel.visibility = View.VISIBLE
        binding.flexAlts.visibility = View.VISIBLE
        binding.flexAlts.removeAllViews()
        words.forEach { candidate ->
            val selected = candidate == current?.current
            val tv = TextView(this).apply {
                text = candidate
                textSize = 13f
                setPadding(14.dpToPx(), 6.dpToPx(), 14.dpToPx(), 6.dpToPx())
                setTextColor(
                    ContextCompat.getColor(
                        this@StudyWordDetailActivity,
                        if (selected) R.color.accent_system else R.color.text_secondary
                    )
                )
                setBackgroundResource(R.drawable.bg_study_alt_new)
                isSelected = selected
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
                setOnClickListener {
                    val zh = info?.zh ?: return@setOnClickListener
                    StudyEngine.chooseAlternative(zh, candidate)
                    bindWord()
                }
            }
            binding.flexAlts.addView(tv)
        }
    }

    /**
     * 用法例句：来自 Tatoeba 的规范英文句 + 中文翻译，句中该词标红。
     * 另附词形变化，方便看清这个动词/名词的变形。
     */
    private fun renderContexts() {
        val entry = StudyExamples.entry(word)
        val examples = entry?.examples.orEmpty()
        val forms = entry?.forms.orEmpty()
        binding.llContexts.removeAllViews()
        binding.tvContextEmpty.visibility = if (examples.isEmpty()) View.VISIBLE else View.GONE
        val highlight = ContextCompat.getColor(this, R.color.accent_system)
        val secondary = ContextCompat.getColor(this, R.color.text_secondary)
        val primary = ContextCompat.getColor(this, R.color.text_primary)

        // 词形变化放在例句上方，一眼看到变形；没有词形时整张卡片不显示
        binding.llForms.visibility = if (forms.isEmpty()) View.GONE else View.VISIBLE
        binding.flexForms.removeAllViews()
        forms.forEach { form ->
            addChip(
                binding.flexForms,
                form,
                R.drawable.bg_study_chip_new,
                R.color.text_secondary
            )
        }

        examples.forEach { item ->
            binding.llContexts.addView(sentenceView(item.en, primary, highlight, withMark = true))
            if (item.zh.isNotEmpty()) {
                binding.llContexts.addView(TextView(this).apply {
                    text = item.zh
                    textSize = 13f
                    setTextColor(secondary)
                    setLineSpacing(4.dpToPx().toFloat(), 1f)
                    setPadding(0, 0, 0, 14.dpToPx())
                })
            }
        }
    }

    /** 一句例句，句中的这个词标红加下划线 */
    private fun sentenceView(
        sentence: String,
        primary: Int,
        highlight: Int,
        withMark: Boolean,
    ): TextView {
        val sb = SpannableStringBuilder(sentence)
        if (withMark && word.isNotEmpty()) {
            var index = sb.indexOf(word, 0, ignoreCase = true)
            while (index >= 0) {
                sb.setSpan(
                    ForegroundColorSpan(highlight), index, index + word.length,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
                sb.setSpan(
                    UnderlineSpan(), index, index + word.length,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
                index = sb.indexOf(word, index + word.length, ignoreCase = true)
            }
        }
        return TextView(this).apply {
            text = sb
            textSize = 14f
            setTextColor(primary)
            setLineSpacing(5.dpToPx().toFloat(), 1f)
            setPadding(0, 0, 0, 8.dpToPx())
        }
    }

    private fun refreshState() {
        lifecycleScope.launch {
            val saved = appDb.studyWordDao.getWord(word)
            val mastered = saved?.state == StudyWord.STATE_MASTERED
            val stateText = when {
                saved == null -> getString(R.string.study_stat_none)
                mastered -> getString(R.string.study_mastered)
                else -> StudyScheduler.stageLabel(saved.reviewStage)
            }
            val nextText = when {
                saved == null || saved.nextReviewTime <= 0L -> getString(R.string.study_stat_never)
                else -> {
                    // 相对时间更符合「我什么时候还要看它」这个问题
                    val relative = StudyScheduler.nextReviewLabel(saved.nextReviewTime)
                    if (relative.isEmpty()) {
                        AppConst.dateFormat.format(Date(saved.nextReviewTime))
                    } else {
                        relative
                    }
                }
            }
            val sb = SpannableStringBuilder()
            sb.append(getString(R.string.study_stat_state, stateText)).append('\n')
            if (saved != null) {
                sb.append(getString(R.string.study_stat_hits, saved.hitCount)).append('\n')
                sb.append(
                    getString(
                        R.string.study_stat_add,
                        AppConst.dateFormat.format(Date(saved.addTime))
                    )
                ).append('\n')
                sb.append(getString(R.string.study_stat_next, nextText))
            }
            binding.tvStats.text = sb
            binding.btnPrimary.text = if (saved == null || mastered) {
                getString(R.string.study_add_to_word_book)
            } else {
                getString(R.string.study_remove_word)
            }
            // 次按钮写「点下去会变成什么」：未掌握时提示可以标记为已掌握，
            // 已掌握时提供撤销，不再用「✓ 已掌握」这种状态文案当按钮
            binding.btnSecondary.text = if (mastered) {
                getString(R.string.study_unmastered)
            } else {
                getString(R.string.study_mark_mastered)
            }
            binding.btnSecondary.setBackgroundResource(
                if (mastered) R.drawable.bg_study_button_mastered
                else R.drawable.bg_study_button_secondary
            )
            binding.btnSecondary.setTextColor(
                ContextCompat.getColor(
                    this@StudyWordDetailActivity,
                    if (mastered) R.color.text_on_accent else R.color.text_primary
                )
            )
        }
    }

    private fun toggleNotebook() {
        lifecycleScope.launch {
            val saved = appDb.studyWordDao.getWord(word)
            when {
                saved == null -> {
                    val entity = StudyDict.toStudyWord(word, bookName)
                    if (entity == null) {
                        toastOnUi(R.string.study_empty)
                        return@launch
                    }
                    StudyScheduler.addWord(entity)
                    StudyStats.addWord()
                    toastOnUi(R.string.study_added)
                }

                saved.state == StudyWord.STATE_MASTERED -> {
                    StudyScheduler.markLearning(word)
                    toastOnUi(R.string.study_added)
                }

                else -> appDb.studyWordDao.delete(word)
            }
            StudyEngine.refreshWordBook()
            refreshState()
        }
    }

    private fun markMastered() {
        lifecycleScope.launch {
            val saved = appDb.studyWordDao.getWord(word)
            when {
                saved == null -> {
                    val entity = StudyDict.toStudyWord(word, bookName)
                    if (entity == null) {
                        toastOnUi(R.string.study_empty)
                        return@launch
                    }
                    appDb.studyWordDao.upsert(
                        entity.copy(
                            state = StudyWord.STATE_MASTERED,
                            nextReviewTime = 0L,
                        )
                    )
                    toastOnUi(R.string.study_marked_mastered)
                }

                saved.state == StudyWord.STATE_MASTERED -> {
                    appDb.studyWordDao.delete(word)
                    toastOnUi(R.string.study_mastered_canceled)
                }

                else -> {
                    StudyScheduler.markMastered(word)
                    toastOnUi(R.string.study_marked_mastered)
                }
            }
            StudyEngine.refreshWordBook()
            refreshState()
        }
    }

    override fun onDestroy() {
        tts?.clearTts()
        tts = null
        super.onDestroy()
    }

    companion object {
        fun start(context: Context, word: String, bookName: String = "") {
            context.startActivity(Intent(context, StudyWordDetailActivity::class.java).apply {
                putExtra("word", word)
                putExtra("bookName", bookName)
            })
        }
    }
}
