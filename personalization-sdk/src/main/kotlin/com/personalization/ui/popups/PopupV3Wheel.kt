package com.personalization.ui.popups

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.text.SpannableStringBuilder
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import com.personalization.popups.PopupV3Element
import com.personalization.popups.PopupV3WheelReply
import com.personalization.popups.PopupV3WheelSpec

@SuppressLint("ViewConstructor")
internal class PopupV3WheelView(private val element: PopupV3Element, private val ctx: PopupV3RenderContext) : LinearLayout(ctx.context) {
    private val spec = PopupV3WheelSpec(element, ctx.texts)
    private val handler = Handler(Looper.getMainLooper())
    private val disk = Disk()
    private val button = TextView(context).apply {
        text = ctx.spans(spec.button)
        gravity = Gravity.CENTER
        setTextColor(spec.buttonColor)
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, spec.buttonFontSize.toFloat())
        background = popupBackground(context, spec.buttonBackground, spec.buttonRadius)
        val horizontal = ctx.dp(spec.buttonPaddingX)
        val vertical = ctx.dp(spec.buttonPaddingY)
        setPadding(horizontal, vertical, horizontal, vertical)
        isFocusable = true
        setOnClickListener { spin() }
    }
    private val result = TextView(context).apply {
        gravity = Gravity.CENTER
        setTextColor(com.personalization.popups.PopupV3Specs.box(element).textColor)
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private var animator: ValueAnimator? = null
    private var sequence = 0
    private var waiting = false
    private var disposed = false
    private var settled = false
    private val timeout = Runnable {
        if (waiting) {
            waiting = false
            animator?.cancel()
            button.isEnabled = true
            result.text = ctx.texts.wheelError
        }
    }

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        addView(disk, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        addView(button, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = ctx.dp(8.0) })
        addView(result, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        ctx.state.get<PopupV3WheelReply.Success>(element, "wheelResult")?.let { show(it) }
    }

    private fun spin() {
        if (waiting || settled || disposed || !button.isEnabled) return
        if (spec.requireForm && !ctx.actions.formSubmitted) {
            result.text = ctx.texts.wheelFormFirst
            return
        }
        val request = ++sequence
        waiting = true
        button.isEnabled = false
        result.text = ""
        animator = ValueAnimator.ofFloat(disk.angle, disk.angle + 360f).apply {
            duration = 900L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener { disk.angle = it.animatedValue as Float }
            start()
        }
        handler.postDelayed(timeout, 10_000L)
        ctx.actions.wheelSpin(element.id, spec.requireForm) { reply ->
            if (request != sequence) return@wheelSpin
            // The prize is the visitor's even when the wheel is off the screen: the view that comes back, or a new one
            // of the same popup after a rotation, shows it from the state.
            if (reply is PopupV3WheelReply.Success && ctx.state.get<PopupV3WheelReply.Success>(element, "wheelResult") == null) {
                ctx.state[element, "wheelResult"] = reply
            }
            if (disposed || settled) return@wheelSpin
            handler.removeCallbacks(timeout)
            val late = !waiting
            waiting = false
            animator?.cancel()
            when (reply) {
                is PopupV3WheelReply.Error -> {
                    if (late) return@wheelSpin
                    result.text = if (reply.reason == "no_prizes") ctx.texts.wheelNoPrizes else ctx.texts.wheelError
                    button.isEnabled = true
                }
                is PopupV3WheelReply.Success -> {
                    settled = true
                    button.isEnabled = false
                    ctx.state[element, "wheelResult"] = reply
                    val index = reply.index?.takeIf { it in spec.sectors.indices }
                    if (late || reply.repeat || index == null) show(reply)
                    else {
                        val start = disk.angle % 360f
                        animator = ValueAnimator.ofFloat(start, 2160f + spec.angle(index)).apply {
                            duration = spec.duration
                            interpolator = DecelerateInterpolator()
                            addUpdateListener { disk.angle = it.animatedValue as Float }
                            addListener(object : android.animation.AnimatorListenerAdapter() {
                                override fun onAnimationEnd(animation: android.animation.Animator) {
                                    if (!disposed) show(reply)
                                }
                            })
                            start()
                        }
                    }
                }
            }
        }
    }

    private fun show(reply: PopupV3WheelReply.Success) {
        settled = true
        button.isEnabled = false
        reply.index?.takeIf { it in spec.sectors.indices }?.let { disk.angle = spec.angle(it) }
        val promo = reply.type == "promo"
        val prize = if (promo) reply.prize.filterNot { it in "<>\"'&" }.ifBlank { "" } else reply.prize
        val vars = mutableMapOf("wheel_prize" to prize)
        if (promo) vars["promo_code"] = prize
        ctx.state.updateRuntime(vars)
        val rendered = ctx.spans(if (prize.isEmpty()) spec.lose else spec.result)
        result.text = if (promo && spec.needsPromoLine(prize, rendered)) {
            SpannableStringBuilder(rendered.trimEnd()).apply {
                if (isNotEmpty()) append('\n')
                append(prize)
            }
        } else rendered
        if (ctx.state.get<Boolean>(element, "wheelPrizeSent") != true) {
            ctx.state[element, "wheelPrizeSent"] = true
            ctx.actions.prize()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (disposed) {
            disposed = false
            ctx.state.get<PopupV3WheelReply.Success>(element, "wheelResult")?.let { show(it) }
            if (waiting) {
                waiting = false
                if (!settled) {
                    button.isEnabled = true
                    result.text = ctx.texts.wheelError
                }
            }
        }
    }

    override fun onDetachedFromWindow() {
        disposed = true
        handler.removeCallbacks(timeout)
        animator?.cancel()
        super.onDetachedFromWindow()
    }

    private inner class Disk : View(this@PopupV3WheelView.context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rect = RectF()
        private val pointer = Path()
        private val textPaint = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG)
        init {
            contentDescription = spec.sectors.joinToString(", ") { it.label }
        }
        var angle = 0f
            set(value) { field = value; invalidate() }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val size = resolveSize(ctx.dp(spec.size), widthMeasureSpec)
            setMeasuredDimension(size, size)
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val c = width / 2f
            val r = c - ctx.dpF(6.0)
            if (r <= 0) return
            rect.set(c - r, c - r, c + r, c + r)
            val step = 360f / spec.sectors.size
            canvas.save()
            canvas.rotate(angle, c, c)
            spec.sectors.forEachIndexed { index, sector ->
                paint.style = Paint.Style.FILL
                paint.color = sector.color
                canvas.drawArc(rect, -90f + index * step, step, true, paint)
                paint.style = Paint.Style.STROKE
                paint.color = spec.border
                paint.strokeWidth = ctx.dpF(1.0)
                canvas.drawArc(rect, -90f + index * step, step, true, paint)
                canvas.save()
                canvas.rotate(-90f + (index + 0.5f) * step, c, c)
                paint.style = Paint.Style.FILL
                paint.color = spec.labelColor
                paint.textSize = (r / 9).coerceAtMost(ctx.dpF(14.0))
                paint.textAlign = Paint.Align.RIGHT
                textPaint.set(paint)
                canvas.drawText(TextUtils.ellipsize(sector.label, textPaint, r * 0.72f, TextUtils.TruncateAt.END).toString(), c + r * 0.9f, c - (paint.ascent() + paint.descent()) / 2, paint)
                canvas.restore()
            }
            canvas.restore()
            paint.style = Paint.Style.FILL
            paint.color = spec.border
            canvas.drawCircle(c, c, r * 0.1f, paint)
            paint.color = spec.pointer
            pointer.reset()
            pointer.moveTo(c - ctx.dpF(8.0), 0f)
            pointer.lineTo(c + ctx.dpF(8.0), 0f)
            pointer.lineTo(c, ctx.dpF(20.0))
            pointer.close()
            canvas.drawPath(pointer, paint)
        }
    }
}
