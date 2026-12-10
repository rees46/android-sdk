package com.personalization.ui.widgets

import android.app.Activity
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import com.personalization.Rees46
import com.personalization.SdkEvent
import com.personalization.SdkEventListener
import com.personalization.SdkEventSource
import com.personalization.SdkEvents
import com.personalization.stories.models.Slide
import com.personalization.stories.models.Story
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import java.time.Duration

/** DEV-4962: interactive widgets of a slide — the element, the registry, vote, the answer API, goToSlide, the event. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class StoriesWidgetsTest {

    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val transport = FakeWidgetsTransport()
    private val heard = mutableListOf<SdkEvent>()
    private val listener = SdkEventListener { heard += it }

    @After
    fun tearDown() {
        SdkEvents.clear()
        ShadowDialog.getShownDialogs().forEach { it.dismiss() }
        idle()
    }

    private fun widgetJson(extra: String = "") = """{"type":"widget","widget_type":"vote","uniqid":"w1","frame":{"x":4,"y":40,"w":92},
        "question":"Кофе или чай?","allow_reanswer":false,"show_results":true,
        "options":[{"id":"a","label":"Кофе","goto_slide_id":103},{"id":"b","label":"Чай"}],
        "range":{"min":1,"max":5},"labels":{"reanswer":"Ещё раз"},"settings":{},"answer":null,"results":null$extra}"""

    private fun feed(widget: String = widgetJson()) = """{"id":9,"name":"Опрос","widget_score":3,"slides":[
        {"id":101,"type":"image","background":"https://cdn.test/1.jpg","duration":30,"layout":2,"elements":[$widget]},
        {"id":102,"type":"image","background":"https://cdn.test/2.jpg","duration":30},
        {"id":103,"type":"image","background":"https://cdn.test/3.jpg","duration":30},
        {"id":104,"type":"image","background":"https://cdn.test/4.jpg","duration":30}]}"""

    // --- The element ---------------------------------------------------------------------------

    @Test
    fun `the widget element has its fields, the previous answer and the shares, the campaign its score`() {
        val story = Story(JSONObject(feed(widgetJson().replace(""""answer":null,"results":null""",
            """"answer":{"option_ids":["b"],"value":null,"text":null,"score":2},"results":{"total":10,"options":[{"id":"a","count":4,"percent":40},{"id":"b","count":6,"percent":60}]}"""))))
        assertEquals(3, story.widgetScore)
        val layer = story.getSlide(0).layers.single()
        val widget = layer.element as StoryWidget
        assertEquals(StoryFrame(4.0, 40.0, 92.0, null), layer.frame)
        assertEquals("vote", widget.widgetType)
        assertEquals("w1", widget.id)
        assertEquals("Кофе или чай?", widget.question)
        assertFalse(widget.allowReanswer)
        assertTrue(widget.showResults)
        assertEquals(listOf(StoryWidget.Option("a", "Кофе", "103"), StoryWidget.Option("b", "Чай", null)), widget.options)
        assertEquals("Ещё раз", widget.labels.reanswer)
        assertEquals(JSONObject("""{"min":1,"max":5}""").toString(), widget.range)
        assertEquals(StoryWidget.Answer(listOf("b"), null, null, 2), widget.answer)
        assertTrue(widget.answer!!.isAnswered)
        assertEquals(60, widget.results!!.percentOf("b"))
        assertEquals(0, widget.results!!.percentOf("c"))
        assertNull(Story(JSONObject("""{"id":1,"slides":[]}""")).widgetScore)
    }

    @Test
    fun `widgets exist only in the free layout with a frame and a uniqid, the registry knows vote only`() {
        assertTrue(Slide(JSONObject("""{"id":1,"elements":[${widgetJson()}]}""")).layers.isEmpty())
        assertTrue(Slide(JSONObject("""{"id":1,"layout":2,"elements":[${widgetJson().replace(""""frame":{"x":4,"y":40,"w":92},""", "")}]}""")).layers.isEmpty())
        assertNull(StoryWidget.parse(JSONObject(widgetJson().replace("\"uniqid\":\"w1\"", "\"uniqid\":\"\""))))

        fun widget(json: String) = StoryWidget.parse(JSONObject(json))
        assertNotNull(StoryWidgetRenderers.of(widget(widgetJson())))
        assertNull("unknown type", StoryWidgetRenderers.of(widget(widgetJson().replace(""""vote"""", """"quiz""""))))
        assertNull("a vote needs two options", StoryWidgetRenderers.of(widget(widgetJson().replace(""",{"id":"b","label":"Чай"}""", ""))))
        assertNull(StoryWidgetRenderers.of(null))
    }

    // --- The API -------------------------------------------------------------------------------

    @Test
    fun `the answer goes to widget_answers with the identity of the feed, 409 keeps the previous answer`() {
        assertEquals("https://app.test/api/v3/storefront/stories/main%20block/widget_answers", StoriesWidgetsApi.url("app.test", "main block"))
        val identity = StoriesApiV3.Identity(shopId = "shop1", did = "did1", sid = "sid1", segment = "A", stream = "android")
        val body = StoriesWidgetsApi.body(identity, 9, "101", "w1", mapOf("option_ids" to listOf("a")))
        assertEquals("shop1", body.getString("shop_id"))
        assertEquals("did1", body.getString("did"))
        assertEquals("sid1", body.getString("sid"))
        assertEquals("A", body.getString("segment"))
        assertEquals("9", body.getString("story_id"))
        assertEquals("101", body.getString("slide_id"))
        assertEquals("w1", body.getString("widget_id"))
        assertEquals("a", body.getJSONArray("option_ids").getString(0))

        val ok = StoriesWidgetsApi.parse(StoriesApiV3.Response(200, """{"status":"success","payload":{"answer":{"option_ids":["a"],"score":1},
            "score":1,"widget_score":4,"results":{"total":2,"options":[{"id":"a","count":1,"percent":50}]},"goto_slide_id":103}}"""))
        val reply = (ok as StoryWidgetResult.Success).reply
        assertEquals(listOf("a"), reply.answer!!.optionIds)
        assertEquals(1, reply.score)
        assertEquals(4, reply.widgetScore)
        assertEquals(50, reply.results!!.percentOf("a"))
        assertEquals("103", reply.gotoSlideId)

        val previous = StoriesWidgetsApi.parse(StoriesApiV3.Response(409, """{"status":"error","message":"answered","payload":{"answer":{"option_ids":["b"]}}}"""))
        assertEquals(listOf("b"), (previous as StoryWidgetResult.Previous).reply.answer!!.optionIds)
        assertNull("a stopped block", StoriesWidgetsApi.parse(StoriesApiV3.Response(409, """{"status":"error","message":"stopped"}""")))
        assertNull(StoriesWidgetsApi.parse(StoriesApiV3.Response(200, """{"status":"error","payload":{}}""")))
        assertNull(StoriesWidgetsApi.parse(StoriesApiV3.Response(500, "oops")))
        assertNull(StoriesWidgetsApi.parse(StoriesApiV3.Response(404, """{"status":"error"}""")))
    }

    // --- The controller ------------------------------------------------------------------------

    @Test
    fun `a tap highlights the option at once and holds the slide until the server answers, one answer at a time`() {
        val widget = StoryWidget.parse(JSONObject(widgetJson()))!!
        val holds = mutableListOf<Boolean>()
        val answers = mutableListOf<Pair<StoryWidgetReply, Boolean>>()
        val controller = StoryWidgetController(widget, 9, "101", transport, PollTexts.DEFAULTS, onHold = { holds += it },
            onAnswer = { reply, fresh -> answers += reply to fresh }, post = { it() })
        assertFalse(controller.answered)
        controller.choose("a")
        assertEquals(setOf("a"), controller.selected)
        assertTrue(controller.sending)
        assertEquals(listOf(true), holds)
        controller.choose("b")
        assertEquals("one at a time", 1, transport.calls.size)
        assertEquals("9 101 w1 {option_ids=[a]}", transport.calls.single())

        transport.succeed(StoryWidgetReply(results = StoryWidget.Results(3, listOf(StoryWidget.Results.Share("a", 2, 66.7)))))
        assertTrue(controller.answered)
        assertEquals(listOf(true, false), holds)
        assertEquals("the sent answer without one from the server", listOf("a"), widget.answer!!.optionIds)
        assertEquals(67, widget.results!!.percentOf("a"))
        assertTrue(answers.single().second)
        assertEquals(listOf("a"), answers.single().first.answer!!.optionIds)
        controller.reanswer()
        assertTrue("no reanswer without allow_reanswer", controller.answered)
    }

    @Test
    fun `an error rolls the highlight back, 409 with the answer shows it and is not a new answer`() {
        val widget = StoryWidget.parse(JSONObject(widgetJson(""","allow_reanswer":true""").replace(""""allow_reanswer":false,""", "")))!!
        val answers = mutableListOf<Boolean>()
        val controller = StoryWidgetController(widget, 9, "101", transport, PollTexts.DEFAULTS, onHold = {},
            onAnswer = { _, fresh -> answers += fresh }, post = { it() })
        controller.choose("a")
        transport.fail(500)
        assertTrue(controller.error)
        assertTrue(controller.selected.isEmpty())
        assertFalse(controller.answered)
        assertNull(widget.answer)

        controller.choose("a")
        assertFalse(controller.error)
        transport.previous(StoryWidget.Answer(listOf("b")))
        assertTrue(controller.answered)
        assertEquals(listOf("b"), controller.answer!!.optionIds)
        assertEquals(listOf(false), answers)

        // Answer again: the form with the previous answer highlighted.
        controller.reanswer()
        assertFalse(controller.answered)
        assertEquals(setOf("b"), controller.selected)
    }

    @Test
    fun `the vote card shows the shares after the answer and answer again with allow_reanswer`() {
        val widget = StoryWidget.parse(JSONObject(widgetJson(""","allow_reanswer":true""").replace(""""allow_reanswer":false,""", "")))!!
        val controller = StoryWidgetController(widget, 9, "101", transport, PollTexts.DEFAULTS, onHold = {}, post = { it() })
        val card = StoryWidgetView(activity, controller, StoryWidgetRenderers.of(widget)!!)
        assertEquals(2, card.rows.size)
        assertNull(card.reanswerLink)
        card.rows[1].performClick()
        assertTrue(card.rows[1].selectedState)
        assertFalse(card.rows[0].selectedState)
        transport.succeed(StoryWidgetReply(answer = StoryWidget.Answer(listOf("b")), results = StoryWidget.Results(4,
            listOf(StoryWidget.Results.Share("a", 1, 25.0), StoryWidget.Results.Share("b", 3, 75.0)))))
        assertEquals(listOf("25%", "75%"), card.rows.map { it.percentText.toString() })
        assertTrue(card.rows[1].selectedState)
        assertEquals("Ещё раз", card.reanswerLink!!.text.toString())
        card.reanswerLink!!.performClick()
        assertNull(card.rows[0].percentText)
        assertTrue("the previous answer is highlighted", card.rows[1].selectedState)

        // Without show_results there are no shares.
        val plain = StoryWidget.parse(JSONObject(widgetJson().replace(""""show_results":true""", """"show_results":false""")))!!
        val other = StoryWidgetView(activity, StoryWidgetController(plain, 9, "101", transport, PollTexts.DEFAULTS, onHold = {}, post = { it() }), StoryVoteRenderer)
        other.rows[0].performClick()
        transport.succeed(StoryWidgetReply(results = StoryWidget.Results(1, listOf(StoryWidget.Results.Share("a", 1, 100.0)))))
        assertTrue(other.rows.all { it.percentText == null })
        assertTrue(other.rows[0].selectedState)
        // An error is shown on the card.
        val third = StoryWidgetView(activity, StoryWidgetController(StoryWidget.parse(JSONObject(widgetJson()))!!, 9, "101", transport, PollTexts.DEFAULTS, onHold = {}, post = { it() }), StoryVoteRenderer)
        third.rows[0].performClick()
        transport.fail(409)
        assertTrue(third.errorShown)
    }

    // --- The state -----------------------------------------------------------------------------

    @Test
    fun `goToSlide jumps over slides, they stay empty, back returns to the widget, the end of the story forgets the path`() {
        val seen = object : SeenSlides {
            override fun seen(storyId: Int): Set<String> = emptySet()
            override fun markSeen(storyId: Int, slideId: String) = Unit
        }
        val slides = listOf("101", "102", "103", "104").map { StoriesViewerState.SlideShape(it, 1000) }
        val state = StoriesViewerState(listOf(StoriesViewerState.StoryShape(9, slides), StoriesViewerState.StoryShape(10, slides)), seen, feedPositions = true)
        assertEquals("not entered yet", StoriesViewerState.Move.None, state.goToSlide("103"))
        state.enter()
        assertEquals(StoriesViewerState.Move.None, state.goToSlide("999"))
        assertEquals(StoriesViewerState.Move.None, state.goToSlide("101"))
        assertEquals(StoriesViewerState.Move.Slide, state.goToSlide("103"))
        assertEquals(2, state.slideIndex)
        assertEquals(setOf(1), state.skippedSlides(0))
        assertEquals(StoriesViewerState.Move.Slide, state.previous())
        assertEquals("back to the widget", 0, state.slideIndex)
        assertTrue(state.skippedSlides(0).isEmpty())
        state.goToSlide("104")
        assertEquals(setOf(1, 2), state.skippedSlides(0))
        assertEquals(StoriesViewerState.Move.Story(1), state.next())
        assertTrue("the end of the story forgets the path", state.skippedSlides(0).isEmpty())
    }

    // --- In the player -------------------------------------------------------------------------

    @Test
    fun `in the player the answer pauses the slide, goes to the listeners and opens the slide of the option after 0,4 s`() {
        Rees46.addEventListener(SdkEventSource.STORIES, listener)
        val stories = listOf(Story(JSONObject(feed())))
        val viewer = viewer(stories)
        val card = slideView(viewer).widgetCards.single()
        card.rows[0].performClick()
        idle()
        assertTrue(state(viewer).isPaused(StoriesViewerState.Pause.POLL))
        transport.succeed(StoryWidgetReply(answer = StoryWidget.Answer(listOf("a"), score = 1), score = 1, widgetScore = 5))
        assertFalse(state(viewer).isPaused(StoriesViewerState.Pause.POLL))
        val event = heard.single { it.type == "widget_answer" }
        assertEquals("main", event.blockId)
        assertEquals(9, event.campaignId)
        assertEquals(101, event.slideId)
        assertEquals(mapOf("widget_type" to "vote", "widget_id" to "w1", "option_ids" to listOf("a"), "score" to 1), event.params)
        assertEquals(5, stories[0].widgetScore)

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300))
        assertEquals(0, state(viewer).slideIndex)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(150))
        assertEquals("the option's goto_slide_id", 2, state(viewer).slideIndex)
        assertEquals(setOf(1), slideView(viewer).navigation.progress.skipped)

        // Back returns to the widget, its answer is kept until the feed reloads.
        viewer.tapBack()
        assertEquals(0, state(viewer).slideIndex)
        assertTrue(slideView(viewer).widgetCards.single().controller.answered)
        assertTrue(slideView(viewer).navigation.progress.skipped.isEmpty())
        assertEquals(1, transport.calls.size)
        // A new feed has new objects: the answer is the server's again.
        assertNull((Story(JSONObject(feed())).getSlide(0).layers.single().element as StoryWidget).answer)

        // goToSlide of the host.
        assertTrue(viewer.goToSlide("104"))
        assertEquals(3, state(viewer).slideIndex)
        assertFalse(viewer.goToSlide("104"))
        assertFalse(viewer.goToSlide("nope"))
    }

    @Test
    fun `the jump waits 1,5 s with the shares, the server's slide wins, a slide left meanwhile is not left again`() {
        val viewer = viewer(listOf(Story(JSONObject(feed()))))
        slideView(viewer).widgetCards.single().rows[1].performClick()
        transport.succeed(StoryWidgetReply(answer = StoryWidget.Answer(listOf("b")), gotoSlideId = "104",
            results = StoryWidget.Results(1, listOf(StoryWidget.Results.Share("b", 1, 100.0)))))
        // No idle here: the frames of the player move the clock of the looper.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1000))
        assertEquals(0, state(viewer).slideIndex)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
        assertEquals(3, state(viewer).slideIndex)

        // Answered again on a new viewer: 409 with the previous answer — no event, the visitor leaves before the jump.
        Rees46.addEventListener(listener)
        viewer.dismiss()
        idle()
        val second = viewer(listOf(Story(JSONObject(feed()))))
        slideView(second).widgetCards.single().rows[0].performClick()
        transport.previous(StoryWidget.Answer(listOf("a")))
        idle()
        assertTrue(heard.none { it.type == "widget_answer" })
        assertTrue(slideView(second).widgetCards.single().controller.answered)
        second.tapForward()
        assertEquals(1, state(second).slideIndex)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(2000))
        assertEquals("no jump from a slide left", 1, state(second).slideIndex)
    }

    @Test
    fun `no transport or an unknown type draws no widget`() {
        val stories = listOf(Story(JSONObject(feed(widgetJson().replace(""""vote"""", """"quiz"""")))))
        assertTrue(slideView(viewer(stories)).widgetCards.isEmpty())
        val legacy = PersonalizationStoriesViewer(activity, listOf(Story(JSONObject(feed())))).apply {
            imageLoader = { _, _ -> }
            apiV3Domain = null
            widgetsTransport = transport
            show()
        }
        idle()
        assertTrue("the old feed has no widgets", slideView(legacy).widgetCards.isEmpty())
    }

    // --- Helpers -------------------------------------------------------------------------------

    private fun viewer(stories: List<Story>): PersonalizationStoriesViewer {
        val viewer = PersonalizationStoriesViewer(activity, stories).apply {
            code = "main"
            apiV3Domain = "app.test"
            imageLoader = { _, _ -> }
            widgetsTransport = transport
            show()
        }
        idle()
        return viewer
    }

    private fun PersonalizationStoriesViewer.tapBack() = tap(0.05f)

    private fun PersonalizationStoriesViewer.tapForward() = tap(0.95f)

    private fun PersonalizationStoriesViewer.tap(fraction: Float) {
        val view = slideView(this)
        val now = android.os.SystemClock.uptimeMillis()
        val x = view.width * fraction
        val y = view.height * 0.2f
        view.dispatchTouchEvent(android.view.MotionEvent.obtain(now, now, android.view.MotionEvent.ACTION_DOWN, x, y, 0))
        view.dispatchTouchEvent(android.view.MotionEvent.obtain(now, now + 50, android.view.MotionEvent.ACTION_UP, x, y, 0))
        idle()
    }

    private fun slideView(viewer: PersonalizationStoriesViewer): StorySlideView =
        viewer.window!!.decorView.all().filterIsInstance<StorySlideView>().first { it.isShown && it.slideIndex == state(viewer).slideIndex }

    private fun state(viewer: PersonalizationStoriesViewer): StoriesViewerState =
        PersonalizationStoriesViewer::class.java.getDeclaredField("state").apply { isAccessible = true }.get(viewer) as StoriesViewerState

    private fun View.all(): List<View> =
        if (this !is ViewGroup) listOf(this) else listOf(this) + (0 until childCount).flatMap { getChildAt(it).all() }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private class FakeWidgetsTransport : StoriesWidgetsTransport {
        val calls = mutableListOf<String>()
        private val pending = mutableListOf<(StoryWidgetResult) -> Unit>()

        override fun answer(storyId: Int, slideId: String, widgetId: String, params: Map<String, Any>, callback: (StoryWidgetResult) -> Unit) {
            calls += "$storyId $slideId $widgetId $params"
            pending += callback
        }

        fun succeed(reply: StoryWidgetReply) = pending.removeAt(0)(StoryWidgetResult.Success(reply))

        fun previous(answer: StoryWidget.Answer) = pending.removeAt(0)(StoryWidgetResult.Previous(StoryWidgetReply(answer = answer)))

        fun fail(code: Int) = pending.removeAt(0)(StoryWidgetResult.Failure(code, "fail"))
    }
}
