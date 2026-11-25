package com.personalization.ui.components

import android.content.Context
import android.util.AttributeSet
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import androidx.appcompat.widget.AppCompatImageView
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import com.personalization.R

/**
 * Предупреждение у нижнего края экрана.
 *
 * Источник: Figma Mobile SDK UI Kit, фрейм Modal/Template/Subscription alert (730:17478). Иконка 48
 * Semantic/Warning Heavy, текст 16/24 Text/Secondary, крестик 32 Text/Secondary; иконка и крестик
 * с непрозрачностью 65%, текст без неё. Поля и скругление, как у [PersonalizationModalBar], зазор 8.
 *
 * В макете плашка тёмная в обеих темах: цвета берутся из тёмного набора токенов, какая бы тема
 * ни была у экрана.
 */
class PersonalizationAlertBar @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(StorySupport.darkContext(context), attrs, defStyleAttr) {

    private val icon = AppCompatImageView(getContext())
    private val label = AppCompatTextView(getContext())
    private val close = AppCompatImageView(getContext())

    var text: CharSequence?
        get() = label.text
        set(value) {
            label.text = value
        }

    var showClose: Boolean = true
        set(value) {
            field = value
            close.isVisible = value
        }

    var onClose: (() -> Unit)? = null

    init {
        orientation = HORIZONTAL
        gravity = Gravity.TOP
        val horizontal = kitDimen(R.dimen.personalization_spacing_padding_modal)
        val vertical = kitDimen(R.dimen.personalization_spacing_xl)
        setPadding(horizontal, vertical, horizontal, vertical)
        kitBottomBar()
        val gap = kitDimen(R.dimen.personalization_spacing_md)

        icon.kitIcon(R.drawable.personalization_ic_exclamation_circle, R.color.personalization_semantic_warning_heavy)
        icon.alpha = ICON_OPACITY
        icon.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        addView(icon, LayoutParams(kitDp(ICON_DP), kitDp(ICON_DP)))

        label.kitText(16, 24)
        label.kitTextColor(R.color.personalization_text_secondary)
        ViewCompat.setAccessibilityLiveRegion(label, ViewCompat.ACCESSIBILITY_LIVE_REGION_POLITE)
        addView(label, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = gap })

        close.kitIcon(R.drawable.personalization_ic_cross, R.color.personalization_text_secondary)
        close.alpha = ICON_OPACITY
        close.contentDescription = resources.getString(R.string.personalization_ui_close)
        close.kitRole(Button::class.java)
        close.setOnClickListener { onClose?.invoke() }
        PersonalizationTouchTarget.install(close)
        addView(close, LayoutParams(kitDp(CLOSE_DP), kitDp(CLOSE_DP)).apply { marginStart = gap })
    }

    private companion object {
        const val ICON_DP = 48
        const val CLOSE_DP = 32

        /** Непрозрачность слоя в макете, не токен. */
        const val ICON_OPACITY = 0.65f
    }
}
