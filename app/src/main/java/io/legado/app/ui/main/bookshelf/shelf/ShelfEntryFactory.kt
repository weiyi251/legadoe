package io.legado.app.ui.main.bookshelf.shelf

import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookGroup
import io.legado.app.help.book.IntroCleaner
import io.legado.app.help.book.isLocal
import io.legado.app.help.book.readProgress
import io.legado.app.help.book.simulatedTotalChapterNum
import io.legado.app.help.config.AppConfig
import io.legado.app.ui.main.bookshelf.style2.BookshelfGroupItem
import io.legado.app.utils.toTimeAgo
import kotlin.math.roundToInt

/**
 * 把 fragment 的数据（Book / BookshelfGroupItem）转成书架上的「实体书」。
 */
object ShelfEntryFactory {

    fun ofBooks(items: List<Any>, isUpdating: (String) -> Boolean): List<ShelfEntry> {
        val out = ArrayList<ShelfEntry>(items.size)
        items.forEach { item ->
            when (item) {
                is Book -> out.add(ofBook(item, isUpdating))
                is BookshelfGroupItem -> out.add(ShelfEntry.OfGroup(item))
                is BookGroup -> Unit
            }
        }
        return out
    }

    /**
     * 排好序的条目 + 作者段表。
     *
     * 只保留一个书架：书按作者聚在一起，同作者里未读完在前、已读完在后。
     * 返回的 sections 给出「第 i 段从第几本开始、共几本」，用来画浮标。
     */
    fun arrangeWithSections(
        items: List<Any>,
        isUpdating: (String) -> Boolean,
    ): Pair<List<ShelfEntry>, List<Section>> {
        val arranged = ShelfSections.arrange(items)
        val entries = ofBooks(arranged, isUpdating)
        val sections = ArrayList<Section>()
        var start = 0
        var lastKey: String? = null
        entries.forEachIndexed { index, entry ->
            if (entry.authorKey != lastKey) {
                if (lastKey != null) {
                    sections.add(Section(lastKey!!, start, index - start))
                }
                start = index
                lastKey = entry.authorKey
            }
        }
        if (lastKey != null) sections.add(Section(lastKey!!, start, entries.size - start))
        return entries to sections
    }

    data class Section(val author: String, val start: Int, val size: Int)

    fun ofBook(book: Book, isUpdating: (String) -> Boolean): ShelfEntry {
        val progress = progressOf(book)
        return ShelfEntry.OfBook(
            book = book,
            unreadCount = unreadOf(book, isUpdating),
            readProgress = progress,
            progressText = progressLabel(book, progress),
            detailText = detailOf(book),
            sourceText = sourceOf(book),
            tagList = tagsOf(book),
            finishedFlag = finishedOf(book),
            introText = introOf(book),
        )
    }

    private fun unreadOf(book: Book, isUpdating: (String) -> Boolean): Int {
        if (!AppConfig.showUnread || book.isLocal) return 0
        if (isUpdating.invoke(book.bookUrl)) return 0
        return book.getUnreadChapterNum()
    }

    private fun progressOf(book: Book): Float {
        if (!AppConfig.showBookshelfReadProgress) return -1f
        return book.readProgress() ?: -1f
    }

    /** 「第 118/421 章 · 28%」，没读过就只显示章节总数 */
    private fun progressLabel(book: Book, progress: Float): String {
        val total = book.simulatedTotalChapterNum()
        if (progress < 0f) {
            return if (total > 0) "共 " + total + " 章" else ""
        }
        val percent = (progress * 100).roundToInt()
        return if (total > 0) {
            "第 " + (book.durChapterIndex + 1).coerceAtMost(total) + "/" + total +
                " 章 · " + percent + "%"
        } else {
            "已读 " + percent + "%"
        }
    }

    /** 首选最新章节，其次是当前阅读到的章节，再其次是更新时间 */
    private fun detailOf(book: Book): String {
        val unread = book.getUnreadChapterNum()
        val latest = book.latestChapterTitle?.takeIf { it.isNotBlank() }
        if (latest != null && latest != book.durChapterTitle) {
            return (if (unread > 0) "最新：" else "读到最新：") + latest
        }
        val current = book.durChapterTitle?.takeIf { it.isNotBlank() }
        if (current != null && unread > 0) return "读到：" + current
        return book.latestChapterTime.takeIf { it > 0 }?.toTimeAgo().orEmpty()
    }

    private fun sourceOf(book: Book): String {
        if (book.isLocal) return "本地"
        val name = book.originName
        return if (name.isBlank()) "网络" else name
    }

    /** 分类 + 自定义标签，最多取两个短的 */
    private fun tagsOf(book: Book): List<String> {
        val out = ArrayList<String>(3)
        fun push(raw: String?) {
            if (raw.isNullOrBlank()) return
            raw.split(',', '，', '/', '、', ' ')
                .map { it.trim() }
                .filter { it.isNotEmpty() && it.length <= 6 }
                .forEach { if (out.size < 2 && it !in out) out.add(it) }
        }
        push(book.customTag)
        push(book.kind)
        return out
    }

    /**
     * 简介：用户改过的优先，先洗掉推广和空句，再压成一行、最长留 120 字。
     * 书源的简介里常见的「新书等级制度：……」这类内容还算正文，保留；
     * 动画播出、盲盒发售、加群求票这类整句丢掉。
     */
    private fun introOf(book: Book): String {
        val raw = book.getDisplayIntro()?.takeIf { it.isNotBlank() } ?: return ""
        return IntroCleaner.clean(raw, maxLength = 120)
    }

    /** true = 已完结，false = 连载中，null = 未知 */
    private fun finishedOf(book: Book): Boolean? {
        val kind = book.kind ?: return null
        return when {
            kind.contains("完结") || kind.contains("完本") -> true
            kind.contains("连载") -> false
            else -> null
        }
    }
}
