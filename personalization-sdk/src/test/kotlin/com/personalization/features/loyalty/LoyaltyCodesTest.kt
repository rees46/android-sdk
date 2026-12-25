package com.personalization.features.loyalty

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.test.core.app.ApplicationProvider
import com.personalization.LogLevel
import com.personalization.NetworkLogger
import com.personalization.PreferencesPartition
import com.personalization.Rees46
import com.personalization.Rees46Config
import com.personalization.SDK
import com.personalization.SdkLogHandler
import com.personalization.SdkLogMessage
import com.personalization.SdkRegistry
import com.personalization.core.BridgeApi
import com.personalization.core.SdkError
import com.personalization.core.SdkException
import com.personalization.core.SdkResult
import com.personalization.core.SdkState
import com.personalization.core.internal.CoreSelection
import com.personalization.core.internal.DeviceStorage
import com.personalization.core.internal.LegacyCore
import com.personalization.core.internal.QueueStore
import com.personalization.core.internal.ShopStorage
import com.personalization.core.internal.StorageLayout
import com.personalization.core.internal.TrackingThreads
import com.personalization.logs.SdkLogs
import com.personalization.ui.widgets.PersonalizationAuthPurpose
import com.personalization.ui.widgets.PersonalizationAuthResult
import com.personalization.ui.widgets.PersonalizationLoyaltyAuthSource
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * The one-time codes of the loyalty program — `loyalty/otp/send` and `loyalty/otp/check` — on both cores, against a
 * local mock server: the namespace of the new core (`sdk.loyalty`), the old [com.personalization.api.managers.LoyaltyManager]
 * on the legacy core and on the new one, and the kit's [PersonalizationLoyaltyAuthSource] over them. The request
 * carries `shop_id` and the secret; the secret, the phone and the code never reach the SDK's log, and the app's
 * network logger gets the secret hidden.
 */
@OptIn(BridgeApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class LoyaltyCodesTest {

    private lateinit var context: Context
    private val server = MockWebServer()
    private val requests = LinkedBlockingQueue<RecordedRequest>()
    private val logged = CopyOnWriteArrayList<SdkLogMessage>()
    private val networkLogged = CopyOnWriteArrayList<String>()
    private val defaultExecutor = SdkLogs.handlerExecutor
    private val threads = TrackingThreads()

    /** The answers by path; `/init` answers with a `did`, any other path without one with `{}`. */
    private val answers = ConcurrentHashMap<String, MockResponse>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        CoreSelection.reset()
        SdkRegistry.reset()
        Rees46.reset()
        SdkLogs.reset()
        QueueStore.reset()
        SdkLogs.handlerExecutor = Executor { it.run() }
        SdkLogs.handler = SdkLogHandler { logged += it }
        SDK.networkLogger = NetworkLogger { method, url, body, code, response, _, error ->
            networkLogged += listOf(method, url, body, code.toString(), response, error).joinToString(" ")
        }
        context.getSharedPreferences(StorageLayout(SHOP, null).partitionName, Context.MODE_PRIVATE).edit().clear().commit()
        listOf(PreferencesPartition.LEGACY_KEY, DeviceStorage.NAME).forEach {
            context.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().commit()
        }
        File(context.noBackupFilesDir, ShopStorage.ROOT_DIRECTORY).deleteRecursively()
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val capabilities = ShadowNetworkCapabilities.newInstance()
        shadowOf(capabilities).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadowOf(manager).setNetworkCapabilities(manager.activeNetwork, capabilities)
        LegacyCore.threads = threads
        answer(SEND, 200, SUCCESS)
        answer(CHECK, 200, SUCCESS)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.requestUrl?.encodedPath?.removePrefix("/") ?: return MockResponse().setResponseCode(400)
                if (path == "init") return MockResponse().setBody("""{"did":"D1","seance":"S1"}""")
                if (path.startsWith("loyalty/")) requests += request
                return answers[path] ?: MockResponse().setBody("{}")
            }
        }
        server.start()
    }

    @After
    fun tearDown() {
        SdkRegistry.all().forEach { it.release() }
        server.shutdown()
        SDK.networkLogger = null
        LegacyCore.threads = LegacyCore.DEFAULT_THREADS
        CoreSelection.reset()
        SdkRegistry.reset()
        Rees46.reset()
        SdkLogs.reset()
        SdkLogs.handlerExecutor = defaultExecutor
    }

    private fun answer(path: String, status: Int, body: String) {
        answers[path] = MockResponse().setResponseCode(status).setBody(body)
    }

    private fun config() = Rees46Config(
        shopId = SHOP,
        apiDomain = server.url("/").toString().trimEnd('/'),
        autoSendPushToken = false,
        logLevel = LogLevel.DEBUG,
    )

    private fun ready(sdk: SDK): SDK {
        runBlocking { withTimeout(5_000) { sdk.instanceState.changes.first { it == SdkState.READY } } }
        return sdk
    }

    private fun bridge(): SDK = ready(Rees46.initializeBridge(context, config()))

    private fun legacy(): SDK = ready(Rees46.initialize(context, config(), false))

    private fun <T> result(block: suspend () -> T): SdkResult<T> = try {
        SdkResult.Success(runBlocking { withTimeout(10_000) { block() } })
    } catch (e: SdkException) {
        SdkResult.Failure(e.error)
    }

    /** The requests of the loyalty program the server got, once the calls so far had time to arrive; the start's own requests are not among them. */
    private fun sent(): List<RecordedRequest> {
        threads.awaitIdle()
        Thread.sleep(200)
        return generateSequence { requests.poll() }.toList()
    }

    private fun RecordedRequest.query(): Map<String, String?> =
        requestUrl!!.queryParameterNames.associateWith { requestUrl!!.queryParameter(it) }

    private fun RecordedRequest.json(): Map<String, Any?> = JSONObject(body.readUtf8()).let { body ->
        body.keys().asSequence().associateWith { body.get(it) }
    }

    /** What the old manager's callbacks heard, once: `ok`, `true` / `false`, or `error <code> <msg>`. */
    private fun legacyCall(call: (onSuccess: (Any) -> Unit, onError: (Int, String?) -> Unit) -> Unit): String {
        val heard = CopyOnWriteArrayList<String>()
        val done = CountDownLatch(1)
        call({ value -> heard += value.toString(); done.countDown() }, { code, msg -> heard += "error $code $msg"; done.countDown() })
        assertTrue("no answer", done.await(10, TimeUnit.SECONDS))
        threads.awaitIdle()
        return heard.single()
    }

    /** Neither the SDK's log nor the app's network logger has the secret; the log has neither the phone nor the code. */
    private fun assertNothingPrivateLogged() {
        assertTrue(logged.isNotEmpty())
        logged.forEach { message ->
            val line = message.toString() + message.context.values.joinToString()
            listOf(SECRET, PHONE_DIGITS, "555-01-23", CODE).forEach { assertFalse("$it in $line", line.contains(it)) }
        }
        assertTrue(networkLogged.isNotEmpty())
        networkLogged.forEach { assertFalse(it, it.contains(SECRET)) }
    }

    // region The namespace

    @Test
    fun `sendCode posts loyalty otp send with the secret, the phone as it is and the event, and no field of the device`() {
        val sdk = bridge()

        assertEquals(SdkResult.Success(Unit), result { sdk.loyalty.sendCode(SECRET, PHONE, "login") })

        val request = sent().single()
        assertEquals("POST", request.method)
        assertEquals("/$SEND", request.requestUrl!!.encodedPath)
        assertEquals(mapOf("shop_id" to SHOP, "shop_secret" to SECRET, "identifier" to PHONE, "event" to "login"), request.json())
        assertNothingPrivateLogged()
        assertTrue(networkLogged.toString(), networkLogged.any { "\"shop_secret\":\"<hidden>\"" in it })
    }

    @Test
    fun `checkCode asks loyalty otp check with the code — true for the server's success, false for its wrong code`() {
        val sdk = bridge()

        assertEquals(SdkResult.Success(true), result { sdk.loyalty.checkCode(SECRET, PHONE, "registration", CODE) })
        val request = sent().single()
        assertEquals("GET", request.method)
        assertEquals("/$CHECK", request.requestUrl!!.encodedPath)
        assertEquals(
            mapOf("shop_id" to SHOP, "shop_secret" to SECRET, "identifier" to PHONE, "event" to "registration", "code" to CODE),
            request.query(),
        )

        answer(CHECK, 400, WRONG_CODE)
        assertEquals(SdkResult.Success(false), result { sdk.loyalty.checkCode(SECRET, PHONE, "registration", CODE) })
        assertNothingPrivateLogged()
        assertTrue(networkLogged.toString(), networkLogged.any { "shop_secret=%3Chidden%3E" in it })
    }

    @Test
    fun `another 400, a 403 and a 2xx error are the call's failures`() {
        val sdk = bridge()

        answer(SEND, 400, NO_CAMPAIGN)
        assertEquals(SdkResult.Failure(SdkError.Http(400)), result { sdk.loyalty.sendCode(SECRET, PHONE, "login") })
        answer(SEND, 403, "")
        assertEquals(SdkResult.Failure(SdkError.Http(403)), result { sdk.loyalty.sendCode(SECRET, PHONE, "login") })
        answer(CHECK, 400, NO_IDENTIFIER)
        assertEquals(SdkResult.Failure(SdkError.Http(400)), result { sdk.loyalty.checkCode(SECRET, PHONE, "login", CODE) })
        answer(CHECK, 403, "")
        assertEquals(SdkResult.Failure(SdkError.Http(403)), result { sdk.loyalty.checkCode(SECRET, PHONE, "login", CODE) })
        answer(CHECK, 200, """{"status":"error","message":"Value of `code` is not correct"}""")
        assertEquals(SdkResult.Failure(SdkError.Decoding), result { sdk.loyalty.checkCode(SECRET, PHONE, "login", CODE) })
        // A 404 that says the same is not the wrong code: only a 400 is.
        answer(CHECK, 404, WRONG_CODE)
        assertEquals(SdkResult.Failure(SdkError.Http(404)), result { sdk.loyalty.checkCode(SECRET, PHONE, "login", CODE) })
        assertNothingPrivateLogged()
    }

    @Test
    fun `on the legacy core the namespace fails with notInitialized and sends nothing`() {
        val sdk = legacy()
        sent()

        assertEquals(SdkResult.Failure(SdkError.NotInitialized), result { sdk.loyalty.sendCode(SECRET, PHONE, "login") })
        assertEquals(SdkResult.Failure(SdkError.NotInitialized), result { sdk.loyalty.checkCode(SECRET, PHONE, "login", CODE) })
        assertEquals(emptyList<RecordedRequest>(), sent())
    }

    // endregion

    // region The old manager

    @Test
    fun `the old manager sends and checks the code on the legacy core, the wrong code being false`() {
        val sdk = legacy()

        assertEquals("ok", legacyCall { ok, error -> sdk.loyaltyManager.sendCode(SECRET, PHONE, "login", { ok("ok") }, error) })
        val send = sent().single()
        assertEquals("POST", send.method)
        assertEquals("/$SEND", send.requestUrl!!.encodedPath)
        val body = send.json()
        assertEquals(listOf(SECRET, PHONE, "login"), listOf(body["shop_secret"], body["identifier"], body["event"]))

        assertEquals("true", legacyCall { ok, error -> sdk.loyaltyManager.checkCode(SECRET, PHONE, "registration", CODE, ok, error) })
        val check = sent().single().query()
        assertEquals(listOf(SECRET, PHONE, "registration", CODE), listOf(check["shop_secret"], check["identifier"], check["event"], check["code"]))

        answer(CHECK, 400, WRONG_CODE)
        assertEquals("false", legacyCall { ok, error -> sdk.loyaltyManager.checkCode(SECRET, PHONE, "login", CODE, ok, error) })
        assertNothingPrivateLogged()
    }

    @Test
    fun `the old manager hands over the status and the body of another 400 and of a 403`() {
        val sdk = legacy()

        answer(SEND, 400, NO_CAMPAIGN)
        assertEquals("error 400 $NO_CAMPAIGN", legacyCall { ok, error -> sdk.loyaltyManager.sendCode(SECRET, PHONE, "login", { ok("ok") }, error) })
        answer(CHECK, 400, NO_IDENTIFIER)
        assertEquals("error 400 $NO_IDENTIFIER", legacyCall { ok, error -> sdk.loyaltyManager.checkCode(SECRET, PHONE, "login", CODE, ok, error) })
        answer(CHECK, 403, "")
        assertEquals("error 403 ", legacyCall { ok, error -> sdk.loyaltyManager.checkCode(SECRET, PHONE, "login", CODE, ok, error) })
        answer(SEND, 200, """{"status":"error"}""")
        assertTrue(legacyCall { ok, error -> sdk.loyaltyManager.sendCode(SECRET, PHONE, "login", { ok("ok") }, error) }.startsWith("error -1"))
        assertNothingPrivateLogged()
    }

    @Test
    fun `the old manager refuses an empty argument and a wrong event without a request`() {
        val sdk = legacy()
        sent()
        val manager = sdk.loyaltyManager

        listOf<(onSuccess: (Any) -> Unit, onError: (Int, String?) -> Unit) -> Unit>(
            { ok, error -> manager.sendCode("", PHONE, "login", { ok("ok") }, error) },
            { ok, error -> manager.sendCode(SECRET, " ", "login", { ok("ok") }, error) },
            { ok, error -> manager.sendCode(SECRET, PHONE, "", { ok("ok") }, error) },
            { ok, error -> manager.sendCode(SECRET, PHONE, "Login", { ok("ok") }, error) },
            { ok, error -> manager.checkCode(SECRET, PHONE, "login", "", ok, error) },
            { ok, error -> manager.checkCode(SECRET, PHONE, "sign in", CODE, ok, error) },
        ).forEach { call -> assertTrue(legacyCall(call).startsWith("error -1 ")) }
        assertEquals(emptyList<RecordedRequest>(), sent())
    }

    @Test
    fun `the old manager on the new core hands the network logger the secret hidden`() {
        val sdk = bridge()

        assertEquals("ok", legacyCall { ok, error -> sdk.loyaltyManager.sendCode(SECRET, PHONE, "login", { ok("ok") }, error) })
        assertEquals("true", legacyCall { ok, error -> sdk.loyaltyManager.checkCode(SECRET, PHONE, "login", CODE, ok, error) })

        val (send, check) = sent()
        assertEquals(SECRET, send.json()["shop_secret"])
        assertEquals(SECRET, check.query()["shop_secret"])
        val calls = networkLogged.filter { SEND in it || CHECK in it }
        assertEquals(calls.toString(), 2, calls.size)
        assertTrue(calls[0], "\"shop_secret\":\"<hidden>\"" in calls[0])
        assertTrue(calls[1], "shop_secret=%3Chidden%3E" in calls[1])
        assertNothingPrivateLogged()
    }

    // endregion

    // region The kit's source

    private fun kitAnswers(sdk: SDK): List<PersonalizationAuthResult> {
        val source = PersonalizationLoyaltyAuthSource(sdk, SECRET)
        val answers = mutableListOf<PersonalizationAuthResult>()
        // Bounded above the source's own 10 s: a source that never answers fails the test, not hangs it.
        fun <T> bounded(block: suspend () -> T): T = runBlocking { withTimeout(15_000) { block() } }
        fun send() = bounded { source.sendCode(PHONE, PersonalizationAuthPurpose.LOGIN) }
        fun check() = bounded { source.checkCode(PHONE, CODE, PersonalizationAuthPurpose.REGISTRATION, null) }
        answers += send()
        answers += check()
        answer(CHECK, 400, WRONG_CODE)
        answers += check()
        answer(SEND, 400, NO_CAMPAIGN)
        answers += send()
        answer(SEND, 403, "")
        answers += send()
        return answers
    }

    @Test
    fun `the kit's source on the legacy core — the phone's digits, the event of the purpose, the server's text of a 400`() {
        val answers = kitAnswers(legacy())

        val sent = sent()
        val send = sent.first { it.requestUrl!!.encodedPath == "/$SEND" }.json()
        assertEquals(listOf(PHONE_DIGITS, "login", SECRET), listOf(send["identifier"], send["event"], send["shop_secret"]))
        val check = sent.first { it.requestUrl!!.encodedPath == "/$CHECK" }.query()
        assertEquals(listOf(PHONE_DIGITS, "registration", CODE), listOf(check["identifier"], check["event"], check["code"]))

        assertEquals(PersonalizationAuthResult.Ok, answers[0])
        assertEquals(PersonalizationAuthResult.Ok, answers[1])
        assertEquals(PersonalizationAuthResult.WrongCode, answers[2])
        val noCampaign = answers[3] as PersonalizationAuthResult.Error
        assertEquals("Transactional campaign for SMS notifications is not configured", noCampaign.message)
        assertEquals(SdkError.Http(400), (noCampaign.cause as SdkException).error)
        assertEquals("The shop's secret was not accepted", (answers[4] as PersonalizationAuthResult.Error).message)
        assertNothingPrivateLogged()
    }

    @Test
    fun `the kit's source on the new core — the same, but a 400 without the server's text`() {
        val answers = kitAnswers(bridge())

        val send = sent().first { it.requestUrl!!.encodedPath == "/$SEND" }.json()
        assertEquals(mapOf("shop_id" to SHOP, "shop_secret" to SECRET, "identifier" to PHONE_DIGITS, "event" to "login"), send)
        assertEquals(
            listOf(PersonalizationAuthResult.Ok, PersonalizationAuthResult.Ok, PersonalizationAuthResult.WrongCode),
            answers.take(3),
        )
        val noCampaign = answers[3] as PersonalizationAuthResult.Error
        assertEquals(null, noCampaign.message)
        assertEquals(SdkError.Http(400), (noCampaign.cause as SdkException).error)
        assertEquals("The shop's secret was not accepted", (answers[4] as PersonalizationAuthResult.Error).message)
        assertNothingPrivateLogged()
    }

    // endregion

    private companion object {
        const val SHOP = "loyalty-codes-shop"
        const val SECRET = "s3cr3t-0f-the-shop"
        const val PHONE = "+7 (999) 555-01-23"
        const val PHONE_DIGITS = "79995550123"
        const val CODE = "8642"
        const val SEND = "loyalty/otp/send"
        const val CHECK = "loyalty/otp/check"
        const val SUCCESS = """{"status":"success"}"""
        const val WRONG_CODE = """{"status":"error","message":"Value of `code` is not correct"}"""
        const val NO_IDENTIFIER = """{"status":"error","message":"Parameter `identifier` is missing or empty"}"""
        const val NO_CAMPAIGN = """{"status":"error","message":"Transactional campaign for SMS notifications is not configured"}"""
    }
}
