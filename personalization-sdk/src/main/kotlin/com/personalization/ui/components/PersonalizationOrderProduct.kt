package com.personalization.ui.components

import android.content.Context
import android.util.AttributeSet
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.view.isVisible
import com.personalization.R

/**
 * Товар заказа: картинка с количеством и цена.
 *
 * Источник: Figma Mobile SDK UI Kit, фрейм Card/Order/Product preview (669:19563). Ширина 100,
 * картинка 100 с радиусом Button SM, бейдж SM Secondary в 4 от левого и нижнего края, через 4 —
 * цена 16/24 Emphasized. Изображение хост грузит сам в `image.imageView`.
 */
class PersonalizationOrderProduct @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    /** Изображение: хост грузит картинку в `image.imageView`. */
    val image = PersonalizationProductImage(context)

    private val badge = PersonalizationBadge(context)
    private val priceView = PersonalizationTextView(context)

    /** Количество, например «2 pcs». `null` — без бейджа. */
    var quantityText: CharSequence? = null
        set(value) {
            field = value
            badge.text = value
            badge.isVisible = !value.isNullOrEmpty()
        }

    var price: CharSequence?
        get() = priceView.text
        set(value) {
            priceView.text = value
        }

    /** Нажатие на товар. */
    var onClick: (() -> Unit)? = null
        set(value) {
            field = value
            if (value == null) setOnClickListener(null) else setOnClickListener { onClick?.invoke() }
            isClickable = value != null
        }

    init {
        orientation = VERTICAL
        val side = kitDp(SIDE_DP)
        image.kitClip(R.dimen.personalization_radius_button_sm)
        badge.size = PersonalizationBadge.Size.SM
        badge.badgeView = PersonalizationBadge.BadgeView.SECONDARY
        badge.isVisible = false
        val inset = kitDimen(R.dimen.personalization_spacing_sm)
        addView(FrameLayout(context).apply {
            addView(image, FrameLayout.LayoutParams(side, side))
            addView(
                badge,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START
                ).apply {
                    marginStart = inset
                    marginEnd = inset
                    bottomMargin = inset
                }
            )
        }, LayoutParams(side, side))

        priceView.kitText(16, 24, emphasized = true)
        priceView.kitTextColor(R.color.personalization_text_primary)
        addView(priceView, LayoutParams(side, LayoutParams.WRAP_CONTENT).apply { topMargin = inset })
    }

    private companion object {
        const val SIDE_DP = 100
    }
}
