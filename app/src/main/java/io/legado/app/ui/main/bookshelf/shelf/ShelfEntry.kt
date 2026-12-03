package io.legado.app.ui.main.bookshelf.shelf

import io.legado.app.data.entities.Book
import io.legado.app.ui.main.bookshelf.style2.BookshelfGroupItem

/**
 * 书架上的一本「实体书」。
 *
 * [ShelfArchiveView] 只关心封面、书名和角标，怎么投影、怎么排布都由它统一计算，
 * 所以这里只是一个纯粹的数据壳。
 */
sealed class ShelfEntry {

    abstract val key: String
    abstract val title: String
    abstract val coverPath: String?
    abstract val coverOrigin: String?

    /** 点回 fragment 用的原始对象（Book 或 BookGroup） */
    abstract val rawItem: Any

    /** 作者段的分组键 */
    abstract val authorKey: String

    /** 未读数，0 表示不显示 */
    open val unread: Int get() = 0
    open val highlightUnread: Boolean get() = false

    /** 阅读进度 0..1，负数表示不显示 */
    open val progress: Float get() = -1f

    /** 作者 */
    open val subtitle: String get() = ""

    /** 第二行：最新 / 当前章节 */
    open val detail: String get() = ""

    /** 第三行：章节进度 */
    open val progressLabel: String get() = ""

    /** 来源（书源名 / 分组说明） */
    open val source: String get() = ""

    /** 分类标签，最多两个 */
    open val tags: List<String> get() = emptyList()

    /** 是否已完结 / 连载 */
    open val finished: Boolean? get() = null

    /** 简介，最多两行 */
    open val intro: String get() = ""

    class OfBook(
        val book: Book,
        private val unreadCount: Int,
        private val readProgress: Float,
        private val progressText: String,
        private val detailText: String,
        private val sourceText: String,
        private val tagList: List<String>,
        private val finishedFlag: Boolean?,
        private val introText: String,
    ) : ShelfEntry() {
        override val key get() = "b:" + book.bookUrl
        override val title get() = book.name
        override val coverPath get() = book.getDisplayCover()
        override val coverOrigin get() = book.getCoverSourceOrigin()
        override val rawItem get() = book
        override val authorKey get() = book.author.trim().ifEmpty { "未知作者" }
        override val unread get() = unreadCount
        override val highlightUnread get() = book.lastCheckCount > 0
        override val progress get() = readProgress
        override val subtitle get() = book.author
        override val detail get() = detailText
        override val progressLabel get() = progressText
        override val source get() = sourceText
        override val tags get() = tagList
        override val finished get() = finishedFlag
        override val intro get() = introText
    }

    class OfGroup(
        val item: BookshelfGroupItem,
    ) : ShelfEntry() {
        override val key get() = "g:" + item.group.groupId
        override val title get() = item.group.groupName
        override val coverPath get() = item.group.cover
            ?.takeIf { it.isNotEmpty() }
            ?: item.previewBooks.firstOrNull()?.displayCover
        override val coverOrigin get() = item.previewBooks.firstOrNull()?.coverSourceOrigin
        override val rawItem get() = item.group
        override val authorKey get() = ""
        override val subtitle get() = "分组"
        override val detail get() = "共 " + item.previewBooks.size + " 本书"
        override val intro get() = item.previewBooks.joinToString("、") { it.name }
    }
}
