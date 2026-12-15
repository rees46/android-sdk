package com.personalization.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import androidx.appcompat.widget.AppCompatImageView
import com.personalization.R

/**
 * Сколько отзывов с какой оценкой: пять строк от 5 до 1.
 *
 * Источник: Figma Mobile SDK UI Kit, страница ProductReviews (699:15086). Строка 28 без зазора между
 * строками: цифра 18/28 Text/Hint со звездой 16, через 8 [PersonalizationProgressBar] с долей от всех
 * отзывов, через 8 число 18/28 Emphasized по правому краю. Колонки цифр и чисел одной ширины во всех
 * строках.
 */
class PersonalizationRatingBars @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    /** Число отзывов с пятью, четырьмя, тремя, двумя и одной звездой. Недостающее — ноль. */
    var counts: List<Int> = emptyList()
        set(value) {
            field = value.toList()
            applyCounts()
        }

    /** Нажатие на строку: сколько в ней звёзд. `null` — строки не нажимаются. */
    var onRowClick: ((Int) -> Unit)? = null
        set(value) {
            field = value
            rows.forEach { row ->
                if (value == null) row.setOnClickListener(null) else row.setOnClickListener { onRowClick?.invoke(row.stars) }
                row.isClickable = value != null
            }
        }

    /** Строка для экранного чтеца: сколько звёзд и отзывов. */
    var rowDescription: ((stars: Int, count: Int) -> CharSequence)? = null
        set(value) {
            field = value
            applyCounts()
        }

    internal val rows = (MAX downTo 1).map { Row(context, it) }

    init {
        orientation = VERTICAL
        rows.forEach { addView(it, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)) }
        val widest = rows.maxOf { it.digit.paint.measureText(it.digit.text.toString()) }
        rows.forEach { it.digit.minWidth = ceil(widest) }
        applyCounts()
    }

    private fun applyCounts() {
        val values = rows.indices.map { counts.getOrElse(it) { 0 }.coerceAtLeast(0) }
        val sum = values.sumOf { it.toLong() }
        rows.forEachIndexed { index, row ->
            val count = values[index]
            row.count.text = count.toString()
            row.bar.value = if (sum == 0L) 0f else (count.toDouble() / sum).toFloat()
            row.contentDescription = rowDescription?.invoke(row.stars, count) ?: describe(row.stars, count)
        }
        val widest = rows.maxOf { it.count.paint.measureText(it.count.text.toString()) }
        rows.forEach { it.count.minWidth = ceil(widest) }
    }

    private fun describe(stars: Int, count: Int): String =
        resources.getQuantityString(R.plurals.personalization_ui_stars, stars, stars) + ", " +
            resources.getQuantityString(R.plurals.personalization_ui_reviews, count, count)

    private fun ceil(width: Float): Int = kotlin.math.ceil(width).toInt()

    @SuppressLint("ViewConstructor")
    internal class Row(context: Context, val stars: Int) : LinearLayout(context) {
        val digit = PersonalizationTextView(context)
        val star = AppCompatImageView(context)
        val bar = PersonalizationProgressBar(context)
        val count = PersonalizationTextView(context)

        init {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 28f, resources.displayMetrics).toInt()
            val gap = kitDimen(R.dimen.personalization_spacing_md)
            val wrap = LayoutParams.WRAP_CONTENT

            digit.kitText(18, 28)
            digit.kitTextColor(R.color.personalization_text_hint)
            digit.text = stars.toString()
            addView(digit, LayoutParams(wrap, wrap))
            star.kitIcon(R.drawable.personalization_ic_star_fill, R.color.personalization_semantic_warning_subtle)
            addView(star, LayoutParams(kitDp(STAR_DP), kitDp(STAR_DP)).apply { marginStart = kitDimen(R.dimen.personalization_spacing_xs) })
            addView(bar, LayoutParams(0, wrap, 1f).apply { marginStart = gap; marginEnd = gap })
            count.kitText(18, 28, emphasized = true)
            count.kitTextColor(R.color.personalization_text_primary)
            count.gravity = Gravity.END
            addView(count, LayoutParams(wrap, wrap))

            // Строка читается целиком.
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
            listOf(digit, star, bar, count).forEach { it.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
        }

        override fun getAccessibilityClassName(): CharSequence =
            if (isClickable) Button::class.java.name else super.getAccessibilityClassName()
    }

    private companion object {
        const val MAX = 5
        const val STAR_DP = 16
    }
}
