package com.personalization.features.search

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.test.core.app.ApplicationProvider
import com.personalization.LogLevel
import com.personalization.PreferencesPartition
import com.personalization.Rees46
import com.personalization.Rees46Config
import com.personalization.SDK
import com.personalization.SdkLogHandler
import com.personalization.SdkLogMessage
import com.personalization.SdkRegistry
import com.personalization.api.models.search.AgentDialogResponse
import com.personalization.api.models.search.AgentMessage
import com.personalization.api.models.search.AgentResponse
import com.personalization.api.models.search.AgentSession
import com.personalization.core.BridgeApi
import com.personalization.core.internal.CoreV2
import com.personalization.core.SdkError
import com.personalization.core.SdkException
import com.personalization.core.SdkResult
import com.personalization.core.SdkState
import com.personalization.core.internal.CoreDispatchers
import com.personalization.core.internal.CoreSelection
import com.personalization.core.internal.DeviceStorage
import com.personalization.core.internal.HeldMain
import com.personalization.core.internal.LegacyCore
import com.personalization.core.internal.QueueStore
import com.personalization.core.internal.ShopStorage
import com.personalization.core.internal.StorageKeys
import com.personalization.core.internal.StorageLayout
import com.personalization.core.internal.TrackingThreads
import com.personalization.logs.LogCodes
import com.personalization.logs.SdkLogs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.HttpUrl
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.QueueDispatcher
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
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
import org.robolectric.shadows.ShadowNetworkCapabilities
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executor
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * The search agent as a bridge reaches it: `sdk.search.agentEnabled` follows the `/init` answer's
 * `search.blank_mode`, already set when the bridge hears the answer was applied (`onInitAnswer`), and the
 * agent's requests go to `Rees46Config.appDomain`; on the legacy core the agent's methods fail with
 * `notInitialized` and `agentEnabled` stays false.
 */
@OptIn(BridgeApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class AgentSearchNamespaceTest {

    private lateinit var context: Context
    private val api = MockWebServer()
    private val app = MockWebServer()
    private val apiPaths = LinkedBlockingQueue<String>()
    private val apiRequests = LinkedBlockingQueue<HttpUrl>()
    private val appPaths = LinkedBlockingQueue<String>()
    private val logged = CopyOnWriteArrayList<SdkLogMessage>()
    private val defaultExecutor = SdkLogs.handlerExecutor
    private val threads = TrackingThreads()

    @Volatile
    private var initAnswer = """{"did":"D1","seance":"S1","search":{"enabled":true,"type":"instant","blank_mode":"agent"}}"""

    @Volatile
    private var initStatus = 200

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
        api.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.requestUrl ?: return MockResponse().setResponseCode(400)
                val path = url.encodedPath.removePrefix("/")
                apiPaths += path
                apiRequests += url
                return if (path == "init") MockResponse().setResponseCode(initStatus).setBody(initAnswer) else MockResponse().setBody("{}")
            }
        }
        app.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                appPaths += request.requestUrl?.encodedPath?.removePrefix("/").orEmpty()
                return MockResponse().setBody("""{"status":"success","payload":{"sessions":[{"id":12,"title":"Flash drive"}],"session":null}}""")
            }
        }
        api.start()
        app.start()
    }

    @After
    fun tearDown() {
        SdkRegistry.all().forEach { it.release() }
        api.shutdown()
        app.shutdown()
        LegacyCore.threads = LegacyCore.DEFAULT_THREADS
        CoreSelection.reset()
        SdkRegistry.reset()
        Rees46.reset()
        SdkLogs.reset()
        SdkLogs.handlerExecutor = defaultExecutor
    }

    private fun config() = Rees46Config(
        shopId = SHOP,
        apiDomain = api.url("/").toString().trimEnd('/'),
        appDomain = app.url("/").toString().trimEnd('/'),
        autoSendPushToken = false,
        logLevel = LogLevel.DEBUG,
    )

    private fun awaitState(sdk: SDK, state: SdkState) = runBlocking {
        withTimeout(5_000) { sdk.instanceState.changes.first { it == state } }
    }

    /**
     * The core publishes READY before it hands the `/init` answer to the instance, so a read right after READY
     * may come before the answer's flags: wait for the flag, up to the same 5 s.
     */
    private fun awaitAgentOn(sdk: SDK) = runBlocking {
        withTimeout(5_000) { while (!sdk.search.agentEnabled) delay(10) }
    }

    /**
     * Until the `/init` answer was handed to the instance, up to 5 s: its `popups_v3` flag is null until then, and
     * the agent's flag is set before it. A flag that stays false is told only after this, not right after READY.
     */
    private fun awaitAnswerHandedOver(sdk: SDK) = runBlocking {
        withTimeout(5_000) { while (sdk.popupsV3InitFlag == null) delay(10) }
    }

    private fun <T> outcome(block: suspend () -> T): SdkResult<T> = try {
        SdkResult.Success(runBlocking { withTimeout(10_000) { block() } })
    } catch (e: SdkException) {
        SdkResult.Failure(e.error)
    }

    @Test
    fun `a bridge's instance knows the agent is on from init, and asks it on the shop's appDomain`() {
        val sdk = Rees46.initializeBridge(context, config())
        awaitState(sdk, SdkState.READY)
        awaitAgentOn(sdk)

        assertTrue(sdk.search.agentEnabled)
        assertEquals(
            SdkResult.Success(AgentDialogResponse(sessions = listOf(AgentSession(id = 12, title = "Flash drive")))),
            outcome { sdk.search.agentDialog() },
        )
        assertEquals(SearchApiImpl.AGENT_PATH, appPaths.poll())
        assertTrue(apiPaths.none { it == SearchApiImpl.AGENT_PATH })
    }

    @Test
    fun `flat successes, invalid ids and failed envelopes each make one request and finish once`() {
        val main = HeldMain()
        val sdk = bridgeInstance(main) {}
        awaitState(sdk, SdkState.READY)
        app.dispatcher = QueueDispatcher()
        val dialog = """{"sessions":[{"id":12}],"session":null}"""
        val answer = """{"session":{"id":12},"message":{"content":"Hi"}}"""
        val results = mutableListOf<SdkResult<*>>()

        val invalidDialog = """{"sessions":[],"session":{"id":"9223372036854775808"}}"""
        val invalidAnswer = """{"session":{"id":"12f"},"message":{}}"""
        for (body in listOf(dialog, invalidDialog, """{"status":"fail","payload":$dialog}""")) {
            app.enqueue(MockResponse().setBody(body))
            val count = results.size
            sdk.search.agentDialog(null, null) { results += it }
            while (results.size == count && main.runNext()) Unit
        }
        for (body in listOf(answer, invalidAnswer, """{"status":"error","payload":$answer}""")) {
            app.enqueue(MockResponse().setBody(body))
            val count = results.size
            sdk.search.agent("hi", null, null) { results += it }
            while (results.size == count && main.runNext()) Unit
        }

        assertEquals(
            listOf(
                SdkResult.Success(AgentDialogResponse(sessions = listOf(AgentSession(12)))),
                SdkResult.Failure(SdkError.Decoding),
                SdkResult.Failure(SdkError.Decoding),
                SdkResult.Success(AgentResponse(AgentSession(12), AgentMessage(null, content = "Hi"))),
                SdkResult.Failure(SdkError.Decoding),
                SdkResult.Failure(SdkError.Decoding),
            ),
            results,
        )
        assertEquals(6, app.requestCount)
        assertEquals(listOf("GET", "GET", "GET", "POST", "POST", "POST"), List(6) { app.takeRequest().method })
        assertTrue(apiPaths.none { it == SearchApiImpl.AGENT_PATH })
    }

    @Test
    fun `a blank mode other than agent, or none, is false`() {
        initAnswer = """{"did":"D1","seance":"S1","search":{"blank_mode":"history"}}"""
        val sdk = Rees46.initializeBridge(context, config())
        awaitState(sdk, SdkState.READY)
        awaitAnswerHandedOver(sdk)

        assertFalse(sdk.search.agentEnabled)
    }

    @Test
    fun `an app's instance on the legacy core gets notInitialized from the agent, whatever its arguments, and agentEnabled is false`() {
        val sdk = SDK()
        sdk.initializeWith(context, config(), coreV2 = false)
        awaitState(sdk, SdkState.READY)
        // The legacy core hands its answer over after READY too: the agent's flag stays false after it.
        awaitAnswerHandedOver(sdk)

        assertEquals(SdkResult.Failure(SdkError.NotInitialized), outcome { sdk.search.agentDialog(12) })
        assertEquals(SdkResult.Failure(SdkError.NotInitialized), outcome { sdk.search.agent("") })
        assertFalse(sdk.search.agentEnabled)
        threads.awaitIdle()
        assertTrue(appPaths.isEmpty())
        listOf(SearchApiImpl.AGENT_DIALOG, SearchApiImpl.AGENT).forEach { call ->
            assertTrue(call, logged.any { it.code == LogCodes.CORE_FLAG_MISMATCH && it.context["call"] == call })
        }
    }

    // The bridges' signal that an /init answer was applied.

    /** An instance on the new core whose main thread is [main], with [listener] set before it is initialized. */
    private fun bridgeInstance(main: HeldMain, listener: (SDK) -> Unit): SDK {
        val sdk = SDK().apply { dispatchers = CoreDispatchers(main = { main }) }
        sdk.onInitAnswer { listener(sdk) }
        sdk.initializeWith(context, config(), coreV2 = true)
        return sdk
    }

    @Test
    fun `a bridge hears that the init answer was applied, and reads the agent on in it`() {
        val main = HeldMain()
        val heard = CopyOnWriteArrayList<Boolean>()

        bridgeInstance(main) { sdk -> heard += sdk.search.agentEnabled }
        while (heard.isEmpty() && main.runNext()) Unit

        assertEquals(listOf(true), heard)
    }

    @Test
    fun `on a warm start a bridge hears the fresh answer though neither the state nor the session changed`() {
        // The did and a live session of an earlier launch; the fresh answer keeps that sid.
        partition().edit()
            .putString(StorageKeys.DID, "D1")
            .putString(StorageKeys.SID, "S1")
            .putLong(StorageKeys.SID_LAST_ACT, System.currentTimeMillis())
            .commit()
        val main = HeldMain()
        val states = CopyOnWriteArrayList<SdkState>()
        val sessions = CopyOnWriteArrayList<String>()
        val heard = CopyOnWriteArrayList<Boolean>()

        val sdk = SDK().apply { dispatchers = CoreDispatchers(main = { main }) }
        sdk.onStateChange { states += it }
        sdk.onSessionChange { sessions += it }
        sdk.onInitAnswer { heard += sdk.search.agentEnabled }
        sdk.initializeWith(context, config(), coreV2 = true)
        // Ready on the stored did at once, before /init answered.
        assertEquals(SdkState.READY, sdk.state)
        assertEquals("S1", apiQuery("init", "sid"))
        while (heard.isEmpty() && main.runNext()) Unit

        assertEquals(listOf(true), heard)
        assertEquals(listOf(SdkState.NOT_INITIALIZED, SdkState.READY), states)
        assertTrue(sessions.isEmpty())
    }

    @Test
    fun `a bridge hears the saved answer the instance works on while init is repeated`() {
        // An earlier launch's answer turned the agent on; this launch's /init fails.
        partition().edit().putString(StorageKeys.DID, "D1").commit()
        ShopStorage(context, StorageLayout(SHOP, null)).saveInitAnswer(JSONObject(initAnswer))
        initStatus = 500
        val main = HeldMain()
        val heard = CopyOnWriteArrayList<Boolean>()

        val sdk = bridgeInstance(main) { sdk -> heard += sdk.search.agentEnabled }
        while (heard.isEmpty() && main.runNext()) Unit

        assertEquals(listOf(true), heard)
        assertEquals(SdkState.RETRYING, sdk.state)
        assertTrue(logged.any { it.code == LogCodes.INIT_SAVED_ANSWER })
    }

    @Test
    fun `a bridge reads popups_v3 of each answer in its signal, null before the first one`() {
        val main = HeldMain()
        val heard = CopyOnWriteArrayList<Boolean?>()
        initAnswer = """{"did":"D1","seance":"S1","popups_v3":true}"""

        val sdk = SDK().apply { dispatchers = CoreDispatchers(main = { main }) }
        sdk.onInitAnswer { heard += sdk.popupsV3InitFlag }
        assertNull(sdk.popupsV3InitFlag)
        sdk.initializeWith(context, config(), coreV2 = true)
        while (heard.isEmpty() && main.runNext()) Unit
        assertEquals(listOf<Boolean?>(true), heard)

        // A later answer with the same sid, the shop's check: the shop has no popups v3 any more.
        initAnswer = """{"did":"D1","seance":"S1"}"""
        assertEquals(true, (sdk.core as CoreV2).init?.checkShop())
        while (heard.size < 2 && main.runNext()) Unit
        assertEquals(listOf<Boolean?>(true, false), heard)
    }

    @Test
    fun `a bridge reads popups_v3 of the saved answer while init is repeated`() {
        partition().edit().putString(StorageKeys.DID, "D1").commit()
        ShopStorage(context, StorageLayout(SHOP, null))
            .saveInitAnswer(JSONObject("""{"did":"D1","seance":"S1","popups_v3":true}"""))
        initStatus = 500
        val main = HeldMain()
        val heard = CopyOnWriteArrayList<Boolean?>()

        val sdk = bridgeInstance(main) { sdk -> heard += sdk.popupsV3InitFlag }
        while (heard.isEmpty() && main.runNext()) Unit

        assertEquals(listOf<Boolean?>(true), heard)
        assertEquals(SdkState.RETRYING, sdk.state)
    }

    private fun partition() = context.getSharedPreferences(StorageLayout(SHOP, null).partitionName, Context.MODE_PRIVATE)

    /** The query field [name] of the next request to [path] on the api domain. */
    private fun apiQuery(path: String, name: String): String? {
        while (true) {
            val request = apiRequests.poll(5, TimeUnit.SECONDS) ?: throw AssertionError("no $path request")
            if (request.encodedPath == "/$path") return request.queryParameter(name)
        }
    }

    private companion object {
        const val SHOP = "agent-namespace-shop"
    }
}
