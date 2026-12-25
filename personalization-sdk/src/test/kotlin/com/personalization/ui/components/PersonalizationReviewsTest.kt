package com.personalization.ui.components

import android.content.Context
import android.view.View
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
import org.robolectric.annotation.GraphicsMode

/** My own review and the review of a product by another customer. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PersonalizationReviewsTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val loaded = mutableListOf<String>()

    private val sections = listOf(
        PersonalizationReviewSection("Pros", "Pros text"),
        PersonalizationReviewSection("Cons", "Cons text"),
        PersonalizationReviewSection("Commentary", "Commentary text")
    )

    private fun mine(configure: PersonalizationUserReview.() -> Unit = {}) = PersonalizationUserReview(context).apply {
        imageLoader = { _, url -> loaded += url }
        productBrand = "Lenovo"
        productName = "IdeaPad"
        rating = 5f
        date = "Date"
        time = "Time"
        recommendation = "I recommend"
        sections = this@PersonalizationReviewsTest.sections
        photos = List(3) { "content://photos.test/$it" }
        configure()
    }

    private fun other(configure: PersonalizationProductReview.() -> Unit = {}) = PersonalizationProductReview(context).apply {
        imageLoader = { _, url -> loaded += url }
        avatar.initials = "UN"
        author = "Username"
        date = "25.09.2026 | 10:35"
        rating = 4f
        recommendation = "I recommend"
        sections = this@PersonalizationReviewsTest.sections
        photos = List(3) { "content://photos.test/$it" }
        configure()
    }

    private fun text(view: View, text: String) = view.descendants<TextView>().single { it.text.toString() == text }
    private fun stars(view: View) = view.descendants<PersonalizationReviewStars>().single()
    private fun photos(view: View) = view.descendants<PersonalizationReviewPhotos>().single()

    private fun at(root: View, view: View): Pair<Int, Int> {
        var left = 0
        var top = 0
        var current: View = view
        while (current !== root) {
            left += current.left
            top += current.top
            current = current.parent as View
        }
        return left to top
    }

    private fun top(root: View, text: String) = at(root, text(root, text)).second

    private fun checkMine() {
        val review = mine().measured(402)
        review.assertSize(402, 452)
        review.assertPadding(0, 0, 0, 0)
        assertEquals(PersonalizationReviewStars.Size.SM to 5, stars(review).size to stars(review).filledStars)
        assertEquals(0 to 132, at(review, stars(review)))
        val date = text(review, "Date")
        val divider = text(review, "|")
        val time = text(review, "Time")
        date.assertText(14, 20, R.color.personalization_text_secondary)
        divider.assertText(14, 20, R.color.personalization_text_hint)
        time.assertText(14, 20, R.color.personalization_text_secondary)
        assertEquals(402, at(review, time).first + time.width)
        assertEquals(listOf(4, 4), listOf(divider.left - date.right, time.left - divider.right))
        text(review, "I recommend").assertText(16, 24, R.color.personalization_text_primary)
        text(review, "Pros").assertText(16, 24, R.color.personalization_text_primary)
        text(review, "Pros text").assertText(16, 24, R.color.personalization_text_secondary)
        assertEquals(
            listOf(164, 200, 228, 264, 292, 328, 356),
            listOf("I recommend", "Pros", "Pros text", "Cons", "Cons text", "Commentary", "Commentary text").map { top(review, it) }
        )
        assertEquals(392, at(review, photos(review)).second)
        assertEquals(listOf(null, null), listOf(photos(review).onRemove, photos(review).onAdd))
    }

    @Test
    fun `my review of the design`() = checkMine()

    @Test
    @Config(qualifiers = "night")
    fun `my review in the dark theme`() = checkMine()

    @Test
    fun `every part of my review is optional and leaves no gap`() {
        val empty = PersonalizationUserReview(context).measured(402)
        assertEquals(0, empty.height)
        assertEquals(emptyList<String>(), empty.shownTexts())

        val review = mine { productName = null }.measured(402)
        assertEquals(0 to 0, at(review, stars(review)))
        review.rating = null
        review.measured(402)
        assertEquals(402, at(review, text(review, "Time")).first + text(review, "Time").width)
        review.time = null
        assertFalse(text(review, "|").isVisibleUpTo(review))
        review.date = null
        review.measured(402)
        assertEquals(0, top(review, "I recommend"))
        review.recommendation = ""
        review.measured(402)
        assertEquals(0, top(review, "Pros"))
        review.sections = emptyList()
        review.measured(402)
        assertEquals(0, at(review, photos(review)).second)
        review.photos = emptyList()
        review.measured(402)
        assertEquals(0, review.height)
        // And back.
        review.rating = 3f
        review.sections = sections.take(1)
        review.measured(402)
        assertEquals(0 to 32, at(review, stars(review)).second to top(review, "Pros"))
    }

    @Test
    fun `a time without a date has no divider, a section without a title or a text is one line`() {
        val review = mine { date = null; sections = listOf(PersonalizationReviewSection("", "Text only"), PersonalizationReviewSection("Title only", "")) }
        review.measured(402)
        assertFalse(text(review, "|").isVisibleUpTo(review))
        assertTrue(text(review, "Time").isVisibleUpTo(review))
        assertEquals(36, top(review, "Title only") - top(review, "Text only"))
    }

    @Test
    fun `callbacks of my review`() {
        val events = mutableListOf<String>()
        val review = mine { onProductClick = { events += "product" }; onPhotoClick = { events += "photo $it" } }
        review.descendants<PersonalizationReviewedProduct>().single().performClick()
        review.descendants<PersonalizationReviewPhotos.PhotoTile>()[2].performClick()
        assertEquals(listOf("product", "photo 2"), events)
        assertEquals(List(3) { "content://photos.test/$it" }, loaded)
        assertTrue(review.productImage.parent is PersonalizationReviewedProduct)
    }

    @Test
    fun `a large font takes the date under the stars`() {
        val large = context.createConfigurationContext(
            android.content.res.Configuration(context.resources.configuration).apply { fontScale = 2f }
        )
        val review = PersonalizationUserReview(large).apply {
            rating = 5f
            date = "19 September 2026"
            time = "10:35"
        }.measured(288)
        assertTrue(at(review, text(review, "10:35")).second >= 20)
        assertTrue(review.descendants<TextView>().all { at(review, it).first >= 0 && at(review, it).first + it.width <= 288 })
    }

    // --- another customer

    private fun checkOther() {
        val review = other().measured(402)
        review.assertPadding(16, 16, 16, 16)
        review.avatar.assertSize(40, 40)
        assertEquals(16 to 16, at(review, review.avatar))
        val name = text(review, "Username")
        val date = text(review, "25.09.2026 | 10:35")
        name.assertText(18, 28, R.color.personalization_text_primary)
        date.assertText(14, 20, R.color.personalization_text_hint)
        assertEquals(64 to 22, at(review, name))
        assertEquals(8, at(review, date).first - at(review, name).first - name.width)
        assertEquals(at(review, name).second + name.baseline, at(review, date).second + date.baseline)
        assertEquals(16 to 72, at(review, stars(review)))
        assertEquals(4, stars(review).filledStars)
        assertEquals(
            listOf(108, 148, 176, 216, 244, 284, 312),
            listOf("I recommend", "Pros", "Pros text", "Cons", "Cons text", "Commentary", "Commentary text").map { top(review, it) }
        )
        assertEquals(352, at(review, photos(review)).second)
        review.assertSize(402, 352 + 60 + 16)
    }

    @Test
    fun `a review of a product of the design`() = checkOther()

    @Test
    @Config(qualifiers = "night")
    fun `a review of a product in the dark theme`() = checkOther()

    @Test
    fun `a date that does not fit goes to the next line`() {
        val review = other { author = "A rather long name of the customer" }.measured(320)
        val name = text(review, "A rather long name of the customer")
        val date = text(review, "25.09.2026 | 10:35")
        assertEquals(at(review, name).first, at(review, date).first)
        assertTrue(at(review, date).second >= at(review, name).second + name.height)
    }

    @Test
    fun `optional parts of a review of a product`() {
        val review = PersonalizationProductReview(context).apply { author = "Username" }.measured(402)
        assertEquals(listOf("Username"), review.shownTexts())
        review.assertSize(402, 72)
        review.photos = listOf("content://photos.test/0")
        review.imageLoader = { view, _ -> view.setImageResource(R.drawable.personalization_ic_bags) }
        review.measured(402)
        assertEquals(72, at(review, photos(review)).second)
        assertTrue(photos(review).descendants<ImageView>().first().drawable != null)
        review.rating = 2.5f
        assertEquals(3, stars(review).filledStars)
        var opened = -1
        review.onPhotoClick = { opened = it }
        review.descendants<PersonalizationReviewPhotos.PhotoTile>().single().performClick()
        assertEquals(0, opened)
    }

    @Test
    fun `the status of moderation — a line of its own between the stars and the recommendation, 12 apart`() {
        val plain = mine().measured(402)
        assertTrue("no text, no status", plain.descendants<PersonalizationStatus>().none { it.isVisibleUpTo(plain) })
        val review = mine { statusText = "On moderation"; status = PersonalizationStatus.Status.WARNING }.measured(402)
        val status = review.descendants<PersonalizationStatus>().single()
        assertEquals("On moderation", status.text.toString())
        assertEquals(PersonalizationStatus.Size.SM, status.size)
        assertEquals(PersonalizationStatus.Status.WARNING, status.status)
        val row = stars(review).parent as View
        assertEquals(context.px(12), at(review, status).second - (at(review, row).second + row.height))
        assertEquals(12 + 16, top(review, "I recommend") - top(plain, "I recommend"))
        review.statusText = null
        review.measured(402)
        assertEquals("as without it", plain.height, review.height)
    }
}
