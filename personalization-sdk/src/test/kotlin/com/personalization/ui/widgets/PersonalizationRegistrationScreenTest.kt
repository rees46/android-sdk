package com.personalization.ui.widgets

import android.content.Context
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.ImageView
import androidx.activity.ComponentActivity
import com.personalization.R
import com.personalization.SDK
import com.personalization.SdkRegistry
import com.personalization.ui.components.PersonalizationButton
import com.personalization.ui.components.PersonalizationCheckbox.CheckState
import com.personalization.ui.components.descendants
import com.personalization.ui.components.px
import com.personalization.ui.components.tint
import com.personalization.ui.components.token
import com.personalization.ui.widgets.PersonalizationAuthResult.Error
import com.personalization.ui.widgets.PersonalizationAuthResult.Ok
import com.personalization.ui.widgets.PersonalizationAuthResult.WrongCode
import com.personalization.ui.widgets.PersonalizationRegistrationScreen.Step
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

/**
 * The registration screen on a source answered by hand: the form with its errors under the fields, Sign up off
 * without the consent, the code step, the success step whose Continue hands the form over with the newsletter
 * choice, back, no source, and the screen code for popups v3.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PersonalizationRegistrationScreenTest {

    private lateinit var sdk: SDK
    private val screens = mutableListOf<String>()
    private val registered = mutableListOf<PersonalizationRegistrationForm>()
    private val errors = mutableListOf<Error>()
    private val source = HandSource()
    private lateinit var activity: ComponentActivity

    @Before
    fun setUp() {
        SdkRegistry.reset()
        sdk = screensSdk(screens)
    }

    @After
    fun tearDown() = SdkRegistry.reset()

    private fun shown(
        source: PersonalizationAuthSource? = this.source,
        configure: PersonalizationRegistrationScreen.() -> Unit = {}
    ): PersonalizationRegistrationScreen {
        val (activity, screen) = inWindow { context ->
            PersonalizationRegistrationScreen(context).apply {
                dispatcher = Dispatchers.Unconfined
                this.source = source
                onRegistered = { registered += it }
                onError = { errors += it }
                configure()
                attach(sdk)
            }
        }
        this.activity = activity
        return screen
    }

    private fun PersonalizationRegistrationScreen.fill(name: String = "Oleg", phone: String = "+79123456789", email: String = "") {
        nameField.text = name
        phoneField.text = phone
        emailField.text = email
    }

    private fun PersonalizationRegistrationScreen.consent() {
        consentCheckbox.performClick()
    }

    /** The form filled, consented and sent: the code step. */
    private fun onCode(
        email: String = "oleg@shop.test",
        newsletter: Boolean = false,
        configure: PersonalizationRegistrationScreen.() -> Unit = {}
    ): PersonalizationRegistrationScreen {
        val screen = shown(configure = configure)
        screen.fill(email = email)
        screen.consent()
        if (newsletter) screen.newsletterCheckbox.performClick()
        screen.signUpButton.performClick()
        source.answer(Ok)
        return screen
    }

    private fun PersonalizationRegistrationScreen.typeCode(code: String) {
        codeField.editText.setText(code)
        idle()
    }

    // --- The form -------------------------------------------------------------------------------------

    @Test
    fun `the form — Name, Phone, E-mail, the two checkboxes, Sign up`() {
        val screen = shown()
        assertEquals(Step.FORM, screen.step)
        assertEquals("Sign up", screen.title.text.toString())
        assertEquals(listOf("Name", "Phone", "E-mail"), listOf(screen.nameField, screen.phoneField, screen.emailField).map { it.label.toString() })
        assertEquals("I agree to the processing of personal data", screen.consentCheckbox.text.toString())
        assertEquals("I want to receive news and offers", screen.newsletterCheckbox.text.toString())
        assertEquals(CheckState.UNCHECKED, screen.consentCheckbox.checkState)
        assertEquals(CheckState.UNCHECKED, screen.newsletterCheckbox.checkState)
        assertEquals("Sign up", screen.signUpButton.text.toString())
        assertEquals(InputType.TYPE_CLASS_PHONE, screen.phoneField.editText.inputType)
        assertEquals(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            screen.emailField.editText.inputType
        )
    }

    @Test
    fun `Sign up is off until the consent is ticked`() {
        val screen = shown()
        screen.fill()
        assertFalse(screen.signUpButton.isEnabled)
        screen.signUpButton.performClick()
        screen.signUp()
        assertTrue(source.calls.isEmpty())

        screen.consent()
        assertTrue(screen.signUpButton.isEnabled)
        screen.consent()
        assertFalse(screen.signUpButton.isEnabled)
    }

    @Test
    fun `the errors stand under their fields, as Form error, and go with an edit`() {
        val screen = shown()
        screen.fill(name = " ", phone = "", email = "oleg@shop")
        screen.consent()
        screen.signUpButton.performClick()
        assertTrue(source.calls.isEmpty())
        assertTrue(screen.nameField.danger)
        assertEquals("Enter your name", screen.nameField.message.toString())
        assertTrue(screen.phoneField.danger)
        assertEquals("Enter your phone number", screen.phoneField.message.toString())
        assertTrue(screen.emailField.danger)
        assertEquals("Enter a valid e-mail", screen.emailField.message.toString())
        // The first wrong field gets the focus.
        assertTrue(screen.nameField.editText.hasFocus())

        screen.nameField.text = "Oleg"
        assertFalse(screen.nameField.danger)
        assertNull(screen.nameField.message)
        assertTrue(screen.phoneField.danger)
    }

    @Test
    fun `an e-mail is not needed, a typed one must look like x@y_z`() {
        assertTrue(PersonalizationRegistrationScreen.isEmail("a@b.c"))
        assertFalse(PersonalizationRegistrationScreen.isEmail("a@b"))
        assertFalse(PersonalizationRegistrationScreen.isEmail("a b@c.d"))
        assertFalse(PersonalizationRegistrationScreen.isEmail("@b.c"))

        val screen = shown()
        screen.fill(email = "")
        screen.consent()
        screen.signUpButton.performClick()
        assertFalse(screen.emailField.danger)
        assertEquals(listOf("send +79123456789 REGISTRATION"), source.calls)
    }

    @Test
    fun `the host's check of the phone`() {
        val screen = shown { validatePhone = { raw -> if (raw.startsWith("+7")) null else "Only Russian numbers" } }
        screen.fill(phone = "+1 212 555")
        screen.consent()
        screen.signUpButton.performClick()
        assertEquals("Only Russian numbers", screen.phoneField.message.toString())
        assertTrue(source.calls.isEmpty())
    }

    @Test
    fun `a failed send stays on the form, with the toast and onError`() {
        val screen = shown()
        screen.fill()
        screen.consent()
        screen.signUpButton.performClick()
        assertTrue(screen.signUpLoader.isVisibleOnScreen())
        assertFalse(screen.nameField.isEnabled)
        source.answer(Error())
        assertEquals(Step.FORM, screen.step)
        assertEquals(listOf("Something went wrong. Try again."), toasts(screen))
        assertEquals(1, errors.size)
        assertTrue(screen.nameField.isEnabled)
        assertNull(screen.form)
    }

    // --- Code and success -----------------------------------------------------------------------------

    @Test
    fun `the code goes for registration, ok is the success step`() {
        val screen = onCode()
        assertEquals(Step.CODE, screen.step)
        assertEquals("We sent an SMS with a confirmation code to +79123456789", screen.codeStep.sentView.text.toString())
        screen.typeCode("123456")
        assertEquals("check +79123456789 123456 REGISTRATION", source.calls.last())
        source.answer(Ok)
        assertEquals(Step.SUCCESS, screen.step)
        assertTrue(screen.successState.isVisibleOnScreen())
        assertFalse(screen.codeStep.isVisibleOnScreen())
        assertEquals("You are registered", screen.successState.title.toString())
        assertEquals(R.drawable.personalization_ic_check_rosette, screen.successState.icon)
        // check-rosette in Semantic Success, as over the code.
        val icon = screen.successState.descendants<ImageView>().first()
        assertEquals(icon.context.token(R.color.personalization_semantic_success), icon.tint)
        assertEquals(icon.context.px(80), icon.layoutParams.height)
        assertEquals("Continue", screen.successState.actionText.toString())
        assertFalse(screen.title.showBack)
        assertTrue(registered.isEmpty())
    }

    @Test
    fun `checkCode gets the form, the same that Continue hands over`() {
        val screen = onCode(newsletter = true)
        screen.typeCode("000000")
        source.answer(WrongCode)
        screen.typeCode("123456")
        val form = PersonalizationRegistrationForm("Oleg", "+79123456789", "oleg@shop.test", newsletter = true)
        assertEquals(listOf<PersonalizationRegistrationForm?>(form, form), source.checkedForms)
        source.answer(Ok)
        screen.successState.descendants<PersonalizationButton>().single().performClick()
        assertEquals(listOf(form), registered)
    }

    @Test
    fun `a code of 4 digits, as the loyalty program's — Confirm at 4, the 4th digit and fillCode of 4 go to the check`() {
        val screen = onCode { codeField.length = 4 }
        screen.typeCode("123")
        assertFalse(screen.codeStep.confirmButton.isEnabled)
        assertEquals(listOf("send +79123456789 REGISTRATION"), source.calls)

        screen.typeCode("1234")
        assertEquals("check +79123456789 1234 REGISTRATION", source.calls.last())
        source.answer(WrongCode)
        assertTrue(screen.codeField.danger)

        screen.codeField.danger = false
        assertTrue(screen.codeStep.confirmButton.isEnabled)
        screen.codeStep.confirmButton.performClick()
        assertEquals(2, source.calls.count { it == "check +79123456789 1234 REGISTRATION" })
        source.answer(WrongCode)

        screen.fillCode("5678")
        assertEquals("check +79123456789 5678 REGISTRATION", source.calls.last())
        val form = PersonalizationRegistrationForm("Oleg", "+79123456789", "oleg@shop.test", newsletter = false)
        assertEquals(form, source.checkedForms.last())
        source.answer(Ok)
        assertEquals(Step.SUCCESS, screen.step)
        screen.successState.descendants<PersonalizationButton>().single().performClick()
        assertEquals(listOf(form), registered)
    }

    @Test
    fun `Continue hands the form over, with the newsletter choice`() {
        val screen = onCode(newsletter = true)
        screen.typeCode("123456")
        source.answer(Ok)
        screen.successState.descendants<PersonalizationButton>().single().performClick()
        assertEquals(listOf(PersonalizationRegistrationForm("Oleg", "+79123456789", "oleg@shop.test", newsletter = true)), registered)
    }

    @Test
    fun `without an e-mail and without the newsletter the form says so`() {
        val screen = onCode(email = "")
        screen.typeCode("123456")
        source.answer(Ok)
        screen.successState.descendants<PersonalizationButton>().single().performClick()
        assertEquals(listOf(PersonalizationRegistrationForm("Oleg", "+79123456789", null, newsletter = false)), registered)
    }

    @Test
    fun `wrongCode and error on the code step`() {
        val screen = onCode()
        screen.typeCode("000000")
        source.answer(WrongCode)
        assertTrue(screen.codeField.danger)
        assertEquals(Step.CODE, screen.step)

        screen.typeCode("111111")
        source.answer(Error("Server is down"))
        assertEquals("", screen.codeField.code)
        assertEquals(listOf("Server is down"), toasts(screen))
        assertEquals(1, errors.size)
    }

    @Test
    fun `back from the code step is the form as it was`() {
        val screen = onCode()
        assertTrue(activity.onBackPressedDispatcher.hasEnabledCallbacks())
        activity.onBackPressedDispatcher.onBackPressed()
        assertEquals(Step.FORM, screen.step)
        assertEquals("Oleg", screen.nameField.text.toString())
        assertEquals(CheckState.CHECKED, screen.consentCheckbox.checkState)
        assertFalse(activity.onBackPressedDispatcher.hasEnabledCallbacks())
    }

    @Test
    fun `on the success step the system back is Continue, so the registered customer is not lost`() {
        val screen = onCode(newsletter = true)
        screen.typeCode("123456")
        source.answer(Ok)
        assertTrue(activity.onBackPressedDispatcher.hasEnabledCallbacks())
        activity.onBackPressedDispatcher.onBackPressed()
        val form = PersonalizationRegistrationForm("Oleg", "+79123456789", "oleg@shop.test", newsletter = true)
        assertEquals(listOf(form), registered)
        // Back after Continue is the screen's still, and does nothing: the form went once.
        assertTrue(activity.onBackPressedDispatcher.hasEnabledCallbacks())
        assertTrue(screen.back())
        activity.onBackPressedDispatcher.onBackPressed()
        assertEquals(listOf(form), registered)
        assertEquals(Step.SUCCESS, screen.step)
    }

    @Test
    fun `Continue hands the form over once — a double tap, then back, give one onRegistered`() {
        val screen = onCode()
        screen.typeCode("123456")
        source.answer(Ok)
        val continueButton = screen.successState.descendants<PersonalizationButton>().single()
        continueButton.performClick()
        continueButton.performClick()
        activity.onBackPressedDispatcher.onBackPressed()
        assertEquals(1, registered.size)
    }

    @Test
    fun `ok on the code step is given once — a second Confirm checks nothing`() {
        val screen = onCode()
        screen.typeCode("123456")
        source.answer(Ok)
        screen.codeStep.check()
        screen.codeField.code = "654321"
        assertEquals(1, source.calls.count { it.startsWith("check") })
        assertEquals(Step.SUCCESS, screen.step)
    }

    @Test
    fun `a resend on its way lets no code be confirmed, so its late ok never meets a success`() {
        val screen = onCode()
        passSeconds(30)
        screen.codeStep.resendLink.performClick()
        screen.typeCode("123456")
        screen.codeStep.check()
        screen.codeStep.confirmButton.performClick()
        assertTrue(source.calls.none { it.startsWith("check") })
        source.answer(Ok)
        assertEquals(Step.CODE, screen.step)
        assertEquals("", screen.codeField.code)
        assertEquals("Resend code in 30 s", screen.codeStep.resendInfo.text.toString())

        // After the success the code step sends nothing more.
        screen.typeCode("123456")
        source.answer(Ok)
        assertEquals(Step.SUCCESS, screen.step)
        passSeconds(30)
        screen.codeStep.resend()
        assertEquals(2, source.calls.count { it.startsWith("send") })
        assertFalse(screen.codeField.editText.hasFocus())
    }

    @Test
    fun `the consent ticked or unticked by the host's code turns Sign up on and off`() {
        val screen = shown()
        screen.fill()
        assertFalse(screen.signUpButton.isEnabled)
        screen.consentCheckbox.checkState = CheckState.CHECKED
        assertTrue(screen.signUpButton.isEnabled)
        screen.consentCheckbox.checkState = CheckState.UNCHECKED
        assertFalse(screen.signUpButton.isEnabled)

        // An enabled Sign up never does nothing: the form goes.
        screen.consentCheckbox.checkState = CheckState.CHECKED
        screen.signUpButton.performClick()
        assertEquals(listOf("send +79123456789 REGISTRATION"), source.calls)
    }

    @Test
    fun `the consent's onCheckedChange is the host's — taking it over breaks nothing`() {
        val heard = mutableListOf<CheckState>()
        val screen = shown { consentCheckbox.onCheckedChange = { heard += it } }
        screen.fill()
        screen.consent()
        assertEquals(listOf(CheckState.CHECKED), heard)
        assertTrue(screen.signUpButton.isEnabled)
        screen.consent()
        assertFalse(screen.signUpButton.isEnabled)
    }

    @Test
    fun `fillCode is the customer's input on the code step, with the form`() {
        val screen = onCode()
        screen.fillCode("123456")
        assertEquals("check +79123456789 123456 REGISTRATION", source.calls.last())
        assertEquals(PersonalizationRegistrationForm("Oleg", "+79123456789", "oleg@shop.test", newsletter = false), source.checkedForms.last())
    }

    @Test
    fun `Next of the keyboard goes Name, Phone, E-mail`() {
        val screen = shown()
        screen.nameField.editText.requestFocus()
        screen.nameField.editText.onEditorAction(EditorInfo.IME_ACTION_NEXT)
        assertTrue(screen.phoneField.editText.hasFocus())
        screen.phoneField.editText.onEditorAction(EditorInfo.IME_ACTION_NEXT)
        assertTrue(screen.emailField.editText.hasFocus())
        assertEquals(EditorInfo.IME_ACTION_DONE, screen.emailField.editText.imeOptions and EditorInfo.IME_MASK_ACTION)
    }

    @Test
    fun `Done on the e-mail only closes the keyboard — it sends nothing`() {
        val screen = shown()
        screen.fill()
        screen.consent()
        val keyboard = shadowOf(screen.context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
        showKeyboard(screen.emailField.editText)
        idle()
        assertTrue(keyboard.isSoftInputVisible)

        screen.emailField.editText.onEditorAction(EditorInfo.IME_ACTION_DONE)
        assertFalse(keyboard.isSoftInputVisible)
        assertTrue(source.calls.isEmpty())
        assertEquals(Step.FORM, screen.step)
    }

    @Test
    fun `on the success step without onRegistered back is the host's`() {
        val screen = onCode()
        screen.typeCode("123456")
        source.answer(Ok)
        screen.onRegistered = null
        assertFalse(screen.back())
        assertFalse(activity.onBackPressedDispatcher.hasEnabledCallbacks())
        assertEquals(Step.SUCCESS, screen.step)
    }

    @Test
    fun `a late check after going back is not read`() {
        val screen = onCode()
        screen.typeCode("123456")
        screen.title.onBack?.invoke()
        source.answer(Ok)
        assertEquals(Step.FORM, screen.step)
    }

    // --- No source, texts, screen code ----------------------------------------------------------------

    @Test
    fun `without a source the form is there and Sign up is off, nothing breaks`() {
        val screen = shown(source = null)
        screen.fill()
        screen.consent()
        assertFalse(screen.signUpButton.isEnabled)
        screen.signUp()
        assertEquals(Step.FORM, screen.step)
    }

    @Test
    fun `the host's texts of the checkboxes and the success`() {
        val screen = shown {
            consentText = "Согласен на обработку данных"
            newsletterText = "Хочу получать новости"
            successText = "Вы зарегистрированы"
            continueText = "Продолжить"
        }
        assertEquals("Согласен на обработку данных", screen.consentCheckbox.text.toString())
        assertEquals("Хочу получать новости", screen.newsletterCheckbox.text.toString())
        assertEquals("Вы зарегистрированы", screen.successState.title.toString())
        assertEquals("Продолжить", screen.successState.actionText.toString())
    }

    @Test
    fun `every showing reports registration`() {
        val screen = shown()
        assertEquals(listOf("registration"), screens)
        showAgain(screen)
        assertEquals(listOf("registration", "registration"), screens)
    }

    @Test
    fun `the focused field and Sign up are scrolled above a short window`() {
        val screen = shown()
        // A window cut by the keyboard: the screen is 300 high.
        screen.layoutParams = screen.layoutParams.apply { height = (300 * screen.resources.displayMetrics.density).toInt() }
        idle()
        screen.emailField.editText.requestFocus()
        idle()
        val scroll = screen.getChildAt(0) as android.widget.ScrollView
        // The scroll goes smoothly: Robolectric draws no frames, so the animation is stepped by hand to its end.
        passMillis(1000)
        scroll.computeScroll()
        idle()
        val button = IntArray(2).also { screen.signUpButton.getLocationInWindow(it) }
        val window = IntArray(2).also { scroll.getLocationInWindow(it) }
        val bottom = button[1] + screen.signUpButton.height
        assertTrue("Sign up ends at $bottom, the scroll at ${window[1] + scroll.height}", bottom <= window[1] + scroll.height)
        val field = IntArray(2).also { screen.emailField.getLocationInWindow(it) }
        assertTrue(field[1] >= window[1])
    }
}
