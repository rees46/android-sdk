package com.personalization.ui.components

import android.content.Context
import android.util.AttributeSet
import androidx.appcompat.widget.AppCompatTextView
import com.personalization.R

/**
 * Сообщение под полем ввода: подсказка или текст ошибки.
 *
 * Источник: Figma Mobile SDK UI Kit, фрейм Message (665:14927). Обычное начертание тех же
 * размеров, что у [PersonalizationFieldLabel], отступ сверху 4, цвета те же.
 */
class PersonalizationFieldMessage @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : AppCompatTextView(context, attrs, defStyleAttr) {

    var size: PersonalizationFieldLabel.Size = PersonalizationFieldLabel.Size.MD
        set(value) {
            field = value
            applyStyle()
        }

    var state: PersonalizationFieldLabel.State = PersonalizationFieldLabel.State.DEFAULT
        set(value) {
            field = value
            applyStyle()
        }

    init {
        setPadding(0, kitDimen(R.dimen.personalization_spacing_sm), 0, 0)
        applyStyle()
    }

    override fun getCompoundPaddingTop(): Int = super.getCompoundPaddingTop() + kitLeadingTop

    override fun getCompoundPaddingBottom(): Int = super.getCompoundPaddingBottom() + kitLeadingBottom

    private fun applyStyle() {
        kitText(size.textSizeSp, size.lineHeightSp)
        kitTextColor(state.colorRes)
    }
}
