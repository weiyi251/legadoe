package io.legado.app.help.book

/**
 * 简介清洗。
 *
 * 书源抓来的简介里常常混着推广：动画预告、盲盒发售、求票打赏、Q群公众号、
 * 网址、重复的省略号。这些内容在书架上占三行位置却什么都不提供，
 * 在书籍信息页也把正文简介淹掉，所以显示前统一过一遍。
 */
object IntroCleaner {

    /** 命中这些词的句子视为推广，整句丢弃 */
    private val promoWords = listOf(
        "腾讯视频", "爱奇艺", "优酷", "芒果TV", "哔哩哔哩", "bilibili",
        "热播", "正在播出", "每周日", "每周更新", "抢先看", "VIP", "vip",
        "盲盒", "官方首套", "隐藏款", "上市", "预售", "发售", "开售",
        "求收藏", "求推荐", "求月票", "求订阅", "打赏", "月票", "推荐票",
        "公众号", "书友群", "QQ群", "qq群", "微信群", "加群", "企鹅群",
        "首发", "连载于", "本文转载", "更多精彩", "敬请期待", "点击链接",
        "新书已发", "新书发布", "求关注", "求分享", "评论区",
        "http://", "https://", "www.", ".com", ".cn",
    )

    /** 整句只有这些符号时没有信息量 */
    private val noiseOnly = Regex("^[\\s…\\.·。，,、~～\\-—_*#=+<>【】\\[\\]()（）“”\"'‘’!！?？:：;；|/]+$")

    private val tagRegex = Regex("<[^>]*>")
    private val spaceRegex = Regex("[\\s\\u00A0\\u3000]+")

    /**
     * 清洗简介，保留可读的正文句子。
     * @param maxLength 大于 0 时截断成摘要，用于书架书封下方的一小段介绍
     */
    fun clean(raw: String?, maxLength: Int = 0): String {
        if (raw.isNullOrBlank()) return ""
        // 富文本简介原样返回，交给各自的渲染器处理
        val head = raw.trimStart()
        if (head.startsWith("<usehtml>") || head.startsWith("<useweb>") ||
            head.startsWith("<md>")
        ) {
            return raw
        }
        var text = tagRegex.replace(raw, " ")
        text = text.replace("&nbsp;", " ").replace("&amp;", "&")
            .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
        text = text.replace(Regex("^\\s*简介[:：]"), "")
        val sentences = splitSentences(text)
        val kept = ArrayList<String>(sentences.size)
        sentences.forEach { sentence ->
            val s = sentence.trim()
            if (s.length < 2) return@forEach
            if (noiseOnly.matches(s)) return@forEach
            val lower = s.lowercase()
            if (promoWords.any { lower.contains(it.lowercase()) }) return@forEach
            kept.add(s)
        }
        val body = if (kept.isEmpty()) {
            spaceRegex.replace(text, " ").trim()
        } else {
            kept.joinToString("")
        }
        val compact = spaceRegex.replace(body, " ").trim()
        if (maxLength <= 0 || compact.length <= maxLength) return compact
        // 摘要优先在句号处断开，断不开才硬截
        val head2 = compact.substring(0, maxLength)
        val cut = head2.indexOfLast { it == '。' || it == '！' || it == '？' || it == '!' || it == '?' }
        return if (cut >= maxLength / 2) head2.substring(0, cut + 1) else head2 + "…"
    }

    /** 按句末标点切句，保留标点，方便原样拼回去 */
    private fun splitSentences(text: String): List<String> {
        val out = ArrayList<String>()
        val builder = StringBuilder()
        text.forEach { ch ->
            builder.append(ch)
            if (ch == '。' || ch == '！' || ch == '？' || ch == '!' || ch == '?' || ch == '\n') {
                out.add(builder.toString())
                builder.setLength(0)
            }
        }
        if (builder.isNotEmpty()) out.add(builder.toString())
        return out
    }
}
