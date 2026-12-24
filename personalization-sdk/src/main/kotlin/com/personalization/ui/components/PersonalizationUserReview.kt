package com.personalization.ui.components

import android.content.Context
import android.util.AttributeSet
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.view.isVisible
import com.personalization.R

/**
 * Мой отзыв: о каком товаре, оценка с датой и сам отзыв.
 *
 * Источник: Figma Mobile SDK UI Kit, фрейм Card/Review/User review (708:11098). Колонка с зазором 12:
 * товар ([PersonalizationReviewedProduct]), звёзды SM слева и дата с временем 14/20 Text/Secondary
 * справа, рекомендация, части с подписями и фото. Любой части может не быть. Отзыв другого покупателя
 * о товаре — [PersonalizationProductReview].
 *
 * Статус модерации ([statusText]) — добавка кита, в макете его нет: [PersonalizationStatus] SM своей строкой между
 * звёздами с датой и рекомендацией, тоже через 12. Без текста вид прежний.
 */
class PersonalizationUserReview @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    private val product = PersonalizationReviewedProduct(context)
    private val stars = PersonalizationReviewStars(context)
    private val dateView = PersonalizationTextView(context)
    private val dividerView = PersonalizationTextView(context)
    private val timeView = PersonalizationTextView(context)
    private val dateRow = LinearLayout(context)
    private val ratingRow: PersonalizationWrapRow
    private val statusView = PersonalizationStatus(context)
    private val body = PersonalizationReviewBody(context, kitDimen(R.dimen.personalization_spacing_lg))

    /** Картинка товара: хост грузит её в `productImage.imageView`. */
    val productImage: PersonalizationProductImage
        get() = product.image

    /** Название товара. `null` — без товара. */
    var productName: CharSequence? = null
        set(value) {
            field = value
            product.name = value
            product.isVisible = !value.isNullOrEmpty()
            applyGaps()
        }

    var productBrand: CharSequence?
        get() = product.brand
        set(value) {
            product.brand = value
        }

    /** Нажатие на товар. */
    var onProductClick: (() -> Unit)?
        get() = product.onClick
        set(value) {
            product.onClick = value
        }

    /** Оценка от 0 до 5. `null` — без звёзд. */
    var rating: Float? = null
        set(value) {
            field = value
            stars.rating = value ?: 0f
            applyRatingRow()
        }

    /** Дата готовой строкой. `null` — без неё. */
    var date: CharSequence? = null
        set(value) {
            field = value
            dateView.text = value
            applyRatingRow()
        }

    /** Время готовой строкой; без него нет и черты. */
    var time: CharSequence? = null
        set(value) {
            field = value
            timeView.text = value
            applyRatingRow()
        }

    /** Статус модерации словами («On moderation»). `null` или пусто — без строки статуса. */
    var statusText: CharSequence? = null
        set(value) {
            field = value
            statusView.text = value
            statusView.isVisible = !value.isNullOrEmpty()
            applyGaps()
        }

    /** Цвет точки у [statusText]. */
    var status: PersonalizationStatus.Status = PersonalizationStatus.Status.INFO
        set(value) {
            field = value
            statusView.status = value
        }

    /** Рекомендация словами. `null` — без неё. */
    var recommendation: CharSequence?
        get() = body.recommendation
        set(value) {
            body.recommendation = value
        }

    var sections: List<PersonalizationReviewSection>
        get() = body.sections
        set(value) {
            body.sections = value
        }

    /** Адреса фото отзыва; пусто — без них. */
    var photos: List<String>
        get() = body.photos
        set(value) {
            body.photos = value
        }

    /** Загрузчик фото; `null` — Glide из SDK. */
    var imageLoader: ((ImageView, String) -> Unit)?
        get() = body.imageLoader
        set(value) {
            body.imageLoader = value
        }

    /** Нажатие на фото: его место в [photos]. */
    var onPhotoClick: ((Int) -> Unit)?
        get() = body.onPhotoClick
        set(value) {
            body.onPhotoClick = value
        }

    init {
        orientation = VERTICAL
        product.isVisible = false
        addView(product, match())

        stars.size = PersonalizationReviewStars.Size.SM
        val gap = kitDimen(R.dimen.personalization_spacing_sm)
        listOf(
            dateView to R.color.personalization_text_secondary,
            dividerView to R.color.personalization_text_hint,
            timeView to R.color.personalization_text_secondary
        ).forEach { (view, color) ->
            view.kitText(14, 20)
            view.kitTextColor(color)
            dateRow.addView(view, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                marginStart = if (view === dateView) 0 else gap
            })
        }
        dividerView.text = "|"
        dividerView.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        dateRow.orientation = HORIZONTAL
        dateRow.gravity = Gravity.CENTER_VERTICAL
        // Дата не влезает рядом со звёздами (крупный шрифт) — под ними.
        ratingRow = PersonalizationWrapRow(
            context, horizontalGap = kitDimen(R.dimen.personalization_spacing_lg), verticalGap = gap, pinEnd = true, mirrored = true
        ).apply {
            addView(stars)
            addView(dateRow)
        }
        addView(ratingRow, match())

        statusView.size = PersonalizationStatus.Size.SM
        statusView.status = status
        statusView.isVisible = false
        addView(statusView, match())

        body.onPartsChanged = ::applyGaps
        addView(body, match())
        applyRatingRow()
    }

    private fun applyRatingRow() {
        stars.isVisible = rating != null
        dateView.isVisible = !date.isNullOrEmpty()
        timeView.isVisible = !time.isNullOrEmpty()
        dividerView.isVisible = dateView.isVisible && timeView.isVisible
        dateRow.isVisible = dateView.isVisible || timeView.isVisible
        ratingRow.isVisible = stars.isVisible || dateRow.isVisible
        applyGaps()
    }

    private fun applyGaps() = kitGaps(kitDimen(R.dimen.personalization_spacing_lg))

    private fun match() = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
}
