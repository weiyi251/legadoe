package io.legado.app.study.ui

import android.graphics.Typeface
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import io.legado.app.R
import io.legado.app.base.BaseDialogFragment
import io.legado.app.data.appDb
import io.legado.app.databinding.DialogStudyWordBinding
import io.legado.app.help.TTS
import io.legado.app.help.config.AppConfig
import io.legado.app.lib.theme.pressFeedback
import io.legado.app.model.ReadBook
import io.legado.app.ui.book.read.ReadBookActivity
import io.legado.app.study.data.StudyWord
import io.legado.app.study.help.StudyDict
import io.legado.app.study.help.StudyEngine
import io.legado.app.study.help.StudyScheduler
import io.legado.app.study.help.StudyStats
import io.legado.app.utils.dpToPx
import io.legado.app.utils.setLayout
import io.legado.app.utils.toastOnUi
import io.legado.app.utils.viewbindingdelegate.viewBinding
import kotlinx.coroutines.launch

/**
 * 英文词条卡：音标、完整词性释义、词典来源、朗读、其它译法、加入生词本 / 标记掌握。
 */
class StudyWordDialog() : BaseDialogFragment(R.layout.dialog_study_word) {

    constructor(
        word: String,
        bookName: String = "",
        bookAuthor: String = "",
        originalZh: String = "",
        /** 复习模式：主按钮改成「记住了」，点一下推进复习阶段并自动关卡片 */
        reviewing: Boolean = false,
    ) : this() {
        arguments = Bundle().apply {
            putString("word", word)
            putString("bookName", bookName)
            putString("bookAuthor", bookAuthor)
            putString("originalZh", originalZh)
            putBoolean("reviewing", reviewing)
        }
    }

    private val reviewing: Boolean get() = arguments?.getBoolean("reviewing") == true
    /** 复习模式下点完「记住了」要做的事，由生词本传入推进到下一张卡 */
    var onReviewed: (() -> Unit)? = null

    private val binding by viewBinding(DialogStudyWordBinding::bind)
    private var tts: TTS? = null

    private var currentWord: String = ""
    private var currentInfo: StudyEngine.WordInfo? = null
    /** 当前卡片对应的中文原词，切换译法时锁住它 */
    private var currentZh: String? = null

    private val bookName: String get() = arguments?.getString("bookName").orEmpty()
    /** 正文里被替换掉的原始汉字，切换译法时锁死它 */
    private val originalZh: String get() = arguments?.getString("originalZh").orEmpty()
    private val bookAuthor: String get() = arguments?.getString("bookAuthor").orEmpty()

    override fun onStart() {
        super.onStart()
        // 高度仍然 wrap_content：卡片的唯一无界部分是释义区，它自己在 92dp 处
        // 内部滚动，所以整卡高度天然有上界，不会因为写着「最多 42%」就占满 42%。
        setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        val bottom = AppConfig.studyCardPosition == "bottom"
        // 先锁住阅读页顶部那条状态栏留白（遮罩），再隐藏状态栏图标：
        // 留白高度不变、正文一行都不动，卡片直接盖在这条留白上方
        // 新旧卡片并存时用计数保护，状态栏不会提前恢复
        var bandHeight = 0
        if (!bottom) {
            // 只有顶部卡片才需要占据状态栏那块区域
            studyStatusBarLocked = true
            bandHeight = (activity as? ReadBookActivity)?.lockStudyStatusBarBand() ?: 0
        }
        // 位置决定圆角：从底部起只圆上两角，从顶部起只圆下两角，贴边那侧保持平齐
        view?.setBackgroundResource(
            if (bottom) R.drawable.bg_study_sheet else R.drawable.bg_study_sheet_top
        )
        dialog?.window?.let { window ->
            // 左右满宽，可在设置里选择从顶部或底部弹出；不遮罩正文、不抢焦点
            val lp = window.attributes
            lp.gravity = if (bottom) android.view.Gravity.BOTTOM else android.view.Gravity.TOP
            lp.x = 0
            // 顶部弹出时从屏幕最顶端开始，正好盖住状态栏那条留白
            lp.y = 0
            lp.width = ViewGroup.LayoutParams.MATCH_PARENT
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT
            lp.flags = lp.flags or
                    android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                    // 让窗口坐标以整块屏幕为基准，不再被状态栏区域往下推
                    android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
            lp.flags = lp.flags and android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND.inv()
            window.attributes = lp
            window.setDimAmount(0f)
            window.setBackgroundDrawable(
                android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT)
            )
            window.decorView.setPadding(0, 0, 0, 0)
            window.decorView.setFitsSystemWindows(false)
            androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
            window.setWindowAnimations(
                if (bottom) R.style.StudyCardBottomAnim else R.style.StudyCardAnim
            )
        }
        // 顶部弹出时卡片一直顶到屏幕最上沿，自己盖住那条状态栏留白（遮罩）。
        // 状态栏图标已经隐藏，这块区域是空的，只留一半高度做呼吸感，
        // 内容就不会离屏幕顶端太远
        view?.let { root ->
            val extra = if (!bottom) {
                val band = if (bandHeight > 0) bandHeight else statusBarHeight()
                // 只留一小段呼吸空间，余下的留白一并让给正文
                (band / 4).coerceIn(4.dpToPx(), 10.dpToPx())
            } else {
                0
            }
            root.setPaddingRelative(
                root.paddingStart,
                baseTopPadding + extra,
                root.paddingEnd,
                root.paddingBottom
            )
        }
    }

    private fun statusBarHeight(): Int {
        val id = resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id) else 0
    }

    override fun onFragmentCreated(view: View, savedInstanceState: Bundle?) {
        if (baseTopPadding < 0) baseTopPadding = view.paddingTop
        currentWord = arguments?.getString("word").orEmpty().lowercase()
        if (currentWord.isEmpty()) {
            dismiss()
            return
        }
        // 标签间距统一 8dp，与详情页一致
        val gap = resources.getDimensionPixelSize(R.dimen.space_6)
        binding.flexAlts.horizontalGap = gap
        binding.flexAlts.verticalGap = gap
        binding.tvSpeak.setOnClickListener { speak(currentWord) }
        // 点单词本身进详情页：先关卡片恢复正文，再跳过去
        binding.tvWord.setOnClickListener { openDetail() }
        binding.tvDetail.setOnClickListener { openDetail() }
        binding.tvClose.setOnClickListener { dismiss() }
        // 词卡样式只定尺寸与字色，底色在这里给：主按钮实心、次按钮浅填充
        binding.btnPrimary.setBackgroundResource(R.drawable.bg_study_button_primary)
        binding.btnSecondary.setBackgroundResource(R.drawable.bg_study_button_secondary)
        // 按下时整张按钮缩到 0.97：这是「听到了」的即时回应，
        // 120ms 起步、200ms 回弹。词卡是偶发动作，值得给这一下。
        binding.btnPrimary.pressFeedback()
        binding.btnSecondary.pressFeedback()
        binding.tvSpeak.pressFeedback(0.94f)
        binding.tvClose.pressFeedback(0.94f)
        if (reviewing) {
            // 复习模式只有两个动作：记住了 / 还没记住
            binding.btnPrimary.setOnClickListener { reviewKnown() }
            binding.btnSecondary.setOnClickListener { reviewUnknown() }
        } else {
            binding.btnPrimary.setOnClickListener { toggleNotebook() }
            binding.btnSecondary.setOnClickListener { markMastered() }
        }
        bindWord(currentWord)
    }

    /** 打开单词详情页：先收起卡片，正文里的英文会立刻还原 */
    private fun openDetail() {
        val ctx = context ?: return
        val word = currentWord
        val name = bookName
        dismiss()
        StudyWordDetailActivity.start(ctx, word, name)
    }

    private fun speak(word: String) {
        if (word.isEmpty()) return
        if (tts == null) tts = TTS()
        tts?.speak(word)
    }

    /** 渲染词卡内容，显示全部词性释义、词典来源与其它译法 */
    private fun bindWord(word: String) {
        currentWord = word
        val entry = StudyDict.entry(word)
        binding.tvWord.text = word
        binding.tvPhonetic.text = entry?.phonetic?.takeIf { it.isNotEmpty() }?.let { "/$it/" }.orEmpty()
        binding.tvSource.text = getString(R.string.study_dict_source, StudyDict.dictionaryLabel())
        binding.tvTranslation.text = buildSenses(entry?.senses.orEmpty())
        renderFrequency()
        renderAlternatives()
        refreshState()
    }

    /** 每一条释义单独一行：斜体灰色词性 + 完整中文释义 */
    private fun buildSenses(senses: List<StudyDict.Sense>): CharSequence {
        if (senses.isEmpty()) return getString(R.string.study_empty)
        val secondary = ContextCompat.getColor(requireContext(), R.color.secondaryText)
        val primary = ContextCompat.getColor(requireContext(), R.color.primaryText)
        val sb = SpannableStringBuilder()
        senses.forEachIndexed { index, sense ->
            if (index > 0) sb.append('\n')
            val pos = sense.pos.ifEmpty { "释义" }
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

    /** 词频标签：ECDICT 的排名，数字越小越常用；同时标出是否属于所选词典的高频词 */
    private fun renderFrequency() {
        val frq = StudyDict.frequency(currentWord)
        if (frq <= 0) {
            binding.tvFreq.text = getString(R.string.study_freq, "—")
            binding.tvFreq.setBackgroundResource(R.drawable.bg_study_chip)
            binding.tvFreq.setTextColor(
                ContextCompat.getColor(requireContext(), R.color.secondaryText)
            )
            binding.tvFreq.visibility = View.VISIBLE
            return
        }
        val high = StudyDict.isHighFreq(frq)
        binding.tvFreq.text = getString(
            if (high) R.string.study_freq_high else R.string.study_freq,
            formatFrq(frq)
        )
        binding.tvFreq.setBackgroundResource(
            if (high) R.drawable.bg_study_chip_high else R.drawable.bg_study_chip
        )
        binding.tvFreq.setTextColor(
            ContextCompat.getColor(
                requireContext(),
                if (high) R.color.highlight else R.color.secondaryText
            )
        )
        binding.tvFreq.visibility = View.VISIBLE
    }

    /** 排名压缩显示，避免过长的数字挤占词头 */
    private fun formatFrq(frq: Int): String = when {
        frq < 10_000 -> frq.toString()
        frq < 100_000 -> String.format("%.1f万", frq / 10_000f)
        else -> (frq / 10_000).toString() + "万+"
    }
    private fun renderAlternatives() {
        // 优先用正文里真正被替换的中文词：按英文反查可能命中另一个词条，
        // 切换结果就记不到原位置，正文看起来没换
        val info = currentZh?.let { StudyEngine.infoForZh(it, currentWord) }
            ?: originalZh.takeIf { it.isNotEmpty() }?.let { StudyEngine.infoForZh(it, currentWord) }
            ?: StudyEngine.infoFor(currentWord)
        currentInfo = info
        info?.zh?.let { currentZh = it }
        val others = info?.others.orEmpty()
        binding.flexAlts.removeAllViews()
        if (others.isEmpty()) {
            binding.tvAltLabel.visibility = View.GONE
            binding.flexAlts.visibility = View.GONE
            return
        }
        binding.tvAltLabel.visibility = View.VISIBLE
        binding.flexAlts.visibility = View.VISIBLE
        // 按词频从高到低排列，最常用的译法排在最前
        val all = info?.candidates?.map { it.word }?.takeIf { it.isNotEmpty() }
            ?: (listOfNotNull(info?.current) + others)
        all.forEach { candidate ->
            val tv = TextView(requireContext()).apply {
                text = candidate
                textSize = 13f
                setPadding(11.dpToPx(), 4.dpToPx(), 11.dpToPx(), 4.dpToPx())
                val selected = candidate == info?.current
                setTextColor(
                    ContextCompat.getColor(
                        requireContext(),
                        if (selected) R.color.primaryText else R.color.secondaryText
                    )
                )
                setBackgroundResource(R.drawable.shape_study_alt)
                isSelected = selected
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
                setOnClickListener {
                    val zh = currentZh
                        ?: originalZh.takeIf { it.isNotEmpty() }
                        ?: currentInfo?.zh
                        ?: return@setOnClickListener
                    if (candidate == currentWord) return@setOnClickListener
                    StudyEngine.chooseAlternative(zh, candidate)
                    // 切换后仍留在同一组译法里，候选列表不会突然换成另一批
                    currentZh = zh
                    bindWord(candidate)
                    // 重新排版当前章节，正文里那个词会变成新选的英文
                    ReadBook.book?.let {
                        ReadBook.clearTextChapter()
                        ReadBook.loadContent(resetPageOffset = false)
                    }
                }
            }
            binding.flexAlts.addView(tv)
        }
    }

    private fun refreshState() {
        lifecycleScope.launch {
            val saved = appDb.studyWordDao.getWord(currentWord)
            val mastered = saved?.state == StudyWord.STATE_MASTERED
            val stateText = when {
                mastered -> "✓ " + getString(R.string.study_mastered)
                saved != null -> StudyScheduler.stageLabel(saved.reviewStage)
                else -> ""
            }
            binding.tvState.text = stateText
            binding.tvState.visibility = if (stateText.isEmpty()) View.GONE else View.VISIBLE
            // 已掌握用绿底绿字，学习中用中性胶囊：颜色只表达状态，不做装饰
            binding.tvState.setBackgroundResource(
                if (mastered) R.drawable.bg_study_chip_mastered else R.drawable.bg_study_chip
            )
            binding.tvState.setTextColor(
                ContextCompat.getColor(
                    requireContext(),
                    if (mastered) R.color.state_mastered else R.color.text_secondary
                )
            )
            if (reviewing) {
                // 复习模式：主按钮「记住了」、次按钮「还没记住」，语义各自明确
                binding.btnPrimary.text = getString(R.string.study_review_known)
                binding.btnSecondary.text = getString(R.string.study_review_unknown)
                binding.btnSecondary.isEnabled = true
                return@launch
            }
            binding.btnPrimary.text = if (saved == null || mastered) {
                getString(R.string.study_add_to_word_book)
            } else {
                getString(R.string.study_remove_word)
            }
            binding.btnSecondary.isEnabled = true
            // 次按钮文字描述的是「点下去会变成什么」，不是当前状态，避免读成状态标签
            binding.btnSecondary.text = if (mastered) {
                getString(R.string.study_mastered)
            } else {
                getString(R.string.study_unmastered)
            }
            // 已掌握时次按钮变成实心的绿色，点一下撤销
            binding.btnSecondary.setBackgroundResource(
                if (mastered) R.drawable.bg_study_button_mastered
                else R.drawable.bg_study_button_secondary
            )
            binding.btnSecondary.setTextColor(
                ContextCompat.getColor(
                    requireContext(),
                    if (mastered) R.color.text_on_accent else R.color.text_primary
                )
            )
        }
    }

    /**
     * 复习：记住了。推进艾宾浩斯阶段，走完全部阶段自动转成已掌握。
     * 之前 [StudyScheduler.review] 没有任何调用点，复习阶段永远停在 0，
     * 生词本的「到期」也永远等于全部在学词。
     */
    private fun reviewKnown() {
        lifecycleScope.launch {
            StudyScheduler.review(currentWord)
            StudyEngine.refreshWordBook()
            readBookRefresh()
            onReviewed?.invoke()
            dismiss()
        }
    }

    /** 复习：还没记住。阶段回退一级，十分钟后再出现 */
    private fun reviewUnknown() {
        lifecycleScope.launch {
            StudyScheduler.again(currentWord)
            StudyEngine.refreshWordBook()
            readBookRefresh()
            onReviewed?.invoke()
            dismiss()
        }
    }

    private fun readBookRefresh() {
        ReadBook.book?.let {
            ReadBook.clearTextChapter()
            ReadBook.loadContent(resetPageOffset = false)
        }
    }

    private fun toggleNotebook() {
        lifecycleScope.launch {
            val key = currentWord
            val ctx = context ?: return@launch
            val saved = appDb.studyWordDao.getWord(key)
            when {
                saved == null -> {
                    val entity = StudyDict.toStudyWord(key, bookName, bookAuthor)
                    if (entity == null) {
                        ctx.toastOnUi(R.string.study_empty)
                        return@launch
                    }
                    StudyScheduler.addWord(entity)
                    StudyStats.addWord()
                    ctx.toastOnUi(R.string.study_added)
                }
                saved.state == StudyWord.STATE_MASTERED -> {
                    // 已掌握词加入生词本：取消已掌握并回到学习中
                    StudyScheduler.markLearning(key)
                    StudyEngine.updateMastered(appDb.studyWordDao.masteredWords())
                    ctx.toastOnUi(R.string.study_added)
                }
                else -> {
                    appDb.studyWordDao.delete(key)
                }
            }
            // 生词本变化后重新同步，正文里生词优先出现
            StudyEngine.refreshWordBook()
            refreshState()
            ReadBook.book?.let {
                ReadBook.clearTextChapter()
                ReadBook.loadContent(resetPageOffset = false)
            }
        }
    }

    private fun markMastered() {
        lifecycleScope.launch {
            val key = currentWord
            val ctx = context ?: return@launch
            val saved = appDb.studyWordDao.getWord(key)
            when {
                saved == null -> {
                    // 直接标记掌握：只建已掌握记录，不进生词本
                    val entity = StudyDict.toStudyWord(key, bookName, bookAuthor)
                    if (entity == null) {
                        ctx.toastOnUi(R.string.study_empty)
                        return@launch
                    }
                    appDb.studyWordDao.upsert(
                        entity.copy(
                            state = StudyWord.STATE_MASTERED,
                            nextReviewTime = 0L,
                        )
                    )
                    ctx.toastOnUi(R.string.study_marked_mastered)
                }
                saved.state == StudyWord.STATE_MASTERED -> {
                    // 再点一次取消已掌握
                    appDb.studyWordDao.delete(key)
                    ctx.toastOnUi(R.string.study_mastered_canceled)
                }
                else -> {
                    StudyScheduler.markMastered(key)
                    ctx.toastOnUi(R.string.study_marked_mastered)
                }
            }
            StudyEngine.refreshWordBook()
            refreshState()
            ReadBook.book?.let {
                ReadBook.clearTextChapter()
                ReadBook.loadContent(resetPageOffset = false)
            }
        }
    }

    /** 卡片关闭后恢复正文里的英文 */
    var onDismissAction: (() -> Unit)? = null

    private var studyStatusBarLocked = false
    /** 布局里写死的上内边距，卡片压到状态栏下面时在这上面加留白 */
    private var baseTopPadding = -1

    override fun onDismiss(dialog: android.content.DialogInterface) {
        super.onDismiss(dialog)
        if (studyStatusBarLocked) {
            studyStatusBarLocked = false
            (activity as? ReadBookActivity)?.unlockStudyStatusBarBand()
        }
        onDismissAction?.invoke()
    }

    override fun onDestroy() {
        tts?.clearTts()
        tts = null
        super.onDestroy()
    }
}