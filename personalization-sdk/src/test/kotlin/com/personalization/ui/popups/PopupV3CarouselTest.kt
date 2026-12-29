package com.personalization.ui.popups

import android.app.Activity
import android.graphics.drawable.GradientDrawable
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ScrollView
import android.widget.TextView
import com.bumptech.glide.Glide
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

    private fun View.measureAt(width: Int, height: Int? = null) {
        measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height ?: 0, if (height == null) View.MeasureSpec.UNSPECIFIED else View.MeasureSpec.EXACTLY))
        layout(0, 0, measuredWidth, measuredHeight)
    }

    /** Deliver an uncropped drawable without a network request, as Glide's ImageView target does. */
    private fun ImageView.deliver(width: Int, height: Int) {
        Glide.with(this).clear(this)
        setImageDrawable(GradientDrawable().apply { setSize(width, height) })
    }

    @Test
    fun `only JSON true opts in and invalid dimensions or a failed load restore the fallback`() {
        for (value in listOf(null, "true", 1, false)) {
            val view = render(design(three.take(1), "slideAutoHeight" to value))
            find(view, ImageView::class.java).single().deliver(320, 400)
            view.measureAt(320)
            assertEquals(220, view.getChildAt(0).height)
        }
        for (auto in listOf(false, true)) {
            val view = render(design(three.take(1), "slideAutoHeight" to auto, "slideHeight" to 180))
            val image = find(view, ImageView::class.java).single()
            view.measureAt(320)
            assertEquals(180, view.getChildAt(0).height)
            image.deliver(320, 400)
            view.measureAt(320)
            assertEquals(if (auto) 400 else 180, view.getChildAt(0).height)
            view.measureAt(0)
            assertEquals(180, view.getChildAt(0).height)
            image.deliver(0, 400)
            view.measureAt(320)
            assertEquals(180, view.getChildAt(0).height)
            image.deliver(320, 160)
            view.measureAt(320)
            image.setImageDrawable(null)
            view.measureAt(320)
            assertEquals(180, view.getChildAt(0).height)
        }
    }

    @Test
    fun `active drawable follows arrows next dots and swipes and resizes on a width change`() {
        val view = render(design(three + three.first(), "slideAutoHeight" to true))
        val viewport = view.getChildAt(0)
        val images = find(view, ImageView::class.java)
        fun checkHeight(expected: Int, width: Int = 320) {
            view.measureAt(width)
            assertEquals(expected, viewport.height)
            assertFalse(view.isLayoutRequested)
        }
        checkHeight(220)
        images[0].deliver(320, 400)
        checkHeight(400)
        checkHeight(200, 160)
        view.findViewWithTag<View>("slide-next").performClick()
        checkHeight(220)
        images[1].deliver(320, 160)
        images[2].deliver(320, 40)
        checkHeight(160)
        find(view, TextView::class.java).single { it.tag == "slide-button" && it.text.toString() == "Далее" }.performClick()
        checkHeight(220)
        swipe(viewport, -100f)
        checkHeight(80)
        (view.getChildAt(view.childCount - 1) as ViewGroup).getChildAt(0).performClick()
        checkHeight(400)
        assertFalse(view.isAutoplaying)
        assertTrue(calls.isEmpty())
    }

    @Test
    fun `autoplay remeasures cached images on every turn including wraparound`() {
        val view = render(design(three.take(2), "slideAutoHeight" to true, "slideIntervalMs" to 1000))
        val images = find(view, ImageView::class.java)
        images[0].deliver(320, 400)
        images[1].deliver(320, 160)
        for (height in listOf(400, 160, 400)) {
            view.measureAt(320)
            assertEquals(height, view.getChildAt(0).height)
            idle(1000)
        }
        assertTrue(view.isAutoplaying)
    }

    @Test
    fun `auto frames follow media and footer while fixed frames scroll through surrounding content`() {
        for (layout in listOf("modal", "bottom_sheet")) for (fixed in listOf(false, true)) {
            val frame = JSONObject("""{"width":320,"widthMode":"px","padding":0,"borderWidth":0}""")
            if (fixed) frame.put("heightMode", "px").put("height", 240)
            val design = JSONObject("""{"rows":[{"id":"r","columns":[100]}],"elements":[
                {"id":"before","type":"text","rowId":"r","style":{"message":"Before"}},
                {"id":"carousel","type":"slide","rowId":"r","style":{"slideAutoHeight":true,"slides":[
                    {"imageUrl":"https://cdn.test/portrait","message":"Caption","buttonText":"Next","buttonAction":"next"},
                    {"imageUrl":"https://cdn.test/wide","message":"Caption","buttonText":"Close","buttonAction":"close"}]}},
                {"id":"after","type":"text","rowId":"r","style":{"message":"After"}}
            ]}""").put("frameStyle", frame)
            val json = JSONObject().put("id", 1).put("layout", layout).put("trigger_type", "app_start").put("design", design)
            val popup = (PopupV3.parse(json) as PopupV3.Parsed.Ok).popup
            val root = PopupV3RootView(activity, popup, popup.design, emptyMap(), PopupV3State(), actions, null, true) {}
            activity.setContentView(root)
            root.measureAt(390, 800)
            val view = find(root, PopupV3SlideView::class.java).single()
            val images = find(view, ImageView::class.java)
            val scroll = find(root, ScrollView::class.java).single()
            images[0].deliver(320, 400)
            images[1].deliver(320, 40)
            root.measureAt(390, 800)
            val tall = root.frame.height
            assertEquals(400, view.getChildAt(0).height)
            assertEquals(fixed, scroll.canScrollVertically(1))
            if (fixed) {
                assertEquals(240, tall)
                scroll.scrollTo(0, 1000)
                assertTrue(scroll.scrollY > 0)
            }
            for (index in 0..1) {
                view.manual(index)
                root.measureAt(390, 800)
                val caption = find(view, TextView::class.java).single { it.isShown && it.text.toString() == "Caption" }
                val button = find(view, TextView::class.java).single { it.isShown && it.tag == "slide-button" }
                fun top(v: View) = IntArray(2).also(v::getLocationOnScreen)[1]
                val order = listOf(root.findViewWithTag<View>("before"), images[index], caption, button,
                    view.getChildAt(view.childCount - 1), root.findViewWithTag<View>("after"))
                order.zipWithNext().forEach { (a, b) ->
                    assertTrue(a.height > 0 && top(a) + a.height <= top(b))
                }
                if (layout == "bottom_sheet") assertEquals(800, root.frame.bottom)
            }
            assertEquals(80, view.getChildAt(0).height)
            assertEquals(if (fixed) tall else tall - 320, root.frame.height)
            assertEquals((scroll.getChildAt(0).height - scroll.height).coerceAtLeast(0), scroll.scrollY)
        }
    }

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
