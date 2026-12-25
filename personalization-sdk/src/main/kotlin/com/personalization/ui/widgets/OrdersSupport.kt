package com.personalization.ui.widgets

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.view.isVisible
import com.personalization.R
import com.personalization.ui.components.PersonalizationOrderCard
import com.personalization.ui.components.PersonalizationOrderProduct
import com.personalization.ui.components.PersonalizationTextView
import com.personalization.ui.components.kitColor
import com.personalization.ui.components.kitDimen
import com.personalization.ui.components.kitDp
import com.personalization.ui.components.kitLoad
import com.personalization.ui.components.kitText
import com.personalization.ui.components.kitTextColor

/** Подпись количества по умолчанию: «1 pc», «2 pcs». */
internal fun defaultOrderQuantityText(quantity: Int): CharSequence = if (quantity == 1) "1 pc" else "$quantity pcs"

/** Подпись количества на товаре заказа функцией хоста; 0 и меньше — без подписи (функция не зовётся). */
internal fun orderQuantityText(text: (Int) -> CharSequence, quantity: Int): CharSequence? =
    if (quantity > 0) text(quantity) else null

/** Текст хоста или, когда его нет (`null`, пустая строка), текст по умолчанию. */
internal fun CharSequence?.orDefault(default: CharSequence): CharSequence = this?.takeIf { it.isNotEmpty() } ?: default

/**
 * Лента товаров заказа на экране деталей: [PersonalizationOrderProduct] с зазором 4, от поля экрана и под правый
 * край, как в карточке заказа.
 */
internal class OrderProductsStrip(context: Context) : HorizontalScrollView(context) {

    private val row = LinearLayout(context)

    init {
        isHorizontalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        row.orientation = LinearLayout.HORIZONTAL
        val side = kitDimen(R.dimen.personalization_spacing_padding_x)
        row.setPaddingRelative(side, 0, side, 0)
        addView(row)
    }

    /** Товары в ленте; [onClick] — нажатие на товар, `null` — товары не нажимаются. */
    fun set(
        items: List<PersonalizationOrderItem>,
        quantityText: (Int) -> CharSequence,
        imageLoader: ((ImageView, String) -> Unit)?,
        onClick: ((PersonalizationOrderItem) -> Unit)?
    ) {
        row.removeAllViews()
        val gap = kitDimen(R.dimen.personalization_spacing_sm)
        items.forEachIndexed { index, item ->
            val view = PersonalizationOrderProduct(context).apply {
                price = item.price
                this.quantityText = orderQuantityText(quantityText, item.quantity)
                contentDescription = listOfNotNull(item.name?.takeIf { it.isNotEmpty() }, item.price, this.quantityText)
                    .joinToString(", ")
                image.imageView.kitLoad(item.imageUrl, imageLoader)
                this.onClick = onClick?.let { handler -> { handler(item) } }
            }
            row.addView(view, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                marginStart = if (index > 0) gap else 0
            })
        }
        isVisible = items.isNotEmpty()
        scrollTo(0, 0)
    }

    /** Товары ленты по порядку. */
    internal val products: List<PersonalizationOrderProduct>
        get() = (0 until row.childCount).map { row.getChildAt(it) as PersonalizationOrderProduct }
}

/**
 * Шапка заказа на экране деталей — как у карточки заказа, но без рамки: полоса 4 цвета статуса, через 12 статус
 * 20/28 Emphasized Text/Primary и доставка 16/20 Text/Hint.
 */
internal class OrderHeaderView(context: Context) : LinearLayout(context) {

    private val bar = View(context)
    internal val statusView = PersonalizationTextView(context)
    internal val deliveryView = PersonalizationTextView(context)

    init {
        orientation = HORIZONTAL
        bar.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        addView(bar, LayoutParams(kitDp(BAR_DP), LayoutParams.MATCH_PARENT))
        statusView.kitText(20, 28, emphasized = true)
        statusView.kitTextColor(R.color.personalization_text_primary)
        deliveryView.kitText(16, 20)
        deliveryView.kitTextColor(R.color.personalization_text_hint)
        addView(LinearLayout(context).apply {
            orientation = VERTICAL
            addView(statusView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            addView(deliveryView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = kitDimen(R.dimen.personalization_spacing_lg) })
    }

    /** Цвет полосы — последний заданный; для тестов. */
    internal var status: PersonalizationOrderCard.Status = PersonalizationOrderCard.Status.NEUTRAL
        private set

    fun set(order: PersonalizationOrder?) {
        statusView.text = order?.statusText
        deliveryView.text = order?.delivery
        deliveryView.isVisible = !order?.delivery.isNullOrEmpty()
        status = order?.status ?: PersonalizationOrderCard.Status.NEUTRAL
        bar.background = GradientDrawable().apply {
            cornerRadius = kitDp(BAR_DP) / 2f
            setColor(kitColor(status.colorRes))
        }
    }

    private companion object {
        const val BAR_DP = 4
    }
}
