package io.legado.app.lib.theme.view

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.StateListDrawable
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.DrawableCompat
import androidx.core.graphics.drawable.toDrawable
import androidx.core.view.ViewCompat
import androidx.dynamicanimation.animation.FloatPropertyCompat
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.navigation.NavigationBarItemView
import io.legado.app.R
import io.legado.app.databinding.ViewNavigationBadgeBinding
import io.legado.app.lib.theme.Selector
import io.legado.app.lib.theme.ThemeStore
import io.legado.app.lib.theme.ThemeUtils
import io.legado.app.lib.theme.getSecondaryTextColor
import io.legado.app.ui.widget.text.BadgeView
import io.legado.app.utils.dpToPx

/**
 * 悬浮底栏，带一块会「流」的选中滑块。
 *
 * 为什么自己画，而不是用 M3 的 activeIndicator：
 *  - 内置指示器是「平移 + 缩放」两条曲线同时跑，跨两格时会先缩成一条线再展开，
 *    看着像被扯了一下；
 *  - 它只包住图标，不包标签；还会带着图标做水平位移。
 *
 * 现在滑块是一个只改 x 的值，位置由弹簧追过去。弹簧自带速度、中途可被打断 ——
 * 连续点几个标签时滑块不会重播，而是顺着当前速度拐向新目标。
 * 图标固定在原位，只有颜色与滑块在动。
 */
class ThemeBottomNavigationVIew(context: Context, attrs: AttributeSet) :
    BottomNavigationView(context, attrs) {

    private val themeIconTint: ColorStateList

    /** menu id -> 默认矢量图标; applySkin(null) 时据此还原 */
    private val defaultIcons = mapOf(
        R.id.menu_bookshelf to R.drawable.ic_bottom_books,
        R.id.menu_discovery to R.drawable.ic_bottom_explore,
        R.id.menu_rss to R.drawable.ic_bottom_rss_feed,
        R.id.menu_my_config to R.drawable.ic_bottom_person,
    )

    // ---------- 滑块 ----------

    private val sliderPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sliderRect = RectF()

    /** 滑块当前左边缘（相对本控件），由弹簧驱动 */
    private var sliderLeft = 0f
    private var sliderReady = false

    private val insetH = context.resources.getDimensionPixelSize(R.dimen.floating_bar_slider_inset_h)
    private val marginV = context.resources.getDimensionPixelSize(R.dimen.floating_bar_slider_margin_v)

    /**
     * 滑块尺寸在 syncSlider 里按项实测，不写死：
     * 标签字数不一致、隐藏某个 tab、旋转屏幕，项宽都会变。
     */
    private var sliderWidth = 0f
    private var sliderHeight = 0f
    private var sliderTop = 0f

    private val sliderProperty = object : FloatPropertyCompat<ThemeBottomNavigationVIew>("sliderLeft") {
        override fun getValue(view: ThemeBottomNavigationVIew) = view.sliderLeft
        override fun setValue(view: ThemeBottomNavigationVIew, value: Float) {
            view.sliderLeft = value
            view.invalidate()
        }
    }

    /**
     * 弹簧参数：dampingRatio 0.8 ≈ 极轻微回弹，stiffness 350 让跨两格的移动
     * 在 350–400ms 内停下。真正让观感「流动」的是可被打断，而不是时长。
     */
    private val spring = SpringAnimation(this, sliderProperty).apply {
        spring = SpringForce().apply {
            dampingRatio = 0.8f
            stiffness = 350f
        }
    }

    init {
        val textColor = context.getSecondaryTextColor(isDarkCompat())
        val colorStateList = Selector.colorBuild()
            .setDefaultColor(textColor)
            .setSelectedColor(ThemeStore.accentColor(context))
            .create()
        themeIconTint = colorStateList
        itemIconTintList = colorStateList
        itemTextColor = colorStateList

        updateSliderColor()

        // 图标不做水平位移：滑块已经在说「选中在哪」，再让图标跟着挪等于同一件事动两次
        isItemHorizontalTranslationEnabled = false
        isItemActiveIndicatorEnabled = false
        // 不要按压底色：itemRippleColor 管水波纹，itemBackground 管按下 / 聚焦的状态层
        itemRippleColor = ColorStateList.valueOf(Color.TRANSPARENT)
        itemBackground = Color.TRANSPARENT.toDrawable()

        ViewCompat.setOnApplyWindowInsetsListener(this, null)
    }

    private fun isDarkCompat(): Boolean =
        (resources.configuration.uiMode and
                android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                android.content.res.Configuration.UI_MODE_NIGHT_YES

    private fun updateSliderColor() {
        sliderPaint.color = ThemeUtils.resolveColor(
            context, R.attr.dsColorFloatingBarActiveColor, Color.TRANSPARENT
        )
    }

    // ---------- 位置计算 ----------

    private fun itemViews(): List<View> {
        val menuView = getChildAt(0) as? ViewGroup ?: return emptyList()
        return (0 until menuView.childCount)
            .map { menuView.getChildAt(it) }
            .filter { it.visibility == View.VISIBLE }
    }

    private fun checkedIndex(): Int {
        val menu = menu ?: return 0
        var visible = -1
        for (i in 0 until menu.size()) {
            if (!menu.getItem(i).isVisible) continue
            visible++
            if (menu.getItem(i).isChecked) return visible
        }
        return 0
    }

    private fun checkedItem(): View? = itemViews().getOrNull(checkedIndex())

    /**
     * 取「内容包围盒」：图标顶到标签底。
     *
     * 之前用 item.height - inset 算高度，但 NavigationBarItemView 的上下本来就带着
     * 给指示器预留的空白，减掉固定内缩之后底部仍然差一截，标签就露在滑块外面。
     * 现在直接量真实内容：图标 ImageView 的 top 作为上界，
     * getLabelGroup() 的 bottom 作为下界，两头再各留一点呼吸空间。
     */
    private fun contentBounds(item: View): RectF? {
        if (item !is NavigationBarItemView) return null
        var top = Int.MAX_VALUE
        var bottom = Int.MIN_VALUE
        // 图标
        for (i in 0 until item.childCount) {
            val child = item.getChildAt(i)
            if (child is android.widget.ImageView &&
                child.visibility == View.VISIBLE && child.height > 0
            ) {
                top = minOf(top, item.top + child.top)
                bottom = maxOf(bottom, item.top + child.bottom)
            }
        }
        // 标签组（BaselineLayout 里是若干个 TextView）
        val label = item.labelGroup
        if (label != null && label.visibility == View.VISIBLE && label.height > 0) {
            top = if (top == Int.MAX_VALUE) item.top + label.top else minOf(top, item.top + label.top)
            bottom = maxOf(bottom, item.top + label.bottom)
        }
        if (top == Int.MAX_VALUE || bottom == Int.MIN_VALUE || bottom <= top) return null

        val padV = context.resources.getDimensionPixelSize(R.dimen.floating_bar_slider_pad_v)

        // 内容包围盒只是下界，不是最终尺寸。
        // 文字 bottom 量出来常常比视觉底边高一点（行高里还有 descent 和 baseline 留白），
        // 只按它加 padV 会让标签底角露在滑块外面 —— 上一版就是这么漏的。
        // 所以再跟「整项上下各内缩 marginV」取并集：滑块至少这么高，一定包得住。
        val contentTop = (top - padV).toFloat()
        val contentBottom = (bottom + padV).toFloat()
        val itemTop = (item.top + marginV).toFloat()
        val itemBottom = (item.bottom - marginV).toFloat()

        return RectF(
            item.left + insetH.toFloat(),
            minOf(contentTop, itemTop),
            (item.left + item.width - insetH).toFloat(),
            maxOf(contentBottom, itemBottom)
        )
    }

    /**
     * 重新校准滑块。
     * @param animate false 用于首次布局和尺寸变化：直接落位，不要一次莫名其妙的滑行
     */
    fun syncSlider(animate: Boolean = true) {
        val item = checkedItem() ?: return
        if (item.width == 0) return
        val bounds = contentBounds(item) ?: return
        sliderWidth = bounds.width()
        sliderHeight = bounds.height()
        sliderTop = bounds.top
        val target = bounds.left
        if (!sliderReady || !animate) {
            sliderReady = true
            spring.cancel()
            sliderLeft = target
            invalidate()
        } else {
            spring.animateToFinalPosition(target)
        }
    }

    // ---------- 绘制 ----------

    override fun onDraw(canvas: Canvas) {
        // onDraw 跑在子视图之前，所以滑块天然落在图标与文字下面
        if (sliderReady && sliderWidth > 0f && sliderHeight > 0f) {
            sliderRect.set(sliderLeft, sliderTop, sliderLeft + sliderWidth, sliderTop + sliderHeight)
            val r = sliderHeight / 2f
            canvas.drawRoundRect(sliderRect, r, r, sliderPaint)
        }
        super.onDraw(canvas)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        // 布局完成才知道内容位置；每次 onLayout 都对齐一次是最稳的，
        // 但只有「尺寸真的变了」才需要不走动画地重新落位
        if (!sliderReady) {
            syncSlider(false)
        } else {
            val item = checkedItem() ?: return
            val bounds = contentBounds(item) ?: return
            if (bounds.width() != sliderWidth || bounds.height() != sliderHeight ||
                bounds.top != sliderTop
            ) {
                syncSlider(false)
            }
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updateSliderColor()
        post { syncSlider(false) }
    }

    // ---------- 主题 / 皮肤 ----------

    fun applySkin(iconMap: Map<Int, StateListDrawable>?, iconSizePx: Int) {
        if (iconMap == null) {
            itemIconTintList = themeIconTint
            itemIconSize = 20.dpToPx()
            defaultIcons.forEach { (id, res) ->
                menu.findItem(id)?.icon = defaultIcon(res, tinted = false)
            }
        } else {
            itemIconTintList = null
            itemIconSize = iconSizePx
            defaultIcons.keys.forEach { id ->
                menu.findItem(id)?.icon =
                    iconMap[id] ?: defaultIcon(defaultIcons.getValue(id), tinted = true)
            }
        }
        post { syncSlider(false) }
    }

    private fun defaultIcon(resId: Int, tinted: Boolean) =
        ContextCompat.getDrawable(context, resId)?.mutate()?.apply {
            if (tinted) DrawableCompat.setTintList(this, themeIconTint)
        }

    fun addBadgeView(index: Int): BadgeView {
        val menuView = getChildAt(0) as ViewGroup
        val itemView = menuView.getChildAt(index) as ViewGroup
        val badgeBinding = ViewNavigationBadgeBinding.inflate(LayoutInflater.from(context))
        itemView.addView(badgeBinding.root)
        return badgeBinding.viewBadge
    }

}
