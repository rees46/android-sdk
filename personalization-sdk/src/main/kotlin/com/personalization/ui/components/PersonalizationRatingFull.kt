package com.personalization.ui.components

import android.content.Context
import android.util.AttributeSet
import android.view.Gravity
import android.widget.LinearLayout
import androidx.appcompat.widget.AppCompatTextView
import com.personalization.R

/**
 * Рейтинг товара, полная форма: пять звёзд, оценка и число отзывов.
 *
 * Источник: Figma Mobile SDK UI Kit, фрейм Rating/Product/Full (732:17880). Звёзды —
 * [PersonalizationReviewStars] MD, зазор 8, оценка 20/24 Emphasized Text/Secondary, число
 * отзывов 18/20 Text/Hint по одной линии с оценкой. Без отзывов звёзды пустые.
 * Короткая форма — [PersonalizationRating].
 */
class PersonalizationRatingFull @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    private val stars = PersonalizationReviewStars(context)
    private val valueView = AppCompatTextView(context)
    private val reviewsView = AppCompatTextView(context)

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL

        // Для чтеца хватает оценки и числа отзывов словами.
        stars.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        addView(stars)

        valueView.kitText(20, 24, emphasized = true)
        valueView.kitTextColor(R.color.personalization_text_secondary)
        reviewsView.kitText(18, 20)
        reviewsView.kitTextColor(R.color.personalization_text_hint)
        addView(
            LinearLayout(context).apply {
                orientation = HORIZONTAL
                isBaselineAligned = true
                addView(valueView, wrap())
                addView(reviewsView, wrap().apply {
                    marginStart = kitDimen(R.dimen.personalization_spacing_xs)
                })
            },
            wrap().apply { marginStart = kitDimen(R.dimen.personalization_spacing_md) }
        )
        set(0f, "0", 0)
    }

    /**
     * @param rating оценка числом — по ней закрашиваются звёзды.
     * @param value та же оценка текстом: в макете «4,7» с запятой.
     */
    fun set(rating: Float, value: CharSequence, reviews: Int) {
        stars.rating = if (reviews > 0) rating else 0f
        valueView.text = value
        reviewsView.text = "($reviews)"
    }

    private fun wrap() = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
}
