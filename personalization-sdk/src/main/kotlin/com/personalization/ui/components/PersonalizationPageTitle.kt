package com.personalization.ui.components

import android.content.Context
import android.text.TextUtils
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import androidx.annotation.DrawableRes
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import com.personalization.R

/**
 * Заголовок экрана: «назад», название, действия хоста и крестик.
 *
 * Источник: Figma Mobile SDK UI Kit, фреймы _Title/Page (679:21903) и _Title/Page/Details
 * (688:7858). Высота 40, зазор 4, название 20/32 Emphasized. «Назад» — Text/Primary, крестик —
 * Text/Hint. У вида DETAILS вместо названия аватар SM, название 20/20 и описание 14/16 Text/Hint.
 *
 * Заголовок блока — [PersonalizationTitle] (24/36), раздела — [PersonalizationSectionTitle].
 */
class PersonalizationPageTitle @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    enum class Variant { PAGE, DETAILS }

    private val backButton = iconButton(R.drawable.personalization_ic_angle_large_left)
    private val closeButton = iconButton(R.drawable.personalization_ic_cross_large)
    private val titleView = PersonalizationTextView(context)
    private val descriptionView = PersonalizationTextView(context)
    private val actions = LinearLayout(context)

    /** Аватар вида DETAILS: инициалы и картинку задаёт хост. */
    val avatar = PersonalizationAvatar(context)

    var variant: Variant = Variant.PAGE
        set(value) {
            field = value
            applyVariant()
        }

    var text: CharSequence?
        get() = titleView.text
        set(value) {
            titleView.text = value
        }

    /** Вторая строка вида DETAILS. */
    var description: CharSequence? = null
        set(value) {
            field = value
            descriptionView.text = value
            applyVariant()
        }

    var showBack: Boolean = true
        set(value) {
            field = value
            backButton.isVisible = value
        }

    var showClose: Boolean = false
        set(value) {
            field = value
            closeButton.isVisible = value
        }

    var onBack: (() -> Unit)? = null
    var onClose: (() -> Unit)? = null

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = kitDp(HEIGHT_DP)
        val gap = kitDimen(R.dimen.personalization_spacing_sm)

        backButton.contentDescription = resources.getString(R.string.personalization_ui_back)
        backButton.setOnClickListener { onBack?.invoke() }
        addView(backButton, wrap().apply { marginEnd = gap })

        avatar.size = PersonalizationAvatar.Size.SM
        // Название рядом: буквы аватара отдельно не читаются.
        avatar.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        addView(avatar, wrap().apply { marginEnd = kitDimen(R.dimen.personalization_spacing_md) })

        titleView.maxLines = 1
        titleView.ellipsize = TextUtils.TruncateAt.END
        titleView.kitTextColor(R.color.personalization_text_primary)
        ViewCompat.setAccessibilityHeading(titleView, true)
        descriptionView.maxLines = 1
        descriptionView.ellipsize = TextUtils.TruncateAt.END
        descriptionView.kitText(14, 16)
        descriptionView.kitTextColor(R.color.personalization_text_hint)
        addView(LinearLayout(context).apply {
            orientation = VERTICAL
            addView(titleView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            addView(descriptionView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = gap })
        }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))

        actions.orientation = HORIZONTAL
        actions.gravity = Gravity.CENTER_VERTICAL
        actions.isVisible = false
        addView(actions, wrap().apply { marginStart = gap })

        closeButton.iconColorRes = R.color.personalization_text_hint
        closeButton.contentDescription = resources.getString(R.string.personalization_ui_close)
        closeButton.setOnClickListener { onClose?.invoke() }
        closeButton.isVisible = false
        addView(closeButton, wrap().apply { marginStart = gap })

        applyVariant()
    }

    /** Действия справа от названия, по порядку, с зазором 4. Без аргументов — убрать. */
    fun setActions(vararg views: View) {
        actions.removeAllViews()
        val gap = kitDimen(R.dimen.personalization_spacing_sm)
        views.forEachIndexed { index, view ->
            actions.addView(view, wrap().apply { if (index > 0) marginStart = gap })
        }
        actions.isVisible = views.isNotEmpty()
    }

    private fun applyVariant() {
        val details = variant == Variant.DETAILS
        avatar.isVisible = details
        descriptionView.isVisible = details && !description.isNullOrEmpty()
        titleView.kitText(20, if (details) 20 else 32, emphasized = true)
        // 20/20 и 14/16 уже высоты шрифта, и две строки с зазором 4 вышли бы за 40: лишнее — из зазора.
        val overflow = titleView.fontOverflow() + descriptionView.fontOverflow()
        (descriptionView.layoutParams as LayoutParams).topMargin =
            (kitDimen(R.dimen.personalization_spacing_sm) - overflow).coerceAtLeast(0)
    }

    private fun AppCompatTextView.fontOverflow(): Int =
        (paint.getFontMetricsInt(null) - lineHeight).coerceAtLeast(0)

    private fun iconButton(@DrawableRes icon: Int) = PersonalizationButton(context).apply {
        size = PersonalizationButton.Size.MD
        buttonView = PersonalizationButton.ButtonView.GHOST
        iconStart = icon
    }

    private fun wrap() = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)

    private companion object {
        const val HEIGHT_DP = 40
    }
}
