package com.personalization.ui.widgets

import android.app.Activity
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.core.graphics.Insets
import com.bumptech.glide.load.resource.gif.GifDrawable
import com.personalization.Product
import com.personalization.stories.models.Slide
import com.personalization.stories.models.elements.ButtonElement
import com.personalization.stories.models.elements.TextBlockElement
import com.personalization.ui.components.PersonalizationButton
import com.personalization.ui.components.PersonalizationStoryTextBlock
import com.personalization.ui.components.PersonalizationStoryUsedProducts
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** DEV-4949: free layout of a slide — the 9:16 canvas, frames, layers, `image` elements. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w360dp-h780dp-xxhdpi")
class StoriesFreeLayoutTest {

    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val host = Host()

    private val poll = """{"type":"poll","uniqid":"poll","poll_type":"mini_poll","y_offset":60,
        "poll":{"kind":"single_choice","code":"c1","question":"Кофе?","options":[{"id":1,"label":"Да"},{"id":2,"label":"Нет"}]},
        "frame":{"x":10,"y":60,"w":80}}"""

    /** Background → image → text → poll → button, the slide of the acceptance criterion. */
    private val freeSlide = """{"id":"7","type":"image","background":"https://cdn.test/bg.jpg","layout":2,"elements":[
        {"type":"image","uniqid":"a1","src":"https://cdn.test/sticker.png","fit":"cover","border_radius":24,"frame":{"x":10,"y":20,"w":40,"h":22.5}},
        {"type":"text_block","uniqid":"b2","text_input":"Привет","y_offset":45,"frame":{"x":5,"y":45,"w":90}},
        $poll,
        {"type":"button","uniqid":"button","title":"Купить","link":"https://shop.test","frame":{"x":20,"y":85,"w":60,"h":8}}]}"""

    // --- Parsing -------------------------------------------------------------------------------

    @Test
    fun `frames are percents of the canvas clamped into it, text and polls have no height`() {
        fun frame(json: String, auto: Boolean = false) = StoriesLayout.frameOf(JSONObject("""{"frame":$json}"""), auto)
        assertEquals(StoryFrame(10.0, 20.0, 40.0, 22.5), frame("""{"x":10,"y":20,"w":40,"h":22.5}"""))
        assertEquals("width 2…100, the corner keeps the frame inside", StoryFrame(0.0, 98.0, 100.0, 2.0), frame("""{"x":-5,"y":120,"w":150,"h":0.5}"""))
        assertEquals(StoryFrame(60.0, 50.0, 40.0, 50.0), frame("""{"x":90,"y":80,"w":40,"h":50}"""))
        assertEquals("auto height", StoryFrame(5.0, 98.0, 90.0, null), frame("""{"x":5,"y":99,"w":90}""", auto = true))
        assertNull("a button needs h", frame("""{"x":5,"y":45,"w":90}"""))
        assertNull("numbers only, as typeof number in JS", frame("""{"x":"5","y":45,"w":90}""", auto = true))
        assertNull(StoriesLayout.frameOf(JSONObject("""{"frame":null}"""), true))
        assertNull(StoriesLayout.frameOf(JSONObject("{}"), true))
    }

    @Test
    fun `the layers keep the order of the elements, the first one at the bottom`() {
        val slide = Slide(JSONObject(freeSlide))
        assertTrue(slide.isFreeLayout)
        val layers = slide.layers.map { it.element }
        assertEquals(4, layers.size)
        assertTrue(layers[0] is StoryImageElement)
        assertTrue(layers[1] is TextBlockElement)
        assertSame(slide.polls.single(), layers[2])
        assertTrue(layers[3] is ButtonElement)
        assertEquals(StoryFrame(20.0, 85.0, 60.0, 8.0), slide.layers[3].frame)
        // The elements of V1 are as before: the image is not one of them.
        assertEquals(2, slide.getElements().size)
    }

    @Test
    fun `an image element has its link, fit, radius and animation, only in the free layout`() {
        fun image(json: String) = StoryImageElement.parse(JSONObject(json))
        val cover = image("""{"src":"https://cdn.test/a.png","fit":"cover","border_radius":250,"animation":"zoom","animation_duration":800}""")!!
        assertEquals(StoryImageElement.Fit.COVER, cover.fit)
        assertEquals("0–200", 200, cover.borderRadius)
        assertEquals(StoryAnimation(StoryAnimation.Type.ZOOM, 0, 800), cover.animation)
        val plain = image("""{"src":"http://cdn.test/a.png","fit":"fill","border_radius":12.6}""")!!
        assertEquals(StoryImageElement.Fit.CONTAIN, plain.fit)
        assertEquals(13, plain.borderRadius)
        assertNull(plain.animation)
        assertNull(image("""{"src":"data:image/png;base64,AA"}"""))
        assertNull(image("""{"fit":"cover"}"""))

        // Without layout 2 there are neither images nor layers; "2" as a string is no free layout.
        val vertical = Slide(JSONObject(freeSlide.replace(""""layout":2,""", "")))
        assertFalse(vertical.isFreeLayout)
        assertTrue(vertical.layers.isEmpty())
        assertTrue(Slide(JSONObject(freeSlide.replace(""""layout":2""", """"layout":"2""""))).layers.isEmpty())
        // An image without a frame is skipped.
        val unframed = Slide(JSONObject("""{"id":"1","layout":2,"elements":[{"type":"image","src":"https://cdn.test/a.png"}]}"""))
        assertTrue(unframed.layers.isEmpty())
    }

    @Test
    fun `the canvas is 9 to 16 fitted into the window and centred`() {
        val tall = StoriesLayout.canvasRect(1080, 2340, 3f)
        assertEquals(1080f, tall.width, 0.01f)
        assertEquals(1080f * 711 / 400, tall.height, 0.01f)
        assertEquals(0f, tall.left, 0.01f)
        assertEquals((2340 - 1080f * 711 / 400) / 2, tall.top, 0.01f)
        assertEquals(1080f / 1200, tall.scale, 0.0001f)
        val wide = StoriesLayout.canvasRect(2000, 1422, 2f)
        assertEquals(1422f, wide.height, 0.01f)
        assertEquals(800f, wide.width, 0.01f)
        assertEquals(600f, wide.left, 0.01f)
        assertEquals(1f, wide.scale, 0.0001f)
        assertEquals(0f, StoriesLayout.canvasRect(0, 100, 1f).scale)
    }

    // --- The slide -----------------------------------------------------------------------------

    @Test
    fun `the elements stand on the canvas by their frames in the order of layers and scale with it`() {
        host.v3 = true
        val view = laidOut(Slide(JSONObject(freeSlide)))
        val canvas = view.canvas!!
        val rect = canvas.rect
        val density = view.resources.displayMetrics.density
        // A tall window: the canvas takes the width, the background stays above and below it.
        assertEquals(view.width.toFloat(), rect.width, 1f)
        assertTrue(rect.top > 0f)
        assertEquals(rect.width / (400 * density), canvas.layer.scaleX, 0.001f)
        assertEquals(canvas.layer.scaleX, canvas.layer.scaleY, 0f)

        val layer = canvas.layer
        val children = (0 until layer.childCount).map { layer.getChildAt(it) }
        assertTrue(children[0] is StoryLayerImageView)
        assertTrue(children[1] is PersonalizationStoryTextBlock)
        assertTrue(children[2] is StoryPollView)
        assertTrue(children[3] is PersonalizationButton)

        // Places on the screen: percents of the fitted canvas.
        fun assertAt(child: View, x: Float, y: Float, w: Float, h: Float?) {
            val (left, top) = screen(child, canvas)
            assertEquals("x of $child", rect.left + rect.width * x / 100, left, 2f)
            assertEquals("y of $child", rect.top + rect.height * y / 100, top, 2f)
            assertEquals("w of $child", rect.width * w / 100, child.width * rect.scale, 2f)
            if (h != null) assertEquals("h of $child", rect.height * h / 100, child.height * rect.scale, 2f)
        }
        assertAt(children[0], 10f, 20f, 40f, 22.5f)
        assertAt(children[1], 5f, 45f, 90f, null)
        assertAt(children[2], 10f, 60f, 80f, null)
        assertAt(children[3], 20f, 85f, 60f, 8f)

        // The px sizes are the ones of the 400 px canvas: one canvas px is one dp of the design size.
        val image = children[0] as StoryLayerImageView
        assertEquals(ImageView.ScaleType.CENTER_CROP, image.scaleType)
        assertEquals(24 * density, image.cornerRadiusPx, 0.01f)
        assertTrue(image.clipToOutline)
        assertTrue(host.images.contains("https://cdn.test/sticker.png"))
        val text = children[1] as PersonalizationStoryTextBlock
        assertEquals("the kit's body size of the canvas", 16f, text.textSizeSp)
        // Not in the column: the vertical layout draws neither the text nor the button.
        assertEquals(1, view.all().filterIsInstance<PersonalizationStoryTextBlock>().size)
        assertEquals(1, view.all().filterIsInstance<PersonalizationButton>().count { it.text == "Купить" })
        assertEquals("the poll is on the canvas only", listOf(children[2]), view.pollCards)

        // The canvas lies above the background, under the navigation.
        val index = (0 until view.childCount).map { view.getChildAt(it) }
        assertTrue(index.indexOf(canvas) > index.indexOfFirst { it is StoryOverlayView || it is StoryTouchLayer })
        assertTrue(index.indexOf(canvas) < index.indexOf(view.navigation.parent as View))
    }

    @Test
    fun `taps go through the image and the empty canvas to the slide, the button takes its own`() {
        host.v3 = true
        val view = laidOut(Slide(JSONObject(freeSlide)))
        val layer = view.canvas!!.layer
        tap(view, layer.getChildAt(0))
        assertEquals("the image is no link", 1, host.taps.size)
        val rect = view.canvas!!.rect
        tapAt(view, rect.left + rect.width * 0.95f, rect.top + rect.height * 0.05f)
        assertEquals(2, host.taps.size)
        tap(view, layer.getChildAt(3))
        assertEquals(listOf("https://shop.test"), host.buttons)
        assertEquals(2, host.taps.size)
    }

    @Test
    fun `an image appears with its animation on the clock of the slide`() {
        host.v3 = true
        val slide = Slide(JSONObject("""{"id":"1","type":"image","background":"https://cdn.test/bg.jpg","layout":2,"elements":[
            {"type":"image","src":"https://cdn.test/a.png","animation":"fade","animation_delay":200,"animation_duration":400,"frame":{"x":0,"y":0,"w":50,"h":50}}]}"""))
        val view = laidOut(slide)
        val image = view.canvas!!.layer.getChildAt(0)
        assertEquals(View.INVISIBLE, image.visibility)
        view.advanceAppearance(400)
        assertEquals(View.VISIBLE, image.visibility)
        assertTrue(image.alpha > 0f && image.alpha < 1f)
        view.advanceAppearance(400)
        assertEquals(1f, image.alpha)
        view.stopAnimation()
        assertEquals(View.INVISIBLE, image.visibility)
    }

    @Test
    fun `the products button stands on the canvas by its frame and opens the carousel as before`() {
        host.v3 = true
        val slide = Slide(JSONObject("""{"id":"1","type":"image","background":"https://cdn.test/bg.jpg","layout":2,"elements":[
            {"type":"products","uniqid":"products","labels":{"show_carousel":"Товары","hide_carousel":"Скрыть"},
             "products":[{"id":"p1","name":"Кеды","price":100}],"frame":{"x":30,"y":70,"w":40,"h":6}}]}"""))
        val view = laidOut(slide)
        val button = view.canvas!!.layer.getChildAt(0) as PersonalizationButton
        assertEquals("Товары", button.text)
        val used = view.all().filterIsInstance<PersonalizationStoryUsedProducts>().single()
        assertFalse("collapsed: no toggle of its own", used.all().filterIsInstance<PersonalizationButton>().any { it.isShown })
        tap(view, button)
        assertTrue(used.expanded)
        assertEquals(listOf(true), host.sheets)
        assertTrue(used.all().filterIsInstance<PersonalizationButton>().any { it.isShown && it.text == "Скрыть" })
        used.expanded = false
        assertEquals(View.VISIBLE, button.visibility)

        // The vertical layout keeps the toggle at the bottom.
        val vertical = laidOut(Slide(JSONObject("""{"id":"1","type":"image","background":"https://cdn.test/bg.jpg","elements":[
            {"type":"products","products":[{"id":"p1","name":"Кеды","price":100}],"frame":{"x":30,"y":70,"w":40,"h":6}}]}""")))
        assertNull(vertical.canvas)
        assertTrue(vertical.all().filterIsInstance<PersonalizationStoryUsedProducts>().single().all()
            .filterIsInstance<PersonalizationButton>().any { it.isShown })
    }

    @Test
    fun `a poll card that does not fit is raised in the coordinates of the canvas`() {
        host.v3 = true
        val slide = Slide(JSONObject("""{"id":"1","type":"image","background":"https://cdn.test/bg.jpg","layout":2,"elements":[
            ${poll.replace(""""y":60""", """"y":95""")}]}"""))
        val view = laidOut(slide)
        val layer = view.canvas!!.layer
        val card = layer.getChildAt(0)
        val margin = view.resources.getDimensionPixelSize(com.personalization.R.dimen.personalization_spacing_xl)
        assertEquals(layer.height - card.height - margin, card.top)
        assertEquals((layer.width * 0.8).toInt().toFloat(), card.width.toFloat(), 1f)
        assertEquals(30, StoryCanvasLayer.cardTop(30, 100, 50, 10))
        assertEquals(40, StoryCanvasLayer.cardTop(60, 100, 50, 10))
        assertEquals("not above the top", 0, StoryCanvasLayer.cardTop(60, 100, 150, 10))
    }

    @Test
    fun `a slide without layout, the old feed and elements without frames are drawn as before`() {
        host.v3 = true
        val vertical = laidOut(Slide(JSONObject(freeSlide.replace(""""layout":2,""", ""))))
        assertNull(vertical.canvas)
        assertFalse(vertical.all().any { it is StoryLayerImageView })
        assertTrue(vertical.all().filterIsInstance<PersonalizationStoryTextBlock>().single().parent is StoryTextBlockLayer)
        assertTrue(vertical.pollCards.single().parent is StoryPollLayer)

        host.v3 = false
        assertNull("the free layout is API v3 only", laidOut(Slide(JSONObject(freeSlide))).canvas)

        host.v3 = true
        val mixed = laidOut(Slide(JSONObject("""{"id":"1","type":"image","background":"https://cdn.test/bg.jpg","layout":2,"elements":[
            {"type":"text_block","text_input":"Без рамки","y_offset":10},
            {"type":"text_block","text_input":"На холсте","frame":{"x":0,"y":0,"w":50}},
            {"type":"button","title":"Внизу"},
            {"type":"sticker","frame":{"x":0,"y":0,"w":50,"h":50}}]}""")))
        val blocks = mixed.all().filterIsInstance<PersonalizationStoryTextBlock>()
        assertTrue(blocks.single { it.text.toString() == "Без рамки" }.parent is StoryTextBlockLayer)
        assertTrue(blocks.single { it.text.toString() == "На холсте" }.parent is StoryCanvasLayer)
        assertFalse(mixed.all().filterIsInstance<PersonalizationButton>().single { it.text == "Внизу" }.parent is StoryCanvasLayer)
        assertEquals("unknown types are skipped", 1, mixed.canvas!!.layer.childCount)
    }

    // --- Helpers -------------------------------------------------------------------------------

    private fun laidOut(slide: Slide): StorySlideView =
        StorySlideView(activity, 0, 0, slide, 1, host, null, 5).also { view ->
            activity.setContentView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            shadowOf(Looper.getMainLooper()).idle()
            assertNotNull(view.parent)
        }

    /** Left and top of [child] on the canvas in the px of the slide. */
    private fun screen(child: View, canvas: StoryCanvasView): Pair<Float, Float> {
        val layer = canvas.layer
        return layer.translationX + child.left * layer.scaleX to layer.translationY + child.top * layer.scaleY
    }

    private fun tap(view: StorySlideView, child: View) {
        val (left, top) = screen(child, view.canvas!!)
        val scale = view.canvas!!.layer.scaleX
        tapAt(view, left + child.width * scale / 2, top + child.height * scale / 2)
    }

    private fun tapAt(view: StorySlideView, x: Float, y: Float) {
        val now = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0)
        view.dispatchTouchEvent(down)
        view.dispatchTouchEvent(MotionEvent.obtain(now, now + 50, MotionEvent.ACTION_UP, x, y, 0))
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun View.all(): List<View> =
        if (this !is ViewGroup) listOf(this) else listOf(this) + (0 until childCount).flatMap { getChildAt(it).all() }

    private class Host : StorySlideHost {
        override val texts = StoriesTexts("Promo code", "Copied", "More info", "Used products", "Hide products", "Retry", "Close", "Sound on", "Sound off", "Share")
        override var v3 = false
        override val muted = true
        override var sheetOpen = false
        override val insets: Insets = Insets.NONE
        override val polls = StoryPollsContext(FakePollsTransport(), PollTexts.DEFAULTS)
        val images = mutableListOf<String>()
        val taps = mutableListOf<Float>()
        val buttons = mutableListOf<String>()
        val sheets = mutableListOf<Boolean>()

        override fun loadImage(view: ImageView, url: String, onReady: (() -> Unit)?, onFailed: (() -> Unit)?) {
            images += url
        }

        override fun loadSlideImage(view: ImageView, url: String, onAnimation: (Long?, GifDrawable) -> Unit, onReady: () -> Unit, onFailed: () -> Unit) = Unit
        override fun onTap(x: Float, width: Int, rtl: Boolean) {
            taps += x
        }

        override fun onHold(hold: Boolean) = Unit
        override fun onOutsideSheetTap() = Unit
        override fun onSheet(open: Boolean) {
            sheetOpen = open
            sheets += open
        }

        override fun onButton(button: ButtonElement, product: Product?) {
            buttons += button.link
        }

        override fun onProduct(product: Product) = Unit
        override fun onCarouselProduct(product: Product) = Unit
        override fun onPromoCopied() = Unit
        override fun onSoundToggle() = Unit
        override fun onRetry(view: StorySlideView) = Unit
        override fun onClose() = Unit
        override fun onShare(url: String) = Unit
    }
}
