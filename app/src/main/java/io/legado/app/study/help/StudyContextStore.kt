package io.legado.app.study.help

import io.legado.app.constant.AppLog
import org.json.JSONArray
import org.json.JSONObject
import splitties.init.appCtx
import java.io.File

/**
 * 单词的情景例句。点词时把命中处的整句记下来，供单词详情页展示。
 *
 * 例句来自正在读的正文（替换后的文本，所以句子里就是英文原词），
 * 每个词最多保留若干条，按出现次数去重。
 */
object StudyContextStore {

    data class Context(
        val text: String,
        val bookName: String,
        val chapterTitle: String,
        val time: Long,
    )

    private const val FILE_NAME = "study_contexts.json"
    private const val MAX_PER_WORD = 5
    private const val MAX_TEXT_LENGTH = 200

    private val cache = HashMap<String, MutableList<Context>>()

    @Volatile
    private var loaded = false

    private val lock = Any()

    fun record(word: String, text: String, bookName: String, chapterTitle: String) {
        val key = word.lowercase()
        val sentence = text.trim().replace(Regex("\\s+"), " ")
        if (key.isEmpty() || sentence.isEmpty()) return
        val clipped = if (sentence.length > MAX_TEXT_LENGTH) {
            sentence.take(MAX_TEXT_LENGTH) + "…"
        } else {
            sentence
        }
        synchronized(lock) {
            loadIfNeeded()
            val list = cache.getOrPut(key) { ArrayList(MAX_PER_WORD) }
            if (list.any { it.text == clipped }) return
            list.add(0, Context(clipped, bookName, chapterTitle, System.currentTimeMillis()))
            while (list.size > MAX_PER_WORD) list.removeAt(list.size - 1)
            persistLocked()
        }
    }

    fun contexts(word: String): List<Context> = synchronized(lock) {
        loadIfNeeded()
        cache[word.lowercase()]?.toList().orEmpty()
    }

    fun clear() = synchronized(lock) {
        cache.clear()
        loaded = true
        persistLocked()
    }

    private fun file() = File(appCtx.filesDir, FILE_NAME)

    private fun loadIfNeeded() {
        if (loaded) return
        loaded = true
        try {
            val f = file()
            if (!f.exists()) return
            val root = JSONObject(f.readText())
            val keys = root.keys()
            while (keys.hasNext()) {
                val word = keys.next()
                val array = root.optJSONArray(word) ?: continue
                val list = ArrayList<Context>(array.length())
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val text = item.optString("text")
                    if (text.isEmpty()) continue
                    list.add(
                        Context(
                            text = text,
                            bookName = item.optString("book"),
                            chapterTitle = item.optString("chapter"),
                            time = item.optLong("time"),
                        )
                    )
                }
                if (list.isNotEmpty()) cache[word] = list
            }
        } catch (e: Exception) {
            AppLog.put("读取情景例句失败\n${e.localizedMessage}", e)
        }
    }

    private fun persistLocked() {
        try {
            val root = JSONObject()
            cache.forEach { (word, list) ->
                if (list.isEmpty()) return@forEach
                val array = JSONArray()
                list.forEach { item ->
                    array.put(
                        JSONObject().apply {
                            put("text", item.text)
                            put("book", item.bookName)
                            put("chapter", item.chapterTitle)
                            put("time", item.time)
                        }
                    )
                }
                root.put(word, array)
            }
            file().writeText(root.toString())
        } catch (e: Exception) {
            AppLog.put("保存情景例句失败\n${e.localizedMessage}", e)
        }
    }
}
