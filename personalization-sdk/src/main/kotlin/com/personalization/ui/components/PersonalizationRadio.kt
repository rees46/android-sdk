package com.personalization.ui.components

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.RadioButton
import com.personalization.R

/**
 * Радиокнопка, 20x20.
 *
 * Источник: Figma Mobile SDK UI Kit, фрейм Radio (816:14165). Размер один, MD.
 * Пустая — Background/Input с рамкой 1 Line/Input, выбранная — Button/Primary с точкой 8
 * Text/Light/Primary. Неактивная: пустая — Background/Input Disabled с той же рамкой,
 * выбранная — Button/Primary Disabled с точкой Text/Light/Hint.
 *
 * Нажатие только выбирает: снять выбор может хост или выбор другой кнопки
 * (см. [PersonalizationRadioGroup]).
 */
class PersonalizationRadio @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var isChecked: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    /** Зовётся, когда кнопку выбрал пользователь. */
    var onCheckedChange: ((Boolean) -> Unit)? = null

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    init {
        isClickable = true
        isFocusable = true
        PersonalizationTouchTarget.install(this)
    }

    override fun performClick(): Boolean {
        if (!isEnabled) return false
        if (!isChecked) {
            isChecked = true
            onCheckedChange?.invoke(true)
        }
        super.performClick()
        return true
    }

    override fun getAccessibilityClassName(): CharSequence = RadioButton::class.java.name

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.isCheckable = true
        info.isChecked = isChecked
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val side = kitDp(SIDE_DP)
        setMeasuredDimension(resolveSize(side, widthMeasureSpec), resolveSize(side, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        val side = minOf(width, height).toFloat()
        if (side <= 0f) return
        val scale = side / SIDE_DP
        val centerX = width / 2f
        val centerY = height / 2f

        fillPaint.color = kitColor(
            when {
                isChecked && isEnabled -> R.color.personalization_button_primary
                isChecked -> R.color.personalization_button_primary_disabled
                isEnabled -> R.color.personalization_background_input
                else -> R.color.personalization_background_input_disabled
            }
        )
        canvas.drawCircle(centerX, centerY, side / 2f, fillPaint)

        if (isChecked) {
            fillPaint.color = kitColor(
                if (isEnabled) R.color.personalization_text_light_primary
                else R.color.personalization_text_light_hint
            )
            canvas.drawCircle(centerX, centerY, DOT_DP / 2f * scale, fillPaint)
        } else {
            // Рамка внутрь, чтобы внешний размер остался ровно 20dp.
            borderPaint.strokeWidth = scale
            borderPaint.color = kitColor(R.color.personalization_line_input)
            canvas.drawCircle(centerX, centerY, side / 2f - scale / 2f, borderPaint)
        }
    }

    private companion object {
        const val SIDE_DP = 20
        const val DOT_DP = 8
    }
}
