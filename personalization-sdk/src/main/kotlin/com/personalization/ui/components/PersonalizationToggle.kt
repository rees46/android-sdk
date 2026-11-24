package com.personalization.ui.components

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Switch
import androidx.core.graphics.ColorUtils
import com.personalization.R

/**
 * Переключатель.
 *
 * Источник: Figma Mobile SDK UI Kit, фрейм Toggle (730:12974).
 * MD — 56x32 с бегунком 24, SM — 42x24 с бегунком 16; поле вокруг бегунка 4.
 * Включён — Brand/Primary с бегунком Text/Light/Primary, выключен — Semantic/Neutral Subtle
 * с бегунком Text/Hint. Неактивный бледнеет целиком (Opacity/Disabled), своих цветов у него нет.
 *
 * Подписи в макете нет: для экранного чтеца её задаёт хост через `contentDescription`.
 */
class PersonalizationToggle @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    enum class Size(internal val widthDp: Int, internal val heightDp: Int, internal val knobDp: Int) {
        MD(56, 32, 24),
        SM(42, 24, 16)
    }

    var size: Size = Size.MD
        set(value) {
            field = value
            requestLayout()
            invalidate()
        }

    var isChecked: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            moveKnob()
        }

    /** Зовётся, когда переключил пользователь. */
    var onCheckedChange: ((Boolean) -> Unit)? = null

    /** 0 — бегунок у начала, 1 — у конца; между ними он едет, а цвета перетекают. */
    internal var progress: Float = 0f
        private set

    private var animator: ValueAnimator? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val track = RectF()

    init {
        isClickable = true
        isFocusable = true
        PersonalizationTouchTarget.install(this)
    }

    override fun performClick(): Boolean {
        if (!isEnabled) return false
        isChecked = !isChecked
        onCheckedChange?.invoke(isChecked)
        super.performClick()
        return true
    }

    override fun getAccessibilityClassName(): CharSequence = Switch::class.java.name

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.isCheckable = true
        info.isChecked = isChecked
    }

    private fun moveKnob() {
        animator?.cancel()
        val target = if (isChecked) 1f else 0f
        // До показа на экране анимировать нечего: состояние должно быть сразу.
        if (!isAttachedToWindow || !isLaidOut) {
            progress = target
            invalidate()
            return
        }
        animator = ValueAnimator.ofFloat(progress, target).apply {
            duration = DURATION_MS
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        progress = if (isChecked) 1f else 0f
        super.onDetachedFromWindow()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(
            resolveSize(kitDp(size.widthDp), widthMeasureSpec),
            resolveSize(kitDp(size.heightDp), heightMeasureSpec)
        )
    }

    override fun onDraw(canvas: Canvas) {
        val trackWidth = kitDp(size.widthDp).toFloat()
        val trackHeight = kitDp(size.heightDp).toFloat()
        // Хост мог дать места больше, чем нарисовано, — переключатель по центру.
        val left = (width - trackWidth) / 2f
        val top = (height - trackHeight) / 2f

        val layer = if (isEnabled) {
            0
        } else {
            canvas.saveLayerAlpha(
                0f, 0f, width.toFloat(), height.toFloat(), (kitDisabledOpacity() * 255).toInt()
            )
        }

        paint.color = ColorUtils.blendARGB(
            kitColor(R.color.personalization_semantic_neutral_subtle),
            kitColor(R.color.personalization_brand_primary),
            progress
        )
        track.set(left, top, left + trackWidth, top + trackHeight)
        canvas.drawRoundRect(track, trackHeight / 2f, trackHeight / 2f, paint)

        val radius = kitDp(size.knobDp) / 2f
        val start = left + kitDp(PADDING_DP) + radius
        val end = left + trackWidth - kitDp(PADDING_DP) - radius
        val position = if (layoutDirection == LAYOUT_DIRECTION_RTL) 1f - progress else progress
        paint.color = ColorUtils.blendARGB(
            kitColor(R.color.personalization_text_hint),
            kitColor(R.color.personalization_text_light_primary),
            progress
        )
        canvas.drawCircle(start + (end - start) * position, top + trackHeight / 2f, radius, paint)

        if (!isEnabled) canvas.restoreToCount(layer)
    }

    private companion object {
        const val PADDING_DP = 4
        const val DURATION_MS = 150L
    }
}
