package io.legado.app.study.ui

import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import androidx.activity.viewModels
import androidx.lifecycle.lifecycleScope
import com.google.android.material.tabs.TabLayout
import io.legado.app.R
import io.legado.app.base.VMBaseActivity
import io.legado.app.data.appDb
import io.legado.app.databinding.ActivityStudyWordBookBinding
import io.legado.app.lib.dialogs.selector
import io.legado.app.study.data.StudyWord
import io.legado.app.study.help.StudyEngine
import io.legado.app.study.help.StudyScheduler
import io.legado.app.study.help.StudyStats
import io.legado.app.utils.showDialogFragment
import io.legado.app.utils.toastOnUi
import io.legado.app.utils.viewbindingdelegate.viewBinding
import kotlinx.coroutines.launch

/**
 * 生词本：学习中 / 已掌握 两个标签页。
 */
class StudyWordBookActivity : VMBaseActivity<ActivityStudyWordBookBinding, StudyWordBookViewModel>(),
    StudyWordAdapter.Callback {

    override val binding by viewBinding(ActivityStudyWordBookBinding::inflate)
    override val viewModel by viewModels<StudyWordBookViewModel>()

    private val adapter by lazy { StudyWordAdapter(this, this) }
    private var tabIndex = 0
    private var allWords: List<StudyWord> = emptyList()

    override fun onActivityCreated(savedInstanceState: Bundle?) {
        binding.recyclerView.adapter = adapter
        binding.tabLayout.addTab(binding.tabLayout.newTab().setText(R.string.study_learning))
        binding.tabLayout.addTab(binding.tabLayout.newTab().setText(R.string.study_mastered))
        binding.tabLayout.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                tabIndex = tab.position
                render()
            }

            override fun onTabUnselected(tab: TabLayout.Tab) = Unit
            override fun onTabReselected(tab: TabLayout.Tab) = Unit
        })
        lifecycleScope.launch {
            appDb.studyWordDao.flowAll().collect { list ->
                allWords = list
                render()
            }
        }
    }

    private fun render() {
        val list = allWords.filter {
            if (tabIndex == 0) it.state != StudyWord.STATE_MASTERED
            else it.state == StudyWord.STATE_MASTERED
        }
        adapter.setItems(list)
        binding.tvEmpty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
        binding.tvSummary.text = getString(
            R.string.study_word_book_summary,
            allWords.count { it.state != StudyWord.STATE_MASTERED },
            allWords.count {
                it.state != StudyWord.STATE_MASTERED &&
                    it.nextReviewTime in 1..System.currentTimeMillis()
            }
        ) + "\n" + getString(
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
            R.id.menu_study_clear_mastered -> lifecycleScope.launch {
                appDb.studyWordDao.clearMastered()
                StudyEngine.refreshWordBook()
            }
        }
        return super.onCompatOptionsItemSelected(item)
    }

    override fun onItemClick(item: StudyWord) {
        // 生词本里点词直接进详情页
        StudyWordDetailActivity.start(this, item.word, item.bookName)
    }

    private fun startReview() {
        lifecycleScope.launch {
            val due = StudyScheduler.dueWords()
            if (due.isEmpty()) {
                toastOnUi(R.string.study_review_done)
                return@launch
            }
            due.firstOrNull()?.let {
                showDialogFragment(StudyWordDialog(it.word, it.bookName, it.bookAuthor))
            }
        }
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
