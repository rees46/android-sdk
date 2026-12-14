package com.personalization.games

import android.app.Activity
import android.content.Context
import android.net.Uri
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebMessageCompat
import com.personalization.SDK
import com.personalization.SdkEvent
import com.personalization.SdkEventListener
import com.personalization.SdkEventSource
import com.personalization.SdkEvents
import com.personalization.SdkRegistry
import com.personalization.popups.PopupV3
import com.personalization.popups.PopupV3Texts
import com.personalization.popups.PopupsV3ListResult
import com.personalization.popups.PopupsV3Transport
import com.personalization.stories.StoriesManager
import com.personalization.stories.models.Story
import com.personalization.stories.models.elements.ButtonElement
import com.personalization.ui.components.PersonalizationButton
import com.personalization.ui.popups.PopupV3ActionHandler
import com.personalization.ui.popups.PopupV3RenderContext
import com.personalization.ui.popups.PopupV3Renderer
import com.personalization.ui.popups.PopupV3State
import com.personalization.ui.widgets.PersonalizationStoriesViewer
import com.personalization.ui.widgets.StoriesApiV3
import com.personalization.ui.widgets.StoriesViewerState
import com.personalization.ui.widgets.StorySlideView
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.net.URLDecoder
import java.util.Locale
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** DEV-4968: адрес страницы игры, мост протокола, Games.open, кнопка «Игра» в сторис и попапах. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class GamesTest {

    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val sdk = mockk<SDK>(relaxed = true)
    private val heard = mutableListOf<SdkEvent>()
    private val listener = SdkEventListener { heard += it }
    private val sessions = mutableListOf<GameSession>()
    /** The SDK's delivery of events to the main thread: the tests replace it and give it back, other classes need it. */
    private val mainThreadPost = SdkEvents.post

    @Before
    fun setUp() {
        every { sdk.getDid() } returns "did 1"
        every { sdk.getSid() } returns "sid1"
        every { sdk.getUserSettingsValueUseCase.getShopId() } returns "shop+1"
        every { sdk.configApiDomain } returns "api.rees46.ru"
        every { sdk.configAppDomain } returns "app.rees46.ru"
        every { sdk.popupsV3 } returns null
        every { sdk.storiesManager } returns mockk<StoriesManager>(relaxed = true)
        every { sdk.requestStream } returns "android"
        SdkEvents.post = { it.run() }
        SdkEvents.add(null, listener)
        PersonalizationGames.resetForTests()
        PersonalizationGames.whenDid = { _, task -> task() }
        PersonalizationGames.presenter = { _, _, session -> sessions += session }
        StoriesApiV3.runner = { it.run() }
        StoriesApiV3.http = StoriesApiV3.Http { _, _, _ -> StoriesApiV3.Response(200, """{"status":"success"}""") }
    }

    @After
    fun tearDown() {
        PersonalizationGames.close()
        PersonalizationGames.resetForTests()
        SdkEvents.clear()
        SdkEvents.post = mainThreadPost
        StoriesApiV3.runner = { Thread(it).start() }
        StoriesApiV3.http = StoriesApiV3.defaultHttp
        ShadowDialog.getShownDialogs().forEach { it.dismiss() }
        idle()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /** The main thread [ms] later. */
    private fun idleFor(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS)

    private fun hash(url: String): Map<String, String> = url.substringAfter('#').split('&').associate {
        it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), "UTF-8")
    }

    // --- Адрес ---

    @Test
    fun `the page url has the parameters in the hash, strictly encoded`() {
        val url = GamePage.url(
            "cdn.rees46.ru",
            GamePage.Params("shop+1", "did 1", "s/=&", "spring_wheel", "app.rees46.ru", PersonalizationGameSource.STORY, "42", "ru", testMode = true)
        )
        assertTrue(url, url.startsWith("https://cdn.rees46.ru/games/index.html#shop_id=shop%2B1&did=did%201&sid=s%2F%3D%26&code=spring_wheel&api=https%3A%2F%2Fapp.rees46.ru&source=story&source_id=42&platform=android&lang=ru&testmode=1"))
        val plain = GamePage.url("cdn.x", GamePage.Params("s", "d", "i", "c", "app.x", PersonalizationGameSource.SDK, null, "en", testMode = false))
        assertFalse(plain.contains("source_id"))
        assertFalse(plain.contains("testmode"))
        assertEquals("https://app.x", hash(plain)["api"])
    }

    @Test
    fun `the cdn follows the api host of the sdk, hosts lose scheme and path`() {
        assertEquals("cdn.rees46.ru", GamePage.cdnHost("api.rees46.ru"))
        assertEquals("cdn.rees46.ru", GamePage.cdnHost("https://api.rees46.ru/"))
        assertEquals("cdn.shop.kz", GamePage.cdnHost("shop.kz"))
        assertEquals(GamePage.DEFAULT_CDN_HOST, GamePage.cdnHost(null))
        assertEquals("app.rees46.ru", GamePage.host("https://APP.rees46.ru:443/x?y"))
        assertNull(GamePage.host("  "))
        assertEquals("ru", GamePage.lang(Locale("ru", "RU")))
        assertEquals("en", GamePage.lang(Locale.GERMANY))
    }

    // --- Мост ---

    private class Device(override val capabilities: GameCapabilities = GameCapabilities(vibrate = true, share = true, openLink = true, motion = true)) : GameBridge.Device {
        val sent = mutableListOf<JSONObject>()
        val calls = mutableListOf<String>()
        var motion: ((Float, Float, Float) -> Unit)? = null
        override val locale: String = "ru"
        override fun send(message: JSONObject) {
            sent += message
        }
        override fun close() {
            calls += "close"
        }
        override fun vibrate(ms: Long) {
            calls += "vibrate $ms"
        }
        override fun share(text: String, url: String?) {
            calls += "share $text $url"
        }
        override fun openLink(url: String) {
            calls += "open $url"
        }
        override fun startMotion(listener: (x: Float, y: Float, z: Float) -> Unit): Boolean {
            calls += "motion on"
            motion = listener
            return true
        }
        override fun stopMotion() {
            calls += "motion off"
        }
    }

    private fun msg(type: String, payload: String? = null) = """{"r46_game":1,"type":"$type"${payload?.let { ",\"payload\":$it" } ?: ""}}"""

    @Test
    fun `ready is answered with init, capabilities are an object of flags`() {
        val device = Device(GameCapabilities(vibrate = false, share = true, openLink = true, motion = true))
        val bridge = GameBridge("wheel", PersonalizationGameSource.SDK, null, device)
        bridge.receive(msg("ready"))
        val init = device.sent.single()
        assertEquals(1, init.getInt("r46_game"))
        assertEquals("init", init.getString("type"))
        val payload = init.getJSONObject("payload")
        assertEquals("android", payload.getString("platform"))
        assertEquals("ru", payload.getString("locale"))
        val caps = payload.getJSONObject("capabilities")
        assertFalse(caps.getBoolean("vibrate"))
        assertTrue(caps.getBoolean("share"))
        assertTrue(caps.getBoolean("open_link"))
        assertTrue(caps.getBoolean("motion"))
        assertTrue(bridge.isReady)
    }

    @Test
    fun `foreign messages are ignored, a json string inside a string is a message`() {
        val device = Device()
        val bridge = GameBridge("wheel", PersonalizationGameSource.SDK, null, device)
        listOf(null, "", "nope", """{"type":"ready"}""", """{"r46_game":2,"type":"ready"}""", """{"r46_game":1}""", "[1]").forEach(bridge::receive)
        assertTrue(device.sent.isEmpty())
        bridge.receive(JSONObject.quote(msg("ready")))
        assertEquals(1, device.sent.size)
    }

    @Test
    fun `the origin of the game page is its https host, other addresses have none`() {
        assertEquals("https://cdn.rees46.ru", GamePage.origin("https://cdn.rees46.ru/games/index.html#shop_id=1&code=wheel"))
        assertEquals("https://cdn.test.rees46.ru", GamePage.origin(" HTTPS://CDN.test.rees46.ru/games/index.html"))
        assertNull(GamePage.origin("http://cdn.rees46.ru/games/index.html"))
        assertNull(GamePage.origin("file:///android_asset/index.html"))
        assertNull(GamePage.origin("https:///games/index.html"))
    }

    @Test
    fun `the bridge listener takes messages from the main frame of the game page only`() {
        val device = Device()
        val bridge = GameBridge("wheel", PersonalizationGameSource.SDK, null, device)
        val heardMessages = mutableListOf<String?>()
        val listener = GamePageMessages("https://cdn.rees46.ru") { message ->
            heardMessages += message
            bridge.receive(message)
        }
        val web = android.webkit.WebView(activity)
        val reply = mockk<JavaScriptReplyProxy>(relaxed = true)
        val post = { origin: String, mainFrame: Boolean ->
            listener.onPostMessage(web, WebMessageCompat(msg("ready")), Uri.parse(origin), mainFrame, reply)
        }
        // Another site, a look-alike host, plain http, another port, an opaque origin, an iframe of the page itself.
        listOf("https://evil.example", "https://cdn.rees46.ru.evil.example", "http://cdn.rees46.ru", "https://cdn.rees46.ru:8443", "null")
            .forEach { post(it, true) }
        post("https://cdn.rees46.ru", false)
        listener.onPostMessage(web, WebMessageCompat(byteArrayOf(1, 2)), Uri.parse("https://cdn.rees46.ru"), true, reply)
        assertTrue(heardMessages.isEmpty())
        assertTrue(device.sent.isEmpty())
        assertFalse(bridge.isReady)

        post("https://cdn.rees46.ru", true)
        assertEquals(listOf(msg("ready")), heardMessages)
        assertEquals("the page's ready is answered with init", "init", device.sent.single().getString("type"))
        assertTrue(bridge.isReady)
        verify(exactly = 0) { reply.postMessage(any<String>()) }
        assertTrue(listener.accepts("https://cdn.rees46.ru/", true))
        assertFalse(listener.accepts(null, true))
    }

    @Test
    fun `started and finished reach the listeners with the source`() {
        val bridge = GameBridge("wheel", PersonalizationGameSource.POPUP, "77", Device())
        bridge.opened()
        bridge.receive(msg("started", """{"session_id":"s1"}"""))
        bridge.receive(msg("finished", """{"session_id":"s1","won":true,"outcome":{"id":"o1","name":"10%","type":"promo"},"value":"SALE10","score":null}"""))
        bridge.closed()
        bridge.closed()
        assertEquals(listOf("game_open", "game_start", "game_finish", "game_close"), heard.map { it.type })
        heard.forEach {
            assertEquals(SdkEventSource.GAME, it.source)
            assertEquals("wheel", it.campaignId)
            assertNull(it.blockId)
            assertNull(it.slideId)
            assertEquals("popup", it.params["source"])
            assertEquals("77", it.params["source_id"])
        }
        assertEquals("s1", heard[1].params["session_id"])
        val finish = heard[2].params
        assertEquals(true, finish["won"])
        assertEquals("SALE10", finish["value"])
        assertEquals(mapOf("id" to "o1", "name" to "10%", "type" to "promo"), finish["outcome"])
        assertFalse(finish.containsKey("score"))
    }

    @Test
    fun `close, vibrate, share and open_link go to the device, links only http`() {
        val device = Device()
        val bridge = GameBridge("wheel", PersonalizationGameSource.SDK, null, device)
        bridge.receive(msg("vibrate", """{"ms":5000}"""))
        bridge.receive(msg("vibrate", """{"ms":0}"""))
        bridge.receive(msg("share", """{"text":"Я выиграл","url":"javascript:alert(1)"}"""))
        bridge.receive(msg("share", """{"text":"Я выиграл","url":"https://shop.ru/game"}"""))
        bridge.receive(msg("open_link", """{"url":"https://shop.ru/sale"}"""))
        bridge.receive(msg("open_link", """{"url":"myapp://cart"}"""))
        bridge.receive(msg("open_link", """{"url":"http:/x"}"""))
        bridge.receive(msg("close"))
        assertEquals(
            listOf("vibrate 1000", "share Я выиграл null", "share Я выиграл https://shop.ru/game", "open https://shop.ru/sale", "close"),
            device.calls
        )
        val quiet = Device(GameCapabilities(vibrate = false, share = false, openLink = true, motion = false))
        val other = GameBridge("wheel", PersonalizationGameSource.SDK, null, quiet)
        other.receive(msg("vibrate", """{"ms":100}"""))
        other.receive(msg("share", """{"text":"x"}"""))
        other.receive(msg("motion_subscribe"))
        assertTrue(quiet.calls.isEmpty())
    }

    @Test
    fun `motion starts once, sends x y z and stops on close`() {
        val device = Device()
        val bridge = GameBridge("wheel", PersonalizationGameSource.SDK, null, device)
        bridge.receive(msg("motion_subscribe"))
        bridge.receive(msg("motion_subscribe"))
        device.motion!!(1f, -2f, 9.5f)
        val motion = device.sent.single()
        assertEquals("motion", motion.getString("type"))
        assertEquals(-2.0, motion.getJSONObject("payload").getDouble("y"), 0.001)
        bridge.closed()
        device.motion!!(0f, 0f, 0f)
        assertEquals(1, device.sent.size)
        assertEquals(listOf("motion on", "motion off"), device.calls)
    }

    // --- Games.open ---

    @Test
    fun `Games open builds the page of the sdk, one game at a time`() {
        assertFalse(Games.open(activity, "  ", sdk))
        assertTrue(sessions.isEmpty())
        assertTrue(Games.open(activity, "spring_wheel", sdk))
        val first = sessions.single()
        val params = hash(first.url)
        assertTrue(first.url.startsWith("https://cdn.rees46.ru/games/index.html#"))
        assertEquals("shop+1", params["shop_id"])
        assertEquals("did 1", params["did"])
        assertEquals("sid1", params["sid"])
        assertEquals("spring_wheel", params["code"])
        assertEquals("https://app.rees46.ru", params["api"])
        assertEquals("sdk", params["source"])
        assertEquals("android", params["platform"])
        assertTrue(Games.isOpen)

        first.attach(Device())
        var closed = 0
        // Hosts of their own, other than the SDK's cdn.rees46.ru and app.rees46.ru.
        Games.cdnHost = "cdn.test.rees46.ru"
        Games.apiHost = "https://app.test.rees46.ru"
        assertTrue(Games.open(activity, "box", sdk, onClose = { closed++ }))
        assertTrue("a new game closes the previous one", first.isClosed)
        val second = sessions[1]
        assertTrue(second.url.startsWith("https://cdn.test.rees46.ru/"))
        assertEquals("https://app.test.rees46.ru", hash(second.url)["api"])
        second.attach(Device())
        Games.close()
        assertEquals(1, closed)
        assertFalse(Games.isOpen)
        assertEquals(listOf("game_open", "game_close", "game_open", "game_close"), heard.map { it.type })
        assertEquals(listOf("spring_wheel", "spring_wheel", "box", "box"), heard.map { it.campaignId })
    }

    @Test
    fun `close listeners hear a game once it is off the screen`() {
        val openWhenHeard = mutableListOf<Boolean>()
        val closeListener: () -> Unit = { openWhenHeard += Games.isOpen }
        PersonalizationGames.addCloseListener(closeListener)
        try {
            assertTrue(Games.open(activity, "box", sdk))
            assertTrue(openWhenHeard.isEmpty())
            Games.close()
            idle()
            assertEquals(listOf(false), openWhenHeard)
        } finally {
            PersonalizationGames.removeCloseListener(closeListener)
        }
    }

    @Test
    fun `a game waiting for did counts as opening, its cancel is heard as a close`() {
        val pending = mutableListOf<() -> Unit>()
        PersonalizationGames.whenDid = { _, task -> pending += task }
        var heardClose = 0
        val closeListener: () -> Unit = { heardClose++ }
        PersonalizationGames.addCloseListener(closeListener)
        try {
            assertTrue(Games.open(activity, "box", sdk))
            assertFalse(Games.isOpen)
            assertTrue(PersonalizationGames.isOpenOrOpening)
            Games.close()
            idle()
            assertFalse(PersonalizationGames.isOpenOrOpening)
            assertEquals(1, heardClose)
        } finally {
            PersonalizationGames.removeCloseListener(closeListener)
        }
    }

    @Test
    fun `close before did is ready prevents a delayed game from opening`() {
        val pending = mutableListOf<() -> Unit>()
        PersonalizationGames.whenDid = { _, task -> pending += task }
        var closed = 0
        assertTrue(Games.open(activity, "wheel", sdk, onClose = { closed++ }))
        Games.close()
        assertEquals(1, closed)
        pending.single().invoke()
        idle()
        Games.close()
        assertEquals(1, closed)
        assertTrue(sessions.isEmpty())
        assertTrue(heard.isEmpty())
        assertFalse(Games.isOpen)
    }

    @Test
    fun `the latest opening wins when did callbacks complete in reverse order`() {
        val pending = mutableListOf<() -> Unit>()
        PersonalizationGames.whenDid = { _, task -> pending += task }
        val closed = mutableListOf<String>()
        assertTrue(Games.open(activity, "first", sdk, onClose = { closed += "first" }))
        assertTrue(Games.open(activity, "second", sdk, onClose = { closed += "second" }))
        assertEquals(listOf("first"), closed)
        pending[1].invoke()
        idle()
        val second = sessions.single()
        pending[0].invoke()
        idle()
        assertEquals(listOf("second"), sessions.map { it.code })
        assertFalse(second.isClosed)
        assertTrue(Games.isOpen)
        assertEquals(listOf("first"), closed)
        assertTrue(heard.isEmpty())
        Games.close()
        Games.close()
        assertEquals(listOf("first", "second"), closed)
    }

    @Test
    fun `a cancelled request callback can replace the replacing request`() {
        val pending = mutableListOf<() -> Unit>()
        val closed = mutableListOf<String>()
        PersonalizationGames.whenDid = { _, task -> pending += task }
        Games.open(activity, "first", sdk, onClose = {
            closed += "first"
            Games.open(activity, "third", sdk, onClose = { closed += "third" })
        })
        Games.open(activity, "second", sdk, onClose = { closed += "second" })
        assertEquals(listOf("first", "second"), closed)
        assertEquals(2, pending.size)
        pending[1].invoke()
        pending[0].invoke()
        assertEquals("third", sessions.single().code)
        Games.close()
        assertEquals(listOf("first", "second", "third"), closed)
    }

    @Test
    fun `closing the previous game can cancel the pending replacement`() {
        val closed = mutableListOf<String>()
        Games.open(activity, "first", sdk, onClose = {
            closed += "first"
            Games.close()
        })
        Games.open(activity, "second", sdk, onClose = { closed += "second" })
        assertEquals(listOf("first", "second"), closed)
        assertEquals(listOf("first"), sessions.map { it.code })
        assertFalse(Games.isOpen)
    }

    @Test
    fun `a game that gets no did in 15 s is not opened, its opening is cancelled and heard as a close`() {
        val pending = mutableListOf<() -> Unit>()
        PersonalizationGames.whenDid = { _, task -> pending += task }
        var heardClose = 0
        val closeListener: () -> Unit = { heardClose++ }
        PersonalizationGames.addCloseListener(closeListener)
        try {
            var closed = 0
            assertTrue(Games.open(activity, "box", sdk, onClose = { closed++ }))
            idleFor(PersonalizationGames.OPEN_TIMEOUT_MS - 1)
            assertTrue("still opening", PersonalizationGames.isOpenOrOpening)
            assertEquals(0, closed)
            idleFor(1)
            assertFalse("the popups are let go", PersonalizationGames.isOpenOrOpening)
            assertEquals(1, closed)
            assertEquals(1, heardClose)
            // did comes later: the game does not open.
            pending.single().invoke()
            idle()
            assertTrue(sessions.isEmpty())
            assertFalse(Games.isOpen)
            assertTrue(heard.isEmpty())
            Games.close()
            assertEquals(1, closed)
            assertEquals(1, heardClose)
        } finally {
            PersonalizationGames.removeCloseListener(closeListener)
        }
    }

    @Test
    fun `a game that waits for its instance longer than 15 s is not opened and stops waiting`() {
        try {
            var closed = 0
            assertTrue(Games.open(activity, "box", shopId = "shop-late", onClose = { closed++ }))
            assertTrue(PersonalizationGames.isOpenOrOpening)
            idleFor(PersonalizationGames.OPEN_TIMEOUT_MS)
            assertFalse(PersonalizationGames.isOpenOrOpening)
            assertEquals(1, closed)
            // The shop comes later: nobody waits for it any more, the game does not open.
            SdkRegistry.register("shop-late", sdk)
            idle()
            verify(exactly = 0) { sdk.handedToApp() }
            assertTrue(sessions.isEmpty())
            assertFalse(Games.isOpen)
        } finally {
            SdkRegistry.reset()
        }
    }

    @Test
    fun `the limit counts from each opening, a game shown in time stays after it`() {
        val pending = mutableListOf<() -> Unit>()
        PersonalizationGames.whenDid = { _, task -> pending += task }
        val closed = mutableListOf<String>()
        Games.open(activity, "first", sdk, onClose = { closed += "first" })
        idleFor(10_000)
        Games.open(activity, "second", sdk, onClose = { closed += "second" })
        assertEquals(listOf("first"), closed)
        // The limit of the replaced opening does not cancel the one that replaced it.
        idleFor(PersonalizationGames.OPEN_TIMEOUT_MS - 1)
        assertTrue(PersonalizationGames.isOpenOrOpening)
        assertEquals(listOf("first"), closed)
        pending[1].invoke()
        idle()
        assertTrue(Games.isOpen)
        idleFor(PersonalizationGames.OPEN_TIMEOUT_MS)
        assertTrue("shown in time — the limit is off", Games.isOpen)
        assertEquals(listOf("first"), closed)
        assertEquals(listOf("second"), sessions.map { it.code })
    }

    @Test
    fun `the test mode of popups opens test games`() {
        val popups = mockk<com.personalization.popups.PopupsV3>(relaxed = true)
        every { popups.testMode } returns true
        every { sdk.popupsV3 } returns popups
        Games.open(activity, "wheel", sdk)
        assertEquals("1", hash(sessions.single().url)["testmode"])
    }

    @Test
    fun `the container shows the page and closes on back`() {
        PersonalizationGames.presenter = { context, instance, session -> GameDialog.show(context, instance, session) }
        Games.open(activity, "wheel", sdk)
        idle()
        val dialog = ShadowDialog.getLatestDialog()
        assertTrue(dialog.isShowing)
        val web = (dialog.window!!.decorView).all().filterIsInstance<android.webkit.WebView>().single()
        assertTrue(shadowOf(web).lastLoadedUrl.startsWith("https://cdn.rees46.ru/games/index.html#"))
        assertEquals(listOf("game_open"), heard.map { it.type })
        @Suppress("DEPRECATION")
        dialog.onBackPressed()
        idle()
        assertFalse(dialog.isShowing)
        assertFalse(Games.isOpen)
        assertEquals(listOf("game_open", "game_close"), heard.map { it.type })
    }

    @Test
    @Config(sdk = [33])
    fun `the fallback cross stays below the status bar and the cutout and off the navigation bar`() {
        PersonalizationGames.presenter = { context, instance, session -> GameDialog.show(context, instance, session) }
        Games.open(activity, "wheel", sdk)
        idle()
        val decor = checkNotNull(ShadowDialog.getLatestDialog().window).decorView
        val cross = decor.all().filterIsInstance<TextView>().single { it.text == "×" }
        val root = cross.parent as View
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, 120, 0, 0))
            .setInsets(WindowInsetsCompat.Type.displayCutout(), Insets.of(0, 200, 0, 0))
            .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 60, 0))
            .build()

        val passed = ViewCompat.dispatchApplyWindowInsets(root, insets)
        idle()

        val margin = (8 * activity.resources.displayMetrics.density).toInt()
        val params = cross.layoutParams as FrameLayout.LayoutParams
        assertEquals(listOf(margin, margin + 200, margin + 60), listOf(params.leftMargin, params.topMargin, params.rightMargin))
        // The page under the cross gets the insets as well.
        assertFalse(passed.isConsumed)
    }

    // --- Кнопка сторис ---

    private fun storyJson(button: String) = """{"id":9,"name":"Игра","slides":[
        {"id":101,"type":"image","background":"https://cdn.test/1.jpg","duration":30,"elements":[$button]},
        {"id":102,"type":"image","background":"https://cdn.test/2.jpg","duration":30}]}"""

    @Test
    fun `a story button reads action and game_code, game without a code is a link`() {
        val game = ButtonElement(JSONObject("""{"type":"button","title":"Играть","action":"game","game_code":"wheel","link":"https://shop.ru"}"""))
        assertTrue(game.isGame)
        assertEquals("wheel", game.gameCode)
        val noCode = ButtonElement(JSONObject("""{"type":"button","title":"Играть","action":"game","game_code":""}"""))
        assertFalse(noCode.isGame)
        assertNull(noCode.gameCode)
        assertEquals(ButtonElement.ACTION_LINK, ButtonElement(JSONObject("""{"type":"button","title":"Купить"}""")).action)
    }

    private fun viewer(json: String): PersonalizationStoriesViewer {
        val viewer = PersonalizationStoriesViewer(activity, listOf(Story(JSONObject(json)))).apply {
            sdk = this@GamesTest.sdk
            code = "main"
            apiV3Domain = "app.test"
            imageLoader = { _, _ -> }
            show()
        }
        idle()
        return viewer
    }

    private fun state(viewer: PersonalizationStoriesViewer): StoriesViewerState =
        PersonalizationStoriesViewer::class.java.getDeclaredField("state").apply { isAccessible = true }.get(viewer) as StoriesViewerState

    private fun View.all(): List<View> =
        if (this !is ViewGroup) listOf(this) else listOf(this) + (0 until childCount).flatMap { getChildAt(it).all() }

    private fun PersonalizationStoriesViewer.button(title: String): PersonalizationButton =
        window!!.decorView.all().filterIsInstance<StorySlideView>().first { it.isShown }.all()
            .filterIsInstance<PersonalizationButton>().first { it.text.toString() == title }

    @Test
    fun `a story game button pauses the player, tracks the click and opens the game, closing resumes`() {
        val viewer = viewer(storyJson("""{"type":"button","title":"Играть","action":"game","game_code":"wheel","link":"https://shop.ru/fallback"}"""))
        heard.clear()
        viewer.button("Играть").performClick()
        idle()
        assertTrue(state(viewer).isPaused(StoriesViewerState.Pause.GAME))
        val click = heard.first { it.source == SdkEventSource.STORIES && it.type == "click" }
        assertEquals("https://shop.ru/fallback", click.params["url"])
        val session = sessions.single()
        val params = hash(session.url)
        assertEquals("story", params["source"])
        assertEquals("9", params["source_id"])
        assertEquals("https://app.test", params["api"])
        assertTrue("the viewer stays", viewer.isShowing)
        session.attach(Device())
        session.close()
        idle()
        assertFalse(state(viewer).isPaused(StoriesViewerState.Pause.GAME))
    }

    @Test
    fun `cancelling a story game before did resumes the player immediately`() {
        val viewer = viewer(storyJson("""{"type":"button","title":"Играть","action":"game","game_code":"wheel"}"""))
        val pending = mutableListOf<() -> Unit>()
        PersonalizationGames.whenDid = { _, task -> pending += task }
        viewer.button("Играть").performClick()
        assertTrue(state(viewer).isPaused(StoriesViewerState.Pause.GAME))
        Games.close()
        assertFalse(state(viewer).isPaused(StoriesViewerState.Pause.GAME))
        pending.single().invoke()
        idle()
        assertTrue(sessions.isEmpty())
        assertFalse(state(viewer).isPaused(StoriesViewerState.Pause.GAME))
        assertTrue(heard.none { it.source == SdkEventSource.GAME })
    }

    @Test
    fun `a story game button the game cannot open works as a link`() {
        val viewer = viewer(storyJson("""{"type":"button","title":"Играть","action":"game","game_code":"wheel","link":"https://shop.ru/fallback"}"""))
        viewer.games = PersonalizationStoriesViewer.StoryGames { _, _, _, _, _, _, _, _ -> false }
        viewer.button("Играть").performClick()
        idle()
        assertFalse(state(viewer).isPaused(StoriesViewerState.Pause.GAME))
        assertEquals("https://shop.ru/fallback", shadowOf(activity).nextStartedActivity?.dataString ?: shadowOf(activity.application).nextStartedActivity?.dataString)
    }

    // --- Кнопка попапа ---

    private val events = mutableListOf<Pair<Int, String>>()
    private val transport = object : PopupsV3Transport {
        override fun list(testMode: Boolean, debug: Boolean, callback: (PopupsV3ListResult) -> Unit) = Unit
        override fun one(id: Int, testMode: Boolean, callback: (PopupV3?) -> Unit) = Unit
        override fun event(id: Int, event: String, channel: String?) {
            events += id to event
        }
        override fun promoCode(listId: String, callback: (String?) -> Unit) = Unit
    }

    private fun popupButton(style: String, actions: PopupV3ActionHandler = handler): View {
        val json = JSONObject("""{"id":31,"layout":"modal","trigger_type":"manual","design":{"rows":[{"id":"r","columns":[100]}],
            "elements":[{"id":"b","type":"button","rowId":"r","partIndex":0,"style":$style}]}}""")
        val popup = (PopupV3.parse(json) as PopupV3.Parsed.Ok).popup
        val ctx = PopupV3RenderContext(activity, PopupV3Texts(), emptyMap(), PopupV3State(), actions, null, 390, 800)
        return PopupV3Renderer.content(popup.design, ctx).findViewWithTag<View>("b").let { box -> box.pressable()!! }
    }

    private var closedPopup = 0
    private val opened = mutableListOf<String>()
    private var gameResult = true
    private val links = mutableListOf<String>()
    private val handler by lazy {
        PopupV3ActionHandler(
            sdk = sdk, popupId = 31, transport = transport, appHost = { "app.popups.test" },
            linkHandler = { { url: String -> links += url; true } }, productHandler = { null },
            texts = { PopupV3Texts() }, context = { activity as Context },
            onClose = { transport.event(31, "close"); closedPopup++ }
        ).apply {
            games = { _, code, _, popupId, host, shown ->
                opened += "$code $popupId $host"
                if (gameResult) shown(true)
                gameResult
            }
        }
    }

    /** The popup's actions that open the game with [PersonalizationGames] itself, its presenter that of the test. */
    private val gamesHandler by lazy {
        PopupV3ActionHandler(
            sdk = sdk, popupId = 31, transport = transport, appHost = { "app.popups.test" },
            linkHandler = { { url: String -> links += url; true } }, productHandler = { null },
            texts = { PopupV3Texts() }, context = { activity as Context },
            onClose = { transport.event(31, "close"); closedPopup++ }
        )
    }

    private fun View.pressable(): View? = when {
        hasOnClickListeners() -> this
        this is ViewGroup -> (0 until childCount).firstNotNullOfOrNull { getChildAt(it).pressable() }
        else -> null
    }

    @Test
    fun `a popup game button sends click, opens the game with the popup source and closes the popup`() {
        popupButton("""{"buttonText":"Играть","buttonAction":"game","gameCode":"wheel","linkHref":"https://shop.ru/fallback"}""").performClick()
        assertEquals(listOf("wheel 31 app.popups.test"), opened)
        assertEquals(listOf(31 to "click", 31 to "close"), events)
        assertEquals(1, closedPopup)
        assertTrue(links.isEmpty())
    }

    @Test
    fun `the popup closes once its game is on the screen, not when the game is asked for`() {
        val pending = mutableListOf<() -> Unit>()
        PersonalizationGames.whenDid = { _, task -> pending += task }
        popupButton("""{"buttonText":"Играть","buttonAction":"game","gameCode":"wheel","linkHref":"https://shop.ru/fallback"}""", gamesHandler).performClick()
        assertEquals("the popup waits for the game", 0, closedPopup)
        assertEquals(listOf(31 to "click"), events)
        pending.single().invoke()
        idle()
        assertEquals("popup", hash(sessions.single().url)["source"])
        assertEquals(1, closedPopup)
        assertEquals(listOf(31 to "click", 31 to "close"), events)
        assertTrue(links.isEmpty())
    }

    @Test
    fun `a popup game that cannot be shown falls back to its link and the popup stays`() {
        val pending = mutableListOf<() -> Unit>()
        PersonalizationGames.whenDid = { _, task -> pending += task }
        PersonalizationGames.presenter = { _, _, _ -> throw IllegalStateException("no window for the game") }
        popupButton("""{"buttonText":"Играть","buttonAction":"game","gameCode":"wheel","linkHref":"https://shop.ru/fallback"}""", gamesHandler).performClick()
        assertTrue(links.isEmpty())
        pending.single().invoke()
        idle()
        assertEquals(listOf("https://shop.ru/fallback?recommended_by=popup&recommended_code=31"), links)
        assertEquals(0, closedPopup)
        assertEquals(listOf(31 to "click"), events)
        assertFalse(Games.isOpen)
    }

    @Test
    fun `a popup game that gets no did in 15 s falls back to its link and the popup stays`() {
        val pending = mutableListOf<() -> Unit>()
        PersonalizationGames.whenDid = { _, task -> pending += task }
        popupButton("""{"buttonText":"Играть","buttonAction":"game","gameCode":"wheel","linkHref":"https://shop.ru/fallback"}""", gamesHandler).performClick()
        idleFor(PersonalizationGames.OPEN_TIMEOUT_MS - 1)
        assertTrue(links.isEmpty())
        idleFor(1)
        assertEquals(listOf("https://shop.ru/fallback?recommended_by=popup&recommended_code=31"), links)
        assertEquals(0, closedPopup)
        assertEquals(listOf(31 to "click"), events)
        assertFalse(PersonalizationGames.isOpenOrOpening)
        // did comes later: no game, the popup does not close.
        pending.single().invoke()
        idle()
        assertTrue(sessions.isEmpty())
        assertEquals(0, closedPopup)
        assertEquals(1, links.size)
    }

    @Test
    fun `a popup game button without a game falls back to its link`() {
        gameResult = false
        popupButton("""{"buttonText":"Играть","buttonAction":"game","gameCode":"wheel","linkHref":"https://shop.ru/fallback"}""").performClick()
        assertEquals(listOf("https://shop.ru/fallback?recommended_by=popup&recommended_code=31"), links)
        assertEquals(0, closedPopup)
        opened.clear()
        popupButton("""{"buttonText":"Играть","buttonAction":"game","linkHref":"https://shop.ru/x"}""").performClick()
        assertTrue("no code — a link button", opened.isEmpty())
        assertEquals("https://shop.ru/x?recommended_by=popup&recommended_code=31", links.last())
    }
}
