package com.personalization.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import androidx.core.view.isVisible
import com.personalization.R

/**
 * Итоги заказа: подпись блока ([title], например «2 items»), строки ([rows]: «Subtotal — 2 000 ₽», «Delivery —
 * Courier: 250 ₽») и итоговая строка ([total]: «Paid — 1 250 ₽»). Все строки — готовые тексты хоста: кит
 * ничего не считает и не локализует. Показывает их [PersonalizationOrderTotalsView].
 */
data class PersonalizationOrderTotals @JvmOverloads constructor(
    val title: CharSequence? = null,
    val rows: List<Row> = emptyList(),
    val total: Row? = null
) {
    /**
     * Строка итогов: [label] слева, [value] справа, перед ним необязательная пометка [note] («Courier:»); [tone] —
     * цвет значения (в макете скидка и «Free» доставки — [Tone.SUCCESS], бонусы — [Tone.WARNING]).
     */
    data class Row @JvmOverloads constructor(
        val label: CharSequence,
        val value: CharSequence,
        val note: CharSequence? = null,
        val tone: Tone = Tone.NEUTRAL
    )

    /** Цвет значения строки: [NEUTRAL] — Text/Primary, прочие — Semantic/Success, Semantic/Warning, Semantic/Danger. */
    enum class Tone { NEUTRAL, SUCCESS, WARNING, DANGER }
}

/**
 * Блок итогов заказа ([PersonalizationOrderTotals]).
 *
 * Источник: Figma, страница PersonalAccount — «Orders / Order details» (686:7267, 686:7568), блок под лентой
 * товаров. Колонка с зазором 8: разделитель 1 Line/Generic, подпись [PersonalizationOrderTotals.title], строки
 * [PersonalizationOrderTotals.rows], снова разделитель и итоговая строка
 * [PersonalizationOrderTotals.total]. Строка — подпись 18/28 Text/Primary на всю оставшуюся ширину, справа через 8
 * пометка 18/28 Text/Hint и через 8 значение 18/28 Emphasized цвета тона строки; у итоговой строки и подпись
 * Emphasized. Строке тесно (длинное значение, крупный шрифт) — части делят её ширину: короткая остаётся целой,
 * длинные получают поровну и переносятся, пометка и значение — по правому краю; за край ничего не выходит.
 * Подпись блока — 18/28 Emphasized Text/Primary. Чего нет, того не видно: без подписи и строк — разделитель и
 * итог, без итога — без второго разделителя; двух разделителей подряд не бывает. `null` и итоги без подписи,
 * строк и итога — пусто.
 */
class PersonalizationOrderTotalsView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    var totals: PersonalizationOrderTotals? = null
        set(value) {
            field = value
            render()
        }

    init {
        orientation = VERTICAL
    }

    private fun render() {
        removeAllViews()
        val totals = totals ?: return
        val title = totals.title?.takeIf { it.isNotEmpty() }
        val body = title != null || totals.rows.isNotEmpty()
        if (!body && totals.total == null) return
        addView(divider())
        title?.let {
            addView(PersonalizationTextView(context).apply {
                text = it
                kitText(TEXT_SP, LINE_SP, emphasized = true)
                kitTextColor(R.color.personalization_text_primary)
            }, matchWrap())
        }
        totals.rows.forEach { addView(RowView(context, it, emphasized = false), matchWrap()) }
        totals.total?.let { total ->
            // Разделитель — только между частями: без подписи и строк итог идёт сразу за первым.
            if (body) addView(divider())
            addView(RowView(context, total, emphasized = true), matchWrap())
        }
        kitGaps(kitDimen(R.dimen.personalization_spacing_md))
    }

    private fun divider(): View = View(context).apply {
        setBackgroundColor(kitColor(R.color.personalization_line_generic))
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, kitDp(DIVIDER_DP))
    }

    private fun matchWrap() = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)

    /** Строка: подпись, пометка и значение; для чтеца — одна фраза. */
    @SuppressLint("ViewConstructor")
    internal class RowView(context: Context, row: PersonalizationOrderTotals.Row, emphasized: Boolean) : LinearLayout(context) {
        val label = PersonalizationTextView(context)
        val note = PersonalizationTextView(context)
        val value = PersonalizationTextView(context)

        private val gap = kitDimen(R.dimen.personalization_spacing_md)

        // Ширина пометки и значения, когда строке тесно; NO_LIMIT — по себе.
        private var noteLimit = NO_LIMIT
        private var valueLimit = NO_LIMIT

        init {
            orientation = HORIZONTAL
            // Перенесённое значение — вниз от первой строки, подпись остаётся вверху.
            gravity = Gravity.TOP
            label.text = row.label
            label.kitText(TEXT_SP, LINE_SP, emphasized)
            label.kitTextColor(R.color.personalization_text_primary)
            addView(label, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            note.text = row.note
            note.kitText(TEXT_SP, LINE_SP)
            note.kitTextColor(R.color.personalization_text_hint)
            note.isVisible = !row.note.isNullOrEmpty()
            note.gravity = Gravity.END
            addView(note, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = gap })
            value.text = row.value
            value.kitText(TEXT_SP, LINE_SP, emphasized = true)
            value.kitTextColor(toneColor(row.tone))
            value.gravity = Gravity.END
            addView(value, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = gap })
            contentDescription = listOfNotNull(row.label, row.note?.takeIf { it.isNotEmpty() }, row.value).joinToString(" ")
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
            listOf(label, note, value).forEach { it.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
        }

        // Подпись забирает остаток, а пометка и значение меряются первыми и забрали бы всё: в тесной строке им
        // заранее даны доли ширины.
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            noteLimit = NO_LIMIT
            valueLimit = NO_LIMIT
            if (MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED) {
                val parts = listOf(label, note, value).filter { it.visibility != GONE }
                val free = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight - gap * (parts.size - 1)
                val unspecified = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
                val natural = parts.map { part -> part.measure(unspecified, unspecified); part.measuredWidth }
                if (natural.sum() > free) {
                    val shares = shares(natural, free.coerceAtLeast(0))
                    parts.forEachIndexed { index, part ->
                        if (part === note) noteLimit = shares[index]
                        if (part === value) valueLimit = shares[index]
                    }
                }
            }
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }

        override fun measureChildWithMargins(
            child: View,
            parentWidthMeasureSpec: Int,
            widthUsed: Int,
            parentHeightMeasureSpec: Int,
            heightUsed: Int
        ) {
            val limit = when {
                child === note -> noteLimit
                child === value -> valueLimit
                else -> NO_LIMIT
            }
            if (limit == NO_LIMIT) {
                super.measureChildWithMargins(child, parentWidthMeasureSpec, widthUsed, parentHeightMeasureSpec, heightUsed)
                return
            }
            val params = child.layoutParams as MarginLayoutParams
            child.measure(
                MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST),
                getChildMeasureSpec(
                    parentHeightMeasureSpec,
                    paddingTop + paddingBottom + params.topMargin + params.bottomMargin + heightUsed,
                    params.height
                )
            )
        }
    }

    private companion object {
        const val NO_LIMIT = -1

        /** Доли [free] для частей шириной [widths]: те, что уже доли, — целиком, остальные делят остаток поровну. */
        fun shares(widths: List<Int>, free: Int): List<Int> {
            val shares = IntArray(widths.size)
            var left = free
            var count = widths.size
            widths.indices.sortedBy { widths[it] }.forEach { index ->
                shares[index] = minOf(widths[index], left / count)
                left -= shares[index]
                count--
            }
            return shares.toList()
        }

        /** Цвет значения по тону строки. */
        fun toneColor(tone: PersonalizationOrderTotals.Tone): Int = when (tone) {
            PersonalizationOrderTotals.Tone.NEUTRAL -> R.color.personalization_text_primary
            PersonalizationOrderTotals.Tone.SUCCESS -> R.color.personalization_semantic_success
            PersonalizationOrderTotals.Tone.WARNING -> R.color.personalization_semantic_warning
            PersonalizationOrderTotals.Tone.DANGER -> R.color.personalization_semantic_danger
        }

        const val TEXT_SP = 18
        const val LINE_SP = 28
        const val DIVIDER_DP = 1
    }
}
