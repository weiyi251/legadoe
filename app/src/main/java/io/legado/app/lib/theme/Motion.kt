package io.legado.app.lib.theme

import android.animation.TimeInterpolator
import android.content.Context
import android.provider.Settings
import android.view.MotionEvent
import android.view.View
import android.view.animation.PathInterpolator
import io.legado.app.utils.dpToPx

/**
 * 动效基建。
 *
 * 三条规则，所有调用点共享：
 *  1. 只动 transform 与 opacity —— 不碰 width/height/margin，这些会触发布局。
 *  2. 频率决定一切：100+ 次/天的操作不加动效；只有「偶发但会被看见」的动作
 *     （按下反馈、卡片进出、内容首次出现）才值得写。
 *  3. 动效必须可关。系统关掉动画时这里全部直跳，不让用户多等一帧。
 */
object Motion {

    /** 强 ease-out：进入 / 退出都用它。内置的 ease_out 太弱，起步不够快 */
    val EaseOut: TimeInterpolator = PathInterpolator(0.23f, 1f, 0.32f, 1f)

    /** 强 ease-in-out：元素在屏幕上「移动」时用（滑块、指示器） */
    val EaseInOut: TimeInterpolator = PathInterpolator(0.77f, 0f, 0.175f, 1f)

    /** iOS 抽屉曲线：从边缘滑入，收尾带一点惯性 */
    val EaseDrawer: TimeInterpolator = PathInterpolator(0.32f, 0.72f, 0f, 1f)

    /** 按下 120ms、回弹 200ms：按下要立刻有反应，松手可以慢一点 */
    const val PRESS_DOWN_MS = 120L
    const val PRESS_UP_MS = 200L

    /** 0.97 是「察觉不到但确实有回应」的下限，再小就开始抖 */
    const val PRESS_SCALE = 0.97f
}

/** 系统是否允许动画。开发者选项 / 无障碍关掉动画时返回 false */
fun Context.animationsEnabled(): Boolean {
    val scale = runCatching {
        Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE)
    }.getOrDefault(1f)
    return scale != 0f
}

/**
 * 按下反馈。
 *
 * 用 OnTouchListener 而不是 StateListAnimator：后者会跟 elevation 打架，
 * 这里只想改 scaleX/scaleY，不参与布局、不影响点击判定（始终返回 false）。
 * 加在按钮、分段、卡片这类「用户会主动按」的元素上。
 */
@Suppress("ClickableViewAccessibility")
fun View.pressFeedback(scale: Float = Motion.PRESS_SCALE) {
    if (!context.animationsEnabled()) return
    setOnTouchListener { v, event ->
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> v.animate()
                .scaleX(scale).scaleY(scale)
                .setDuration(Motion.PRESS_DOWN_MS)
                .setInterpolator(Motion.EaseOut)
                .start()

            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> v.animate()
                .scaleX(1f).scaleY(1f)
                .setDuration(Motion.PRESS_UP_MS)
                .setInterpolator(Motion.EaseOut)
                .start()
        }
        false
    }
}

/**
 * 从某个方向滑入并淡入。
 *
 * 位移只有 10-24dp：够表达「它从哪来」，又不会让用户觉得在等动画。
 * direction 必须与退出方向一致 —— 从上面来的就该从上面走，
 * 否则关闭时像凭空消失（对称路径才让人相信这是同一个东西）。
 */
fun View.enterFrom(direction: Direction, distanceDp: Float = 16f, durationMs: Long = 220L) {
    val anims = context.animationsEnabled()
    translationY = if (anims) direction.dy(distanceDp.dpToPx()) else 0f
    translationX = if (anims) direction.dx(distanceDp.dpToPx()) else 0f
    alpha = if (anims) 0f else 1f
    animate()
        .translationX(0f).translationY(0f).alpha(1f)
        .setDuration(if (anims) durationMs else 0L)
        .setInterpolator(Motion.EaseOut)
        .start()
}

/**
 * 列表首次出现时的轻微上浮。
 * stagger 按 30-80ms 递进：一组元素读起来是「一起出现」，
 * 而不是「同时炸开」。超过 8 项的后面直接不延迟，否则最后一项要等太久。
 */
fun View.staggerIn(index: Int, stepMs: Long = 45L, distanceDp: Float = 10f) {
    if (!context.animationsEnabled()) return
    alpha = 0f
    translationY = distanceDp.dpToPx()
    animate()
        .alpha(1f).translationY(0f)
        .setStartDelay(index.coerceAtMost(8) * stepMs)
        .setDuration(240L)
        .setInterpolator(Motion.EaseOut)
        .start()
}

enum class Direction {
    Top, Bottom, Start, End;

    fun dy(d: Float) = when (this) {
        Top -> -d
        Bottom -> d
        else -> 0f
    }

    fun dx(d: Float) = when (this) {
        Start -> -d
        End -> d
        else -> 0f
    }
}
