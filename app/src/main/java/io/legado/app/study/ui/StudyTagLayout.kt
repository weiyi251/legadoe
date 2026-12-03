package io.legado.app.study.ui

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup

/**
 * 自动换行的标签容器：从左往右依次排，排满一行再换行，
 * 不像 Flexbox 那样会在右边留出空隙或把行内容居中。
 */
class StudyTagLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : ViewGroup(context, attrs) {

    var horizontalGap: Int = 0
    var verticalGap: Int = 0

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val widthSize = MeasureSpec.getSize(widthMeasureSpec)
        val available = (widthSize - paddingLeft - paddingRight).coerceAtLeast(0)
        var rowWidth = 0
        var rowHeight = 0
        var totalHeight = 0
        var maxRowWidth = 0
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child.visibility == View.GONE) continue
            measureChild(child, widthMeasureSpec, heightMeasureSpec)
            val childWidth = child.measuredWidth
            val childHeight = child.measuredHeight
            val needed = if (rowWidth == 0) childWidth else rowWidth + horizontalGap + childWidth
            if (rowWidth > 0 && needed > available) {
                // 放不下就换行
                maxRowWidth = maxOf(maxRowWidth, rowWidth)
                totalHeight += rowHeight + verticalGap
                rowWidth = childWidth
                rowHeight = childHeight
            } else {
                rowWidth = needed
                rowHeight = maxOf(rowHeight, childHeight)
            }
        }
        if (rowWidth > 0) {
            maxRowWidth = maxOf(maxRowWidth, rowWidth)
            totalHeight += rowHeight
        }
        val height = totalHeight + paddingTop + paddingBottom
        setMeasuredDimension(
            if (widthSize > 0) widthSize else maxRowWidth + paddingLeft + paddingRight,
            resolveSize(height, heightMeasureSpec)
        )
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val available = (width - paddingLeft - paddingRight).coerceAtLeast(0)
        var x = paddingLeft
        var y = paddingTop
        var rowHeight = 0
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child.visibility == View.GONE) continue
            val childWidth = child.measuredWidth
            val childHeight = child.measuredHeight
            if (x > paddingLeft && x + childWidth > paddingLeft + available) {
                x = paddingLeft
                y += rowHeight + verticalGap
                rowHeight = 0
            }
            child.layout(x, y, x + childWidth, y + childHeight)
            x += childWidth + horizontalGap
            rowHeight = maxOf(rowHeight, childHeight)
        }
    }
}
