package com.personalization.ui.widgets

import android.content.Context
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import com.personalization.R
import com.personalization.SDK
import com.personalization.SdkRegistry
import com.personalization.ui.components.PersonalizationAvatar
import com.personalization.ui.components.PersonalizationButton
import com.personalization.ui.components.PersonalizationInputField
import com.personalization.ui.components.px
import com.personalization.ui.components.tint
import com.personalization.ui.components.token
import com.personalization.ui.widgets.PersonalizationProfileSaveResult.Error
import com.personalization.ui.widgets.PersonalizationProfileSaveResult.Ok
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
import org.robolectric.shadows.ShadowLog

/**
 * The profile edit on a save answered by hand: Save on only with a change, the checks of a confirmed phone and e-mail
 * while they are as they were, Confirm e-mail, the errors under the fields, ok and error with their toasts, a late
 * answer, the host's new data, the keyboard and the screen code for popups v3.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PersonalizationProfileEditScreenTest {

    /** A save whose every answer the test gives by hand; it keeps the forms it got, in order. */
    private class HandSave {
        val forms = mutableListOf<PersonalizationProfileForm>()
        private val answers = mutableListOf<CompletableDeferred<PersonalizationProfileSaveResult>>()

        val handler: suspend (PersonalizationProfileForm) -> PersonalizationProfileSaveResult = { form ->
            forms += form
            CompletableDeferred<PersonalizationProfileSaveResult>().also { answers += it }.await()
        }

        fun answer(result: PersonalizationProfileSaveResult) {
            answers.last().complete(result)
            idle()
        }

        fun fail(error: Exception) {
            answers.last().completeExceptionally(error)
            idle()
        }
    }

    private lateinit var sdk: SDK
    private val screens = mutableListOf<String>()
    private val saves = HandSave()
    private val saved = mutableListOf<PersonalizationProfileForm>()
    private val confirmed = mutableListOf<String>()
    private lateinit var activity: ComponentActivity

    @Before
    fun setUp() {
        SdkRegistry.reset()
        sdk = screensSdk(screens)
    }

    @After
    fun tearDown() = SdkRegistry.reset()

    private fun shown(
        profile: PersonalizationProfileForm? = MOCK_UP,
        configure: PersonalizationProfileEditScreen.() -> Unit = {}
    ): PersonalizationProfileEditScreen {
        val (activity, screen) = inWindow { context ->
            PersonalizationProfileEditScreen(context).apply {
                dispatcher = Dispatchers.Unconfined
                this.profile = profile
                save = saves.handler
                onSaved = { saved += it }
                configure()
                attach(sdk)
            }
        }
        this.activity = activity
        return screen
    }

    private val PersonalizationProfileEditScreen.phoneCheck: View get() = phoneField.statusIcon
    private val PersonalizationProfileEditScreen.emailCheck: View get() = emailField.statusIcon

    // --- The form -------------------------------------------------------------------------------------

    @Test
    fun `the mock-up — Personal info, the avatar UN, First name, Last name, Phone, E-mail and Save`() {
        val screen = shown()
        assertEquals("Personal info", screen.title.text.toString())
        assertEquals(
            listOf("First name", "Last name", "Phone", "E-mail"),
            listOf(screen.firstNameField, screen.lastNameField, screen.phoneField, screen.emailField).map { it.label.toString() }
        )
        assertEquals(
            listOf("User", "Name", "+7 (123) 123-45-68", "username@mail.ru"),
            listOf(screen.firstNameField, screen.lastNameField, screen.phoneField, screen.emailField).map { it.text.toString() }
        )
        assertEquals(PersonalizationAvatar.Size.LG, screen.avatar.size)
        assertEquals("UN", screen.avatar.initials.toString())
        listOf(screen.firstNameField, screen.lastNameField, screen.phoneField, screen.emailField).forEach {
            assertEquals(PersonalizationInputField.Size.MD, it.size)
            assertEquals(PersonalizationInputField.Type.INPUT, it.type)
        }
        assertEquals("Save", screen.saveButton.text.toString())
        assertEquals(PersonalizationButton.Size.LG, screen.saveButton.size)
        assertEquals(PersonalizationButton.ButtonView.PRIMARY, screen.saveButton.buttonView)
        assertEquals(PersonalizationButton.Size.MD, screen.confirmEmailButton.size)
        assertEquals(PersonalizationButton.ButtonView.SECONDARY, screen.confirmEmailButton.buttonView)
        assertEquals("Confirm e-mail", screen.confirmEmailButton.text.toString())
    }

    @Test
    fun `the keyboards and the autofill are the registration's — a name without autocorrection, a phone, an e-mail`() {
        val screen = shown()
        val name = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PERSON_NAME or InputType.TYPE_TEXT_FLAG_CAP_WORDS or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        assertEquals(name, screen.firstNameField.editText.inputType)
        assertEquals(name, screen.lastNameField.editText.inputType)
        assertEquals(InputType.TYPE_CLASS_PHONE, screen.phoneField.editText.inputType)
        assertEquals(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, screen.emailField.editText.inputType)
        assertEquals(listOf("personGivenName"), screen.firstNameField.editText.autofillHints?.toList())
        assertEquals(listOf("personFamilyName"), screen.lastNameField.editText.autofillHints?.toList())
        assertEquals(listOf(View.AUTOFILL_HINT_PHONE), screen.phoneField.editText.autofillHints?.toList())
        assertEquals(listOf(View.AUTOFILL_HINT_EMAIL_ADDRESS), screen.emailField.editText.autofillHints?.toList())
    }

    @Test
    fun `the avatar's initials follow the first and the last name as they are typed`() {
        val screen = shown()
        screen.firstNameField.text = "anna"
        assertEquals("AN", screen.avatar.initials.toString())
        screen.lastNameField.text = ""
        assertEquals("A", screen.avatar.initials.toString())
        screen.lastNameField.text = "lee"
        assertEquals("AL", screen.avatar.initials.toString())
    }

    @Test
    fun `Save is on only when something is changed, and off again when it is as it was`() {
        val screen = shown()
        assertFalse(screen.saveButton.isEnabled)
        screen.saveButton.performClick()
        screen.saveChanges()
        assertTrue(saves.forms.isEmpty())

        screen.lastNameField.text = "Lee"
        assertTrue(screen.saveButton.isEnabled)
        screen.lastNameField.text = "Name"
        assertFalse(screen.saveButton.isEnabled)
        // Spaces at the edges are no change.
        screen.lastNameField.text = " Name "
        assertFalse(screen.saveButton.isEnabled)

        listOf(screen.firstNameField, screen.phoneField, screen.emailField).forEach { field ->
            val was = field.text.toString()
            field.text = "$was 1"
            assertTrue(field.label.toString(), screen.saveButton.isEnabled)
            field.text = was
            assertFalse(field.label.toString(), screen.saveButton.isEnabled)
        }
    }

    @Test
    fun `without save Save is off, whatever is changed`() {
        val screen = shown { save = null }
        screen.firstNameField.text = "Anna"
        assertFalse(screen.saveButton.isEnabled)
        screen.saveChanges()
        assertFalse(screen.saving)
    }

    // --- The checks and Confirm e-mail -----------------------------------------------------------------

    @Test
    fun `a confirmed phone has the check while it is as it was — changed, none, back as it was, again`() {
        val screen = shown { phoneVerified = true }
        assertTrue(screen.phoneCheck.isVisibleOnScreen())
        screen.phoneField.text = "+7 (123) 123-45-69"
        assertFalse(screen.phoneCheck.isVisibleOnScreen())
        screen.phoneField.text = "+7 (123) 123-45-68"
        assertTrue(screen.phoneCheck.isVisibleOnScreen())
        screen.phoneVerified = false
        assertFalse(screen.phoneCheck.isVisibleOnScreen())
    }

    @Test
    fun `the check is check-rosette-fill in Semantic Success, 24 at the field's end, for a screen reader Verified`() {
        val screen = shown { phoneVerified = true }
        val check = screen.phoneField.statusIcon
        assertEquals(screen.context.token(R.color.personalization_semantic_success), check.tint)
        assertEquals(screen.context.px(24), check.layoutParams.width)
        assertEquals(screen.context.px(24), check.layoutParams.height)
        assertEquals(R.drawable.personalization_ic_check_rosette_fill, shadowOf(check.drawable).createdFromResId)
        val box = check.parent as ViewGroup
        assertEquals("the last in the field's frame", box.childCount - 1, box.indexOfChild(check))
        assertEquals("Verified", check.contentDescription.toString())
    }

    @Test
    fun `an unconfirmed or empty phone has no check`() {
        assertFalse(shown().phoneCheck.isVisibleOnScreen())
        assertFalse(shown(MOCK_UP.copy(phone = "")) { phoneVerified = true }.phoneCheck.isVisibleOnScreen())
    }

    @Test
    fun `a confirmed e-mail has the check and no Confirm e-mail while it is as it was`() {
        val screen = shown {
            emailVerified = true
            onConfirmEmail = { confirmed += it }
        }
        assertTrue(screen.emailCheck.isVisibleOnScreen())
        assertFalse(screen.confirmEmailButton.isVisibleOnScreen())

        screen.emailField.text = "anna@mail.ru"
        assertFalse(screen.emailCheck.isVisibleOnScreen())
        assertTrue(screen.confirmEmailButton.isVisibleOnScreen())

        screen.emailField.text = "username@mail.ru"
        assertTrue(screen.emailCheck.isVisibleOnScreen())
        assertFalse(screen.confirmEmailButton.isVisibleOnScreen())
    }

    @Test
    fun `Confirm e-mail — only with the host's handler, an e-mail that looks right and not confirmed`() {
        val screen = shown { onConfirmEmail = { confirmed += it } }
        assertTrue(screen.confirmEmailButton.isVisibleOnScreen())
        assertFalse(screen.emailCheck.isVisibleOnScreen())
        screen.confirmEmailButton.performClick()
        assertEquals(listOf("username@mail.ru"), confirmed)

        screen.emailField.text = " anna@mail.ru "
        screen.confirmEmailButton.performClick()
        assertEquals(listOf("username@mail.ru", "anna@mail.ru"), confirmed)

        screen.emailField.text = ""
        assertFalse(screen.confirmEmailButton.isVisibleOnScreen())
        screen.emailField.text = "anna@mail"
        assertFalse(screen.confirmEmailButton.isVisibleOnScreen())
        screen.confirmEmail()
        assertEquals(2, confirmed.size)

        screen.emailField.text = "anna@mail.ru"
        screen.onConfirmEmail = null
        assertFalse(screen.confirmEmailButton.isVisibleOnScreen())
    }

    @Test
    fun `without the host's handler there is no Confirm e-mail`() {
        val screen = shown()
        assertFalse(screen.confirmEmailButton.isVisibleOnScreen())
    }

    // --- Errors ---------------------------------------------------------------------------------------

    @Test
    fun `the errors stand under their fields, nothing goes, the first wrong field gets the focus, an edit clears its own`() {
        val screen = shown { validatePhone = { raw -> if (raw.count(Char::isDigit) == 11) null else "Enter a valid phone number" } }
        screen.firstNameField.text = " "
        screen.phoneField.text = "12345"
        screen.emailField.text = "anna@mail"
        screen.saveButton.performClick()
        assertTrue(saves.forms.isEmpty())
        assertFalse(screen.saving)
        assertTrue(screen.firstNameField.danger)
        assertEquals("Enter your name", screen.firstNameField.message.toString())
        assertTrue(screen.phoneField.danger)
        assertEquals("Enter a valid phone number", screen.phoneField.message.toString())
        assertTrue(screen.emailField.danger)
        assertEquals("Enter a valid e-mail", screen.emailField.message.toString())
        assertTrue(screen.firstNameField.editText.hasFocus())

        screen.firstNameField.text = "Anna"
        assertFalse(screen.firstNameField.danger)
        assertNull(screen.firstNameField.message)
        assertTrue(screen.phoneField.danger)
        assertTrue(screen.emailField.danger)
    }

    @Test
    fun `an empty phone and an empty e-mail are fine — the host's check of the phone never sees an empty one`() {
        val checked = mutableListOf<String>()
        val screen = shown { validatePhone = { raw -> checked += raw; "Enter your phone number".takeIf { raw.isBlank() } } }
        screen.phoneField.text = ""
        screen.emailField.text = ""
        screen.lastNameField.text = ""
        screen.saveButton.performClick()
        assertTrue(checked.isEmpty())
        assertEquals(listOf(PersonalizationProfileForm("User", "", "", "")), saves.forms)
    }

    @Test
    fun `the host's texts of the errors`() {
        val screen = shown {
            emptyFirstNameText = "Введите имя"
            invalidEmailText = "Неверный e-mail"
        }
        screen.firstNameField.text = ""
        screen.emailField.text = "x"
        screen.saveButton.performClick()
        assertEquals("Введите имя", screen.firstNameField.message.toString())
        assertEquals("Неверный e-mail", screen.emailField.message.toString())
    }

    // --- Saving ---------------------------------------------------------------------------------------

    @Test
    fun `Save hands over what is typed without the spaces, the phone the host's own while it is not changed`() {
        val screen = shown(MOCK_UP.copy(phone = "71231234568")) {
            formatPhone = { raw -> "+7 (${raw.substring(1, 4)}) ${raw.substring(4, 7)}-${raw.substring(7, 9)}-${raw.substring(9)}" }
        }
        assertEquals("+7 (123) 123-45-68", screen.phoneField.text.toString())
        screen.firstNameField.text = "  Anna "
        screen.saveButton.performClick()
        assertEquals(listOf(PersonalizationProfileForm("Anna", "Name", "71231234568", "username@mail.ru")), saves.forms)

        saves.answer(Ok)
        screen.phoneField.text = " 8 912 345 67 89 "
        screen.saveButton.performClick()
        assertEquals(PersonalizationProfileForm("Anna", "Name", "8 912 345 67 89", "username@mail.ru"), saves.forms.last())
    }

    @Test
    fun `while saving — the loader, the fields and Confirm e-mail off, a second tap saves nothing`() {
        val screen = shown { onConfirmEmail = { confirmed += it } }
        screen.firstNameField.text = "Anna"
        screen.saveButton.performClick()
        assertTrue(screen.saving)
        assertTrue(screen.saveLoader.isVisibleOnScreen())
        assertFalse(screen.saveButton.isEnabled)
        listOf(screen.firstNameField, screen.lastNameField, screen.phoneField, screen.emailField).forEach { assertFalse(it.isEnabled) }
        assertFalse(screen.confirmEmailButton.isEnabled)
        screen.confirmEmail()
        assertTrue(confirmed.isEmpty())

        screen.saveButton.performClick()
        screen.saveChanges()
        assertEquals(1, saves.forms.size)

        saves.answer(Ok)
        assertFalse(screen.saving)
        assertFalse(screen.saveLoader.isVisibleOnScreen())
        listOf(screen.firstNameField, screen.lastNameField, screen.phoneField, screen.emailField).forEach { assertTrue(it.isEnabled) }
        assertTrue(screen.confirmEmailButton.isEnabled)
    }

    @Test
    fun `while saving the fields take no edits — neither typed nor committed by the keyboard after the tap`() {
        val screen = shown()
        screen.lastNameField.editText.requestFocus()
        val keyboard = checkNotNull(screen.lastNameField.editText.onCreateInputConnection(EditorInfo()))
        screen.firstNameField.text = "Anna"
        screen.saveButton.performClick()
        assertTrue(screen.saving)

        // The keyboard commits its autocorrection as the focus leaves, the host's code types.
        keyboard.commitText("s", 1)
        screen.firstNameField.editText.append("x")
        assertEquals("Name", screen.lastNameField.text.toString())
        assertEquals("Anna", screen.firstNameField.text.toString())

        saves.answer(Error())
        assertEquals("Name", screen.lastNameField.text.toString())
        assertEquals("Anna", screen.firstNameField.text.toString())
        // After the answer the fields take edits again, the host's new data come in while saving too.
        screen.lastNameField.editText.append("s")
        assertEquals("Names", screen.lastNameField.text.toString())
        screen.saveButton.performClick()
        screen.profile = PersonalizationProfileForm("Oleg", "Petrov", "", "")
        assertEquals("Oleg", screen.firstNameField.text.toString())
        assertEquals("Petrov", screen.lastNameField.text.toString())
    }

    @Test
    fun `validatePhone gets the phone that goes to save — the host's own while it is not changed, not formatPhone's text`() {
        val checked = mutableListOf<String>()
        val screen = shown(MOCK_UP.copy(phone = "79123456789")) {
            formatPhone = { "+7 912 ***-**-89" }
            validatePhone = { raw -> checked += raw; "Enter a valid phone number".takeUnless { raw.count(Char::isDigit) == 11 } }
        }
        assertEquals("+7 912 ***-**-89", screen.phoneField.text.toString())
        screen.firstNameField.text = "Anna"
        screen.saveButton.performClick()
        assertFalse(screen.phoneField.danger)
        assertEquals(listOf("79123456789"), checked)
        assertEquals(PersonalizationProfileForm("Anna", "Name", "79123456789", "username@mail.ru"), saves.forms.single())
    }

    @Test
    fun `a formatPhone whose answer changes — the untouched phone is not changed, goes as the host gave it, edits stay`() {
        var calls = 0
        val screen = shown(MOCK_UP.copy(phone = "71231234568")) { formatPhone = { raw -> "$raw (${++calls})" } }
        val phone = screen.phoneField.text.toString()
        screen.firstNameField.text = "Anna"
        assertEquals(phone, screen.phoneField.text.toString())
        // Given again, it shows the untouched phone its new way and keeps the first name.
        screen.formatPhone = { raw -> "$raw [${++calls}]" }
        assertEquals("Anna", screen.firstNameField.text.toString())
        screen.lastNameField.text = "Lee"
        screen.lastNameField.text = "Name"
        screen.saveButton.performClick()
        assertEquals(PersonalizationProfileForm("Anna", "Name", "71231234568", "username@mail.ru"), saves.forms.single())
        saves.answer(Ok)
        assertFalse("nothing changed after the save", screen.saveButton.isEnabled)
    }

    @Test
    fun `a tap on the check focuses its field and opens the keyboard, not while saving`() {
        val screen = shown { phoneVerified = true; emailVerified = true }
        val keyboard = shadowOf(screen.context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
        screen.phoneCheck.performClick()
        idle()
        assertTrue(screen.phoneField.editText.hasFocus())
        assertTrue(keyboard.isSoftInputVisible)
        screen.emailCheck.performClick()
        idle()
        assertTrue(screen.emailField.editText.hasFocus())

        screen.firstNameField.text = "Anna"
        screen.firstNameField.editText.requestFocus()
        screen.saveButton.performClick()
        screen.phoneCheck.performClick()
        idle()
        assertFalse(screen.phoneField.editText.hasFocus())
    }

    @Test
    fun `a formatPhone that changes during a save leaves the untouched phone untouched after ok`() {
        val screen = shown(MOCK_UP.copy(phone = "71231234568")) {
            phoneVerified = true
            formatPhone = { raw -> "+$raw" }
        }
        screen.firstNameField.text = "Anna"
        screen.saveButton.performClick()
        screen.formatPhone = { raw -> "+7 $raw" }
        saves.answer(Ok)
        assertEquals("+7 71231234568", screen.phoneField.text.toString())
        assertFalse("nothing changed", screen.saveButton.isEnabled)
        assertTrue("the check in place", screen.phoneCheck.isVisibleOnScreen())
        screen.lastNameField.text = "Lee"
        screen.saveButton.performClick()
        assertEquals("71231234568", saves.forms.last().phone)
    }

    @Test
    fun `a mark the host sets during the save wins over ok — the new phone and e-mail stay confirmed, the same value counts`() {
        val screen = shown { phoneVerified = true; emailVerified = false }
        screen.phoneField.text = "+7 (912) 345-67-89"
        screen.emailField.text = "anna@mail.ru"
        screen.saveButton.performClick()
        // The host confirmed the new number, and set the e-mail's mark again with the value it had.
        screen.phoneVerified = true
        screen.emailVerified = false
        saves.answer(Ok)
        assertTrue(screen.phoneVerified)
        assertTrue(screen.phoneCheck.isVisibleOnScreen())
        assertFalse(screen.emailVerified)
        assertEquals(PersonalizationProfileForm("User", "Name", "+7 (912) 345-67-89", "anna@mail.ru"), screen.profile)
        assertFalse(screen.saveButton.isEnabled)

        screen.emailField.text = "lee@mail.ru"
        screen.saveButton.performClick()
        screen.emailVerified = true
        saves.answer(Ok)
        assertTrue(screen.emailVerified)
        assertTrue(screen.emailCheck.isVisibleOnScreen())

        // Without a mark of the host during the save the changed value is not confirmed, as before.
        screen.phoneField.text = "+7 (912) 000-00-00"
        screen.saveButton.performClick()
        saves.answer(Ok)
        assertFalse(screen.phoneVerified)
    }

    @Test
    fun `a mark changed while the last name is edited keeps the edit, Save on and a shown error`() {
        val screen = shown { phoneVerified = true }
        screen.lastNameField.text = "Lee"
        screen.emailField.text = "anna@mail"
        screen.saveButton.performClick()
        assertTrue(screen.emailField.danger)
        screen.emailVerified = true
        screen.phoneVerified = false
        assertEquals("Lee", screen.lastNameField.text.toString())
        assertEquals("anna@mail", screen.emailField.text.toString())
        assertTrue(screen.emailField.danger)
        assertEquals("Enter a valid e-mail", screen.emailField.message.toString())
        assertTrue(screen.saveButton.isEnabled)
        assertEquals(MOCK_UP, screen.profile)
        assertFalse(screen.phoneCheck.isVisibleOnScreen())
    }

    @Test
    fun `the answer calls the host's onSaved of the moment, not the one of the tap`() {
        val late = mutableListOf<PersonalizationProfileForm>()
        val screen = shown()
        screen.firstNameField.text = "Anna"
        screen.saveButton.performClick()
        screen.onSaved = { late += it }
        saves.answer(Ok)
        assertTrue(saved.isEmpty())
        assertEquals(listOf("Anna"), late.map { it.firstName })
    }

    @Test
    fun `an error's message and an exception's go to the toast but not to the log — only the kind does`() {
        ShadowLog.clear()
        val screen = shown()
        screen.firstNameField.text = "Anna"
        screen.saveButton.performClick()
        saves.answer(Error("No such phone +79123456789"))
        assertEquals(listOf("No such phone +79123456789"), toasts(screen))
        screen.saveButton.performClick()
        saves.fail(IllegalStateException("POST /profile?email=anna@mail.ru"))
        assertEquals(listOf("Could not save the changes. Try again."), toasts(screen))
        val logs = ShadowLog.getLogs().map { it.msg }.filter { it.contains("PersonalizationProfileEditScreen") }
        assertTrue(logs.toString(), logs.any { it.contains("save failed: an error answer") })
        assertTrue(logs.toString(), logs.any { it.contains("save failed: IllegalStateException") })
        assertTrue(logs.toString(), logs.none { it.contains("79123456789") || it.contains("anna@mail.ru") })
    }

    @Test
    fun `ok — Changes saved, the saved values are the initial ones, Save off, onSaved with the form`() {
        val screen = shown()
        screen.firstNameField.text = "Anna"
        screen.lastNameField.text = " Lee "
        screen.saveButton.performClick()
        assertTrue(saved.isEmpty())
        saves.answer(Ok)
        assertEquals(listOf("Changes saved"), toasts(screen))
        val form = PersonalizationProfileForm("Anna", "Lee", "+7 (123) 123-45-68", "username@mail.ru")
        assertEquals(listOf(form), saved)
        assertEquals(form, screen.profile)
        assertEquals("Lee", screen.lastNameField.text.toString())
        assertFalse(screen.saveButton.isEnabled)
        screen.firstNameField.text = "User"
        assertTrue("the old name is a change now", screen.saveButton.isEnabled)
    }

    @Test
    fun `ok — a changed phone is no longer confirmed, an unchanged e-mail keeps its check`() {
        val screen = shown {
            phoneVerified = true
            emailVerified = true
        }
        screen.phoneField.text = "+7 (912) 345-67-89"
        screen.saveButton.performClick()
        saves.answer(Ok)
        assertFalse(screen.phoneVerified)
        assertFalse(screen.phoneCheck.isVisibleOnScreen())
        assertTrue(screen.emailVerified)
        assertTrue(screen.emailCheck.isVisibleOnScreen())

        // The host confirms the new phone in onSaved, or later.
        screen.phoneVerified = true
        assertTrue(screen.phoneCheck.isVisibleOnScreen())

        screen.emailField.text = "anna@mail.ru"
        screen.saveButton.performClick()
        saves.answer(Ok)
        assertTrue(screen.phoneVerified)
        assertFalse(screen.emailVerified)
        assertFalse(screen.emailCheck.isVisibleOnScreen())
    }

    @Test
    fun `ok formats the saved phone in the field as the host shows it`() {
        val screen = shown(MOCK_UP.copy(phone = "")) { formatPhone = { raw -> "formatted $raw" } }
        screen.phoneField.text = "79123456789"
        screen.saveButton.performClick()
        assertEquals("79123456789", saves.forms.single().phone)
        saves.answer(Ok)
        assertEquals("formatted 79123456789", screen.phoneField.text.toString())
        assertFalse(screen.saveButton.isEnabled)
        assertEquals("79123456789", screen.profile?.phone)
    }

    @Test
    fun `error — the toast with the host's message or the default one, the fields as typed, Save on again`() {
        val screen = shown()
        screen.firstNameField.text = "Anna"
        screen.saveButton.performClick()
        saves.answer(Error("The server is down"))
        assertEquals(listOf("The server is down"), toasts(screen))
        assertEquals("Anna", screen.firstNameField.text.toString())
        assertTrue(screen.saveButton.isEnabled)
        assertTrue(saved.isEmpty())
        assertEquals(MOCK_UP, screen.profile)

        screen.saveButton.performClick()
        saves.answer(Error())
        assertEquals(listOf("Could not save the changes. Try again."), toasts(screen))
        assertEquals(2, saves.forms.size)
    }

    @Test
    fun `an exception of the host's save is an error with the default text`() {
        val screen = shown()
        screen.firstNameField.text = "Anna"
        screen.saveButton.performClick()
        saves.fail(IllegalStateException("no network"))
        assertEquals(listOf("Could not save the changes. Try again."), toasts(screen))
        assertFalse(screen.saving)
        assertTrue(screen.saveButton.isEnabled)
        assertTrue(saved.isEmpty())
    }

    @Test
    fun `the host's texts of the toasts`() {
        val screen = shown {
            savedText = "Сохранено"
            errorText = "Не удалось сохранить"
        }
        screen.firstNameField.text = "Anna"
        screen.saveButton.performClick()
        saves.answer(Error())
        assertEquals(listOf("Не удалось сохранить"), toasts(screen))
        screen.saveButton.performClick()
        saves.answer(Ok)
        assertEquals(listOf("Сохранено"), toasts(screen))
    }

    @Test
    fun `an answer after the screen left the window is not read`() {
        val screen = shown()
        screen.firstNameField.text = "Anna"
        screen.saveButton.performClick()
        (screen.parent as ViewGroup).removeView(screen)
        idle()
        assertFalse(screen.saving)
        saves.answer(Ok)
        assertTrue(saved.isEmpty())
        assertEquals(MOCK_UP, screen.profile)
    }

    // --- The host's data ------------------------------------------------------------------------------

    @Test
    fun `a new profile of the host replaces the fields, the customer's edits and errors`() {
        val screen = shown()
        screen.firstNameField.text = ""
        screen.lastNameField.text = "Lee"
        screen.saveButton.performClick()
        assertTrue(screen.firstNameField.danger)

        screen.profile = PersonalizationProfileForm("Oleg", "Petrov", "", "oleg@shop.test")
        assertEquals(
            listOf("Oleg", "Petrov", "", "oleg@shop.test"),
            listOf(screen.firstNameField, screen.lastNameField, screen.phoneField, screen.emailField).map { it.text.toString() }
        )
        assertFalse(screen.firstNameField.danger)
        assertNull(screen.firstNameField.message)
        assertFalse(screen.saveButton.isEnabled)
        assertEquals("OP", screen.avatar.initials.toString())

        screen.profile = null
        assertEquals("", screen.firstNameField.text.toString())
        assertEquals("", screen.avatar.initials.toString())
    }

    @Test
    fun `a new profile given while saving stays — ok then only toasts and calls onSaved`() {
        val screen = shown()
        screen.firstNameField.text = "Anna"
        screen.saveButton.performClick()
        val fresh = PersonalizationProfileForm("Oleg", "Petrov", "", "")
        screen.profile = fresh
        saves.answer(Ok)
        assertEquals("Oleg", screen.firstNameField.text.toString())
        assertEquals(fresh, screen.profile)
        assertEquals(listOf("Changes saved"), toasts(screen))
        assertEquals(listOf(PersonalizationProfileForm("Anna", "Name", "+7 (123) 123-45-68", "username@mail.ru")), saved)
    }

    @Test
    fun `formatPhone given after the profile shows the phone its way, unless the customer changed it`() {
        val screen = shown(MOCK_UP.copy(phone = "71231234568"))
        assertEquals("71231234568", screen.phoneField.text.toString())
        screen.formatPhone = { "+7 (123) 123-45-68" }
        assertEquals("+7 (123) 123-45-68", screen.phoneField.text.toString())
        assertFalse(screen.saveButton.isEnabled)

        screen.phoneField.text = "8 912"
        screen.formatPhone = { "+7 (000) 000-00-00" }
        assertEquals("8 912", screen.phoneField.text.toString())
    }

    // --- Keyboard, back, screen code ------------------------------------------------------------------

    @Test
    fun `Next goes First name, Last name, Phone, E-mail`() {
        val screen = shown()
        screen.firstNameField.editText.requestFocus()
        screen.firstNameField.editText.onEditorAction(EditorInfo.IME_ACTION_NEXT)
        assertTrue(screen.lastNameField.editText.hasFocus())
        screen.lastNameField.editText.onEditorAction(EditorInfo.IME_ACTION_NEXT)
        assertTrue(screen.phoneField.editText.hasFocus())
        screen.phoneField.editText.onEditorAction(EditorInfo.IME_ACTION_NEXT)
        assertTrue(screen.emailField.editText.hasFocus())
        assertEquals(EditorInfo.IME_ACTION_DONE, screen.emailField.editText.imeOptions and EditorInfo.IME_MASK_ACTION)
    }

    @Test
    fun `Done on the e-mail only closes the keyboard — it saves nothing`() {
        val screen = shown()
        screen.firstNameField.text = "Anna"
        val keyboard = shadowOf(screen.context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
        showKeyboard(screen.emailField.editText)
        idle()
        assertTrue(keyboard.isSoftInputVisible)
        screen.emailField.editText.onEditorAction(EditorInfo.IME_ACTION_DONE)
        assertFalse(keyboard.isSoftInputVisible)
        assertTrue(saves.forms.isEmpty())
    }

    @Test
    fun `the title's back is onBack and shows only with it, the system back stays the host's`() {
        var backs = 0
        val screen = shown()
        assertFalse(screen.title.showBack)
        screen.onBack = { backs++ }
        assertTrue(screen.title.showBack)
        screen.title.onBack?.invoke()
        assertEquals(1, backs)
        screen.firstNameField.text = "Anna"
        assertFalse(activity.onBackPressedDispatcher.hasEnabledCallbacks())
    }

    @Test
    fun `every showing reports profile, without a code nothing`() {
        val screen = shown()
        assertEquals(listOf("profile"), screens)
        showAgain(screen)
        assertEquals(listOf("profile", "profile"), screens)

        screens.clear()
        val silent = shown { screenName = null }
        showAgain(silent)
        assertTrue(screens.isEmpty())
    }

    @Test
    fun `the host's texts of the title, the labels and the buttons`() {
        val screen = shown {
            titleText = "Персональные данные"
            firstNameLabelText = "Имя"
            lastNameLabelText = "Фамилия"
            phoneLabelText = "Телефон"
            emailLabelText = "Email"
            confirmEmailText = "Подтвердить email"
            saveText = "Сохранить"
        }
        assertEquals("Персональные данные", screen.title.text.toString())
        assertEquals(
            listOf("Имя", "Фамилия", "Телефон", "Email"),
            listOf(screen.firstNameField, screen.lastNameField, screen.phoneField, screen.emailField).map { it.label.toString() }
        )
        assertEquals("Подтвердить email", screen.confirmEmailButton.text.toString())
        assertEquals("Сохранить", screen.saveButton.text.toString())
        screen.saveText = ""
        assertEquals("Save", screen.saveButton.text.toString())
    }

    private companion object {
        /** The data of the mock-up. */
        val MOCK_UP = PersonalizationProfileForm("User", "Name", "+7 (123) 123-45-68", "username@mail.ru")
    }
}
