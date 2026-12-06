package io.legado.app.lib.theme.view

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import kotlin.math.abs
import androidx.dynamicanimation.animation.FloatPropertyCompat
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import com.google.android.material.tabs.TabLayout
import io.legado.app.R
import io.legado.app.lib.theme.ThemeUtils

/**
 * 顶部分类标签，选中态是一块会「流」的胶囊 —— 与底部导航栏同一套手感。
 *
 * TabLayout 自带的 indicator 只能画一条线或一块随 fullWidth 拉伸的矩形，
 * 切换动画是「先缩后展」的补间，跨多个标签时会被扯一下。
 * 这里关掉自带 indicator，自己画一块胶囊：位置由弹簧驱动，
 * 点哪个标签它就流过去，中途点别的会顺着当前速度拐弯。
 *
 * 尺寸按「文字」量，不按 TabView：
 *  - TabView 自带左右 padding，铺满它胶囊会比文字宽一圈；
 *  - 短标签（「全部」「已读」）在窄 tab 里一旦铺满，高度又接近宽度，
 *    看上去就是一个圆球，而不是胶囊。
 * 现在只包文字，四周各留一点 padding，圆角取半高 —— 短标签也是橄榄形。
 */
class SlidingPillTabLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = com.google.android.material.R.attr.tabStyle
) : TabLayout(context, attrs, defStyleAttr) {

    private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pillRect = RectF()

    private var pillLeft = 0f
    private var pillTop = 0f
    private var pillWidth = 0f
    private var pillHeight = 0f
    private var pillReady = false

    private val padH = context.resources.getDimensionPixelSize(R.dimen.tab_pill_pad_h)
    private val padV = context.resources.getDimensionPixelSize(R.dimen.tab_pill_pad_v)
    private val margin = context.resources.getDimensionPixelSize(R.dimen.floating_bar_slider_margin_v)

    private val pillProperty = object : FloatPropertyCompat<SlidingPillTabLayout>("pillLeft") {
        override fun getValue(view: SlidingPillTabLayout) = view.pillLeft
        override fun setValue(view: SlidingPillTabLayout, value: Float) {
            view.pillLeft = value
            view.invalidate()
        }
    }

    private val spring = SpringAnimation(this, pillProperty).apply {
        spring = SpringForce().apply {
            dampingRatio = 0.8f
            stiffness = 350f
        }
    }

    init {
        // 关掉自带 indicator：胶囊就是选中态，再来一条下划线等于两套语言
        setSelectedTabIndicatorColor(Color.TRANSPARENT)
        setSelectedTabIndicatorHeight(0)
        // 标签按下时的水波纹也去掉，避免和滑块叠成两层
        setTabRippleColor(android.content.res.ColorStateList.valueOf(Color.TRANSPARENT))
        updatePillColor()

        addOnTabSelectedListener(object : OnTabSelectedListener {
            override fun onTabSelected(tab: Tab) {
                // post 到下一帧：此刻新标签可能还没完成布局
                post { syncPill(true) }
            }

            override fun onTabUnselected(tab: Tab) = Unit
            override fun onTabReselected(tab: Tab) = Unit
        })
    }

    private fun updatePillColor() {
        pillPaint.color = ThemeUtils.resolveColor(
            context, R.attr.dsColorFloatingBarActiveColor, Color.TRANSPARENT
        )
    }

    private fun selectedTabView(): View? {
        val index = selectedTabPosition
        if (index < 0) return null
        return getTabAt(index)?.view
    }

    /**
     * 把一个子孙 View 的左上角换算到本控件坐标系。
     *
     * tabMode=scrollable 时 TabView 挂在一个横向滚动容器里，
     * 只取 view.left 会让胶囊在滚动之后偏掉，所以逐层累加并扣掉各层 scroll。
     */
    private fun offsetInMe(view: View): PointF {
        var x = 0f
        var y = 0f
        var cur: View? = view
        while (cur != null && cur !== this) {
            x += cur.left - cur.scrollX
            y += cur.top - cur.scrollY
            cur = cur.parent as? View
        }
        return PointF(x, y)
    }

    /**
     * 文字的实际范围（本控件坐标系）。
     * 自定义标签（没有 TextView）时返回 null，调用方退回按 TabView 量。
     */
    private fun textBounds(tabView: View): RectF? {
        val text = findTextView(tabView) ?: return null
        if (text.width == 0 || text.height == 0) return null
        val origin = offsetInMe(text)
        return RectF(
            origin.x, origin.y,
            origin.x + text.width, origin.y + text.height
        )
    }

    private fun findTextView(root: View): TextView? {
        if (root is TextView && root.visibility == View.VISIBLE) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                findTextView(root.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    private fun syncPill(animate: Boolean) {
        val tabView = selectedTabView()
        // 没有选中项（例如「清空筛选」）时不画胶囊，否则它会停在上一处
        if (tabView == null) {
            pillReady = false
            spring.cancel()
            invalidate()
            return
        }
        if (tabView.width == 0 || tabView.height == 0) return

        val maxW = (tabView.width - margin * 2).coerceAtLeast(0).toFloat()
        val maxH = (tabView.height - margin * 2).coerceAtLeast(0).toFloat()

        val text = textBounds(tabView)
        val newWidth: Float
        val newHeight: Float
        val centerX: Float

        if (text != null) {
            newWidth = (text.width() + padH * 2).coerceAtMost(maxW)
            newHeight = (text.height() + padV * 2).coerceAtMost(maxH)
            centerX = text.centerX()
        } else {
            // 自定义标签：退回按 TabView 量，至少不会画错边
            newWidth = (tabView.width - margin * 2).coerceAtLeast(0).toFloat()
            newHeight = maxH
            centerX = offsetInMe(tabView).x + tabView.width / 2f
        }

        val newTop = offsetInMe(tabView).y + (tabView.height - newHeight) / 2f
        val target = centerX - newWidth / 2f

        val geometryChanged = !pillReady ||
                abs(newWidth - pillWidth) > 0.5f ||
                abs(newHeight - pillHeight) > 0.5f ||
                abs(newTop - pillTop) > 0.5f

        pillWidth = newWidth
        pillHeight = newHeight
        pillTop = newTop

        if (!pillReady) {
            pillReady = true
            spring.cancel()
            pillLeft = target
            invalidate()
            return
        }
        if (geometryChanged) {
            // 尺寸/高度变了（旋转、切换标签、字体缩放）：先把形状落定，再让位置流过去
            invalidate()
        }
        if (animate) {
            spring.animateToFinalPosition(target)
        } else {
            spring.cancel()
            pillLeft = target
            invalidate()
        }
    }

    /** 外部（例如代码里调 select()）切换后重新落位 */
    fun syncPillNow() = syncPill(false)

    override fun onDraw(canvas: Canvas) {
        if (pillReady && pillWidth > 0f && pillHeight > 0f) {
            pillRect.set(pillLeft, pillTop, pillLeft + pillWidth, pillTop + pillHeight)
            val r = pillHeight / 2f
            canvas.drawRoundRect(pillRect, r, r, pillPaint)
        }
        super.onDraw(canvas)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        // 首次布局直接落位；之后的重排（换选中、字体变化）交给弹簧
        syncPill(pillReady)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updatePillColor()
        post { syncPill(false) }
    }
}
