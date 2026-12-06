package io.legado.app.ui.main

import androidx.fragment.app.Fragment
import java.util.WeakHashMap

/**
 * 底栏浮在内容上方，每个页面的滚动容器要在底部让出这块空间。
 *
 * 用 padding 而不是 margin / 页面高度：padding 只影响「内容能滚到哪」，
 * 容器边界不变，内容才能真的从胶囊底下穿过去。
 *
 * 下发时机不归页面自己管 —— ViewPager 会同时持有多个页面，
 * 其中没显示的那些视图已经被销毁（binding 为 null），
 * 这时直接取 binding 会抛 IllegalStateException。
 * 所以这里统一把目标值记下来，视图不在就等下次 onFragmentCreated 再来取。
 */
interface MainFragmentInterface {

    val position: Int?

    /**
     * 主界面下发底栏高度。视图可能还没建好（或已被销毁），
     * 值先存着，等页面自己 [flushFloatingBarInset]。
     */
    fun applyFloatingBarInset(inset: Int) {
        FloatingBarInsetStore.put(this, inset)
        flushFloatingBarInset()
    }

    /**
     * 视图可用时把记下的高度真正落到滚动容器上。
     * 每个页面的 onFragmentCreated 末尾都要调一次。
     */
    fun flushFloatingBarInset() {
        if ((this as? Fragment)?.view == null) return
        onApplyFloatingBarInset(FloatingBarInsetStore.get(this))
    }

    /** 真正应用 inset；调用时视图一定存在 */
    fun onApplyFloatingBarInset(inset: Int) = Unit

}

/**
 * 用弱引用存：页面被销毁后条目自动消失，不会拖住 Fragment。
 * Fragment 已经重写过 equals/hashCode，可以直接当 key。
 */
object FloatingBarInsetStore {

    private val insets = WeakHashMap<MainFragmentInterface, Int>()

    fun put(host: MainFragmentInterface, inset: Int) {
        insets[host] = inset
    }

    fun get(host: MainFragmentInterface): Int = insets[host] ?: 0

}
