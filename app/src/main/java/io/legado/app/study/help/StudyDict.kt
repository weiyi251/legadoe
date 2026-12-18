package io.legado.app.study.help

import io.legado.app.R
import io.legado.app.constant.AppLog
import io.legado.app.help.config.AppConfig
import io.legado.app.study.data.StudyWord
import org.json.JSONObject
import splitties.init.appCtx

/**
 * 内置精简词典（assets/study_dict.json，数据来源 ECDICT / MIT）。
 *
 * JSON 结构:
 * {"word": {"ph": 音标,
 *           "senses": [{"pos": "n.", "text": "完整释义", "zh": ["可替换中文词"]}],
 *           "tag": ["cet6", ...], "frq": 词频}}
 *
 * release 包会经过 R8 混淆，字段名被改写，因此用 org.json 手动解析，
 * 不依赖 Gson 反射。
 */
object StudyDict {

    private const val ASSET_NAME = "study_dict.json"
    private const val SOURCE_NAME = "ECDICT"

    data class Sense(
        val pos: String,
        val text: String,
        val zh: List<String>,
    )

    data class Entry(
        val word: String,
        val phonetic: String,
        val senses: List<Sense>,
        val tag: List<String>,
        val frq: Int,
    ) {
        /** 所有释义文本里可参与替换的中文词 */
        val zh: List<String> get() = senses.flatMap { it.zh }

        /** 全部词性（去重） */
        val pos: String get() = senses.map { it.pos }.filter { it.isNotEmpty() }.distinct().joinToString("/")
    }

    /** 中文词的一个候选英文译法 */
    data class Candidate(
        val word: String,
        /** 该英文词的第几个释义命中（0 为首义） */
        val meaningIndex: Int,
        val frq: Int,
        /** 该词是否已被用户标记为掌握 */
        val mastered: Boolean = false,
        /** 是否属于当前所选词典内的高频词 */
        val highFreq: Boolean = false,
        /** 该词是否在生词本里（学习中） */
        val inWordBook: Boolean = false,
    )

    private class RawEntry(
        val ph: String,
        val senses: List<Sense>,
        val tag: List<String>,
        val frq: Int,
    )

    @Volatile
    private var raw: Map<String, RawEntry>? = null

    /** 当前词典内高频词的最大排名（frq 小于等于它即为高频） */
    @Volatile
    private var highFreqThreshold: Int = Int.MIN_VALUE

    private val loadLock = Any()

    private val ZH_ONLY = Regex("[\\u4e00-\\u9fa5]+")

    fun wordCount(): Int {
        ensureLoaded()
        return raw?.size ?: 0
    }

    /** 当前所选词典内实际参与替换的词数 */
    fun activeWordCount(): Int {
        ensureLoaded()
        val tags = activeTags()
        return raw?.values?.count { tags.isEmpty() || it.tag.any { t -> t in tags } } ?: 0
    }

    /** 切换词典后整本重新加载 */
    fun reload() {
        synchronized(loadLock) {
            raw = null
        }
    }

    fun isLoaded(): Boolean = raw != null

    /**
     * 幂等加载，可在任意线程调用。
     * 首次加载会阻塞到词典就绪（失败时保持未加载状态，下次调用重试），
     * 避免并发线程在加载完成前拿到空词典并缓存出空映射表。
     */
    fun ensureLoaded() {
        if (raw != null) return
        synchronized(loadLock) {
            if (raw != null) return
            try {
                load()
            } catch (e: Exception) {
                AppLog.put("加载内置词典失败\n${e.localizedMessage}", e)
            }
        }
    }

    private fun load() {
        val json = appCtx.assets.open(ASSET_NAME).use { input ->
            input.readBytes().toString(Charsets.UTF_8)
        }
        val root = JSONObject(json)
        val map = HashMap<String, RawEntry>(root.length() * 2)
        val keys = root.keys()
        while (keys.hasNext()) {
            val word = keys.next()
            val obj = root.optJSONObject(word) ?: continue
            val senses = readSenses(obj)
            if (senses.isEmpty()) continue
            map[word.lowercase()] = RawEntry(
                ph = obj.optString("ph"),
                senses = senses,
                tag = readArray(obj, "tag"),
                frq = obj.optInt("frq"),
            )
        }
        raw = map
        AppLog.put("内置词典加载完成：${map.size} 词")
    }

    private fun readSenses(obj: JSONObject): List<Sense> {
        val array = obj.optJSONArray("senses")
        if (array != null && array.length() > 0) {
            return ArrayList<Sense>(array.length()).apply {
                for (i in 0 until array.length()) {
                    val s = array.optJSONObject(i) ?: continue
                    val pos = s.optString("pos")
                    val text = s.optString("text")
                    val zh = readArray(s, "zh")
                    if (text.isNotEmpty() || zh.isNotEmpty()) {
                        add(Sense(pos, text.ifEmpty { zh.joinToString("，") }, zh))
                    }
                }
            }
        }
        // 兼容旧版扁平结构：{"pos":"n:100","zh":["女性",...]}
        val legacyZh = readArray(obj, "zh")
        if (legacyZh.isEmpty()) return emptyList()
        val pos = obj.optString("pos").replace(Regex(":\\d+"), "")
        return listOf(Sense(pos, legacyZh.joinToString("，"), legacyZh))
    }

    private fun readArray(obj: JSONObject, name: String): List<String> {
        val array = obj.optJSONArray(name) ?: return emptyList()
        if (array.length() == 0) return emptyList()
        return ArrayList<String>(array.length()).apply {
            for (i in 0 until array.length()) {
                val item = array.optString(i)
                if (item.isNotEmpty()) add(item)
            }
        }
    }

    /** 当前所选词典对应的词库标签，空表示不限 */
    private fun activeTags(): Set<String> {
        val value = AppConfig.studyDictTags.trim()
        if (value.isEmpty() || value.equals("all", ignoreCase = true)) return emptySet()
        return value.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    }

    /** 设置页与词卡显示当前词典名称 */
    fun dictionaryLabel(): String {
        val tags = activeTags()
        if (tags.isEmpty()) {
            return appCtx.getString(R.string.study_dict_all_lists, SOURCE_NAME)
        }
        val labels = tags.joinToString("/") { tagLabel(it) }
        return appCtx.getString(R.string.study_dict_selected_lists, SOURCE_NAME, labels)
    }

    /**
     * 构建"中文词 -> 候选英文词"表。
     *
     * 只取当前所选词典内的单词；先按当前词典高频比例，再按首义命中排序。
     */
    fun buildPhraseTable(
        mastered: Set<String>,
        wordBook: Set<String> = emptySet(),
    ): Map<String, List<Candidate>> {
        ensureLoaded()
        val all = raw ?: return emptyMap()
        val tags = activeTags()
        val ratio = AppConfig.studyHighFreqRatio.coerceIn(0, 100)
        // 在当前所选词典内，按词频排名取前 ratio% 作为高频词
        val frequencies = all.values.asSequence()
            .filter { tags.isEmpty() || it.tag.any { t -> t in tags } }
            .mapNotNull { it.frq.takeIf { f -> f > 0 } }
            .sorted()
            .toList()
        val threshold = if (frequencies.isEmpty() || ratio <= 0) {
            Int.MIN_VALUE
        } else {
            val count = (frequencies.size * ratio + 99) / 100
            frequencies[minOf(count - 1, frequencies.lastIndex)]
        }
        val table = HashMap<String, ArrayList<Candidate>>(16384)
        all.forEach { (word, entry) ->
            if (tags.isNotEmpty() && entry.tag.none { it in tags }) return@forEach
            val rawFrq = entry.frq
            val frq = rawFrq.takeIf { it > 0 } ?: DEFAULT_FRQ
            val isMastered = mastered.contains(word)
            val isInWordBook = wordBook.contains(word)
            val isHighFreq = ratio > 0 && rawFrq > 0 && rawFrq <= threshold
            entry.senses.flatMap { it.zh }.forEachIndexed { index, zh ->
                // 跨词边界拼出来的碎片（如"得自"）会让句子读不通，直接跳过
                if (!isReplaceable(zh)) return@forEachIndexed
                table.getOrPut(zh) { ArrayList(2) }
                    .add(Candidate(word, index, frq, isMastered, isHighFreq, isInWordBook))
            }
        }
        highFreqThreshold = threshold
        table.forEach { (_, list) ->
            // 同一个中文意思下，词频排名越小（越常用）的英文词排在前面，
            // 正文替换默认用最常用的那个；同频时再按首选义命中排
            // 生词本里的词最优先，其后按词频（越常用越靠前）
            list.sortWith(
                compareBy<Candidate> { it.mastered }
                    .thenBy { !it.inWordBook }
                    .thenBy { it.frq <= 0 }
                    .thenBy { it.frq }
                    .thenBy { it.meaningIndex }
            )
            // 同一个英文词的多个义项会占满候选位，先把重复词收掉，
            // 否则会出现"某单词重复出现、别的译法被挤掉"
            val unique = ArrayList<Candidate>(list.size)
            val seen = HashSet<String>(list.size)
            list.forEach { if (seen.add(it.word)) unique.add(it) }
            list.clear()
            list.addAll(unique)
            if (list.size > MAX_CANDIDATES) {
                while (list.size > MAX_CANDIDATES) list.removeAt(list.size - 1)
            }
        }
        return table
    }

    /** 单词词频排名，0 表示词典里没有排名 */
    fun frequency(word: String): Int {
        ensureLoaded()
        return raw?.get(word.lowercase())?.frq ?: 0
    }

    /** 该词是否属于当前所选词典内的高频词 */
    fun isHighFreq(frq: Int): Boolean {
        val threshold = highFreqThreshold
        return threshold != Int.MIN_VALUE && frq > 0 && frq <= threshold
    }

    /** 取某个中文词的首选英文词 */
    fun primaryOf(table: Map<String, List<Candidate>>, zh: String): String? =
        table[zh]?.firstOrNull()?.word

    fun entry(word: String): Entry? {
        ensureLoaded()
        val key = word.lowercase()
        val item = raw?.get(key) ?: return null
        return Entry(
            word = key,
            phonetic = item.ph,
            senses = item.senses,
            tag = item.tag,
            frq = item.frq,
        )
    }

    /** 只有当前所选词典里的单词才可点、才可替换 */
    fun exists(word: String): Boolean {
        ensureLoaded()
        val item = raw?.get(word.lowercase()) ?: return false
        val tags = activeTags()
        return tags.isEmpty() || item.tag.any { it in tags }
    }

    /** 生成生词本实体 */
    fun toStudyWord(word: String, bookName: String = "", bookAuthor: String = ""): StudyWord? {
        val entry = entry(word) ?: return null
        val now = System.currentTimeMillis()
        val translation = entry.senses.joinToString(" | ") {
            if (it.pos.isEmpty()) it.text else "${it.pos} ${it.text}"
        }.ifEmpty { entry.zh.take(8).joinToString("|") }
        return StudyWord(
            word = entry.word,
            phonetic = entry.phonetic,
            translation = translation,
            tag = entry.tag.joinToString(" "),
            state = StudyWord.STATE_LEARNING,
            addTime = now,
            updateTime = now,
            nextReviewTime = now,
            reviewStage = 0,
            bookName = bookName,
            bookAuthor = bookAuthor,
        )
    }

    fun tagLabel(tag: String): String = when (tag) {
        "zk" -> appCtx.getString(R.string.study_tag_zk)
        "gk" -> appCtx.getString(R.string.study_tag_gk)
        "cet4" -> appCtx.getString(R.string.study_tag_cet4)
        "cet6" -> appCtx.getString(R.string.study_tag_cet6)
        "ky" -> appCtx.getString(R.string.study_tag_ky)
        "ielts" -> appCtx.getString(R.string.study_tag_ielts)
        "toefl" -> appCtx.getString(R.string.study_tag_toefl)
        else -> tag
    }

    /**
     * 结构性字：出现在词首/词尾时多半是跨词边界拼出来的碎片
     * （"你得自己"里被切出"得自"），单独替换会让句子读不通。
     */
    private val STRUCT_HEAD = "的得地了着过而被把给向从对和与就也都还很才又再"
    private val STRUCT_TAIL = "的得地了着过"

    /** 上述首尾字里确实是完整词的常见词，白名单放行 */
    private val STRUCT_SAFE = setOf(
        "获得", "取得", "觉得", "使得", "记得", "懂得", "值得", "显得",
        "舍得", "难得", "心得", "所得", "认得", "晓得", "求得", "赢得",
        "目的", "有的", "似的", "除了", "为了", "罢了",
        "土地", "天地", "各地", "当地", "地方", "地点", "地球", "地区",
        "场地", "基地", "境地", "大地", "陆地", "耕地", "就地", "特地",
        "田地", "空地", "园地", "地步", "地下", "地上", "得到", "得分",
        "得失", "得意", "得知", "得手", "在地", "所在", "自在",
        "为了", "为何", "为此", "对话", "对比", "对象", "对方", "对手",
        "和好", "和平", "和谐", "与共", "就是", "就业", "就位", "也是",
        "都有", "很怕", "才能", "又怕", "再说", "都是", "很忙",
    )

    /** 判断这个中文词是否可以作为独立替换单位 */
    internal fun isReplaceable(zh: String): Boolean {
        if (zh.length !in 2..MAX_ZH_LEN || !ZH_ONLY.matches(zh)) return false
        if (zh in STRUCT_SAFE) return true
        if (zh.first() in STRUCT_HEAD) return false
        if (zh.last() in STRUCT_TAIL) return false
        return true
    }

    /** 参与替换的中文词最大长度 */
    internal const val MAX_ZH_LEN = 4

    /** 每个中文词最多保留多少个候选译法 */
    private const val MAX_CANDIDATES = 8

    /** 无词频排名的词按此值排在最后 */
    private const val DEFAULT_FRQ = 1_000_000
}
