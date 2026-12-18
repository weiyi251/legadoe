package io.legado.app.study.ui

import android.os.Bundle
import androidx.lifecycle.lifecycleScope
import androidx.preference.Preference
import io.legado.app.R
import io.legado.app.data.appDb
import io.legado.app.help.config.AppConfig
import io.legado.app.lib.prefs.fragment.PreferenceFragment
import io.legado.app.model.ReadBook
import io.legado.app.study.data.StudyWord
import io.legado.app.study.help.StudyDict
import io.legado.app.study.help.StudyEngine
import io.legado.app.utils.startActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 英语学习设置页。
 */
class StudyConfigFragment : PreferenceFragment() {

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        addPreferencesFromResource(R.xml.pref_study)
        findPreference<Preference>("studyWordBook")?.setOnPreferenceClickListener {
            startActivity<StudyWordBookActivity>()
            true
        }
        findPreference<Preference>("studyEnabled")?.setOnPreferenceChangeListener { _, value ->
            // 监听回调早于落盘，先同步到内存配置，重排才能用到新值
            AppConfig.studyEnabled = value as? Boolean ?: false
            refreshContent()
            true
        }
        findPreference<Preference>("studyMode")?.setOnPreferenceChangeListener { _, value ->
            AppConfig.studyMode = value.toString().toIntOrNull() ?: 0
            StudyEngine.invalidate()
            refreshContent()
            true
        }
        findPreference<Preference>("studyDictTags")?.setOnPreferenceChangeListener { _, value ->
            AppConfig.studyDictTags = value as? String ?: ""
            // 切换词典后整本重载，映射表与反查表一起重建
            StudyDict.reload()
            StudyEngine.invalidate()
            refreshContent()
            updateDictSummary()
            true
        }
        findPreference<Preference>("studyMaxPerSentence")?.setOnPreferenceChangeListener { _, value ->
            AppConfig.studyMaxPerSentence =
                (value as? Int) ?: value.toString().toIntOrNull() ?: 3
            refreshContent()
            true
        }
        findPreference<Preference>("studyMasteredFrequency")?.setOnPreferenceChangeListener { _, value ->
            AppConfig.studyMasteredFrequency =
                (value as? Int) ?: value.toString().toIntOrNull() ?: 30
            refreshContent()
            true
        }
        findPreference<Preference>("studyWordBookFirst")?.setOnPreferenceChangeListener { _, value ->
            AppConfig.studyWordBookFirst = value as? Boolean ?: true
            StudyEngine.invalidate()
            refreshContent()
            true
        }
        findPreference<Preference>("studyRepeatGap")?.setOnPreferenceChangeListener { _, value ->
            AppConfig.studyRepeatGap =
                (value as? Int) ?: value.toString().toIntOrNull() ?: 2
            refreshContent()
            true
        }
        findPreference<Preference>("studyHighFreqRatio")?.setOnPreferenceChangeListener { _, value ->
            AppConfig.studyHighFreqRatio =
                (value as? Int) ?: value.toString().toIntOrNull() ?: 30
            StudyEngine.invalidate()
            refreshContent()
            true
        }
        observeWords()
    }

    private fun observeWords() {
        lifecycleScope.launch {
            appDb.studyWordDao.flowAll().collect { list ->
                val now = System.currentTimeMillis()
                val learning = list.count { it.state != StudyWord.STATE_MASTERED }
                val due = list.count {
                    it.state != StudyWord.STATE_MASTERED &&
                        it.nextReviewTime in 1..now
                }
                findPreference<Preference>("studyWordBook")?.summary = getString(
                    R.string.study_word_book_summary, learning, due
                )
            }
        }
        // 之前误写在 collect 之后，flow 永不结束导致词典摘要从不刷新
        updateDictSummary()
    }

    private fun updateDictSummary() {
        lifecycleScope.launch {
            val count = withContext(Dispatchers.IO) {
                StudyDict.ensureLoaded()
                StudyDict.activeWordCount()
            }
            val source = StudyDict.dictionaryLabel()
            findPreference<Preference>("studyDictTags")?.summary =
                getString(R.string.study_dict_source, source) + "\n" +
                        getString(R.string.study_dict_count, count)
            findPreference<Preference>("studyEnabled")?.summary =
                getString(R.string.study_enabled_summary)
        }
    }

    /** 设置变化后重新排版当前章节 */
    private fun refreshContent() {
        ReadBook.book?.let {
            ReadBook.clearTextChapter()
            ReadBook.loadContent(resetPageOffset = false)
        }
    }
}
