package com.personalization.ui.widgets

import android.app.Activity
import android.content.Context
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.personalization.SDK
import com.personalization.api.OnApiCallbackListener
import com.personalization.api.managers.SubscriptionsApi
import com.personalization.api.models.subscriptions.SubscriptionStatus
import com.personalization.api.models.subscriptions.SubscriptionsUpdateRequest
import com.personalization.core.BridgeApi
import com.personalization.core.CompletionListener
import com.personalization.core.SdkError
import com.personalization.core.SdkResult
import com.personalization.core.internal.Core
import com.personalization.popups.PopupsV3
import com.personalization.ui.components.PersonalizationButton
import com.personalization.ui.components.PersonalizationEmptyState
import com.personalization.ui.components.PersonalizationLink
import com.personalization.ui.components.PersonalizationLoader
import com.personalization.ui.components.PersonalizationToast
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The subscriptions screen on mocks: the switches read and write the flags of the table, Save sends only
 * what changed and only once at a time, a failed Save keeps the changes, «Unsubscribe from all», the
 * warning on the last service channel, the host's rows, a failed load with its retry, the screen code for
 * popups v3.
 */
@OptIn(BridgeApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PersonalizationSubscriptionsScreenTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var api: SubscriptionsApi
    private lateinit var popups: PopupsV3
    private lateinit var sdk: SDK

    private val checks = mutableListOf<CompletionListener<SubscriptionStatus>>()
    private val manages = mutableListOf<Pair<SubscriptionsUpdateRequest, CompletionListener<Unit>>>()
    private val screens = mutableListOf<String>()
    private val errors = mutableListOf<SdkError>()

    @Before
    fun setUp() {
        api = mockk(relaxed = true)
        every { api.check(any<CompletionListener<SubscriptionStatus>>()) } answers { checks += firstArg<CompletionListener<SubscriptionStatus>>() }
        every { api.manage(any(), any<CompletionListener<Unit>>()) } answers {
            manages += firstArg<SubscriptionsUpdateRequest>() to secondArg<CompletionListener<Unit>>()
        }
        popups = mockk(relaxed = true)
        every { popups.screenOpened(any()) } answers { screens += firstArg<String>() }
        sdk = mockk(relaxed = true)
        every { sdk.popups } returns popups
        every { sdk.deviceId } returns "device-a"
    }

    // --- The table: flags behind the switches -----------------------------------------------------------

    @Test
    fun `every flag goes to its own field of the request`() {
        SubscriptionFlag.values().forEach { flag ->
            val request = SubscriptionFlag.request(mapOf(flag to true))
            val given = requestFields(request).filterValues { it != null }
            assertEquals(flag.name, mapOf(camel(flag.name) to true), given)
        }
        assertEquals(24, SubscriptionFlag.values().size)
    }

    @Test
    fun `every flag is read from its own field of the status`() {
        SubscriptionFlag.values().forEach { flag ->
            val status = statusWith(camel(flag.name))
            assertEquals(flag.name, setOf(flag), SubscriptionFlag.of(status).filterValues { it }.keys)
        }
    }

    @Test
    fun `the switches and their flags are the table of the spec`() {
        assertEquals(listOf("emailTransactional"), names(SubscriptionToggle.EMAIL))
        assertEquals(listOf("smsTransactional"), names(SubscriptionToggle.SMS))
        assertEquals(listOf("mobilePushTransactional"), names(SubscriptionToggle.PUSH))
        assertEquals(listOf("emailBulk", "smsBulk", "mobilePushBulk"), names(SubscriptionToggle.MAILINGS))
        assertEquals(listOf("telegramBulk", "whatsappBulk", "maxBulk"), names(SubscriptionToggle.MESSENGERS))
        assertEquals(
            listOf("emailChain", "smsChain", "mobilePushChain", "telegramChain", "whatsappChain", "maxChain"),
            names(SubscriptionToggle.TRIGGERED)
        )
        assertEquals(
            listOf(PersonalizationSubscriptionSection.SERVICE, PersonalizationSubscriptionSection.SERVICE, PersonalizationSubscriptionSection.SERVICE, PersonalizationSubscriptionSection.PROMO, PersonalizationSubscriptionSection.PROMO, PersonalizationSubscriptionSection.OTHER),
            SubscriptionToggle.values().map { it.section }
        )
    }

    @Test
    fun `a switch of several flags is on when any of them is`() {
        val screen = loaded(SubscriptionStatus(smsBulk = true, maxBulk = true, whatsappChain = true))

        assertTrue(row(screen, SubscriptionToggle.MAILINGS).isChecked)
        assertTrue(row(screen, SubscriptionToggle.MESSENGERS).isChecked)
        assertTrue(row(screen, SubscriptionToggle.TRIGGERED).isChecked)
        assertFalse(row(screen, SubscriptionToggle.EMAIL).isChecked)
    }

    @Test
    fun `web push and wallet are behind no switch`() {
        val screen = loaded(SubscriptionStatus(webPushBulk = true, walletChain = true, webPushTransactional = true))

        SubscriptionToggle.values().forEach { assertFalse(it.name, row(screen, it).isChecked) }
    }

    // --- Save: only what changed -------------------------------------------------------------------------

    @Test
    fun `save is off without changes and goes back off when the change is undone`() {
        val screen = loaded(SubscriptionStatus(emailTransactional = true))
        assertFalse(screen.saveButton.isEnabled)

        tap(screen, SubscriptionToggle.EMAIL)
        assertTrue(screen.saveButton.isEnabled)

        tap(screen, SubscriptionToggle.EMAIL)
        assertFalse(screen.saveButton.isEnabled)
        screen.saveButton.performClick()
        assertTrue(manages.isEmpty())
    }

    @Test
    fun `the request carries only the flags that changed`() {
        val screen = loaded(SubscriptionStatus(emailTransactional = true, emailBulk = true, smsTransactional = true))

        tap(screen, SubscriptionToggle.EMAIL)
        tap(screen, SubscriptionToggle.MAILINGS)
        screen.saveButton.performClick()

        assertEquals(
            SubscriptionsUpdateRequest(emailTransactional = false, emailBulk = false),
            manages.single().first
        )
    }

    @Test
    fun `turning a switch of several flags on sets all of them`() {
        val screen = loaded(SubscriptionStatus(telegramBulk = true))

        tap(screen, SubscriptionToggle.MESSENGERS) // off
        tap(screen, SubscriptionToggle.MESSENGERS) // on: all three
        tap(screen, SubscriptionToggle.TRIGGERED)
        screen.saveButton.performClick()

        assertEquals(
            SubscriptionsUpdateRequest(
                whatsappBulk = true, maxBulk = true,
                emailChain = true, smsChain = true, mobilePushChain = true,
                telegramChain = true, whatsappChain = true, maxChain = true
            ),
            manages.single().first
        )
    }

    @Test
    fun `a second tap while saving sends nothing`() {
        val screen = loaded(SubscriptionStatus())
        tap(screen, SubscriptionToggle.SMS)

        screen.saveButton.performClick()
        screen.saveButton.performClick()
        screen.save()

        assertEquals(1, manages.size)
        assertTrue(screen.saving)
        assertFalse(screen.saveButton.isEnabled)
        assertTrue(saveLoader(screen).visibility == View.VISIBLE)
    }

    @Test
    fun `a saved change is what is loaded now, with the toast`() {
        val screen = loaded(SubscriptionStatus())
        tap(screen, SubscriptionToggle.SMS)
        screen.saveButton.performClick()

        manages.single().second.onComplete(SdkResult.Success(Unit))
        idle()

        assertFalse(screen.saving)
        assertFalse(screen.saveButton.isEnabled)
        assertTrue(row(screen, SubscriptionToggle.SMS).isChecked)
        assertEquals("Saved", toasts(screen).single())
        assertTrue(errors.isEmpty())

        // The next change is against the saved state.
        tap(screen, SubscriptionToggle.SMS)
        screen.saveButton.performClick()
        assertEquals(SubscriptionsUpdateRequest(smsTransactional = false), manages.last().first)
    }

    @Test
    fun `a failed save keeps the changes on screen, with onError and the toast`() {
        val screen = loaded(SubscriptionStatus(emailTransactional = true)) { saveErrorText = "Not saved" }
        tap(screen, SubscriptionToggle.PUSH)
        screen.saveButton.performClick()

        manages.single().second.onComplete(SdkResult.Failure(SdkError.Network))
        idle()

        assertEquals(listOf<SdkError>(SdkError.Network), errors)
        assertTrue(row(screen, SubscriptionToggle.PUSH).isChecked)
        assertTrue(screen.saveButton.isEnabled)
        assertFalse(saveLoader(screen).visibility == View.VISIBLE)
        assertEquals("Not saved", toasts(screen).single())

        screen.saveButton.performClick()
        assertEquals(2, manages.size)
        assertEquals(SubscriptionsUpdateRequest(mobilePushTransactional = true), manages.last().first)
    }

    @Test
    fun `the toasts stand at the top, with the kit's texts by default`() {
        val screen = loaded(SubscriptionStatus())
        assertEquals("Saved", screen.savedText)
        assertEquals("Could not save the changes. Try again.", screen.saveErrorText)

        tap(screen, SubscriptionToggle.SMS)
        screen.saveButton.performClick()
        manages.last().second.onComplete(SdkResult.Success(Unit))
        idle()
        assertEquals(listOf("Saved" to Gravity.TOP), toastPlaces(screen))

        tap(screen, SubscriptionToggle.SMS)
        screen.saveButton.performClick()
        manages.last().second.onComplete(SdkResult.Failure(SdkError.Network))
        idle()
        assertEquals(listOf("Could not save the changes. Try again." to Gravity.TOP), toastPlaces(screen))
    }

    @Test
    fun `a switch moved while saving stays a change after the save`() {
        val screen = loaded(SubscriptionStatus())
        tap(screen, SubscriptionToggle.SMS)
        screen.saveButton.performClick()
        tap(screen, SubscriptionToggle.EMAIL)

        manages.single().second.onComplete(SdkResult.Success(Unit))
        idle()

        assertTrue(screen.saveButton.isEnabled)
        screen.saveButton.performClick()
        assertEquals(SubscriptionsUpdateRequest(emailTransactional = true), manages.last().first)
    }

    // --- Unsubscribe from all ----------------------------------------------------------------------------

    @Test
    fun `unsubscribe from all turns off every mailing of every channel, not the service ones`() {
        val screen = loaded(
            SubscriptionStatus(
                emailTransactional = true, smsTransactional = true,
                emailBulk = true, telegramBulk = true, webPushBulk = true, walletBulk = true,
                smsChain = true, webPushChain = true, walletChain = true, maxChain = true
            )
        )

        screen.unsubscribeAll.performClick()

        assertFalse(row(screen, SubscriptionToggle.MAILINGS).isChecked)
        assertFalse(row(screen, SubscriptionToggle.MESSENGERS).isChecked)
        assertFalse(row(screen, SubscriptionToggle.TRIGGERED).isChecked)
        assertTrue(row(screen, SubscriptionToggle.EMAIL).isChecked)
        assertTrue(row(screen, SubscriptionToggle.SMS).isChecked)
        assertTrue(manages.isEmpty())
        assertFalse(screen.alert.visibility == View.VISIBLE)

        screen.saveButton.performClick()
        assertEquals(
            SubscriptionsUpdateRequest(
                emailBulk = false, telegramBulk = false, webPushBulk = false, walletBulk = false,
                smsChain = false, webPushChain = false, walletChain = false, maxChain = false
            ),
            manages.single().first
        )
    }

    @Test
    fun `unsubscribe from all with nothing to turn off changes nothing`() {
        val screen = loaded(SubscriptionStatus(emailTransactional = true))
        screen.unsubscribeAll.performClick()
        assertFalse(screen.saveButton.isEnabled)
        assertEquals("Unsubscribe from all mailings", screen.unsubscribeAll.text.toString())
    }

    // --- The warning on the last service channel ---------------------------------------------------------

    @Test
    fun `turning off the last service channel warns, and nothing else changes`() {
        val screen = loaded(SubscriptionStatus(emailTransactional = true, smsTransactional = true))

        tap(screen, SubscriptionToggle.EMAIL)
        assertFalse(screen.alert.visibility == View.VISIBLE)

        tap(screen, SubscriptionToggle.SMS)
        assertTrue(screen.alert.visibility == View.VISIBLE)
        assertEquals(
            "Keep at least one channel, or we will not be able to tell you about your delivery",
            screen.alert.text.toString()
        )
        // Only a warning: the switch stays off, Save goes.
        assertFalse(row(screen, SubscriptionToggle.SMS).isChecked)
        screen.saveButton.performClick()
        assertEquals(SubscriptionsUpdateRequest(emailTransactional = false, smsTransactional = false), manages.single().first)
    }

    @Test
    fun `the warning closes with its cross, or when a service channel is on again`() {
        val screen = loaded(SubscriptionStatus(mobilePushTransactional = true))
        tap(screen, SubscriptionToggle.PUSH)
        assertTrue(screen.alert.visibility == View.VISIBLE)

        tap(screen, SubscriptionToggle.EMAIL)
        assertFalse(screen.alert.visibility == View.VISIBLE)

        tap(screen, SubscriptionToggle.EMAIL)
        assertTrue(screen.alert.visibility == View.VISIBLE)
        screen.alert.descendants<ImageView>().single { it.isClickable }.performClick()
        assertFalse(screen.alert.visibility == View.VISIBLE)
    }

    @Test
    fun `turning off a promo switch does not warn`() {
        val screen = loaded(SubscriptionStatus(emailBulk = true))
        tap(screen, SubscriptionToggle.MAILINGS)
        assertFalse(screen.alert.visibility == View.VISIBLE)
    }

    @Test
    fun `a service row of the host keeps a channel on, and its own turning off warns`() {
        val screen = loaded(SubscriptionStatus(emailTransactional = true)) {
            customRows = listOf(PersonalizationSubscriptionRow("calls", PersonalizationSubscriptionSection.SERVICE, "Courier calls", value = true))
        }

        tap(screen, SubscriptionToggle.EMAIL)
        assertFalse(screen.alert.visibility == View.VISIBLE)

        screen.customRowViews.getValue("calls").performClick()
        assertTrue(screen.alert.visibility == View.VISIBLE)
    }

    // --- The host's rows ---------------------------------------------------------------------------------

    @Test
    fun `without a list there are no rows of the host`() {
        val screen = loaded(SubscriptionStatus())
        assertTrue(screen.customRowViews.isEmpty())
        assertEquals(SubscriptionToggle.values().size, screen.descendants<SubscriptionRowView>().size)
    }

    @Test
    fun `rows of the host stand after the kit's rows of their section`() {
        val screen = loaded(SubscriptionStatus()) {
            customRows = listOf(
                PersonalizationSubscriptionRow("calls", PersonalizationSubscriptionSection.SERVICE, "Courier calls"),
                PersonalizationSubscriptionRow("offers", PersonalizationSubscriptionSection.PROMO, "Calls with offers", "Once a month", value = true)
            )
        }

        val titles = screen.descendants<SubscriptionRowView>().map { it.title.toString() }
        assertEquals(
            listOf(
                "Email", "SMS", "Push notifications", "Courier calls",
                "Receive mailings", "Messengers (WhatsApp/Telegram)", "Calls with offers",
                "Triggered messages"
            ),
            titles
        )
        assertTrue(screen.customRowViews.getValue("offers").isChecked)
        assertFalse(screen.customRowViews.getValue("calls").isChecked)
    }

    @Test
    fun `only rows of the host changed — no request, onSaveCustom with the changes`() {
        val saved = mutableListOf<Map<String, Boolean>>()
        val screen = loaded(SubscriptionStatus()) {
            customRows = listOf(
                PersonalizationSubscriptionRow("calls", PersonalizationSubscriptionSection.SERVICE, "Courier calls"),
                PersonalizationSubscriptionRow("offers", PersonalizationSubscriptionSection.PROMO, "Calls with offers", value = true)
            )
            onSaveCustom = { saved += it }
        }

        screen.customRowViews.getValue("calls").performClick()
        assertTrue(screen.saveButton.isEnabled)
        screen.saveButton.performClick()

        assertTrue(manages.isEmpty())
        assertEquals(listOf(mapOf("calls" to true)), saved)
        assertFalse(screen.saveButton.isEnabled)
        assertEquals("Saved", toasts(screen).single())
    }

    @Test
    fun `rows of the host go to onSaveCustom together with manage, and stay saved when manage fails`() {
        val saved = mutableListOf<Map<String, Boolean>>()
        val screen = loaded(SubscriptionStatus()) {
            customRows = listOf(PersonalizationSubscriptionRow("offers", PersonalizationSubscriptionSection.PROMO, "Calls with offers", value = true))
            onSaveCustom = { saved += it }
        }
        screen.customRowViews.getValue("offers").performClick()
        tap(screen, SubscriptionToggle.SMS)

        screen.saveButton.performClick()
        assertEquals(listOf(mapOf("offers" to false)), saved)
        assertEquals(SubscriptionsUpdateRequest(smsTransactional = true), manages.single().first)
        assertTrue(toasts(screen).isEmpty())

        manages.single().second.onComplete(SdkResult.Failure(SdkError.Timeout))
        idle()
        assertTrue(screen.saveButton.isEnabled)
        assertFalse(screen.customRowViews.getValue("offers").isChecked)

        // Again: the flags only, the host already has its rows.
        screen.saveButton.performClick()
        manages.last().second.onComplete(SdkResult.Success(Unit))
        idle()
        assertEquals(1, saved.size)
        assertEquals(SubscriptionsUpdateRequest(smsTransactional = true), manages.last().first)
        assertFalse(screen.saveButton.isEnabled)
    }

    @Test
    fun `a later value of the host replaces the one saved through onSaveCustom`() {
        val calls = PersonalizationSubscriptionRow("calls", PersonalizationSubscriptionSection.PROMO, "Calls with offers")
        val screen = loaded(SubscriptionStatus()) {
            customRows = listOf(calls)
            onSaveCustom = { changes -> customRows = listOf(calls.copy(value = changes.getValue("calls"))) }
        }
        screen.customRowViews.getValue("calls").performClick()
        screen.saveButton.performClick()
        assertTrue(screen.customRowViews.getValue("calls").isChecked)

        // The host read its own backend again: the row is off there now.
        screen.customRows = listOf(calls.copy(value = false))

        assertFalse(screen.customRowViews.getValue("calls").isChecked)
        assertFalse(screen.saveButton.isEnabled)
        assertTrue(screen.form.customChanges().isEmpty())
    }

    @Test
    fun `unsubscribe from all turns off the host's rows of promo and other, not service ones`() {
        val saved = mutableListOf<Map<String, Boolean>>()
        val screen = loaded(SubscriptionStatus()) {
            customRows = listOf(
                PersonalizationSubscriptionRow("calls", PersonalizationSubscriptionSection.SERVICE, "Courier calls", value = true),
                PersonalizationSubscriptionRow("offers", PersonalizationSubscriptionSection.PROMO, "Calls with offers", value = true),
                PersonalizationSubscriptionRow("survey", PersonalizationSubscriptionSection.OTHER, "Surveys", value = true)
            )
            onSaveCustom = { saved += it }
        }

        screen.unsubscribeAll.performClick()
        screen.saveButton.performClick()

        assertTrue(manages.isEmpty())
        assertEquals(listOf(mapOf("offers" to false, "survey" to false)), saved)
        assertTrue(screen.customRowViews.getValue("calls").isChecked)
    }

    // --- Loading, its failure and the retry ----------------------------------------------------------------

    @Test
    fun `the loader shows until the first answer`() {
        val screen = shown()

        assertEquals(1, checks.size)
        assertTrue(loader(screen).visibility == View.VISIBLE)
        assertFalse(screen.saveButton.isShown)

        answer(SubscriptionStatus(emailTransactional = true))

        assertFalse(loader(screen).isShown)
        assertTrue(screen.saveButton.isShown)
        assertTrue(row(screen, SubscriptionToggle.EMAIL).isChecked)
    }

    @Test
    fun `a failed load is the error with its retry, and onError`() {
        val screen = shown()

        checks.last().onComplete(SdkResult.Failure(SdkError.Http(400)))
        idle()

        assertEquals(listOf<SdkError>(SdkError.Http(400)), errors)
        val error = screen.descendants<PersonalizationEmptyState>().single()
        assertTrue(error.isShown)
        assertEquals(PersonalizationSubscriptionsScreen.DEFAULT_ERROR_TEXT, error.text.toString())
        assertFalse(loader(screen).isShown)
        assertFalse(screen.saveButton.isShown)

        val retry = screen.descendants<PersonalizationButton>().single { it.text.toString() == "Retry" }
        retry.performClick()
        assertEquals(2, checks.size)
        assertTrue(loader(screen).isShown)
        assertFalse(error.isShown)

        answer(SubscriptionStatus(smsTransactional = true))
        assertTrue(screen.saveButton.isShown)
        assertTrue(row(screen, SubscriptionToggle.SMS).isChecked)
    }

    @Test
    @Suppress("DEPRECATION")
    fun `a device the server does not know is a new customer — every switch off, the screen works, Save as usual`() {
        val gets = mutableListOf<OnApiCallbackListener>()
        val managed = mutableListOf<HashMap<String, Boolean>>()
        every { sdk.getAsync(any(), any(), any()) } answers { gets += thirdArg<OnApiCallbackListener>() }
        every { sdk.manageSubscription(any(), any(), any<HashMap<String, Boolean>>(), any()) } answers {
            managed += thirdArg<HashMap<String, Boolean>>()
        }
        val screen = shown { sourceOf = { SubscriptionsSource.legacy(it) } }

        gets.single().onError(400, """{"status":"error","message":"Client not found"}""")
        idle()

        assertTrue(errors.isEmpty())
        assertFalse(screen.descendants<PersonalizationEmptyState>().single().isShown)
        assertFalse(loader(screen).isShown)
        assertTrue(screen.saveButton.isShown)
        assertFalse(screen.saveButton.isEnabled)
        SubscriptionToggle.values().forEach { assertFalse(it.name, row(screen, it).isChecked) }

        tap(screen, SubscriptionToggle.MAILINGS)
        screen.saveButton.performClick()
        assertEquals(listOf(hashMapOf("email_bulk" to true, "sms_bulk" to true, "mobile_push_bulk" to true)), managed)
    }

    @Test
    @Suppress("DEPRECATION")
    fun `another 400 of check is the error with its retry`() {
        val gets = mutableListOf<OnApiCallbackListener>()
        every { sdk.getAsync(any(), any(), any()) } answers { gets += thirdArg<OnApiCallbackListener>() }
        val screen = shown { sourceOf = { SubscriptionsSource.legacy(it) } }

        gets.single().onError(400, """{"status":"error","message":"Shop not found"}""")
        idle()

        assertEquals(listOf<SdkError>(SdkError.Http(400)), errors)
        assertTrue(screen.descendants<PersonalizationEmptyState>().single().isShown)
        assertFalse(screen.saveButton.isShown)
        screen.descendants<PersonalizationButton>().single { it.text.toString() == "Retry" }.performClick()
        assertEquals(2, gets.size)
    }

    @Test
    fun `a showing after the first asks nothing, and the changes stay`() {
        val screen = loaded(SubscriptionStatus())
        tap(screen, SubscriptionToggle.EMAIL)
        val parent = screen.parent as View

        parent.visibility = View.GONE
        parent.visibility = View.VISIBLE

        assertEquals(1, checks.size)
        assertEquals(listOf("subscriptions", "subscriptions"), screens)
        assertTrue(row(screen, SubscriptionToggle.EMAIL).isChecked)
        assertTrue(screen.saveButton.isEnabled)
    }

    @Test
    fun `a showing after a failed first load asks again`() {
        val screen = shown()
        checks.last().onComplete(SdkResult.Failure(SdkError.Timeout))
        idle()
        val parent = screen.parent as View

        parent.visibility = View.GONE
        parent.visibility = View.VISIBLE

        assertEquals(2, checks.size)
        assertTrue(loader(screen).isShown)
    }

    @Test
    @Suppress("DEPRECATION")
    fun `an SDK not initialized yet is a failed load with notInitialized, not a crash, the next showing asks again`() {
        every { sdk.core } returns null
        // What the legacy requests of an instance before initialize do: its request funnel is not there.
        every { sdk.getAsync(any(), any(), any()) } throws UninitializedPropertyAccessException("sendNetworkMethodUseCase")
        val screen = shown { sourceOf = { SubscriptionsSource.of(it) } }

        assertEquals(listOf<SdkError>(SdkError.NotInitialized), errors)
        assertTrue(screen.descendants<PersonalizationEmptyState>().single().isShown)
        assertFalse(loader(screen).isShown)
        assertFalse(screen.saveButton.isShown)

        // initialize() went, on the legacy core.
        val gets = mutableListOf<OnApiCallbackListener>()
        every { sdk.core } returns mockk<Core> { every { isV2 } returns false }
        every { sdk.getAsync(any(), any(), any()) } answers { gets += thirdArg<OnApiCallbackListener>() }
        showAgain(screen)

        assertEquals(1, gets.size)
        assertTrue(loader(screen).isShown)
        gets.single().onSuccess(JSONObject().put("email_transactional", true))
        idle()
        assertTrue(screen.saveButton.isShown)
        assertTrue(row(screen, SubscriptionToggle.EMAIL).isChecked)
        assertEquals(1, errors.size)
    }

    @Test
    fun `a retry with an SDK not initialized yet fails again, without a crash`() {
        every { sdk.core } returns null
        val screen = shown { sourceOf = { SubscriptionsSource.of(it) } }

        screen.descendants<PersonalizationButton>().single { it.text.toString() == "Retry" }.performClick()

        assertEquals(listOf<SdkError>(SdkError.NotInitialized, SdkError.NotInitialized), errors)
        assertTrue(screen.descendants<PersonalizationEmptyState>().single().isShown)
    }

    @Test
    fun `a showing for another customer loads again and drops the unsaved changes`() {
        val screen = loaded(SubscriptionStatus(emailTransactional = true)) {
            customRows = listOf(PersonalizationSubscriptionRow("calls", PersonalizationSubscriptionSection.PROMO, "Calls with offers"))
        }
        tap(screen, SubscriptionToggle.SMS)
        screen.customRowViews.getValue("calls").performClick()
        assertTrue(screen.saveButton.isEnabled)

        // deleteUserCredentials(): the did is gone until /init gives the next one.
        every { sdk.deviceId } returns null
        showAgain(screen)

        assertEquals(2, checks.size)
        assertTrue(loader(screen).isShown)
        assertFalse(screen.saveButton.isShown)

        every { sdk.deviceId } returns "device-b"
        answer(SubscriptionStatus(mobilePushTransactional = true))

        assertFalse(row(screen, SubscriptionToggle.EMAIL).isChecked)
        assertFalse(row(screen, SubscriptionToggle.SMS).isChecked)
        assertTrue(row(screen, SubscriptionToggle.PUSH).isChecked)
        assertFalse(screen.customRowViews.getValue("calls").isChecked)
        assertFalse(screen.saveButton.isEnabled)

        // The same customer again: nothing more is asked.
        showAgain(screen)
        assertEquals(2, checks.size)
    }

    @Test
    fun `a new did at a showing loads again, its changes gone`() {
        val screen = loaded(SubscriptionStatus())
        tap(screen, SubscriptionToggle.SMS)

        every { sdk.deviceId } returns "device-b"
        showAgain(screen)
        answer(SubscriptionStatus())

        assertEquals(2, checks.size)
        assertFalse(row(screen, SubscriptionToggle.SMS).isChecked)
        assertFalse(screen.saveButton.isEnabled)
    }

    @Test
    fun `the answers on their way for the previous customer are not taken`() {
        val screen = loaded(SubscriptionStatus())
        tap(screen, SubscriptionToggle.SMS)
        screen.saveButton.performClick()
        assertTrue(screen.saving)

        every { sdk.deviceId } returns "device-b"
        showAgain(screen)
        assertEquals("a save on its way does not hold the new load", 2, checks.size)

        manages.single().second.onComplete(SdkResult.Success(Unit))
        idle()
        assertFalse(screen.saveButton.isShown)
        assertTrue(toasts(screen).isEmpty())

        answer(SubscriptionStatus())
        assertFalse(row(screen, SubscriptionToggle.SMS).isChecked)
        assertFalse(screen.saveButton.isEnabled)
        assertFalse(screen.saving)
    }

    @Test
    fun `a retry over loaded subscriptions keeps the customer's changes`() {
        val screen = loaded(SubscriptionStatus())
        tap(screen, SubscriptionToggle.SMS)

        screen.retry()
        answer(SubscriptionStatus(emailTransactional = true))

        assertTrue(row(screen, SubscriptionToggle.SMS).isChecked)
        assertFalse(row(screen, SubscriptionToggle.EMAIL).isChecked)
        assertEquals(2, checks.size)
    }

    // --- Links and contacts --------------------------------------------------------------------------

    @Test
    fun `links and contacts are there only when given`() {
        val screen = loaded(SubscriptionStatus())
        val links = screen.descendants<PersonalizationLink>().filter { it.isShown }
        assertEquals(listOf("Unsubscribe from all mailings"), links.map { it.text.toString() })
        assertTrue(screen.descendants<TextView>().none { it.isShown && it.text.toString() == "Contacts:" })
    }

    @Test
    fun `a link goes to onLinkClick, the contact to onContactClick`() {
        val urls = mutableListOf<String>()
        val contactTaps = mutableListOf<String>()
        val screen = loaded(SubscriptionStatus()) {
            links = listOf(PersonalizationSubscriptionLink("Mailing rules", "https://example.com/rules"), PersonalizationSubscriptionLink("Privacy policy", "https://example.com/privacy"))
            contacts = "support@example.com"
            onLinkClick = { urls += it }
            onContactClick = { contactTaps += it }
        }

        screen.descendants<PersonalizationLink>().single { it.text.toString() == "Privacy policy" }.performClick()
        screen.descendants<PersonalizationLink>().single { it.text.toString() == "support@example.com" }.performClick()

        assertEquals(listOf("https://example.com/privacy"), urls)
        assertEquals(listOf("support@example.com"), contactTaps)
        assertTrue(screen.descendants<TextView>().any { it.isShown && it.text.toString() == "Contacts:" })
    }

    // --- Screen code for popups v3 ----------------------------------------------------------------

    @Test
    fun `every showing reports the screen code`() {
        val screen = shown()
        assertEquals(listOf("subscriptions"), screens)

        val parent = screen.parent as View
        parent.visibility = View.GONE
        parent.visibility = View.VISIBLE
        assertEquals(listOf("subscriptions", "subscriptions"), screens)
    }

    @Test
    fun `a screen code of the host, or none`() {
        shown { screenName = "mailings" }
        assertEquals(listOf("mailings"), screens)

        screens.clear()
        shown { screenName = null }
        assertTrue(screens.isEmpty())
        verify(exactly = 1) { popups.screenOpened(any()) }
    }

    @Test
    fun `a screen not on screen reports nothing and asks nothing`() {
        PersonalizationSubscriptionsScreen(context).apply {
            sourceOf = { SubscriptionsSource.namespace(api) }
            attach(sdk)
        }
        assertTrue(screens.isEmpty())
        assertTrue(checks.isEmpty())
    }

    @Test
    fun `the texts of the kit are English by default and the host's when given`() {
        val screen = loaded(SubscriptionStatus()) {
            titleText = "Подписки"
            emailText = "Почта"
            saveText = "Сохранить изменения"
        }
        assertEquals("Подписки", screen.title.text.toString())
        assertEquals("Почта", row(screen, SubscriptionToggle.EMAIL).title.toString())
        assertEquals("Сохранить изменения", screen.saveButton.text.toString())
        assertEquals("SMS", row(screen, SubscriptionToggle.SMS).title.toString())
    }

    // --- Helpers ----------------------------------------------------------------------------------------

    /** The screen in an activity's window, attached to [sdk]. */
    private fun shown(configure: PersonalizationSubscriptionsScreen.() -> Unit = {}): PersonalizationSubscriptionsScreen {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val screen = PersonalizationSubscriptionsScreen(activity).apply {
            sourceOf = { SubscriptionsSource.namespace(api) }
            onError = { errors += it }
            configure()
            attach(sdk)
        }
        activity.setContentView(FrameLayout(activity).apply {
            addView(screen, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        })
        idle()
        return screen
    }

    /** The screen shown with [status] as the answer of its first `check`. */
    private fun loaded(
        status: SubscriptionStatus,
        configure: PersonalizationSubscriptionsScreen.() -> Unit = {}
    ): PersonalizationSubscriptionsScreen {
        val screen = shown(configure)
        answer(status)
        return screen
    }

    private fun answer(status: SubscriptionStatus) {
        checks.last().onComplete(SdkResult.Success(status))
        idle()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /** Another screen covers this one and goes: a new showing. */
    private fun showAgain(screen: PersonalizationSubscriptionsScreen) {
        val parent = screen.parent as View
        parent.visibility = View.GONE
        parent.visibility = View.VISIBLE
        idle()
    }

    private fun row(screen: PersonalizationSubscriptionsScreen, toggle: SubscriptionToggle) = screen.rows.getValue(toggle)

    /** A tap on the row of [toggle]: the row passes it to its switch. */
    private fun tap(screen: PersonalizationSubscriptionsScreen, toggle: SubscriptionToggle) {
        row(screen, toggle).performClick()
    }

    private fun loader(screen: PersonalizationSubscriptionsScreen) =
        screen.descendants<PersonalizationLoader>().first { !it.isInside(screen.saveButton.parent as View) }

    private fun saveLoader(screen: PersonalizationSubscriptionsScreen) =
        (screen.saveButton.parent as ViewGroup).descendants<PersonalizationLoader>().single()

    private fun toasts(screen: View): List<String> =
        screen.rootView.descendants<PersonalizationToast>().map { it.text.toString() }

    /** The toasts on screen with their vertical place: [Gravity.TOP] or [Gravity.BOTTOM]. */
    private fun toastPlaces(screen: View): List<Pair<String, Int>> =
        screen.rootView.descendants<PersonalizationToast>().map { toast ->
            toast.text.toString() to ((toast.layoutParams as FrameLayout.LayoutParams).gravity and Gravity.VERTICAL_GRAVITY_MASK)
        }

    private fun names(toggle: SubscriptionToggle) = toggle.flags.map { camel(it.name) }

    /** `MOBILE_PUSH_BULK` → `mobilePushBulk`. */
    private fun camel(name: String): String = name.lowercase().split('_')
        .mapIndexed { index, part -> if (index == 0) part else part.replaceFirstChar { it.uppercase() } }
        .joinToString("")

    private fun requestFields(request: SubscriptionsUpdateRequest): Map<String, Any?> =
        SubscriptionsUpdateRequest::class.java.declaredFields
            .filter { it.type == java.lang.Boolean::class.java }
            .associate { field -> field.isAccessible = true; field.name to field.get(request) }

    /** A status with only the flag [name] on. */
    private fun statusWith(name: String): SubscriptionStatus {
        val status = SubscriptionStatus()
        val field = SubscriptionStatus::class.java.getDeclaredField(name)
        field.isAccessible = true
        field.setBoolean(status, true)
        return status
    }

    private fun View.isInside(ancestor: View): Boolean {
        var parent = parent
        while (parent != null) {
            if (parent === ancestor) return true
            parent = parent.parent
        }
        return false
    }

    private inline fun <reified T : View> View.descendants(): List<T> = collect(this, T::class.java)

    private fun <T : View> collect(root: View, type: Class<T>): List<T> = when {
        type.isInstance(root) && root !is ViewGroup -> listOf(type.cast(root)!!)
        root is ViewGroup -> (if (type.isInstance(root)) listOf(type.cast(root)!!) else emptyList()) +
            (0 until root.childCount).flatMap { collect(root.getChildAt(it), type) }
        else -> emptyList()
    }
}
