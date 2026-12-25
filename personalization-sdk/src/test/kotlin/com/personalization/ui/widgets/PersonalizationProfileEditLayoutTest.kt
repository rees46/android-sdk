package com.personalization.ui.widgets

import android.view.View
import com.personalization.SdkRegistry
import com.personalization.ui.components.px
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
 * The profile edit as in the mock-up (Profile edit 670:19919), with the real font metrics: the title 40, the avatar 80
 * in the middle 16 under it, then 16 apart the fields with their labels, 68 each, and Confirm e-mail 40 across the
 * screen; at the bottom the panel 80 with Save 48 in its paddings of 16.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w402dp-h874dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PersonalizationProfileEditLayoutTest {

    @Before
    fun setUp() = SdkRegistry.reset()

    @After
    fun tearDown() = SdkRegistry.reset()

    private fun shown(): PersonalizationProfileEditScreen = inWindow { context ->
        PersonalizationProfileEditScreen(context).apply {
            screenName = null
            profile = PersonalizationProfileForm("User", "Name", "+7 (123) 123-45-68", "username@mail.ru")
            phoneVerified = true
            onBack = {}
            onConfirmEmail = {}
            save = { PersonalizationProfileSaveResult.Ok }
        }
    }.second

    private class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val height get() = bottom - top
        val width get() = right - left
    }

    private fun View.box(): Box {
        val at = IntArray(2).also(::getLocationInWindow)
        return Box(at[0], at[1], at[0] + width, at[1] + height)
    }

    private fun View.dp(value: Int) = context.px(value)

    @Test
    fun `from the title down — the avatar, the four fields and Confirm e-mail, 16 apart`() {
        val screen = shown()
        val window = screen.box()
        val title = screen.title.box()
        val avatar = screen.avatar.box()
        assertEquals(window.top, title.top)
        assertEquals(screen.dp(40), title.height)
        assertEquals("the avatar under the title", title.bottom + screen.dp(16), avatar.top)
        assertEquals(screen.dp(80), avatar.width)
        assertEquals(screen.dp(80), avatar.height)
        assertTrue("the avatar in the middle", kotlin.math.abs((avatar.left - window.left) - (window.right - avatar.right)) <= 1)

        var above = avatar
        listOf(screen.firstNameField, screen.lastNameField, screen.phoneField, screen.emailField).forEach { view ->
            val field = view.box()
            val name = view.label.toString()
            assertEquals("$name 16 under the one above", above.bottom + screen.dp(16), field.top)
            assertEquals("$name with its label is 68", screen.dp(68), field.height)
            assertEquals(window.left + screen.dp(16), field.left)
            assertEquals(window.right - screen.dp(16), field.right)
            above = field
        }

        val confirm = screen.confirmEmailButton.box()
        assertEquals("Confirm e-mail under the e-mail", above.bottom + screen.dp(16), confirm.top)
        assertEquals(screen.dp(40), confirm.height)
        assertEquals(window.left + screen.dp(16), confirm.left)
        assertEquals(window.right - screen.dp(16), confirm.right)
    }

    @Test
    fun `the panel 80 at the bottom, Save 48 in its paddings of 16`() {
        val screen = shown()
        val window = screen.box()
        val panel = screen.panel.box()
        val save = screen.saveButton.box()
        assertEquals(window.bottom, panel.bottom)
        assertEquals(screen.dp(80), panel.height)
        assertEquals(screen.dp(48), save.height)
        assertEquals(panel.top + screen.dp(16), save.top)
        assertEquals(window.left + screen.dp(16), save.left)
        assertEquals(window.right - screen.dp(16), save.right)
    }

    @Test
    fun `the phone's check stands at the end of its frame, 24 in the middle of its height`() {
        val screen = shown()
        val frame = screen.phoneField.box.box()
        val check = screen.phoneField.statusIcon.box()
        assertEquals(screen.dp(40), frame.height)
        assertEquals(screen.dp(24), check.width)
        assertEquals("12 from the frame's end", frame.right - screen.dp(12), check.right)
        assertEquals(frame.top + screen.dp(8), check.top)
        // The text gives way to it: it ends 8 before the check.
        val text = screen.phoneField.editText.box()
        assertEquals(check.left - screen.dp(8), text.right)
    }
}
