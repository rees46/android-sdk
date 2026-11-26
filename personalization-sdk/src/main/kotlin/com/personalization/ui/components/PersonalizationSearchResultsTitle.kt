package com.personalization.ui.components

import android.content.Context
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.widget.LinearLayout
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.view.isVisible
import androidx.core.widget.TextViewCompat
import com.personalization.ui.PersonalizationTheme
import com.personalization.R

/**
 * Заголовок выдачи: поиска и категории.
 *
 * Источник: Figma Mobile SDK UI Kit, секция Title (167:3802), символы Search results (167:3807)
 * и Title/Page/Category (733:20353) — одной формы. Три ряда через 4: заголовок 20/32 с кнопкой
 * «назад» `angle-large-left` (у категории ещё стрелка к подкатегориям); ряд выдачи высотой 40
 * через 12 — фильтр и сортировка, число найденного и в конце переключатель плитка ⇄ список;
 * ряд применённых фильтров-тегов. Поля по краям — у того, кто ставит заголовок.
 * Ряд тегов прячется сам, когда их нет; в ряду выдачи без [setResults] остаётся только
 * переключатель.
 *
 * Собран из готовых компонентов: [PersonalizationTitle], [PersonalizationButton],
 * [PersonalizationButtonGroup], [PersonalizationTag].
 */
class PersonalizationSearchResultsTitle @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    /** Тег применённого фильтра: подпись и снятие по крестику. */
    data class Filter(val label: CharSequence, val onRemove: () -> Unit)

    private val titleRow = PersonalizationTitle(context)
    private val backButton = PersonalizationButton(context)
    private val viewSwitch = PersonalizationButtonGroup(context)

    private val resultsRow = LinearLayout(context)
    private val controls = LinearLayout(context)
    private val foundSlot = android.widget.FrameLayout(context)
    private var hasResults = false
    private val filtersButton = PersonalizationButton(context)
    private val sortButton = PersonalizationButton(context)
    private val foundPrefix = PersonalizationTextView(context)
    private val foundCount = PersonalizationTextView(context)
    private val foundSuffix = PersonalizationTextView(context)
    private val found = LinearLayout(context)

    private val filtersRow = LinearLayout(context)

    var text: CharSequence?
        get() = titleRow.text
        set(value) {
            titleRow.text = value
        }

    /** Индекс выбранного вида выдачи: 0 — плитка, 1 — список. */
    var selectedViewIndex: Int
        get() = viewSwitch.selectedIndex
        set(value) {
            viewSwitch.selectedIndex = value
        }

    var onBack: (() -> Unit)? = null
    var onViewChanged: ((Int) -> Unit)? = null
    var onFilters: (() -> Unit)? = null
    var onSort: (() -> Unit)? = null

    /** Нажатие на стрелку к подкатегориям рядом с заголовком. `null` — без стрелки. */
    var onSubcategories: (() -> Unit)?
        get() = titleRow.onSubcategories
        set(value) {
            titleRow.onSubcategories = value
        }

    /** Кнопки фильтров и сортировки; в макете они есть всегда, но виджет может их убрать. */
    var showFiltersButton: Boolean = true
        set(value) {
            field = value
            filtersButton.isVisible = value
            applyResultsRow()
        }

    var showSortButton: Boolean = true
        set(value) {
            field = value
            sortButton.isVisible = value
            applyResultsRow()
        }

    init {
        orientation = VERTICAL

        backButton.size = PersonalizationButton.Size.MD
        backButton.buttonView = PersonalizationButton.ButtonView.GHOST
        backButton.iconStart = R.drawable.personalization_ic_angle_large_left
        backButton.contentDescription = resources.getString(R.string.personalization_ui_back)
        backButton.setOnClickListener { onBack?.invoke() }

        viewSwitch.items = listOf(
            PersonalizationButtonGroup.Item(
                icon = R.drawable.personalization_ic_grid_2x2,
                activeIcon = R.drawable.personalization_ic_grid_2x2_fill
            ),
            PersonalizationButtonGroup.Item(
                icon = R.drawable.personalization_ic_list,
                activeIcon = R.drawable.personalization_ic_list_fill
            )
        )
        viewSwitch.onSelected = { onViewChanged?.invoke(it) }

        titleRow.setLeading(backButton)
        addView(titleRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        buildResultsRow()
        buildFiltersRow()
    }

    private fun buildResultsRow() {
        resultsRow.orientation = HORIZONTAL
        resultsRow.gravity = Gravity.CENTER_VERTICAL

        filtersButton.size = PersonalizationButton.Size.MD
        filtersButton.buttonView = PersonalizationButton.ButtonView.GHOST
        filtersButton.iconStart = R.drawable.personalization_ic_equalizer_horizontal
        filtersButton.setOnClickListener { onFilters?.invoke() }

        sortButton.size = PersonalizationButton.Size.MD
        sortButton.buttonView = PersonalizationButton.ButtonView.GHOST
        sortButton.iconStart = R.drawable.personalization_ic_arrows_up_down
        sortButton.setOnClickListener { onSort?.invoke() }

        controls.apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(filtersButton)
            addView(sortButton, marginStart(R.dimen.personalization_spacing_sm))
        }
        resultsRow.addView(controls)

        styleFound(foundPrefix, emphasized = false)
        styleFound(foundCount, emphasized = true)
        styleFound(foundSuffix, emphasized = true)

        found.apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(foundPrefix)
            addView(foundCount, marginStart(R.dimen.personalization_spacing_sm))
            addView(foundSuffix, marginStart(R.dimen.personalization_spacing_sm))
        }
        // Число занимает середину ряда: переключатель и без него стоит в конце.
        found.isVisible = false
        foundSlot.addView(found)
        resultsRow.addView(foundSlot, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        resultsRow.addView(viewSwitch, marginStart(R.dimen.personalization_spacing_lg))
        applyResultsRow()

        addView(
            resultsRow,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = resources.getDimensionPixelSize(R.dimen.personalization_spacing_sm)
            }
        )
    }

    /** Кнопки и число — только с [setResults]; без кнопок число стоит в начале ряда. */
    private fun applyResultsRow() {
        controls.isVisible = hasResults && (showFiltersButton || showSortButton)
        // Зазор 4 — только между двумя кнопками: одна стоит в начале ряда.
        (sortButton.layoutParams as? LayoutParams)?.let { sort ->
            val gap = if (showFiltersButton) resources.getDimensionPixelSize(R.dimen.personalization_spacing_sm) else 0
            if (sort.marginStart != gap) {
                sort.marginStart = gap
                sortButton.layoutParams = sort
            }
        }
        val params = foundSlot.layoutParams as? LayoutParams ?: return
        val start = if (controls.isVisible) resources.getDimensionPixelSize(R.dimen.personalization_spacing_lg) else 0
        if (params.marginStart != start) {
            params.marginStart = start
            foundSlot.layoutParams = params
        }
    }

    private fun buildFiltersRow() {
        filtersRow.orientation = HORIZONTAL
        filtersRow.isVisible = false
        addView(
            filtersRow,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = resources.getDimensionPixelSize(R.dimen.personalization_spacing_sm)
            }
        )
    }

    /**
     * Строка «найдено N товаров». Слова — параметры, локализация за интегратором.
     * Не задана — в ряду только переключатель вида. Без слова перед числом («N товаров» у категории) число
     * стоит вплотную к кнопкам, без пустого места под слово. [count] `null` — число ещё
     * неизвестно (выдача грузится): кнопки на месте, а «Найдено 0» не показывается.
     */
    fun setResults(prefix: CharSequence?, count: Int?, suffix: CharSequence?) {
        hasResults = prefix != null || suffix != null
        applyResultsRow()
        if (!hasResults) {
            found.isVisible = false
            return
        }
        found.isVisible = count != null
        foundPrefix.text = prefix
        foundPrefix.isVisible = !prefix.isNullOrEmpty()
        (foundCount.layoutParams as? MarginLayoutParams)?.let { params ->
            val start = if (foundPrefix.isVisible) resources.getDimensionPixelSize(R.dimen.personalization_spacing_sm) else 0
            if (params.marginStart != start) {
                params.marginStart = start
                foundCount.layoutParams = params
            }
        }
        foundCount.text = count?.toString()
        foundSuffix.text = suffix
    }

    /** Применённые фильтры. Пусто — ряд скрыт. */
    fun setFilters(filters: List<Filter>) {
        filtersRow.removeAllViews()
        filtersRow.isVisible = filters.isNotEmpty()
        filters.forEachIndexed { index, filter ->
            val tag = PersonalizationTag(context).apply {
                text = filter.label
                tagView = PersonalizationTag.TagView.SECONDARY
                onRemove = filter.onRemove
            }
            filtersRow.addView(
                tag,
                if (index == 0) LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
                else marginStart(R.dimen.personalization_spacing_sm)
            )
        }
    }

    private fun styleFound(view: AppCompatTextView, emphasized: Boolean) {
        view.includeFontPadding = false
        if (emphasized) {
            // Inter в SDK не поставляется, ближайшее системное к Emphasized 600.
            view.typeface = PersonalizationTheme.typeface(context, emphasized = true)
        }
        view.setTextSize(
            TypedValue.COMPLEX_UNIT_PX,
            resources.getDimension(R.dimen.personalization_font_size_sm)
        )
        TextViewCompat.setLineHeight(
            view,
            resources.getDimensionPixelSize(R.dimen.personalization_line_height_sm)
        )
        // В макете трекинг 0.05px при кегле 14, у Android он в em.
        view.setLetterSpacingCompat(0.05f / 14f)
        view.setTextColor(
            PersonalizationTheme.color(context, R.color.personalization_text_secondary)
        )
    }

    private fun marginStart(dimenRes: Int): LayoutParams =
        LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginStart = resources.getDimensionPixelSize(dimenRes)
        }
}
