package com.personalization.ui.components

import android.content.Context
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.view.isVisible
import com.personalization.R

/**
 * Итог оценок: средняя, звёзды и сколько отзывов.
 *
 * Источник: Figma Mobile SDK UI Kit, страница ProductReviews (699:15086). Оценка 60/64 Emphasized,
 * через 4 звёзды MD (округлены до целой), через 16 число отзывов 16/24 Text/Secondary.
 */
class PersonalizationRatingSummary @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    private val valueView = PersonalizationTextView(context)
    private val stars = PersonalizationReviewStars(context)
    private val countView = PersonalizationTextView(context)

    /** Средняя оценка готовой строкой. */
    var value: CharSequence?
        get() = valueView.text
        set(value) {
            valueView.text = value
        }

    /** Та же оценка числом, от 0 до 5: по ней закрашиваются звёзды. */
    var rating: Float
        get() = stars.rating
        set(value) {
            stars.rating = value
        }

    /** Число отзывов готовой строкой. `null` — без него. */
    var countText: CharSequence? = null
        set(value) {
            field = value
            countView.text = value
            countView.isVisible = !value.isNullOrEmpty()
        }

    init {
        orientation = VERTICAL
        clipChildren = false
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT

        // Строка 64 ниже шрифта 60: текст стоит по её центру и выходит за неё пустым верхом и низом букв.
        valueView.kitText(60, 64, emphasized = true)
        valueView.kitTextColor(R.color.personalization_text_primary)
        addView(FrameLayout(context).apply {
            clipChildren = false
            addView(valueView, FrameLayout.LayoutParams(wrap, wrap, Gravity.CENTER_VERTICAL or Gravity.START))
        }, LayoutParams(wrap, TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 64f, resources.displayMetrics).toInt()))

        stars.size = PersonalizationReviewStars.Size.MD
        addView(stars, LayoutParams(wrap, wrap).apply { topMargin = kitDimen(R.dimen.personalization_spacing_sm) })

        countView.kitText(16, 24)
        countView.kitTextColor(R.color.personalization_text_secondary)
        countView.isVisible = false
        addView(countView, LayoutParams(LayoutParams.MATCH_PARENT, wrap).apply { topMargin = kitDimen(R.dimen.personalization_spacing_xl) })
    }
}
