package com.personalization.ui.components

import android.content.Context
import android.util.AttributeSet
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import androidx.annotation.DrawableRes
import androidx.appcompat.widget.AppCompatImageView
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.view.isVisible
import com.personalization.R

/**
 * Строка меню кабинета: иконка, подпись, бейдж и стрелка.
 *
 * Источник: Figma Mobile SDK UI Kit, фрейм Navigation/Menuitem (679:23922). Высота 32, зазор 16;
 * иконка и стрелка 32 Text/Hint, подпись 18/28 Text/Primary, бейдж — [PersonalizationBadge]
 * Primary MD. Иконки, бейджа и стрелки может не быть.
 *
 * Нажатие — [setOnClickListener], как у кнопки.
 */
class PersonalizationMenuItem @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    private val iconView = AppCompatImageView(context)
    private val label = AppCompatTextView(context)
    private val badgeView = PersonalizationBadge(context)
    private val arrow = AppCompatImageView(context)

    var text: CharSequence?
        get() = label.text
        set(value) {
            label.text = value
        }

    /** Иконка слева; `null` — без неё. */
    @DrawableRes
    var icon: Int? = null
        set(value) {
            field = value
            value?.let(iconView::setImageResource)
            iconView.isVisible = value != null
        }

    /** Текст бейджа, обычно число; пусто — без бейджа. */
    var badge: CharSequence? = null
        set(value) {
            field = value
            badgeView.text = value
            badgeView.isVisible = !value.isNullOrEmpty()
        }

    var showArrow: Boolean = true
        set(value) {
            field = value
            arrow.isVisible = value
        }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = kitDp(SIDE_DP)
        val gap = kitDimen(R.dimen.personalization_spacing_xl)

        iconView.kitTint(R.color.personalization_text_hint)
        iconView.isVisible = false
        iconView.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        addView(iconView, LayoutParams(kitDp(SIDE_DP), kitDp(SIDE_DP)).apply { marginEnd = gap })

        label.kitText(18, 28)
        label.kitTextColor(R.color.personalization_text_primary)
        addView(label, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))

        badgeView.size = PersonalizationBadge.Size.MD
        badgeView.badgeView = PersonalizationBadge.BadgeView.PRIMARY
        badgeView.isVisible = false
        addView(badgeView, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = gap })

        arrow.kitIcon(R.drawable.personalization_ic_angle_right, R.color.personalization_text_hint)
        arrow.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        addView(arrow, LayoutParams(kitDp(SIDE_DP), kitDp(SIDE_DP)).apply { marginStart = gap })

        PersonalizationTouchTarget.install(this)
    }

    override fun getAccessibilityClassName(): CharSequence =
        if (isClickable) Button::class.java.name else super.getAccessibilityClassName()

    private companion object {
        const val SIDE_DP = 32
    }
}
