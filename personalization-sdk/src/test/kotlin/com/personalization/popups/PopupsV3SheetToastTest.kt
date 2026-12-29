package com.personalization.popups

import android.app.Application
import android.graphics.drawable.GradientDrawable
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ScrollView
import androidx.activity.ComponentActivity
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ApplicationProvider
import com.personalization.SDK
import com.personalization.features.inAppNotification.impl.ForegroundActivity
import com.personalization.ui.popups.PopupV3RootView
import com.personalization.ui.popups.PopupV3Session
import com.personalization.ui.popups.PopupV3Slots
import com.personalization.ui.popups.popupBlocking
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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

/** DEV-4952: макеты «Боттомшит» и «Тост» — разбор, рамка, слоты, свайп, автоскрытие, события. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w390dp-h800dp-mdpi")
class PopupsV3SheetToastTest {

    private fun popupJson(id: Int, layout: String, placement: String? = null, frame: JSONObject = JSONObject(), input: Boolean = false): JSONObject {
        val elements = JSONArray()
            .put(JSONObject().put("id", "t").put("type", "text").put("rowId", "r").put("partIndex", 0).put("style", JSONObject().put("message", "Скидка 10%")))
            .put(JSONObject().put("id", "x").put("type", "close").put("rowId", "r").put("partIndex", 0).put("style", JSONObject()))
        if (input) elements.put(JSONObject().put("id", "e").put("type", "emailCollector").put("rowId", "r").put("partIndex", 0).put("style", JSONObject()))
        return JSONObject()
            .put("id", id).put("layout", layout).put("placement", placement ?: JSONObject.NULL).put("trigger_type", "app_start")
            .put("frequency", "every_page")
            .put(
                "design",
                JSONObject().put("frameStyle", frame)
                    .put("rows", JSONArray().put(JSONObject().put("id", "r").put("columns", JSONArray().put(100)).put("minHeight", 40)))
                    .put("elements", elements)
            )
    }

    private fun parse(json: JSONObject): PopupV3 = (PopupV3.parse(json) as PopupV3.Parsed.Ok).popup

    private fun popup(id: Int, layout: String, placement: String? = null, frame: JSONObject = JSONObject(), input: Boolean = false) =
        parse(popupJson(id, layout, placement, frame, input))

    // --- Разбор и рамка ---

    @Test
    fun `bottom_sheet and toast are parsed with their placements, unknown layouts are still skipped`() {
        val sheet = popup(1, "bottom_sheet", "top")
        assertEquals(PopupV3.Layout.BOTTOM_SHEET, sheet.layout)
        assertEquals("a bottom sheet is always at the bottom", PopupV3.Placement.BOTTOM, sheet.placement)
        assertTrue(sheet.isModal)
        assertFalse(sheet.isToast)

        val top = popup(2, "toast", "top")
        assertEquals(PopupV3.Layout.TOAST, top.layout)
        assertEquals(PopupV3.Placement.TOP, top.placement)
        assertTrue(top.isToast)
        assertFalse(top.isModal)
        assertEquals(PopupV3.Placement.BOTTOM, popup(3, "toast", "bottom").placement)
        assertEquals(PopupV3.Placement.TOP, popup(4, "toast").placement)

        assertTrue(PopupV3.parse(popupJson(5, "bar")) is PopupV3.Parsed.Skipped)
    }

    @Test
    fun `frame defaults of the editor fill keys that are missing or null, explicit values win`() {
        val sheet = popup(1, "bottom_sheet", frame = JSONObject().put("borderRadius", JSONObject.NULL)).design.frame.resolve(390.0)
        assertEquals(100.0, sheet.width, 0.0)
        assertEquals("%", sheet.widthMode)
        assertEquals(640.0, sheet.maxWidth!!, 0.0)
        assertEquals("px", sheet.maxWidthMode)
        assertEquals(0.0, sheet.borderWidth, 0.0)
        assertEquals(16.0, sheet.radius, 0.0)
        assertEquals(0.0, sheet.offsetY, 0.0)
        assertEquals("only a toast hides itself", 0, sheet.autoHideSeconds)

        val toast = popup(2, "toast").design.frame.resolve(390.0)
        assertEquals(360.0, toast.width, 0.0)
        assertEquals("px", toast.widthMode)
        assertEquals("none", toast.maxWidthMode)
        assertEquals(12.0, toast.radius, 0.0)
        assertEquals(16.0, toast.padding, 0.0)
        assertEquals(20.0, toast.offsetY, 0.0)
        assertEquals(5, toast.autoHideSeconds)

        val own = popup(3, "bottom_sheet", frame = JSONObject().put("width", 80).put("borderRadius", 4).put("offsetY", 12)).design.frame.resolve(390.0)
        assertEquals(80.0, own.width, 0.0)
        assertEquals(4.0, own.radius, 0.0)
        assertEquals(12.0, own.offsetY, 0.0)

        // Модалка без ключей — как раньше.
        val modal = popup(4, "modal").design.frame.resolve(390.0)
        assertEquals(92.0, modal.width, 0.0)
        assertEquals(480.0, modal.maxWidth!!, 0.0)
        assertEquals(1.0, modal.borderWidth, 0.0)
    }

    @Test
    fun `autoHideSeconds is 5 when missing or null, 0 never hides, 0 to 60`() {
        fun seconds(value: Any?): Int {
            val frame = JSONObject()
            if (value != null) frame.put("autoHideSeconds", value)
            return popup(1, "toast", frame = frame).design.frame.resolve(390.0).autoHideSeconds
        }
        assertEquals(5, seconds(null))
        assertEquals(5, seconds(JSONObject.NULL))
        assertEquals(0, seconds(0))
        assertEquals(12, seconds(12))
        assertEquals(7, seconds("7"))
        assertEquals(60, seconds(90))
        assertEquals(0, seconds(-3))
        assertEquals(5, seconds("soon"))
    }

    @Test
    fun `a bottom sheet holds the screen by default, a toast does not, explicit flags win`() {
        assertTrue(popupBlocking(popup(1, "bottom_sheet")))
        assertFalse("the lock follows the overlay", popupBlocking(popup(2, "bottom_sheet", frame = JSONObject().put("overlayEnabled", false))))
        assertTrue(popupBlocking(popup(3, "bottom_sheet", frame = JSONObject().put("overlayEnabled", false).put("lockBackgroundScroll", true))))
        assertFalse(popupBlocking(popup(4, "toast")))
        assertTrue(popupBlocking(popup(5, "toast", frame = JSONObject().put("overlayEnabled", true))))
        assertFalse(popupBlocking(popup(6, "banner")))
        assertTrue(popupBlocking(popup(7, "modal")))
    }

    // --- Свайп и автоскрытие ---

    @Test
    fun `a swipe closes past min(80, a quarter of the frame) or when fast, else springs back`() {
        assertEquals(80.0, PopupV3Swipe.limit(400.0), 0.0)
        assertEquals(50.0, PopupV3Swipe.limit(200.0), 0.0)
        assertTrue(PopupV3Swipe.closes(81.0, 400.0, 2_000))
        assertFalse(PopupV3Swipe.closes(79.0, 400.0, 2_000))
        assertTrue(PopupV3Swipe.closes(51.0, 200.0, 2_000))
        assertTrue("fast: 31 in 50 ms", PopupV3Swipe.closes(31.0, 400.0, 50))
        assertFalse("not fast: 31 in 100 ms", PopupV3Swipe.closes(31.0, 400.0, 100))
        assertFalse("fast but short", PopupV3Swipe.closes(29.0, 400.0, 10))
    }

    private class Clock(var now: Long = 0L)

    private class Scheduler(private val clock: Clock) : PopupsV3Scheduler {
        private class Task(val at: Long, val run: () -> Unit) {
            var cancelled = false
        }

        private val tasks = ArrayList<Task>()

        override fun schedule(delayMs: Long, task: () -> Unit): () -> Unit {
            val item = Task(clock.now + delayMs, task)
            tasks += item
            return { item.cancelled = true }
        }

        fun advanceTo(time: Long) {
            while (true) {
                val next = tasks.filter { !it.cancelled && it.at <= time }.minByOrNull { it.at } ?: break
                tasks -= next
                clock.now = next.at
                next.run()
            }
            clock.now = time
        }
    }

    @Test
    fun `auto hide waits its seconds, stands while held and goes on with the rest`() {
        val clock = Clock()
        val scheduler = Scheduler(clock)
        var hidden = 0
        val timer = PopupV3AutoHide(5, scheduler, { clock.now }) { hidden++ }
        timer.start()
        scheduler.advanceTo(2_000)
        timer.hold("touch", true)
        assertFalse(timer.isTicking)
        scheduler.advanceTo(30_000)
        assertEquals("held — no hiding", 0, hidden)
        timer.hold("focus", true)
        timer.hold("touch", false)
        scheduler.advanceTo(40_000)
        assertEquals("the focus still holds it", 0, hidden)
        timer.hold("focus", false)
        assertEquals(3_000, timer.remainingMs)
        scheduler.advanceTo(42_999)
        assertEquals(0, hidden)
        scheduler.advanceTo(43_000)
        assertEquals(1, hidden)
        scheduler.advanceTo(100_000)
        assertEquals(1, hidden)

        val never = PopupV3AutoHide(0, scheduler, { clock.now }) { hidden++ }
        never.start()
        scheduler.advanceTo(1_000_000)
        assertEquals("0 never hides", 1, hidden)

        val stopped = PopupV3AutoHide(5, scheduler, { clock.now }) { hidden++ }
        stopped.start()
        stopped.stop()
        scheduler.advanceTo(2_000_000)
        assertEquals(1, hidden)
    }

    // --- Слоты ---

    @Before
    fun setUp() {
        PopupV3Slots.reset()
        ForegroundActivity.install(ApplicationProvider.getApplicationContext<Application>())
    }

    @After
    fun tearDown() = PopupV3Slots.reset()

    @Test
    fun `a toast goes along with a modal, a second toast waits, a bottom sheet waits for the modal`() {
        val modal = popup(1, "modal")
        val sheet = popup(2, "bottom_sheet")
        val toast = popup(3, "toast")
        val second = popup(4, "toast", "bottom")
        val modalOwner = Any()
        PopupV3Slots.take(modal, modalOwner)
        assertTrue(PopupV3Slots.isModalOpen)
        assertNull(PopupV3Slots.reason(toast))
        assertNotNull(PopupV3Slots.reason(sheet))
        val toastOwner = Any()
        PopupV3Slots.take(toast, toastOwner)
        assertEquals("another toast is open", PopupV3Slots.reason(second))
        PopupV3Slots.release(toastOwner)
        assertNull(PopupV3Slots.reason(second))
        PopupV3Slots.release(modalOwner)
        assertNull(PopupV3Slots.reason(sheet))

        // Боттомшит держит слот модалки: старый попап и модалка ждут его.
        val sheetOwner = Any()
        PopupV3Slots.take(sheet, sheetOwner)
        assertTrue(PopupV3Slots.isModalOpen)
        assertNotNull(PopupV3Slots.reason(modal))
        assertNull(PopupV3Slots.reason(toast))
        var oldPopup = false
        PopupV3Slots.whenModalClosed { oldPopup = true }
        PopupV3Slots.release(sheetOwner)
        assertTrue(oldPopup)
    }

    /** Движок с показом через настоящие слоты: попап закрывают командой теста. */
    private class SlotPresenter : PopupsV3Presenter {
        val open = LinkedHashMap<Int, PopupsV3Presenter.Listener>()
        val shown = ArrayList<Int>()
        override fun canOpen(popup: PopupV3): String? = PopupV3Slots.reason(popup)
        override fun present(popup: PopupV3, variables: Map<String, String>, listener: PopupsV3Presenter.Listener) {
            PopupV3Slots.take(popup, popup.id)
            open[popup.id] = listener
            shown += popup.id
            listener.onShown()
        }

        fun close(id: Int) {
            PopupV3Slots.release(id)
            open.remove(id)?.onClosed()
        }
    }

    private class Transport(val popups: List<JSONObject>) : PopupsV3Transport {
        val events = ArrayList<Pair<Int, String>>()
        override fun list(testMode: Boolean, debug: Boolean, callback: (PopupsV3ListResult) -> Unit) {
            val body = JSONObject().put("status", "success").put("payload", JSONObject().put("ttl", 300).put("popups", JSONArray(popups)))
            callback(PopupsV3ListResult.Success(PopupsV3List.parse(body.toString())))
        }

        override fun one(id: Int, testMode: Boolean, callback: (PopupV3?) -> Unit) = callback(null)
        override fun event(id: Int, event: String, channel: String?) {
            events += id to event
        }

        override fun promoCode(listId: String, callback: (String?) -> Unit) = callback(null)
    }

    @Test
    fun `the engine shows a toast over a modal, the second toast and the bottom sheet after the first ones close`() {
        val transport = Transport(listOf(popupJson(1, "modal"), popupJson(2, "toast"), popupJson(3, "toast", "bottom"), popupJson(4, "bottom_sheet")))
        val presenter = SlotPresenter()
        val clock = Clock()
        val engine = PopupsV3Engine(
            transport = transport,
            presenter = presenter,
            frequency = PopupsV3Frequency(PopupsV3MemoryStorage(), { clock.now }, { "SID" }, { false }),
            scheduler = Scheduler(clock),
            clock = { clock.now },
            sid = { "SID" },
            testMode = { false },
            debug = { false },
            log = {}
        )
        engine.start()
        assertEquals(listOf(1, 2), presenter.shown)
        presenter.close(2)
        assertEquals(listOf(1, 2, 3), presenter.shown)
        presenter.close(1)
        assertEquals(listOf(1, 2, 3, 4), presenter.shown)
        assertEquals(listOf(1, 2, 3, 4), transport.events.filter { it.second == "show" }.map { it.first })
    }

    // --- На экране ---

    private fun measure(root: PopupV3RootView) {
        root.measure(View.MeasureSpec.makeMeasureSpec(390, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, 390, 800)
    }

    private val actions = object : com.personalization.ui.popups.PopupV3Actions {
        var closes = 0
        override fun close() { closes++ }
        override fun click() = Unit
        override fun openLink(url: String?) = Unit
        override fun copy(text: String) = Unit
        override fun subscribe(spec: PopupV3Specs.Email, email: String, callback: (String?) -> Unit) = Unit
        override fun saveProfile(spec: PopupV3Specs.Form, values: Map<String, String>, consent: Boolean, callback: (String?) -> Unit) = Unit
        override fun review(spec: PopupV3Specs.Survey, rate: Int, comment: String?, callback: (String?) -> Unit) = Unit
        override fun product(product: com.personalization.ui.components.PersonalizationProduct) = Unit
    }

    /** [attach] — в окне активити: поле ввода под пальцем видно только так. */
    private fun root(popup: PopupV3, attach: Boolean = false): PopupV3RootView {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        return PopupV3RootView(activity, popup, popup.design, emptyMap(), com.personalization.ui.popups.PopupV3State(), actions, null, popupBlocking(popup)) {}
            .also { if (attach) activity.setContentView(it) }
    }

    @Test
    fun `a bottom sheet sits at the bottom edge, full width up to 640, top corners rounded, at most 90 percent high`() {
        val root = root(popup(1, "bottom_sheet"))
        measure(root)
        assertEquals(390, root.frame.width)
        assertEquals(0, root.frame.left)
        assertEquals(800, root.frame.bottom)
        val radii = (root.frame.background as GradientDrawable).cornerRadii!!
        assertEquals(listOf(16f, 16f, 16f, 16f, 0f, 0f, 0f, 0f), radii.toList())

        val tall = popup(2, "bottom_sheet", frame = JSONObject().put("height", 2000).put("heightMode", "px").put("offsetY", 10))
        val tallRoot = root(tall)
        measure(tallRoot)
        assertEquals(720, tallRoot.frame.height)
        assertEquals(790, tallRoot.frame.bottom)

        val wide = root(popup(3, "bottom_sheet"))
        wide.measure(View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY))
        wide.layout(0, 0, 1000, 800)
        assertEquals(640, wide.frame.width)
        assertEquals(180, wide.frame.left)
    }

    @Test
    fun `a toast sits centred at its edge with offsetY, no wider than the screen minus 32`() {
        val top = root(popup(1, "toast", "top"))
        measure(top)
        assertEquals(358, top.frame.width)
        assertEquals(16, top.frame.left)
        assertEquals(20, top.frame.top)
        assertFalse("touches outside go to the app", top.isClickable)

        val bottom = root(popup(2, "toast", "bottom", JSONObject().put("width", 300).put("offsetY", 8)))
        measure(bottom)
        assertEquals(300, bottom.frame.width)
        assertEquals(45, bottom.frame.left)
        assertEquals(792, bottom.frame.bottom)
        assertEquals("Скидка 10%. ×", bottom.spokenText())
        assertEquals(androidx.core.view.ViewCompat.ACCESSIBILITY_LIVE_REGION_POLITE, androidx.core.view.ViewCompat.getAccessibilityLiveRegion(bottom.frame))
    }

    /** Жест по [view] в координатах экрана: события в координатах вью, `raw` — экранные. */
    private fun drag(view: View, fromY: Float, toY: Float, durationMs: Long, fromX: Float = 100f, toX: Float = 100f) {
        val location = IntArray(2).also(view::getLocationOnScreen)
        fun send(action: Int, time: Long, x: Float, y: Float) {
            val event = MotionEvent.obtain(0, time, action, x, y, 0)
            event.offsetLocation(-location[0].toFloat(), -location[1].toFloat())
            view.dispatchTouchEvent(event)
        }
        val start = SystemClock.uptimeMillis()
        val steps = 5
        send(MotionEvent.ACTION_DOWN, start, fromX, fromY)
        for (step in 1..steps) {
            send(MotionEvent.ACTION_MOVE, start + durationMs * step / steps, fromX + (toX - fromX) * step / steps, fromY + (toY - fromY) * step / steps)
        }
        send(MotionEvent.ACTION_UP, start + durationMs, toX, toY)
    }

    /** Точка в рамке [view] на экране: [dy] ниже её верха. */
    private fun screenTop(view: View, dy: Float = 10f): Float = IntArray(2).also(view::getLocationOnScreen)[1] + dy

    private fun input(view: View): EditText? = when (view) {
        is EditText -> view
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { input(view.getChildAt(it)) }
        else -> null
    }

    @Test
    fun `safe areas and offset are additive at both toast edges and the sheet pads its content`() {
        val style = JSONObject().put("offsetY", 11).put("padding", 0).put("borderWidth", 0)
        val top = root(popup(1, "toast", "top", style))
        val bottom = root(popup(2, "toast", "bottom", style))
        val sheet = root(popup(3, "bottom_sheet", frame = style))
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, 25, 0, 0))
            .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, 32))
            .build()
        mockkStatic(ViewCompat::class) {
            every { ViewCompat.getRootWindowInsets(any()) } returns insets
            listOf(top, bottom, sheet).forEach(::measure)
            assertEquals(36, top.frame.top)
            assertEquals(757, bottom.frame.bottom)
            assertEquals(789, sheet.frame.bottom)
            assertEquals(32, sheet.frame.paddingBottom)
        }
    }

    @Test
    fun `toasts leave input and scroll gestures alone and reject reverse and horizontal swipes`() {
        for ((edge, direction) in listOf("top" to -1, "bottom" to 1)) {
            val form = root(popup(1, "toast", edge, input = true), attach = true)
            measure(form)
            val location = IntArray(2).also(input(form)!!::getLocationOnScreen)
            val x = location[0] + 6f
            val y = location[1] + 6f
            drag(form.frame, y, y + direction * 140, 300, x, x)
            assertEquals(0, actions.closes)

            val json = popupJson(2, "toast", edge, JSONObject().put("height", 120).put("heightMode", "px"))
            json.getJSONObject("design").getJSONArray("rows").getJSONObject(0).put("minHeight", 600)
            val toast = root(parse(json), attach = true)
            measure(toast)
            val scroll = toast.frame.getChildAt(0) as ScrollView
            scroll.scrollTo(0, 240)
            assertTrue(scroll.canScrollVertically(-direction))
            val start = screenTop(toast.frame, 50f)
            drag(toast.frame, start, start + direction * 120, 300)
            assertEquals("scrolling toward the edge", 0, actions.closes)
            scroll.scrollTo(0, if (direction < 0) 600 else 0)
            drag(toast.frame, start, start + direction * 100, 300, 40f, 320f)
            drag(toast.frame, start, start - direction * 150, 300)
            assertEquals(0, actions.closes)
        }
    }

    @Test
    fun `swipes close only toward the edge past the threshold, not sideways, not from an input`() {
        val sheet = root(popup(1, "bottom_sheet", input = true), attach = true)
        measure(sheet)
        val frame = sheet.frame
        val y = screenTop(frame)
        drag(frame, y, y - 200, 1_000)
        assertEquals("up does not close a bottom sheet", 0, actions.closes)
        drag(frame, y, y + 40, 1_000)
        assertEquals("short and slow springs back", 0, actions.closes)
        drag(frame, y, y + 10, 1_000, fromX = 20f, toX = 300f)
        assertEquals("a horizontal swipe is not a close", 0, actions.closes)
        drag(frame, y, y + 120, 1_000)
        assertEquals(1, actions.closes)
        drag(frame, y, y + 40, 40)
        assertEquals("fast", 2, actions.closes)

        val input = input(frame)!!
        val location = IntArray(2).also(input::getLocationOnScreen)
        drag(frame, location[1] + 5f, location[1] + 200f, 300, fromX = location[0] + 5f, toX = location[0] + 5f)
        assertEquals("from an input", 2, actions.closes)

        val toast = root(popup(2, "toast", "top"))
        measure(toast)
        val top = screenTop(toast.frame)
        drag(toast.frame, top, top + 150, 300)
        assertEquals("down does not close a top toast", 2, actions.closes)
        drag(toast.frame, top, top - 150, 300)
        assertEquals(3, actions.closes)
    }

    // --- Показ: слои, автоскрытие, «назад», события ---

    private val sdk = mockk<SDK>(relaxed = true)

    private class Listener : PopupsV3Presenter.Listener {
        var shown = 0
        var closed = 0
        override fun onShown() { shown++ }
        override fun onClosed() { closed++ }
        override fun onFailed(reason: String) = Unit
    }

    private fun idle(ms: Long = 1_000) = shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(ms))

    @Test
    fun `one intercepted move followed by a fast release closes once only toward the edge`() {
        Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        for ((layout, edge) in listOf("toast" to "top", "toast" to "bottom", "bottom_sheet" to "bottom")) {
            val transport = Transport(emptyList())
            val listener = Listener()
            val style = JSONObject().put("heightMode", "px").put("height", 240).put("autoHideSeconds", 0)
            val session = PopupV3Session(sdk, transport, { null }, popup(1, layout, edge, style), emptyMap(), listener)
            session.start()
            idle()
            val root = session.view!!
            measure(root)
            val frame = root.frame
            assertEquals(240, frame.height)
            val dir = if (edge == "top") -1 else 1
            fun gesture(move: Int, release: Int, end: Int = MotionEvent.ACTION_UP, elapsed: Long = 45) {
                val start = SystemClock.uptimeMillis()
                val location = IntArray(2).also(frame::getLocationOnScreen)
                fun send(action: Int, time: Long, shift: Int) {
                    val event = MotionEvent.obtain(start, start + time, action,
                        location[0] + 100f, location[1] + 120f + shift * dir, 0)
                    event.offsetLocation(-location[0].toFloat(), -location[1].toFloat())
                    frame.dispatchTouchEvent(event)
                    event.recycle()
                }
                send(MotionEvent.ACTION_DOWN, 0, 0)
                send(MotionEvent.ACTION_MOVE, 32, move)
                send(end, elapsed, release)
                idle()
            }
            gesture(40, 48, MotionEvent.ACTION_CANCEL)
            gesture(40, 48, elapsed = 500)
            gesture(-40, -48)
            gesture(40, -48)
            assertTrue(transport.events.isEmpty())
            assertEquals(0, listener.closed)
            gesture(40, 48)
            assertEquals(listOf(1 to "close"), transport.events)
            assertEquals(1, listener.closed)
        }
    }

    @Test
    fun `a swipe at either edge cancels the held timer and sends close once even at its deadline`() {
        Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        for ((edge, seconds) in listOf("top" to 5, "bottom" to 0)) {
            val transport = Transport(emptyList())
            val clock = Clock()
            val scheduler = Scheduler(clock)
            val listener = Listener()
            val popup = popup(1, "toast", edge, JSONObject().put("autoHideSeconds", seconds), input = true)
            val toast = PopupV3Session(sdk, transport, { null }, popup, emptyMap(), listener, scheduler, { clock.now })
            toast.start()
            idle()
            val root = toast.view!!
            measure(root)
            scheduler.advanceTo(4_999)
            val field = input(root)!!
            assertTrue(field.requestFocus())
            scheduler.advanceTo(20_000)
            assertTrue(transport.events.isEmpty())
            field.clearFocus()
            val y = screenTop(root.frame)
            drag(root.frame, y, y + if (edge == "top") -150 else 150, 300)
            scheduler.advanceTo(60_000)
            idle()
            assertEquals(1, listener.closed)
            assertEquals(listOf(1 to "close"), transport.events)
        }
    }

    @Test
    fun `a toast lies over a modal opened after it, goes back to the activity, hides itself with close`() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val transport = Transport(emptyList())
        val clock = Clock()
        val scheduler = Scheduler(clock)
        val toastListener = Listener()
        val toast = PopupV3Session(sdk, transport, { null }, popup(1, "toast"), emptyMap(), toastListener, scheduler, { clock.now })
        toast.start()
        idle()
        val decor = activity.window.decorView as ViewGroup
        assertSame(decor, toast.view!!.parent)
        assertEquals(1, toastListener.shown)

        val modal = PopupV3Session(sdk, transport, { null }, popup(2, "modal"), emptyMap(), Listener())
        modal.start()
        idle()
        val modalWindow = modal.view!!.rootView as ViewGroup
        assertSame("the toast moved over the modal", modalWindow, toast.view!!.parent)
        assertEquals(modalWindow.childCount - 1, modalWindow.indexOfChild(toast.view))

        // Палец на тосте держит таймер.
        toast.view!!.frame.dispatchTouchEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 10f, 10f, 0))
        scheduler.advanceTo(60_000)
        assertEquals(0, toastListener.closed)
        toast.view!!.frame.dispatchTouchEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_UP, 10f, 10f, 0))

        modal.close(sendEvent = true)
        idle()
        assertSame("back in the activity", decor, toast.view!!.parent)

        scheduler.advanceTo(65_000)
        idle()
        assertEquals(1, toastListener.closed)
        assertEquals(listOf(2 to "close", 1 to "close"), transport.events)
        assertNull(PopupV3Slots.reason(popup(3, "toast")))
    }

    @Test
    fun `back closes the toast first, then the bottom sheet, each with close`() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val transport = Transport(emptyList())
        val sheet = PopupV3Session(sdk, transport, { null }, popup(1, "bottom_sheet"), emptyMap(), Listener())
        sheet.start()
        val toast = PopupV3Session(sdk, transport, { null }, popup(2, "toast", frame = JSONObject().put("autoHideSeconds", 0)), emptyMap(), Listener())
        toast.start()
        idle()
        assertNull("0 — no timer", toast.autoHide)
        val sheetWindow = sheet.view!!.rootView as ViewGroup
        assertSame(sheetWindow, toast.view!!.parent)

        assertTrue(PopupV3Slots.backToToast(sheetWindow))
        idle()
        assertEquals(listOf(2 to "close"), transport.events)
        assertFalse(PopupV3Slots.backToToast(sheetWindow))

        // Тост в окне активити: «назад» активити закрывает его.
        val alone = PopupV3Session(sdk, transport, { null }, popup(3, "toast"), emptyMap(), Listener())
        sheet.close(sendEvent = true)
        idle()
        alone.start()
        idle()
        assertSame(activity.window.decorView, alone.view!!.parent)
        activity.onBackPressedDispatcher.onBackPressed()
        idle()
        assertEquals(listOf(2 to "close", 1 to "close", 3 to "close"), transport.events)
    }

    @Test
    fun `a tap on the overlay of a bottom sheet and a swipe of a toast close them with close`() {
        Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val transport = Transport(emptyList())
        val sheet = PopupV3Session(sdk, transport, { null }, popup(1, "bottom_sheet"), emptyMap(), Listener())
        sheet.start()
        idle()
        val overlay = sheet.view!!.getChildAt(0)
        assertTrue(overlay.isClickable)
        overlay.performClick()
        idle()
        assertEquals(listOf(1 to "close"), transport.events)

        val toast = PopupV3Session(sdk, transport, { null }, popup(2, "toast", "bottom"), emptyMap(), Listener())
        toast.start()
        idle()
        val root = toast.view!!
        measure(root)
        val y = screenTop(root.frame)
        drag(root.frame, y, y + 150, 300)
        idle()
        assertEquals(listOf(1 to "close", 2 to "close"), transport.events)
    }
}
