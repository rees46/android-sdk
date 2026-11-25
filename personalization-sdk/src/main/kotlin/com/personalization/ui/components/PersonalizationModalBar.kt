package com.personalization.ui.components

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.Gravity
import android.widget.LinearLayout
import com.personalization.R

/**
 * Нижняя плашка экрана.
 *
 * Источник: Figma Mobile SDK UI Kit, фрейм Modal/Template/Shopping cart (665:13604). Подложка
 * Background/Modal со скруглением Modal сверху, содержимое по нему обрезано; поля 16 по вертикали
 * и 20 по бокам, зазор 20 между содержимым. Содержимое — любые view хоста в ряд, отступы от
 * системных панелей — его же.
 *
 * В макете плашка тёмная в обеих темах: цвета берутся из тёмного набора токенов, какая бы тема
 * ни была у экрана. Чтобы тёмным было и содержимое, хост создаёт его с контекстом самой плашки
 * (`bar.context`).
 */
class PersonalizationModalBar @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(StorySupport.darkContext(context), attrs, defStyleAttr) {

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val horizontal = kitDimen(R.dimen.personalization_spacing_padding_modal)
        val vertical = kitDimen(R.dimen.personalization_spacing_xl)
        setPadding(horizontal, vertical, horizontal, vertical)
        kitBottomBar()

        // Зазор — пустой разделитель: он встаёт сам, что бы хост ни положил.
        val gap = kitDimen(R.dimen.personalization_spacing_gap_modal)
        dividerDrawable = GradientDrawable().apply { setSize(gap, gap) }
        showDividers = SHOW_DIVIDER_MIDDLE
    }
}
