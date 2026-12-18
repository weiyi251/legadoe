package io.legado.app.study.help

import io.legado.app.R
import io.legado.app.constant.AppLog
import io.legado.app.help.config.AppConfig
import org.json.JSONObject
import splitties.init.appCtx
import java.util.Locale

/**
 * 情景阅读替换引擎（对标 WordNov「情景阅读」）。
 *
 * 用词典释义建立"中文词 -> 英文词"表，对正文做正向最大匹配（FMM），
 * 命中替换成英文，并按句限数避免整段被英文淹没。
 *
 * 「其它译法」：每个中文词可能对应多个英文词，命中时把全部候选记下来，
 * 点词卡片里可切换，切换结果持久化到 alts.json。
 */
object StudyEngine {

    data class Span(val start: Int, val end: Int, val word: String, val zh: String) {
        /** 该中文词的全部候选译法，第一个是当前使用的 */
        var candidates: List<String> = emptyList()
    }

    data class Result(val text: String, val spans: List<Span>) {
        val hasReplace: Boolean get() = spans.isNotEmpty()
    }

    private val TERMINATORS = charArrayOf('。', '！', '？', '!', '?', '；', ';')

    /** 与 ChapterProvider.srcReplaceChar / srcReplacementChar 保持一致 */
    private const val PLACEHOLDER_A = '袮'
    private const val PLACEHOLDER_B = '祢'

    private const val ALTS_FILE = "study_alts.json"

    @Volatile
    private var phraseTable: Map<String, List<StudyDict.Candidate>>? = null

    @Volatile
    private var masteredSnapshot: Set<String> = emptySet()

    /** 生词本里正在学的词，排版时优先替换 */
    @Volatile
    private var wordBookSnapshot: Set<String> = emptySet()

    /** 掌握列表是否已从数据库读过：没读过就排版会把已掌握词当普通词替换出来 */
    @Volatile
    private var snapshotReady = false

    /** 每次掌握/生词本变化递增，阅读页据此判断要不要重新排版 */
    @Volatile
    var dataVersion: Int = 0
        private set

    /** 中文词 -> 用户选定的英文词 */
    @Volatile
    private var userAlts: Map<String, String> = emptyMap()

    private var altsLoaded = false

    /** 译法偏好串行落盘，避免多次快速切换时旧快照覆盖新快照 */
    private val altsWriter = java.util.concurrent.Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "study-alts").apply { isDaemon = true }
    }

    @Synchronized
    fun invalidate() {
        phraseTable = null
        reverseIndex = null
    }

    @Synchronized
    fun updateMastered(words: Collection<String>) {
        val normalized = HashSet<String>(words.size * 2).apply {
            words.forEach { add(it.lowercase()) }
        }
        snapshotReady = true
        if (normalized == masteredSnapshot) return
        masteredSnapshot = normalized
        dataVersion++
        phraseTable = null
        reverseIndex = null
    }

    /** 生词本变化后同步，下次排版会优先用生词本里的词 */
    @Synchronized
    fun updateWordBook(words: Collection<String>) {
        val normalized = HashSet<String>(words.size * 2).apply {
            words.forEach { add(it.lowercase()) }
        }
        if (normalized == wordBookSnapshot) return
        wordBookSnapshot = normalized
        dataVersion++
        phraseTable = null
        reverseIndex = null
    }

    /**
     * 重新读取生词本并同步到引擎，加入/移除生词后调用。
     * 只有数据真正变化时 update* 才会让映射表失效，不再无条件重建。
     */
    suspend fun refreshWordBook() {
        val learning = io.legado.app.data.appDb.studyWordDao.learningWords()
        val mastered = io.legado.app.data.appDb.studyWordDao.masteredWords()
        updateMastered(mastered)
        updateWordBook(learning)
    }

    fun warmUp() {
        ensureTable()
    }

    /**
     * 保证掌握列表和生词本已经从数据库读过。
     * 启动时的异步同步可能晚于首次排版，那样已掌握的单词会被当成普通词替换出来，
     * 这里在后台线程补一次，读不到就直接跳过（下次排版还会再试）。
     */
    private fun ensureSnapshot() {
        if (snapshotReady) return
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) return
        synchronized(this) {
            if (snapshotReady) return
            kotlin.runCatching {
                kotlinx.coroutines.runBlocking {
                    val dao = io.legado.app.data.appDb.studyWordDao
                    updateMastered(dao.masteredWords())
                    updateWordBook(dao.learningWords())
                }
            }.onFailure {
                AppLog.put("读取生词本状态失败\n${it.localizedMessage}", it)
            }
        }
    }

    @Synchronized
    private fun ensureTable(): Map<String, List<StudyDict.Candidate>> {
        phraseTable?.let { return it }
        ensureSnapshot()
        StudyDict.ensureLoaded()
        // 词典加载失败时不缓存空表，下次排版还能重试
        if (!StudyDict.isLoaded()) return emptyMap()
        loadAltsIfNeeded()
        val built = StudyDict.buildPhraseTable(masteredSnapshot, wordBookSnapshot)
        if (built.isEmpty()) return built
        phraseTable = built
        AppLog.put("情景阅读映射表：${built.size} 条（词典 ${StudyDict.wordCount()} 词）")
        return built
    }

    /** 供排版层使用：替换结果 + 命中的原始词信息（含原本汉字） */
    data class Marked(val text: String, val spans: List<Span>)

    /**
     * 与 [replace] 相同，但把英文词所在区间和原始汉字一起返回，
     * 排版时据此给英文列打上标记，并保存点击后要还原的汉字。
     *
     * @param recentWindow 本次排版共享的"最近已替换词"窗口；
     *   由调用方（排版任务）持有，每章新建，不再用全局共享状态，
     *   避免多章并发排版互相污染或抛出并发修改异常。
     */
    fun replaceMarked(
        text: String,
        maxPerSentence: Int = AppConfig.studyMaxPerSentence,
        recentWindow: ArrayDeque<String> = ArrayDeque(),
    ): Marked {
        val result = replaceInternal(text, maxPerSentence, recentWindow)
        return Marked(result.text, result.spans)
    }

    /** 一次匹配的结果：词长、英文词、候选列表、是否来自生词本 */
    internal data class Pick(
        val length: Int,
        val word: String,
        val ordered: List<String>,
        val inWordBook: Boolean,
    )

    /**
     * 在 [index] 处做正向最大匹配。
     * preferWordBook 为真时只接受生词本里的词，用于实现"生词本优先"。
     */
    internal fun matchAt(
        text: String,
        index: Int,
        table: Map<String, List<StudyDict.Candidate>>,
        preferWordBook: Boolean,
        alts: Map<String, String>,
    ): Pick? {
        val n = text.length
        val maxLen = minOf(StudyDict.MAX_ZH_LEN, n - index)
        var len = maxLen
        while (len >= 2) {
            val zh = text.substring(index, index + len)
            // 跳过含图片/章评占位符的窗口，避免破坏排版占位
            if (zh.indexOf(PLACEHOLDER_A) < 0 && zh.indexOf(PLACEHOLDER_B) < 0) {
                val list = table[zh]
                if (list != null && list.isNotEmpty()) {
                    var inWordBook = false
                    for (candidate in list) {
                        if (candidate.inWordBook) {
                            inWordBook = true
                            break
                        }
                    }
                    if (!preferWordBook || inWordBook) {
                        val preferred = alts[zh]
                        var chosen = list[0].word
                        if (preferred != null) {
                            for (candidate in list) {
                                if (candidate.word == preferred) {
                                    chosen = preferred
                                    break
                                }
                            }
                        }
                        // 当前词排到最前，卡片里展示顺序一致；单候选时直接复用
                        val ordered: List<String> = if (list.size == 1) {
                            listOf(chosen)
                        } else {
                            ArrayList<String>(list.size).apply {
                                add(chosen)
                                for (candidate in list) {
                                    if (candidate.word != chosen) add(candidate.word)
                                }
                            }
                        }
                        return Pick(len, chosen, ordered, inWordBook)
                    }
                }
            }
            len--
        }
        return null
    }

    fun replace(text: String, maxPerSentence: Int = AppConfig.studyMaxPerSentence): Result =
        replaceInternal(text, maxPerSentence, ArrayDeque())

    private fun replaceInternal(
        text: String,
        maxPerSentence: Int,
        recentWindow: ArrayDeque<String>,
    ): Result {
        if (text.isEmpty()) return Result(text, emptyList())
        if (!AppConfig.studyEnabled) return Result(text, emptyList())
        val table = ensureTable()
        if (table.isEmpty()) return Result(text, emptyList())
        // 一次排版只读一次偏好，避免每个汉字都去读 SharedPreferences
        val cap = if (maxPerSentence <= 0) Int.MAX_VALUE else maxPerSentence
        val bilingual = AppConfig.studyMode == 1
        // 双语模式在英文词后补上原中文，括号形态跟随语言资源
        val bilingualParens = if (bilingual) {
            appCtx.getString(R.string.study_bilingual_parens)
        } else {
            null
        }
        val windowSize = AppConfig.studyRepeatGap.coerceIn(0, 20)
        val wordBookFirst = AppConfig.studyWordBookFirst
        val masteredFrequency = AppConfig.studyMasteredFrequency.coerceIn(0, 100)
        val mastered = masteredSnapshot
        val wordBook = wordBookSnapshot
        val alts = userAlts
        val preferBook = wordBookFirst && wordBook.isNotEmpty()
        // 几句话内不允许同一个英文词重复出现，避免整页都在替换同一个词
        val seenInWindow = if (windowSize > 0) recentWindow.toHashSet() else emptySet()
        val n = text.length
        val out = StringBuilder(n + n / 3)
        val spans = ArrayList<Span>()
        var i = 0
        var perSentence = 0
        while (i < n) {
            var matched = false
            val ch = text[i]
            if (perSentence < cap && isHanzi(ch)) {
                // 两轮匹配：先找生词本里的词（哪怕它比普通词短），没有再退回最长匹配。
                // 这样"生词本优先"才能真正生效，而不是被更长的普通词挡掉。
                var pick = if (preferBook) {
                    matchAt(text, i, table, preferWordBook = true, alts = alts)
                } else {
                    null
                }
                if (pick == null) {
                    pick = matchAt(text, i, table, preferWordBook = false, alts = alts)
                } else if (pick.word in mastered &&
                    !shouldShowMastered(
                        pick.word, text.substring(i, i + pick.length), i, masteredFrequency
                    )
                ) {
                    // 生词本里的词被掌握频率挡掉时，退回普通匹配
                    pick = matchAt(text, i, table, preferWordBook = false, alts = alts)
                }
                if (pick != null) {
                    val (len, word, ordered, fromWordBook) = pick
                    val zh = text.substring(i, i + len)
                    // 普通词受"几句内不重复"限制；生词本里的词优先出现，不受此限
                    val windowBlocked = windowSize > 0 && word in seenInWindow
                    // 已掌握单词按设定频率出现，其余位置保留中文
                    if (!isBlockedByRules(
                            word, zh, i, fromWordBook, windowBlocked, mastered, masteredFrequency
                        )
                    ) {
                        // 前后紧挨着英文字母时补一个空格。中文正文里两个相邻的汉字词
                        // 各自被替换成英文后，会拼成 "jackstoop" 这种不存在的词，
                        // 点词取到整串查不到词典就变成点不动。
                        if (out.isNotEmpty() && isAsciiLetter(out[out.length - 1])) {
                            out.append(' ')
                        }
                        val start = out.length
                        out.append(word)
                        spans.add(Span(start, out.length, word, zh).apply {
                            candidates = ordered
                        })
                        // 双语模式下后面紧跟「（中文）」，不会连成一串，不用补空格
                        val next = i + len
                        if (!bilingual && next < n && isAsciiLetter(text[next])) {
                            out.append(' ')
                        }
                        if (bilingualParens != null) {
                            out.append(String.format(Locale.getDefault(), bilingualParens, zh))
                        }
                        i += len
                        perSentence++
                        matched = true
                        if (windowSize > 0) {
                            recentWindow.addLast(word)
                            while (recentWindow.size > windowSize) recentWindow.removeFirst()
                        }
                    }
                }
            }
            if (!matched) {
                out.append(ch)
                i++
                if (ch in TERMINATORS) perSentence = 0
            }
        }
        return if (spans.isEmpty()) Result(text, emptyList()) else Result(out.toString(), spans)
    }

    /** 一个候选译法及其词频信息 */
    data class CandidateInfo(
        val word: String,
        /** ECDICT 词频排名，数值越小越常用，0 表示无排名 */
        val frq: Int,
        /** 是否属于当前词典内的高频词 */
        val highFreq: Boolean,
    )

    data class WordInfo(
        /** 对应的中文原词 */
        val zh: String,
        /** 当前使用的英文词 */
        val current: String,
        /** 其它可选译法（不含当前），按词频从高到低 */
        val others: List<String>,
        /** 当前词的词频排名，0 表示无排名 */
        val frq: Int = 0,
        /** 当前词是否高频 */
        val highFreq: Boolean = false,
        /** 全部候选，按词频从高到低 */
        val candidates: List<CandidateInfo> = emptyList(),
    )

    @Volatile
    private var reverseIndex: Map<String, String>? = null

    /**
     * 由英文词反查中文原词与其它译法。
     * 优先匹配"以该词为首选"的中文词，没有则退到任一含该词的中文词。
     */
    @Synchronized
    fun infoFor(word: String): WordInfo? {
        val table = ensureTable()
        val index = reverseIndex ?: buildReverseIndex(table).also { reverseIndex = it }
        val zh = index[word.lowercase()] ?: return null
        return infoForZh(zh)
    }

    /**
     * 按中文原词取候选信息。
     * 切换译法时必须用它，而不是拿英文词反查——同一个英文词可能对应多个中文词，
     * 反查会把卡片带到另一组候选里去（译法列表突然变一批、卡片跟高亮对不上）。
     */
    @Synchronized
    fun infoForZh(zh: String, currentOverride: String? = null): WordInfo? {
        val table = ensureTable()
        val list = table[zh] ?: return null
        if (list.isEmpty()) return null
        val words = list.map { it.word }
        val current = currentOverride?.takeIf { it in words }
            ?: userAlts[zh]?.takeIf { it in words }
            ?: words.first()
        // 候选按词频从高到低（排名数值小的更常用），卡片里的切换顺序也照此排列
        val candidates = list
            .map { CandidateInfo(it.word, it.frq, it.highFreq) }
            .sortedWith(compareBy({ it.frq <= 0 }, { it.frq }))
        val info = candidates.firstOrNull { it.word == current }
            ?: CandidateInfo(current, 0, false)
        return WordInfo(
            zh = zh,
            current = current,
            others = candidates.map { it.word }.filter { it != current },
            frq = info.frq,
            highFreq = info.highFreq,
            candidates = candidates,
        )
    }

    internal fun buildReverseIndex(
        table: Map<String, List<StudyDict.Candidate>>,
    ): Map<String, String> {
        val index = HashMap<String, String>(16384)
        // 第一轮：首选词
        table.forEach { (zh, list) ->
            list.firstOrNull()?.let { index.putIfAbsent(it.word.lowercase(), zh) }
        }
        // 第二轮：其它候选词（不覆盖第一轮结果）
        table.forEach { (zh, list) ->
            list.forEach { index.putIfAbsent(it.word.lowercase(), zh) }
        }
        return index
    }

    /**
     * 记录用户对某个中文词选择的译法。
     * 映射表本身不用失效：替换时实时读取 userAlts，反查索引也不依赖当前选择；
     * 只有落盘放到后台单线程队列，不阻塞点击。
     */
    @Synchronized
    fun chooseAlternative(zh: String, word: String) {
        loadAltsIfNeeded()
        if (userAlts[zh] == word) return
        userAlts = userAlts + (zh to word)
        val snapshot = userAlts
        altsWriter.execute { persistAlts(snapshot) }
    }

    private fun altsFile() = java.io.File(appCtx.filesDir, ALTS_FILE)

    @Synchronized
    private fun loadAltsIfNeeded() {
        if (altsLoaded) return
        altsLoaded = true
        try {
            val file = altsFile()
            if (!file.exists()) return
            val obj = JSONObject(file.readText())
            val map = HashMap<String, String>(obj.length())
            obj.keys().forEach { key ->
                val value = obj.optString(key)
                if (value.isNotEmpty()) map[key] = value
            }
            userAlts = map
        } catch (e: Exception) {
            AppLog.put("读取情景阅读译法偏好失败\n${e.localizedMessage}", e)
        }
    }

    private fun persistAlts(snapshot: Map<String, String>) {
        try {
            val obj = JSONObject()
            snapshot.forEach { (k, v) -> obj.put(k, v) }
            val target = altsFile()
            val tmp = java.io.File(appCtx.filesDir, "$ALTS_FILE.tmp")
            tmp.writeText(obj.toString())
            if (!tmp.renameTo(target)) {
                target.writeText(obj.toString())
                tmp.delete()
            }
        } catch (e: Exception) {
            AppLog.put("保存情景阅读译法偏好失败\n${e.localizedMessage}", e)
        }
    }

    /**
     * 当前位置的词是否应保持中文：
     * 普通词受「几句内不重复」窗口限制（生词本里的词不受限），
     * 已掌握词再按设定频率抽样出现。
     */
    internal fun isBlockedByRules(
        word: String,
        zh: String,
        offset: Int,
        fromWordBook: Boolean,
        windowBlocked: Boolean,
        mastered: Set<String>,
        masteredFrequency: Int,
    ): Boolean {
        if (windowBlocked && !fromWordBook) return true
        return word in mastered && !shouldShowMastered(word, zh, offset, masteredFrequency)
    }

    /**
     * 已掌握单词是否在本位置出现。用位置做确定性判断，
     * 同一段文字每次排版结果一致，不会翻页后忽隐忽现。
     */
    internal fun shouldShowMastered(
        word: String,
        zh: String,
        offset: Int,
        frequency: Int,
    ): Boolean {
        if (frequency >= 100) return true
        if (frequency <= 0) return false
        val seed = (word.hashCode() * 31 + zh.hashCode() + offset) and 0x7fffffff
        return seed % 100 < frequency
    }

    private fun isHanzi(ch: Char) = ch.code in 0x4e00..0x9fa5

    private fun isAsciiLetter(ch: Char): Boolean =
        ch in 'a'..'z' || ch in 'A'..'Z' || ch == '\''
}
