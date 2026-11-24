package com.personalization.ui.components

import android.content.Context
import android.util.AttributeSet
import android.view.Gravity
import android.widget.LinearLayout
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import com.personalization.R

/**
 * Заголовок раздела с необязательной кнопкой «показать все».
 *
 * Источник: Figma Mobile SDK UI Kit, фрейм _Title/Section (679:21932). Название 20/32 Emphasized,
 * через 4 — ghost-кнопка SM со стрелкой. У блока товаров заголовок крупнее (24/36) и свой —
 * [PersonalizationTitle] в [PersonalizationProductsBlock].
 */
class PersonalizationSectionTitle @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    private val titleView = AppCompatTextView(context)
    private val showAllButton = PersonalizationButton(context)

    var text: CharSequence?
        get() = titleView.text
        set(value) {
            titleView.text = value
        }

    /** Подпись кнопки «показать все». Пусто — без кнопки. */
    var showAllText: CharSequence? = null
        set(value) {
            field = value
            showAllButton.text = value
            showAllButton.isVisible = !value.isNullOrEmpty()
        }

    var onShowAll: (() -> Unit)? = null

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = kitDp(HEIGHT_DP)

        titleView.kitText(20, 32, emphasized = true)
        titleView.kitTextColor(R.color.personalization_text_primary)
        ViewCompat.setAccessibilityHeading(titleView, true)
        addView(titleView, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))

        showAllButton.size = PersonalizationButton.Size.SM
        showAllButton.buttonView = PersonalizationButton.ButtonView.GHOST
        showAllButton.iconEnd = R.drawable.personalization_ic_angle_large_right
        showAllButton.setOnClickListener { onShowAll?.invoke() }
        showAllButton.isVisible = false
        PersonalizationTouchTarget.install(showAllButton)
        addView(showAllButton, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginStart = kitDimen(R.dimen.personalization_spacing_sm)
        })
    }

    private companion object {
        const val HEIGHT_DP = 32
    }
}
