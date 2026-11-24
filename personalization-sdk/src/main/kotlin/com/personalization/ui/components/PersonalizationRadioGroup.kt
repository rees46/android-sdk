package com.personalization.ui.components

import android.content.Context
import android.util.AttributeSet
import android.widget.LinearLayout
import com.personalization.R

/**
 * Список радиокнопок с подписями, где выбран один вариант.
 *
 * В макете группы нет, строки — [PersonalizationRadioWithLabel]; шаг между ними 12,
 * как у чекбоксов в фильтрах.
 */
class PersonalizationRadioGroup @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    data class Item @JvmOverloads constructor(
        val id: String,
        val label: CharSequence,
        val isEnabled: Boolean = true
    )

    var size: PersonalizationRadioWithLabel.Size = PersonalizationRadioWithLabel.Size.MD
        set(value) {
            field = value
            rows().forEach { it.size = value }
        }

    var items: List<Item> = emptyList()
        set(value) {
            field = value
            rebuild()
        }

    /** Выбранный вариант; null — ни одного. */
    var selectedId: String? = null
        set(value) {
            field = value
            applySelection()
        }

    /** Зовётся, когда вариант выбрал пользователь. */
    var onSelected: ((Item) -> Unit)? = null

    init {
        orientation = VERTICAL
    }

    override fun setEnabled(enabled: Boolean) {
        super.setEnabled(enabled)
        applyEnabledState()
    }

    private fun rebuild() {
        removeAllViews()
        val gap = kitDimen(R.dimen.personalization_spacing_lg)
        items.forEachIndexed { index, item ->
            val row = PersonalizationRadioWithLabel(context).apply {
                text = item.label
                size = this@PersonalizationRadioGroup.size
                onCheckedChange = {
                    selectedId = item.id
                    onSelected?.invoke(item)
                }
            }
            addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                if (index > 0) topMargin = gap
            })
        }
        applyEnabledState()
        applySelection()
    }

    private fun applySelection() =
        rows().forEachIndexed { index, row -> row.isChecked = items[index].id == selectedId }

    private fun applyEnabledState() =
        rows().forEachIndexed { index, row -> row.isEnabled = isEnabled && items[index].isEnabled }

    private fun rows(): List<PersonalizationRadioWithLabel> =
        (0 until childCount).mapNotNull { getChildAt(it) as? PersonalizationRadioWithLabel }
}
