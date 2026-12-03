package io.legado.app.ui.main.bookshelf.shelf

import io.legado.app.data.entities.Book
import io.legado.app.help.book.readProgress

/**
 * 书架上的「作者段」。
 *
 * 只有一个书架，不再切换层：书按作者聚在一起，同一作者里
 * 未读完的排前面、已读完的排后面。滑动到某个作者的范围时，
 * 书架上方会浮出这个作者的名字。
 */
object ShelfSections {

    /** 一本书的阅读状态：0 未开始，1 在读，2 已读完 */
    fun stateOf(book: Book): Int {
        val progress = book.readProgress() ?: return 0
        return when {
            progress >= 0.999f -> 2
            progress > 0f -> 1
            else -> 0
        }
    }

    /**
     * 组内顺序：未开始 → 在读 → 已读完。
     * 已读完后置，这样常用（在读）的书总在伸手可及的位置。
     */
    private fun rankOf(book: Book): Int = when (stateOf(book)) {
        0 -> 0
        1 -> 1
        else -> 2
    }

    /**
     * 重排：作者段优先（按作者首次出现的位置，不打乱用户原有排序），
     * 段内按上面那个 rank 排；同 rank 保持原顺序。
     */
    fun arrange(items: List<Any>): List<Any> {
        val firstSeen = LinkedHashMap<String, Int>()
        items.forEachIndexed { index, item ->
            if (item is Book) {
                val key = authorKey(item)
                if (!firstSeen.containsKey(key)) firstSeen[key] = index
            }
        }
        return items
            .withIndex()
            .sortedWith(
                compareBy(
                    { (_, item) ->
                        if (item is Book) firstSeen[authorKey(item)] ?: Int.MAX_VALUE
                        else Int.MAX_VALUE
                    },
                    { (index, item) ->
                        if (item is Book) rankOf(item) else index
                    },
                    { it.index },
                )
            )
            .map { it.value }
    }

    /** 作者段起点（在 arrange 之后调用），空作者各算一段 */
    fun sectionStarts(items: List<ShelfEntry>): List<Int> {
        val out = ArrayList<Int>()
        var last: String? = null
        items.forEachIndexed { index, entry ->
            val key = entry.authorKey
            if (key != last) {
                out.add(index)
                last = key
            }
        }
        return out
    }

    fun authorKey(book: Book): String = book.author.trim().ifEmpty { "未知作者" }
}
