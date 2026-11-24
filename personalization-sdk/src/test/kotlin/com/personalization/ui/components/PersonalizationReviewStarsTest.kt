package com.personalization.ui.components

import android.content.Context
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ImageView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.personalization.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Review stars and the full rating built on them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PersonalizationReviewStarsTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun filled(view: android.view.View): Int {
        val full = context.token(R.color.personalization_semantic_warning_subtle)
        val empty = context.token(R.color.personalization_semantic_neutral_subtle)
        val tints = view.descendants<ImageView>().map { it.tint }
        assertEquals(5, tints.size)
        val count = tints.count { it == full }
        assertEquals(List(count) { full } + List(5 - count) { empty }, tints)
        return count
    }

    @Test
    fun `zero to five, half rounds to the whole star`() {
        val stars = PersonalizationReviewStars(context)
        val expected = mapOf(0f to 0, 0.4f to 0, 1f to 1, 2.4f to 2, 2.5f to 3, 4.7f to 5, 9f to 5, -1f to 0)
        expected.forEach { (rating, count) ->
            stars.rating = rating
            assertEquals(count, filled(stars))
            assertEquals(count, stars.filledStars)
        }
    }

    @Test
    fun `sizes with a gap of 2`() {
        fun check(size: PersonalizationReviewStars.Size, star: Int) {
            val stars = PersonalizationReviewStars(context).apply { this.size = size }.measured()
            stars.assertSize(star * 5 + 8, star)
        }
        check(PersonalizationReviewStars.Size.LG, 32)
        check(PersonalizationReviewStars.Size.MD, 24)
        check(PersonalizationReviewStars.Size.SM, 20)
    }

    private fun editable(changes: MutableList<Int>) = PersonalizationReviewStars(context).apply {
        size = PersonalizationReviewStars.Size.LG
        onChange = { changes += it }
    }.measured()

    @Test
    fun `a tap sets the star under it`() {
        val changes = mutableListOf<Int>()
        val stars = editable(changes)
        stars.touch(MotionEvent.ACTION_DOWN, 100f, 10f)
        assertEquals(emptyList<Int>(), changes)
        stars.touch(MotionEvent.ACTION_UP, 100f, 10f)
        assertEquals(listOf(3), changes)
        assertEquals(3, filled(stars))
    }

    @Test
    fun `a drag follows the finger and reports each star once`() {
        val changes = mutableListOf<Int>()
        val stars = editable(changes)
        stars.touch(MotionEvent.ACTION_DOWN, 5f, 10f)
        listOf(40f, 45f, 80f, 160f, 300f, -20f).forEach { stars.touch(MotionEvent.ACTION_MOVE, it, 10f) }
        stars.touch(MotionEvent.ACTION_UP, -20f, 10f)
        assertEquals(listOf(2, 3, 5, 1), changes)
    }

    @Test
    fun `a scroll that starts on the stars does not rate`() {
        val changes = mutableListOf<Int>()
        val stars = editable(changes)
        stars.touch(MotionEvent.ACTION_DOWN, 100f, 10f)
        stars.touch(MotionEvent.ACTION_MOVE, 104f, 90f)
        stars.touch(MotionEvent.ACTION_UP, 104f, 90f)
        stars.touch(MotionEvent.ACTION_DOWN, 100f, 10f)
        stars.touch(MotionEvent.ACTION_CANCEL, 100f, 10f)
        assertEquals(emptyList<Int>(), changes)
    }

    @Test
    fun `without onChange the stars only show`() {
        val stars = PersonalizationReviewStars(context).apply { rating = 2f }.measured()
        assertFalse(stars.isClickable)
        stars.touch(MotionEvent.ACTION_DOWN, 100f, 10f)
        stars.touch(MotionEvent.ACTION_UP, 100f, 10f)
        assertEquals(2, filled(stars))
    }

    @Test
    fun `a reader gets the rating and can change it`() {
        val changes = mutableListOf<Int>()
        val stars = editable(changes).apply { rating = 4f }
        val node = stars.node()
        assertEquals("android.widget.RatingBar", node.className)
        assertEquals("Rating: 4 of 5", node.contentDescription)
        assertEquals(4f, node.rangeInfo.current, 0f)
        assertTrue(node.actionList.contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD))
        assertTrue(stars.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null))
        stars.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null)
        stars.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD, null)
        assertEquals(listOf(5, 4), changes)
        stars.contentDescription = "Your rating"
        assertEquals("Your rating", stars.node().contentDescription)
    }

    @Test
    fun `the full rating — stars, value and count`() {
        val rating = PersonalizationRatingFull(context)
        assertEquals(0, filled(rating))
        assertEquals(listOf("0", "(0)"), rating.shownTexts())

        rating.set(4.7f, "4,7", 257)
        assertEquals(5, filled(rating))
        assertEquals(listOf("4,7", "(257)"), rating.shownTexts())
        val (value, count) = rating.descendants<TextView>()
        value.assertText(20, 24, R.color.personalization_text_secondary)
        count.assertText(18, 20, R.color.personalization_text_hint)

        rating.set(4.7f, "0", 0)
        assertEquals(0, filled(rating))
    }
}
