package io.legado.app.lib.theme.view

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import io.legado.app.lib.theme.ThemeUtils
import io.legado.app.R

/**
 * 底栏上方的渐隐层（HIG：scroll edge effect）。
 *
 * 内容滚到胶囊附近时逐渐淡出，而不是被一条硬边切断。
 * 没有它，半透明胶囊下面透出来的是一半文字 —— 看起来像脏，而不是像玻璃。
 *
 * 颜色从「页面底色 0%」渐变到「页面底色 100%」，
 * 所以深浅两套都成立，不需要两份 drawable。
 */
class FloatingBarScrim @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var shader: Shader? = null

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        buildShader()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        buildShader()
    }

    private fun buildShader() {
        val surface = ThemeUtils.resolveColor(context, R.attr.dsColorSurfacePage, 0)
        // 从上到下：全透明 → 不透明。角度固定垂直，不需要 perspective。
        shader = LinearGradient(
            0f, 0f, 0f, height.toFloat(),
            // 前一半保持较透明，让文字还能隐约透出；后三分之一迅速变实，
            // 这样胶囊正下方是干净的，往上才是渐隐
            intArrayOf(
                surface and 0x00FFFFFF,
                surface and 0x66FFFFFF,
                surface or 0xFF000000.toInt(),
            ),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP
        )
        paint.shader = shader
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        shader?.let { canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint) }
    }
}
