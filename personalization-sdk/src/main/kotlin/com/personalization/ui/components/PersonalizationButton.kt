package com.personalization.ui.components

import android.content.Context
import android.content.res.ColorStateList
import android.text.TextUtils
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import androidx.annotation.ColorInt
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.appcompat.widget.AppCompatImageView
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.view.isVisible
import androidx.core.widget.ImageViewCompat
import androidx.core.widget.TextViewCompat
import com.personalization.ui.PersonalizationTheme
import com.personalization.R

/**
 * Кнопка дизайн-системы.
 *
 * Источник: Figma Mobile SDK UI Kit, секция Button (90:862), фрейм 90:869.
 * Матрица: 3 размера x 3 вида x 3 состояния x 4 конфигурации контента.
 *
 * Состояние Focus из макета — это нажатие: рисуется через state_pressed,
 * отдельным свойством не управляется. Disabled — обычный [setEnabled].
 *
 * Подпись рядом с иконкой — в одну строку: когда кнопке тесно (кнопки поровну в узкой
 * панели), она укорачивается многоточием, а иконки остаются рядом с ней по центру кнопки.
 * Подпись без иконки, как прежде, переносится на следующие строки.
 */
class PersonalizationButton @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    enum class Size(
        val fontSizeRes: Int,
        val lineHeightRes: Int,
        val letterSpacingPx: Float,
        val radiusRes: Int,
        val paddingVerticalRes: Int,
        /** Горизонтальный отступ со стороны без иконки. */
        val paddingWideRes: Int,
        /** Горизонтальный отступ со стороны с иконкой. */
        val paddingNarrowRes: Int,
        /** Отступ кнопки-иконки со всех сторон; кнопка при этом не меньше [MIN_ICON_ONLY_DP] (SM). */
        val paddingIconOnlyRes: Int,
        val iconSizeDp: Int
    ) {
        // SM берёт кегль со ступени sm, а интерлиньяж со ступени base:
        // в макете 14/24, тогда как ступень sm — это 14/20.
        LG(
            R.dimen.personalization_font_size_xl,
            R.dimen.personalization_line_height_xl,
            0f,
            R.dimen.personalization_radius_button_lg,
            R.dimen.personalization_spacing_md,
            R.dimen.personalization_spacing_xl3,
            R.dimen.personalization_spacing_xl,
            R.dimen.personalization_spacing_md,
            32
        ),
        MD(
            R.dimen.personalization_font_size_base,
            R.dimen.personalization_line_height_base,
            0f,
            R.dimen.personalization_radius_button_md,
            R.dimen.personalization_spacing_md,
            R.dimen.personalization_spacing_xl,
            R.dimen.personalization_spacing_lg,
            R.dimen.personalization_spacing_md,
            24
        ),
        SM(
            R.dimen.personalization_font_size_sm,
            R.dimen.personalization_line_height_base,
            0.05f,
            R.dimen.personalization_radius_button_sm,
            R.dimen.personalization_spacing_sm,
            R.dimen.personalization_spacing_lg,
            R.dimen.personalization_spacing_md,
            R.dimen.personalization_spacing_sm,
            20
        )
    }

    enum class ButtonView { PRIMARY, SECONDARY, GHOST }

    private val label = AppCompatTextView(context)
    private val iconStartView = AppCompatImageView(context)
    private val iconEndView = AppCompatImageView(context)

    var text: CharSequence? = null
        set(value) {
            field = value
            label.text = value
            label.isVisible = !value.isNullOrEmpty()
            applyStyle()
        }

    var size: Size = Size.LG
        set(value) {
            field = value
            applyStyle()
        }

    var buttonView: ButtonView = ButtonView.PRIMARY
        set(value) {
            field = value
            applyStyle()
        }

    /**
     * Кнопка стоит поверх тёмного (картинки-фона). В макете такие контролы берут
     * инвертированную палитру: заливка Secondary белая 5%, подпись и иконка светлые.
     * На PRIMARY не влияет — она и так светлая по тексту.
     */
    var onDark: Boolean = false
        set(value) {
            field = value
            applyColors()
        }

    /**
     * Скругление Rounded вместо радиуса размера: кнопка-иконка становится кругом.
     * Так в макете устроен крестик Close (секция Button) — кнопка MD Secondary,
     * у которой радиус переопределён на Rounded.
     */
    var rounded: Boolean = false
        set(value) {
            field = value
            applyColors()
        }

    /** Скругление, px, вместо радиуса размера (кнопка сторис, `border_radius`); `null` — по размеру. */
    internal var cornerRadiusPx: Float? = null
        set(value) {
            field = value
            applyColors()
        }

    /** Рамка внутри кнопки (кнопка сторис, `border_width`/`border_color`): толщина, px, и цвет; 0 — рамки нет. */
    internal var borderWidthPx: Int = 0
        set(value) {
            field = value
            applyColors()
        }

    @ColorInt
    internal var borderColor: Int = 0
        set(value) {
            field = value
            applyColors()
        }

    /** Заливка Semantic/Danger со светлой подписью и иконкой — удаление в просмотре фото. */
    internal var danger: Boolean = false
        set(value) {
            field = value
            applyColors()
        }

    /** Цвет иконок вместо цвета подписи; у неактивной кнопки он общий. `null` — как у подписи. */
    @ColorRes
    internal var iconColorRes: Int? = null
        set(value) {
            field = value
            applyColors()
        }

    /** Иконка перед текстом. Без текста кнопка становится кнопкой-иконкой. */
    @DrawableRes
    var iconStart: Int? = null
        set(value) {
            field = value
            value?.let(iconStartView::setImageResource)
            iconStartView.isVisible = value != null
            applyStyle()
        }

    /** Иконка после текста. */
    @DrawableRes
    var iconEnd: Int? = null
        set(value) {
            field = value
            value?.let(iconEndView::setImageResource)
            iconEndView.isVisible = value != null
            applyStyle()
        }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER
        isClickable = true
        isFocusable = true

        label.includeFontPadding = false
        label.gravity = Gravity.CENTER
        // Inter в SDK не поставляется, ближайшее системное к Emphasized 600.
        label.typeface = PersonalizationTheme.typeface(context, emphasized = true)
        // Цвет текста и тинт иконок приходят из ColorStateList родителя.
        label.isDuplicateParentStateEnabled = true
        iconStartView.isDuplicateParentStateEnabled = true
        iconEndView.isDuplicateParentStateEnabled = true

        addView(iconStartView)
        addView(label)
        addView(iconEndView)

        iconStartView.isVisible = false
        iconEndView.isVisible = false
        label.isVisible = false

        applyStyle()
    }

    override fun getAccessibilityClassName(): CharSequence = Button::class.java.name

    // Ряд меряется по порядку, и подпись забрала бы место иконки в конце: оно отложено заранее.
    override fun measureChildWithMargins(
        child: View,
        parentWidthMeasureSpec: Int,
        widthUsed: Int,
        parentHeightMeasureSpec: Int,
        heightUsed: Int
    ) {
        val reserved = if (child === label && iconEndView.isVisible) {
            val params = iconEndView.layoutParams as LayoutParams
            params.width + params.marginStart + params.marginEnd
        } else {
            0
        }
        super.measureChildWithMargins(child, parentWidthMeasureSpec, widthUsed + reserved, parentHeightMeasureSpec, heightUsed)
    }

    private fun applyStyle() {
        applyTypography()
        applyColors()
        applyMetrics()
        applyLines()
    }

    /** Одна строка с многоточием — только у подписи рядом с иконкой; без иконки подпись переносится. */
    private fun applyLines() {
        val nextToIcon = iconStartView.isVisible || iconEndView.isVisible
        label.maxLines = if (nextToIcon) 1 else Int.MAX_VALUE
        label.ellipsize = if (nextToIcon) TextUtils.TruncateAt.END else null
    }

    private fun applyTypography() {
        label.setTextSize(
            TypedValue.COMPLEX_UNIT_PX,
            resources.getDimension(size.fontSizeRes)
        )
        val lineHeight = resources.getDimensionPixelSize(size.lineHeightRes)
        TextViewCompat.setLineHeight(label, lineHeight)
        // Интерлиньяж последней строки Android не добавляет: кнопка с одной подписью
        // выходила ниже макета (MD около 35 вместо 40).
        label.minHeight = lineHeight
        // В макете трекинг задан в px, у Android он в em.
        label.setLetterSpacingCompat(
            if (size.letterSpacingPx == 0f) {
                0f
            } else {
                size.letterSpacingPx / pxToSp(resources.getDimension(size.fontSizeRes))
            }
        )
    }

    private fun applyColors() {
        val backgroundDefault = if (danger) R.color.personalization_semantic_danger else when (buttonView) {
            // Кнопка привязана к Brand/Primary, а не к Button/Primary — так в макете.
            ButtonView.PRIMARY -> R.color.personalization_brand_primary
            ButtonView.SECONDARY ->
                if (onDark) R.color.personalization_button_secondary_on_dark
                else R.color.personalization_button_secondary
            ButtonView.GHOST -> R.color.personalization_background_transparent
        }
        val backgroundPressed = if (danger) R.color.personalization_semantic_danger_subtle else when (buttonView) {
            ButtonView.PRIMARY -> R.color.personalization_button_primary_focus
            // Ghost в нажатии красится тем же, что и Secondary.
            ButtonView.SECONDARY, ButtonView.GHOST -> R.color.personalization_button_secondary_focus
        }
        val backgroundDisabled = when (buttonView) {
            ButtonView.PRIMARY -> R.color.personalization_button_primary_disabled
            ButtonView.SECONDARY -> R.color.personalization_button_secondary_disabled
            ButtonView.GHOST -> R.color.personalization_background_transparent
        }

        val radius = cornerRadiusPx ?: PersonalizationTheme.radius(
            context,
            if (rounded) R.dimen.personalization_radius_rounded else size.radiusRes
        )
        background = StateListDrawable().apply {
            addState(intArrayOf(-android.R.attr.state_enabled), fill(backgroundDisabled, radius))
            addState(intArrayOf(android.R.attr.state_pressed), fill(backgroundPressed, radius))
            addState(intArrayOf(), fill(backgroundDefault, radius))
        }

        val light = buttonView == ButtonView.PRIMARY || onDark || danger
        val foregroundDefault =
            if (light) R.color.personalization_text_light_primary else R.color.personalization_text_primary
        val foregroundDisabled =
            if (light) R.color.personalization_text_light_hint else R.color.personalization_text_hint
        label.setTextColor(foreground(foregroundDefault, foregroundDisabled))
        val icons = foreground(iconColorRes ?: foregroundDefault, foregroundDisabled)
        ImageViewCompat.setImageTintList(iconStartView, icons)
        ImageViewCompat.setImageTintList(iconEndView, icons)
    }

    private fun foreground(default: Int, disabled: Int): ColorStateList =
        ColorStateList(
            arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
            intArrayOf(
                PersonalizationTheme.color(context, disabled),
                PersonalizationTheme.color(context, default)
            )
        )

    private fun applyMetrics() {
        val iconSize = dpToPx(size.iconSizeDp)
        val gap = resources.getDimensionPixelSize(R.dimen.personalization_spacing_md)
        iconStartView.layoutParams = LayoutParams(iconSize, iconSize).apply {
            marginEnd = if (label.isVisible) gap else 0
        }
        iconEndView.layoutParams = LayoutParams(iconSize, iconSize).apply {
            marginStart = if (label.isVisible) gap else 0
        }

        val vertical = resources.getDimensionPixelSize(size.paddingVerticalRes)
        val wide = resources.getDimensionPixelSize(size.paddingWideRes)
        val narrow = resources.getDimensionPixelSize(size.paddingNarrowRes)

        if (!label.isVisible) {
            // Кнопка-иконка квадратная: 48, 40 и 32. У SM иконка 20 с отступом 4 меньше 32 —
            // недостающее добавлено отступу поровну.
            val padding = resources.getDimensionPixelSize(size.paddingIconOnlyRes)
            val extra = (dpToPx(MIN_ICON_ONLY_DP) - iconSize - padding * 2).coerceAtLeast(0)
            val start = padding + extra / 2
            val end = padding + extra - extra / 2
            setPadding(start, start, end, end)
            return
        }
        setPadding(
            if (iconStartView.isVisible) narrow else wide,
            vertical,
            if (iconEndView.isVisible) narrow else wide,
            vertical
        )
    }

    private fun fill(colorRes: Int, radius: Float): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setColor(PersonalizationTheme.color(context, colorRes))
            if (borderWidthPx > 0) setStroke(borderWidthPx, borderColor)
        }

    private fun dpToPx(dp: Int): Int =
        (dp * resources.displayMetrics.density).toInt()

    private fun pxToSp(px: Float): Float =
        px / resources.displayMetrics.scaledDensity

    private companion object {
        const val MIN_ICON_ONLY_DP = 32
    }
}
