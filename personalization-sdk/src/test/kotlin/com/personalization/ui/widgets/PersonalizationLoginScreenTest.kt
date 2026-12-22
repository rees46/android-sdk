package com.personalization.ui.widgets

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Resources
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import com.personalization.R
import com.personalization.SDK
import com.personalization.SdkRegistry
import com.personalization.ui.PersonalizationTheme
import com.personalization.ui.components.assertText
import com.personalization.ui.components.px
import com.personalization.ui.components.tint
import com.personalization.ui.components.token
import com.personalization.ui.widgets.PersonalizationAuthResult.Error
import com.personalization.ui.widgets.PersonalizationAuthResult.Ok
import com.personalization.ui.widgets.PersonalizationAuthResult.WrongCode
import com.personalization.ui.widgets.PersonalizationLoginScreen.Step
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.io.IOException
import java.time.Duration

/**
 * The login screen on a source answered by hand: the phone and its check, "Create an account" only with its handler,
 * the code step with its timer, Confirm and the answers ok / wrongCode / error, back from the code step (the title's
 * and the system's), late answers dropped, no source, and the screen code for popups v3.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PersonalizationLoginScreenTest {

    /**
     * A host's source that limits its network by time the usual way, `withTimeout`, and whose network never answers:
     * the timeout's cancellation is the source's own, not the screen's.
     */
    private class TimingOutSource(private val sendTimesOut: Boolean) : PersonalizationAuthSource {
        override suspend fun sendCode(phone: String, purpose: PersonalizationAuthPurpose): PersonalizationAuthResult =
            if (sendTimesOut) withTimeout(TIMEOUT_MS) { awaitCancellation() } else Ok

        override suspend fun checkCode(
            phone: String,
            code: String,
            purpose: PersonalizationAuthPurpose,
            form: PersonalizationRegistrationForm?
        ): PersonalizationAuthResult = withTimeout(TIMEOUT_MS) { awaitCancellation() }
    }

    private lateinit var sdk: SDK
    private val screens = mutableListOf<String>()
    private val signedIn = mutableListOf<String>()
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
        attach: Boolean = true,
        configure: PersonalizationLoginScreen.() -> Unit = {}
    ): PersonalizationLoginScreen {
        val (activity, screen) = inWindow { context ->
            PersonalizationLoginScreen(context).apply {
                dispatcher = Dispatchers.Unconfined
                this.source = source
                onSignedIn = { signedIn += it }
                onError = { errors += it }
                configure()
                if (attach) attach(sdk)
            }
        }
        this.activity = activity
        return screen
    }

    /** Shown, a phone typed and its code sent: the code step. */
    private fun onCode(phone: String = "+7 912 345-67-89", configure: PersonalizationLoginScreen.() -> Unit = {}): PersonalizationLoginScreen {
        val screen = shown(configure = configure)
        screen.phoneField.text = phone
        screen.getCodeButton.performClick()
        source.answer(Ok)
        return screen
    }

    private fun PersonalizationLoginScreen.typeCode(code: String) {
        codeField.editText.setText(codeField.code + code)
        idle()
    }

    private fun PersonalizationLoginScreen.hide() {
        (parent as View).visibility = View.GONE
        idle()
    }

    private fun PersonalizationLoginScreen.show() {
        (parent as View).visibility = View.VISIBLE
        idle()
    }

    /** Resources of a host whose Brand Primary is its own colour, unlike Text/Link. */
    @Suppress("DEPRECATION")
    private class BrandResources(base: Resources, private val brand: Int) :
        Resources(base.assets, base.displayMetrics, base.configuration) {
        override fun getColor(id: Int, theme: Theme?): Int =
            if (id == R.color.personalization_brand_primary) brand else super.getColor(id, theme)
    }

    private class BrandContext(base: Context, brand: Int) : ContextWrapper(base) {
        private val brandResources = BrandResources(base.resources, brand)
        override fun getResources(): Resources = brandResources
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }

    // --- The phone ------------------------------------------------------------------------------------

    @Test
    fun `the phone step — Log in, the Phone field with the phone keyboard, Get code`() {
        val screen = shown()
        assertEquals(Step.PHONE, screen.step)
        assertEquals("Log in", screen.title.text.toString())
        assertEquals("Phone", screen.phoneField.label.toString())
        assertEquals(android.text.InputType.TYPE_CLASS_PHONE, screen.phoneField.editText.inputType)
        assertEquals("Get code", screen.getCodeButton.text.toString())
        assertTrue(screen.getCodeButton.isEnabled)
        assertFalse(screen.codeStep.isVisibleOnScreen())
        assertFalse(screen.title.showBack)
    }

    @Test
    fun `an empty phone is Danger with Enter your phone number, and no code goes`() {
        val screen = shown()
        screen.phoneField.text = "   "
        screen.getCodeButton.performClick()
        assertTrue(screen.phoneField.danger)
        assertEquals("Enter your phone number", screen.phoneField.message.toString())
        assertTrue(source.calls.isEmpty())

        screen.phoneField.text = "+7"
        assertFalse(screen.phoneField.danger)
        assertNull(screen.phoneField.message)
    }

    @Test
    fun `the host's check of the phone decides, and the code goes to the phone as typed`() {
        val checked = mutableListOf<String>()
        val screen = shown {
            validatePhone = { raw -> checked += raw; if (raw.length < 5) "Too short" else null }
        }
        screen.phoneField.text = " 123 "
        screen.getCodeButton.performClick()
        assertEquals(listOf("123"), checked)
        assertTrue(screen.phoneField.danger)
        assertEquals("Too short", screen.phoneField.message.toString())
        assertTrue(source.calls.isEmpty())

        screen.phoneField.text = "+7 912 345-67-89"
        screen.getCodeButton.performClick()
        assertEquals(listOf("send +7 912 345-67-89 LOGIN"), source.calls)
    }

    @Test
    fun `while the code is sent the button has a loader and the field is disabled`() {
        val screen = shown()
        screen.phoneField.text = "+79123456789"
        screen.getCodeButton.performClick()
        assertTrue(screen.getCodeLoader.isVisibleOnScreen())
        assertFalse(screen.getCodeButton.isEnabled)
        assertFalse(screen.phoneField.isEnabled)
        screen.getCodeButton.performClick()
        assertEquals(1, source.calls.size)
    }

    @Test
    fun `a failed send stays on the phone, with the message as a toast and onError`() {
        val screen = shown()
        screen.phoneField.text = "+79123456789"
        screen.getCodeButton.performClick()
        source.answer(Error("Too many attempts"))
        assertEquals(Step.PHONE, screen.step)
        assertEquals(listOf("Too many attempts"), toasts(screen))
        assertEquals("Too many attempts", errors.single().message.toString())
        assertTrue(screen.getCodeButton.isEnabled)
        assertTrue(screen.phoneField.isEnabled)
    }

    @Test
    fun `Create an account only with its handler`() {
        val screen = shown()
        assertFalse(screen.registerLink.isVisibleOnScreen())
        val taps = mutableListOf<String>()
        screen.onRegister = { taps += "register" }
        assertTrue(screen.registerLink.isVisibleOnScreen())
        assertEquals("Create an account", screen.registerLink.text.toString())
        screen.registerLink.performClick()
        assertEquals(listOf("register"), taps)
    }

    // --- The code -------------------------------------------------------------------------------------

    @Test
    fun `the code step — the phone as the host formats it, Confirm off until the code is whole`() {
        val screen = onCode(phone = "79123456789") { formatPhone = { "+7 (912) 345-67-89" } }
        assertEquals(Step.CODE, screen.step)
        assertTrue(screen.codeStep.isVisibleOnScreen())
        assertFalse(screen.phoneStep.isVisibleOnScreen())
        assertEquals("We sent an SMS with a confirmation code to +7 (912) 345-67-89", screen.codeStep.sentView.text.toString())
        assertEquals("Confirm", screen.codeStep.confirmButton.text.toString())
        assertFalse(screen.codeStep.confirmButton.isEnabled)
        assertEquals("79123456789", screen.phone)
        assertTrue(screen.title.showBack)
    }

    @Test
    fun `the last digit sends the code at once, ok signs the customer in with the phone`() {
        val screen = onCode()
        screen.typeCode("12345")
        assertEquals(listOf("send +7 912 345-67-89 LOGIN"), source.calls)
        screen.typeCode("6")
        assertEquals("check +7 912 345-67-89 123456 LOGIN", source.calls.last())
        // Checking: the button with its loader, the field disabled.
        assertTrue(screen.codeStep.confirmLoader.isVisibleOnScreen())
        assertFalse(screen.codeStep.confirmButton.isEnabled)
        assertFalse(screen.codeField.isEnabled)

        source.answer(Ok)
        assertEquals(listOf("+7 912 345-67-89"), signedIn)
        assertTrue(errors.isEmpty())
        // The login has no form to give.
        assertEquals(listOf<PersonalizationRegistrationForm?>(null), source.checkedForms)
    }

    @Test
    fun `check-rosette over the code is 80 in Semantic Success`() {
        val screen = onCode()
        val icon = screen.codeStep.iconView
        assertTrue(icon.isVisibleOnScreen())
        assertEquals(icon.context.px(80), icon.layoutParams.width)
        assertEquals(icon.context.px(80), icon.layoutParams.height)
        assertEquals(icon.context.token(R.color.personalization_semantic_success), icon.tint)
    }

    @Test
    fun `Confirm sends the whole code again`() {
        val screen = onCode()
        screen.typeCode("123456")
        source.answer(WrongCode)
        screen.codeField.danger = false
        assertTrue(screen.codeStep.confirmButton.isEnabled)
        screen.codeStep.confirmButton.performClick()
        assertEquals(2, source.calls.count { it.startsWith("check") })
    }

    @Test
    fun `wrongCode is the field's error until the next input`() {
        val screen = onCode()
        screen.typeCode("000000")
        source.answer(WrongCode)
        assertTrue(screen.codeField.danger)
        assertTrue(screen.codeField.messageView.isVisibleOnScreen())
        assertEquals("Wrong code", screen.codeField.messageView.text.toString())
        assertTrue(screen.codeField.isEnabled)
        assertTrue(signedIn.isEmpty())

        screen.codeField.editText.setText("00000")
        idle()
        assertFalse(screen.codeField.danger)
    }

    @Test
    fun `an error is its message as a toast, the field cleared, onError`() {
        val screen = onCode { wrongCodeText = "Неверный код" }
        screen.typeCode("123456")
        source.answer(Error("The code has expired"))
        assertEquals("", screen.codeField.code)
        assertFalse(screen.codeField.danger)
        assertEquals(listOf("The code has expired"), toasts(screen))
        assertEquals("The code has expired", errors.single().message.toString())
        assertEquals(Step.CODE, screen.step)
    }

    @Test
    fun `an error without a message shows the screen's text, a thrown one goes to onError as its cause`() {
        val screen = onCode()
        screen.typeCode("123456")
        val failure = IOException("offline")
        source.fail(failure)
        assertEquals(listOf("Something went wrong. Try again."), toasts(screen))
        val error = errors.single()
        assertNull(error.message)
        assertEquals(IOException::class.java, error.cause?.javaClass)
        assertEquals("offline", error.cause?.message)
        assertEquals("", screen.codeField.code)
    }

    // --- The timer ------------------------------------------------------------------------------------

    @Test
    fun `the timer counts 30 seconds down, then Send the code again`() {
        val screen = onCode()
        val step = screen.codeStep
        assertEquals("Resend code in 30 s", step.resendInfo.text.toString())
        assertTrue(step.resendInfo.isVisibleOnScreen())
        assertFalse(step.resendLink.isVisibleOnScreen())

        passSeconds(1)
        assertEquals("Resend code in 29 s", step.resendInfo.text.toString())
        passSeconds(28)
        assertEquals("Resend code in 1 s", step.resendInfo.text.toString())
        passSeconds(1)
        assertFalse(step.resendInfo.isVisibleOnScreen())
        assertTrue(step.resendLink.isVisibleOnScreen())
        assertEquals("Send the code again", step.resendLink.text.toString())
    }

    @Test
    fun `Send the code again calls sendCode and starts the timer over`() {
        val screen = onCode()
        val step = screen.codeStep
        passSeconds(30)
        step.resendLink.performClick()
        assertEquals(listOf("send +7 912 345-67-89 LOGIN", "send +7 912 345-67-89 LOGIN"), source.calls)
        // While it goes, a second tap sends nothing.
        assertFalse(step.resendLink.isEnabled)
        step.resendLink.performClick()
        assertEquals(2, source.calls.size)

        source.answer(Ok)
        assertEquals("Resend code in 30 s", step.resendInfo.text.toString())
        assertFalse(step.resendLink.isVisibleOnScreen())
        passSeconds(10)
        assertEquals("Resend code in 20 s", step.resendInfo.text.toString())
    }

    @Test
    fun `a new code clears the digits typed for the old one, a failed resend keeps them`() {
        val screen = onCode()
        screen.typeCode("123")
        passSeconds(30)
        screen.codeStep.resendLink.performClick()
        source.answer(Error("No SMS today"))
        assertEquals("123", screen.codeField.code)

        screen.codeStep.resendLink.performClick()
        source.answer(Ok)
        assertEquals("", screen.codeField.code)
    }

    @Test
    fun `the resend row is 18 by 28 — the timer in Text Hint, the link in Brand Primary`() {
        val screen = onCode()
        val step = screen.codeStep
        step.resendInfo.assertText(18, 28, R.color.personalization_text_hint)
        passSeconds(30)
        step.resendLink.assertText(18, 28, R.color.personalization_brand_primary)
        step.sentView.assertText(18, 28, R.color.personalization_text_secondary)
    }

    @Test
    fun `a failed resend keeps the link, with the toast and onError`() {
        val screen = onCode()
        passSeconds(30)
        screen.codeStep.resendLink.performClick()
        source.answer(Error("No SMS today"))
        assertTrue(screen.codeStep.resendLink.isVisibleOnScreen())
        assertTrue(screen.codeStep.resendLink.isEnabled)
        assertEquals(listOf("No SMS today"), toasts(screen))
        assertEquals(1, errors.size)
    }

    @Test
    fun `the host's texts of the timer`() {
        val screen = onCode {
            resendInText = { seconds -> "Ещё раз через $seconds с" }
            resendText = "Отправить снова"
        }
        assertEquals("Ещё раз через 30 с", screen.codeStep.resendInfo.text.toString())
        passSeconds(30)
        assertEquals("Отправить снова", screen.codeStep.resendLink.text.toString())
    }

    // --- Back -----------------------------------------------------------------------------------------

    @Test
    fun `back from the code step is the phone again, with the phone kept and the timer stopped`() {
        val taps = mutableListOf<String>()
        val screen = onCode { onBack = { taps += "back" } }
        screen.title.onBack?.invoke()
        assertEquals(Step.PHONE, screen.step)
        assertEquals("+7 912 345-67-89", screen.phoneField.text.toString())
        assertTrue(taps.isEmpty())
        // On the phone step the title's back is the host's.
        screen.title.onBack?.invoke()
        assertEquals(listOf("back"), taps)
        assertFalse(screen.back())
    }

    @Test
    fun `the system back on the code step goes back to the phone, on the phone step it is the host's`() {
        val screen = onCode()
        assertTrue(activity.onBackPressedDispatcher.hasEnabledCallbacks())
        activity.onBackPressedDispatcher.onBackPressed()
        assertEquals(Step.PHONE, screen.step)
        assertFalse(activity.onBackPressedDispatcher.hasEnabledCallbacks())
    }

    @Test
    fun `a check on its way when the customer goes back is not read`() {
        val screen = onCode()
        screen.typeCode("123456")
        assertTrue(screen.back())
        source.answer(Ok)
        assertTrue(signedIn.isEmpty())
        assertEquals(Step.PHONE, screen.step)
    }

    @Test
    fun `an answer after the screen left the window is not read`() {
        val screen = onCode()
        screen.typeCode("123456")
        (screen.parent as android.view.ViewGroup).removeView(screen)
        idle()
        source.answer(Ok)
        assertTrue(signedIn.isEmpty())
        assertTrue(errors.isEmpty())
        // Nothing hangs disabled for when it comes back.
        assertTrue(screen.codeField.isEnabled)
        assertFalse(screen.codeStep.confirmLoader.isShown)
    }

    // --- No source ------------------------------------------------------------------------------------

    @Test
    fun `without a source the fields are there, the buttons are off, and nothing breaks`() {
        val screen = shown(source = null)
        assertTrue(screen.phoneField.isVisibleOnScreen())
        assertFalse(screen.getCodeButton.isEnabled)
        screen.phoneField.text = "+79123456789"
        screen.getCode()
        assertEquals(Step.PHONE, screen.step)
        assertTrue(errors.isEmpty())

        screen.source = source
        assertTrue(screen.getCodeButton.isEnabled)
    }

    @Test
    fun `the source taken away on the code step leaves Confirm and the link off`() {
        val screen = onCode()
        screen.source = null
        screen.typeCode("123456")
        assertFalse(screen.codeStep.confirmButton.isEnabled)
        assertEquals(1, source.calls.size)
        passSeconds(30)
        assertFalse(screen.codeStep.resendLink.isEnabled)
    }

    // --- Texts ----------------------------------------------------------------------------------------

    @Test
    fun `the host's texts, the defaults back for null`() {
        val screen = shown {
            titleText = "Вход"
            phoneLabelText = "Телефон"
            getCodeText = "Получить код"
            registerText = "Создать аккаунт"
            onRegister = {}
        }
        assertEquals("Вход", screen.title.text.toString())
        assertEquals("Телефон", screen.phoneField.label.toString())
        assertEquals("Получить код", screen.getCodeButton.text.toString())
        assertEquals("Создать аккаунт", screen.registerLink.text.toString())
        screen.titleText = null
        assertEquals("Log in", screen.title.text.toString())
    }

    @Test
    fun `a note under the form, only when set`() {
        val screen = shown()
        assertFalse(screen.noteView.isVisibleOnScreen())
        screen.noteText = "Demo: any code but 000000 works"
        assertTrue(screen.noteView.isVisibleOnScreen())
        assertEquals("Demo: any code but 000000 works", screen.noteView.text.toString())
    }

    // --- Screen code ----------------------------------------------------------------------------------

    @Test
    fun `every showing reports login`() {
        val screen = shown()
        assertEquals(listOf("login"), screens)
        showAgain(screen)
        assertEquals(listOf("login", "login"), screens)
    }

    @Test
    fun `a screen code of the host, or none, and without an SDK the screen still works`() {
        shown { screenName = "sign-in" }
        assertEquals(listOf("sign-in"), screens)
        screens.clear()
        shown { screenName = null }
        assertTrue(screens.isEmpty())
        val screen = shown(attach = false)
        assertTrue(screens.isEmpty())
        screen.phoneField.text = "+79123456789"
        screen.getCodeButton.performClick()
        source.answer(Ok)
        assertEquals(Step.CODE, screen.step)
    }

    @Test
    fun `the code field is the screen's, a host may change its length`() {
        val screen = onCode { codeField.length = 4 }
        assertSame(screen.codeStep.codeField, screen.codeField)
        screen.typeCode("1234")
        assertEquals("check +7 912 345-67-89 1234 LOGIN", source.calls.last())
        assertEquals(View.VISIBLE, screen.codeStep.visibility)
    }

    @Test
    fun `a code of 4 digits, as the loyalty program's — Confirm at 4, the 4th digit and fillCode of 4 go to the check`() {
        val screen = onCode { codeField.length = 4 }
        screen.typeCode("123")
        assertFalse(screen.codeStep.confirmButton.isEnabled)
        assertEquals(listOf("send +7 912 345-67-89 LOGIN"), source.calls)

        // The 4th digit is the whole code: it goes at once.
        screen.typeCode("4")
        assertEquals("check +7 912 345-67-89 1234 LOGIN", source.calls.last())
        source.answer(WrongCode)
        assertTrue(screen.codeField.danger)

        // Confirm takes the whole code of 4 again.
        screen.codeField.danger = false
        assertTrue(screen.codeStep.confirmButton.isEnabled)
        screen.codeStep.confirmButton.performClick()
        assertEquals(listOf("check +7 912 345-67-89 1234 LOGIN", "check +7 912 345-67-89 1234 LOGIN"), source.calls.filter { it.startsWith("check") })
        source.answer(WrongCode)

        // fillCode of an SMS with 4 digits is the whole code too.
        screen.fillCode("Your code: 56-78")
        assertEquals("5678", screen.codeField.code)
        assertEquals("check +7 912 345-67-89 5678 LOGIN", source.calls.last())
        source.answer(Ok)
        assertEquals(listOf("+7 912 345-67-89"), signedIn)
    }

    // --- Review fixes ---------------------------------------------------------------------------------

    @Test
    fun `a timeout of the source's own on the phone step is an error, not a loader for ever`() {
        // The main dispatcher, as in an app: withTimeout's clock is the main looper's.
        val screen = shown(source = TimingOutSource(sendTimesOut = true)) { dispatcher = null }
        screen.phoneField.text = "+79123456789"
        screen.getCodeButton.performClick()
        assertTrue(screen.getCodeLoader.isVisibleOnScreen())

        passMillis(TIMEOUT_MS)
        assertEquals(Step.PHONE, screen.step)
        assertFalse(screen.getCodeLoader.isVisibleOnScreen())
        assertTrue(screen.getCodeButton.isEnabled)
        assertTrue(screen.phoneField.isEnabled)
        assertEquals(listOf("Something went wrong. Try again."), toasts(screen))
        assertTrue(errors.single().cause is TimeoutCancellationException)
    }

    @Test
    fun `a timeout of the source's own on the code step is an error, the field and Confirm come back`() {
        val screen = shown(source = TimingOutSource(sendTimesOut = false)) { dispatcher = null }
        screen.phoneField.text = "+79123456789"
        screen.getCodeButton.performClick()
        idle()
        assertEquals(Step.CODE, screen.step)
        screen.typeCode("123456")
        assertTrue(screen.codeStep.confirmLoader.isVisibleOnScreen())

        passMillis(TIMEOUT_MS)
        assertFalse(screen.codeStep.confirmLoader.isVisibleOnScreen())
        assertTrue(screen.codeField.isEnabled)
        assertEquals("", screen.codeField.code)
        assertTrue(errors.single().cause is TimeoutCancellationException)
    }

    @Test
    fun `the system back stays the screen's after the app went to the background and came back`() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        // The host's own back, tied to its lifecycle as FragmentManager, NavController and BackHandler are,
        // added before the screen.
        val hostBacks = mutableListOf<String>()
        activity.onBackPressedDispatcher.addCallback(activity, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                hostBacks += "host"
            }
        })
        val screen = PersonalizationLoginScreen(activity).apply {
            dispatcher = Dispatchers.Unconfined
            source = this@PersonalizationLoginScreenTest.source
        }
        activity.setContentView(FrameLayout(activity).apply {
            addView(screen, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        })
        idle()
        screen.phoneField.text = "+79123456789"
        screen.getCodeButton.performClick()
        source.answer(Ok)
        assertEquals(Step.CODE, screen.step)

        // The customer goes to Messages for the code and comes back.
        controller.pause().stop()
        controller.restart().resume()
        idle()

        activity.onBackPressedDispatcher.onBackPressed()
        assertEquals(Step.PHONE, screen.step)
        assertTrue(hostBacks.isEmpty())
        // On the phone step back is the host's.
        activity.onBackPressedDispatcher.onBackPressed()
        assertEquals(listOf("host"), hostBacks)
    }

    @Test
    fun `ok is given once — the code step is locked, a second Confirm checks nothing`() {
        val screen = onCode()
        screen.typeCode("123456")
        source.answer(Ok)
        assertEquals(listOf("+7 912 345-67-89"), signedIn)

        assertFalse(screen.codeField.isEnabled)
        assertFalse(screen.codeStep.confirmButton.isEnabled)
        screen.codeStep.confirmButton.performClick()
        screen.codeStep.check()
        // A code put in by the host now goes nowhere either.
        screen.codeField.code = "654321"
        screen.fillCode("111111")
        passSeconds(30)
        assertFalse(screen.codeStep.resendLink.isEnabled)
        screen.codeStep.resend()
        assertEquals(1, source.calls.count { it.startsWith("check") })
        assertEquals(1, source.calls.count { it.startsWith("send") })
        assertEquals(listOf("+7 912 345-67-89"), signedIn)
    }

    @Test
    fun `a new code after going back opens the step again for a new sign-in`() {
        val screen = onCode()
        screen.typeCode("123456")
        source.answer(Ok)
        screen.back()
        screen.getCodeButton.performClick()
        source.answer(Ok)
        assertTrue(screen.codeField.isEnabled)
        screen.typeCode("123456")
        source.answer(Ok)
        assertEquals(2, signedIn.size)
    }

    @Test
    fun `Create an account is off while the code goes`() {
        val registers = mutableListOf<String>()
        val screen = shown { onRegister = { registers += "register" } }
        screen.phoneField.text = "+79123456789"
        screen.getCodeButton.performClick()
        assertFalse(screen.registerLink.isEnabled)
        screen.registerLink.performClick()
        assertTrue(registers.isEmpty())

        source.answer(Error("No SMS today"))
        assertTrue(screen.registerLink.isEnabled)
        screen.registerLink.performClick()
        assertEquals(listOf("register"), registers)
    }

    @Test
    fun `a code sent while the screen is hidden takes the focus at its next showing, not before`() {
        val screen = shown()
        screen.phoneField.text = "+79123456789"
        screen.getCodeButton.performClick()
        // Another screen of the host covers the login while the code goes.
        screen.hide()
        source.answer(Ok)
        assertEquals(Step.CODE, screen.step)
        assertFalse(screen.codeField.editText.hasFocus())

        screen.show()
        assertTrue(screen.codeField.editText.hasFocus())
    }

    @Test
    fun `the timer does not tick on a hidden screen and is counted again at its showing`() {
        val screen = onCode()
        screen.hide()
        passSeconds(10)
        // No ticks while hidden: the text was not redrawn.
        assertEquals("Resend code in 30 s", screen.codeStep.resendInfo.text.toString())
        screen.show()
        assertEquals("Resend code in 20 s", screen.codeStep.resendInfo.text.toString())
    }

    @Test
    fun `a check on its way keeps Send the code again off, so a new code does not wipe the one checked`() {
        val screen = onCode()
        passSeconds(30)
        screen.typeCode("123456")
        assertFalse(screen.codeStep.resendLink.isEnabled)
        screen.codeStep.resendLink.performClick()
        screen.codeStep.resend()
        assertEquals(1, source.calls.count { it.startsWith("send") })

        source.answer(WrongCode)
        assertTrue(screen.codeStep.resendLink.isEnabled)
        assertEquals("123456", screen.codeField.code)
        assertTrue(screen.codeField.danger)
    }

    @Test
    fun `a resend on its way sends no code — neither Confirm nor the last digit`() {
        val screen = onCode()
        passSeconds(30)
        screen.codeStep.resendLink.performClick()
        screen.typeCode("123456")
        assertFalse(screen.codeStep.confirmButton.isEnabled)
        screen.codeStep.confirmButton.performClick()
        assertTrue(source.calls.none { it.startsWith("check") })

        // The new code failed to go: the typed code is still there, Confirm sends it.
        source.answer(Error("No SMS today"))
        assertTrue(screen.codeStep.confirmButton.isEnabled)
        screen.codeStep.confirmButton.performClick()
        assertEquals(1, source.calls.count { it.startsWith("check") })
    }

    @Test
    fun `the timer counts by the real-time clock, which goes on in deep sleep`() {
        val screen = onCode()
        passSeconds(5)
        assertEquals("Resend code in 25 s", screen.codeStep.resendInfo.text.toString())
        // A minute of deep sleep: the uptime stands, the real time goes on. Robolectric puts the real time back to
        // the uptime as soon as its clock moves (a view changed is enough), so the count is read at once; what the
        // step shows after a sleep is the next test's, on a clock of its own.
        ShadowSystemClock.simulateDeepSleep(Duration.ofSeconds(60))
        assertEquals(0, screen.codeStep.remainingSeconds())
    }

    @Test
    fun `back on the screen after a sleep, the timer is counted at once, not at its next tick`() {
        var now = 1_000_000L
        val screen = onCode { codeStep.clock = { now } }
        assertEquals("Resend code in 30 s", screen.codeStep.resendInfo.text.toString())
        screen.hide()
        // The device slept a minute: the looper's time did not move.
        now += 60_000L
        screen.show()
        assertTrue(screen.codeStep.resendLink.isVisibleOnScreen())
        assertFalse(screen.codeStep.resendInfo.isVisibleOnScreen())
    }

    @Test
    fun `fillCode is the customer's input — the whole code goes to the check, the digits of an SMS text only`() {
        val screen = onCode()
        screen.fillCode("Your code: 123-456")
        assertEquals("123456", screen.codeField.code)
        assertEquals("check +7 912 345-67-89 123456 LOGIN", source.calls.last())
        source.answer(Ok)
        assertEquals(1, signedIn.size)
    }

    @Test
    fun `fillCode clears the error of a wrong code, and does nothing off the code step`() {
        val screen = onCode()
        screen.typeCode("000000")
        source.answer(WrongCode)
        screen.fillCode("123")
        assertFalse(screen.codeField.danger)
        assertEquals("123", screen.codeField.code)
        assertTrue(screen.back())
        screen.fillCode("123456")
        assertEquals("", screen.codeField.code)
        assertEquals(1, source.calls.count { it.startsWith("check") })
    }

    @Test
    fun `a code the host puts in the field itself is input too — Confirm comes on, the whole one goes`() {
        val screen = onCode()
        screen.codeField.code = "12345"
        assertFalse(screen.codeStep.confirmButton.isEnabled)
        screen.codeField.code = "123456"
        assertEquals("check +7 912 345-67-89 123456 LOGIN", source.calls.last())
        source.answer(WrongCode)
        assertTrue(screen.codeStep.confirmButton.isEnabled)
    }

    @Test
    fun `the code field's callbacks are the host's — taking them over breaks nothing`() {
        val heard = mutableListOf<String>()
        val screen = onCode {
            codeField.onChange = { heard += "change $it" }
            codeField.onComplete = { heard += "complete $it" }
        }
        screen.typeCode("12345")
        screen.typeCode("6")
        assertEquals("check +7 912 345-67-89 123456 LOGIN", source.calls.last())
        assertEquals(listOf("change 12345", "change 123456", "complete 123456"), heard)
    }

    @Test
    fun `the resend link is the timer's style — 18 by 28, regular, only its colour is Brand`() {
        val screen = onCode()
        passSeconds(30)
        val step = screen.codeStep
        val regular = PersonalizationTheme.typeface(screen.context, emphasized = false)
        assertEquals(regular, step.resendLink.typeface)
        assertEquals(step.resendInfo.typeface, step.resendLink.typeface)
        step.resendLink.assertText(18, 28, R.color.personalization_brand_primary)
    }

    @Test
    fun `after ok the step stops — the timer stands, no focus, no keyboard`() {
        val screen = onCode()
        val keyboard = shadowOf(screen.context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
        idle()
        assertTrue(keyboard.isSoftInputVisible)
        screen.typeCode("123456")
        source.answer(Ok)

        assertFalse(keyboard.isSoftInputVisible)
        assertFalse(screen.codeField.editText.hasFocus())
        val timer = screen.codeStep.resendInfo.text.toString()
        passSeconds(5)
        assertEquals(timer, screen.codeStep.resendInfo.text.toString())
        // Shown again, it takes no focus either.
        screen.hide()
        screen.show()
        assertFalse(screen.codeField.editText.hasFocus())
    }

    @Test
    fun `the resend link takes the host's Brand Primary, not Text Link, and check-rosette stays Semantic Success`() {
        val brand = 0xFFE5007E.toInt()
        val (_, screen) = inWindow { activity ->
            PersonalizationLoginScreen(BrandContext(activity, brand)).apply {
                dispatcher = Dispatchers.Unconfined
                source = this@PersonalizationLoginScreenTest.source
            }
        }
        assertNotEquals(brand, PersonalizationTheme.color(screen.context, R.color.personalization_text_link))
        screen.phoneField.text = "+79123456789"
        screen.getCodeButton.performClick()
        source.answer(Ok)
        assertEquals(PersonalizationTheme.color(screen.context, R.color.personalization_semantic_success), screen.codeStep.iconView.tint)
        assertNotEquals(brand, screen.codeStep.iconView.tint)
        passSeconds(30)
        assertTrue(screen.codeStep.resendLink.isVisibleOnScreen())
        assertEquals(brand, screen.codeStep.resendLink.currentTextColor)
    }
}
