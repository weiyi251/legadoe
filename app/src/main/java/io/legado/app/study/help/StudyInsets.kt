package io.legado.app.study.help

/**
 * 词卡显示期间的顶部留白锁。
 *
 * 隐藏状态栏会让 insets.top 变成 0，页面顶部那块留白塌掉，
 * 正文被整体上移一个状态栏高度（还多挤出一行），关闭时再移回来，看起来就是闪一下。
 * 锁住隐藏前的真实高度后：状态栏图标消失，但留白保持原样，
 * 排版一点不动，词卡直接盖在这块留白（遮罩）上。
 */
object StudyInsets {

    /** -1 表示未锁定 */
    @Volatile
    var lockedStatusBarHeight: Int = -1
        private set

    /**
     * 见过的最大状态栏高度。
     *
     * 状态栏显隐是带动画的，insets 中途会短暂报 0，
     * 如果拿这个 0 去设置留白，那一帧留白就塌了 —— 正文会先上移再弹回来。
     * 记住见过的真实高度，任何时候都不让留白低于它。
     */
    @Volatile
    var lastKnownHeight: Int = 0
        private set

    val isLocked: Boolean
        get() = lockedStatusBarHeight >= 0

    fun note(height: Int) {
        if (height > lastKnownHeight) lastKnownHeight = height
    }

    fun lock(height: Int) {
        note(height)
        lockedStatusBarHeight = height.coerceAtLeast(0)
    }

    fun unlock() {
        lockedStatusBarHeight = -1
    }

    /** 恢复首次进入阅读页时的状态（退出阅读时调用） */
    fun reset() {
        lockedStatusBarHeight = -1
        lastKnownHeight = 0
    }
}
