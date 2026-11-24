package com.personalization.ui.components

import android.content.Context
import android.graphics.Rect
import android.graphics.drawable.StateListDrawable
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import androidx.appcompat.widget.AppCompatImageView
import androidx.appcompat.widget.AppCompatTextView
import com.personalization.R

/**
 * Выпадающий список: выбор одного варианта.
 *
 * Источник: Figma Mobile SDK UI Kit, фреймы Dropdown (733:18862) и Dropdown/Menuitem (733:18837).
 * Подложка Background/Modal, радиус Button MD, поле 4, зазор 2, тень Elevation 2. Строка 32 с
 * полями 4/12 и радиусом 6, текст 16/24 Text/Secondary; выбранная — фон Text/Brand, текст
 * Text/Light/Primary и галка справа; недоступная — Text/Hint.
 *
 * Сам по себе это обычная view. Показ под полем или кнопкой — [show]: список не уже якоря,
 * закрывается выбором, касанием мимо и кнопкой «назад», длинный прокручивается.
 */
class PersonalizationDropdown @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    data class Item @JvmOverloads constructor(
        val id: String,
        val title: CharSequence,
        val isEnabled: Boolean = true
    )

    private val column = LinearLayout(context)
    private val scroll = ScrollView(context)
    private var popup: PopupWindow? = null

    var items: List<Item> = emptyList()
        set(value) {
            field = value
            rebuild()
        }

    /** Выбранный вариант; null — ни одного. */
    var selectedId: String? = null
        set(value) {
            field = value
            rebuild()
        }

    /** Пользователь выбрал вариант. */
    var onSelect: ((Item) -> Unit)? = null

    /** Список, показанный через [show], закрылся — выбором или мимо. */
    var onDismiss: (() -> Unit)? = null

    val isShowing: Boolean
        get() = popup?.isShowing == true

    init {
        column.orientation = LinearLayout.VERTICAL
        scroll.isVerticalScrollBarEnabled = false
        scroll.overScrollMode = View.OVER_SCROLL_NEVER
        scroll.addView(column, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        val padding = kitDimen(R.dimen.personalization_spacing_sm)
        setPadding(padding, padding, padding, padding)
        background = surface()
        elevation = resources.getDimension(R.dimen.personalization_elevation_e2)
    }

    private fun surface() =
        kitRounded(context, R.color.personalization_background_modal, R.dimen.personalization_radius_button_md)

    private fun rebuild() {
        column.removeAllViews()
        val gap = kitDimen(R.dimen.personalization_spacing_xs)
        items.forEachIndexed { index, item ->
            column.addView(
                row(item),
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { if (index > 0) topMargin = gap }
            )
        }
    }

    private fun row(item: Item): View = LinearLayout(context).apply {
        val selected = item.id == selectedId
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = kitDp(32)
        val horizontal = kitDimen(R.dimen.personalization_spacing_lg)
        val vertical = kitDimen(R.dimen.personalization_spacing_sm)
        setPadding(horizontal, vertical, horizontal, vertical)
        isEnabled = item.isEnabled
        isSelected = selected
        background = if (selected) {
            kitRounded(context, R.color.personalization_text_brand, R.dimen.personalization_radius_md)
        } else {
            // Нажатия в макете нет, но без отклика список кажется мёртвым — как у Ghost-кнопки.
            StateListDrawable().apply {
                addState(
                    intArrayOf(android.R.attr.state_pressed),
                    kitRounded(context, R.color.personalization_button_secondary, R.dimen.personalization_radius_md)
                )
            }
        }

        addView(
            AppCompatTextView(context).apply {
                text = item.title
                kitText(16, 24)
                kitTextColor(
                    when {
                        selected -> R.color.personalization_text_light_primary
                        item.isEnabled -> R.color.personalization_text_secondary
                        else -> R.color.personalization_text_hint
                    }
                )
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        if (selected) {
            addView(
                AppCompatImageView(context).apply {
                    kitIcon(R.drawable.personalization_ic_check_large, R.color.personalization_text_light_primary)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                },
                LinearLayout.LayoutParams(kitDp(20), kitDp(20)).apply {
                    marginStart = kitDimen(R.dimen.personalization_spacing_md)
                }
            )
        }
        kitRole(Button::class.java)
        setOnClickListener {
            selectedId = item.id
            onSelect?.invoke(item)
            dismiss()
        }
        isClickable = item.isEnabled
    }

    /**
     * Показать список под [anchor] (или над ним, если ниже нет места). Та же view не должна
     * при этом стоять в разметке. Повторный вызов закрывает прежний показ.
     */
    fun show(anchor: View) {
        dismiss()
        (parent as? ViewGroup)?.removeView(this)

        val window = PopupWindow(anchor.context)
        // Тень и подложка — окна списка: тень view обрезал бы край окна.
        window.setBackgroundDrawable(surface())
        window.elevation = resources.getDimension(R.dimen.personalization_elevation_e2)
        elevation = 0f
        window.contentView = this
        window.isFocusable = true
        window.isOutsideTouchable = true
        window.inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED

        val frame = Rect().also(anchor::getWindowVisibleDisplayFrame)
        val gap = kitDimen(R.dimen.personalization_spacing_sm)
        val maxWidth = (frame.width() - gap * 2).coerceAtLeast(anchor.width)
        measure(
            MeasureSpec.makeMeasureSpec(maxWidth, MeasureSpec.AT_MOST),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        )
        window.width = measuredWidth.coerceIn(anchor.width.coerceAtMost(maxWidth), maxWidth)
        // Подписи могли перенестись: высота — уже при настоящей ширине.
        measure(
            MeasureSpec.makeMeasureSpec(window.width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        )
        // Куда открыть, решаем сами: PopupWindow, открывая вверх, оставил бы зазор внахлёст на якорь.
        val location = IntArray(2).also(anchor::getLocationOnScreen)
        val below = frame.bottom - (location[1] + anchor.height) - gap * 2
        val above = location[1] - frame.top - gap * 2
        val under = measuredHeight <= below || below >= above
        val available = if (under) below else above
        window.height = if (available > 0) measuredHeight.coerceAtMost(available) else measuredHeight

        window.setOnDismissListener {
            // Без родителя: показать заново можно ту же view.
            (parent as? ViewGroup)?.removeView(this)
            popup = null
            elevation = resources.getDimension(R.dimen.personalization_elevation_e2)
            onDismiss?.invoke()
        }
        popup = window
        window.showAsDropDown(anchor, 0, if (under) gap else -(anchor.height + window.height + gap), Gravity.START)
        scrollToSelected()
    }

    fun dismiss() {
        popup?.dismiss()
    }

    /** Длинный список открывается на выбранном варианте. */
    private fun scrollToSelected() {
        val index = items.indexOfFirst { it.id == selectedId }
        if (index <= 0) return
        scroll.post {
            val row = column.getChildAt(index) ?: return@post
            if (row.bottom > scroll.height) scroll.scrollTo(0, row.bottom - scroll.height)
        }
    }

    internal val rows: List<View>
        get() = (0 until column.childCount).map(column::getChildAt)
}
