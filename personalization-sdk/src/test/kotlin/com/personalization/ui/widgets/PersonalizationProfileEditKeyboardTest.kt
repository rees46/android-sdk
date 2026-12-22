package com.personalization.ui.widgets

import android.view.View
import android.widget.ScrollView
import com.personalization.SdkRegistry
import com.personalization.ui.components.descendants
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Personal info on a screen as low as one with the keyboard up (402 × 430): what appears under the focused field — its
 * error after Save, Confirm e-mail as a good e-mail is typed — and the first wrong field after Save stand above the
 * pinned Save panel, not under it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w402dp-h430dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PersonalizationProfileEditKeyboardTest {

    @Before
    fun setUp() = SdkRegistry.reset()

    @After
    fun tearDown() = SdkRegistry.reset()

    private fun shown(configure: PersonalizationProfileEditScreen.() -> Unit = {}): PersonalizationProfileEditScreen = inWindow { context ->
        PersonalizationProfileEditScreen(context).apply {
            screenName = null
            dispatcher = Dispatchers.Unconfined
            profile = PersonalizationProfileForm("User", "Name", "+7 (123) 123-45-68", "username@mail.ru")
            save = { CompletableDeferred<PersonalizationProfileSaveResult>().await() }
            configure()
        }
    }.second

    private fun View.top() = IntArray(2).also(::getLocationInWindow)[1]

    private fun View.bottom() = top() + height

    /**
     * The scroll has moved and stopped. Robolectric draws no frames, so the smooth scroll's steps are taken here, as
     * the frames would take them.
     */
    private fun PersonalizationProfileEditScreen.settle() {
        idle()
        val scroll = descendants<ScrollView>().single()
        repeat(FRAMES) {
            passMillis(16)
            scroll.computeScroll()
        }
        idle()
    }

    /** The e-mail in focus, the scroll where it brings the field: its bottom at the panel's top. */
    private fun PersonalizationProfileEditScreen.focusEmail() {
        emailField.editText.requestFocus()
        settle()
        assertTrue("the e-mail above the panel", emailField.box.bottom() <= panel.top())
    }

    @Test
    fun `a bad e-mail and Save — its error stands above the panel`() {
        val screen = shown()
        screen.focusEmail()
        screen.emailField.text = "username"
        screen.saveButton.performClick()
        screen.settle()
        assertTrue(screen.emailField.danger)
        val message = screen.emailField.message
        assertTrue("the error under the e-mail", message != null)
        assertTrue(
            "the error's bottom ${screen.emailField.bottom()} is above the panel's top ${screen.panel.top()}",
            screen.emailField.bottom() <= screen.panel.top()
        )
        assertTrue("the e-mail's frame is on screen", screen.emailField.box.top() >= screen.top())
    }

    @Test
    fun `Confirm e-mail that appears as a good e-mail is typed stands above the panel`() {
        val screen = shown { onConfirmEmail = {} }
        screen.emailField.text = "username@mail"
        screen.focusEmail()
        assertTrue(screen.confirmEmailButton.visibility != View.VISIBLE)
        screen.emailField.text = "username@mail.ru"
        screen.settle()
        assertTrue(screen.confirmEmailButton.isVisibleOnScreen())
        assertTrue(
            "Confirm e-mail's bottom ${screen.confirmEmailButton.bottom()} is above the panel's top ${screen.panel.top()}",
            screen.confirmEmailButton.bottom() <= screen.panel.top()
        )
    }

    @Test
    fun `Save with an empty first name from the e-mail — the focus and the scroll go to the first name`() {
        val screen = shown()
        screen.focusEmail()
        screen.firstNameField.text = ""
        screen.saveButton.performClick()
        screen.settle()
        assertTrue(screen.firstNameField.editText.hasFocus())
        assertTrue("the first name's frame is on screen", screen.firstNameField.box.top() >= screen.top())
        assertTrue("its error is above the panel", screen.firstNameField.bottom() <= screen.panel.top())
    }

    @Test
    fun `Save again after scrolling away from the focused wrong field — the scroll goes back to it`() {
        val screen = shown()
        screen.firstNameField.text = ""
        screen.saveButton.performClick()
        screen.settle()
        assertTrue(screen.firstNameField.editText.hasFocus())
        val scroll = screen.descendants<ScrollView>().single()
        scroll.scrollTo(0, scroll.getChildAt(0).height)
        screen.settle()
        assertTrue("scrolled away", screen.firstNameField.box.top() < screen.top())

        screen.saveButton.performClick()
        screen.settle()
        assertTrue("the first name's frame is on screen", screen.firstNameField.box.top() >= screen.top())
        assertTrue("its error is above the panel", screen.firstNameField.bottom() <= screen.panel.top())
    }

    @Test
    fun `an error already shown is revealed in full when Next brings the focus to its field`() {
        val screen = shown()
        screen.emailField.text = "username"
        screen.firstNameField.editText.requestFocus()
        screen.saveButton.performClick()
        screen.settle()
        assertTrue(screen.emailField.danger)
        screen.phoneField.editText.requestFocus()
        screen.settle()
        screen.phoneField.editText.onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_NEXT)
        screen.settle()
        assertTrue(screen.emailField.editText.hasFocus())
        assertTrue("the e-mail's frame is on screen", screen.emailField.box.top() >= screen.top())
        assertTrue(
            "its error's bottom ${screen.emailField.bottom()} is above the panel's top ${screen.panel.top()}",
            screen.emailField.bottom() <= screen.panel.top()
        )
    }

    private companion object {
        const val FRAMES = 60
    }
}
