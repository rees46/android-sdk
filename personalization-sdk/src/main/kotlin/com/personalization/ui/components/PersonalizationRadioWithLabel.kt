package com.personalization.ui.components

import android.content.Context
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.RadioButton
import androidx.appcompat.widget.AppCompatTextView
import com.personalization.R

/**
 * Радиокнопка с подписью.
 *
 * Источник: Figma Mobile SDK UI Kit, фрейм Radio with Label (816:14513).
 * Зазор 8, подпись 16/20 (MD) или 14/20 (SM); в disabled подпись уходит в Text/Hint.
 * Нажимается вся строка.
 */
class PersonalizationRadioWithLabel @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    enum class Size(internal val textSizeSp: Int, internal val lineHeightSp: Int) {
        MD(16, 20),
        SM(14, 20)
    }

    private val radio = PersonalizationRadio(context)
    private val label = AppCompatTextView(context)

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

    var isChecked: Boolean
        get() = radio.isChecked
        set(value) {
            radio.isChecked = value
        }

    /** Зовётся, когда кнопку выбрал пользователь. */
    var onCheckedChange: ((Boolean) -> Unit)?
        get() = radio.onCheckedChange
        set(value) {
            radio.onCheckedChange = value
        }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        isClickable = true
        isFocusable = true

        // Для чтеца строка — одна радиокнопка с подписью, и касание ловит она же.
        radio.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        radio.isClickable = false
        radio.isFocusable = false
        addView(radio)
        addView(label, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginStart = kitDimen(R.dimen.personalization_spacing_md)
        })
        PersonalizationTouchTarget.install(this)

        applySize()
        applyEnabledState()
    }

    override fun performClick(): Boolean {
        if (!isEnabled) return false
        radio.performClick()
        super.performClick()
        return true
    }

    override fun setEnabled(enabled: Boolean) {
        super.setEnabled(enabled)
        radio.isEnabled = enabled
        applyEnabledState()
    }

    override fun getAccessibilityClassName(): CharSequence = RadioButton::class.java.name

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.isCheckable = true
        info.isChecked = isChecked
    }

    private fun applySize() = label.kitText(size.textSizeSp, size.lineHeightSp)

    private fun applyEnabledState() = label.kitTextColor(
        if (isEnabled) R.color.personalization_text_primary else R.color.personalization_text_hint
    )
}
