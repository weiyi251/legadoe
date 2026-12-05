package io.legado.app.ui.book.read.page.entities.column

import android.graphics.Canvas
import android.graphics.Paint
import android.os.Build
import androidx.annotation.Keep
import io.legado.app.help.HighlightStyle
import io.legado.app.help.config.ReadBookConfig
import io.legado.app.ui.book.read.page.ContentTextView
import io.legado.app.ui.book.read.page.HighlightDraw
import io.legado.app.ui.book.read.page.entities.TextLine
import io.legado.app.ui.book.read.page.entities.TextLine.Companion.emptyTextLine
import io.legado.app.utils.dpToPx

/**
 * 文字列
 */
@Keep
data class TextColumn(
    override var start: Float,
    override var end: Float,
    override val charData: String,
    /**标点挤压后字形在列内的绘制偏移,裁掉的是字框内的空白*/
    var drawOffset: Float = 0f,
    override val isParagraphIndent: Boolean = false,
) : TextBaseColumn {

    override var textLine: TextLine = emptyTextLine

    private val underlinePaint by lazy {
        Paint().apply {
            style = Paint.Style.FILL
            isAntiAlias = true
        }
    }

    override var selected: Boolean = false
        set(value) {
            if (field != value) {
                textLine.invalidate()
            }
            field = value
        }

    /** 情景阅读：点中英文词时临时显示的中文，关闭卡片后置空恢复 */
    var charDataExtra: String? = null
        set(value) {
            if (field != value) {
                field = value
                textLine.invalidate()
            }
        }

    /** 情景阅读临时中文需要压到的原始英文跨度宽度，0 表示不压缩 */
    var studyRevealWidth: Float = 0f

    /** 该列属于正在显示中文的那组英文词，下划线由 [studyRevealOwner] 统一画 */
    var studyRevealed: Boolean = false

    /** 组内第一列：由它把中文画出来，并画一条覆盖整个画框的下划线 */
    var studyRevealOwner: Boolean = false

    /** 该英文列对应的正文原始汉字，点击时优先用它还原 */
    var studyOriginalZh: String? = null

    /**
     * 情景阅读占位前缀补齐。原汉字比英文词宽时，排版阶段把差额的一半塞进词首这一列，
     * 字形横向右移同样的量，于是英文词居中落在"取两者宽的占位框"里，
     * 字母之间仍然紧贴，点词显示中文时刚好填满这个框。
     */
    var studyPad: Float = 0f

    /** 词尾列：排布宽度里多出来的占位，绘制时从右侧收回，字形仍贴着自己本该在的位置 */
    var studyPadTail: Float = 0f

    /** 实际绘制的字符 */
    val displayData: String get() = charDataExtra ?: charData

    /** 情景阅读替换出来的英文词，用强调色 + 下划线绘制 */
    var studyMark: Boolean = false
        set(value) {
            if (field != value) {
                textLine.invalidate()
            }
            field = value
        }
    override var isReadAloud: Boolean = false
        set(value) {
            if (field != value) textLine.invalidate()
            field = value
        }

    override var isSearchResult: Boolean = false
        set(value) {
            if (field != value) {
                textLine.invalidate()
                if (value) {
                    textLine.searchResultColumnCount++
                } else {
                    textLine.searchResultColumnCount--
                }
            }
            field = value
        }

    override var highlightStyle: HighlightStyle? = null
        set(value) {
            val normalized = value?.normalized()
            if (field != normalized) {
                val beforeFill = field?.fill?.let { it != 0 } == true
                val afterFill = normalized?.fill?.let { it != 0 } == true
                if (!beforeFill && afterFill) textLine.fillColumnCount++
                else if (beforeFill && !afterFill) textLine.fillColumnCount--
                val before = field?.needsPerColumnDraw == true
                val after = normalized?.needsPerColumnDraw == true
                if (!before && after) textLine.styledColumnCount++
                else if (before && !after) textLine.styledColumnCount--
                field = normalized
                textLine.invalidate()
            }
        }

    override fun draw(view: ContentTextView, canvas: Canvas) {
        val display = displayData
        if (display.isEmpty()) {
            // 临时中文占满第一列时，其余列留空。下划线统一由组内第一列按画框画，
            // 这里只在没进入「显示中文」状态时补一条按英文跨度的下划线。
            if (studyMark && !studyRevealed) {
                val y = textLine.lineBase - textLine.lineTop + 2.dpToPx()
                underlinePaint.color = ReadBookConfig.textAccentColor
                canvas.drawRect(start, y, end, y + 1.dpToPx(), underlinePaint)
            }
            return
        }
        val textPaint = textLine.textPaint
        val style = highlightStyle
        val styleTextColor = style?.textColor ?: 0
        val baseTextColor = when {
            isReadAloud || isSearchResult -> ReadBookConfig.textAccentColor
            studyMark -> ReadBookConfig.textAccentColor
            else -> textLine.textColor
        }
        val textColor = when {
            isReadAloud || isSearchResult -> ReadBookConfig.textAccentColor
            styleTextColor != 0 -> styleTextColor
            studyMark -> ReadBookConfig.textAccentColor
            else -> textLine.textColor
        }
        // textPaint 是整行共享的，每次绘制都必须显式设定颜色
        textPaint.color = baseTextColor
        val styledPaint = style?.takeIf {
            it.textColor != 0 || it.bold || it.italic || it.shadow != null ||
                it.resolvedFontPath.isNotEmpty() || it.changesTextMetrics
        }?.let { HighlightDraw.obtainTextPaint(textPaint, it, textColor, charData) }
        val drawPaint = styledPaint ?: textPaint
        val y = textLine.lineBase - textLine.lineTop
        val spacingOffset = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            drawPaint.letterSpacing * drawPaint.textSize * 0.5f
        } else {
            0f
        }
        val x = start + drawOffset + studyPad + spacingOffset
        val revealWidth = studyRevealWidth
        if (charDataExtra != null && revealWidth > 0f) {
            // 点词后英文就地换成中文。中文比英文占位宽时，后面那些列已经在
            // ContentTextView.revealStudyWord 里整体右移让位，这里只管在这块占位里居中。
            // 万一中文仍比占位宽（行尾没有余量可让），整体等比缩小：
            // 宁可字号小一点，也不压到旁边的标点，也不横向压扁字形。
            val measured = drawPaint.measureText(display)
            if (measured <= revealWidth || measured <= 0f) {
                canvas.drawText(display, start + (revealWidth - measured) / 2f, y, drawPaint)
            } else {
                val scale = revealWidth / measured
                val centerX = start + revealWidth / 2f
                canvas.save()
                canvas.scale(scale, scale, centerX, y)
                canvas.drawText(display, centerX - measured / 2f, y, drawPaint)
                canvas.restore()
            }
        } else {
            canvas.drawText(display, x, y, drawPaint)
        }
        styledPaint?.let(HighlightDraw::recycleTextPaint)
        style?.takeIf { it.underline == null }?.emphasis?.let {
            HighlightDraw.drawEmphasis(
                canvas,
                start,
                end,
                textLine.height,
                if (it.color != 0) it.color else textColor
            )
        }
        if (studyMark) {
            // 与 WordNov 一致：英文词下方一条细下划线。
            // 显示中文时整个词只剩第一列有字，下划线跟着中文占位框走。
            val y = textLine.lineBase - textLine.lineTop + 2.dpToPx()
            underlinePaint.color = textColor
            if (studyRevealOwner && revealWidth > 0f) {
                canvas.drawRect(start, y, start + revealWidth, y + 1.dpToPx(), underlinePaint)
            } else if (!studyRevealed) {
                // 占位差额全在词尾那一列，下划线跟着整词右移半个差额，仍然只贴字母
                canvas.drawRect(
                    start + studyPad, y,
                    end - studyPadTail + studyPad, y + 1.dpToPx(), underlinePaint
                )
            }
        }
        if (selected) {
            canvas.drawRect(start, 0f, end, textLine.height, view.selectedPaint)
        }
    }

}
