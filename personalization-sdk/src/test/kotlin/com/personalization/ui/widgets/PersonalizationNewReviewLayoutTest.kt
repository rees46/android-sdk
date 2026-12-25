package com.personalization.ui.widgets

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.InputMethodManager
import com.personalization.SdkRegistry
import com.personalization.ui.components.PersonalizationInputField
import com.personalization.ui.components.PersonalizationReviewPhotos
import com.personalization.ui.components.assertText
import com.personalization.ui.components.descendants
import com.personalization.ui.components.px
import com.personalization.ui.components.touch
import com.personalization.R
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The new review as in the mock-ups (727:9727, 730:12754), from the top of the title, with the real font metrics; and
 * the same on a screen as low as one with the keyboard up: the field in focus and "Send review" within reach.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w402dp-h874dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PersonalizationNewReviewLayoutTest {

    @Before
    fun setUp() = SdkRegistry.reset()

    @After
    fun tearDown() = SdkRegistry.reset()

    private var submit = CompletableDeferred<PersonalizationReviewSubmitResult>()

    private fun shown(configure: PersonalizationNewReviewScreen.() -> Unit = {}): PersonalizationNewReviewScreen = inWindow { context ->
        PersonalizationNewReviewScreen(context).apply {
            screenName = null
            dispatcher = Dispatchers.Unconfined
            imageLoader = { _, _ -> }
            items = List(3) { PersonalizationReviewItem("$it", "Product", "Brand") }
            submit = { _, _ -> this@PersonalizationNewReviewLayoutTest.submit.await() }
            onAddPhotos = { listOf("1") }
            configure()
        }
    }.second

    private fun View.at(screen: PersonalizationNewReviewScreen): IntArray {
        val own = IntArray(2).also(::getLocationInWindow)
        val base = IntArray(2).also(screen.title::getLocationInWindow)
        return intArrayOf(own[0] - base[0], own[1] - base[1])
    }

    private fun PersonalizationNewReviewScreen.assertBox(name: String, view: View, y: Int, height: Int, x: Int = 0, width: Int? = 370) {
        val (left, top) = view.at(this)
        fun px(dp: Int) = context.px(dp)
        assertEquals("$name: top", px(y), top)
        assertEquals("$name: height", px(height), view.height)
        assertEquals("$name: left", px(x), left)
        if (width != null) assertEquals("$name: width", px(width), view.width)
    }

    @Test
    fun `the geometry of the mock-up — the first product`() {
        val screen = shown()
        // The mock-up's y less 110, where its title is.
        screen.assertBox("the title", screen.title, 0, 40)
        screen.assertBox("the product", screen.product, 56, 120)
        screen.assertBox("the stars", screen.stars, 192, 24, width = null)
        screen.assertBox("the select", screen.recommendField.box, 232, 40)
        screen.assertBox("Advantages", screen.advantagesField, 288, 104)
        screen.assertBox("Advantages' frame", screen.advantagesField.box, 288 + 28, 76)
        screen.assertBox("Disadvantages", screen.disadvantagesField, 408, 104)
        screen.assertBox("Comment", screen.commentField, 528, 104)
        screen.assertBox("Product photos", screen.photosTitle, 648, 20)
        screen.assertBox("the hint", screen.photosHint, 672, 20)
        screen.assertBox("the tiles", screen.photosView, 700, 60)
        screen.assertBox("Send review", screen.sendButton, 792, 40)
        screen.assertBox("Next, across the screen", screen.nextButton, 848, 40)
        screen.photosTitle.assertText(16, 20, R.color.personalization_text_secondary)
        screen.photosHint.assertText(14, 20, R.color.personalization_text_hint)
        assertEquals("16 below", screen.context.px(888 + 16), screen.scroll.getChildAt(0).height)
    }

    @Test
    fun `Previous and Next — halves 12 apart, Previous alone across the screen on the last`() {
        val screen = shown { startItemId = "1" }
        screen.assertBox("Previous", screen.previousButton, 848, 40, width = 179)
        screen.assertBox("Next", screen.nextButton, 848, 40, x = 191, width = 179)
        screen.nextButton.performClick()
        idle()
        screen.assertBox("Previous", screen.previousButton, 848, 40)
    }

    @Test
    fun `without photos Send review is 32 under Comment`() {
        val screen = shown { onAddPhotos = null }
        assertTrue(screen.descendants<PersonalizationReviewPhotos>().none { it.isVisibleOnScreen() })
        screen.assertBox("Send review", screen.sendButton, 528 + 104 + 32, 40)
    }

    private fun PersonalizationNewReviewScreen.settle() {
        idle()
        repeat(60) {
            passMillis(16)
            scroll.computeScroll()
        }
        idle()
    }

    private fun PersonalizationNewReviewScreen.assertSeen(name: String, view: View) {
        val window = IntArray(2).also(::getLocationInWindow)[1]
        val top = IntArray(2).also(view::getLocationInWindow)[1]
        assertTrue("$name: top $top from $window", top >= window)
        assertTrue("$name: bottom ${top + view.height} within ${window + height}", top + view.height <= window + height)
    }

    @Test
    @Config(qualifiers = "w402dp-h430dp")
    fun `with the keyboard up — the field in focus is seen, by the last one Send review too`() {
        val screen = shown { onAddPhotos = null }
        listOf<Pair<String, PersonalizationInputField>>(
            "Advantages" to screen.advantagesField,
            "Disadvantages" to screen.disadvantagesField,
            "Comment" to screen.commentField
        ).forEach { (name, field) ->
            field.editText.requestFocus()
            screen.settle()
            screen.assertSeen(name, field.box)
        }
        screen.assertSeen("Send review", screen.sendButton)
    }

    @Test
    @Config(qualifiers = "w402dp-h430dp")
    fun `sent or moved on — the form is at its top again, a drag or a tap past the fields takes the focus away`() {
        val screen = shown()
        screen.stars.onChange?.invoke(5)
        screen.commentField.editText.requestFocus()
        screen.settle()
        assertTrue(screen.scroll.scrollY > 0)
        val keyboard = shadowOf(screen.context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
        fun type() {
            showKeyboard(screen.commentField.editText)
            screen.settle()
            assertTrue(keyboard.isSoftInputVisible)
        }
        type()
        screen.scroll.onDrag()
        assertFalse("a drag", screen.commentField.editText.hasFocus() || keyboard.isSoftInputVisible)
        type()
        // A real tap, on the label over the field: the first one on a focusable view only takes the focus.
        val label = IntArray(2).also(screen.commentField::getLocationInWindow)[1] - IntArray(2).also(screen::getLocationInWindow)[1]
        listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEach { screen.touch(it, screen.width / 2f, label + 4f) }
        screen.settle()
        assertNull("a tap", screen.formView.findFocus())
        assertFalse("a tap: the keyboard", keyboard.isSoftInputVisible)
        screen.scroll.scrollTo(0, 10_000)
        screen.sendButton.performClick()
        submit.complete(PersonalizationReviewSubmitResult.Ok)
        screen.settle()
        assertEquals("1", screen.current?.id)
        assertEquals(0, screen.scroll.scrollY)
        screen.scroll.scrollTo(0, 10_000)
        screen.nextButton.performClick()
        screen.settle()
        assertEquals(0, screen.scroll.scrollY)
    }
}
