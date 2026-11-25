package com.personalization.ui.components

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.view.isVisible
import com.personalization.R
import com.personalization.ui.PersonalizationTheme

/**
 * Карточка заказа: статус, доставка, товары и кнопка.
 *
 * Источник: Figma Mobile SDK UI Kit, фрейм Card/Order/Order info (669:19592). Рамка 1 Line/Generic
 * внутрь, радиус Card, без заливки, поля 12/16/16/16 внутри рамки, зазор 12, содержимое обрезано по
 * скруглению. Слева от заголовка полоса 4 цвета [status]. Товары — лента [PersonalizationOrderProduct]
 * с зазором 4: начинается от поля и уходит под правый край карточки.
 */
class PersonalizationOrderCard @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    /** Цвет полосы у заголовка. */
    enum class Status(internal val colorRes: Int) {
        NEUTRAL(R.color.personalization_semantic_neutral_subtle),
        INFO(R.color.personalization_semantic_info),
        SUCCESS(R.color.personalization_semantic_success),
        WARNING(R.color.personalization_semantic_warning),
        DANGER(R.color.personalization_semantic_danger)
    }

    /** Товар заказа: картинка, цена и количество — готовыми строками. */
    data class Product @JvmOverloads constructor(
        val price: CharSequence,
        val imageUrl: String? = null,
        val quantityText: CharSequence? = null
    )

    private val bar = View(context)
    private val titleView = PersonalizationTextView(context)
    private val deliveryView = PersonalizationTextView(context)
    private val productsRow = LinearLayout(context)
    private val productsScroll = HorizontalScrollView(context)
    private val button = PersonalizationButton(context)

    /** Заголовок: статус заказа словами. */
    var title: CharSequence?
        get() = titleView.text
        set(value) {
            titleView.text = value
        }

    /** Доставка под заголовком. `null` — без неё. */
    var delivery: CharSequence? = null
        set(value) {
            field = value
            deliveryView.text = value
            deliveryView.isVisible = !value.isNullOrEmpty()
        }

    var status: Status = Status.NEUTRAL
        set(value) {
            field = value
            applyStatus()
        }

    /** Товары заказа; пусто — без ленты. */
    var products: List<Product> = emptyList()
        set(value) {
            field = value
            buildProducts()
        }

    /** Загрузчик картинок товаров; `null` — Glide из SDK. */
    var imageLoader: ((ImageView, String) -> Unit)? = null
        set(value) {
            field = value
            if (products.isNotEmpty()) buildProducts()
        }

    /** Подпись кнопки; видна только с [onAction]. */
    var actionText: CharSequence? = null
        set(value) {
            field = value
            button.text = value
            applyAction()
        }

    /** Нажатие на кнопку. `null` — без кнопки. */
    var onAction: (() -> Unit)? = null
        set(value) {
            field = value
            applyAction()
        }

    /** Нажатие на карточку. */
    var onClick: (() -> Unit)? = null
        set(value) {
            field = value
            if (value == null) setOnClickListener(null) else setOnClickListener { onClick?.invoke() }
            isClickable = value != null
        }

    /** Нажатие на товар: его место в [products]. */
    var onProductClick: ((Int) -> Unit)? = null
        set(value) {
            field = value
            applyProductClicks()
        }

    init {
        orientation = VERTICAL
        // Рамка в макете занимает место, поэтому поля отсчитаны от неё.
        val border = kitDp(BORDER_DP)
        val side = kitDimen(R.dimen.personalization_spacing_padding_x) + border
        val gap = kitDimen(R.dimen.personalization_spacing_lg)
        setPadding(0, gap + border, 0, kitDimen(R.dimen.personalization_spacing_padding_y) + border)
        kitClip(R.dimen.personalization_radius_card)
        foreground = GradientDrawable().apply {
            cornerRadius = PersonalizationTheme.radius(context, R.dimen.personalization_radius_card)
            setStroke(border, kitColor(R.color.personalization_line_generic))
        }

        titleView.kitText(20, 28, emphasized = true)
        titleView.kitTextColor(R.color.personalization_text_primary)
        deliveryView.kitText(16, 20)
        deliveryView.kitTextColor(R.color.personalization_text_primary)
        deliveryView.isVisible = false
        bar.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        addView(LinearLayout(context).apply {
            orientation = HORIZONTAL
            addView(bar, LayoutParams(kitDp(BAR_DP), LayoutParams.MATCH_PARENT))
            addView(LinearLayout(context).apply {
                orientation = VERTICAL
                addView(titleView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
                addView(deliveryView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = gap })
        }, sides(side))

        productsRow.orientation = HORIZONTAL
        productsRow.setPaddingRelative(side, 0, side, 0)
        productsScroll.isHorizontalScrollBarEnabled = false
        productsScroll.overScrollMode = View.OVER_SCROLL_NEVER
        productsScroll.addView(productsRow)
        productsScroll.isVisible = false
        addView(productsScroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = gap })

        button.size = PersonalizationButton.Size.MD
        button.isVisible = false
        button.setOnClickListener { onAction?.invoke() }
        addView(button, sides(side).apply { topMargin = gap })

        applyStatus()
    }

    private fun sides(side: Int) = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
        marginStart = side
        marginEnd = side
    }

    private fun applyStatus() {
        bar.background = GradientDrawable().apply {
            cornerRadius = kitDp(BAR_DP) / 2f
            setColor(kitColor(status.colorRes))
        }
    }

    private fun buildProducts() {
        productsRow.removeAllViews()
        val gap = kitDimen(R.dimen.personalization_spacing_sm)
        products.forEachIndexed { index, product ->
            val view = PersonalizationOrderProduct(context).apply {
                price = product.price
                quantityText = product.quantityText
                image.imageView.kitLoad(product.imageUrl, imageLoader)
            }
            productsRow.addView(
                view,
                LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = if (index > 0) gap else 0 }
            )
        }
        productsScroll.isVisible = products.isNotEmpty()
        productsScroll.scrollTo(0, 0)
        applyProductClicks()
    }

    private fun applyProductClicks() {
        for (index in 0 until productsRow.childCount) {
            (productsRow.getChildAt(index) as PersonalizationOrderProduct).onClick =
                if (onProductClick == null) null else { -> onProductClick?.invoke(index) ?: Unit }
        }
    }

    private fun applyAction() {
        button.isVisible = onAction != null && !actionText.isNullOrEmpty()
    }

    private companion object {
        const val BORDER_DP = 1
        const val BAR_DP = 4
    }
}
