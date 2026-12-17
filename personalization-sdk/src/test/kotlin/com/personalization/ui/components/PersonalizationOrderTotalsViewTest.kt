package com.personalization.ui.components

import android.content.Context
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.personalization.R
import com.personalization.ui.PersonalizationTheme
import com.personalization.ui.components.PersonalizationOrderTotals.Row
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The order totals: the title, the rows with and without a note, the tones of the values, the total, the dividers and the gaps. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PersonalizationOrderTotalsViewTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private val mockUp = PersonalizationOrderTotals(
        title = "2 items",
        rows = listOf(
            Row("Subtotal", "2 000 ₽"),
            Row("Discount", "−500 ₽", tone = PersonalizationOrderTotals.Tone.SUCCESS),
            Row("Bonuses", "−500", tone = PersonalizationOrderTotals.Tone.WARNING),
            Row("Delivery", "250 ₽", note = "Courier:")
        ),
        total = Row("Paid", "1 250 ₽")
    )

    private fun view(totals: PersonalizationOrderTotals?) = PersonalizationOrderTotalsView(context).apply { this.totals = totals }

    private fun children(view: LinearLayout): List<View> = (0 until view.childCount).map(view::getChildAt)

    private fun rows(view: View) = view.descendants<PersonalizationOrderTotalsView.RowView>()

    private fun isDivider(view: View) = view !is TextView && view !is LinearLayout

    @Test
    fun `the mock-up order — divider, title, rows, divider, total`() {
        val view = view(mockUp)
        val children = children(view)
        assertEquals(8, children.size)
        assertTrue(isDivider(children[0]))
        assertEquals("2 items", (children[1] as TextView).text.toString())
        assertTrue(isDivider(children[6]))
        assertEquals(
            listOf("Subtotal", "Discount", "Bonuses", "Delivery", "Paid"),
            rows(view).map { it.label.text.toString() }
        )
        assertEquals(listOf("2 000 ₽", "−500 ₽", "−500", "250 ₽", "1 250 ₽"), rows(view).map { it.value.text.toString() })
    }

    @Test
    fun `a note stands before the value only where there is one`() {
        val delivery = rows(view(mockUp))[3]
        assertEquals(View.VISIBLE, delivery.note.visibility)
        assertEquals("Courier:", delivery.note.text.toString())
        assertEquals(listOf(delivery.label, delivery.note, delivery.value), (0 until delivery.childCount).map(delivery::getChildAt))
        assertEquals(context.px(8), (delivery.note.layoutParams as LinearLayout.LayoutParams).marginStart)
        assertEquals(context.px(8), (delivery.value.layoutParams as LinearLayout.LayoutParams).marginStart)
        assertEquals(1f, (delivery.label.layoutParams as LinearLayout.LayoutParams).weight, 0f)

        val subtotal = rows(view(mockUp))[0]
        assertEquals(View.GONE, subtotal.note.visibility)
        assertEquals("Delivery Courier: 250 ₽", delivery.contentDescription)
        assertEquals("Subtotal 2 000 ₽", subtotal.contentDescription)
    }

    @Test
    fun `the styles — 18 over 28, the title, the values and the total emphasized, the note a hint`() {
        val view = view(mockUp)
        val title = children(view)[1] as TextView
        title.assertText(18, 28, R.color.personalization_text_primary)
        val subtotal = rows(view)[0]
        subtotal.label.assertText(18, 28, R.color.personalization_text_primary)
        subtotal.value.assertText(18, 28, R.color.personalization_text_primary)
        rows(view)[3].note.assertText(18, 28, R.color.personalization_text_hint)
        val regular = PersonalizationTheme.typeface(context, emphasized = false)
        val emphasized = PersonalizationTheme.typeface(context, emphasized = true)
        assertEquals(emphasized, title.typeface)
        assertEquals(regular, subtotal.label.typeface)
        assertEquals(regular, rows(view)[3].note.typeface)
        assertEquals(emphasized, subtotal.value.typeface)
        val total = rows(view).last()
        assertEquals(emphasized, total.label.typeface)
        assertEquals(emphasized, total.value.typeface)
    }

    @Test
    fun `a value takes the colour of its tone, neutral by default, the label and the note keep theirs`() {
        val rows = rows(view(mockUp))
        assertEquals(PersonalizationOrderTotals.Tone.NEUTRAL, mockUp.rows[0].tone)
        assertEquals(
            listOf(
                R.color.personalization_text_primary,
                R.color.personalization_semantic_success,
                R.color.personalization_semantic_warning,
                R.color.personalization_text_primary,
                R.color.personalization_text_primary
            ).map(context::token),
            rows.map { it.value.currentTextColor }
        )
        rows.forEach { assertEquals(context.token(R.color.personalization_text_primary), it.label.currentTextColor) }

        val free = rows(view(PersonalizationOrderTotals(
            rows = listOf(Row("Delivery", "Free", note = "Pickup point:", tone = PersonalizationOrderTotals.Tone.SUCCESS)),
            total = Row("Refund", "−1 ₽", tone = PersonalizationOrderTotals.Tone.DANGER)
        )))
        assertEquals(context.token(R.color.personalization_semantic_success), free[0].value.currentTextColor)
        assertEquals(context.token(R.color.personalization_text_hint), free[0].note.currentTextColor)
        assertEquals(context.token(R.color.personalization_semantic_danger), free[1].value.currentTextColor)
    }

    @Test
    fun `gaps of 8 between the parts, the dividers 1 of Line Generic`() {
        val view = view(mockUp)
        val children = children(view)
        assertEquals(0, (children[0].layoutParams as LinearLayout.LayoutParams).topMargin)
        children.drop(1).forEach { assertEquals(context.px(8), (it.layoutParams as LinearLayout.LayoutParams).topMargin) }
        listOf(children[0], children[6]).forEach { divider ->
            assertEquals(context.px(1), divider.layoutParams.height)
            assertEquals(context.token(R.color.personalization_line_generic), (divider.background as ColorDrawable).color)
        }
    }

    @Test
    fun `without a title, rows or a total those parts are not there, and never two dividers in a row`() {
        val onlyTotal = view(PersonalizationOrderTotals(total = Row("To pay", "25 000 ₽")))
        assertEquals(2, onlyTotal.childCount)
        assertTrue(isDivider(onlyTotal.getChildAt(0)))
        assertEquals(listOf("To pay"), rows(onlyTotal).map { it.label.text.toString() })

        val emptyTitle = view(PersonalizationOrderTotals(title = "", total = Row("To pay", "25 000 ₽")))
        assertEquals(2, emptyTitle.childCount)

        val titleAndTotal = view(PersonalizationOrderTotals(title = "1 item", total = Row("To pay", "25 000 ₽")))
        assertEquals(listOf(true, false, true, false), children(titleAndTotal).map(::isDivider))

        val noTotal = view(PersonalizationOrderTotals(title = "", rows = listOf(Row("Subtotal", "1 ₽"))))
        assertEquals(2, noTotal.childCount)
        assertEquals(1, children(noTotal).count(::isDivider))
        assertFalse(children(noTotal).any { it is TextView })

        assertEquals("empty totals draw nothing, not a lone divider", 0, view(PersonalizationOrderTotals(title = "")).childCount)
        listOf(mockUp, onlyTotal.totals!!, titleAndTotal.totals!!, noTotal.totals!!).forEach { totals ->
            children(view(totals)).map(::isDivider).zipWithNext().forEach { (one, next) -> assertFalse(one && next) }
        }
    }

    @Test
    fun `a long value at a large font wraps at the end of the row, the label keeps its share, nothing goes past the edge`() {
        val large = context.createConfigurationContext(
            android.content.res.Configuration(context.resources.configuration).apply { fontScale = 1.3f }
        )
        listOf(
            Row("Delivery", "Free of charge, same day", note = "Courier:", tone = PersonalizationOrderTotals.Tone.SUCCESS),
            Row("Delivery", "Free of charge, same day")
        ).forEach { row ->
            val view = PersonalizationOrderTotalsView(large).apply { totals = PersonalizationOrderTotals(rows = listOf(row)) }
                .measured(widthDp = 328)
            val shown = rows(view).single()
            val parts = listOf(shown.label, shown.note, shown.value).filter { it.visibility == View.VISIBLE }
            parts.forEach { part ->
                assertTrue("${part.text} starts inside", part.left >= 0)
                assertTrue("${part.text} ends inside", part.right <= shown.width)
                assertEquals("${part.text} is whole", 0, (0 until part.lineCount).sumOf { part.layout.getEllipsisCount(it) })
            }
            parts.zipWithNext().forEach { (one, next) -> assertEquals(one.right + context.px(8), next.left) }
            assertTrue("the label keeps its word", shown.label.width >= shown.label.paint.measureText("Delivery").toInt())
            assertEquals(1, shown.label.lineCount)
            assertTrue("the value wraps", shown.value.lineCount > 1)
            assertEquals(android.view.Gravity.END, shown.value.gravity and android.view.Gravity.RELATIVE_HORIZONTAL_GRAVITY_MASK)
            assertEquals(shown.width, shown.value.right)
            if (row.note != null) assertEquals(1, shown.note.lineCount)
        }

        // At the usual size the row is the mock-up's: one line each, the label taking what is left.
        val usual = view(mockUp).measured(widthDp = 328)
        rows(usual).forEach { row ->
            assertEquals(1, row.value.lineCount)
            assertEquals(row.width, row.value.right)
            assertEquals(0, row.label.left)
        }
    }

    @Test
    fun `no totals — nothing, and new totals replace the old ones`() {
        val view = view(null)
        assertEquals(0, view.childCount)
        view.totals = mockUp
        assertEquals(8, view.childCount)
        view.totals = PersonalizationOrderTotals(total = Row("Paid", "1 ₽"))
        assertEquals(listOf("Paid"), rows(view).map { it.label.text.toString() })
        view.totals = null
        assertEquals(0, view.childCount)
    }
}
