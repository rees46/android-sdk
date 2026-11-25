package com.personalization.ui.components

import android.content.Context
import android.view.View
import android.view.ViewGroup

/**
 * Два ребёнка в строку, а когда вместе не влезают — второй переносится под первый.
 * Нужен list-карточке товара: в узкой колонке (экран 360 dp, крупный системный шрифт)
 * цена с бейджем скидки и кнопка иначе делят ширину, и бейдж ломается по буквам.
 *
 * Он же держит цену со старой ценой у карточек колонкой: длинные цены («799 990 ₽» и
 * «1 574 990 ₽») в колонку плитки рядом не помещаются.
 *
 * В строке дети выровнены по центру по вертикали (с [alignBottom] — по линии текста, а у детей
 * без текста — по низу), второй стоит
 * через [horizontalGap] после первого, а с [pinEnd] — у правого края. После переноса второй
 * лежит под первым через [verticalGap] (с [wrapAbove] — над ним): у левого края, а с [pinEnd] —
 * у правого; [wrapped] задаёт края сам. Второй и без первого остаётся у своего края. Ребёнок шире ряда ужимается до него.
 * С [mirrored] ряд справа налево зеркальный.
 */
internal class PersonalizationWrapRow(
    context: Context,
    private val horizontalGap: Int,
    private val verticalGap: Int,
    private val pinEnd: Boolean,
    private val wrapAbove: Boolean = false,
    private val alignBottom: Boolean = false,
    private val mirrored: Boolean = false,
    private val wrapped: Wrapped = if (pinEnd) Wrapped.SPLIT else Wrapped.START
) : ViewGroup(context) {

    /** Где дети после переноса: оба у начала, первый у начала и второй у конца, оба у конца. */
    enum class Wrapped { START, SPLIT, END }

    /** Перенесён ли второй ребёнок по последнему замеру. */
    var isWrapped: Boolean = false
        private set

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val bounded = MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED
        val available = if (bounded) MeasureSpec.getSize(widthMeasureSpec) else Int.MAX_VALUE
        val childWidthSpec =
            if (bounded) MeasureSpec.makeMeasureSpec(available, MeasureSpec.AT_MOST)
            else MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        val childHeightSpec = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        val shown = shownChildren()
        shown.forEach { it.measure(childWidthSpec, childHeightSpec) }

        val first = shown.getOrNull(0)
        val second = shown.getOrNull(1)
        isWrapped = first != null && second != null &&
            first.measuredWidth.toLong() + horizontalGap + second.measuredWidth > available
        val (width, height) = when {
            first == null -> 0 to 0
            second == null -> first.measuredWidth to first.measuredHeight
            isWrapped -> maxOf(first.measuredWidth, second.measuredWidth) to
                first.measuredHeight + verticalGap + second.measuredHeight
            else -> first.measuredWidth + horizontalGap + second.measuredWidth to lineHeight(first, second)
        }
        setMeasuredDimension(resolveSize(width, widthMeasureSpec), resolveSize(height, heightMeasureSpec))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val width = r - l
        val shown = shownChildren()
        val first = shown.getOrNull(0) ?: return
        val second = shown.getOrNull(1)
        if (second == null) {
            place(first, if (pinEnd && first !== getChildAt(0)) width - first.measuredWidth else 0, 0, width)
            return
        }
        if (isWrapped) {
            val firstTop = if (wrapAbove) second.measuredHeight + verticalGap else 0
            place(first, if (wrapped == Wrapped.END) width - first.measuredWidth else 0, firstTop, width)
            val top = if (wrapAbove) 0 else first.measuredHeight + verticalGap
            val left = if (wrapped == Wrapped.START) 0 else width - second.measuredWidth
            place(second, left, top, width)
            return
        }
        val lineHeight = lineHeight(first, second)
        val byBaseline = byBaseline(first, second)
        val firstTop = if (byBaseline) (second.baseline - first.baseline).coerceAtLeast(0) else inLine(lineHeight, first)
        place(first, 0, firstTop, width)
        val left = if (pinEnd) width - second.measuredWidth else first.measuredWidth + horizontalGap
        val secondTop = if (byBaseline) (first.baseline - second.baseline).coerceAtLeast(0) else inLine(lineHeight, second)
        place(second, left, secondTop, width)
    }

    private fun place(child: View, start: Int, top: Int, width: Int) {
        val left = if (mirrored && layoutDirection == LAYOUT_DIRECTION_RTL) width - start - child.measuredWidth else start
        child.layout(left, top, left + child.measuredWidth, top + child.measuredHeight)
    }

    private fun byBaseline(first: View, second: View): Boolean =
        alignBottom && first.baseline >= 0 && second.baseline >= 0

    private fun lineHeight(first: View, second: View): Int =
        if (byBaseline(first, second)) {
            maxOf(first.baseline, second.baseline) +
                maxOf(first.measuredHeight - first.baseline, second.measuredHeight - second.baseline)
        } else {
            maxOf(first.measuredHeight, second.measuredHeight)
        }

    private fun inLine(lineHeight: Int, child: View): Int =
        if (alignBottom) lineHeight - child.measuredHeight else (lineHeight - child.measuredHeight) / 2

    private fun shownChildren(): List<View> =
        (0 until childCount).map { getChildAt(it) }.filter { it.visibility != View.GONE }
}
