package com.personalization.ui.components

import android.content.Context
import android.util.AttributeSet
import android.widget.Button
import android.widget.LinearLayout
import com.personalization.R

/**
 * Карточка категории каталога.
 *
 * Источник: Figma Mobile SDK UI Kit, фрейм Card/Catalog category (734:21084). Квадратная картинка во
 * всю ширину с радиусом Button MD, через 4 название 16/24 Emphasized. Изображение хост грузит сам
 * в `image.imageView`.
 */
class PersonalizationCategoryCard @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    /** Изображение: хост грузит картинку в `image.imageView`. */
    val image = PersonalizationProductImage(context)

    private val titleView = PersonalizationTextView(context)

    var title: CharSequence?
        get() = titleView.text
        set(value) {
            titleView.text = value
        }

    /** Нажатие на категорию. */
    var onClick: (() -> Unit)? = null
        set(value) {
            field = value
            if (value == null) setOnClickListener(null) else setOnClickListener { onClick?.invoke() }
            isClickable = value != null
        }

    init {
        orientation = VERTICAL
        image.kitClip(R.dimen.personalization_radius_button_md)
        addView(image, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        titleView.kitText(16, 24, emphasized = true)
        titleView.kitTextColor(R.color.personalization_text_primary)
        addView(titleView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = kitDimen(R.dimen.personalization_spacing_sm)
        })
    }

    override fun getAccessibilityClassName(): CharSequence =
        if (isClickable) Button::class.java.name else super.getAccessibilityClassName()
}
