package com.personalization.ui.widgets

import android.text.InputType
import android.view.View
import android.view.ViewGroup
import com.personalization.R
import com.personalization.SDK
import com.personalization.SdkRegistry
import com.personalization.ui.components.PersonalizationButton
import com.personalization.ui.components.PersonalizationInputField
import com.personalization.ui.components.PersonalizationReviewStars
import com.personalization.ui.components.PersonalizationState
import com.personalization.ui.widgets.PersonalizationReviewSubmitResult.Error
import com.personalization.ui.widgets.PersonalizationReviewSubmitResult.Ok
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog

/**
 * The form of a new review on answers given by hand: Send only with a rating, the form it gives, one sending at a
 * time, ok, error and an exception, where the form goes next, the drafts, Previous and Next, a new list of the host at
 * rest and while sending, late answers, the photos and the screen code for popups v3.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PersonalizationNewReviewScreenTest {

    private val screens = mutableListOf<String>()
    private lateinit var sdk: SDK

    private val sent = mutableListOf<Pair<String, PersonalizationReviewForm>>()
    private val answers = mutableListOf<CompletableDeferred<PersonalizationReviewSubmitResult>>()
    private val submit: suspend (PersonalizationReviewItem, PersonalizationReviewForm) -> PersonalizationReviewSubmitResult = { item, form ->
        sent += item.id to form
        CompletableDeferred<PersonalizationReviewSubmitResult>().also { answers += it }.await()
    }

    /** onSubmitted and onFinished, in order. */
    private val events = mutableListOf<String>()

    private val asked = mutableListOf<Int>()
    private val picks = mutableListOf<CompletableDeferred<List<String>>>()
    private val pick: suspend (Int) -> List<String> = { remaining ->
        asked += remaining
        CompletableDeferred<List<String>>().also { picks += it }.await()
    }

    @Before
    fun setUp() {
        SdkRegistry.reset()
        sdk = screensSdk(screens)
    }

    @After
    fun tearDown() = SdkRegistry.reset()

    private fun items(vararg ids: String) = ids.map { PersonalizationReviewItem(it, "Product $it", "Brand $it") }

    private fun shown(vararg ids: String = arrayOf("a", "b", "c"), configure: PersonalizationNewReviewScreen.() -> Unit = {}): PersonalizationNewReviewScreen =
        inWindow { context ->
            PersonalizationNewReviewScreen(context).apply {
                dispatcher = Dispatchers.Unconfined
                imageLoader = { _, _ -> }
                items = items(*ids)
                submit = this@PersonalizationNewReviewScreenTest.submit
                onSubmitted = { item, _ -> events += "submitted ${item.id}" }
                onFinished = { events += "finished" }
                configure()
                attach(sdk)
            }
        }.second

    private fun answer(result: PersonalizationReviewSubmitResult) {
        answers.last().complete(result)
        idle()
    }

    private fun pick(vararg photos: String) {
        picks.last().complete(photos.toList())
        idle()
    }

    private fun PersonalizationNewReviewScreen.rate(rating: Int) {
        stars.rating = rating.toFloat()
        stars.onChange?.invoke(rating)
    }

    private fun PersonalizationNewReviewScreen.recommend(row: Int) {
        recommendField.onSelectClick?.invoke()
        idle()
        assertTrue(recommendMenu.isShowing)
        recommendMenu.rows[row].performClick()
        idle()
    }

    private fun PersonalizationNewReviewScreen.sendRated(rating: Int = 5) {
        rate(rating)
        sendButton.performClick()
        idle()
    }

    private fun PersonalizationNewReviewScreen.ids() = items.map { it.id }

    // --- The form -------------------------------------------------------------------------------------

    @Test
    fun `the first product and an empty form`() {
        val screen = shown()
        assertEquals("New review", screen.title.text.toString())
        assertEquals("Product a" to "Brand a", screen.product.name.toString() to screen.product.brand.toString())
        assertEquals(PersonalizationReviewStars.Size.MD, screen.stars.size)
        assertEquals(0, screen.stars.filledStars)
        assertEquals(PersonalizationInputField.Type.SELECT, screen.recommendField.type)
        assertEquals("Would you recommend this product?", screen.recommendField.placeholder.toString())
        assertTrue(screen.recommendField.text.isNullOrEmpty())
        assertEquals(
            listOf("Advantages", "Disadvantages", "Comment"),
            listOf(screen.advantagesField, screen.disadvantagesField, screen.commentField).map { it.label.toString() }
        )
        listOf(screen.advantagesField, screen.disadvantagesField, screen.commentField).forEach {
            assertTrue(it.multiline)
            assertEquals(PersonalizationInputField.Size.MD, it.size)
            assertTrue(it.editText.inputType and InputType.TYPE_TEXT_FLAG_CAP_SENTENCES != 0)
            assertTrue(it.editText.inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0)
        }
        assertEquals("Send review", screen.sendButton.text.toString())
        assertEquals(PersonalizationButton.Size.MD to PersonalizationButton.ButtonView.PRIMARY, screen.sendButton.size to screen.sendButton.buttonView)
        assertFalse(screen.title.showBack)
        screen.onBack = {}
        assertTrue(screen.title.showBack)
    }

    @Test
    fun `startItemId opens its product, an unknown one the first`() {
        assertEquals("b", shown { startItemId = "b" }.current?.id)
        assertEquals("a", shown { startItemId = "x" }.current?.id)
    }

    @Test
    fun `Send is off until there is a rating, and without submit`() {
        val screen = shown()
        assertFalse(screen.sendButton.isEnabled)
        screen.commentField.text = "Good"
        assertFalse("a text alone is not enough", screen.sendButton.isEnabled)
        screen.send()
        assertTrue(sent.isEmpty())
        screen.rate(3)
        assertTrue(screen.sendButton.isEnabled)
        screen.submit = null
        assertFalse(screen.sendButton.isEnabled)
    }

    @Test
    fun `the form — the rating alone, the recommendation not chosen`() {
        shown().sendRated(2)
        assertEquals(listOf("a" to PersonalizationReviewForm(rating = 2)), sent)
        assertNull(sent.single().second.recommended)
    }

    @Test
    fun `the form — everything, the texts trimmed`() {
        val screen = shown()
        screen.recommend(0)
        assertEquals("I recommend this product", screen.recommendField.text.toString())
        screen.advantagesField.text = "  Light\n"
        screen.disadvantagesField.text = " \n "
        screen.commentField.text = "Good\nindeed "
        screen.sendRated(4)
        assertEquals(PersonalizationReviewForm(4, true, "Light", "", "Good\nindeed"), sent.single().second)
    }

    @Test
    fun `not recommended`() {
        val screen = shown()
        screen.recommend(1)
        assertEquals("I do not recommend this product", screen.recommendField.text.toString())
        screen.sendRated()
        assertEquals(false, sent.single().second.recommended)
    }

    // --- Sending --------------------------------------------------------------------------------------

    @Test
    fun `while sending — the loader, everything off, no second call, no edits`() {
        val screen = shown("a", "b", "c") { startItemId = "b"; onAddPhotos = pick }
        screen.commentField.text = "Good"
        screen.sendRated()
        assertTrue(screen.submitting)
        assertTrue(screen.sendLoader.isVisibleOnScreen())
        listOf(
            screen.sendButton, screen.stars, screen.recommendField, screen.advantagesField, screen.disadvantagesField,
            screen.commentField, screen.photosView, screen.previousButton, screen.nextButton
        ).forEach { assertFalse("$it is off", it.isEnabled) }
        screen.send()
        assertEquals(1, sent.size)
        screen.nextButton.callOnClick()
        assertEquals("b", screen.current?.id)
        screen.commentField.editText.append(" typed late")
        assertEquals("Good", screen.commentField.text.toString())
        screen.recommendField.onSelectClick?.invoke()
        assertFalse(screen.recommendMenu.isShowing)
        screen.photosView.onAdd?.invoke()
        assertTrue(asked.isEmpty())
        answer(Error())
        listOf(screen.sendButton, screen.stars, screen.commentField, screen.nextButton).forEach { assertTrue(it.isEnabled) }
        assertFalse(screen.sendLoader.isVisibleOnScreen())
    }

    @Test
    fun `ok — the toast, onSubmitted, the product leaves and the next one is shown empty`() {
        val screen = shown()
        screen.commentField.text = "Good"
        screen.sendRated()
        answer(Ok)
        assertEquals(listOf("Thank you! Your review has been sent."), toasts(screen))
        assertEquals(listOf("submitted a"), events)
        assertEquals(listOf("b", "c"), screen.ids())
        assertEquals("b", screen.current?.id)
        assertEquals("", screen.commentField.text.toString())
        assertEquals(0, screen.stars.filledStars)
        assertFalse(screen.sendButton.isEnabled)
    }

    @Test
    fun `ok on a product between goes to the one after it`() {
        val screen = shown { startItemId = "b" }
        screen.sendRated()
        answer(Ok)
        assertEquals("c", screen.current?.id)
    }

    @Test
    fun `ok on the last product goes to the one before it, on the only one the screen is done`() {
        val screen = shown("a", "b") { startItemId = "b" }
        screen.sendRated()
        answer(Ok)
        assertEquals("a", screen.current?.id)
        assertEquals(listOf("submitted b"), events)
        screen.sendRated()
        answer(Ok)
        assertEquals(listOf("submitted b", "submitted a", "finished"), events)
        assertNull(screen.current)
        assertFalse(screen.formView.isVisibleOnScreen())
        assertTrue(screen.doneState.isVisibleOnScreen())
        assertFalse(screen.loaderView.isVisibleOnScreen())
        assertEquals("You have reviewed everything.", screen.doneState.message.toString())
        assertEquals(R.drawable.personalization_ic_star, screen.doneState.icon)
        assertEquals(PersonalizationState.Tone.NEUTRAL, screen.doneState.tone)
    }

    @Test
    fun `an error — its text or the default one, what was entered stays`() {
        val screen = shown()
        screen.commentField.text = "Good"
        screen.sendRated(4)
        answer(Error("Too many reviews"))
        assertEquals(listOf("Too many reviews"), toasts(screen))
        assertEquals("a" to "Good", screen.current?.id to screen.commentField.text.toString())
        assertEquals(4, screen.stars.filledStars)
        screen.sendButton.performClick()
        answer(Error())
        assertEquals("Could not send the review. Try again.", toasts(screen).last())
        assertTrue(events.isEmpty())
        assertEquals(2, sent.size)
    }

    @Test
    fun `an exception is an error, its text is neither shown nor logged`() {
        val screen = shown()
        screen.sendRated()
        answers.last().completeExceptionally(IllegalStateException("phone 555-private"))
        idle()
        assertEquals(listOf("Could not send the review. Try again."), toasts(screen))
        assertEquals(listOf("a", "b", "c"), screen.ids())
        assertTrue(ShadowLog.getLogs().any { it.msg.contains("submit failed: IllegalStateException") })
        assertTrue(ShadowLog.getLogs().none { it.msg.contains("555-private") })
    }

    // --- Previous, Next and the drafts ------------------------------------------------------------------

    @Test
    fun `Previous and Next — only Next on the first, both between, only Previous on the last, none alone`() {
        val screen = shown()
        fun buttons() = screen.previousButton.isVisibleOnScreen() to screen.nextButton.isVisibleOnScreen()
        assertEquals("Previous" to "Next", screen.previousButton.text.toString() to screen.nextButton.text.toString())
        assertEquals(false to true, buttons())
        screen.nextButton.performClick()
        assertEquals("b", screen.current?.id)
        assertEquals(true to true, buttons())
        screen.nextButton.performClick()
        assertEquals("c", screen.current?.id)
        assertEquals(true to false, buttons())
        screen.previousButton.performClick()
        assertEquals("b", screen.current?.id)
        screen.items = items("b")
        assertEquals(false to false, buttons())
        assertFalse(screen.navigation.isVisibleOnScreen())
    }

    @Test
    fun `every product keeps its own draft`() {
        val screen = shown { onAddPhotos = pick }
        screen.rate(4)
        screen.recommend(1)
        screen.advantagesField.text = "Light"
        screen.photosView.onAdd?.invoke()
        pick("photo a")
        screen.nextButton.performClick()
        assertEquals(0, screen.stars.filledStars)
        assertTrue(screen.recommendField.text.isNullOrEmpty())
        assertEquals("", screen.advantagesField.text.toString())
        assertTrue(screen.photosView.photos.isEmpty())
        assertFalse(screen.sendButton.isEnabled)
        screen.advantagesField.text = "Cheap"
        screen.previousButton.performClick()
        assertEquals(4, screen.stars.filledStars)
        assertEquals("I do not recommend this product", screen.recommendField.text.toString())
        assertEquals("Light", screen.advantagesField.text.toString())
        assertEquals(listOf("photo a"), screen.photosView.photos)
        assertTrue(screen.sendButton.isEnabled)
        screen.nextButton.performClick()
        assertEquals("Cheap", screen.advantagesField.text.toString())
    }

    // --- A new list ---------------------------------------------------------------------------------

    @Test
    fun `no list yet — the loader, an empty one — everything is reviewed`() {
        val screen = inWindow { PersonalizationNewReviewScreen(it).apply { attach(sdk) } }.second
        assertTrue(screen.loaderView.isVisibleOnScreen())
        assertFalse(screen.doneState.isVisibleOnScreen())
        screen.items = emptyList()
        assertTrue(screen.doneState.isVisibleOnScreen())
        assertFalse(screen.loaderView.isVisibleOnScreen())
        assertTrue("nothing was sent", events.isEmpty())
    }

    @Test
    fun `a new list keeps the product and its draft, and what is being typed`() {
        val screen = shown()
        screen.nextButton.performClick()
        screen.commentField.text = "Good"
        val typed = screen.commentField.editText.text
        screen.items = items("x", "b", "y")
        assertEquals("b", screen.current?.id)
        assertEquals("Good", screen.commentField.text.toString())
        assertTrue("the field is not written again", typed === screen.commentField.editText.text)
        assertTrue(screen.previousButton.isVisibleOnScreen() && screen.nextButton.isVisibleOnScreen())
    }

    @Test
    fun `a new list without the product — the nearest one, the drafts of those gone are dropped`() {
        val screen = shown("a", "b", "c", "d") { startItemId = "b" }
        screen.commentField.text = "Draft b"
        screen.items = items("a", "c", "d")
        assertEquals("the next one", "c", screen.current?.id)
        screen.items = items("a", "z")
        assertEquals("the one before", "a", screen.current?.id)
        screen.items = items("b", "a")
        screen.previousButton.performClick()
        assertEquals("b", screen.current?.id)
        assertEquals("its draft was dropped with it", "", screen.commentField.text.toString())
        screen.items = items("q", "r")
        assertNotNull("none of them is left", screen.current)
    }

    @Test
    fun `the same list again does not bring back what was sent, repeats of an id are one`() {
        val given = items("a", "b", "b")
        val screen = shown { items = given }
        assertEquals(listOf("a", "b"), screen.ids())
        screen.sendRated()
        answer(Ok)
        screen.items = items("a", "b", "b")
        assertEquals(listOf("b"), screen.ids())
    }

    @Test
    fun `what was sent does not come back with another list either, also after the last one, until the form starts over`() {
        val screen = shown("a", "b")
        screen.sendRated()
        answer(Ok)
        val renamed = items("a") + PersonalizationReviewItem("b", "Another name")
        screen.items = renamed
        assertEquals(listOf("b"), screen.ids())
        assertEquals("Another name", screen.product.name.toString())
        screen.sendRated()
        screen.items = items("a", "b")
        answer(Ok)
        assertEquals(listOf("submitted a", "submitted b", "finished"), events)
        screen.items = renamed
        assertTrue(screen.ids().isEmpty())
        assertTrue(screen.doneState.isVisibleOnScreen())
        screen.items = renamed + items("c")
        assertEquals(listOf("c"), screen.ids())
        screen.attach(screensSdk(mutableListOf()))
        assertEquals(listOf("a", "b", "c"), screen.ids())
    }

    @Test
    fun `a list that comes while sending waits for the answer`() {
        val screen = shown()
        screen.sendRated()
        screen.items = items("a", "c", "n")
        assertEquals("a", screen.current?.id)
        assertEquals(listOf("a", "b", "c"), screen.ids())
        answer(Ok)
        assertEquals("without the one just sent", listOf("c", "n"), screen.ids())
        assertEquals("c", screen.current?.id)
        screen.sendRated()
        screen.items = items("n")
        answer(Error())
        assertEquals("after an error too", listOf("n"), screen.ids())
        assertEquals("n", screen.current?.id)
    }

    // --- Late answers -------------------------------------------------------------------------------

    @Test
    fun `ok after the screen has gone — nothing is shown or called, the product is gone from the form`() {
        val screen = shown()
        val parent = screen.parent as ViewGroup
        screen.commentField.text = "Good"
        screen.sendRated()
        parent.removeView(screen)
        idle()
        answer(Ok)
        assertTrue(events.isEmpty())
        parent.addView(screen)
        idle()
        assertTrue(toasts(screen).isEmpty())
        assertTrue(events.isEmpty())
        assertEquals(listOf("b", "c"), screen.ids())
        assertEquals("b", screen.current?.id)
        assertEquals("", screen.commentField.text.toString())
        screen.rate(1)
        assertTrue(screen.sendButton.isEnabled)
    }

    @Test
    fun `an error after the screen has gone — no toast, what was entered is there again`() {
        val screen = shown()
        val parent = screen.parent as ViewGroup
        screen.commentField.text = "Good"
        screen.sendRated()
        parent.removeView(screen)
        answer(Error("late"))
        parent.addView(screen)
        idle()
        assertTrue(toasts(screen).isEmpty())
        assertEquals("Good", screen.commentField.text.toString())
        assertTrue(screen.sendButton.isEnabled)
    }

    @Test
    fun `another instance while sending — the form starts over, the late answer changes and shows nothing`() {
        val screen = shown { startItemId = "b" }
        screen.sendRated()
        answer(Ok)
        screen.commentField.text = "Good"
        screen.sendRated()
        val late = answers.last()
        screen.attach(sdk)
        assertTrue("the same instance is no change", screen.submitting)
        events.clear()
        passSeconds(5)
        screen.attach(screensSdk(mutableListOf()))
        assertFalse(screen.submitting)
        assertEquals("what was sent is back", listOf("a", "b", "c"), screen.ids())
        assertEquals("b", screen.current?.id)
        assertEquals("" to 0, screen.commentField.text.toString() to screen.stars.filledStars)
        screen.nextButton.performClick()
        assertEquals("no draft of another product either", "" to 0, screen.commentField.text.toString() to screen.stars.filledStars)
        screen.previousButton.performClick()
        screen.commentField.text = "New"
        late.complete(Ok)
        idle()
        assertEquals(listOf("a", "b", "c"), screen.ids())
        assertEquals("New", screen.commentField.text.toString())
        assertTrue(events.isEmpty())
        assertTrue(toasts(screen).isEmpty())
        // The new form has its own sending.
        screen.sendRated()
        assertEquals(3, sent.size)
    }

    @Test
    fun `another instance while the last product is sent — the host's products again, neither the end nor onFinished`() {
        val screen = shown("a", "b")
        screen.sendRated()
        answer(Ok)
        screen.sendRated()
        events.clear()
        passSeconds(5)
        screen.attach(screensSdk(mutableListOf()))
        answer(Ok)
        assertEquals(listOf("a", "b"), screen.ids())
        assertEquals("a", screen.current?.id)
        assertFalse(screen.doneState.isVisibleOnScreen())
        assertTrue(events.isEmpty())
        assertTrue(toasts(screen).isEmpty())
    }

    @Test
    fun `another shop starts the form over too, the first one does not`() {
        val screen = shown { screenName = null }
        screen.shopId = "one"
        screen.commentField.text = "Good"
        screen.shopId = "one"
        assertEquals("Good", screen.commentField.text.toString())
        screen.shopId = "two"
        assertEquals("", screen.commentField.text.toString())
    }

    @Test
    fun `photos on their way when the instance changes are dropped, the plus works at once`() {
        val screen = shown { onAddPhotos = pick }
        screen.photosView.onAdd?.invoke()
        val late = picks.last()
        screen.attach(screensSdk(mutableListOf()))
        screen.photosView.onAdd?.invoke()
        assertEquals(2, asked.size)
        late.complete(listOf("late"))
        idle()
        assertTrue(screen.photosView.photos.isEmpty())
        screen.rate(5)
        assertFalse("the new choice is still on its way", screen.sendButton.isEnabled)
        pick("1")
        assertEquals(listOf("1"), screen.photosView.photos)
    }

    // --- The menu and the viewer --------------------------------------------------------------------

    /** The form with its viewer or its menu open: [open] opens, [isOpen] tells. */
    private fun popups(): List<Triple<String, PersonalizationNewReviewScreen.() -> Unit, PersonalizationNewReviewScreen.() -> Boolean>> = listOf(
        Triple("the menu", { recommendField.onSelectClick?.invoke(); idle() }, { recommendMenu.isShowing }),
        Triple("the viewer", { photosView.onPhotoClick?.invoke(0); idle() }, { photoViewer != null })
    )

    private fun withPhoto() = shown { onAddPhotos = pick }.also {
        it.photosView.onAdd?.invoke()
        pick("1")
        it.rate(5)
    }

    @Test
    fun `under another screen, on another product, at the sending and in a new form the menu and the viewer close for good`() {
        val leaves = listOf<Pair<String, (PersonalizationNewReviewScreen) -> Unit>>(
            "hidden" to { it.visibility = View.GONE },
            "hidden with its parent" to { (it.parent as View).visibility = View.INVISIBLE },
            "gone" to { (it.parent as ViewGroup).removeView(it) },
            "another product" to { it.nextButton.performClick() },
            "the host took the product" to { it.items = items("b", "c") },
            "sending" to { it.send() },
            "another instance" to { it.attach(screensSdk(mutableListOf())) }
        )
        popups().forEach { (popup, open, isOpen) ->
            leaves.forEach { (how, leave) ->
                val screen = withPhoto()
                val parent = screen.parent as ViewGroup
                screen.open()
                assertTrue("$popup opens", screen.isOpen())
                leave(screen)
                idle()
                assertFalse("$popup, $how", screen.isOpen())
                screen.visibility = View.VISIBLE
                parent.visibility = View.VISIBLE
                if (screen.parent == null) parent.addView(screen)
                if (screen.submitting) answer(Error())
                idle()
                assertFalse("$popup, $how, and back", screen.isOpen())
            }
        }
    }

    // --- The photos ---------------------------------------------------------------------------------

    @Test
    fun `no photos without the host's choice, and none in the form`() {
        val screen = shown()
        assertFalse(screen.photosBlock.isVisibleOnScreen())
        screen.onAddPhotos = pick
        assertTrue(screen.photosBlock.isVisibleOnScreen())
        assertEquals("Product photos" to "Up to 5 photos", screen.photosTitle.text.toString() to screen.photosHint.text.toString())
        screen.photosView.onAdd?.invoke()
        pick("1")
        screen.onAddPhotos = null
        assertFalse(screen.photosBlock.isVisibleOnScreen())
        screen.sendRated()
        assertTrue(sent.single().second.photos.isEmpty())
    }

    @Test
    fun `one choice at a time, extra photos are dropped, the form has them in order`() {
        val screen = shown { onAddPhotos = pick; maxPhotos = 3 }
        assertEquals("Up to 3 photos", screen.photosHint.text.toString())
        screen.photosView.onAdd?.invoke()
        screen.photosView.onAdd?.invoke()
        assertEquals(listOf(3), asked)
        pick("1", "2")
        assertEquals(listOf("1", "2"), screen.photosView.photos)
        screen.photosView.onAdd?.invoke()
        assertEquals(listOf(3, 1), asked)
        pick("3", "4", "5")
        assertEquals(listOf("1", "2", "3"), screen.photosView.photos)
        screen.photosView.onAdd?.invoke()
        assertEquals("full", 2, asked.size)
        screen.sendRated()
        assertEquals(listOf("1", "2", "3"), sent.single().second.photos)
    }

    @Test
    fun `while photos are chosen Send is off without the look of sending, whichever product is shown`() {
        val screen = shown { onAddPhotos = pick }
        screen.rate(5)
        screen.photosView.onAdd?.invoke()
        assertFalse(screen.sendButton.isEnabled)
        assertFalse(screen.sendLoader.isVisibleOnScreen())
        assertTrue("the rest of the form works", screen.commentField.isEnabled && screen.nextButton.isEnabled)
        screen.send()
        assertTrue(sent.isEmpty())
        screen.nextButton.performClick()
        screen.rate(4)
        assertFalse(screen.sendButton.isEnabled)
        pick("1")
        assertTrue(screen.sendButton.isEnabled)
        screen.previousButton.performClick()
        screen.sendButton.performClick()
        assertEquals("a" to listOf("1"), sent.single().let { it.first to it.second.photos })
        answer(Error())
        screen.photosView.onAdd?.invoke()
        picks.last().completeExceptionally(IllegalStateException())
        idle()
        assertTrue("a failed choice lets it go", screen.sendButton.isEnabled)
    }

    @Test
    fun `nothing chosen or a failed choice change nothing, the plus works again`() {
        val screen = shown { onAddPhotos = pick }
        screen.photosView.onAdd?.invoke()
        pick()
        screen.photosView.onAdd?.invoke()
        picks.last().completeExceptionally(SecurityException("content://private"))
        idle()
        assertTrue(screen.photosView.photos.isEmpty())
        screen.photosView.onAdd?.invoke()
        assertEquals(listOf(5, 5, 5), asked)
        assertTrue(ShadowLog.getLogs().none { it.msg.contains("content://private") })
    }

    @Test
    fun `photos chosen while another product is shown go to the one they were chosen for`() {
        val screen = shown { onAddPhotos = pick }
        screen.photosView.onAdd?.invoke()
        screen.nextButton.performClick()
        pick("1")
        assertTrue(screen.photosView.photos.isEmpty())
        screen.previousButton.performClick()
        assertEquals(listOf("1"), screen.photosView.photos)
    }

    @Test
    fun `photos chosen for a product that has gone are dropped, also when it comes back`() {
        val screen = shown { onAddPhotos = pick }
        screen.photosView.onAdd?.invoke()
        screen.items = items("b", "c")
        pick("1")
        assertTrue(screen.photosView.photos.isEmpty())
        screen.items = items("a", "b", "c")
        screen.previousButton.performClick()
        assertEquals("a", screen.current?.id)
        assertTrue(screen.photosView.photos.isEmpty())
    }

    @Test
    fun `the bin removes a photo, the viewer opens at a photo and removes too`() {
        val screen = shown { onAddPhotos = pick }
        screen.photosView.onAdd?.invoke()
        pick("1", "2", "3")
        screen.photosView.onRemove?.invoke(0)
        assertEquals(listOf("2", "3"), screen.photosView.photos)
        screen.photosView.onPhotoClick?.invoke(1)
        val viewer = screen.photoViewer!!
        assertEquals(listOf("2", "3") to 1, viewer.photos to viewer.selectedIndex)
        viewer.onRemove?.invoke(1)
        assertEquals(listOf("2"), viewer.photos)
        assertEquals(listOf("2"), screen.photosView.photos)
        viewer.onRemove?.invoke(0)
        idle()
        assertFalse("nothing left to look at", viewer.isShowing)
        assertNull(screen.photoViewer)
        assertTrue(screen.photosView.photos.isEmpty())
    }

    // --- The screen code ------------------------------------------------------------------------------

    @Test
    fun `the screen code on every showing`() {
        val screen = shown()
        assertEquals(listOf("new_review"), screens)
        showAgain(screen)
        assertEquals(2, screens.size)
        screen.screenName = null
        showAgain(screen)
        assertEquals(2, screens.size)
    }
}
