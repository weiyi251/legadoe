package io.legado.app.ui.main.bookshelf.shelf

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import com.bumptech.glide.request.target.CustomTarget
import com.bumptech.glide.request.transition.Transition
import io.legado.app.help.glide.ImageLoader
import io.legado.app.lib.theme.accentColor
import io.legado.app.lib.theme.backgroundColor
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 立体书架：一排侧立的书，中间那本被抽出来。
 *
 * 几何照抄轻小说文库的 archive_shelf_geometry.dart / archive_wave.dart：
 *  - 书脊宽 = 宽度 * 0.043（限 14..18dp），书间只留 11dp；
 *  - 封面是 depth = (cover * 0.66, cover * -0.30) 的平行四边形；
 *  - 书脊面、封面、书页顶面共用 origin / front / depth 三个顶点；
 *  - 中间那本按 weight = cos(d / 1.48 * π/2)² 抽出并抬起。
 *
 * 手感照抄 ArchiveScrollSimulation：松手先摩擦滑行，末段三次曲线落到整格。
 */
class ShelfArchiveView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    // ---------- 参考实现常量 ----------
    private val depthX = 0.66f
    private val depthY = -0.30f
    private val poseRadius = 1.48f
    private val spineK = 0.043f
    private val coverK = 0.32f
    private val pullK = 0.84f
    private val rowStepDp = 2.6f
    private val gapDp = 11f

    /** 弧线最多影响到左右各几本，超出就不再往下压，免得压到说明区 */
    private val arcLimit = 3.0f

    /** 书脊书名的行距倍数（相对字号） */
    private val spineLineStep = 1.14f

    /** 书脊书名区距书脊顶端的距离（序号下面） */
    private val spineTextTop = 20f

    /** 书脊书名区距书脊底端留空（底部那条分隔线以下） */
    private val spineTextBottom = 16f

    /** 书脊书名允许的最小字号，再长的名字也不会小到看不见 */
    private val spineMinTextSize = 5.0f

    private val density = resources.displayMetrics.density
    private val scaledDensity = resources.displayMetrics.scaledDensity

    // ---------- 尺寸（px） ----------
    private var spineW = 0f
    private var pitch = 0f
    private var coverW = 0f
    private var coverH = 0f
    private var baseY = 0f
    private var pullDist = 0f
    private var footprint = 0f
    private var rowH = 0f
    private var topOffset = 0f
    private var captionH = 0f
    private var captionGap = 0f
    private var arcDrop = 0f

    /** 底部信息卡：跟随当前居中的那本书 */
    var captionTitle: String = ""
        private set
    var captionSubtitle: String = ""
        private set
    var captionDetail: String = ""
        private set
    var captionProgress: String = ""
        private set
    private var captionProgressValue: Float = -1f
    private var captionSource: String = ""
    private var captionTags: List<String> = emptyList()
    private var captionFinished: Boolean? = null
    private var captionIndex: Int = -1
    private var captionTotal: Int = 0
    private var captionIntro: String = ""

    // ---------- 数据 ----------
    var entries: List<ShelfEntry> = emptyList()
        set(value) {
            val oldSize = field.size
            field = value
            if (value.isEmpty() || oldSize == 0) {
                covers.clear()
                loading.clear()
                failed.clear()
            }
            focus = focus.coerceIn(0f, maxFocus().toFloat())
            invalidate()
        }

    var onEntryClick: ((ShelfEntry) -> Unit)? = null
    var onEntryLongClick: ((ShelfEntry) -> Unit)? = null

    /** 居中项变化（停下后）通知，用来刷新底部说明 */
    var onFocusSettled: ((Int) -> Unit)? = null

    /** 当前居中位置（浮点，单位：本） */
    var focus: Float = 0f
        private set(value) {
            val clamped = value.coerceIn(0f, maxFocus().toFloat())
            if (field == clamped) return
            field = clamped
            invalidate()
        }

    // ---------- 动画 ----------
    private var anim: ValueAnimator? = null
    private var velocityTracker: VelocityTracker? = null
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var dragging = false
    private var moved = 0f
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f

    private val gestureDetector by lazy {
        GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onLongPress(e: MotionEvent) {
                val i = hitIndex(e.x, e.y) ?: return
                entries.getOrNull(i)?.let { onEntryLongClick?.invoke(it) }
            }
        })
    }

    // ---------- 画笔 ----------
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.DEFAULT
        textAlign = Paint.Align.CENTER
    }
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val coverMatrix = Matrix()
    private val values = FloatArray(9)
    private val path = Path()
    private val rectF = RectF()

    // ---------- 封面缓存 ----------
    private val covers = HashMap<String, Bitmap>()
    private val loading = HashSet<String>()
    private val failed = HashSet<String>()

    // ---------- 主题 ----------
    private val isDark: Boolean by lazy {
        Color.luminance(context.backgroundColor) < 0.4f
    }

    /**
     * 正文色自己算，不用 primaryTextColor —— legado 那个在浅色主题下返回的是白色，
     * 画在纸白书脊上就是白字白底。
     */
    private val inkColor: Int by lazy {
        if (isDark) 0xFFF2F2F2.toInt() else 0xFF1F1F1Cu.toInt()
    }
    private val subColor: Int by lazy {
        if (isDark) 0xFF9E9E9Eu.toInt() else 0xFF6E6E68u.toInt()
    }
    private val accent: Int by lazy {
        runCatching { context.accentColor }.getOrDefault(0xFFB03A3Au.toInt())
    }

    init {
        isClickable = true
        isFocusable = true
        setWillNotDraw(false)
    }

    // =====================================================================
    // 尺寸
    // =====================================================================

    private fun computeMetrics(width: Float) {
        spineW = (width * spineK).coerceIn(15f * density, 19f * density)
        pitch = spineW + gapDp * density
        coverW = (width * coverK).coerceIn(92f * density, 122f * density)
        coverH = (coverW - 20f * density) * 166f / 118f + 54f * density
        baseY = -coverW * depthY + coverH * 0.42f + 10f * density
        pullDist = coverW * pullK
        footprint = spineW + coverW * depthX
        // 两侧的书沿弧线朝下排开，最低的那本比中间低这么多，说明区必须让开
        arcDrop = arcLimit * rowStepDp * density + arcLimit * arcLimit * 0.55f * density
        captionH = 186f * density
        captionGap = 14f * density
        rowH = authorRail.height + railGap + baseY + coverH + arcDrop + captionGap + captionH
    }

    /** 作者轨道与书之间的呼吸空间 */
    private val railGap = 6f * density

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec).coerceAtLeast(1)
        val hMode = MeasureSpec.getMode(heightMeasureSpec)
        computeMetrics(w.toFloat())
        val height = if (hMode == MeasureSpec.UNSPECIFIED) {
            rowH.roundToInt()
        } else {
            MeasureSpec.getSize(heightMeasureSpec).coerceAtLeast(1)
        }
        topOffset = shelfTop(height.toFloat())
        setMeasuredDimension(w, height)
    }

    /**
     * 整排书往上靠：作者轨道只留一点点呼吸空间，
     * 多出来的空白全部沉到底部说明之后，中段不再出现大片空档。
     */
    private fun shelfTop(height: Float): Float {
        val spare = height - rowH
        if (spare <= 0f) return 4f * density
        return min(spare * 0.26f, 24f * density)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        computeMetrics(w.toFloat())
        topOffset = shelfTop(h.toFloat())
    }

    private fun maxFocus(): Int = max(0, entries.size - 1)

    private val startX: Float
        get() = width / 2f - footprint / 2f + pullDist * depthX

    // =====================================================================
    // 运动学
    // =====================================================================

    private fun weightOf(slot: Float): Float {
        val d = abs(slot - focus)
        if (d >= poseRadius) return 0f
        val v = cos(d / poseRadius * Math.PI.toFloat() / 2f)
        return v * v
    }

    private fun pullOf(w: Float): Float = pullDist * w * (1.24f - 0.24f * w)

    private fun liftOf(w: Float): Float = w * w * (3f - 2f * w)

    private fun bookX(slot: Float): Float {
        val w = weightOf(slot)
        return startX + (slot - focus) * pitch - pullOf(w) * depthX
    }

    private fun bookY(slot: Float): Float {
        val w = weightOf(slot)
        val d = slot - focus
        val c = d.coerceIn(-arcLimit, arcLimit)
        val rail = c * rowStepDp * density + c * c * 0.55f * density
        return booksTop + rail + baseY - pullOf(w) * depthY - coverH * 0.60f * liftOf(w)
    }

    // =====================================================================
    // 绘制
    // =====================================================================

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (entries.isEmpty() || pitch <= 0f) return
        requestCovers()

        // 只画视口附近的几本，几百本时也不会掉帧
        val span = (width / pitch).toInt() + 4
        val first = (floor(focus).toInt() - span).coerceAtLeast(0)
        val last = (floor(focus).toInt() + span).coerceAtMost(entries.size - 1)
        for (slot in first..last) drawFloor(canvas, slot)
        for (slot in first..last) drawBook(canvas, slot)
        if (drawAuthorRail(canvas)) postInvalidateOnAnimation()
        drawEdgeFades(canvas)
        drawCaptionScrim(canvas)
        drawCaptionDivider(canvas)
        drawCaption(canvas)
    }

    /** 作者段浮标的数据来源由外部提供 */
    private val authorRail = ShelfAuthorRail(density, scaledDensity)

    /** 作者轨道数据；外部提交条目后一起设置 */
    fun setSections(list: List<ShelfEntryFactory.Section>) {
        authorRail.submit(list)
        sectionStarts = list
        invalidate()
    }

    private var sectionStarts: List<ShelfEntryFactory.Section> = emptyList()

    private val sectionRailY: Float
        get() = topOffset

    /** 焦点所在的作者段起点 */
    private fun currentSectionStart(): Int =
        sectionStarts.lastOrNull { it.start <= currentIndex() }?.start ?: 0

    private fun drawAuthorRail(canvas: Canvas): Boolean {
        return authorRail.draw(
            canvas, width.toFloat(), currentSectionStart(), textPaint,
            inkColor, subColor, accent, sectionRailY,
        )
    }

    /** 书架整排的顶部（作者轨道下方） */
    private val booksTop: Float
        get() = topOffset + authorRail.height + railGap

    /**
     * 左右边缘淡出：最外侧的书用背景色渐隐，不再硬生生被裁断。
     * 用一个很窄的横向渐变盖住边缘即可，比 canvas.saveLayer 便宜。
     */
    private fun drawEdgeFades(canvas: Canvas) {
        val fadeRatio = 0.12f
        val w = width * fadeRatio
        if (w <= 0f) return
        val bg = context.backgroundColor
        val top = topOffset + authorRail.height * 0.5f
        val bottom = captionTop

        fillPaint.shader = LinearGradient(
            0f, 0f, w, 0f,
            bg, withAlpha(bg, 0f), Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, top, w, bottom, fillPaint)

        fillPaint.shader = LinearGradient(
            width.toFloat(), 0f, width - w, 0f,
            bg, withAlpha(bg, 0f), Shader.TileMode.CLAMP
        )
        canvas.drawRect(width - w, top, width.toFloat(), bottom, fillPaint)
        fillPaint.shader = null
    }

    /**
     * 说明区的起始 y：中间那本书的底边 → 弧线最低点 → 留一点缝。
     * 不把弧线算进来，两边的书就会压到书名上。
     */
    private val captionTop: Float
        get() = booksTop + baseY + coverH + arcDrop + captionGap

    /**
     * 说明区顶上蒙一层从透明到背景色的渐变。
     * 两侧弧线最低那本会垂到说明区上方，有了这层渐变，书名永远压在最上层、看得清。
     */
    private fun drawCaptionScrim(canvas: Canvas) {
        val top = captionTop - 26f * density
        if (top >= height) return
        val bg = context.backgroundColor
        fillPaint.shader = LinearGradient(
            0f, top, 0f, captionTop + 4f * density,
            withAlpha(bg, 0f), bg, Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, top, width.toFloat(), captionTop + 4f * density, fillPaint)
        fillPaint.shader = null
    }

    /** 书架与说明区之间一条极淡的分隔线，带中间深、两端消失的渐变 */
    private fun drawCaptionDivider(canvas: Canvas) {
        val y = captionTop - 9f * density
        val pad = width * 0.20f
        fillPaint.shader = LinearGradient(
            pad, y, width - pad, y,
            withAlpha(inkColor, 0f), withAlpha(inkColor, 0.09f), Shader.TileMode.CLAMP
        )
        canvas.drawRect(pad, y, width - pad, y + density, fillPaint)
        fillPaint.shader = null
    }

    private fun drawCaption(canvas: Canvas) {
        if (captionTitle.isEmpty()) return
        val cx = width / 2f
        val padH = 24f * density
        val maxW = width - padH * 2f
        var y = captionTop
        textPaint.textAlign = Paint.Align.CENTER

        // ---- 序号 / 总数 ----
        if (captionTotal > 0) {
            textPaint.textSize = 9f * scaledDensity
            textPaint.color = withAlpha(subColor, 0.75f)
            canvas.drawText(
                (captionIndex + 1).toString().padStart(2, '0') + " / " +
                    captionTotal.toString().padStart(2, '0'),
                cx, topBaseline(y), textPaint
            )
            y += 13f * density
        }

        // ---- 书名 ----
        textPaint.textSize = 18f * scaledDensity
        textPaint.color = inkColor
        textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        canvas.drawText(ellipsize(captionTitle, maxW), cx, topBaseline(y), textPaint)
        textPaint.typeface = Typeface.DEFAULT
        y += 23f * density

        // ---- 作者 · 来源 · 连载状态 ----
        val metaLine = buildList {
            if (captionSubtitle.isNotEmpty()) add(captionSubtitle)
            if (captionSource.isNotEmpty()) add(captionSource)
            captionFinished?.let { add(if (it) "已完结" else "连载中") }
        }.joinToString("   ·   ")
        if (metaLine.isNotEmpty()) {
            textPaint.textSize = 12f * scaledDensity
            textPaint.color = finiteSubColor(captionFinished)
            canvas.drawText(ellipsize(metaLine, maxW), cx, topBaseline(y), textPaint)
            y += 18f * density
        }

        // ---- 标签胶囊 ----
        if (captionTags.isNotEmpty()) {
            y = drawTagChips(canvas, cx, y, maxW) + 7f * density
        }

        // ---- 最新章节 ----
        if (captionDetail.isNotEmpty()) {
            textPaint.textSize = 11.5f * scaledDensity
            textPaint.color = withAlpha(inkColor, 0.62f)
            canvas.drawText(ellipsize(captionDetail, maxW), cx, topBaseline(y), textPaint)
            y += 16f * density
        }

        // ---- 进度条 + 进度文字 ----
        if (captionProgress.isNotEmpty()) {
            if (captionProgressValue >= 0f) {
                val barW = min(maxW, 190f * density)
                val left = cx - barW / 2f
                val barH = 2.5f * density
                rectF.set(left, y, left + barW, y + barH)
                fillPaint.color = withAlpha(inkColor, 0.08f)
                canvas.drawRoundRect(rectF, barH / 2f, barH / 2f, fillPaint)
                val filled = barW * captionProgressValue.coerceIn(0f, 1f)
                if (filled > 0f) {
                    rectF.set(left, y, left + filled, y + barH)
                    fillPaint.color = accent
                    canvas.drawRoundRect(rectF, barH / 2f, barH / 2f, fillPaint)
                }
                y += barH + 6f * density
            }
            textPaint.textSize = 11f * scaledDensity
            textPaint.color = subColor
            canvas.drawText(captionProgress, cx, topBaseline(y), textPaint)
            y += 17f * density
        }

        // ---- 简介 ----
        if (captionIntro.isNotEmpty()) {
            textPaint.textSize = 11f * scaledDensity
            textPaint.color = withAlpha(inkColor, 0.46f)
            wrapText(captionIntro, maxW, 3).forEach { line ->
                canvas.drawText(line, cx, topBaseline(y), textPaint)
                y += 15.5f * density
            }
        }
    }

    /** 按宽度折行，最多 [maxLines] 行，超出补省略号 */
    private fun wrapText(text: String, maxWidth: Float, maxLines: Int): List<String> {
        if (text.isEmpty()) return emptyList()
        val out = ArrayList<String>(maxLines)
        var start = 0
        while (start < text.length && out.size < maxLines) {
            var end = start + 1
            while (end <= text.length && textPaint.measureText(text, start, end) <= maxWidth) {
                end++
            }
            end = (end - 1).coerceAtLeast(start + 1).coerceAtMost(text.length)
            var line = text.substring(start, end)
            start = end
            if (out.size == maxLines - 1 && start < text.length) {
                line = line.dropLast(1) + "…"
                start = text.length
            }
            out.add(line)
        }
        return out
    }

    /** 一排居中的标签胶囊，返回下一行的 y */
    private fun drawTagChips(canvas: Canvas, cx: Float, top: Float, maxW: Float): Float {
        val chipH = 20f * density
        val gap = 6f * density
        val padH = 9f * density
        textPaint.textSize = 10.5f * scaledDensity
        textPaint.textAlign = Paint.Align.LEFT

        // 先量总宽，超了就只画第一个
        val widths = captionTags.map { textPaint.measureText(it) + padH * 2 }
        var total = widths.sum() + gap * (widths.size - 1)
        var count = widths.size
        while (count > 1 && total > maxW) {
            count--
            total = widths.take(count).sum() + gap * (count - 1)
        }

        var x = cx - total / 2f
        for (i in 0 until count) {
            val w = widths[i]
            rectF.set(x, top, x + w, top + chipH)
            fillPaint.color = withAlpha(accent, if (isDark) 0.20f else 0.10f)
            canvas.drawRoundRect(rectF, chipH / 2f, chipH / 2f, fillPaint)
            strokePaint.color = withAlpha(accent, if (isDark) 0.34f else 0.20f)
            strokePaint.strokeWidth = density
            canvas.drawRoundRect(rectF, chipH / 2f, chipH / 2f, strokePaint)
            textPaint.color = accent
            canvas.drawText(
                captionTags[i], x + padH,
                centerBaseline(top + chipH / 2f), textPaint
            )
            x += w + gap
        }
        textPaint.textAlign = Paint.Align.CENTER
        return top + chipH
    }

    /** 连载状态用强调色强调一下，其它情况用次要色 */
    private fun finiteSubColor(finished: Boolean?): Int =
        if (finished == true) accent else subColor

    /** Canvas.drawText 不会自动省略，这里按宽度截断加省略号 */
    private fun ellipsize(text: String, maxWidth: Float): String {
        if (text.isEmpty()) return text
        if (textPaint.measureText(text) <= maxWidth) return text
        val ellipsis = "…"
        var end = text.length
        while (end > 0 && textPaint.measureText(text, 0, end) + textPaint.measureText(ellipsis) > maxWidth) {
            end--
        }
        return if (end <= 0) ellipsis else text.substring(0, end) + ellipsis
    }

    /** 更新底部信息卡（跟随当前居中的书） */
    fun updateCaption(entry: ShelfEntry?) {
        val index = currentIndex()
        val intro = entry?.intro.orEmpty()
        val title = entry?.title.orEmpty()
        val subtitle = entry?.subtitle.orEmpty()
        val detail = entry?.detail.orEmpty()
        val progress = entry?.progressLabel.orEmpty()
        val value = entry?.progress ?: -1f
        val source = entry?.source.orEmpty()
        val tags = entry?.tags.orEmpty()
        val finished = entry?.finished
        val total = entries.size
        if (captionTitle == title && captionSubtitle == subtitle &&
            captionDetail == detail && captionProgress == progress &&
            captionProgressValue == value && captionSource == source &&
            captionTags == tags && captionFinished == finished &&
            captionIndex == index && captionTotal == total && captionIntro == intro
        ) {
            return
        }
        captionTitle = title
        captionSubtitle = subtitle
        captionDetail = detail
        captionProgress = progress
        captionProgressValue = value
        captionSource = source
        captionTags = tags
        captionFinished = finished
        captionIndex = index
        captionTotal = total
        captionIntro = intro
        invalidate()
    }

    /** 外部只需要知道居中的是哪本 */
    fun captionEntry(): ShelfEntry? = entries.getOrNull(currentIndex())

    private fun drawFloor(canvas: Canvas, slot: Int) {
        val baseX = bookX(slot.toFloat())
        if (baseX > width + footprint || baseX < -footprint * 2f) return
        val cx = baseX + spineW * 0.5f + coverW * depthX * 0.5f
        val cy = bookY(slot.toFloat()) + coverH + coverW * depthY * 0.5f
        val rx = footprint * 0.60f
        val ry = coverW * 0.10f
        if (rx <= 0f) return
        val floorColor = if (isDark) 0xFFF6F6F6.toInt() else 0xFF8A806B.toInt()
        val strength = if (isDark) 0.07f else 0.16f
        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(1f, ry / rx)
        fillPaint.shader = RadialGradient(
            0f, 0f, rx,
            intArrayOf(
                withAlpha(floorColor, strength),
                withAlpha(floorColor, strength * 0.45f),
                withAlpha(floorColor, 0f),
            ),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(0f, 0f, rx, fillPaint)
        fillPaint.shader = null
        canvas.restore()
    }

    private fun drawBook(canvas: Canvas, slot: Int) {
        val entry = entries.getOrNull(slot) ?: return
        val index = slot
        val ox = bookX(slot.toFloat())
        val oy = bookY(slot.toFloat())
        if (ox > width + footprint + 40f || ox < -footprint - 40f) return

        val fX = spineW
        val fY = spineW * 0.10f
        val dX = coverW * depthX
        val dY = coverW * depthY

        // ---- 封面（平行四边形）----
        drawCoverSheen(canvas, ox, oy, fX, fY, dX, dY, coverH)

        canvas.save()
        // 参考实现：setEntry(0,0)=depthX 缩放、setEntry(1,0)=depthY 斜切。
        // 两者都是比例，不是像素，错填成像素会让封面被拉出屏幕。
        values[Matrix.MSCALE_X] = depthX
        values[Matrix.MSKEW_X] = 0f
        values[Matrix.MTRANS_X] = ox + fX
        values[Matrix.MSKEW_Y] = depthY
        values[Matrix.MSCALE_Y] = 1f
        values[Matrix.MTRANS_Y] = oy + fY
        values[Matrix.MPERSP_0] = 0f
        values[Matrix.MPERSP_1] = 0f
        values[Matrix.MPERSP_2] = 1f
        coverMatrix.setValues(values)
        canvas.concat(coverMatrix)
        drawCover(canvas, entry, index)
        drawCoverBadges(canvas, entry)
        canvas.restore()

        // ---- 顶面：与书脊、封面共边 ----
        path.reset()
        path.moveTo(ox, oy)
        path.lineTo(ox + fX, oy + fY)
        path.lineTo(ox + fX + dX, oy + fY + dY)
        path.lineTo(ox + dX, oy + dY)
        path.close()
        fillPaint.shader = LinearGradient(
            ox, oy, ox + dX, oy + dY,
            if (isDark) 0xFF454545.toInt() else 0xFFDED9CB.toInt(),
            if (isDark) 0xFF383838.toInt() else 0xFFFBF9F3.toInt(),
            Shader.TileMode.CLAMP,
        )
        canvas.drawPath(path, fillPaint)
        fillPaint.shader = null
        strokePaint.color = if (isDark) 0xFF6E6E6E.toInt() else 0xFFA39D8C.toInt()
        strokePaint.strokeWidth = 0.7f * density
        canvas.drawPath(path, strokePaint)

        // 书页叠层
        strokePaint.color = if (isDark) 0xFF4C4C4C.toInt() else 0xFFCFCABC.toInt()
        strokePaint.strokeWidth = 0.9f * density
        for (i in 1..3) {
            val f = i / 4f
            canvas.drawLine(
                ox + fX * f, oy + fY * f,
                ox + fX * f + dX, oy + fY * f + dY,
                strokePaint,
            )
        }
        strokePaint.color = if (isDark) 0xFF6E6E6E.toInt() else 0xFFA39D8C.toInt()
        strokePaint.strokeWidth = 0.7f * density
        canvas.drawLine(ox, oy, ox + fX, oy + fY, strokePaint)

        // ---- 书脊面 ----
        path.reset()
        path.moveTo(ox, oy)
        path.lineTo(ox + fX, oy + fY)
        path.lineTo(ox + fX, oy + fY + coverH)
        path.lineTo(ox, oy + coverH)
        path.close()
        fillPaint.color = if (isDark) 0xFF343434.toInt() else 0xFFF1EFE8.toInt()
        canvas.drawPath(path, fillPaint)
        strokePaint.color = if (isDark) 0xFF6E6E6E.toInt() else 0xFFA39D8C.toInt()
        strokePaint.strokeWidth = 0.9f * density
        canvas.drawLine(ox, oy, ox, oy + coverH, strokePaint)

        drawSpineSheen(canvas, ox, oy)
        drawSpineText(canvas, entry, index, ox, oy)

        drawCoverEdgeShade(canvas, ox, oy, fX, fY, dX, dY, coverH)

        // 脊 / 面压痕
        strokePaint.color = if (isDark) 0xFF525252.toInt() else 0xFFC9C3B3.toInt()
        strokePaint.strokeWidth = density
        canvas.drawLine(ox + fX, oy + fY, ox + fX, oy + fY + coverH, strokePaint)
    }

    private fun drawSpineText(canvas: Canvas, entry: ShelfEntry, index: Int, ox: Float, oy: Float) {
        val cx = ox + spineW / 2f
        textPaint.textAlign = Paint.Align.CENTER

        textPaint.color = withAlpha(inkColor, 0.55f)
        textPaint.textSize = 7.5f * scaledDensity
        canvas.drawText(
            (index + 1).toString().padStart(2, '0'),
            cx, centerBaseline(oy + 11f * density), textPaint
        )

        val chars = entry.title
        if (chars.isEmpty()) return
        // 书脊只有十几 dp 宽，字号跟着宽度走，最多 8.6sp
        val preferred = min(spineW / density * 0.62f, 8.6f) * scaledDensity
        // 书名长短差别很大（「剑来」两个字、「魔兽剑圣异界纵横」八个字），
        // 书脊高度固定，所以按字数反算字号：能站得下的最大字号。
        // 以前固定取前 6 个字，长名字就被截断在书脊上看不全。
        val top = oy + spineTextTop * density
        val bottom = oy + coverH - spineTextBottom * density
        val room = (bottom - top).coerceAtLeast(preferred)
        val size = (room / (chars.length * spineLineStep)).coerceIn(
            spineMinTextSize * scaledDensity, preferred
        )
        textPaint.color = inkColor
        textPaint.textSize = size
        val step = size * spineLineStep
        val block = (chars.length - 1) * step
        val y0 = top + (room - block) / 2f
        chars.forEachIndexed { i, c ->
            canvas.drawText(c.toString(), cx, centerBaseline(y0 + i * step), textPaint)
        }

        // 书脊底部一小段分隔线，比圆点干净
        strokePaint.color = withAlpha(inkColor, 0.28f)
        strokePaint.strokeWidth = density
        canvas.drawLine(
            ox + spineW * 0.26f, oy + coverH - 12f * density,
            ox + spineW * 0.74f, oy + coverH - 12f * density, strokePaint
        )
    }

    /**
     * 封面的边缘压暗：靠外的那条边加一道很窄的暗部，
     * 让封面从书脊往外收进书堆里，而不是平平地贴在上面。
     */
    private fun drawCoverEdgeShade(
        canvas: Canvas, ox: Float, oy: Float,
        fX: Float, fY: Float, dX: Float, dY: Float, h: Float,
    ) {
        // 封面外缘一条竖线，靠近底边时略宽（近处更实）
        val x0 = ox + fX + dX
        val y0 = oy + fY + dY
        fillPaint.shader = LinearGradient(
            x0, 0f, x0 - 10f * density, 0f,
            withAlpha(0x000000, if (isDark) 0.30f else 0.10f),
            withAlpha(0x000000, 0f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(x0 - 10f * density, y0, x0, y0 + h, fillPaint)
        fillPaint.shader = null

        // 封面底边压一道，书脚更稳
        fillPaint.shader = LinearGradient(
            0f, y0 + h, 0f, y0 + h - 8f * density,
            withAlpha(0x000000, if (isDark) 0.26f else 0.09f),
            withAlpha(0x000000, 0f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(ox + fX, y0 + h - 8f * density, x0, y0 + h, fillPaint)
        fillPaint.shader = null
    }

    /** 书脊上的一道竖光：靠中间偏左最亮，两边压暗，书脊才有圆柱感 */
    private fun drawSpineSheen(canvas: Canvas, ox: Float, oy: Float) {
        fillPaint.shader = LinearGradient(
            ox, 0f, ox + spineW, 0f,
            intArrayOf(
                withAlpha(0x000000, if (isDark) 0.20f else 0.05f),
                withAlpha(0xFFFFFF, if (isDark) 0.06f else 0.30f),
                withAlpha(0x000000, if (isDark) 0.24f else 0.07f),
            ),
            floatArrayOf(0f, 0.34f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(ox, oy, ox + spineW, oy + coverH, fillPaint)
        fillPaint.shader = null
    }

    /** 封面上的斜向高光：从书脊侧淡淡压到封面靠外的边，书才有厚度感 */
    private fun drawCoverSheen(
        canvas: Canvas, ox: Float, oy: Float,
        fX: Float, fY: Float, dX: Float, dY: Float, h: Float,
    ) {
        val top0 = fY
        val top1 = fY + dY
        path.reset()
        path.moveTo(ox + fX, oy + top0)
        path.lineTo(ox + fX + dX, oy + top1)
        path.lineTo(ox + fX + dX, oy + top1 + h)
        path.lineTo(ox + fX, oy + top0 + h)
        path.close()
        fillPaint.shader = LinearGradient(
            ox + fX, oy, ox + fX + dX * 0.55f, oy + dY * 0.55f,
            withAlpha(0xFFFFFFFF.toInt(), if (isDark) 0.05f else 0.10f),
            withAlpha(0xFFFFFFFF.toInt(), 0f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawPath(path, fillPaint)
        fillPaint.shader = null
    }

    private fun drawCover(canvas: Canvas, entry: ShelfEntry, index: Int) {
        val bmp = covers[entry.key]
        if (bmp != null && !bmp.isRecycled) {
            rectF.set(0f, 0f, coverW, coverH)
            canvas.drawBitmap(bmp, null, rectF, bitmapPaint)
            drawCoverChrome(canvas, index)
            return
        }

        fillPaint.color = if (isDark) 0xFF2B2B2B.toInt() else 0xFFFFFFFF.toInt()
        canvas.drawRect(0f, 0f, coverW, coverH, fillPaint)

        val pl = coverW * 0.135f
        val pr = coverW * 0.085f
        val pt = coverH * 0.075f
        val pb = coverH * 0.105f
        val aw = coverW - pl - pr
        val ah = coverH - pt - pb
        if (aw <= 0f || ah <= 0f) return

        val seed = (abs(entry.key.hashCode()) % ART.size)
        val art = ART[seed]
        fillPaint.shader = LinearGradient(
            pl, pt, pl + aw, pt + ah, art[0], art[1], Shader.TileMode.CLAMP
        )
        canvas.drawRect(pl, pt, pl + aw, pt + ah, fillPaint)
        fillPaint.shader = null

        strokePaint.color = withAlpha(0xFFFFFFFF.toInt(), 0.16f)
        strokePaint.strokeWidth = density
        canvas.drawRect(
            pl + 11f * density, pt + 11f * density,
            pl + aw - 11f * density, pt + ah - 11f * density, strokePaint
        )

        textPaint.textAlign = Paint.Align.CENTER
        textPaint.color = withAlpha(0xFFFFFFFF.toInt(), 0.97f)
        val preferred = min(coverW * 0.20f, 24f * density)
        // 封面竖排书名同样按字数反算字号，长书名整条都留在封面上
        val chars = entry.title
        if (chars.isNotEmpty()) {
            val room = ah * 0.86f
            val size = (room / (chars.length * 1.06f))
                .coerceIn(10f * density, preferred)
            textPaint.textSize = size
            val step = size * 1.06f
            val y0 = pt + ah * 0.5f - (chars.length - 1) * step / 2f
            chars.forEachIndexed { i, c ->
                canvas.drawText(
                    c.toString(), pl + aw * 0.34f,
                    centerBaseline(y0 + i * step), textPaint
                )
            }
        }

        drawCoverChrome(canvas, index)
    }

    private fun drawCoverBadges(canvas: Canvas, entry: ShelfEntry) {
        // 阅读进度：封面底边一条细线
        val progress = entry.progress
        if (progress >= 0f) {
            fillPaint.color = withAlpha(inkColor, 0.16f)
            canvas.drawRect(0f, coverH - 3f * density, coverW, coverH, fillPaint)
            fillPaint.color = accent
            canvas.drawRect(0f, coverH - 3f * density, coverW * progress.coerceIn(0f, 1f), coverH, fillPaint)
        }
        // 未读数：右上角胶囊
        val unread = entry.unread
        if (unread > 0) {
            val label = if (unread > 99) "99+" else unread.toString()
            textPaint.textSize = 9f * scaledDensity
            textPaint.textAlign = Paint.Align.LEFT
            val tw = textPaint.measureText(label)
            val padH = 4f * density
            val bh = 13f * density
            val bw = tw + padH * 2
            val right = coverW - 6f * density
            val left = right - bw
            val top = 6f * density
            rectF.set(left, top, right, top + bh)
            fillPaint.color = if (entry.highlightUnread) accent else withAlpha(inkColor, 0.72f)
            canvas.drawRoundRect(rectF, bh / 2f, bh / 2f, fillPaint)
            textPaint.color = 0xFFFFFFFF.toInt()
            canvas.drawText(label, left + padH, centerBaseline(top + bh / 2f), textPaint)
        }
    }

    private fun drawCoverChrome(canvas: Canvas, index: Int) {
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.textSize = 6.4f * scaledDensity
        textPaint.color = withAlpha(inkColor, 0.55f)
        canvas.drawText(
            "NO." + (index + 1).toString().padStart(3, '0'),
            9f * density, topBaseline(6f * density), textPaint
        )
        canvas.drawText(
            "WK-" + (index + 1).toString().padStart(5, '0'),
            9f * density, bottomBaseline(coverH - 7f * density), textPaint
        )
    }

    // =====================================================================
    // 封面加载
    // =====================================================================

    private fun requestCovers() {
        if (coverW <= 0f || entries.isEmpty()) return
        val w = coverW.roundToInt().coerceAtLeast(1)
        val h = coverH.roundToInt().coerceAtLeast(1)
        val center = focus.roundToInt()
        val first = (center - 3).coerceAtLeast(0)
        val last = (center + 4).coerceAtMost(entries.size - 1)
        if (first > last) return
        for (i in first..last) {
            val entry = entries[i]
            if (covers.containsKey(entry.key) || loading.contains(entry.key) || failed.contains(entry.key)) {
                continue
            }
            val p = entry.coverPath
            if (p.isNullOrEmpty()) {
                failed.add(entry.key)
                continue
            }
            loading.add(entry.key)
            ImageLoader.loadBitmap(context, p, entry.coverOrigin)
                .override(w, h)
                .into(object : CustomTarget<Bitmap>(w, h) {
                    override fun onResourceReady(
                        resource: Bitmap,
                        transition: Transition<in Bitmap>?,
                    ) {
                        covers[entry.key] = resource
                        loading.remove(entry.key)
                        invalidate()
                    }

                    override fun onLoadFailed(errorDrawable: Drawable?) {
                        loading.remove(entry.key)
                        failed.add(entry.key)
                    }

                    override fun onLoadCleared(placeholder: Drawable?) {
                        loading.remove(entry.key)
                    }
                })
        }
    }

    // =====================================================================
    // 触摸
    // =====================================================================

    override fun onTouchEvent(event: MotionEvent): Boolean {
        gestureDetector.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                stopAnim()
                dragging = true
                moved = 0f
                downX = event.x
                downY = event.y
                lastX = event.x
                val vt = velocityTracker ?: VelocityTracker.obtain().also { velocityTracker = it }
                vt.clear()
                vt.addMovement(event)
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (!dragging) return false
                velocityTracker?.addMovement(event)
                val dx = event.x - lastX
                lastX = event.x
                moved += abs(dx)
                if (moved < touchSlop && abs(event.y - downY) > touchSlop * 1.5f) {
                    dragging = false
                    parent?.requestDisallowInterceptTouchEvent(false)
                    return false
                }
                focus = focus - dx / pitch
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!dragging) return false
                dragging = false
                parent?.requestDisallowInterceptTouchEvent(false)
                velocityTracker?.addMovement(event)
                velocityTracker?.computeCurrentVelocity(1000)
                val vx = -(velocityTracker?.xVelocity ?: 0f)

                if (moved < touchSlop && event.actionMasked == MotionEvent.ACTION_UP) {
                    // 先看是不是点在作者轨道上
                    val sectionStart = authorRail.hitTest(
                        event.x, event.y, sectionRailY
                    )
                    if (sectionStart != null) {
                        animateTo(sectionStart.toFloat())
                        return true
                    }
                    val i = hitIndex(event.x, event.y)
                    if (i != null) {
                        val entry = entries.getOrNull(i)
                        if (entry != null) {
                            if (i == focus.roundToInt()) {
                                onEntryClick?.invoke(entry)
                            } else {
                                animateTo(i.toFloat())
                            }
                            return true
                        }
                    }
                }
                flingTo(vx)
                return true
            }
        }
        return true
    }

    /** 命中：从右往左找，先命中的是被压在下面的那一本 */
    private fun hitIndex(px: Float, py: Float): Int? {
        if (entries.isEmpty()) return null
        val span = (width / pitch).toInt() + 4
        val last = (floor(focus).toInt() + span).coerceAtMost(entries.size - 1)
        val first = (floor(focus).toInt() - span).coerceAtLeast(0)
        for (slot in last downTo first) {
            val ox = bookX(slot.toFloat())
            val oy = bookY(slot.toFloat())
            val fX = spineW
            val fY = spineW * 0.10f
            val dX = coverW * depthX
            val dY = coverW * depthY
            val lx = px - ox
            val ly = py - oy

            // 书脊：0..fX 的竖直条
            if (lx >= 0f && lx <= fX && ly >= fY * (lx / fX) &&
                ly <= fY * (lx / fX) + coverH
            ) {
                return slot
            }

            // 封面：沿进深方向斜切，u 是封面上的横向比例
            if (dX > 0.001f) {
                val u = (lx - fX) / dX
                if (u >= 0f && u <= 1f) {
                    val top = fY + u * dY
                    if (ly >= top && ly <= top + coverH) return slot
                    // 顶面：封面顶边往上露出的那段
                    if (ly >= top - fY * (1f - u) - 0.5f && ly < top) return slot
                }
            }
        }
        return null
    }

    // =====================================================================
    // 动量 → 吸附（ArchiveScrollSimulation）
    // =====================================================================

    private fun flingTo(velocity: Float) {
        if (entries.isEmpty()) return
        val dragRate = 4.4f
        val omega = 12f
        val minVelocity = 50f * density
        val p0 = focus * pitch
        val speed = abs(velocity)
        val directional = speed >= minVelocity
        val v = if (directional) velocity else 0f

        var target = ((p0 + v / dragRate) / pitch).roundToInt() * pitch
        if (directional && (target - p0) * (if (v > 0) 1f else -1f) < speed / omega) {
            val runway = p0 + v / omega
            target = (if (v > 0) ceil(runway / pitch) else floor(runway / pitch)) * pitch
        }
        target = target.coerceIn(0f, maxFocus() * pitch)

        if (!directional || speed < 400f * density) {
            animateTo(target / pitch)
            return
        }

        val handoffSpeed = pitch * 4f
        val coastDuration = if (speed > handoffSpeed) {
            (kotlin.math.ln(speed / handoffSpeed) / dragRate)
        } else 0f
        val coastX = { t: Float -> p0 + v * (1f - kotlin.math.exp(-dragRate * t)) / dragRate }
        val handoffPos = coastX(coastDuration)
        val handoffVelocity = v * kotlin.math.exp(-dragRate * coastDuration)
        val landingDuration = if (abs(handoffVelocity) > 1f) {
            (3f * (target - handoffPos) / handoffVelocity).coerceIn(0.06f, 1.2f)
        } else 0.06f
        val total = (coastDuration + landingDuration).coerceIn(0.10f, 1.6f)

        stopAnim()
        val targetFocus = target / pitch
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = (total * 1000f).toLong()
            addUpdateListener { a ->
                val elapsed = (a.animatedValue as Float) * total
                val x = if (elapsed <= coastDuration) {
                    coastX(elapsed)
                } else {
                    val remaining = ((1f - (elapsed - coastDuration) / landingDuration)).coerceIn(0f, 1f)
                    target - (target - handoffPos) * remaining * remaining * remaining
                }
                focus = x / pitch
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    focus = targetFocus
                    onFocusSettled?.invoke(currentIndex())
                }
            })
            start()
        }
    }

    private fun animateTo(target: Float) {
        stopAnim()
        val from = focus
        val to = target.coerceIn(0f, maxFocus().toFloat())
        if (abs(to - from) < 0.001f) {
            focus = to
            return
        }
        val duration = (220 + abs(to - from) * 240).toLong().coerceIn(220L, 640L)
        anim = ValueAnimator.ofFloat(from, to).apply {
            this.duration = duration
            interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener { a -> focus = a.animatedValue as Float }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    onFocusSettled?.invoke(currentIndex())
                }
            })
            start()
        }
    }

    private fun stopAnim() {
        anim?.cancel()
        anim = null
    }

    // =====================================================================
    // 对外
    // =====================================================================

    fun scrollTo(index: Int, smooth: Boolean = true) {
        val t = index.coerceIn(0, maxFocus()).toFloat()
        if (smooth) animateTo(t) else {
            stopAnim()
            focus = t
        }
    }

    fun currentIndex(): Int = focus.roundToInt()

    fun contains(entry: ShelfEntry): Boolean = entries.any { it.key == entry.key }

    // =====================================================================
    // 工具
    // =====================================================================

    /** Paint 没有 textBaseline，这里用字体度量换算 */
    private fun centerBaseline(y: Float): Float {
        val fm = textPaint.fontMetrics
        return y - (fm.ascent + fm.descent) / 2f
    }

    private fun topBaseline(y: Float): Float = y - textPaint.fontMetrics.ascent

    private fun bottomBaseline(y: Float): Float = y - textPaint.fontMetrics.descent

    private fun withAlpha(color: Int, alpha: Float): Int = Color.argb(
        (255 * alpha.coerceIn(0f, 1f)).toInt(),
        Color.red(color), Color.green(color), Color.blue(color),
    )

    companion object {
        private val ART = arrayOf(
            intArrayOf(0xFF2B332Fu.toInt(), 0xFF7A2E29u.toInt()),
            intArrayOf(0xFF121A22u.toInt(), 0xFF3E5346u.toInt()),
            intArrayOf(0xFF20304Au.toInt(), 0xFF5C7FA0u.toInt()),
            intArrayOf(0xFF2B2319u.toInt(), 0xFF775A38u.toInt()),
            intArrayOf(0xFF1A2924u.toInt(), 0xFF4C7560u.toInt()),
            intArrayOf(0xFF2E1F30u.toInt(), 0xFF6B4570u.toInt()),
        )
    }
}
