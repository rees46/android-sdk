package com.personalization.ui.components

import android.content.Context
import android.util.AttributeSet
import android.view.Gravity
import android.widget.LinearLayout
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.appcompat.widget.AppCompatImageView
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import com.personalization.R

/**
 * Состояние экрана: иконка, заголовок, текст и кнопка — пустая корзина, «заказ оформлен».
 *
 * Источник: Figma Mobile SDK UI Kit, фрейм State (657:12298). Всё по центру, поля 16 сверху и
 * по бокам и 64 снизу; иконка 80, заголовок 24/36 Emphasized, текст 18/28 Text/Secondary с
 * зазором 8, через 24 — основная кнопка MD. Любой части может не быть.
 *
 * Пустая выдача одной строкой текста — [PersonalizationEmptyState].
 */
class PersonalizationState @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    /** Цвет иконки: у обычного состояния Semantic/Neutral Subtle, у успеха Semantic/Success. */
    enum class Tone(internal val colorRes: Int) {
        NEUTRAL(R.color.personalization_semantic_neutral_subtle),
        SUCCESS(R.color.personalization_semantic_success)
    }

    private val content = LinearLayout(context)
    private val iconView = AppCompatImageView(context)
    private val titleView = PersonalizationTextView(context)
    private val messageView = PersonalizationTextView(context)
    private val button = PersonalizationButton(context)

    @DrawableRes
    var icon: Int? = null
        set(value) {
            field = value
            value?.let(iconView::setImageResource)
            applyParts()
        }

    var tone: Tone = Tone.NEUTRAL
        set(value) {
            field = value
            iconColor = value.colorRes
        }

    /** Цвет иконки — тот, что у [tone]; экраны кита ставят свой (успех регистрации — Brand/Primary). */
    @ColorRes
    internal var iconColor: Int = tone.colorRes
        set(value) {
            field = value
            iconView.kitTint(value)
        }

    var title: CharSequence? = null
        set(value) {
            field = value
            titleView.text = value
            applyParts()
        }

    var message: CharSequence? = null
        set(value) {
            field = value
            messageView.text = value
            applyParts()
        }

    /** Подпись кнопки; `null` — без кнопки. */
    var actionText: CharSequence? = null
        set(value) {
            field = value
            button.text = value
            applyParts()
        }

    var onAction: (() -> Unit)? = null

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER
        val padding = kitDimen(R.dimen.personalization_spacing_padding_x)
        setPadding(padding, kitDimen(R.dimen.personalization_spacing_padding_y), padding, kitDimen(R.dimen.personalization_spacing_xl7))

        content.orientation = VERTICAL
        content.gravity = Gravity.CENTER_HORIZONTAL
        addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        iconView.kitTint(iconColor)
        iconView.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        content.addView(iconView, LayoutParams(kitDp(ICON_DP), kitDp(ICON_DP)))

        titleView.gravity = Gravity.CENTER
        titleView.kitText(24, 36, emphasized = true)
        titleView.kitTextColor(R.color.personalization_text_primary)
        ViewCompat.setAccessibilityHeading(titleView, true)
        content.addView(titleView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        messageView.gravity = Gravity.CENTER
        messageView.kitText(18, 28)
        messageView.kitTextColor(R.color.personalization_text_secondary)
        content.addView(messageView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        button.size = PersonalizationButton.Size.MD
        button.setOnClickListener { onAction?.invoke() }
        addView(button, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))

        applyParts()
    }

    /** Зазор — только между тем, что есть. */
    private fun applyParts() {
        iconView.isVisible = icon != null
        titleView.isVisible = !title.isNullOrEmpty()
        messageView.isVisible = !message.isNullOrEmpty()
        content.isVisible = iconView.isVisible || titleView.isVisible || messageView.isVisible
        button.isVisible = !actionText.isNullOrEmpty()

        val gap = kitDimen(R.dimen.personalization_spacing_md)
        (titleView.layoutParams as LayoutParams).topMargin = if (iconView.isVisible) gap else 0
        (messageView.layoutParams as LayoutParams).topMargin = if (iconView.isVisible || titleView.isVisible) gap else 0
        (button.layoutParams as LayoutParams).topMargin =
            if (content.isVisible) kitDimen(R.dimen.personalization_spacing_xl3) else 0
        requestLayout()
    }

    private companion object {
        const val ICON_DP = 80
    }
}
