package io.legado.app.ui.main.bookshelf.shelf

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import io.legado.app.ui.main.bookshelf.shelf.ShelfEntryFactory.Section
import kotlin.math.abs

/**
 * 作者轨道。
 *
 * 排版：所有相邻作者名之间留同一个间隙，当前那位精确居中。
 * 用「等间隙」而不是「等宽格子」——作者名长短差很多，等宽格子会让短名字显得空、长名字显得挤。
 *
 * 强调：当前项 = 强调色 + 粗体 + 胶囊底 + 抬起 1.5dp；相邻项按距离快速衰减到很淡。
 * 本数不做圆形徽标，只跟在名字后面写成「4本」，读起来自然，也不抢名字。
 */
class ShelfAuthorRail(
    private val density: Float,
    private val scaledDensity: Float,
) {

    /** 轨道高度：一行名字加胶囊的呼吸空间 */
    val height: Float get() = 40f * density

    private val hitRects = ArrayList<FloatArray>()
    private var sections: List<Section> = emptyList()

    /** 内容滚动量（px）：让当前作者正好落在视图正中 */
    private var offset = 0f
    private var ready = false
    private var focusAnim = 0f

    private val pill = RectF()
    private val pillPath = Path()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun submit(list: List<Section>) {
        if (sections.size == list.size && sections.indices.all { sections[it] == list[it] }) return
        sections = list
        ready = false
    }

    fun draw(
        canvas: Canvas,
        width: Float,
        focusStart: Int,
        textPaint: Paint,
        inkColor: Int,
        subColor: Int,
        @Suppress("UNUSED_PARAMETER") accent: Int,
        top: Float,
    ): Boolean {
        hitRects.clear()
        if (sections.isEmpty() || width <= 0f) return false

        val dark = Color.luminance(inkColor) > 0.5f
        val nameSize = 14f * scaledDensity
        val smallSize = 12.2f * scaledDensity
        val countSize = 8.8f * scaledDensity
        val gap = 22f * density
        val countGap = 4f * density

        // 名字宽统一按「强调字号 + 粗体」量：格宽稳定，某格突然加粗也不会左右跳
        textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.textSize = nameSize
        val nameW = FloatArray(sections.size) { textPaint.measureText(sections[it].author) }
        textPaint.typeface = Typeface.DEFAULT
        textPaint.textSize = countSize
        val countW = FloatArray(sections.size) {
            textPaint.measureText(countLabel(sections[it].size))
        }

        val itemW = FloatArray(sections.size) { nameW[it] + countGap + countW[it] }
        val starts = FloatArray(sections.size)
        var acc = 0f
        for (i in sections.indices) {
            starts[i] = acc
            acc += itemW[i] + gap
        }

        val activeIndex = sections.indexOfFirst { it.start == focusStart }
            .let { if (it < 0) 0 else it }
        // 让 activeIndex 这一项的中心对准 width/2
        val target = starts[activeIndex] + itemW[activeIndex] / 2f - width / 2f

        if (!ready) {
            offset = target
            focusAnim = activeIndex.toFloat()
            ready = true
        } else {
            offset += (target - offset) * 0.22f
            focusAnim += (activeIndex - focusAnim) * 0.22f
        }
        if (abs(target - offset) <= 0.5f) offset = target
        if (abs(activeIndex - focusAnim) <= 0.01f) focusAnim = activeIndex.toFloat()
        val moving = abs(target - offset) > 0.5f || abs(activeIndex - focusAnim) > 0.01f

        canvas.save()
        canvas.clipRect(0f, top - 10f * density, width, top + height + 8f * density)

        val cy = top + height * 0.48f
        val pillH = 25f * density
        for (i in sections.indices) {
            val x = starts[i] - offset
            if (x + itemW[i] < -6f * density || x > width + 6f * density) continue
            hitRects.add(floatArrayOf(x, x + itemW[i], sections[i].start.toFloat()))

            val dist = abs(i - focusAnim)
            val focus = (1f - dist).coerceIn(0f, 1f)
            val near = (1f - dist / 1.8f).coerceIn(0f, 1f)
            val lift = focus * 1.5f * density

            // 当前项：一块中性的灰胶囊。
            // 以前用强调色（红）做底，白底上一排粉色药丸，比书还抢眼。
            if (focus > 0.02f) {
                val padX = 10f * density
                pill.set(
                    x - padX, cy - pillH / 2f - lift,
                    x + itemW[i] + padX, cy + pillH / 2f - lift,
                )
                pillPath.reset()
                pillPath.addRoundRect(pill, pillH / 2f, pillH / 2f, Path.Direction.CW)
                paint.color = blend(inkColor, (if (dark) 0.16f else 0.07f) * focus)
                canvas.drawPath(pillPath, paint)
            }

            // 名字
            val bold = focus > 0.5f
            textPaint.typeface = if (bold) {
                Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            } else {
                Typeface.DEFAULT
            }
            textPaint.textSize = if (bold) nameSize else smallSize
            textPaint.color = if (bold) {
                inkColor
            } else {
                blend(subColor, 0.22f + 0.46f * near)
            }
            val baseline = centerBaseline(textPaint, cy - lift)
            canvas.drawText(sections[i].author, x, baseline, textPaint)

            // 本数：名字后面的小字
            textPaint.typeface = Typeface.DEFAULT
            textPaint.textSize = countSize
            textPaint.color = if (bold) {
                blend(subColor, 1f)
            } else {
                blend(subColor, 0.18f + 0.30f * near)
            }
            canvas.drawText(countLabel(sections[i].size), x + nameW[i] + countGap, baseline, textPaint)
        }

        canvas.restore()
        textPaint.typeface = Typeface.DEFAULT
        textPaint.textAlign = Paint.Align.CENTER
        return moving
    }

    fun hitTest(x: Float, y: Float, railTop: Float): Int? {
        if (y < railTop - 10f * density || y > railTop + height + 8f * density) return null
        return hitRects.firstOrNull { x >= it[0] && x <= it[1] }?.get(2)?.toInt()
    }

    private fun countLabel(size: Int): String = size.toString() + "本"

    private fun centerBaseline(paint: Paint, cy: Float): Float {
        val fm = paint.fontMetrics
        return cy - (fm.ascent + fm.descent) / 2f
    }

    private fun blend(color: Int, alpha: Float): Int = Color.argb(
        (255 * alpha.coerceIn(0f, 1f)).toInt(),
        Color.red(color), Color.green(color), Color.blue(color),
    )
}
