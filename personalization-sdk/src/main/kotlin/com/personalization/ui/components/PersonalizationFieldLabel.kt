package com.personalization.ui.components

import android.content.Context
import android.util.AttributeSet
import androidx.appcompat.widget.AppCompatTextView
import com.personalization.R

/**
 * Подпись над полем ввода.
 *
 * Источник: Figma Mobile SDK UI Kit, фрейм Label (665:14922). Начертание Medium, 18/24, 16/20
 * или 14/16, отступ снизу 8. Цвет: Text/Secondary, при ошибке Semantic/Danger,
 * у неактивного поля Text/Hint.
 *
 * Поле с подписью и сообщением — [PersonalizationInputField]; отдельно подпись нужна
 * над чем-то ещё, например группой кнопок.
 */
class PersonalizationFieldLabel @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : AppCompatTextView(context, attrs, defStyleAttr) {

    enum class Size(internal val textSizeSp: Int, internal val lineHeightSp: Int) {
        LG(18, 24),
        MD(16, 20),
        SM(14, 16)
    }

    enum class State(internal val colorRes: Int) {
        DEFAULT(R.color.personalization_text_secondary),
        DANGER(R.color.personalization_semantic_danger),
        DISABLED(R.color.personalization_text_hint)
    }

    var size: Size = Size.MD
        set(value) {
            field = value
            applyStyle()
        }

    var state: State = State.DEFAULT
        set(value) {
            field = value
            applyStyle()
        }

    init {
        setPadding(0, 0, 0, kitDimen(R.dimen.personalization_spacing_md))
        applyStyle()
    }

    override fun getCompoundPaddingTop(): Int = super.getCompoundPaddingTop() + kitLeadingTop

    override fun getCompoundPaddingBottom(): Int = super.getCompoundPaddingBottom() + kitLeadingBottom

    private fun applyStyle() {
        // Medium 500 — в ките это начертание Emphasized.
        kitText(size.textSizeSp, size.lineHeightSp, emphasized = true)
        kitTextColor(state.colorRes)
    }
}
