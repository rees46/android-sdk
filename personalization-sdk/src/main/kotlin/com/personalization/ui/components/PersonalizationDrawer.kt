package com.personalization.ui.components

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Parcelable
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.appcompat.widget.AppCompatImageView
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.personalization.R
import com.personalization.ui.PersonalizationTheme

/**
 * Меню каталога на весь экран.
 *
 * Источник: Figma Mobile SDK UI Kit, фреймы Drawer/Catalog (815:14081), Drawer/Title (746:21554),
 * Drawer/Menuitem (735:21277), Scrollbar (746:21622). Фон Background/Generic, поля 16.
 *
 * Первый экран — категории верхнего уровня строками 40 со стрелкой у тех, где есть вложенные.
 * Нажатие на такую открывает её экран: вложенные категории строками 32 и под каждой — её
 * собственные, с отступами 32, 40 и 48 по уровню. Категория с вложенными набрана Emphasized
 * Text/Primary и открывает свой экран, без них — обычная Text/Secondary и зовёт [onSelect].
 * Отмеченная [activeId] — Text/Brand со стрелкой впереди.
 *
 * Стек экранов ведёт сам компонент: «назад» возвращает на прежний экран на то же место списка.
 * Системную кнопку «назад» хост направляет в [back].
 */
class PersonalizationDrawer @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    /** Категория. [children] — вложенные, пусто у конечной. */
    class Item @JvmOverloads constructor(
        val id: String,
        val title: CharSequence,
        val children: List<Item> = emptyList()
    )

    /** Строка экрана: категория и её уровень, 1…4. */
    internal class Row(val item: Item, val level: Int)

    private class Screen(val item: Item, var scroll: Parcelable? = null)

    private val titleRow = LinearLayout(context)
    private val backButton = AppCompatImageView(context)
    private val closeButton = AppCompatImageView(context)
    private val titleView = AppCompatTextView(context)
    private val list = RecyclerView(context)
    private val scrollbar = Scrollbar(context)
    private val layoutManager = LinearLayoutManager(context)
    private val rowsAdapter = RowsAdapter()
    private val stack = ArrayList<Screen>()
    private var rootScroll: Parcelable? = null

    /** Заголовок первого экрана; у остальных — название открытой категории. */
    var title: CharSequence? = null
        set(value) {
            field = value
            applyTitle()
        }

    /** Категории верхнего уровня. Новый список открывается с первого экрана. */
    var items: List<Item> = emptyList()
        set(value) {
            field = value
            stack.clear()
            rootScroll = null
            applyScreen(null)
        }

    /** Категория, на экране которой пользователь сейчас. */
    var activeId: String? = null
        set(value) {
            field = value
            rowsAdapter.notifyDataSetChanged()
        }

    /** Выбрана конечная категория. */
    var onSelect: ((Item) -> Unit)? = null

    /** Пользователь вернулся на прежний экран — компонент его уже показал. */
    var onBack: (() -> Unit)? = null

    var onClose: (() -> Unit)? = null

    /** Уровень открытого экрана: 1 у первого. */
    val level: Int
        get() = stack.size + 1

    init {
        orientation = VERTICAL
        setBackgroundColor(kitColor(R.color.personalization_background_generic))
        val padding = kitDimen(R.dimen.personalization_spacing_xl)
        setPadding(0, padding, 0, padding)
        val gap = kitDimen(R.dimen.personalization_spacing_md)

        titleRow.orientation = HORIZONTAL
        titleRow.setPadding(padding, 0, padding, gap)
        // В меню каталога цвета иконок свои: у самого Drawer/Title они были Text/Primary.
        iconButton(
            backButton, R.drawable.personalization_ic_angle_large_left,
            R.color.personalization_text_secondary, R.string.personalization_ui_back
        )
        backButton.setOnClickListener { back() }
        titleRow.addView(backButton, LayoutParams(kitDp(ICON_DP), kitDp(ICON_DP)).apply { marginEnd = gap })
        titleView.kitText(20, 24, emphasized = true)
        titleView.kitTextColor(R.color.personalization_text_primary)
        ViewCompat.setAccessibilityHeading(titleView, true)
        titleRow.addView(titleView, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        iconButton(
            closeButton, R.drawable.personalization_ic_cross_large,
            R.color.personalization_text_hint, R.string.personalization_ui_close
        )
        closeButton.setOnClickListener { onClose?.invoke() }
        titleRow.addView(closeButton, LayoutParams(kitDp(ICON_DP), kitDp(ICON_DP)).apply { marginStart = gap })
        addView(titleRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        list.layoutManager = layoutManager
        list.adapter = rowsAdapter
        list.itemAnimator = null
        list.isVerticalScrollBarEnabled = false
        list.setPadding(padding, 0, padding, 0)
        list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) = scrollbar.update(recyclerView)
        })
        list.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> scrollbar.update(list) }
        scrollbar.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        addView(FrameLayout(context).apply {
            addView(list, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            // Полоса стоит в поле справа от списка: 16 поля минус её 10 — шесть до края.
            addView(
                scrollbar,
                FrameLayout.LayoutParams(kitDp(Scrollbar.WIDTH_DP), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END).apply {
                    marginEnd = padding - kitDp(Scrollbar.WIDTH_DP)
                }
            )
        }, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        applyScreen(null)
    }

    private fun iconButton(view: AppCompatImageView, icon: Int, tint: Int, description: Int) {
        view.kitIcon(icon, tint)
        view.contentDescription = resources.getString(description)
        view.kitRole(Button::class.java)
        PersonalizationTouchTarget.install(view)
    }

    /** На прежний экран. `false` — уже первый, и закрывать меню решает хост. */
    fun back(): Boolean {
        if (stack.isEmpty()) return false
        stack.removeAt(stack.lastIndex)
        applyScreen(if (stack.isEmpty()) rootScroll else stack.last().scroll)
        onBack?.invoke()
        return true
    }

    private fun open(item: Item) {
        val scroll = layoutManager.onSaveInstanceState()
        if (stack.isEmpty()) rootScroll = scroll else stack.last().scroll = scroll
        stack += Screen(item)
        applyScreen(null)
    }

    private fun applyScreen(scroll: Parcelable?) {
        applyTitle()
        backButton.isVisible = stack.isNotEmpty()
        rowsAdapter.rows = buildRows()
        rowsAdapter.notifyDataSetChanged()
        if (scroll != null) layoutManager.onRestoreInstanceState(scroll) else layoutManager.scrollToPositionWithOffset(0, 0)
    }

    private fun applyTitle() {
        titleView.text = if (stack.isEmpty()) title else stack.last().item.title
    }

    /** На первом экране — только верхний уровень, дальше вложенные вместе с их вложенными. */
    private fun buildRows(): List<Row> {
        val current = stack.lastOrNull()?.item ?: return items.map { Row(it, 1) }
        val level = stack.size + 1
        return current.children.flatMap { child ->
            listOf(Row(child, level.coerceAtMost(MAX_LEVEL))) +
                child.children.map { Row(it, (level + 1).coerceAtMost(MAX_LEVEL)) }
        }
    }

    internal val rows: List<Row>
        get() = rowsAdapter.rows

    private fun onRowClick(item: Item) {
        if (item.children.isNotEmpty()) open(item) else onSelect?.invoke(item)
    }

    private inner class RowsAdapter : RecyclerView.Adapter<RowHolder>() {
        var rows: List<Row> = emptyList()

        override fun getItemCount(): Int = rows.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RowHolder = RowHolder(RowView(parent.context))

        override fun onBindViewHolder(holder: RowHolder, position: Int) {
            val row = rows[position]
            holder.view.bind(row, row.item.id == activeId)
            holder.view.setOnClickListener { onRowClick(row.item) }
        }
    }

    private class RowHolder(val view: RowView) : RecyclerView.ViewHolder(view)

    internal class RowView(context: Context) : LinearLayout(context) {
        private val leading = AppCompatImageView(context)
        private val label = AppCompatTextView(context)
        private val trailing = AppCompatImageView(context)

        init {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = RecyclerView.LayoutParams(RecyclerView.LayoutParams.MATCH_PARENT, RecyclerView.LayoutParams.WRAP_CONTENT)
            val gap = kitDimen(R.dimen.personalization_spacing_md)

            leading.kitIcon(R.drawable.personalization_ic_angle_right, R.color.personalization_text_brand)
            leading.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            addView(leading, LayoutParams(kitDp(ICON_DP), kitDp(ICON_DP)).apply { marginEnd = gap })
            addView(label, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            trailing.kitIcon(R.drawable.personalization_ic_angle_right, R.color.personalization_text_hint)
            trailing.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            addView(trailing, LayoutParams(kitDp(ICON_DP), kitDp(ICON_DP)).apply { marginStart = gap })
        }

        override fun getAccessibilityClassName(): CharSequence = Button::class.java.name

        fun bind(row: Row, active: Boolean) {
            val hasChildren = row.item.children.isNotEmpty()
            val first = row.level == 1
            // Отмеченного верхнего уровня в макете нет: он только меняет цвет, отступа под стрелку у него нет.
            leading.isVisible = active && !first
            trailing.isVisible = first && hasChildren

            val vertical = kitDp(if (first) 8 else 4)
            label.kitText(16, 24, emphasized = first || hasChildren, top = vertical, bottom = vertical)
            label.kitTextColor(
                when {
                    active -> R.color.personalization_text_brand
                    first || hasChildren -> R.color.personalization_text_primary
                    else -> R.color.personalization_text_secondary
                }
            )
            label.text = row.item.title
            isSelected = active

            // 32, 40 и 48 у уровней 2, 3 и 4; стрелка с зазором занимает 32 из них.
            val indent = if (first) 0 else 32 + (row.level - 2) * 8
            setPaddingRelative(kitDp(if (leading.isVisible) indent - 32 else indent), 0, 0, 0)
        }
    }

    /**
     * Полоса прокрутки: дорожка 10 Line/Generic Subtle, бегунок 6 Line/Generic с полем 2. Видна,
     * когда список длиннее экрана; тянуть её нельзя.
     */
    internal class Scrollbar(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rect = RectF()

        /** Доли дорожки: начало бегунка и его длина. */
        var offset: Float = 0f
            private set
        var extent: Float = 1f
            private set

        fun update(list: RecyclerView) {
            val range = list.computeVerticalScrollRange()
            val visible = list.computeVerticalScrollExtent()
            val scrollable = visible in 1 until range
            visibility = if (scrollable) VISIBLE else INVISIBLE
            if (!scrollable) return
            extent = visible.toFloat() / range
            offset = (list.computeVerticalScrollOffset().toFloat() / range).coerceIn(0f, 1f - extent)
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val radius = PersonalizationTheme.radius(context, R.dimen.personalization_radius_rounded)
            fun bar(left: Float, top: Float, right: Float, bottom: Float, color: Int) {
                rect.set(left, top, right, bottom)
                val r = radius.coerceAtMost(minOf(rect.width(), rect.height()) / 2f)
                paint.color = kitColor(color)
                canvas.drawRoundRect(rect, r, r, paint)
            }
            bar(0f, 0f, width.toFloat(), height.toFloat(), R.color.personalization_line_generic_subtle)
            val inset = kitDimen(R.dimen.personalization_spacing_xs).toFloat()
            val track = height - inset * 2
            val top = inset + track * offset
            bar(inset, top, width - inset, top + track * extent, R.color.personalization_line_generic)
        }

        companion object {
            const val WIDTH_DP = 10
        }
    }

    private companion object {
        const val ICON_DP = 24
        const val MAX_LEVEL = 4
    }
}
