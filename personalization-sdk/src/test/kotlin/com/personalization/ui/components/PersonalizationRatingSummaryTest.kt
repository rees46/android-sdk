package com.personalization.ui.components

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.personalization.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The summary of ratings and the bars of their distribution. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PersonalizationRatingSummaryTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun text(view: View, text: String) = view.descendants<TextView>().single { it.text.toString() == text }

    private fun summary() = PersonalizationRatingSummary(context).apply {
        value = "4.9"
        rating = 4.9f
        countText = "12 reviews"
    }

    private fun checkSummary() {
        val summary = summary().measured(370)
        summary.assertSize(370, 64 + 4 + 24 + 16 + 24)
        val value = text(summary, "4.9")
        value.assertText(60, 64, R.color.personalization_text_primary)
        assertEquals(-0.5f / 60, value.letterSpacing, 0.0001f)
        val stars = summary.descendants<PersonalizationReviewStars>().single()
        assertEquals(PersonalizationReviewStars.Size.MD to 5, stars.size to stars.filledStars)
        assertEquals(68, stars.top)
        text(summary, "12 reviews").assertText(16, 24, R.color.personalization_text_secondary)
        assertEquals(108, text(summary, "12 reviews").top)
        // The line of 64 is lower than the font: the text stands in its middle and is not cut.
        val frame = value.parent as android.view.ViewGroup
        assertEquals((64 - value.height) / 2, value.top)
        assertFalse(frame.clipChildren || summary.clipChildren)
    }

    @Test
    fun `the summary of the design`() = checkSummary()

    @Test
    @Config(qualifiers = "night")
    fun `the summary in the dark theme`() = checkSummary()

    @Test
    fun `the count is optional, the stars are whole`() {
        val summary = summary().apply { countText = null; rating = 2.5f }.measured(370)
        summary.assertSize(370, 92)
        assertEquals(3, summary.descendants<PersonalizationReviewStars>().single().filledStars)
        assertEquals(listOf("4.9"), summary.shownTexts())
    }

    // --- bars

    private fun bars(vararg counts: Int) = PersonalizationRatingBars(context).apply { this.counts = counts.toList() }

    private fun checkBars() {
        val bars = bars(11, 0, 1, 0, 0).measured(370)
        bars.assertSize(370, 140)
        assertEquals(listOf(5, 4, 3, 2, 1), bars.rows.map { it.stars })
        bars.rows.forEach { row ->
            row.assertSize(370, 28)
            row.digit.assertText(18, 28, R.color.personalization_text_hint)
            row.count.assertText(18, 28, R.color.personalization_text_primary)
            row.star.assertSize(16, 16)
            assertEquals(context.token(R.color.personalization_semantic_warning_subtle), row.star.tint)
            assertEquals(R.drawable.personalization_ic_star_fill, shadowOf(row.star.drawable).createdFromResId)
            assertEquals(2, row.star.left - row.digit.right)
            assertEquals(8 to 8, row.bar.left - row.star.right to row.count.left - row.bar.right)
            assertEquals(370, row.count.right)
            assertEquals(Gravity.END, row.count.gravity and Gravity.RELATIVE_HORIZONTAL_GRAVITY_MASK)
        }
        // The columns are the same in all the rows.
        assertEquals(1, bars.rows.map { it.bar.left to it.bar.right }.toSet().size)
        assertEquals(listOf("11", "0", "1", "0", "0"), bars.rows.map { it.count.text.toString() })
        assertEquals(listOf(11f / 12, 0f, 1f / 12, 0f, 0f), bars.rows.map { it.bar.value })
    }

    @Test
    fun `the bars of the design`() = checkBars()

    @Test
    @Config(qualifiers = "night")
    fun `the bars in the dark theme`() = checkBars()

    @Test
    fun `nothing, too little and strange counts`() {
        assertEquals(List(5) { 0f }, bars().rows.map { it.bar.value })
        assertEquals(List(5) { 0f }, bars(0, 0, 0, 0, 0).rows.map { it.bar.value })
        assertEquals(listOf(0.5f, 0.5f, 0f, 0f, 0f), bars(2, 2).rows.map { it.bar.value })
        assertEquals(listOf(1f, 0f, 0f, 0f, 0f), bars(2, -2, 0, 0, 0).rows.map { it.bar.value })
        val bars = bars(1, 1, 1, 1, 1).measured(370)
        val before = bars.rows[0].bar.right
        bars.counts = listOf(1, 1, 1, 1, 100000)
        bars.measured(370)
        assertTrue(bars.rows[0].bar.right < before)
        assertEquals(1, bars.rows.map { it.bar.right }.toSet().size)
    }

    @Test
    fun `a reader gets a row as one phrase, the host can replace it`() {
        val bars = bars(11, 0, 1, 0, 0)
        assertEquals(
            listOf("5 stars, 11 reviews", "4 stars, 0 reviews", "3 stars, 1 review", "2 stars, 0 reviews", "1 star, 0 reviews"),
            bars.rows.map { it.contentDescription.toString() }
        )
        bars.rowDescription = { stars, count -> "$stars/$count" }
        assertEquals("5/11", bars.rows[0].contentDescription)
    }

    @Test
    @Config(qualifiers = "ru")
    fun `the phrase in Russian`() {
        val bars = bars(11, 2, 1, 5, 21)
        assertEquals(
            listOf("5 звёзд, 11 отзывов", "4 звезды, 2 отзыва", "3 звезды, 1 отзыв", "2 звезды, 5 отзывов", "1 звезда, 21 отзыв"),
            bars.rows.map { it.contentDescription.toString() }
        )
    }

    @Test
    fun `clicks on rows`() {
        val bars = bars(1, 2, 3, 4, 5)
        assertTrue(bars.rows.none { it.isClickable })
        val clicked = mutableListOf<Int>()
        bars.onRowClick = { clicked += it }
        bars.rows.forEach { it.performClick() }
        assertEquals(listOf(5, 4, 3, 2, 1), clicked)
        assertEquals("android.widget.Button", bars.rows[0].node().className)
        bars.onRowClick = null
        assertTrue(bars.rows.none { it.isClickable })
    }
}
