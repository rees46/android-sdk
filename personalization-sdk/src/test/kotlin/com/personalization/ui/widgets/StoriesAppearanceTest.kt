package com.personalization.ui.widgets

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Looper
import android.provider.Settings
import android.view.Choreographer
import android.view.View
import android.view.ViewGroup
import com.personalization.SDK
import com.personalization.core.BridgeApi
import com.personalization.stories.StoriesManager
import com.personalization.stories.models.Slide
import com.personalization.stories.models.elements.ButtonElement
import com.personalization.ui.components.PersonalizationButton
import com.personalization.ui.components.PersonalizationStoryTextBlock
import io.mockk.every
import io.mockk.mockk
import java.time.Duration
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

/** DEV-4948: the overlay of a slide, the appearance animations of its elements, the border of its buttons. */
@OptIn(BridgeApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class StoriesAppearanceTest {

    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val sdk = mockk<SDK>(relaxed = true)

    @Before
    fun setUp() {
        every { sdk.storiesManager } returns mockk<StoriesManager>(relaxed = true)
        every { sdk.getDid() } returns "did1"
        every { sdk.getUserSettingsValueUseCase.getShopId() } returns "shop1"
        every { sdk.sessionId } returns "sid1"
        every { sdk.segments.getAbGroup() } returns "A"
        every { sdk.requestStream } returns "android"
        every { sdk.popupsV3 } returns null
        StoriesApiV3.runner = { it.run() }
        StoriesApiV3.http = StoriesApiV3.Http { _, _, _ -> StoriesApiV3.Response(200, """{"status":"success"}""") }
    }

    @After
    fun tearDown() {
        Settings.Global.putFloat(activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        StoriesApiV3.runner = { Thread(it).start() }
        StoriesApiV3.http = StoriesApiV3.defaultHttp
        ShadowDialog.getShownDialogs().forEach { it.dismiss() }
        idle()
    }

    // --- Parsing -----------------------------------------------------------------------------------

    @Test
    fun `the overlay is its colour with opacity of 100, none without the key or at 0`() {
        fun overlay(json: String) = StoriesAppearance.overlayColor(JSONObject(json))
        assertEquals(Color.argb(102, 0x1F, 0x22, 0x29), overlay("""{"color":"#1f2229","opacity":40}"""))
        assertEquals(Color.argb(255, 255, 255, 255), overlay("""{"color":"#fff","opacity":150}"""))
        assertEquals("not a hex colour is black", Color.argb(128, 0, 0, 0), overlay("""{"color":"red","opacity":50}"""))
        assertNull(overlay("""{"color":"#000000","opacity":0}"""))
        assertNull(overlay("""{"color":"#000000"}"""))
        assertNull(StoriesAppearance.overlayColor(null))
        assertEquals(Color.argb(102, 0, 0, 0), slide("""{"color":"#000000","opacity":40}""").overlayColor)
        assertNull(Slide(JSONObject("""{"id":"1"}""")).overlayColor)
    }

    @Test
    fun `an animation is known types only, its delay and duration are clamped to the bounds of the contract`() {
        fun of(json: String) = StoryAnimation.of(JSONObject(json))
        assertEquals(StoryAnimation(StoryAnimation.Type.SLIDE_UP, 300, 500), of("""{"animation":"slide_up","animation_delay":300,"animation_duration":500}"""))
        assertEquals("defaults 0 and 500", StoryAnimation(StoryAnimation.Type.ZOOM, 0, 500), of("""{"animation":"zoom"}"""))
        assertEquals(StoryAnimation(StoryAnimation.Type.FADE, 10_000, 3_000), of("""{"animation":"fade","animation_delay":20000,"animation_duration":9000}"""))
        assertEquals(StoryAnimation(StoryAnimation.Type.FADE, 0, 100), of("""{"animation":"fade","animation_delay":-5,"animation_duration":10}"""))
        assertNull(of("""{"animation":"none"}"""))
        assertNull(of("""{"animation_delay":300}"""))
        val types = listOf("fade", "slide_up", "slide_down", "slide_left", "slide_right", "zoom")
        assertEquals(types, types.map { of("""{"animation":"$it"}""")!!.type.value })
    }

    @Test
    fun `the button border needs a width and a colour, the radius is 0 to 28, without keys the kit's look`() {
        fun button(json: String) = ButtonElement(JSONObject("""{"type":"button","title":"Go",$json}"""))
        val full = button(""""border_radius":12,"border_width":2,"border_color":"#ffffff"""")
        assertEquals(12, full.borderRadius)
        assertEquals(2, full.borderWidth)
        assertEquals(Color.WHITE, full.borderColor)
        assertEquals(28, button(""""border_radius":40""").borderRadius)
        assertEquals(0, button(""""border_radius":0""").borderRadius)
        assertEquals(4, button(""""border_width":9,"border_color":"#000"""").borderWidth)
        assertEquals("no colour — no border", 0, button(""""border_width":2""").borderWidth)
        assertNull(button(""""border_color":"#000"""").borderColor)
        val plain = button(""""background":"#000"""")
        assertNull(plain.borderRadius)
        assertEquals(0, plain.borderWidth)
        assertNull(plain.animation)
    }

    // --- Animator ----------------------------------------------------------------------------------

    @Test
    fun `an element is invisible until its delay, then comes from its start state with ease-out, reset starts again`() {
        val animator = StoryAppearanceAnimator(reduced = false)
        val view = View(activity)
        animator.add(view, StoryAnimation(StoryAnimation.Type.SLIDE_UP, 300, 500))
        val shift = 32 * activity.resources.displayMetrics.density
        assertEquals(View.INVISIBLE, view.visibility)
        assertEquals(0f, view.alpha)
        assertEquals(shift, view.translationY, 0.01f)
        animator.advance(300)
        assertEquals(View.INVISIBLE, view.visibility)
        animator.advance(250)
        val half = view.alpha
        assertEquals(View.VISIBLE, view.visibility)
        assertTrue("ease-out is past the middle at half the time: $half", half > 0.5f && half < 1f)
        assertEquals(shift * (1 - half), view.translationY, 0.01f)
        animator.advance(250)
        assertEquals(1f, view.alpha)
        assertEquals(0f, view.translationY)
        animator.reset()
        assertEquals(View.INVISIBLE, view.visibility)
        assertEquals(0f, view.alpha)
    }

    @Test
    fun `each animation starts from its own state`() {
        val animator = StoryAppearanceAnimator(reduced = false)
        val shift = 32 * activity.resources.displayMetrics.density
        val views = StoryAnimation.Type.values().associateWith { type -> View(activity).also { animator.add(it, StoryAnimation(type, 0, 500)) } }
        assertEquals(0f, views.getValue(StoryAnimation.Type.FADE).translationX + views.getValue(StoryAnimation.Type.FADE).translationY)
        assertEquals(-shift, views.getValue(StoryAnimation.Type.SLIDE_DOWN).translationY, 0.01f)
        assertEquals(shift, views.getValue(StoryAnimation.Type.SLIDE_LEFT).translationX, 0.01f)
        assertEquals(-shift, views.getValue(StoryAnimation.Type.SLIDE_RIGHT).translationX, 0.01f)
        assertEquals(0.8f, views.getValue(StoryAnimation.Type.ZOOM).scaleX, 0.001f)
        assertTrue(views.values.all { it.alpha == 0f })
        animator.advance(500)
        assertTrue(views.values.all { it.alpha == 1f && it.translationX == 0f && it.translationY == 0f && it.scaleX == 1f })
    }

    @Test
    fun `with animations off in the system the elements are in place at once`() {
        val animator = StoryAppearanceAnimator(reduced = true)
        val view = View(activity)
        animator.add(view, StoryAnimation(StoryAnimation.Type.ZOOM, 3000, 500))
        assertEquals(View.VISIBLE, view.visibility)
        assertEquals(1f, view.alpha)
        assertEquals(1f, view.scaleX)

        assertFalse(StoriesAppearance.reducedMotion(activity))
        Settings.Global.putFloat(activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        assertTrue(StoriesAppearance.reducedMotion(activity))
        val block = laidOut(ANIMATED).let { all(it).filterIsInstance<PersonalizationStoryTextBlock>().first() }
        assertEquals(View.VISIBLE, block.visibility)
        assertEquals(1f, block.alpha)
    }

    // --- Slide -------------------------------------------------------------------------------------

    @Test
    fun `the overlay lies over the background and under the elements, takes no touch, no overlay without the key`() {
        val view = laidOut(Slide(JSONObject("""{"id":"1","type":"image","background":"https://cdn.test/a.jpg",
            "overlay":{"color":"#000000","opacity":40},"elements":[{"type":"text_block","text_input":"Hi"}]}""")))
        val overlay = all(view).filterIsInstance<StoryOverlayView>().single()
        assertEquals(Color.argb(102, 0, 0, 0), (overlay.background as ColorDrawable).color)
        assertFalse(overlay.isClickable)
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, overlay.importantForAccessibility)
        val index = view.indexOfChild(overlay)
        val media = (0 until view.childCount).map { view.getChildAt(it) }.indexOfFirst { it is StoryImageView }
        val touch = (0 until view.childCount).map { view.getChildAt(it) }.indexOfFirst { it is StoryTouchLayer }
        assertTrue("over the picture", index > media)
        assertTrue("under the touch layer and the elements", index < touch)
        assertTrue(all(view).none { it is StoryOverlayView && it !== overlay })

        val plain = laidOut(Slide(JSONObject("""{"id":"2","type":"image","background":"https://cdn.test/a.jpg"}""")))
        assertTrue(all(plain).none { it is StoryOverlayView })
    }

    @Test
    fun `the button takes its radius and border, without the keys the kit's button`() {
        val view = laidOut(Slide(JSONObject("""{"id":"1","type":"","elements":[
            {"type":"button","title":"Own","border_radius":12,"border_width":2,"border_color":"#ff0000"},
            {"type":"button","title":"Kit"}]}""")))
        val buttons = all(view).filterIsInstance<PersonalizationButton>().filter { it.text == "Own" || it.text == "Kit" }
        val density = activity.resources.displayMetrics.density
        val own = buttons.first { it.text == "Own" }
        val kit = buttons.first { it.text == "Kit" }
        assertEquals(12 * density, (own.background.current as GradientDrawable).cornerRadius, 0.01f)
        assertEquals(Math.round(2 * density), own.borderWidthPx)
        assertEquals(Color.RED, own.borderColor)
        assertEquals(0, kit.borderWidthPx)
        assertNull(kit.cornerRadiusPx)
    }

    @Test
    fun `text blocks, buttons and polls of a slide are animated, the rest is shown at once`() {
        val view = laidOut(ANIMATED)
        val block = all(view).filterIsInstance<PersonalizationStoryTextBlock>().first()
        val button = all(view).filterIsInstance<PersonalizationButton>().first { it.text == "Go" }
        val still = all(view).filterIsInstance<PersonalizationButton>().first { it.text == "Still" }
        assertEquals(View.INVISIBLE, block.visibility)
        assertEquals(View.INVISIBLE, button.visibility)
        assertEquals(View.VISIBLE, still.visibility)
        assertEquals(1f, still.alpha)
        view.advanceAppearance(1000)
        assertEquals(1f, block.alpha)
        assertEquals(View.VISIBLE, button.visibility)
        assertEquals(1f, button.alpha)
        // The poll card is parsed with its animation.
        assertEquals(StoryAnimation(StoryAnimation.Type.FADE, 0, 400), StoryPoll.parse(JSONObject(POLL))!!.animation)
    }

    @Test
    fun `in the player the animation goes with the clock of the slide - after the background loads, not on a pause`() {
        var ready = false
        val viewer = PersonalizationStoriesViewer(activity, StoriesApiV3.parse(FEED)).apply {
            code = "main"
            sdk = this@StoriesAppearanceTest.sdk
            apiV3Domain = "app.rees46.ru"
            imageLoader = { view, _ -> if (ready) view.setImageDrawable(ColorDrawable(Color.GRAY)) }
            show()
            idle()
        }
        fun slide() = all(viewer.window!!.decorView).filterIsInstance<StorySlideView>().first { it.isAttachedToWindow && it.storyIndex == 0 }
        fun block() = all(slide()).filterIsInstance<PersonalizationStoryTextBlock>().first()
        advance(500)
        assertEquals("the background is loading: no time yet", 0L, slide().appearance.elapsedMs)
        assertEquals(View.INVISIBLE, block().visibility)
        viewer.dismiss()
        idle()

        // The background is there; the host pauses the player first.
        ready = true
        val second = PersonalizationStoriesViewer(activity, StoriesApiV3.parse(FEED)).apply {
            code = "main"
            sdk = this@StoriesAppearanceTest.sdk
            apiV3Domain = "app.rees46.ru"
            imageLoader = { view, _ -> view.setImageDrawable(ColorDrawable(Color.GRAY)) }
            pause()
            show()
            idle()
        }
        val slide = all(second.window!!.decorView).filterIsInstance<StorySlideView>().first { it.isAttachedToWindow && it.storyIndex == 0 }
        val block = all(slide).filterIsInstance<PersonalizationStoryTextBlock>().first()
        advance(1000)
        assertEquals("paused by the host: the animation stands", 0L, slide.appearance.elapsedMs)
        assertEquals(View.INVISIBLE, block.visibility)
        // Robolectric runs frames 1 ms apart without the clock of the test: the host pauses after so many frames.
        fun runFrames(count: Int) {
            var frames = 0
            Choreographer.getInstance().postFrameCallback(object : Choreographer.FrameCallback {
                override fun doFrame(frameTimeNanos: Long) {
                    if (++frames >= count) second.pause() else Choreographer.getInstance().postFrameCallback(this)
                }
            })
            second.resume()
            idle()
        }
        runFrames(200)
        val started = slide.appearance.elapsedMs
        assertTrue("the slide runs: $started", started in 100L..300L)
        assertEquals("the delay is 300", View.INVISIBLE, block.visibility)
        runFrames(250)
        assertTrue("${block.alpha}", block.visibility == View.VISIBLE && block.alpha > 0f && block.alpha < 1f)
        val paused = slide.appearance.elapsedMs
        val alpha = block.alpha
        advance(1000)
        assertEquals("paused: the animation stands", paused, slide.appearance.elapsedMs)
        assertEquals(alpha, block.alpha, 0f)
        runFrames(600)
        assertEquals(1f, block.alpha)
        second.dismiss()
    }

    // --- Helpers -----------------------------------------------------------------------------------

    private fun slide(overlay: String) = Slide(JSONObject("""{"id":"1","type":"","overlay":$overlay}"""))

    private fun laidOut(slide: Slide): StorySlideView =
        StorySlideView(activity, 0, 0, slide, 1, TestStorySlideHost()).also { view ->
            activity.setContentView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            idle()
        }

    private fun all(view: View): List<View> =
        if (view !is ViewGroup) listOf(view) else listOf(view) + (0 until view.childCount).flatMap { all(view.getChildAt(it)) }

    private fun advance(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private companion object {
        val ANIMATED = Slide(JSONObject("""{"id":"1","type":"","elements":[
            {"type":"text_block","text_input":"Hi","animation":"slide_up","animation_delay":300,"animation_duration":500},
            {"type":"button","title":"Go","animation":"zoom","animation_duration":400},
            {"type":"button","title":"Still"}]}"""))

        const val POLL = """{"type":"poll","poll_type":"nps","animation":"fade","animation_duration":400,"poll":{"code":"q1",
            "question":"Q?","options":[{"id":1,"label":"A"}]}}"""

        const val FEED = """{"status":"success","payload":{"id":1,"stories":[{"id":40,"name":"Text","start_position":0,"slides":[
            {"id":36,"type":"image","background":"https://cdn.test/a.jpg","duration":600,"elements":[{"type":"text_block","text_input":"Hi","animation":"fade","animation_delay":300,"animation_duration":500}]}]}]}}"""
    }
}
