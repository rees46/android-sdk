package com.personalization.ui.widgets

import android.view.View
import com.personalization.SdkRegistry
import com.personalization.ui.components.px
import com.personalization.ui.widgets.PersonalizationAuthResult.Ok
import com.personalization.ui.widgets.PersonalizationAuthResult.WrongCode
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The code step as in the mock-up (Registration 678:20330, Code fill 679:23558, Code error 678:20547), with the real
 * font metrics: under the title check-rosette 80 at 16, then everything 16 apart — the text in two lines of 28, the
 * cells 56, Wrong code 28 when there is one, Confirm 48 across the screen with its paddings of 16, the resend row 28.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w402dp-h874dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AuthCodeStepLayoutTest {

    private val source = HandSource()

    @Before
    fun setUp() = SdkRegistry.reset()

    @After
    fun tearDown() = SdkRegistry.reset()

    private fun onCode(): PersonalizationLoginScreen {
        val (_, screen) = inWindow { context ->
            PersonalizationLoginScreen(context).apply {
                dispatcher = Dispatchers.Unconfined
                screenName = null
                source = this@AuthCodeStepLayoutTest.source
                formatPhone = { "+7 (912) 345-67-89" }
            }
        }
        screen.phoneField.text = "79123456789"
        screen.getCodeButton.performClick()
        source.answer(Ok)
        return screen
    }

    private class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val height get() = bottom - top
    }

    private fun View.box(): Box {
        val at = IntArray(2).also(::getLocationInWindow)
        return Box(at[0], at[1], at[0] + width, at[1] + height)
    }

    private fun View.dp(value: Int) = context.px(value)

    @Test
    fun `from the title down — the icon, the text, the cells, Confirm and the timer, 16 apart`() {
        val screen = onCode()
        val step = screen.codeStep
        val window = screen.box()
        val title = screen.title.box()
        val icon = step.iconView.box()
        val sent = step.sentView.box()
        val cells = step.codeField.cellsRow.box()
        val confirm = step.confirmButton.box()
        val timer = step.resendInfo.box()

        assertEquals("icon under the title", title.bottom + screen.dp(16), icon.top)
        assertEquals(screen.dp(80), icon.right - icon.left)
        assertEquals(screen.dp(80), icon.height)
        assertEquals("icon in the middle", icon.left - window.left, window.right - icon.right)

        assertEquals("text under the icon", icon.bottom + screen.dp(16), sent.top)
        assertEquals("text across the screen", window.left + screen.dp(16), sent.left)
        assertEquals(window.right - screen.dp(16), sent.right)
        assertEquals("two lines of 28", screen.dp(56), sent.height)

        assertEquals("cells under the text", sent.bottom + screen.dp(16), cells.top)
        assertEquals(screen.dp(56), cells.height)
        assertEquals("cells in the middle", cells.left - window.left, window.right - cells.right)

        assertEquals("Confirm under the cells", cells.bottom + screen.dp(16), confirm.top)
        assertEquals(screen.dp(48), confirm.height)
        assertEquals(window.left + screen.dp(16), confirm.left)
        assertEquals(window.right - screen.dp(16), confirm.right)

        assertEquals("the timer under Confirm", confirm.bottom + screen.dp(16), timer.top)
        assertEquals(screen.dp(28), timer.height)
    }

    @Test
    fun `Wrong code stands 16 under the cells in a line of 28, Confirm 16 under it`() {
        val screen = onCode()
        screen.codeField.editText.setText("000000")
        idle()
        source.answer(WrongCode)
        val step = screen.codeStep
        val cells = step.codeField.cellsRow.box()
        val message = step.codeField.messageView.box()
        val confirm = step.confirmButton.box()
        assertEquals(cells.bottom + screen.dp(16), message.top)
        assertEquals(screen.dp(28), message.height)
        assertEquals(message.bottom + screen.dp(16), confirm.top)
    }

    @Test
    fun `the link after the timer takes its row of 28, in the middle`() {
        val screen = onCode()
        passSeconds(30)
        val window = screen.box()
        val step = screen.codeStep
        val confirm = step.confirmButton.box()
        val link = step.resendLink.box()
        assertEquals(confirm.bottom + screen.dp(16), link.top)
        assertEquals(screen.dp(28), link.height)
        // In the middle, to a pixel of an odd width.
        assertTrue(kotlin.math.abs((link.left - window.left) - (window.right - link.right)) <= 1)
    }
}
