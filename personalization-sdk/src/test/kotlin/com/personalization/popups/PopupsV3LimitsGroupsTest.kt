package com.personalization.popups

import android.app.Activity
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import com.personalization.SDK
import com.personalization.ui.popups.PersonalizationBannerGroupView
import io.mockk.mockk
import java.util.Calendar
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** DEV-4957: лимиты показов, ttl ленты, группы встроенных баннеров, предзагрузка картинок. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PopupsV3LimitsGroupsTest {

    private val moscow = TimeZone.getTimeZone("Europe/Moscow")

    private fun design(vararg extra: JSONObject, image: String? = null, close: Boolean = false): JSONObject {
        val elements = JSONArray().put(JSONObject().put("id", "t").put("type", "text").put("rowId", "r").put("partIndex", 0).put("style", JSONObject().put("message", "Hi")))
        if (image != null) elements.put(JSONObject().put("id", "img").put("type", "image").put("rowId", "r").put("partIndex", 0).put("style", JSONObject().put("imageUrl", image)))
        if (close) elements.put(JSONObject().put("id", "x").put("type", "close").put("rowId", "r").put("partIndex", 0).put("style", JSONObject()))
        extra.forEach { elements.put(it) }
        return JSONObject()
            .put("rows", JSONArray().put(JSONObject().put("id", "r").put("columns", JSONArray().put(100)).put("minHeight", 40)))
            .put("elements", elements)
    }

    private fun modal(id: Int, limits: JSONObject? = null, frequency: String = "every_page", image: String? = null) = JSONObject()
        .put("id", id).put("layout", "modal").put("placement", "center").put("trigger_type", "app_start")
        .put("frequency", frequency).put("show_limits", limits ?: JSONObject.NULL)
        .put("design", design(image = image))

    private fun inline(
        id: Int,
        code: String = "home_top",
        priority: Int = 0,
        rotation: String = "priority",
        interval: Any = 5,
        limits: JSONObject? = null,
        image: String? = null,
        close: Boolean = false,
        frequency: String = "every_page"
    ) = JSONObject()
        .put("id", id).put("layout", "inline").put("placement", "slot").put("trigger_type", JSONObject.NULL)
        .put("frequency", frequency).put("priority", priority).put("show_limits", limits ?: JSONObject.NULL)
        .put("banner_group", JSONObject().put("code", code).put("rotation", rotation).put("interval_seconds", interval))
        .put("design", design(image = image, close = close))

    private fun parse(json: JSONObject): PopupV3 = (PopupV3.parse(json) as PopupV3.Parsed.Ok).popup

    private class Clock(var now: Long = 0L)

    private class Scheduler(private val clock: Clock) : PopupsV3Scheduler {
        private class Task(val at: Long, val order: Int, val run: () -> Unit) {
            var cancelled = false
        }

        private val tasks = ArrayList<Task>()
        private var order = 0

        override fun schedule(delayMs: Long, task: () -> Unit): () -> Unit {
            val item = Task(clock.now + delayMs, order++, task)
            tasks += item
            return { item.cancelled = true }
        }

        fun advanceTo(time: Long) {
            while (true) {
                val next = tasks.filter { !it.cancelled && it.at <= time }.minWithOrNull(compareBy({ it.at }, { it.order })) ?: break
                tasks -= next
                clock.now = next.at
                next.run()
            }
            clock.now = time
        }
    }

    private class Transport(var popups: List<JSONObject>, var ttl: Int = 300) : PopupsV3Transport {
        var listCalls = 0
        /** The list request gets no answer (network, 5xx). */
        var fail = false
        val events = ArrayList<Pair<Int, String>>()
        override fun list(testMode: Boolean, debug: Boolean, callback: (PopupsV3ListResult) -> Unit) {
            listCalls++
            if (fail) return callback(PopupsV3ListResult.Failure("IOException"))
            val body = JSONObject().put("status", "success").put("payload", JSONObject().put("ttl", ttl).put("popups", JSONArray(popups)))
            callback(PopupsV3ListResult.Success(PopupsV3List.parse(body.toString())))
        }

        override fun one(id: Int, testMode: Boolean, callback: (PopupV3?) -> Unit) {
            callback(popups.firstOrNull { it.getInt("id") == id }?.let { (PopupV3.parse(it, manual = true) as? PopupV3.Parsed.Ok)?.popup })
        }

        override fun event(id: Int, event: String, channel: String?) {
            events += id to event
        }

        override fun promoCode(listId: String, callback: (String?) -> Unit) = callback("CODE")
    }

    private class Presenter : PopupsV3Presenter {
        val shown = ArrayList<Int>()
        override fun canOpen(popup: PopupV3): String? = null
        override fun present(popup: PopupV3, variables: Map<String, String>, listener: PopupsV3Presenter.Listener) {
            shown += popup.id
            listener.onShown()
            listener.onClosed()
        }
    }

    /** Картинки грузятся по команде теста. */
    private class Images : PopupsV3ImageLoader {
        val requests = ArrayList<Pair<String, Boolean>>()
        private val pending = HashMap<String, MutableList<() -> Unit>>()
        var instant = false
        override fun load(url: String, lowPriority: Boolean, done: () -> Unit) {
            requests += url to lowPriority
            if (instant) done() else pending.getOrPut(url) { ArrayList() } += done
        }

        fun finish(url: String) = pending.remove(url)?.forEach { it() }
    }

    private inner class Env(
        popups: List<JSONObject>,
        ttl: Int = 300,
        var testMode: Boolean = false,
        val storage: PopupsV3MemoryStorage = PopupsV3MemoryStorage(),
        val clock: Clock = Clock(),
        val images: Images = Images().apply { instant = true },
        val gameOpen: Boolean = false
    ) {
        val scheduler = Scheduler(clock)
        val transport = Transport(popups, ttl)
        val presenter = Presenter()
        val frequency = PopupsV3Frequency(storage, { clock.now }, { "SID" }, { testMode }, { moscow })
        val engine = PopupsV3Engine(
            transport = transport,
            presenter = presenter,
            frequency = frequency,
            scheduler = scheduler,
            clock = { clock.now },
            sid = { "SID" },
            testMode = { testMode },
            debug = { false },
            log = {},
            images = images,
            gameOpen = { gameOpen }
        )
        val shows: List<Int> get() = transport.events.filter { it.second == "show" }.map { it.first }
    }

    private fun time(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        Calendar.getInstance(moscow).apply { clear(); set(year, month - 1, day, hour, minute) }.timeInMillis

    // --- Разбор ---

    @Test
    fun `show_limits, inline layout, banner_group and priority are parsed`() {
        val limited = parse(modal(1, JSONObject().put("user_day", 2).put("user_total", JSONObject.NULL)))
        assertEquals(2, limited.showLimits!!.userDay)
        assertNull(limited.showLimits!!.userTotal)
        assertNull(parse(modal(2, JSONObject().put("user_day", 0).put("user_total", JSONObject.NULL))).showLimits)
        assertNull(parse(modal(3)).showLimits)
        assertNull(parse(modal(3)).bannerGroup)
        assertEquals(0, parse(modal(3)).priority)
        assertTrue(parse(modal(3)).isModal)

        val banner = parse(inline(4, priority = 1200, rotation = "carousel", interval = 0))
        assertTrue(banner.isInline)
        assertFalse(banner.isModal)
        assertEquals(PopupV3.Placement.SLOT, banner.placement)
        assertEquals(PopupV3.Trigger.MANUAL, banner.trigger)
        assertEquals("home_top", banner.bannerGroup!!.code)
        assertEquals(PopupV3.BannerGroup.Rotation.CAROUSEL, banner.bannerGroup!!.rotation)
        assertEquals(5, banner.bannerGroup!!.intervalSeconds)
        assertEquals(1000, banner.priority)
        assertEquals(PopupV3.BannerGroup.Rotation.PRIORITY, parse(inline(5, rotation = "random")).bannerGroup!!.rotation)

        val noGroup = inline(6).put("banner_group", JSONObject.NULL)
        assertTrue(PopupV3.parse(noGroup) is PopupV3.Parsed.Skipped)
    }

    @Test
    fun `an inline frame defaults to radius 12 and padding 16, others keep their defaults`() {
        val inlineFrame = parse(inline(1)).design.frame.resolve(390.0)
        assertEquals(12.0, inlineFrame.radius, 0.0)
        assertEquals(16.0, inlineFrame.padding, 0.0)
        val modalFrame = parse(modal(2)).design.frame.resolve(390.0)
        assertEquals(16.0, modalFrame.radius, 0.0)
        assertEquals(20.0, modalFrame.padding, 0.0)
    }

    @Test
    fun `design images for the preload skip variables and non http urls`() {
        val json = design(image = "https://cdn.example/a.png")
        json.getJSONArray("rows").getJSONObject(0).put("bgImageUrl", "https://cdn.example/bg.png")
        json.getJSONArray("elements").put(JSONObject().put("id", "i2").put("type", "image").put("rowId", "r").put("partIndex", 0).put("style", JSONObject().put("imageUrl", "https://cdn.example/{{x}}.png")))
        json.getJSONArray("elements").put(JSONObject().put("id", "i3").put("type", "image").put("rowId", "r").put("partIndex", 0).put("style", JSONObject().put("imageUrl", "data:image/png;base64,AAA")))
        val urls = PopupV3Design.parse(json).imageUrls
        assertEquals(listOf("https://cdn.example/bg.png", "https://cdn.example/a.png"), urls)
    }

    // --- Лимиты ---

    @Test
    fun `user_total 1 stops the popup after one show for good`() {
        val env = Env(listOf(modal(1, JSONObject().put("user_total", 1))))
        env.engine.start()
        assertEquals(listOf(1), env.presenter.shown)
        // Новый экран, новая лента, другой сеанс — лимит устройства держит.
        env.engine.screenOpened("home")
        val again = Env(listOf(modal(1, JSONObject().put("user_total", 1))), storage = env.storage)
        again.engine.start()
        assertTrue(again.presenter.shown.isEmpty())
        assertEquals("show limit: 1 in total", again.frequency.canShow(parse(modal(1, JSONObject().put("user_total", 1)))))
    }

    @Test
    fun `user_day 1 shows again on the next local day`() {
        val clock = Clock(time(2026, 12, 9, 23, 59))
        val env = Env(listOf(modal(1, JSONObject().put("user_day", 1))), clock = clock)
        env.engine.start()
        assertEquals(listOf(1), env.presenter.shown)
        val popup = parse(modal(1, JSONObject().put("user_day", 1)))
        env.engine.screenOpened("home")
        assertEquals(listOf(1), env.presenter.shown)
        assertEquals("show limit: 1 per day", env.frequency.canShow(popup))
        clock.now = time(2026, 12, 10, 0, 1)
        assertNull(env.frequency.canShow(popup))
        env.engine.screenOpened("home")
        assertEquals(listOf(1, 1), env.presenter.shown)
        assertEquals(2 to 1, env.frequency.showCount(1))
    }

    @Test
    fun `shows are counted before a limit appears`() {
        val storage = PopupsV3MemoryStorage()
        val first = Env(listOf(modal(1)), storage = storage)
        first.engine.start()
        assertEquals(1 to 1, first.frequency.showCount(1))
        val limited = Env(listOf(modal(1, JSONObject().put("user_total", 1))), storage = storage)
        limited.engine.start()
        assertTrue(limited.presenter.shown.isEmpty())
    }

    @Test
    fun `test mode writes no counters, the show still goes to the server`() {
        val env = Env(listOf(modal(1, JSONObject().put("user_total", 1))), testMode = true)
        env.engine.start()
        env.engine.screenOpened("home")
        assertEquals(listOf(1, 1), env.presenter.shown)
        assertEquals(listOf(1, 1), env.shows)
        assertEquals(0 to 0, env.frequency.showCount(1))
    }

    @Test
    fun `a manual show neither checks nor counts limits`() {
        val env = Env(listOf(modal(1, JSONObject().put("user_total", 1)).put("trigger_type", "manual")))
        env.frequency.count(parse(modal(1)))
        env.engine.start()
        env.engine.showManual(1)
        env.engine.showManual(1)
        assertEquals(listOf(1, 1), env.presenter.shown)
        assertEquals(listOf(1, 1), env.shows)
        assertEquals(1 to 1, env.frequency.showCount(1))
        assertNull(env.storage.values[PopupsV3Frequency.lastKey(1)])
    }

    @Test
    fun `a manual show does not use up the limit of a triggered popup`() {
        val env = Env(listOf(modal(2, JSONObject().put("user_total", 1))))
        env.engine.showManual(2)
        assertEquals(0 to 0, env.frequency.showCount(2))
        env.engine.start()
        assertEquals(listOf(2, 2), env.presenter.shown)
        assertEquals(1 to 1, env.frequency.showCount(2))
    }

    // --- ttl ---

    @Test
    fun `the list is asked again after its ttl in the foreground, not in the background`() {
        val env = Env(listOf(modal(1)), ttl = 60)
        env.engine.start()
        assertEquals(1, env.transport.listCalls)
        env.scheduler.advanceTo(59_000)
        assertEquals(1, env.transport.listCalls)
        env.scheduler.advanceTo(60_000)
        assertEquals(2, env.transport.listCalls)

        env.transport.ttl = 300
        env.scheduler.advanceTo(120_000)
        assertEquals(3, env.transport.listCalls)
        env.scheduler.advanceTo(400_000)
        assertEquals(3, env.transport.listCalls)
        env.scheduler.advanceTo(420_000)
        assertEquals(4, env.transport.listCalls)

        env.engine.onBackground()
        env.scheduler.advanceTo(2_000_000)
        assertEquals(4, env.transport.listCalls)
        env.engine.onForeground()
        assertEquals(5, env.transport.listCalls)
    }

    @Test
    fun `a list request without an answer is made again after a while in the foreground, not in the background`() {
        val retry = PopupsV3Engine.LIST_RETRY_MS
        val env = Env(listOf(modal(1)))
        env.transport.fail = true
        env.engine.start()
        assertEquals(1, env.transport.listCalls)
        env.scheduler.advanceTo(retry - 1)
        assertEquals(1, env.transport.listCalls)
        env.scheduler.advanceTo(retry)
        assertEquals(2, env.transport.listCalls)
        assertTrue(env.engine.loaded.isEmpty())

        env.transport.fail = false
        env.scheduler.advanceTo(2 * retry)
        assertEquals(3, env.transport.listCalls)
        assertEquals(listOf(1), env.engine.loaded.map { it.id })
        // An answered list waits for its ttl again.
        env.scheduler.advanceTo(2 * retry + 299_000)
        assertEquals(3, env.transport.listCalls)

        env.transport.fail = true
        env.scheduler.advanceTo(2 * retry + 300_000)
        assertEquals(4, env.transport.listCalls)
        env.engine.onBackground()
        env.scheduler.advanceTo(2 * retry + 300_000 + 10 * retry)
        assertEquals("no retry in the background", 4, env.transport.listCalls)
        env.engine.onForeground()
        assertEquals(5, env.transport.listCalls)
    }

    @Test
    fun `a popup gone from the list after a refresh is not shown`() {
        val env = Env(listOf(modal(1, frequency = "every_page"), modal(2).put("trigger_type", "screen_open")), ttl = 60)
        env.engine.start()
        env.transport.popups = listOf(modal(1))
        env.scheduler.advanceTo(60_000)
        env.engine.screenOpened("home")
        assertFalse(env.engine.loaded.any { it.id == 2 })
    }

    // --- Предзагрузка ---

    @Test
    fun `the preload waits for images up to 3 seconds, errors count as loaded`() {
        val clock = Clock()
        val scheduler = Scheduler(clock)
        val images = Images()
        val preload = PopupsV3Preload(images, scheduler)
        var done = 0
        preload.await(listOf("a", "b")) { done++ }
        assertEquals(0, done)
        images.finish("a")
        assertEquals(0, done)
        images.finish("b")
        assertEquals(1, done)
        // Уже в кеше — сразу.
        preload.await(listOf("a")) { done++ }
        assertEquals(2, done)
        // Не загрузилась за 3 с — показ как есть, поздний ответ второй раз не зовёт.
        preload.await(listOf("slow")) { done++ }
        scheduler.advanceTo(2_999)
        assertEquals(2, done)
        scheduler.advanceTo(3_000)
        assertEquals(3, done)
        images.finish("slow")
        assertEquals(3, done)
        preload.await(emptyList()) { done++ }
        assertEquals(4, done)
    }

    @Test
    fun `a prefetch is low priority, a show asks the same url again with normal priority`() {
        val images = Images()
        val preload = PopupsV3Preload(images, Scheduler(Clock()))
        preload.prefetch(listOf("a"))
        preload.prefetch(listOf("a"))
        assertEquals(listOf("a" to true), images.requests)
        var done = false
        preload.await(listOf("a")) { done = true }
        assertEquals(listOf("a" to true, "a" to false), images.requests)
        images.finish("a")
        assertTrue(done)
    }

    @Test
    fun `images of showable popups are fetched ahead, a limited one is not`() {
        val storage = PopupsV3MemoryStorage()
        storage.putString(PopupsV3Frequency.countKey(2), JSONObject().put("total", 1).put("day", "x").put("today", 0).toString())
        val images = Images()
        val env = Env(
            listOf(modal(1, image = "https://cdn/1.png").put("trigger_type", "screen_open"), modal(2, JSONObject().put("user_total", 1), image = "https://cdn/2.png")),
            storage = storage,
            images = images
        )
        env.engine.start()
        assertEquals(listOf("https://cdn/1.png" to true), images.requests)
    }

    @Test
    fun `a popup is shown after its image, or as is after 3 seconds`() {
        val images = Images()
        val env = Env(listOf(modal(1, frequency = "once_session", image = "https://cdn/1.png"), modal(2, image = "https://cdn/2.png").put("trigger_type", "screen_open")), images = images)
        env.engine.start()
        assertTrue(env.presenter.shown.isEmpty())
        images.finish("https://cdn/1.png")
        assertEquals(listOf(1), env.presenter.shown)
        env.engine.screenOpened("home")
        assertEquals(listOf(1), env.presenter.shown)
        env.scheduler.advanceTo(3_000)
        assertEquals(listOf(1, 2), env.presenter.shown)
        assertEquals(listOf(1, 2), env.shows)
    }

    // --- Группы: движок ---

    @Test
    fun `priority shows the highest banner, equal ones in turn on each render`() {
        val env = Env(listOf(inline(1, priority = 10), inline(2, priority = 50), inline(3, priority = 50), inline(4, code = "other", priority = 99)))
        env.engine.start()
        assertTrue(env.presenter.shown.isEmpty())
        assertEquals(listOf(2), env.engine.banners("home_top").map { it.id })
        assertEquals(listOf(3), env.engine.banners("home_top").map { it.id })
        assertEquals(listOf(2), env.engine.banners("home_top").map { it.id })
        // Обновление ленты с показанным баннером — круг не сдвигается.
        assertEquals(listOf(3), env.engine.banners("home_top", keep = setOf(3)).map { it.id })
        assertEquals(listOf(4), env.engine.banners("other").map { it.id })
        assertTrue(env.engine.banners("missing").isEmpty())
    }

    @Test
    fun `carousel shows all banners by priority, the limited and the closed drop out`() {
        val env = Env(
            listOf(
                inline(1, priority = 10, rotation = "carousel"),
                inline(2, priority = 50, rotation = "carousel"),
                inline(3, priority = 50, rotation = "carousel", limits = JSONObject().put("user_total", 1)),
                inline(4, priority = 70, rotation = "carousel")
            )
        )
        env.engine.start()
        assertEquals(listOf(4, 2, 3, 1), env.engine.banners("home_top").map { it.id })
        env.engine.bannerShown(env.engine.loaded.first { it.id == 3 })
        env.engine.bannerClosed(env.engine.loaded.first { it.id == 1 })
        assertEquals(listOf(4, 2), env.engine.banners("home_top").map { it.id })
        // Показанный в этой отрисовке остаётся, пока он в ленте.
        assertEquals(listOf(4, 2, 3), env.engine.banners("home_top", keep = setOf(3)).map { it.id })
        assertEquals(listOf(3 to "show"), env.transport.events)
        assertEquals(1 to 1, env.frequency.showCount(3))
    }

    @Test
    fun `a game on the screen does not hold back the banners of a group`() {
        val env = Env(listOf(inline(1, priority = 10)), gameOpen = true)
        env.engine.start()
        val banner = env.engine.banners("home_top").single()
        env.engine.bannerShown(banner)
        assertEquals(listOf(1), env.shows)
    }

    @Test
    fun `an inline banner never fires as a popup, not even by a manual show`() {
        val env = Env(listOf(inline(1)))
        env.engine.start()
        env.engine.screenOpened("home")
        env.engine.showManual(1)
        assertTrue(env.presenter.shown.isEmpty())
        assertTrue(env.transport.events.isEmpty())
    }

    // --- Группы: вью ---

    private inner class GroupEnv(popups: List<JSONObject>, images: Images = Images().apply { instant = true }) {
        val env = Env(popups, images = images)
        val activity: Activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val group = PersonalizationBannerGroupView(activity)
        val changes = ArrayList<List<Int>>()

        init {
            group.code = "home_top"
            group.onChange = { changes += it }
            group.attachHost(
                PersonalizationBannerGroupView.Host(mockk<SDK>(relaxed = true), env.engine, env.transport, { "app.rees46.ru" }, { null }, { null })
            )
        }

        fun show() {
            val root = FrameLayout(activity)
            root.addView(group, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            activity.setContentView(root)
            layout()
        }

        fun layout() {
            idle()
            val root = group.rootView
            root.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY))
            root.layout(0, 0, 1080, 1920)
            idle()
        }

        fun idle() = shadowOf(Looper.getMainLooper()).idle()

        fun idleFor(ms: Long) {
            shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS)
            layout()
        }

        val shows: List<Int> get() = env.shows
    }

    @Test
    fun `an empty group takes no place`() {
        val g = GroupEnv(listOf(inline(1, code = "other")))
        g.env.engine.start()
        g.show()
        assertTrue(g.group.isEmpty)
        assertEquals(View.GONE, g.group.visibility)
        assertEquals(0, g.group.measuredHeight)
        assertTrue(g.shows.isEmpty())
    }

    @Test
    fun `a priority banner is as wide as the group, its show goes once per render`() {
        val g = GroupEnv(listOf(inline(1, priority = 5), inline(2, priority = 5)))
        g.env.engine.start()
        g.show()
        assertEquals(listOf(1), g.group.bannerIds)
        assertEquals(View.VISIBLE, g.group.visibility)
        val banner = g.group.findViewWithTag<View>("banner-1")
        assertEquals(1080, banner.width)
        assertTrue(g.group.height > 0)
        assertEquals(listOf(1), g.shows)
        g.idleFor(2_000)
        assertEquals(listOf(1), g.shows)
        // Новая лента с тем же составом — без новой отрисовки и без show.
        g.env.engine.onPurchase()
        g.env.scheduler.advanceTo(2_000)
        g.layout()
        assertEquals(listOf(1), g.shows)
        assertEquals(1, g.changes.size)
        // Новая отрисовка — следующий баннер по кругу.
        g.group.reload()
        g.layout()
        assertEquals(listOf(2), g.group.bannerIds)
        assertEquals(listOf(1, 2), g.shows)
    }

    @Test
    fun `a group out of the window sends no show`() {
        val g = GroupEnv(listOf(inline(1)))
        g.env.engine.start()
        g.show()
        (g.group.parent as View).visibility = View.INVISIBLE
        g.group.reload()
        g.layout()
        g.group.checkVisibility()
        assertEquals(listOf(1), g.shows)
    }

    @Test
    fun `a banner out of sight is looked for a limited number of times, then the layout of the window finds it`() {
        val g = GroupEnv(listOf(inline(1)))
        g.env.engine.start()
        g.show()
        assertEquals(listOf(1), g.shows)
        // Moved out of sight by a translation: no scroll or layout of the window tells the group it is back.
        g.group.translationY = 10_000f
        g.group.reload()
        g.idleFor(1_000)
        assertEquals(listOf(1), g.shows)
        g.group.translationY = 0f
        g.idleFor(500)
        assertEquals("the check every 500 ms finds the banner", listOf(1, 1), g.shows)

        g.group.translationY = 10_000f
        g.group.reload()
        // 20 checks, 500 ms apart.
        g.idleFor(20 * 500L + 1_000)
        g.group.translationY = 0f
        g.idleFor(2_000)
        assertEquals("the checks have stopped", listOf(1, 1), g.shows)
        g.group.viewTreeObserver.dispatchOnGlobalLayout()
        assertEquals(listOf(1, 1, 1), g.shows)
    }

    @Test
    fun `a carousel changes banners by its interval and sends show for each`() {
        val g = GroupEnv(listOf(inline(1, priority = 1, rotation = "carousel", interval = 3), inline(2, priority = 9, rotation = "carousel", interval = 3)))
        g.env.engine.start()
        g.show()
        assertEquals(listOf(2, 1), g.group.bannerIds)
        assertEquals(0, g.group.currentIndex)
        assertEquals(listOf(2), g.shows)
        g.idleFor(2_900)
        assertEquals(0, g.group.currentIndex)
        g.idleFor(200)
        assertEquals(1, g.group.currentIndex)
        assertEquals(listOf(2, 1), g.shows)
        g.idleFor(3_000)
        assertEquals(0, g.group.currentIndex)
        assertEquals(listOf(2, 1), g.shows)
    }

    @Test
    fun `the close button sends close and takes the banner out of the group`() {
        val g = GroupEnv(listOf(inline(1, close = true, priority = 9), inline(2, priority = 1, close = true)).map { it.put("banner_group", it.getJSONObject("banner_group").put("rotation", "carousel")) })
        g.env.engine.start()
        g.show()
        assertEquals(listOf(1, 2), g.group.bannerIds)
        g.group.findViewWithTag<View>("banner-1").findViewWithTag<View>("x").pressable()!!.performClick()
        assertEquals(listOf(2), g.group.bannerIds)
        assertTrue(g.env.transport.events.contains(1 to "close"))
        g.layout()
        assertEquals(listOf(1, 2), g.shows)
        // Закрытый не возвращается и в новой отрисовке.
        g.group.reload()
        g.layout()
        assertEquals(listOf(2), g.group.bannerIds)
    }

    @Test
    fun `the group appears after the images of its banners, or after 3 seconds`() {
        val images = Images()
        val g = GroupEnv(listOf(inline(1, image = "https://cdn/b1.png")), images)
        g.env.engine.start()
        g.show()
        assertTrue(g.group.isEmpty)
        images.finish("https://cdn/b1.png")
        g.layout()
        assertEquals(listOf(1), g.group.bannerIds)

        val slow = Images()
        val s = GroupEnv(listOf(inline(1, image = "https://cdn/slow.png")), slow)
        s.env.engine.start()
        s.show()
        assertTrue(s.group.isEmpty)
        s.env.scheduler.advanceTo(3_000)
        s.layout()
        assertEquals(listOf(1), s.group.bannerIds)
    }

    @Test
    fun `different feeds give the same group different banners`() {
        val a = GroupEnv(listOf(inline(1)))
        a.env.engine.start()
        a.show()
        val b = GroupEnv(listOf(inline(2)))
        b.env.engine.start()
        b.show()
        assertEquals(listOf(1), a.group.bannerIds)
        assertEquals(listOf(2), b.group.bannerIds)
    }

    @Test
    fun `a banner that runs out of its limit leaves the group on the next feed`() {
        val g = GroupEnv(listOf(inline(1, frequency = "once_session"), inline(2, code = "other")))
        g.env.engine.start()
        g.show()
        assertEquals(listOf(1), g.shows)
        g.env.engine.onPurchase()
        g.env.scheduler.advanceTo(2_000)
        g.layout()
        // В текущей отрисовке он остаётся, в новой — нет.
        assertEquals(listOf(1), g.group.bannerIds)
        g.group.reload()
        g.layout()
        assertTrue(g.group.isEmpty)
    }

    private fun View.pressable(): View? = when {
        hasOnClickListeners() -> this
        this is ViewGroup -> (0 until childCount).firstNotNullOfOrNull { getChildAt(it).pressable() }
        else -> null
    }
}
