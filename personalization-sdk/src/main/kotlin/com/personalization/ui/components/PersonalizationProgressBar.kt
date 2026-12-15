package com.personalization.ui.components

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ProgressBar
import com.personalization.R
import com.personalization.ui.PersonalizationTheme

/**
 * Полоса прогресса.
 *
 * Источник: Figma Mobile SDK UI Kit, фрейм Progress/Bar (700:15455). Высота 8, радиус Button SM,
 * дорожка Line/Generic Subtle, заполнение Semantic/Info. В макете шаг 10%, здесь значение любое:
 * так полоса годится и для доли голосов. Скруглена дорожка, край заполнения прямой.
 */
class PersonalizationProgressBar @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    /** От 0 до 1. */
    var value: Float = 0f
        set(value) {
            field = if (value.isNaN()) 0f else value.coerceIn(0f, 1f)
            invalidate()
        }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bounds = RectF()
    private val shape = Path()

    override fun getAccessibilityClassName(): CharSequence = ProgressBar::class.java.name

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.rangeInfo = AccessibilityNodeInfo.RangeInfo.obtain(
            AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_PERCENT, 0f, 100f, value * 100f
        )
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(
            getDefaultSize(suggestedMinimumWidth, widthMeasureSpec),
            resolveSize(kitDp(HEIGHT_DP), heightMeasureSpec)
        )
    }

    override fun onDraw(canvas: Canvas) {
        if (width == 0 || height == 0) return
        val radius = PersonalizationTheme.radius(context, R.dimen.personalization_radius_button_sm)
            .coerceAtMost(minOf(width, height) / 2f)
        bounds.set(0f, 0f, width.toFloat(), height.toFloat())
        shape.reset()
        shape.addRoundRect(bounds, radius, radius, Path.Direction.CW)

        paint.color = kitColor(R.color.personalization_line_generic_subtle)
        canvas.drawPath(shape, paint)

        val filled = width * value
        if (filled <= 0f) return
        paint.color = kitColor(R.color.personalization_semantic_info)
        val save = canvas.save()
        canvas.clipPath(shape)
        if (layoutDirection == LAYOUT_DIRECTION_RTL) {
            canvas.drawRect(width - filled, 0f, width.toFloat(), height.toFloat(), paint)
        } else {
            canvas.drawRect(0f, 0f, filled, height.toFloat(), paint)
        }
        canvas.restoreToCount(save)
    }

    private companion object {
        const val HEIGHT_DP = 8
    }
}
