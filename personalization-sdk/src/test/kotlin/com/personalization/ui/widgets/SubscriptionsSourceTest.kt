package com.personalization.ui.widgets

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
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Where the subscriptions screen reads and writes: the namespace on the new core, and on the legacy core, where
 * an app lives, the same `subscriptions/check` and `subscriptions/manage` as the instance's legacy requests;
 * there the server's «Client not found» is a new customer with every flag off.
 */
@OptIn(BridgeApi::class)
@Suppress("DEPRECATION")
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class SubscriptionsSourceTest {

    private lateinit var sdk: SDK
    private lateinit var api: SubscriptionsApi
    private val gets = mutableListOf<Triple<String, JSONObject, OnApiCallbackListener?>>()
    private val manages = mutableListOf<Pair<HashMap<String, Boolean>, OnApiCallbackListener?>>()

    @Before
    fun setUp() {
        api = mockk(relaxed = true)
        sdk = mockk(relaxed = true)
        every { sdk.subscriptions } returns api
        every { sdk.getAsync(any(), any(), any()) } answers { gets += Triple(firstArg(), secondArg(), thirdArg()) }
        every { sdk.manageSubscription(any(), any(), any<HashMap<String, Boolean>>(), any()) } answers {
            manages += thirdArg<HashMap<String, Boolean>>() to arg<OnApiCallbackListener?>(3)
        }
    }

    @Test
    fun `the new core reads and writes through the namespace`() {
        core(v2 = true)
        val results = mutableListOf<Any>()
        val checks = mutableListOf<CompletionListener<SubscriptionStatus>>()
        every { api.check(any<CompletionListener<SubscriptionStatus>>()) } answers { checks += firstArg<CompletionListener<SubscriptionStatus>>() }

        val source = SubscriptionsSource.of(sdk)
        source.check { results += it }
        checks.single().onComplete(SdkResult.Success(SubscriptionStatus(smsBulk = true)))
        source.manage(mapOf(SubscriptionFlag.SMS_BULK to false)) { results += it }

        verify { api.manage(SubscriptionsUpdateRequest(smsBulk = false), any<CompletionListener<Unit>>()) }
        assertEquals(listOf<Any>(SdkResult.Success(SubscriptionStatus(smsBulk = true))), results)
        assertEquals(0, gets.size + manages.size)
    }

    @Test
    fun `the legacy core asks subscriptions check by the instance's request`() {
        core(v2 = false)
        val results = mutableListOf<SdkResult<SubscriptionStatus>>()

        SubscriptionsSource.of(sdk).check { results += it }

        val (path, params, listener) = gets.single()
        assertEquals("subscriptions/check", path)
        assertEquals(0, params.length())
        listener!!.onSuccess(JSONObject().put("email_transactional", true).put("web_push_chain", true).put("wallet_bulk", false))
        assertEquals(
            listOf<SdkResult<SubscriptionStatus>>(SdkResult.Success(SubscriptionStatus(emailTransactional = true, webPushChain = true))),
            results
        )
        verify(exactly = 0) { api.check(any<CompletionListener<SubscriptionStatus>>()) }
    }

    @Test
    fun `the legacy check fails as the namespace does`() {
        core(v2 = false)
        val results = mutableListOf<SdkResult<SubscriptionStatus>>()
        val source = SubscriptionsSource.of(sdk)

        source.check { results += it }
        gets.last().third!!.onError(400, "body")
        source.check { results += it }
        gets.last().third!!.onSuccess(JSONArray())

        assertEquals(
            listOf<SdkResult<SubscriptionStatus>>(SdkResult.Failure(SdkError.Http(400)), SdkResult.Failure(SdkError.Decoding)),
            results
        )
    }

    @Test
    fun `the legacy check takes the server's «Client not found» for a new customer with every flag off`() {
        core(v2 = false)
        val results = mutableListOf<SdkResult<SubscriptionStatus>>()

        SubscriptionsSource.of(sdk).check { results += it }
        gets.single().third!!.onError(400, """{"status":"error","message":"Client not found"}""")

        val status = (results.single() as SdkResult.Success).value
        assertEquals(SubscriptionStatus(), status)
        assertFalse(status.exists)
        assertTrue(SubscriptionFlag.of(status).values.none { it })
    }

    @Test
    fun `any other failure of the legacy check stays an error`() {
        core(v2 = false)
        val results = mutableListOf<SdkResult<SubscriptionStatus>>()
        val source = SubscriptionsSource.of(sdk)
        val failures = listOf(
            400 to """{"status":"error","message":"Shop not found"}""",
            400 to """{"status":"error","message":"client not found"}""",
            400 to """{"status":"error","error":"Client not found"}""",
            400 to "Client not found",
            400 to """["Client not found"]""",
            400 to null,
            404 to """{"status":"error","message":"Client not found"}""",
            500 to """{"status":"error","message":"Client not found"}""",
            -1 to "Client not found",
        )

        failures.forEach { (code, body) ->
            source.check { results += it }
            gets.last().third!!.onError(code, body)
        }

        assertEquals(
            listOf(
                SdkError.Http(400), SdkError.Http(400), SdkError.Http(400), SdkError.Http(400), SdkError.Http(400),
                SdkError.Http(400), SdkError.Http(404), SdkError.Http(500), SdkError.Network
            ),
            results.map { (it as SdkResult.Failure).error }
        )
    }

    @Test
    fun `«Client not found» is the status 400 and the message, exactly`() {
        assertTrue(SubscriptionsSource.isClientNotFound(400, """{"status":"error","message":"Client not found"}"""))
        assertTrue(SubscriptionsSource.isClientNotFound(400, """{"message":"Client not found"}"""))
        assertFalse(SubscriptionsSource.isClientNotFound(400, """{"status":"error","message":"Client not found."}"""))
        assertFalse(SubscriptionsSource.isClientNotFound(400, """{"status":"error","message":"Client not found","x":"""))
        assertFalse(SubscriptionsSource.isClientNotFound(400, ""))
        assertFalse(SubscriptionsSource.isClientNotFound(422, """{"status":"error","message":"Client not found"}"""))
    }

    @Test
    fun `the legacy core manages the changed flags by their API names, without a contact`() {
        core(v2 = false)
        val results = mutableListOf<SdkResult<Unit>>()
        val source = SubscriptionsSource.of(sdk)

        source.manage(mapOf(SubscriptionFlag.MOBILE_PUSH_TRANSACTIONAL to true, SubscriptionFlag.WEB_PUSH_BULK to false)) { results += it }

        val (flags, listener) = manages.single()
        assertEquals(hashMapOf("mobile_push_transactional" to true, "web_push_bulk" to false), flags)
        verify { sdk.manageSubscription(null, null, any<HashMap<String, Boolean>>(), any()) }
        listener!!.onSuccess(JSONObject())
        source.manage(mapOf(SubscriptionFlag.SMS_CHAIN to true)) { results += it }
        manages.last().second!!.onError(-1, null)

        assertEquals(listOf(SdkResult.Success(Unit), SdkResult.Failure(SdkError.Network)), results)
        verify(exactly = 0) { api.manage(any(), any<CompletionListener<Unit>>()) }
    }

    @Test
    fun `an instance not initialized yet fails both calls with notInitialized, without a request`() {
        every { sdk.core } returns null
        // What the legacy requests of an instance before initialize do: its request funnel is not there.
        every { sdk.getAsync(any(), any(), any()) } throws UninitializedPropertyAccessException("sendNetworkMethodUseCase")
        val checked = mutableListOf<SdkResult<SubscriptionStatus>>()
        val managed = mutableListOf<SdkResult<Unit>>()
        val source = SubscriptionsSource.of(sdk)

        source.check { checked += it }
        source.manage(mapOf(SubscriptionFlag.SMS_CHAIN to true)) { managed += it }

        assertEquals(listOf<SdkResult<SubscriptionStatus>>(SdkResult.Failure(SdkError.NotInitialized)), checked)
        assertEquals(listOf<SdkResult<Unit>>(SdkResult.Failure(SdkError.NotInitialized)), managed)
        verify(exactly = 0) { sdk.getAsync(any(), any(), any()) }
        verify(exactly = 0) { sdk.manageSubscription(any(), any(), any<HashMap<String, Boolean>>(), any()) }
        verify(exactly = 0) { api.check(any<CompletionListener<SubscriptionStatus>>()) }
    }

    @Test
    fun `every flag's key is its name in the API`() {
        assertEquals("email_bulk", SubscriptionFlag.EMAIL_BULK.key)
        assertEquals("mobile_push_transactional", SubscriptionFlag.MOBILE_PUSH_TRANSACTIONAL.key)
        assertEquals("web_push_chain", SubscriptionFlag.WEB_PUSH_CHAIN.key)
        assertEquals("wallet_bulk", SubscriptionFlag.WALLET_BULK.key)
    }

    private fun core(v2: Boolean) {
        every { sdk.core } returns mockk<Core> { every { isV2 } returns v2 }
    }
}
