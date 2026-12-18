package com.personalization.ui.components

import android.content.Context
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.CheckBox
import android.widget.LinearLayout
import com.personalization.ui.PersonalizationTheme
import com.personalization.R

/**
 * Чекбокс с подписью.
 *
 * Источник: Figma Mobile SDK UI Kit, фрейм Checkbox with Label (205:10151).
 * Зазор 8, подпись обычного начертания 16/20 (MD) или 14/20 (SM); в disabled
 * подпись уходит в Text/Hint. Чекбокс в обоих размерах один и тот же.
 * Длинная подпись переносится по строкам, чекбокс стоит по центру первой: строка в sp, чекбокс 20 dp, и при
 * крупном шрифте строка выше — чекбокс сдвинут на `(строка − 20) / 2` от верха; при мелком ниже — подпись сдвинута
 * так же. Однострочная подпись при любом масштабе — по центру чекбокса, как раньше.
 */
class PersonalizationCheckboxWithLabel @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    enum class Size(internal val textSizeSp: Int, internal val lineHeightSp: Int) {
        MD(16, 20),
        SM(14, 20)
    }

    private val checkbox = PersonalizationCheckbox(context)
    private val label = PersonalizationTextView(context)

    var size: Size = Size.MD
        set(value) {
            field = value
            applySize()
        }

    var text: CharSequence?
        get() = label.text
        set(value) {
            label.text = value
        }

    var checkState: PersonalizationCheckbox.CheckState
        get() = checkbox.checkState
        set(value) {
            checkbox.checkState = value
        }

    var onCheckedChange: ((PersonalizationCheckbox.CheckState) -> Unit)?
        get() = checkbox.onCheckedChange
        set(value) {
            checkbox.onCheckedChange = value
        }

    /** Для экранов кита: любая смена состояния, и нажатием, и кодом хоста. */
    internal var onStateChanged: ((PersonalizationCheckbox.CheckState) -> Unit)?
        get() = checkbox.onStateChanged
        set(value) {
            checkbox.onStateChanged = value
        }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.TOP
        isClickable = true

        addView(checkbox)
        addView(label, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginStart = resources.getDimensionPixelSize(R.dimen.personalization_spacing_md)
        })

        // Для чтеца строка — один чекбокс с подписью.
        checkbox.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        PersonalizationTouchTarget.install(this)

        setOnClickListener { checkbox.performClick() }
        applySize()
        applyEnabledState()
    }

    private fun applySize() = label.kitText(size.textSizeSp, size.lineHeightSp)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // Центр чекбокса — на центре первой строки подписи.
        checkbox.measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        val shift = label.lineHeight - checkbox.measuredHeight
        (checkbox.layoutParams as LayoutParams).topMargin = (shift / 2).coerceAtLeast(0)
        (label.layoutParams as LayoutParams).topMargin = (-shift / 2).coerceAtLeast(0)
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    override fun getAccessibilityClassName(): CharSequence = CheckBox::class.java.name

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.isCheckable = true
        info.isChecked = checkState == PersonalizationCheckbox.CheckState.CHECKED
    }

    override fun setEnabled(enabled: Boolean) {
        super.setEnabled(enabled)
        checkbox.isEnabled = enabled
        applyEnabledState()
    }

    private fun applyEnabledState() {
        label.setTextColor(
            PersonalizationTheme.color(context,
                if (isEnabled) R.color.personalization_text_primary
                else R.color.personalization_text_hint
            )
        )
    }
}
