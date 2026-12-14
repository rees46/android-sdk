package com.personalization.popups

import android.app.Activity
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import com.personalization.ui.components.PersonalizationProduct
import com.personalization.ui.popups.PopupV3Actions
import com.personalization.ui.popups.PopupV3CountdownView
import com.personalization.ui.popups.PopupV3RenderContext
import com.personalization.ui.popups.PopupV3Renderer
import com.personalization.ui.popups.PopupV3State
import java.time.Duration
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

/** DEV-4954: обратный отсчёт — конец, форматы и подписи, шаблон, тики, закрытие, пропуск закончившегося. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PopupsV3CountdownTest {

    private val end = PopupV3Specs.isoTime("2026-12-31T20:59:00.000Z")!!
    private val left = ((2 * 86400 + 5 * 3600 + 9 * 60 + 3) * 1000L)

    private fun style(vararg pairs: Pair<String, Any?>) = JSONObject().apply { pairs.forEach { (k, v) -> put(k, v ?: JSONObject.NULL) } }

    private fun popupJson(id: Int, style: JSONObject, layout: String = "modal", group: Boolean = false): JSONObject {
        val design = JSONObject()
            .put("rows", JSONArray().put(JSONObject().put("id", "r").put("columns", JSONArray().put(100))))
            .put("elements", JSONArray().put(JSONObject().put("id", "cd").put("type", "countdown").put("rowId", "r").put("partIndex", 0).put("style", style)))
        val json = JSONObject().put("id", id).put("layout", layout).put("placement", "center").put("trigger_type", "app_start")
            .put("frequency", "every_page").put("design", design)
        if (group) json.put("banner_group", JSONObject().put("code", "home").put("rotation", "carousel"))
        return json
    }

    private fun spec(style: JSONObject) = PopupV3Specs.countdown(
        ((PopupV3.parse(popupJson(1, style)) as PopupV3.Parsed.Ok).popup).design.elements.single()
    )

    @Test
    fun `the end is countdownEndsAt only, ISO 8601 with or without fractions and offsets`() {
        assertEquals(1798750740000L, end)
        assertEquals(end, PopupV3Specs.isoTime("2026-12-31T20:59:00Z"))
        assertEquals(end, PopupV3Specs.isoTime("2026-12-31T23:59:00+03:00"))
        assertEquals(end + 250, PopupV3Specs.isoTime("2026-12-31T20:59:00.25Z"))
        assertNull(PopupV3Specs.isoTime("2026-12-31T20:59:00"))
        assertNull(PopupV3Specs.isoTime("soon"))

        assertEquals(end, spec(style("countdownEndsAt" to "2026-12-31T20:59:00.000Z", "countdownEndAt" to "2027-01-05T10:00")).endsAt)
        assertNull("the raw editor value is not read", spec(style("countdownEndAt" to "2027-01-05T10:00")).endsAt)
        assertNull(spec(style("countdownEndsAt" to null)).endsAt)
    }

    @Test
    fun `defaults are dhms, close on end, no labels, the time alone, text look of 24 centred`() {
        val element = (PopupV3.parse(popupJson(1, style())) as PopupV3.Parsed.Ok).popup.design.elements.single()
        val spec = PopupV3Specs.countdown(element)
        assertEquals("dhms", spec.format)
        assertTrue(spec.closeOnEnd)
        assertFalse(spec.showLabels)
        assertEquals("{{campaign_end}}", spec.template)
        assertEquals(24.0, PopupV3Specs.text(element).fontSize, 0.0)
        assertEquals("center", PopupV3Specs.text(element).align)
        assertEquals(0, PopupV3Specs.box(element).background)
        assertEquals("dhms", spec(style("countdownFormat" to "weeks")).format)
        assertFalse(spec(style("countdownCloseOnEnd" to false)).closeOnEnd)
    }

    @Test
    fun `formats pad with zeros, hours and minutes are the rest of the higher unit`() {
        fun text(format: String) = spec(style("countdownEndsAt" to "2026-12-31T20:59:00Z", "countdownFormat" to format)).remaining(end - left)
        assertEquals("02:05:09:03", text("dhms"))
        assertEquals("02:05:09", text("dhm"))
        assertEquals("05:09:03", text("hms"))
        assertEquals("09:03", text("ms"))
        assertEquals("a fraction of a second is cut", "02:05:09:03", spec(style("countdownEndsAt" to "2026-12-31T20:59:00Z")).remaining(end - left - 999))
        assertEquals("00:00:00:00", spec(style("countdownEndsAt" to "2026-12-31T20:59:00Z")).remaining(end + 5_000))
    }

    @Test
    fun `labels show parts without zeros with their labels, an empty label is just the number`() {
        val labels = style(
            "countdownEndsAt" to "2026-12-31T20:59:00Z", "countdownShowLabels" to true,
            "countdownLabelDay" to "дн", "countdownLabelHour" to "ч", "countdownLabelMinute" to "мин", "countdownLabelSecond" to "с"
        )
        assertEquals("2 дн 5 ч 9 мин 3 с", spec(labels).remaining(end - left))
        assertEquals("9 мин 3 с", spec(JSONObject(labels.toString()).put("countdownFormat", "ms")).remaining(end - left))
        assertEquals("2 дн 5 ч 9", spec(JSONObject(labels.toString()).put("countdownFormat", "dhm").put("countdownLabelMinute", "")).remaining(end - left))
    }

    @Test
    fun `the template takes the time for its placeholder, else at the end, empty is the time alone`() {
        val at = "2026-12-31T20:59:00Z"
        assertEquals("До конца 02:05:09:03!", spec(style("countdownEndsAt" to at, "message" to "До конца {{ campaign_end }}!")).text(end - left))
        assertEquals("Успейте 02:05:09:03", spec(style("countdownEndsAt" to at, "message" to "Успейте")).text(end - left))
        assertEquals("02:05:09:03", spec(style("countdownEndsAt" to at, "message" to "")).text(end - left))
        assertEquals("--:--:--", spec(style()).text(0))
        assertEquals("Скидка --:--:--", spec(style("message" to "Скидка {{campaign_end}}")).text(0))
        assertEquals("without an end and a placeholder — the template", "Успейте", spec(style("message" to "Успейте")).text(0))
        assertEquals(
            "static variables, liquid html ignored",
            "Акция 02:05:09:03",
            spec(style("countdownEndsAt" to at, "message" to "{{name}} {{campaign_end}}", "countdownLiquidHtml" to true))
                .let { PopupV3Specs.countdown((PopupV3.parse(popupJson(1, style("countdownEndsAt" to at, "message" to "{{name}} {{campaign_end}}")).apply { getJSONObject("design").put("variables", JSONObject().put("name", "Акция")) }) as PopupV3.Parsed.Ok).popup.design.elements.single()) }
                .text(end - left)
        )
    }

    // --- Вью на часах Robolectric ---

    private val calls = ArrayList<String>()

    private val actions = object : PopupV3Actions {
        override fun close() { calls += "close" }
        override fun click() { calls += "click" }
        override fun openLink(url: String?) { calls += "link $url" }
        override fun copy(text: String) = Unit
        override fun subscribe(spec: PopupV3Specs.Email, email: String, callback: (String?) -> Unit) = Unit
        override fun saveProfile(spec: PopupV3Specs.Form, values: Map<String, String>, consent: Boolean, callback: (String?) -> Unit) = Unit
        override fun review(spec: PopupV3Specs.Survey, rate: Int, comment: String?, callback: (String?) -> Unit) = Unit
        override fun product(product: PersonalizationProduct) = Unit
    }

    /** Часы: до конца [leftMs] в момент рендера, дальше — по часам главного потока Robolectric. */
    private fun render(style: JSONObject, leftMs: Long): Pair<Activity, PopupV3CountdownView> {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val base = end - leftMs - SystemClock.uptimeMillis()
        val ctx = PopupV3RenderContext(activity, PopupV3Texts(), emptyMap(), PopupV3State(), actions, null, 390, 800, clock = { base + SystemClock.uptimeMillis() })
        val popup = (PopupV3.parse(popupJson(1, style)) as PopupV3.Parsed.Ok).popup
        val content = PopupV3Renderer.content(popup.design, ctx) as ViewGroup
        activity.setContentView(FrameLayout(activity).apply { addView(content) })
        idle(0)
        fun find(view: View): PopupV3CountdownView? = view as? PopupV3CountdownView
            ?: (view as? ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { find(group.getChildAt(it)) } }
        // Окно активити Robolectric считается невидимым: показываем его, как на устройстве.
        return activity to find(content)!!.also { it.dispatchWindowVisibilityChanged(View.VISIBLE) }
    }

    private fun idle(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    @Test
    fun `the view ticks each second and closes the popup once at the end`() {
        val (_, view) = render(style("countdownEndsAt" to "2026-12-31T20:59:00Z", "countdownFormat" to "ms"), 3_500)
        idle(0)
        assertEquals("00:03", view.text.toString())
        idle(501)
        assertEquals("00:02", view.text.toString())
        idle(1_000)
        assertEquals("00:01", view.text.toString())
        assertTrue(calls.isEmpty())
        idle(2_000)
        assertEquals(listOf("close"), calls)
        idle(5_000)
        assertEquals("once", listOf("close"), calls)
    }

    @Test
    fun `without close on end the view stays at zeros, without an end it shows dashes`() {
        val (_, view) = render(style("countdownEndsAt" to "2026-12-31T20:59:00Z", "countdownCloseOnEnd" to false, "countdownFormat" to "hms"), 1_200)
        idle(5_000)
        assertEquals("00:00:00", view.text.toString())
        assertTrue(calls.isEmpty())

        val (_, none) = render(style("message" to "Ждём {{campaign_end}}"), 0)
        idle(3_000)
        assertEquals("Ждём --:--:--", none.text.toString())
    }

    @Test
    fun `the timer stands while the window is hidden and counts again on return, also past the end`() {
        val (_, view) = render(style("countdownEndsAt" to "2026-12-31T20:59:00Z", "countdownFormat" to "ms"), 10_500)
        idle(0)
        view.dispatchWindowVisibilityChanged(View.GONE)
        idle(4_000)
        assertEquals("stood in the background", "00:10", view.text.toString())
        view.dispatchWindowVisibilityChanged(View.VISIBLE)
        assertEquals("recounted", "00:06", view.text.toString())
        view.dispatchWindowVisibilityChanged(View.GONE)
        idle(20_000)
        assertTrue(calls.isEmpty())
        view.dispatchWindowVisibilityChanged(View.VISIBLE)
        assertEquals("ended in the background — closes on return", listOf("close"), calls)
    }

    @Test
    fun `the timer stops when the popup is closed, a link of the element works`() {
        val (activity, view) = render(style("countdownEndsAt" to "2026-12-31T20:59:00Z", "countdownFormat" to "ms", "linkHref" to "https://shop.example.com"), 2_000)
        idle(0)
        activity.setContentView(View(activity))
        idle(10_000)
        assertTrue("detached — no close", calls.isEmpty())
        (view.parent as View).performClick()
        assertEquals(listOf("click", "link https://shop.example.com"), calls)
    }

    // --- Движок ---

    private class Clock(var now: Long)

    private class Transport(val popups: List<JSONObject>) : PopupsV3Transport {
        val events = ArrayList<Pair<Int, String>>()
        override fun list(testMode: Boolean, debug: Boolean, callback: (PopupsV3ListResult) -> Unit) {
            val body = JSONObject().put("status", "success").put("payload", JSONObject().put("ttl", 300).put("popups", JSONArray(popups)))
            callback(PopupsV3ListResult.Success(PopupsV3List.parse(body.toString())))
        }

        override fun one(id: Int, testMode: Boolean, callback: (PopupV3?) -> Unit) =
            callback(popups.firstOrNull { it.getInt("id") == id }?.let { (PopupV3.parse(it, manual = true) as PopupV3.Parsed.Ok).popup })

        override fun event(id: Int, event: String, channel: String?) {
            events += id to event
        }

        override fun promoCode(listId: String, callback: (String?) -> Unit) = callback(null)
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

    private fun engine(transport: Transport, presenter: Presenter, clock: Clock, scheduler: PopupsV3Scheduler = PopupsV3Scheduler { _, _ -> {} }, images: PopupsV3ImageLoader = PopupsV3ImageLoader { _, _, done -> done() }) =
        PopupsV3Engine(
            transport = transport,
            presenter = presenter,
            frequency = PopupsV3Frequency(PopupsV3MemoryStorage(), { clock.now }, { "SID" }, { false }),
            scheduler = scheduler,
            clock = { clock.now },
            sid = { "SID" },
            testMode = { false },
            debug = { false },
            log = {},
            images = images
        )

    @Test
    fun `a popup whose countdown is over is not shown and sends no show, with close on end off it shows zeros`() {
        val at = "2026-12-31T20:59:00Z"
        val transport = Transport(
            listOf(
                popupJson(1, style("countdownEndsAt" to at)),
                popupJson(2, style("countdownEndsAt" to at, "countdownCloseOnEnd" to false)),
                popupJson(3, style("countdownEndsAt" to "2027-01-31T20:59:00Z")),
                popupJson(4, style()),
                popupJson(5, style("countdownEndsAt" to at), layout = "inline", group = true)
            )
        )
        val presenter = Presenter()
        val engine = engine(transport, presenter, Clock(end + 1))
        engine.start()
        assertEquals(listOf(2, 3, 4), presenter.shown)
        assertEquals(listOf(2, 3, 4), transport.events.filter { it.second == "show" }.map { it.first })
        engine.showManual(1)
        assertEquals("a manual show skips it too", listOf(2, 3, 4), presenter.shown)
        assertTrue("an inline banner with an ended countdown leaves its group", engine.banners("home").isEmpty())
    }

    @Test
    fun `a countdown that ends while the images load stops the show`() {
        val clock = Clock(end - 2_000)
        val pending = ArrayList<() -> Unit>()
        val image = JSONObject().put("id", "img").put("type", "image").put("rowId", "r").put("partIndex", 0).put("style", JSONObject().put("imageUrl", "https://cdn.example.com/a.jpg"))
        val json = popupJson(1, style("countdownEndsAt" to "2026-12-31T20:59:00Z"))
        json.getJSONObject("design").getJSONArray("elements").put(image)
        val presenter = Presenter()
        val transport = Transport(listOf(json))
        val engine = engine(transport, presenter, clock, images = PopupsV3ImageLoader { _, _, done -> pending += done })
        engine.start()
        clock.now = end + 10
        pending.toList().forEach { it() }
        assertTrue(presenter.shown.isEmpty())
        assertTrue(transport.events.isEmpty())
    }
}
