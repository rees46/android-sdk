package com.personalization.ui.components

import android.content.Context
import android.util.AttributeSet
import android.view.Gravity
import androidx.appcompat.widget.AppCompatTextView
import com.personalization.R

/**
 * Дата над сообщениями.
 *
 * Источник: Figma Mobile SDK UI Kit, фрейм Title/Message date (688:8310): 14/20 Text/Hint по
 * центру. Дату форматирует хост.
 */
class PersonalizationMessageDate @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : AppCompatTextView(context, attrs, defStyleAttr) {

    init {
        gravity = Gravity.CENTER
        kitText(14, 20)
        kitTextColor(R.color.personalization_text_hint)
    }

    override fun getCompoundPaddingTop(): Int = super.getCompoundPaddingTop() + kitLeadingTop

    override fun getCompoundPaddingBottom(): Int = super.getCompoundPaddingBottom() + kitLeadingBottom
}
