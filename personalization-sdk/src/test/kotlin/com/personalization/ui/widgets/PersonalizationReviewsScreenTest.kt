package com.personalization.ui.widgets

import android.view.View
import android.widget.LinearLayout
import com.personalization.R
import com.personalization.SDK
import com.personalization.SdkRegistry
import com.personalization.ui.components.PersonalizationBadge
import com.personalization.ui.components.PersonalizationProductImage
import com.personalization.ui.components.PersonalizationReviewPhotos
import com.personalization.ui.components.PersonalizationReviewSection
import com.personalization.ui.components.PersonalizationState
import com.personalization.ui.components.PersonalizationStatus
import com.personalization.ui.components.PersonalizationUserReview
import com.personalization.ui.components.descendants
import com.personalization.ui.components.isVisibleUpTo
import com.personalization.ui.components.px
import com.personalization.ui.components.shownTexts
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The customer's reviews on pages answered by hand: the first load with its error and Retry, no reviews, only waiting
 * products, the pages with repeats, an error and a double tap, a load on every showing that keeps or replaces the
 * list, answers that came too late, the parts of a review, its photos and the screen code for popups v3. The geometry
 * is the mock-up's (Reviews 708:10818).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w402dp-h874dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PersonalizationReviewsScreenTest {

    private val screens = mutableListOf<String>()
    private lateinit var sdk: SDK
    private val errors = mutableListOf<Throwable>()

    /** The pages asked for and their answers, in order, released by the test. */
    private val asked = mutableListOf<Int>()
    private val answers = mutableListOf<CompletableDeferred<PersonalizationReviewsPage>>()
    private val loader: suspend (Int) -> PersonalizationReviewsPage = { page ->
        asked += page
        CompletableDeferred<PersonalizationReviewsPage>().also { answers += it }.await()
    }

    @Before
    fun setUp() {
        SdkRegistry.reset()
        sdk = screensSdk(screens)
    }

    @After
    fun tearDown() = SdkRegistry.reset()

    private fun review(id: Int, name: String = "Product $id") = PersonalizationReviewRecord(
        id = "$id",
        name = name,
        brand = "Brand",
        rating = 4f,
        date = "19 September 2026",
        time = "10:35",
        recommendation = "I recommend this product",
        sections = listOf(PersonalizationReviewSection("Comment", "Good"))
    )

    private fun reviews(ids: IntRange) = ids.map { review(it) }

    private fun page(ids: IntRange, more: Boolean = false, total: Int? = null, waiting: Int = 0) =
        PersonalizationReviewsPage(reviews(ids), more, total, waiting)

    private fun shown(configure: PersonalizationReviewsScreen.() -> Unit = {}): PersonalizationReviewsScreen = inWindow { context ->
        PersonalizationReviewsScreen(context).apply {
            dispatcher = Dispatchers.Unconfined
            loader = this@PersonalizationReviewsScreenTest.loader
            onError = { errors += it }
            onWaitingClick = {}
            imageLoader = { _, _ -> }
            configure()
            attach(sdk)
        }
    }.second

    private fun answer(page: PersonalizationReviewsPage, index: Int = answers.lastIndex) {
        answers[index].complete(page)
        idle()
    }

    private fun fail(index: Int = answers.lastIndex) {
        answers[index].completeExceptionally(IllegalStateException("no network"))
        idle()
    }

    private fun loaded(page: PersonalizationReviewsPage, configure: PersonalizationReviewsScreen.() -> Unit = {}) =
        shown(configure).also { answer(page) }

    private fun cards(screen: PersonalizationReviewsScreen) = screen.list.descendants<PersonalizationUserReview>()
    private fun names(screen: PersonalizationReviewsScreen) = cards(screen).map { it.productName.toString() }
    private fun ids(screen: PersonalizationReviewsScreen) = screen.reviews.map { it.id.toInt() }

    // --- The first load -----------------------------------------------------------------------------

    @Test
    fun `the loader, then the reviews in the host's order`() {
        val screen = shown()
        assertEquals(listOf(1), asked)
        assertTrue(screen.loaderView.isVisibleOnScreen())
        assertFalse("nothing is said before the answer", screen.emptyState.isVisibleOnScreen())
        answer(page(1..3, total = 3))
        assertFalse(screen.status.isVisibleOnScreen())
        assertEquals(listOf("Product 1", "Product 2", "Product 3"), names(screen))
        assertEquals("Reviews", screen.title.text.toString())
        assertEquals("Your reviews", screen.reviewsTitle.text.toString())
        assertTrue(screen.reviewsTitle.isVisibleOnScreen())
    }

    @Test
    fun `an error of the first load and Retry`() {
        val screen = shown()
        fail()
        assertTrue(screen.errorView.isVisibleOnScreen())
        assertEquals(listOf("Could not load the reviews.", "Retry"), screen.errorView.shownTexts())
        assertEquals(1, errors.size)
        assertTrue("no toast over the error", toasts(screen).isEmpty())
        screen.retryButton.performClick()
        assertTrue(screen.loaderView.isVisibleOnScreen())
        assertFalse(screen.errorView.isVisibleOnScreen())
        answer(page(1..1))
        assertEquals(listOf("Product 1"), names(screen))
        assertEquals(listOf(1, 1), asked)
    }

    @Test
    fun `no reviews and nothing waiting — the state with a star and Start shopping`() {
        var shopping = 0
        val screen = loaded(PersonalizationReviewsPage(emptyList(), total = 0)) { onStartShopping = { shopping++ } }
        assertTrue(screen.emptyState.isVisibleOnScreen())
        assertEquals("You have not left any reviews yet.", screen.emptyState.message.toString())
        assertEquals(R.drawable.personalization_ic_star, screen.emptyState.icon)
        assertEquals(PersonalizationState.Tone.NEUTRAL, screen.emptyState.tone)
        assertEquals("Start shopping", screen.emptyState.actionText.toString())
        screen.emptyState.onAction?.invoke()
        assertEquals(1, shopping)
        assertFalse(screen.waitingCard.isVisibleOnScreen())
        assertFalse(screen.reviewsTitle.isVisibleOnScreen())
        assertFalse("no Showed 0 from 0", screen.countView.isVisibleOnScreen())
        screen.onStartShopping = null
        assertNull("no button without a handler", screen.emptyState.actionText)
    }

    @Test
    fun `only waiting products — the row above the state, no button and no subtitle`() {
        val screen = loaded(PersonalizationReviewsPage(emptyList(), waitingCount = 2)) { onStartShopping = {} }
        assertTrue(screen.waitingCard.isVisibleOnScreen())
        assertTrue(screen.emptyState.isVisibleOnScreen())
        assertNull(screen.emptyState.actionText)
        assertFalse(screen.reviewsTitle.isVisibleOnScreen())
        assertTrue(screen.waitingCard.bottom <= screen.status.top)
    }

    // --- The waiting row ----------------------------------------------------------------------------

    @Test
    fun `the waiting row — its number, a tap, and only with both the number and the handler`() {
        val screen = loaded(page(1..1, waiting = 3))
        assertTrue(screen.waitingCard.isVisibleOnScreen())
        assertEquals("Waiting for your reviews", screen.waitingItem.text.toString())
        assertEquals("3", screen.waitingItem.badge.toString())
        assertEquals("3", screen.waitingItem.descendants<PersonalizationBadge>().single().text.toString())
        var taps = 0
        screen.onWaitingClick = { taps++ }
        screen.waitingCard.performClick()
        assertEquals(1, taps)
        screen.onWaitingClick = null
        assertFalse(screen.waitingCard.isVisibleOnScreen())
        screen.onWaitingClick = {}
        screen.reload()
        answer(page(1..1, waiting = 0))
        assertFalse(screen.waitingCard.isVisibleOnScreen())
    }

    // --- The pages ----------------------------------------------------------------------------------

    @Test
    fun `Load more adds the page without repeats, the number follows, at the end the button goes`() {
        val screen = loaded(page(1..10, more = true, total = 12))
        assertEquals("Showed 10 from 12", screen.countView.shownTexts().joinToString(" ").replace("  ", " "))
        assertTrue(screen.loadMoreButton.isVisibleOnScreen())
        val first = cards(screen).first()
        screen.loadMoreButton.performClick()
        assertFalse("off while a page is on its way", screen.loadMoreButton.isEnabled)
        screen.loadMoreButton.callOnClick()
        assertEquals("one request at a time", listOf(1, 2), asked)
        answer(PersonalizationReviewsPage(reviews(10..12), hasMore = false))
        assertEquals((1..12).toList(), ids(screen))
        assertEquals(12, cards(screen).size)
        assertSame("what is shown is not built anew", first, cards(screen).first())
        assertFalse(screen.loadMoreButton.isVisibleOnScreen())
        assertEquals("Showed 12 from 12", screen.countView.shownTexts().joinToString(" ").replace("  ", " "))
    }

    @Test
    fun `an empty page ends the list whatever it says of more`() {
        val screen = loaded(page(1..2, more = true))
        screen.loadMoreButton.performClick()
        answer(PersonalizationReviewsPage(emptyList(), hasMore = true))
        assertFalse(screen.loadMoreButton.isVisibleOnScreen())
        assertEquals(listOf(1, 2), ids(screen))
    }

    @Test
    fun `an error of a next page — the list stays, a toast and onError, the button asks for it again`() {
        val screen = loaded(page(1..2, more = true))
        screen.loadMoreButton.performClick()
        fail()
        assertEquals(listOf(1, 2), ids(screen))
        assertEquals(listOf("Could not load more reviews. Try again."), toasts(screen))
        assertEquals(1, errors.size)
        assertTrue(screen.loadMoreButton.isEnabled)
        screen.loadMoreButton.performClick()
        assertEquals(listOf(1, 2, 2), asked)
        answer(page(3..3))
        assertEquals(listOf(1, 2, 3), ids(screen))
    }

    @Test
    fun `without a total there is no number, without more pages no button`() {
        val screen = loaded(page(1..2))
        assertFalse(screen.countView.isVisibleOnScreen())
        assertFalse(screen.loadMoreButton.isVisibleOnScreen())
    }

    // --- Shown again --------------------------------------------------------------------------------

    @Test
    fun `shown again with the same first page — the pages stay, the numbers are new`() {
        val screen = loaded(page(1..2, more = true, total = 4, waiting = 1))
        screen.loadMoreButton.performClick()
        answer(page(3..4))
        val card = cards(screen).first()
        showAgain(screen)
        assertEquals(listOf(1, 2, 1), asked)
        assertTrue("the list does not hide", screen.list.isVisibleOnScreen())
        assertFalse(screen.loaderView.isVisibleOnScreen())
        answer(page(1..2, more = true, total = 5, waiting = 7))
        assertEquals(listOf(1, 2, 3, 4), ids(screen))
        assertSame(card, cards(screen).first())
        assertEquals("7", screen.waitingItem.badge.toString())
        assertTrue(screen.countView.shownTexts().joinToString(" ").endsWith("5"))
        assertFalse("the end is still the end", screen.loadMoreButton.isVisibleOnScreen())
    }

    @Test
    fun `shown again with another first page — it alone, the pages after it start anew`() {
        val screen = loaded(page(1..2, more = true, total = 4))
        screen.loadMoreButton.performClick()
        answer(page(3..4))
        showAgain(screen)
        answer(page(0..1, more = true, total = 5))
        assertEquals(listOf(0, 1), ids(screen))
        assertTrue(screen.loadMoreButton.isVisibleOnScreen())
        screen.loadMoreButton.performClick()
        assertEquals("page 2 again", 2, asked.last())
    }

    @Test
    fun `the same ids with another text are another page`() {
        val screen = loaded(page(1..2))
        showAgain(screen)
        answer(PersonalizationReviewsPage(listOf(review(1).copy(statusText = "Published"), review(2))))
        assertEquals("Published", cards(screen).first().statusText.toString())
    }

    @Test
    fun `an error when shown again — only onError, the list stays`() {
        val screen = loaded(page(1..2))
        showAgain(screen)
        fail()
        assertEquals(listOf(1, 2), ids(screen))
        assertFalse(screen.errorView.isVisibleOnScreen())
        assertTrue(toasts(screen).isEmpty())
        assertEquals(1, errors.size)
    }

    // --- Late answers -------------------------------------------------------------------------------

    @Test
    fun `a next page that comes after another first page is dropped`() {
        val screen = loaded(page(1..2, more = true))
        screen.loadMoreButton.performClick()
        screen.reload()
        answer(page(5..6, more = true), index = 2)
        assertTrue("the button works again", screen.loadMoreButton.isEnabled)
        answer(page(3..4), index = 1)
        assertEquals(listOf(5, 6), ids(screen))
    }

    @Test
    fun `an answer after the screen has gone is dropped, the next showing loads again`() {
        val screen = shown()
        val parent = screen.parent as android.view.ViewGroup
        parent.removeView(screen)
        idle()
        answer(page(1..1), index = 0)
        assertTrue(screen.reviews.isEmpty())
        parent.addView(screen)
        idle()
        assertEquals(listOf(1, 1), asked)
        answer(page(2..2))
        assertEquals(listOf(2), ids(screen))
        assertTrue(errors.isEmpty())
    }

    // --- A review -----------------------------------------------------------------------------------

    @Test
    fun `a review's parts, the status only with its text`() {
        val images = mutableListOf<String>()
        val full = review(1).copy(
            imageUrl = "https://shop.test/1.png",
            statusText = "On moderation",
            status = PersonalizationStatus.Status.WARNING,
            sections = listOf(PersonalizationReviewSection("Advantages", "Light"), PersonalizationReviewSection("Comment", "Good")),
            photos = listOf("https://shop.test/a.png")
        )
        val screen = loaded(PersonalizationReviewsPage(listOf(full, review(2)))) { imageLoader = { _, url -> images += url } }
        val (first, second) = cards(screen)
        assertEquals(
            listOf("Brand", "Product 1", "19 September 2026", "|", "10:35", "On moderation", "I recommend this product", "Advantages", "Light", "Comment", "Good"),
            first.shownTexts()
        )
        val status = first.descendants<PersonalizationStatus>().single()
        assertEquals(PersonalizationStatus.Status.WARNING, status.status)
        assertTrue(second.descendants<PersonalizationStatus>().none { it.isVisibleUpTo(second) })
        assertEquals(listOf("https://shop.test/1.png", "https://shop.test/a.png"), images)
    }

    @Test
    fun `a tap on the product gives the review, without a handler there is nothing to tap`() {
        val screen = loaded(page(1..2))
        assertNull(cards(screen).first().onProductClick)
        val clicked = mutableListOf<String>()
        screen.onProductClick = { clicked += it.id }
        cards(screen)[1].onProductClick?.invoke()
        assertEquals(listOf("2"), clicked)
    }

    @Test
    fun `a photo opens the viewer at it, without removal, and the viewer goes with the screen`() {
        val photos = listOf("https://shop.test/a.png", "https://shop.test/b.png")
        val screen = loaded(PersonalizationReviewsPage(listOf(review(1).copy(photos = photos))))
        val row = cards(screen).first().descendants<PersonalizationReviewPhotos>().single()
        row.onPhotoClick?.invoke(1)
        val viewer = screen.photoViewer
        assertNotNull(viewer)
        assertEquals(photos, viewer!!.photos)
        assertEquals(1, viewer.selectedIndex)
        assertNull("only to look at", viewer.onRemove)
        row.onPhotoClick?.invoke(0)
        assertSame("one at a time", viewer, screen.photoViewer)
        viewer.dismiss()
        idle()
        assertNull(screen.photoViewer)
        // Under another screen the viewer closes and does not come back with it.
        row.onPhotoClick?.invoke(0)
        val covered = screen.photoViewer!!
        (screen.parent as android.view.View).visibility = android.view.View.GONE
        idle()
        assertFalse(covered.isShowing)
        (screen.parent as android.view.View).visibility = android.view.View.VISIBLE
        idle()
        assertNull(screen.photoViewer)
        row.onPhotoClick?.invoke(0)
        val second = screen.photoViewer!!
        (screen.parent as android.view.ViewGroup).removeView(screen)
        idle()
        assertFalse(second.isShowing)
    }

    // --- Around -------------------------------------------------------------------------------------

    @Test
    fun `the screen code on every showing, none without a code`() {
        val screen = shown()
        assertEquals(listOf("reviews"), screens)
        showAgain(screen)
        assertEquals(listOf("reviews", "reviews"), screens)
        screen.screenName = null
        showAgain(screen)
        assertEquals(2, screens.size)
    }

    @Test
    fun `back only with its handler, the texts are the host's`() {
        val screen = loaded(page(1..2, more = true, total = 9, waiting = 1))
        assertFalse(screen.title.showBack)
        screen.onBack = {}
        assertTrue(screen.title.showBack)
        screen.titleText = "Meine Bewertungen"
        screen.waitingText = "Offen"
        screen.reviewsTitleText = "Abgegeben"
        screen.countPrefix = "Gezeigt"
        screen.countSeparator = "von"
        screen.loadMoreText = "Mehr"
        assertEquals("Meine Bewertungen", screen.title.text.toString())
        assertEquals("Offen", screen.waitingItem.text.toString())
        assertEquals("Abgegeben", screen.reviewsTitle.text.toString())
        assertEquals("Mehr", screen.loadMoreButton.text.toString())
        assertEquals("Gezeigt 2 von 9", screen.countView.shownTexts().joinToString(" ").replace("  ", " "))
        screen.titleText = ""
        assertEquals("Reviews", screen.title.text.toString())
    }

    // --- The mock-up --------------------------------------------------------------------------------

    private fun View.top(screen: View) = IntArray(2).also(::getLocationInWindow)[1] - IntArray(2).also(screen::getLocationInWindow)[1]
    private fun View.left(screen: View) = IntArray(2).also(::getLocationInWindow)[0] - IntArray(2).also(screen::getLocationInWindow)[0]

    @Test
    fun `the geometry of the mock-up`() {
        val screen = loaded(page(1..2, more = true, total = 55, waiting = 3))
        fun px(dp: Int) = screen.context.px(dp)
        assertEquals(px(40), screen.title.height)
        // The row: 370 x 58, 16 under the title; the item in it is 336 x 32.
        assertEquals(px(56), screen.waitingCard.top(screen))
        assertEquals(px(16), screen.waitingCard.left(screen))
        assertEquals(listOf(370, 58).map(::px), listOf(screen.waitingCard.width, screen.waitingCard.height))
        assertEquals(listOf(336, 32).map(::px), listOf(screen.waitingItem.width, screen.waitingItem.height))
        assertEquals(px(17), screen.waitingItem.left)
        assertEquals("the subtitle 16 under the row", px(56 + 58 + 16), screen.reviewsTitle.top(screen))
        assertEquals(px(32), screen.reviewsTitle.height)
        assertEquals("the reviews 12 under the subtitle", px(56 + 58 + 16 + 32 + 12), screen.list.top(screen))
        // 12, a line of 1, 12 between the reviews.
        val list = screen.list as LinearLayout
        assertEquals(3, list.childCount)
        val (first, line, second) = List(3) { list.getChildAt(it) }
        assertEquals(listOf(12, 1, 12).map(::px), listOf(line.top - first.bottom, line.height, second.top - line.bottom))
        assertEquals(px(120), first.descendants<PersonalizationProductImage>().single().width)
        // The number 32 under the last review, the button 16 under it, 16 below.
        assertEquals(px(32), screen.countView.top(screen) - (screen.list.top(screen) + screen.list.height))
        assertEquals(px(16), screen.loadMoreButton.top(screen) - (screen.countView.top(screen) + screen.countView.height))
        assertEquals(px(40), screen.loadMoreButton.height)
        assertEquals(px(370), screen.loadMoreButton.width)
    }
}
