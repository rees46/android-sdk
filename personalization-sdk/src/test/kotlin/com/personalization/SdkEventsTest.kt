package com.personalization

import android.os.Looper
import com.personalization.popups.PopupsV3Events
import com.personalization.popups.PopupsV3ListResult
import com.personalization.popups.PopupsV3Transport
import com.personalization.popups.PopupV3
import com.personalization.ui.widgets.StoriesPollsResult
import com.personalization.ui.widgets.StoriesPollsTransport
import com.personalization.ui.widgets.StoriesSdkEvents
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The listener of SDK events (DEV-4950): subscription, format, main thread, popups and poll answers. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class SdkEventsTest {

    private val heard = mutableListOf<SdkEvent>()
    private val listener = SdkEventListener { heard += it }

    @After
    fun tearDown() {
        SdkEvents.clear()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun stories(type: String = "slide_view") =
        SdkEvents.emit(SdkEventSource.STORIES, type, "main", 40, "37")

    @Test
    fun `a listener hears its source only, or every source without one`() {
        val any = mutableListOf<String>()
        Rees46.addEventListener(SdkEventSource.POPUP, listener)
        Rees46.addEventListener { any += it.source.value }

        stories()
        SdkEvents.emit(SdkEventSource.POPUP, "show", campaignId = 7)

        assertEquals(listOf(SdkEventSource.POPUP), heard.map { it.source })
        assertEquals(listOf("stories", "popup"), any)
    }

    @Test
    fun `the same listener on the same source is added once, on two sources it hears an event once`() {
        Rees46.addEventListener(SdkEventSource.STORIES, listener)
        Rees46.addEventListener(SdkEventSource.STORIES, listener)
        stories()
        assertEquals(1, heard.size)

        Rees46.addEventListener(listener)
        stories()
        assertEquals(2, heard.size)
    }

    @Test
    fun `remove and the handle unsubscribe`() {
        val handle = Rees46.addEventListener(SdkEventSource.STORIES, listener)
        Rees46.addEventListener(SdkEventSource.POPUP, listener)
        handle.cancel()
        stories()
        SdkEvents.emit(SdkEventSource.POPUP, "show", campaignId = 7)
        assertEquals(listOf("popup"), heard.map { it.source.value })

        Rees46.removeEventListener(listener)
        SdkEvents.emit(SdkEventSource.POPUP, "show", campaignId = 7)
        assertEquals(1, heard.size)

        Rees46.addEventListener(SdkEventSource.STORIES, listener)
        Rees46.removeEventListener(SdkEventSource.POPUP, listener)
        stories()
        assertEquals(2, heard.size)
        Rees46.removeEventListener(SdkEventSource.STORIES, listener)
        stories()
        assertEquals(2, heard.size)
    }

    @Test
    fun `a handle takes away its own subscription only`() {
        val everySource = Rees46.addEventListener(listener)
        val ofStories = Rees46.addEventListener(SdkEventSource.STORIES, listener)
        everySource.cancel()
        stories()
        SdkEvents.emit(SdkEventSource.POPUP, "show", campaignId = 7)
        assertEquals("the subscription to stories stays", listOf("stories"), heard.map { it.source.value })

        Rees46.addEventListener(listener)
        ofStories.cancel()
        stories()
        SdkEvents.emit(SdkEventSource.POPUP, "show", campaignId = 7)
        assertEquals("the subscription to every source stays", listOf("stories", "stories", "popup"), heard.map { it.source.value })
    }

    @Test
    fun `removing a listener from one source leaves its subscription to every source`() {
        Rees46.addEventListener(listener)
        Rees46.removeEventListener(SdkEventSource.STORIES, listener)
        stories()
        assertEquals(1, heard.size)

        Rees46.removeEventListener(listener)
        stories()
        assertEquals(1, heard.size)
    }

    @Test
    fun `a throwing listener costs neither the SDK nor the other listeners`() {
        Rees46.addEventListener { throw IllegalStateException("analytics is down") }
        Rees46.addEventListener(listener)
        stories()
        stories()
        assertEquals(2, heard.size)
    }

    @Test
    fun `the listener is called on the main thread, also for an event of another thread`() {
        var thread: Thread? = null
        Rees46.addEventListener { thread = Thread.currentThread() }
        val worker = Thread { stories() }
        worker.start()
        worker.join()
        assertNull("nothing until the main thread runs", thread)
        idle()
        assertSame(Looper.getMainLooper().thread, thread)
    }

    @Test
    fun `the event has the web format - numeric ids are numbers, empty params are dropped, a copy is read-only`() {
        Rees46.addEventListener(listener)
        val ids = mutableListOf(1, 2)
        SdkEvents.emit(
            SdkEventSource.STORIES, "widget_answer", "main", 40, "37",
            mapOf("widget_type" to "mini_poll", "option_ids" to ids, "text" to "", "rate" to null, "comment" to "ok")
        )
        SdkEvents.emit(SdkEventSource.STORIES, "slide_view", "", 39, "39_0")
        SdkEvents.emit(SdkEventSource.POPUP, "show", campaignId = 7)
        ids += 3

        val answer = heard[0]
        assertEquals(37, answer.slideId)
        assertEquals(mapOf("widget_type" to "mini_poll", "option_ids" to listOf(1, 2), "comment" to "ok"), answer.params)
        try {
            @Suppress("UNCHECKED_CAST")
            (answer.params["option_ids"] as MutableList<Int>).add(4)
            fail("the list of the event is read-only")
        } catch (_: UnsupportedOperationException) {
        }
        try {
            (answer.params as MutableMap<String, Any>)["x"] = 1
            fail("the params of the event are read-only")
        } catch (_: UnsupportedOperationException) {
        }

        assertNull(heard[1].blockId)
        assertEquals("39_0", heard[1].slideId)
        assertEquals(
            mapOf("source" to "popup", "type" to "show", "block_id" to null, "campaign_id" to 7, "slide_id" to null, "params" to emptyMap<String, Any>()),
            heard[2].toMap()
        )
        assertEquals(SdkEventSource.GAME, SdkEventSource.of("game"))
    }

    @Test
    fun `a listener needs no SDK instance`() {
        Rees46.addEventListener(listener)
        stories()
        assertEquals(1, heard.size)
    }

    @Test
    fun `every popup event goes to the listeners, the channel only with subscribe`() {
        Rees46.addEventListener(SdkEventSource.POPUP, listener)
        val sent = mutableListOf<String>()
        val transport = PopupsV3Events(object : PopupsV3Transport {
            override fun list(testMode: Boolean, debug: Boolean, callback: (PopupsV3ListResult) -> Unit) = Unit
            override fun one(id: Int, testMode: Boolean, callback: (PopupV3?) -> Unit) = Unit
            override fun event(id: Int, event: String, channel: String?) {
                sent += "$id:$event:$channel"
            }
            override fun promoCode(listId: String, callback: (String?) -> Unit) = Unit
        })
        listOf("show", "click", "submit", "close", "prize").forEach { transport.event(12, it, null) }
        transport.event(12, "subscribe", "email")

        assertEquals(6, sent.size)
        assertEquals(listOf("show", "click", "submit", "close", "prize", "subscribe"), heard.map { it.type })
        assertTrue(heard.all { it.campaignId == 12 && it.blockId == null && it.slideId == null })
        assertEquals(listOf(emptyMap(), emptyMap(), emptyMap(), emptyMap(), emptyMap(), mapOf("channel" to "email")), heard.map { it.params })
    }

    @Test
    fun `a poll answer the server accepted is a widget_answer, a failed one is not`() {
        Rees46.addEventListener(listener)
        var result: StoriesPollsResult = StoriesPollsResult.Success()
        val polls = StoriesSdkEvents.Polls(object : StoriesPollsTransport {
            override fun answerMiniPoll(code: String, body: Map<String, Any>, callback: (StoriesPollsResult) -> Unit) = callback(result)
            override fun review(kind: String, body: Map<String, Any>, callback: (StoriesPollsResult) -> Unit) = callback(result)
        }, "main")
        val source = mapOf("source_type" to "stories", "source_id" to "40", "source_item_id" to "37")
        var answered = 0

        polls.answerMiniPoll("poll1", mapOf("option_ids" to listOf(3)) + source) { answered++ }
        polls.review("nps", mapOf("channel" to "stories", "category" to "nps1", "rate" to 9, "comment" to "Fine") + source) { answered++ }
        polls.review("csat", mapOf("channel" to "stories", "campaign" to "csat1", "rate" to 4) + source) { answered++ }
        result = StoriesPollsResult.Failure(500, "down")
        polls.answerMiniPoll("poll1", mapOf("text" to "hi") + source) { answered++ }

        assertEquals(4, answered)
        assertEquals(listOf("widget_answer", "widget_answer", "widget_answer"), heard.map { it.type })
        assertTrue(heard.all { it.blockId == "main" && it.campaignId == 40 && it.slideId == 37 })
        assertEquals(
            listOf(
                mapOf("widget_type" to "mini_poll", "widget_code" to "poll1", "option_ids" to listOf(3)),
                mapOf("widget_type" to "nps", "widget_code" to "nps1", "rate" to 9, "comment" to "Fine"),
                mapOf("widget_type" to "csat", "widget_code" to "csat1", "rate" to 4),
            ),
            heard.map { it.params }
        )
    }
}
