package com.personalization.ui.components

import android.content.Context
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import androidx.annotation.DrawableRes
import androidx.appcompat.widget.AppCompatImageView
import androidx.appcompat.widget.AppCompatTextView
import com.personalization.R

/**
 * Группа кнопок (сегментированный переключатель).
 *
 * Источник: Figma Mobile SDK UI Kit, секция Button Group (185:5253):
 * фрейм Base Button (185:5315) — сегмент, фрейм Button Group (185:5484) — сама группа,
 * Base (652:11207) — подложка. Сегменты бывают с иконкой ([items]) и с текстом ([texts]).
 *
 * Размер — MD и SM, число сегментов не ограничено.
 */
class PersonalizationButtonGroup @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    enum class Size(
        val radiusRes: Int,
        /** Отступ сегмента: 6dp в MD и 2dp в SM, обоих значений нет в шкале спейсингов. */
        val paddingDp: Int,
        val iconSizeDp: Int,
        internal val containerRadiusRes: Int,
        internal val textPaddingHorizontalDp: Int,
        internal val textSizeSp: Int
    ) {
        MD(R.dimen.personalization_radius_segmented_md, 6, 24, R.dimen.personalization_radius_button_md, 16, 16),
        SM(R.dimen.personalization_radius_segmented_sm, 2, 20, R.dimen.personalization_radius_button_sm, 12, 14)
    }

    /** Вид: primary — выбранный сегмент брендовый, secondary — нейтральный с тёмным текстом. */
    enum class GroupView { PRIMARY, SECONDARY }

    /**
     * Сегмент группы.
     *
     * @param activeIcon иконка выбранного сегмента; по умолчанию та же. Переключатель вида
     * выдачи в макете одних и тех же `grid-2x2` и `list` в обоих состояниях.
     */
    data class Item(
        @DrawableRes val icon: Int,
        @DrawableRes val activeIcon: Int = icon
    )

    var size: Size = Size.MD
        set(value) {
            field = value
            applyContainer()
            rebuild()
        }

    var groupView: GroupView = GroupView.PRIMARY
        set(value) {
            field = value
            applySelection()
        }

    var items: List<Item> = emptyList()
        set(value) {
            field = value
            if (selectedIndex >= value.size && texts.isEmpty()) selectedIndex = 0
            rebuild()
        }

    /** Подписи текстовых сегментов. Не пусто — группа текстовая, [items] в ней не участвуют. */
    var texts: List<CharSequence> = emptyList()
        set(value) {
            field = value
            if (selectedIndex >= value.size) selectedIndex = 0
            rebuild()
        }

    /** Подписи сегментов-иконок для экранного чтеца, по порядку [items]. */
    var itemDescriptions: List<CharSequence> = emptyList()
        set(value) {
            field = value
            rebuild()
        }

    var selectedIndex: Int = 0
        set(value) {
            field = value
            applySelection()
        }

    /** Зовётся при выборе сегмента пользователем. */
    var onSelected: ((Int) -> Unit)? = null

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val inset = kitDimen(R.dimen.personalization_spacing_xs)
        setPadding(inset, inset, inset, inset)
        applyContainer()
    }

    private fun applyContainer() {
        background = kitRounded(context, R.color.personalization_button_secondary, size.containerRadiusRes)
    }

    private fun rebuild() {
        removeAllViews()
        val gap = kitDimen(R.dimen.personalization_spacing_xs)
        val segments = if (texts.isNotEmpty()) texts.map(::textSegment) else items.map { iconSegment() }
        segments.forEachIndexed { index, segment ->
            segment.isClickable = true
            segment.kitRole(Button::class.java)
            PersonalizationTouchTarget.install(segment)
            segment.setOnClickListener {
                selectedIndex = index
                onSelected?.invoke(index)
            }
            (segment.layoutParams as LayoutParams).marginStart = if (index > 0) gap else 0
            addView(segment)
        }
        applySelection()
    }

    private fun iconSegment(): View {
        val padding = kitDp(size.paddingDp)
        val side = kitDp(size.iconSizeDp) + padding * 2
        return AppCompatImageView(context).apply {
            setPadding(padding, padding, padding, padding)
            layoutParams = LayoutParams(side, side)
        }
    }

    private fun textSegment(text: CharSequence): View =
        PersonalizationTextView(context).apply {
            this.text = text
            gravity = Gravity.CENTER
            maxLines = 1
            kitText(size.textSizeSp, 24, emphasized = true)
            val horizontal = kitDp(size.textPaddingHorizontalDp)
            val vertical = kitDp(size.paddingDp)
            setPadding(horizontal, vertical, horizontal, vertical)
            // Группа, растянутая хостом, делит ширину между подписями; ужатая — по подписям.
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, 1f)
        }

    private fun applySelection() {
        val activeBackground = when (groupView) {
            // Сегмент привязан к Brand/Primary, а не к Button/Primary — так в макете.
            GroupView.PRIMARY -> R.color.personalization_brand_primary
            GroupView.SECONDARY -> R.color.personalization_button_secondary_focus
        }
        val activeForeground = when (groupView) {
            GroupView.PRIMARY -> R.color.personalization_text_light_primary
            GroupView.SECONDARY -> R.color.personalization_text_primary
        }
        for (index in 0 until childCount) {
            val segment = getChildAt(index)
            val active = index == selectedIndex
            val foreground = if (active) activeForeground else R.color.personalization_text_hint
            segment.isSelected = active
            segment.background = kitRounded(
                context,
                if (active) activeBackground else R.color.personalization_background_transparent,
                size.radiusRes
            )
            when (segment) {
                is AppCompatImageView -> items.getOrNull(index)?.let { item ->
                    segment.kitIcon(if (active) item.activeIcon else item.icon, foreground)
                    segment.contentDescription = itemDescriptions.getOrNull(index)
                }
                is AppCompatTextView -> segment.kitTextColor(foreground)
            }
        }
    }
}
