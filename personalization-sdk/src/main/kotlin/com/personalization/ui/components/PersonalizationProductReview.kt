package com.personalization.ui.components

import android.content.Context
import android.util.AttributeSet
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.view.isVisible
import com.personalization.R

/**
 * Отзыв покупателя о товаре.
 *
 * Источник: Figma Mobile SDK UI Kit, страница ProductReviews (699:15086). Поля и зазор 16: аватар SM
 * с именем 18/28 Emphasized и датой 14/20 Text/Hint на одной линии (не влезает — дата на следующей
 * строке), звёзды SM, рекомендация, части с подписями и фото — как у [PersonalizationUserReview].
 */
class PersonalizationProductReview @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    /** Аватар автора: инициалы и картинку задаёт хост. */
    val avatar = PersonalizationAvatar(context)

    private val nameView = PersonalizationTextView(context)
    private val dateView = PersonalizationTextView(context)
    private val stars = PersonalizationReviewStars(context)
    private val body = PersonalizationReviewBody(context, kitDimen(R.dimen.personalization_spacing_xl))

    /** Имя автора. */
    var author: CharSequence?
        get() = nameView.text
        set(value) {
            nameView.text = value
        }

    /** Дата готовой строкой. `null` — без неё. */
    var date: CharSequence? = null
        set(value) {
            field = value
            dateView.text = value
            dateView.isVisible = !value.isNullOrEmpty()
        }

    /** Оценка от 0 до 5. `null` — без звёзд. */
    var rating: Float? = null
        set(value) {
            field = value
            stars.rating = value ?: 0f
            stars.isVisible = value != null
            applyGaps()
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
        val padding = kitDimen(R.dimen.personalization_spacing_xl)
        val gap = kitDimen(R.dimen.personalization_spacing_md)
        setPadding(padding, padding, padding, padding)

        avatar.size = PersonalizationAvatar.Size.SM
        nameView.kitText(18, 28, emphasized = true)
        nameView.kitTextColor(R.color.personalization_text_primary)
        dateView.kitText(14, 20)
        dateView.kitTextColor(R.color.personalization_text_hint)
        dateView.isVisible = false
        addView(LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(avatar, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
            addView(
                PersonalizationWrapRow(context, horizontalGap = gap, verticalGap = 0, pinEnd = false, alignBottom = true, mirrored = true).apply {
                    addView(nameView)
                    addView(dateView)
                },
                LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = gap }
            )
        }, match())

        stars.size = PersonalizationReviewStars.Size.SM
        stars.isVisible = false
        addView(stars, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        body.onPartsChanged = ::applyGaps
        addView(body, match())
        applyGaps()
    }

    private fun applyGaps() = kitGaps(kitDimen(R.dimen.personalization_spacing_xl))

    private fun match() = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
}
