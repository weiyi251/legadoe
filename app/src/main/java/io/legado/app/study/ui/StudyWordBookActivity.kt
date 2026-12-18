package io.legado.app.study.ui

import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.core.view.doOnLayout
import androidx.core.widget.doOnTextChanged
import androidx.lifecycle.lifecycleScope
import io.legado.app.R
import io.legado.app.base.VMBaseActivity
import io.legado.app.data.appDb
import io.legado.app.databinding.ActivityStudyWordBookBinding
import io.legado.app.lib.dialogs.selector
import io.legado.app.lib.theme.Motion
import io.legado.app.lib.theme.animationsEnabled
import io.legado.app.study.data.StudyWord
import io.legado.app.study.help.StudyEngine
import io.legado.app.study.help.StudyScheduler
import io.legado.app.study.help.StudyStats
import io.legado.app.utils.showDialogFragment
import io.legado.app.utils.toastOnUi
import io.legado.app.utils.viewbindingdelegate.viewBinding
import kotlinx.coroutines.launch

/**
 * 生词本。
 *
 * 顶部分段控件在「学习中 / 已掌握」之间切换（HIG：分段控件用来在紧密相关的
 * 视图之间做单选，比 TabLayout 更贴合这里的语义，也不占两行高度）。
 * 标题栏下方是一条搜索框，输入即过滤，不需要按回车。
 * 菜单里的复习会连续推进到下一个到期词，中途不再回列表。
 */
class StudyWordBookActivity : VMBaseActivity<ActivityStudyWordBookBinding, StudyWordBookViewModel>(),
    StudyWordAdapter.Callback {

    override val binding by viewBinding(ActivityStudyWordBookBinding::inflate)
    override val viewModel by viewModels<StudyWordBookViewModel>()

    private val adapter by lazy { StudyWordAdapter(this, this) }
    private var tabIndex = 0
    private var allWords: List<StudyWord> = emptyList()
    private var keyword: String = ""

    /** 本轮复习队列与已复习数，用于卡片上的进度 */
    private var reviewQueue: List<StudyWord> = emptyList()
    private var reviewDone = 0
    private var pendingReview: Runnable? = null

    override fun onActivityCreated(savedInstanceState: Bundle?) {
        binding.recyclerView.adapter = adapter
        binding.tvEmpty.setText(R.string.study_empty)

        // 两个段各自绑监听。
        // 原来监听挂在容器上再用 view.id 判断：回调收到的是容器本身（id=segmented），
        // 永远不等于 segment_mastered，所以点「已掌握」没有任何反应。
        binding.segmentLearning.setOnClickListener { selectTab(0) }
        binding.segmentMastered.setOnClickListener { selectTab(1) }
        binding.etSearch.doOnTextChanged { text, _, _, _ ->
            keyword = text?.toString()?.trim().orEmpty()
            render()
        }
        binding.btnClearSearch.setOnClickListener {
            binding.etSearch.setText("")
        }
        // 监听只绑一次，避免每次 render 重复设置
        binding.btnReview.setOnClickListener { startReview() }
        // 滑块的位置要在布局完成后才知道：段宽 = (控件宽 - 2*内边距) / 2
        binding.segmented.doOnLayout { placeSegmentThumb() }
        syncSegments(0, 0)
        lifecycleScope.launch {
            appDb.studyWordDao.flowAll().collect { list ->
                allWords = list
                render()
            }
        }
    }

    private fun selectTab(index: Int) {
        if (index == tabIndex) return
        tabIndex = index
        render()
        placeSegmentThumb(animate = true)
    }

    /**
     * 摆放滑块。
     * 用 translationX 而不是改 layoutParams：位移是纯 transform，不触发布局，
     * 中断时也不会有一次重新测量。宽度靠 width 改一次（只在首次布局时做）。
     */
    private fun placeSegmentThumb(animate: Boolean = false) {
        val container = binding.segmented
        val inner = container.width - container.paddingLeft - container.paddingRight
        if (inner <= 0) return
        val thumb = binding.segmentThumb
        val targetWidth = inner / 2
        if (thumb.width != targetWidth) {
            thumb.layoutParams = thumb.layoutParams.also { it.width = targetWidth }
        }
        val targetX = if (tabIndex == 0) 0f else targetWidth.toFloat()
        if (!animate || !animationsEnabled()) {
            thumb.translationX = targetX
            return
        }
        thumb.animate()
            .translationX(targetX)
            // 180ms + 强 ease-in-out：滑块在「移动」而不是「出现」，
            // 所以用 in-out，让起步和停下都有缓冲，像被手指带过去
            .setDuration(180L)
            .setInterpolator(Motion.EaseInOut)
            .start()
    }

    /**
     * 分段控件：一块滑块在两端之间移动，两个文字只改变颜色。
     *
     * 之前是「哪个选中就在哪个后面挂白底」，切换时白底会瞬移 ——
     * 用户看到的是两块东西互相闪，而不是一个东西走了过去。
     * 现在滑块是独立的一层，位移用 transform 完成，不触发布局。
     */
    private fun syncSegments(learningCount: Int, masteredCount: Int) {
        val learningSelected = tabIndex == 0
        binding.segmentLearning.setTextColor(
            getColor(if (learningSelected) R.color.text_primary else R.color.text_secondary)
        )
        binding.segmentMastered.setTextColor(
            getColor(if (learningSelected) R.color.text_secondary else R.color.text_primary)
        )
        // 计数写在段内，一眼看到每类有多少词
        binding.segmentLearning.text = getString(
            R.string.study_segment_learning,
            learningCount
        )
        binding.segmentMastered.text = getString(
            R.string.study_segment_mastered,
            masteredCount
        )
    }

    private fun render() {
        val now = System.currentTimeMillis()
        // 一次遍历同时统计两类数量与到期数
        var learningCount = 0
        var dueCount = 0
        for (word in allWords) {
            if (word.state != StudyWord.STATE_MASTERED) {
                learningCount++
                if (word.nextReviewTime in 1..now) dueCount++
            }
        }
        syncSegments(learningCount, allWords.size - learningCount)
        val learningTab = tabIndex == 0
        val key = keyword.lowercase()
        val list = ArrayList<StudyWord>(if (learningTab) learningCount else allWords.size - learningCount)
        for (word in allWords) {
            if ((word.state != StudyWord.STATE_MASTERED) != learningTab) continue
            if (key.isNotEmpty() &&
                !word.word.lowercase().contains(key) &&
                !word.translation.lowercase().contains(key)
            ) {
                continue
            }
            list.add(word)
        }
        adapter.setItems(list)
        binding.tvEmpty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
        binding.tvEmpty.setText(
            if (keyword.isNotEmpty()) R.string.study_search_empty else R.string.study_empty
        )
        // 摘要只留一行：总数与到期数，今天的统计放到按钮上不另外占一行
        binding.tvSummary.text = getString(
            R.string.study_word_book_summary,
            if (learningTab) learningCount else allWords.size - learningCount,
            dueCount
        )
        binding.btnReview.visibility = if (dueCount > 0 && keyword.isEmpty()) {
            View.VISIBLE
        } else {
            View.GONE
        }
        binding.btnReview.text = getString(R.string.study_review_with_count, dueCount)
        binding.tvToday.text = getString(
            R.string.study_today,
            StudyStats.todayWords,
            StudyStats.todayMinutes
        )
    }

    override fun onCompatCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.study_word_book, menu)
        return super.onCompatCreateOptionsMenu(menu)
    }

    override fun onCompatOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.menu_study_review -> startReview()
            R.id.menu_study_clear_mastered -> confirmClearMastered()
        }
        return super.onCompatOptionsItemSelected(item)
    }

    /**
     * 清空已掌握。
     * 这个菜单原来叫「已掌握」，点下去直接删除全部记录，标签读起来像名词、
     * 动作用的是删除，很容易误触。现在先弹确认，并且把数量写清楚。
     */
    private fun confirmClearMastered() {
        val count = allWords.count { it.state == StudyWord.STATE_MASTERED }
        if (count == 0) {
            toastOnUi(R.string.study_empty)
            return
        }
        AlertDialog.Builder(this)
            .setMessage(getString(R.string.study_clear_mastered_confirm, count))
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.ok) { _, _ ->
                lifecycleScope.launch {
                    appDb.studyWordDao.clearMastered()
                    StudyEngine.refreshWordBook()
                }
            }
            .show()
    }

    override fun onItemClick(item: StudyWord) {
        StudyWordDetailActivity.start(this, item.word, item.bookName)
    }

    /**
     * 连续复习：一次取出全部到期词，逐张卡片推进。
     * 之前只弹第一张，关了就没有下一张，复习阶段也从不前进。
     */
    private fun startReview() {
        lifecycleScope.launch {
            val due = StudyScheduler.dueWords()
            if (isFinishing || isDestroyed) return@launch
            if (due.isEmpty()) {
                toastOnUi(R.string.study_review_done)
                return@launch
            }
            reviewQueue = due
            reviewDone = 0
            showNextReview()
        }
    }

    private fun showNextReview() {
        if (isFinishing || isDestroyed) return
        val word = reviewQueue.getOrNull(reviewDone)
        if (word == null) {
            toastOnUi(R.string.study_review_done)
            reviewQueue = emptyList()
            return
        }
        val dialog = StudyWordDialog(
            word.word, word.bookName, word.bookAuthor, reviewing = true
        )
        dialog.onReviewed = {
            reviewDone++
            scheduleNextReview()
        }
        showDialogFragment(dialog)
    }

    /** 卡片关闭动画结束后再弹下一张，避免两张卡叠在一起闪；页面销毁时取消 */
    private fun scheduleNextReview() {
        pendingReview?.let { binding.root.removeCallbacks(it) }
        val runnable = Runnable {
            pendingReview = null
            showNextReview()
        }
        pendingReview = runnable
        binding.root.postDelayed(runnable, 180)
    }

    override fun onDestroy() {
        pendingReview?.let { binding.root.removeCallbacks(it) }
        pendingReview = null
        super.onDestroy()
    }

    override fun onItemLongClick(item: StudyWord) {
        selector(
            arrayListOf(
                getString(R.string.study_mark_mastered),
                getString(R.string.study_mark_learning),
                getString(R.string.study_remove_word)
            )
        ) { _, index ->
            lifecycleScope.launch {
                when (index) {
                    0 -> StudyScheduler.markMastered(item.word)
                    1 -> StudyScheduler.markLearning(item.word)
                    else -> appDb.studyWordDao.delete(item.word)
                }
                StudyEngine.refreshWordBook()
            }
        }
    }
}