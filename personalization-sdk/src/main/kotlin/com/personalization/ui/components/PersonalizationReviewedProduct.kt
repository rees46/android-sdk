package com.personalization.ui.components

import android.content.Context
import android.util.AttributeSet
import android.widget.Button
import android.widget.LinearLayout
import androidx.core.view.isVisible
import com.personalization.R

/**
 * Товар, о котором отзыв.
 *
 * Источник: Figma Mobile SDK UI Kit, фрейм Card/Reviewed product (708:11004). Картинка 120 с радиусом
 * Button LG, через 12 бренд 12/16 Text/Hint и через 2 название 14/20 Text/Primary. Изображение хост
 * грузит сам в `image.imageView`.
 */
class PersonalizationReviewedProduct @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    /** Изображение: хост грузит картинку в `image.imageView`. */
    val image = PersonalizationProductImage(context)

    private val brandView = PersonalizationTextView(context)
    private val nameView = PersonalizationTextView(context)

    /** Бренд. `null` — без него. */
    var brand: CharSequence? = null
        set(value) {
            field = value
            brandView.text = value
            brandView.isVisible = !value.isNullOrEmpty()
        }

    var name: CharSequence?
        get() = nameView.text
        set(value) {
            nameView.text = value
        }

    /** Нажатие на товар. */
    var onClick: (() -> Unit)? = null
        set(value) {
            field = value
            if (value == null) setOnClickListener(null) else setOnClickListener { onClick?.invoke() }
            isClickable = value != null
        }

    init {
        orientation = HORIZONTAL
        val side = kitDp(IMAGE_DP)
        image.kitClip(R.dimen.personalization_radius_button_lg)
        addView(image, LayoutParams(side, side))

        brandView.kitText(12, 16)
        brandView.kitTextColor(R.color.personalization_text_hint)
        brandView.isVisible = false
        nameView.kitText(14, 20)
        nameView.kitTextColor(R.color.personalization_text_primary)
        addView(LinearLayout(context).apply {
            orientation = VERTICAL
            addView(brandView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = kitDimen(R.dimen.personalization_spacing_xs)
            })
            addView(nameView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = kitDimen(R.dimen.personalization_spacing_lg)
        })
    }

    override fun getAccessibilityClassName(): CharSequence =
        if (isClickable) Button::class.java.name else super.getAccessibilityClassName()

    private companion object {
        const val IMAGE_DP = 120
    }
}
