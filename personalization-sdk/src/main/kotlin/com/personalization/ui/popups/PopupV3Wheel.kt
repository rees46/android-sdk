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
import java.lang.ref.WeakReference

@SuppressLint("ViewConstructor")
internal class PopupV3WheelView(private val element: PopupV3Element, private val ctx: PopupV3RenderContext) : LinearLayout(ctx.context) {
    private val spec = PopupV3WheelSpec(element, ctx.texts)
    private val spinState = ctx.state.get<SpinState>(element, "wheelSpin")
        ?: SpinState().also { ctx.state[element, "wheelSpin"] = it }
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
    private var disposed = false

    // The popup session owns the request, deadline and answer. A rotation only replaces the observer.
    private class SpinState {
        private val handler = Handler(Looper.getMainLooper())
        private var current: WeakReference<PopupV3WheelView>? = null
        private var request: Any? = null
        var waiting = false
            private set
        var reply: PopupV3WheelReply? = null
            private set
        var prizeSent = false

        private val timeout = Runnable {
            // Keep the request identity: a late success is valid until the visitor retries.
            waiting = false
            reply = PopupV3WheelReply.Error("timeout")
            current?.get()?.render()
        }

        fun bind(view: PopupV3WheelView) {
            current = WeakReference(view)
            view.render()
        }

        fun unbind(view: PopupV3WheelView) {
            if (current?.get() === view) current = null
        }

        fun start(actions: PopupV3Actions, elementId: String, requireForm: Boolean) {
            if (waiting || reply is PopupV3WheelReply.Success) return
            val token = Any()
            request = token
            waiting = true
            reply = null
            current?.get()?.render()
            handler.postDelayed(timeout, 10_000L)
            actions.wheelSpin(elementId, requireForm) { answer ->
                if (request !== token) return@wheelSpin
                request = null
                handler.removeCallbacks(timeout)
                val onTime = waiting
                waiting = false
                if (!onTime && answer is PopupV3WheelReply.Error) return@wheelSpin
                reply = answer
                current?.get()?.render(animate = onTime)
            }
        }
    }

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        addView(disk, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        addView(button, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = ctx.dp(8.0) })
        addView(result, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        spinState.bind(this)
    }

    private fun spin() {
        if (disposed || !button.isEnabled) return
        if (spec.requireForm && !ctx.actions.formSubmitted) {
            result.text = ctx.texts.wheelFormFirst
            return
        }
        spinState.start(ctx.actions, element.id, spec.requireForm)
    }

    private fun render(animate: Boolean = false) {
        animator?.cancel()
        val reply = spinState.reply
        button.isEnabled = !spinState.waiting && reply !is PopupV3WheelReply.Success
        when (reply) {
            null -> if (spinState.waiting) {
                result.text = ""
                animator = ValueAnimator.ofFloat(disk.angle, disk.angle + 360f).apply {
                    duration = 900L
                    repeatCount = ValueAnimator.INFINITE
                    interpolator = LinearInterpolator()
                    addUpdateListener { disk.angle = it.animatedValue as Float }
                    start()
                }
            }
            is PopupV3WheelReply.Error -> {
                result.text = if (reply.reason == "no_prizes") ctx.texts.wheelNoPrizes else ctx.texts.wheelError
            }
            is PopupV3WheelReply.Success -> {
                val index = reply.index?.takeIf { it in spec.sectors.indices }
                if (!animate || reply.repeat || index == null) return show(reply)
                animator = ValueAnimator.ofFloat(disk.angle % 360f, 2160f + spec.angle(index)).apply {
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

    private fun show(reply: PopupV3WheelReply.Success) {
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
        if (!spinState.prizeSent) {
            spinState.prizeSent = true
            ctx.actions.prize()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (disposed) {
            disposed = false
            spinState.bind(this)
        }
    }

    override fun onDetachedFromWindow() {
        disposed = true
        spinState.unbind(this)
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
