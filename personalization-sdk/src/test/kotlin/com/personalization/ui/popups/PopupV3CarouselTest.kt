package com.personalization.ui.popups

import android.app.Activity
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import com.personalization.popups.PopupV3
import com.personalization.popups.PopupV3Design
import com.personalization.popups.PopupV3Element
import com.personalization.popups.PopupV3Links
import com.personalization.popups.PopupV3Specs
import com.personalization.popups.PopupV3Texts
import com.personalization.ui.components.PersonalizationProduct
import org.json.JSONArray
import org.json.JSONObject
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
import java.time.Duration

/** DEV-4953: карусель (`slide`) — разбор и умолчания, ссылки, навигация, автопрокрутка, события, свайп. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w390dp-h800dp-mdpi")
class PopupV3CarouselTest {

    private lateinit var activity: Activity
    private val calls = mutableListOf<String>()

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

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    }

    private fun slide(vararg pairs: Pair<String, Any?>) = JSONObject().apply { pairs.forEach { (k, v) -> put(k, v ?: JSONObject.NULL) } }

    private fun design(slides: List<JSONObject>, vararg style: Pair<String, Any?>, variables: JSONObject? = null, layout: String = "modal"): PopupV3 {
        val styleJson = JSONObject().put("slides", JSONArray(slides))
        style.forEach { (k, v) -> styleJson.put(k, v ?: JSONObject.NULL) }
        val design = JSONObject()
            .put("rows", JSONArray().put(JSONObject().put("id", "r").put("columns", JSONArray().put(100))))
            .put("elements", JSONArray().put(JSONObject().put("id", "c").put("type", "slide").put("rowId", "r").put("partIndex", 0).put("style", styleJson)))
        variables?.let { design.put("variables", it) }
        val json = JSONObject().put("id", 1).put("layout", layout).put("placement", "bottom").put("trigger_type", "app_start").put("design", design)
        return (PopupV3.parse(json) as PopupV3.Parsed.Ok).popup
    }

    private fun element(popup: PopupV3): PopupV3Element = popup.design.elements.single()

    private fun spec(popup: PopupV3) = PopupV3Specs.carousel(element(popup), PopupV3Texts())

    private val three = listOf(
        slide("imageUrl" to "https://cdn.example.com/1.jpg", "message" to "**Первый**", "linkHref" to "https://shop.example.com/1"),
        slide("imageUrl" to "https://cdn.example.com/2.jpg", "buttonText" to "Далее", "buttonAction" to "next"),
        slide("message" to "Третий", "buttonText" to "Закрыть", "buttonAction" to "close")
    )

    private fun ctx() = PopupV3RenderContext(activity, PopupV3Texts(), emptyMap(), PopupV3State(), actions, null, 390, 800)

    /** Карусель в окне активити, шириной 358. */
    private fun render(popup: PopupV3): PopupV3SlideView {
        val content = PopupV3Renderer.content(popup.design, ctx()) as ViewGroup
        val root = FrameLayout(activity)
        root.addView(content, ViewGroup.LayoutParams(358, ViewGroup.LayoutParams.WRAP_CONTENT))
        activity.setContentView(root)
        root.measure(View.MeasureSpec.makeMeasureSpec(358, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        root.layout(0, 0, 358, root.measuredHeight)
        return find(root, PopupV3SlideView::class.java).single()
    }

    private fun <T : View> find(view: View, type: Class<T>): List<T> = when {
        type.isInstance(view) -> listOf(type.cast(view)!!)
        view is ViewGroup -> (0 until view.childCount).flatMap { find(view.getChildAt(it), type) }
        else -> emptyList()
    }

    private fun idle(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    @Test
    fun `each dot is read as its slide by number`() {
        val texts = PopupV3Texts(slide = { number -> "Слайд №$number" })
        val content = PopupV3Renderer.content(design(three).design, PopupV3RenderContext(activity, texts, emptyMap(), PopupV3State(), actions, null, 390, 800))
        fun all(view: View): List<View> = listOf(view) + if (view is ViewGroup) (0 until view.childCount).flatMap { all(view.getChildAt(it)) } else emptyList()
        assertEquals(listOf("Слайд №1", "Слайд №2", "Слайд №3"), all(content).mapNotNull { it.contentDescription?.toString() }.filter { it.startsWith("Слайд") })
        assertEquals("Slide 10", popupTexts(activity).slide(10))
    }

    // --- Разбор ---

    @Test
    fun `defaults of the compiler, limits and flags`() {
        val spec = spec(design(three))
        assertEquals(3, spec.slides.size)
        assertEquals(220.0, spec.height, 0.0)
        assertTrue(spec.autoplay)
        assertEquals(4000L, spec.intervalMs)
        assertTrue(spec.showArrows)
        assertTrue(spec.showDots)
        assertEquals("cover", spec.fit)
        assertEquals(0xFF0F172A.toInt(), spec.background)
        assertEquals(0xFFFFFFFF.toInt(), spec.textColor)
        assertEquals(12.0, spec.radius, 0.0)
        assertEquals(0.0, spec.borderWidth, 0.0)
        assertEquals("center", spec.align)
        assertEquals(16.0, spec.fontSize, 0.0)
        assertEquals(600.0, spec.fontWeight, 0.0)
        assertEquals(0xFFFFFFFF.toInt(), spec.buttonBackground)
        assertEquals(0xFF0F172A.toInt(), spec.buttonTextColor)
        assertEquals(10.0, spec.buttonRadius, 0.0)
        // Коробка элемента прозрачная: фон и рамку рисует карусель.
        val box = PopupV3Specs.box(element(design(three)))
        assertEquals(0, box.background)
        assertEquals(0.0, box.paddingX, 0.0)

        val own = spec(design(three, "slideHeight" to 40, "slideIntervalMs" to 200, "slideAutoplay" to false, "slideShowArrows" to false, "imageObjectFit" to "contain"))
        assertEquals(80.0, own.height, 0.0)
        assertEquals(1000L, own.intervalMs)
        assertFalse(own.autoplay)
        assertFalse(own.showArrows)
        assertEquals("contain", own.fit)

        val one = spec(design(listOf(three[0])))
        assertFalse("one slide — no arrows, dots, autoplay", one.showArrows || one.showDots || one.autoplay)

        val many = spec(design((1..15).map { slide("message" to "s$it") } + listOf(slide())))
        assertEquals(12, many.slides.size)
        val objects = spec(design(listOf(three[0])).let { design(listOf(three[0])) })
        assertEquals(1, objects.slides.size)
    }

    @Test
    fun `button links fall back to the slide link, a link button without an address is not shown, unsafe schemes are not opened`() {
        val slides = spec(
            design(
                listOf(
                    slide("linkHref" to "https://shop.example.com/a", "buttonText" to "Купить"),
                    slide("buttonText" to "В корзину", "buttonHref" to "{{cart}}", "buttonAction" to "unknown"),
                    slide("buttonText" to "Никуда"),
                    slide("linkHref" to "javascript:alert(1)", "buttonText" to "Плохо", "buttonHref" to "data:text/html,x"),
                    slide("linkHref" to "file:///etc/hosts", "imageUrl" to "ftp://cdn/1.jpg"),
                    slide("linkHref" to "mailto:a@b.c", "buttonHref" to "tel:+7900", "buttonText" to "Позвонить"),
                    slide("linkHref" to "myapp://promo", "buttonText" to "   ")
                ),
                variables = JSONObject().put("cart", "https://shop.example.com/cart").put("cart_android", "myapp://cart")
            )
        ).slides
        assertEquals("https://shop.example.com/a", slides[0].buttonHref)
        assertTrue(slides[0].hasButton)
        assertEquals("link", slides[1].buttonAction)
        assertEquals("the platform variable", "myapp://cart", slides[1].buttonHref)
        assertFalse(slides[2].hasButton)
        assertNull(slides[3].href)
        assertFalse(slides[3].hasButton)
        assertNull(slides[4].href)
        assertNull("only http(s) images", slides[4].imageUrl)
        assertEquals("mailto:a@b.c", slides[5].href)
        assertEquals("tel:+7900", slides[5].buttonHref)
        assertEquals("myapp://promo", slides[6].href)
        assertFalse("blank text — no button", slides[6].hasButton)
        assertNull(PopupV3Links.safe("FILE:/x"))
        assertNull(PopupV3Links.safe(" vbscript:x"))
    }

    @Test
    fun `slide images go to the preload, the element is known to mobile`() {
        val popup = design(three)
        assertEquals(listOf("https://cdn.example.com/1.jpg", "https://cdn.example.com/2.jpg"), popup.design.imageUrls)
        assertTrue(PopupV3Element.SLIDE in PopupV3Element.TYPES)
        assertTrue(element(popup).stretch)
    }

    // --- На экране ---

    @Test
    fun `arrows and dots navigate in a circle and send no click, a manual switch stops the autoplay`() {
        val view = render(design(three))
        assertEquals(0, view.index)
        assertEquals(220, view.getChildAt(0).height)
        view.findViewWithTag<View>("slide-prev").performClick()
        assertEquals("prev on the first goes to the last", 2, view.index)
        assertFalse(view.isAutoplaying)
        view.findViewWithTag<View>("slide-next").performClick()
        assertEquals(0, view.index)
        assertTrue(calls.isEmpty())
        idle(20_000)
        assertEquals("no autoplay after a manual switch", 0, view.index)
    }

    @Test
    fun `autoplay goes round by its interval and stops when the popup is closed`() {
        val view = render(design(three, "slideIntervalMs" to 1500))
        idle(1_500)
        assertEquals(1, view.index)
        idle(3_000)
        assertEquals("round", 0, view.index)
        (view.rootView as? ViewGroup)?.let { activity.setContentView(View(activity)) }
        idle(10_000)
        assertEquals(0, view.index)
        assertTrue(calls.isEmpty())
    }

    @Test
    fun `next does nothing on the last slide, close closes, links send click`() {
        val view = render(design(three, "slideAutoplay" to false))
        val slides = (view.getChildAt(0) as ViewGroup)
        slides.getChildAt(0).performClick()
        assertEquals(listOf("click", "link https://shop.example.com/1"), calls)
        calls.clear()
        find(slides.getChildAt(1), TextView::class.java).single { it.tag == "slide-button" }.performClick()
        assertEquals(1, view.index)
        assertTrue("next is navigation", calls.isEmpty())
        val close = find(slides.getChildAt(2), TextView::class.java).single { it.tag == "slide-button" }
        view.manual(2)
        close.performClick()
        assertEquals(listOf("close"), calls)

        val last = render(design(listOf(three[0], three[1]), "slideAutoplay" to false))
        last.manual(1)
        find((last.getChildAt(0) as ViewGroup).getChildAt(1), TextView::class.java).single { it.tag == "slide-button" }.performClick()
        assertEquals("next on the last does nothing", 1, last.index)
    }

    private fun swipe(view: View, dx: Float, dy: Float = 0f) {
        val location = IntArray(2).also(view::getLocationOnScreen)
        val x = location[0] + 200f
        val y = location[1] + 50f
        val start = SystemClock.uptimeMillis()
        fun send(action: Int, t: Long, px: Float, py: Float) {
            val event = MotionEvent.obtain(start, t, action, px, py, 0)
            event.offsetLocation(-location[0].toFloat(), -location[1].toFloat())
            view.dispatchTouchEvent(event)
        }
        send(MotionEvent.ACTION_DOWN, start, x, y)
        (1..5).forEach { send(MotionEvent.ACTION_MOVE, start + it * 40L, x + dx * it / 5, y + dy * it / 5) }
        send(MotionEvent.ACTION_UP, start + 200, x + dx, y + dy)
    }

    @Test
    fun `a swipe pages without wrapping at the edges, short or vertical ones do not, and it sends no click`() {
        val view = render(design(three))
        val viewport = view.getChildAt(0)
        swipe(viewport, 100f)
        assertEquals("no wrap at the first", 0, view.index)
        swipe(viewport, -30f)
        assertEquals("shorter than 40", 0, view.index)
        swipe(viewport, -60f, -120f)
        assertEquals("vertical", 0, view.index)
        swipe(viewport, -100f)
        assertEquals(1, view.index)
        assertFalse(view.isAutoplaying)
        swipe(viewport, -100f)
        swipe(viewport, -100f)
        assertEquals("no wrap at the last", 2, view.index)
        assertTrue(calls.isEmpty())
    }

    @Test
    fun `a horizontal swipe on a carousel inside a bottom sheet does not close the sheet`() {
        val popup = design(three, layout = "bottom_sheet")
        val root = PopupV3RootView(activity, popup, popup.design, emptyMap(), PopupV3State(), actions, null, blocking = true) {}
        activity.setContentView(root)
        root.measure(View.MeasureSpec.makeMeasureSpec(390, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, 390, 800)
        val carousel = find(root, PopupV3SlideView::class.java).single()
        val viewport = carousel.getChildAt(0)
        val frame = root.frame
        // Жест — через рамку, как с пальца: горизонтальный с уходом вниз.
        val vp = IntArray(2).also(viewport::getLocationOnScreen)
        val fr = IntArray(2).also(frame::getLocationOnScreen)
        val x = vp[0] + 200f
        val y = vp[1] + 50f
        val start = SystemClock.uptimeMillis()
        fun send(action: Int, t: Long, px: Float, py: Float) {
            val event = MotionEvent.obtain(start, t, action, px, py, 0)
            event.offsetLocation(-fr[0].toFloat(), -fr[1].toFloat())
            frame.dispatchTouchEvent(event)
        }
        send(MotionEvent.ACTION_DOWN, start, x, y)
        listOf(-20f to 5f, -60f to 30f, -120f to 90f, -160f to 120f).forEachIndexed { i, (dx, dy) -> send(MotionEvent.ACTION_MOVE, start + (i + 1) * 30L, x + dx, y + dy) }
        send(MotionEvent.ACTION_UP, start + 150, x - 160f, y + 120f)
        assertEquals(1, carousel.index)
        assertEquals(0f, frame.translationY)
        assertTrue("no close", calls.isEmpty())
    }

    @Test
    fun `a carousel without slides is not drawn`() {
        val popup = design(emptyList())
        val view = PopupV3Renderer.element(popup.design.elements.single(), ctx())
        assertNull(view)
        assertTrue(PopupV3Design.parse(JSONObject()).isEmpty)
    }
}
