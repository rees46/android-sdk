package com.personalization.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.view.isVisible
import com.personalization.R

/**
 * Общее у своего отзыва и отзыва о товаре: рекомендация 16/24 Emphasized, части с подписями
 * (16/24 Emphasized и 16/24 Text/Secondary через 4) и фото. Зазор между ними у каждого свой.
 */
@SuppressLint("ViewConstructor")
internal class PersonalizationReviewBody(context: Context, private val gap: Int) : LinearLayout(context) {

    private val recommendationView = PersonalizationTextView(context)
    private val photosView = PersonalizationReviewPhotos(context)

    var recommendation: CharSequence? = null
        set(value) {
            field = value
            recommendationView.text = value
            recommendationView.isVisible = !value.isNullOrEmpty()
            applyGaps()
        }

    var sections: List<PersonalizationReviewSection> = emptyList()
        set(value) {
            field = value.toList()
            rebuild()
        }

    var photos: List<String>
        get() = photosView.photos
        set(value) {
            photosView.photos = value
            photosView.isVisible = value.isNotEmpty()
            applyGaps()
        }

    var imageLoader: ((ImageView, String) -> Unit)?
        get() = photosView.imageLoader
        set(value) {
            photosView.imageLoader = value
        }

    var onPhotoClick: ((Int) -> Unit)?
        get() = photosView.onPhotoClick
        set(value) {
            photosView.onPhotoClick = value
        }

    init {
        orientation = VERTICAL
        recommendationView.kitText(16, 24, emphasized = true)
        recommendationView.kitTextColor(R.color.personalization_text_primary)
        recommendationView.isVisible = false
        photosView.isVisible = false
        rebuild()
    }

    private fun rebuild() {
        removeAllViews()
        addView(recommendationView, match())
        sections.forEach { section ->
            addView(LinearLayout(context).apply {
                orientation = VERTICAL
                addText(section.title, emphasized = true, color = R.color.personalization_text_primary)
                addText(section.text, emphasized = false, color = R.color.personalization_text_secondary)
                isVisible = childCount > 0
            }, match())
        }
        addView(photosView, match())
        applyGaps()
    }

    private fun LinearLayout.addText(value: CharSequence, emphasized: Boolean, color: Int) {
        if (value.isEmpty()) return
        val view = PersonalizationTextView(context).apply {
            text = value
            kitText(16, 24, emphasized)
            kitTextColor(color)
        }
        addView(view, match().apply { if (childCount > 0) topMargin = kitDimen(R.dimen.personalization_spacing_sm) })
    }

    /** Тело без единой части прячется целиком: зазора вокруг него не остаётся. */
    private fun applyGaps() {
        kitGaps(gap)
        isVisible = (0 until childCount).any { getChildAt(it).isVisible }
        onPartsChanged?.invoke()
    }

    /** Часть появилась или спряталась: отступы вокруг тела считает его хозяин. */
    var onPartsChanged: (() -> Unit)? = null

    private fun match() = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
}
