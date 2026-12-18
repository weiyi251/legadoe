package io.legado.app.study.help

import io.legado.app.constant.AppLog
import org.json.JSONObject
import splitties.init.appCtx

/**
 * 英文用法例句（数据来源 Tatoeba，CC-BY 2.0 FR）。
 *
 * assets/study_examples.json:
 * {"word": {"ex": [{"en": "...", "zh": "..."}], "forms": ["stirred", ...]}}
 * 每条例句都带中文翻译，forms 是从例句里收集到的词形变化。
 */
object StudyExamples {

    private const val ASSET_NAME = "study_examples.json"

    data class Example(val en: String, val zh: String)

    data class Entry(val examples: List<Example>, val forms: List<String>)

    @Volatile
    private var raw: Map<String, Entry>? = null

    private val loadLock = Any()

    /** 幂等加载，可在任意线程调用；首次加载阻塞到就绪，失败后下次调用重试 */
    fun ensureLoaded() {
        if (raw != null) return
        synchronized(loadLock) {
            if (raw != null) return
            try {
                val json = appCtx.assets.open(ASSET_NAME).use { input ->
                    input.readBytes().toString(Charsets.UTF_8)
                }
                val root = JSONObject(json)
                val map = HashMap<String, Entry>(root.length() * 2)
                val keys = root.keys()
                while (keys.hasNext()) {
                    val word = keys.next()
                    val obj = root.optJSONObject(word) ?: continue
                    val array = obj.optJSONArray("ex")
                    val examples = ArrayList<Example>(2)
                    if (array != null) {
                        for (i in 0 until array.length()) {
                            val item = array.optJSONObject(i) ?: continue
                            val en = item.optString("en")
                            if (en.isEmpty()) continue
                            examples.add(Example(en, item.optString("zh")))
                        }
                    }
                    val formArray = obj.optJSONArray("forms")
                    val forms = ArrayList<String>(4)
                    if (formArray != null) {
                        for (i in 0 until formArray.length()) {
                            val form = formArray.optString(i)
                            if (form.isNotEmpty()) forms.add(form)
                        }
                    }
                    if (examples.isNotEmpty() || forms.isNotEmpty()) {
                        map[word.lowercase()] = Entry(examples, forms)
                    }
                }
                raw = map
                AppLog.put("英文例句加载完成：${map.size} 词")
            } catch (e: Exception) {
                AppLog.put("加载英文例句失败\n${e.localizedMessage}", e)
            }
        }
    }

    fun entry(word: String): Entry? {
        ensureLoaded()
        return raw?.get(word.lowercase())
    }

    fun examples(word: String): List<Example> = entry(word)?.examples.orEmpty()

    fun forms(word: String): List<String> = entry(word)?.forms.orEmpty()
}
