package com.personalization.ui.popups

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.AppCompatImageView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.resource.bitmap.DownsampleStrategy
import com.personalization.popups.PopupV3Specs
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Карусель попапа (`slide`, DEV-4953) — как скрипт `SLIDER` компилятора:
 * - стрелки и автопрокрутка идут по кругу, свайп и «Далее» на краях ленты не листают;
 * - горизонтальный свайп больше 40 и больше вертикального листает; ось — по первому сдвигу, лента
 *   идёт за пальцем, горизонтальный жест не достаётся свайп-закрытию рамки и прокрутке;
 * - любое ручное переключение (свайп, стрелка, точка, «Далее») выключает автопрокрутку; снятое окно
 *   (закрытый попап) её останавливает;
 * - `click` — только тап по ссылке слайда и кнопка-ссылка; навигация событий не шлёт; кнопка `close`
 *   закрывает попап с `close`.
 */
@SuppressLint("ViewConstructor")
internal class PopupV3SlideView @JvmOverloads constructor(
    context: Context,
    private val spec: PopupV3Specs.Carousel,
    private val ctx: PopupV3RenderContext,
    private val autoHeight: Boolean = false
) : LinearLayout(context) {

    private val viewport = Viewport(context)
    private val slides: List<View>
    private val ratios = DoubleArray(spec.slides.size)
    private val footers = mutableMapOf<Int, View>()
    private val dots = ArrayList<View>()
    private val heightPx = ctx.dp(spec.height)
    private var autoplayOn = spec.autoplay

    /** Текущий слайд. */
    var index: Int = 0
        private set

    /** Автопрокрутка ещё идёт: ручного переключения не было. */
    val isAutoplaying: Boolean get() = autoplayOn

    val count: Int get() = slides.size

    private val advance = object : Runnable {
        override fun run() {
            if (!autoplayOn || !isAttachedToWindow) return
            go(index + 1)
            postDelayed(this, spec.intervalMs)
        }
    }

    init {
        orientation = VERTICAL
        background = popupBackground(context, spec.background, spec.radius, spec.borderWidth, spec.borderColor)
        val inset = if (spec.borderWidth > 0) ctx.dp(spec.borderWidth).coerceAtLeast(1) else 0
        setPadding(inset, inset, inset, inset)
        popupClipRound(ctx.dpF(spec.radius))
        slides = spec.slides.mapIndexed(::slideView)
        slides.forEach { viewport.addView(it) }
        if (spec.showArrows) {
            viewport.addView(arrow("‹", ctx.texts.previous, Gravity.START) { manual(index - 1) })
            viewport.addView(arrow("›", ctx.texts.next, Gravity.END) { manual(index + 1) })
        }
        addView(viewport, LayoutParams(LayoutParams.MATCH_PARENT, if (autoHeight) LayoutParams.WRAP_CONTENT else heightPx))
        footers.values.forEach { addView(it, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)) }
        if (spec.showDots) {
            val row = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER
                setPadding(0, ctx.dp(8.0), 0, ctx.dp(10.0))
            }
            slides.indices.forEach { i ->
                val dot = View(context).apply {
                    contentDescription = ctx.texts.slide(i + 1)
                    isClickable = true
                    setOnClickListener { manual(i) }
                }
                dots += dot
                row.addView(dot, LayoutParams(ctx.dp(DOT), ctx.dp(DOT)).apply {
                    marginStart = ctx.dp(DOT_GAP / 2)
                    marginEnd = ctx.dp(DOT_GAP / 2)
                })
            }
            addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
        go(0)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        removeCallbacks(advance)
        if (autoplayOn) postDelayed(advance, spec.intervalMs)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(advance)
        super.onDetachedFromWindow()
    }

    /** Ручное переключение: автопрокрутка выключается насовсем. */
    fun manual(next: Int) {
        stop()
        go(next)
    }

    private fun stop() {
        autoplayOn = false
        removeCallbacks(advance)
    }

    /** По кругу, как `go()` скрипта. */
    private fun go(next: Int) {
        if (slides.isEmpty()) return
        val previous = index
        index = ((next % slides.size) + slides.size) % slides.size
        if (autoHeight && previous != index) {
            footers[previous]?.visibility = GONE
            footers[index]?.visibility = VISIBLE
            viewport.requestLayout()
        }
        viewport.drag = 0f
        viewport.place(animated = true)
        dots.forEachIndexed { i, dot ->
            val active = i == index
            dot.background = GradientDrawable().apply {
                cornerRadius = ctx.dpF(999.0)
                setColor(if (active) spec.textColor else DOT_INACTIVE)
            }
            dot.layoutParams = dot.layoutParams.apply { width = ctx.dp(if (active) DOT_ACTIVE else DOT) }
            dot.isSelected = active
        }
    }

    private fun slideView(page: Int, slide: PopupV3Specs.Slide): View {
        val textOnly = slide.imageUrl == null && slide.message != null
        val frame = FrameLayout(context).apply { setBackgroundColor(spec.background) }
        // In auto mode the media gets the entire viewport, even at the 80 dp minimum.
        val footer = if (autoHeight && (slide.hasButton || (!textOnly && slide.message != null))) {
            LinearLayout(context).apply {
                orientation = VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                visibility = if (page == index) VISIBLE else GONE
                setPadding(ctx.dp(12.0), 0, ctx.dp(12.0), ctx.dp(10.0))
                footers[page] = this
            }
        } else null
        slide.imageUrl?.let { url ->
            val image = if (autoHeight) SlideImage(context, page) else ImageView(context)
            frame.addView(image.apply {
                contentDescription = slide.imageAlt
                scaleType = when (spec.fit) {
                    "contain" -> ImageView.ScaleType.FIT_CENTER
                    "fill" -> ImageView.ScaleType.FIT_XY
                    "none" -> ImageView.ScaleType.CENTER
                    else -> ImageView.ScaleType.CENTER_CROP
                }
                val request = Glide.with(context).load(ctx.runtime(url))
                // Decode without cropping to the previous page, bounded as for a standalone image.
                if (autoHeight) request.dontTransform()
                    .downsample(DownsampleStrategy.AT_MOST)
                    .override(ctx.screenWidthPx.coerceAtLeast(1), ctx.screenHeightPx.coerceAtLeast(1))
                request.into(this)
            }, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        }
        val buttonSpace = if (slide.hasButton && footer == null) ctx.dp(BUTTON_SPACE) else 0
        slide.message?.let { message ->
            val caption = PopupV3TextView(context).apply {
                PopupV3Text.style(this, spec.fontFamily, spec.fontSize, spec.fontWeight, spec.textColor, spec.lineHeight)
                gravity = PopupV3Text.gravity(spec.align)
                ctx.bindText(this, message)
            }
            if (textOnly) {
                frame.setPadding(ctx.dp(20.0), ctx.dp(16.0), ctx.dp(20.0), ctx.dp(16.0) + buttonSpace)
                frame.addView(caption, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
            } else if (footer != null) {
                caption.setPadding(0, ctx.dp(10.0), 0, 0)
                footer.addView(caption, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            } else {
                caption.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0, CAPTION_SHADE))
                caption.setPadding(ctx.dp(12.0), ctx.dp(10.0), ctx.dp(12.0), ctx.dp(10.0) + buttonSpace)
                frame.addView(caption, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
            }
        }
        slide.href?.let { href ->
            val open = OnClickListener {
                ctx.actions.click()
                ctx.actions.openLink(ctx.runtime(href))
            }
            frame.setOnClickListener(open)
            footer?.setOnClickListener(open)
        }
        if (slide.hasButton) {
            if (footer != null) {
                footer.addView(button(slide), LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                    topMargin = ctx.dp(10.0)
                })
            } else {
                frame.addView(button(slide), FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                    bottomMargin = ctx.dp(12.0)
                    marginStart = ctx.dp(12.0)
                    marginEnd = ctx.dp(12.0)
                })
            }
        }
        return frame
    }

    private inner class SlideImage(context: Context, private val page: Int) : AppCompatImageView(context) {
        override fun setImageDrawable(drawable: Drawable?) {
            super.setImageDrawable(drawable)
            val width = drawable?.intrinsicWidth ?: 0
            val height = drawable?.intrinsicHeight ?: 0
            val ratio = if (width > 0 && height > 0) height.toDouble() / width else 0.0
            if (ratios[page] == ratio) return
            ratios[page] = ratio
            if (page == index) viewport.requestLayout()
        }
    }

    private fun button(slide: PopupV3Specs.Slide): TextView = PopupV3TextView(context).apply {
        PopupV3Text.style(this, spec.fontFamily, 14.0, 600.0, spec.buttonTextColor, 1.3)
        gravity = Gravity.CENTER
        background = popupBackground(context, spec.buttonBackground, spec.buttonRadius)
        setPadding(ctx.dp(18.0), ctx.dp(8.0), ctx.dp(18.0), ctx.dp(8.0))
        ctx.bindText(this, slide.buttonText)
        tag = "slide-button"
        isClickable = true
        isFocusable = true
        popupPressFeedback()
        setOnClickListener {
            when (slide.buttonAction) {
                // На последнем слайде «Далее» ничего не делает.
                "next" -> if (index < slides.size - 1) manual(index + 1)
                "close" -> {
                    stop()
                    ctx.actions.close()
                }
                else -> {
                    ctx.actions.click()
                    ctx.actions.openLink(ctx.runtime(slide.buttonHref))
                }
            }
        }
    }

    private fun arrow(label: String, description: String, side: Int, onClick: () -> Unit): View = TextView(context).apply {
        text = label
        contentDescription = description
        setTextColor(0xFFFFFFFF.toInt())
        textSize = 18f
        includeFontPadding = false
        gravity = Gravity.CENTER
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(ARROW_BG)
        }
        isClickable = true
        setOnClickListener { onClick() }
        layoutParams = FrameLayout.LayoutParams(ctx.dp(ARROW), ctx.dp(ARROW), side or Gravity.CENTER_VERTICAL).apply {
            marginStart = ctx.dp(8.0)
            marginEnd = ctx.dp(8.0)
        }
        tag = if (side == Gravity.START) "slide-prev" else "slide-next"
    }

    /** Лента: слайды рядом по ширине окна, сдвиг — текущим слайдом и пальцем. */
    private inner class Viewport(context: Context) : FrameLayout(context) {
        var drag = 0f
        private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
        private var downX = 0f
        private var downY = 0f
        private var dragging = false
        private var declined = false
        private var lastWidth = 0

        init {
            clipChildren = true
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            if (!autoHeight) return super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            val width = MeasureSpec.getSize(widthMeasureSpec)
            val ratio = ratios[index]
            val height = if (width > 0 && ratio > 0) {
                (width * ratio).roundToInt().coerceIn(ctx.dp(80.0), MEASURED_SIZE_MASK)
            } else heightPx
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
        }

        fun place(animated: Boolean) {
            slides.forEachIndexed { i, slide ->
                val target = (i - index) * width + drag
                slide.animate().cancel()
                if (animated && width > 0) slide.animate().translationX(target).setDuration(PAGE_MS).start() else slide.translationX = target
            }
        }

        override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
            super.onLayout(changed, left, top, right, bottom)
            if (right - left != lastWidth) {
                lastWidth = right - left
                place(animated = false)
            }
        }

        override fun onInterceptTouchEvent(event: MotionEvent): Boolean = track(event)

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (slides.size < 2) return super.onTouchEvent(event)
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                track(event)
                return true
            }
            if (!dragging && event.actionMasked == MotionEvent.ACTION_MOVE) track(event)
            if (!dragging) return event.actionMasked != MotionEvent.ACTION_UP || super.onTouchEvent(event)
            val dx = event.rawX - downX
            when (event.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    val atEdge = (index == 0 && dx > 0) || (index == slides.size - 1 && dx < 0)
                    drag = if (atEdge) dx / EDGE_RESISTANCE else dx
                    place(animated = false)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    dragging = false
                    val dy = event.rawY - downY
                    val swipe = event.actionMasked == MotionEvent.ACTION_UP &&
                        abs(dx) >= ctx.dp(SWIPE_DP) && abs(dx) > abs(dy)
                    drag = 0f
                    when {
                        swipe && dx < 0 && index < slides.size - 1 -> manual(index + 1)
                        swipe && dx > 0 && index > 0 -> manual(index - 1)
                        else -> place(animated = true)
                    }
                }
            }
            return true
        }

        /** Ось — по первому сдвигу: горизонтальный жест забирает лента. */
        private fun track(event: MotionEvent): Boolean {
            if (slides.size < 2) return false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    dragging = false
                    declined = false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (dragging) return true
                    if (declined) return false
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (abs(dx) > touchSlop && abs(dx) > abs(dy)) {
                        dragging = true
                        parent?.requestDisallowInterceptTouchEvent(true)
                        return true
                    }
                    if (abs(dy) > touchSlop) declined = true
                }
            }
            return false
        }
    }

    private companion object {
        const val DOT = 8.0
        const val DOT_ACTIVE = 16.0
        const val DOT_GAP = 6.0
        const val ARROW = 28.0
        const val BUTTON_SPACE = 46.0
        const val SWIPE_DP = 40.0
        const val PAGE_MS = 320L
        const val EDGE_RESISTANCE = 3f
        const val DOT_INACTIVE = 0x73FFFFFF
        const val ARROW_BG = 0x8C0F172A.toInt()
        const val CAPTION_SHADE = 0x8C000000.toInt()
    }
}
