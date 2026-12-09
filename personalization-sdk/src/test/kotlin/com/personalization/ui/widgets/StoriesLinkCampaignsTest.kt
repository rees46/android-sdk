package com.personalization.ui.widgets

import android.app.Activity
import android.content.Intent
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.viewpager2.widget.ViewPager2
import com.personalization.OnClickListener
import com.personalization.Rees46
import com.personalization.SDK
import com.personalization.SdkEvent
import com.personalization.SdkEventSource
import com.personalization.SdkEvents
import com.personalization.core.BridgeApi
import com.personalization.stories.StoriesManager
import com.personalization.stories.models.Story
import com.personalization.ui.components.PersonalizationStoryCover
import com.personalization.ui.components.PersonalizationStoryPreview
import io.mockk.every
import io.mockk.mockk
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

/** DEV-4942: link campaigns — `campaign_types=link`, a tap on the cover follows the link, the player skips them. */
@OptIn(BridgeApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class StoriesLinkCampaignsTest {

    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val sdk = mockk<SDK>(relaxed = true)
    private val requests = mutableListOf<Triple<String, String, String?>>()
    private var feed = FEED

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
        StoriesApiV3.http = StoriesApiV3.Http { method, url, body ->
            requests += Triple(method, url, body)
            if (method == "GET") StoriesApiV3.Response(200, feed) else StoriesApiV3.Response(200, """{"status":"success"}""")
        }
    }

    @After
    fun tearDown() {
        StoriesApiV3.runner = { Thread(it).start() }
        StoriesApiV3.http = StoriesApiV3.defaultHttp
        SdkEvents.clear()
        ShadowDialog.getShownDialogs().forEach { it.dismiss() }
        idle()
    }

    @Test
    fun `a link campaign has its type and the Android link, without it the website one, without both it is not shown`() {
        val stories = StoriesApiV3.parse(
            """{"status":"success","payload":{"id":1,"stories":[
            {"id":42,"type":"link","name":"Tariffs","link":"https://shop.test/t","link_ios":"t2app://t","link_android":"t2app://tariff/1","slides":[]},
            {"id":43,"type":"link","name":"Site","link":"https://shop.test/s","link_ios":"t2app://s","link_android":"","slides":[]},
            {"id":44,"type":"link","name":"iOS only","link":"","link_ios":"t2app://i","link_android":"","slides":[]},
            {"id":45,"type":"default","name":"Media","link":"https://ignored.test","slides":[{"id":1,"type":"image","background":"a"}]},
            {"id":46,"name":"Old","slides":[{"id":2,"type":"image","background":"a"}]}]}}"""
        )
        assertEquals(listOf(42, 43, 45, 46), stories.map { it.id })
        assertEquals(listOf("t2app://tariff/1", "https://shop.test/s", "", ""), stories.map { it.link })
        assertEquals(listOf(true, true, false, false), stories.map { it.isLink })
        assertEquals(listOf("link", "link", "default", Story.TYPE_DEFAULT), stories.map { it.type })
    }

    @Test
    fun `the feed asks for link campaigns, the link of a campaign and the folder do not`() {
        val identity = StoriesApiV3.Identity("shop1", "did1")
        assertTrue(StoriesApiV3.feedUrl("app.test", "main", identity).endsWith("&campaign_types=link"))
        assertFalse(StoriesApiV3.storyUrl("app.test", StoriesShare.Link("main", 40, null), identity).contains("campaign_types"))
        assertFalse(StoriesApiV3.savedUrl("app.test", "main", identity).contains("campaign_types"))

        widget()
        assertTrue(requests.single().second.contains("&campaign_types=link"))
    }

    @Test
    fun `a tap on the cover follows the deep link without a player, sends preview_click, view, click and link_open`() {
        val heard = mutableListOf<SdkEvent>()
        Rees46.addEventListener(SdkEventSource.STORIES) { heard += it }
        val widget = widget()
        requests.clear()

        cover(widget, 1).performClick()
        idle()

        assertEquals(0, ShadowDialog.getShownDialogs().size)
        assertEquals(listOf("preview_click:42_0", "view:42_0", "click:42_0"), events())
        assertTrue(requests.filter { it.first == "POST" }.all { JSONObject(it.third!!).getInt("story_id") == 42 })
        // One event for the listeners instead of three of the API, as the web SDK.
        assertEquals(listOf("link_open"), heard.map { it.type })
        assertEquals(42, heard.single().campaignId)
        assertEquals("42_0", heard.single().slideId)
        assertEquals("t2app://tariff/1", heard.single().params["url"])

        val intent = shadowOf(activity).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals("t2app://tariff/1", intent.dataString)
        // Viewed at once: the next feed says `viewed: true` by the `view` event.
        assertTrue(widget.stories[1].isViewed)
        assertEquals(PersonalizationStoryCover.State.VIEWED, cover(widget, 1).state)
    }

    @Test
    fun `the link goes through the host's click listener like a slide button`() {
        val urls = mutableListOf<String>()
        val widget = widget()
        widget.onClickListener = object : OnClickListener {
            override fun onClick(url: String): Boolean {
                urls += url
                return false
            }
        }
        widget.openStory(42)
        idle()
        assertEquals(listOf("t2app://tariff/1"), urls)
        assertNull(shadowOf(activity).nextStartedActivity)
        assertEquals(0, ShadowDialog.getShownDialogs().size)
    }

    @Test
    fun `the player skips link campaigns when moving, show starts with a campaign it can show`() {
        val widget = widget()
        widget.open(0)
        idle()
        val viewer = ShadowDialog.getLatestDialog() as PersonalizationStoriesViewer
        viewer.pause()
        val pager = find(viewer.window!!.decorView, ViewPager2::class.java)!!
        assertEquals(2, pager.adapter!!.itemCount)
        requests.clear()
        // Forward from the last slide of the first campaign: the next one is the media after the link.
        tapForward(pager)
        assertEquals(1, pager.currentItem)
        val shown = mutableListOf<View>().also { list -> fun walk(v: View) { list += v; if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i)) }; walk(pager) }
            .filterIsInstance<StorySlideView>().first { it.storyIndex == 1 }
        assertEquals("50", shown.slide.id)
        assertTrue(events(all = true).none { it.startsWith("view:42") || it.contains("42_0") })
        viewer.dismiss()
        idle()

        requests.clear()
        PersonalizationStories.show(context = activity, code = "main", sdk = sdk, startStoryId = 42, imageLoader = { _, _ -> }, apiV3Domain = "app.rees46.ru")
        idle()
        assertTrue(ShadowDialog.getLatestDialog().isShowing)
        assertEquals(listOf("preview_click:36", "view:36"), events(all = true))
        assertTrue(events(all = true).none { it.contains("42_0") })
        assertNull(shadowOf(activity).nextStartedActivity)
    }

    @Test
    fun `a feed of link campaigns only has nothing for show`() {
        feed = """{"status":"success","payload":{"id":1,"stories":[
            {"id":42,"type":"link","name":"Tariffs","link":"https://shop.test/t","link_android":"","slides":[]}]}}"""
        var errors = 0
        PersonalizationStories.show(
            context = activity, code = "main", sdk = sdk, onError = { _, _ -> errors++ }, imageLoader = { _, _ -> }, apiV3Domain = "app.rees46.ru"
        )
        idle()
        assertEquals(1, errors)
        assertEquals(0, ShadowDialog.getShownDialogs().size)
        assertTrue(events(all = true).isEmpty())
    }

    private fun widget() = PersonalizationStories(activity).apply {
        code = "main"
        apiV3Domain = "app.rees46.ru"
        imageLoader = { _, _ -> }
        attach(sdk)
        idle()
    }

    private fun cover(widget: PersonalizationStories, index: Int): PersonalizationStoryPreview =
        (widget.bar.getChildAt(0) as ViewGroup).getChildAt(index) as PersonalizationStoryPreview

    private fun tapForward(pager: ViewPager2) {
        val touch = find((pager.getChildAt(0) as ViewGroup).getChildAt(0), StoryTouchLayer::class.java)!!
        val now = android.os.SystemClock.uptimeMillis()
        val x = touch.width - 5f
        touch.dispatchTouchEvent(android.view.MotionEvent.obtain(now, now, android.view.MotionEvent.ACTION_DOWN, x, 5f, 0))
        touch.dispatchTouchEvent(android.view.MotionEvent.obtain(now, now + 50, android.view.MotionEvent.ACTION_UP, x, 5f, 0))
        idle()
    }

    private fun events(all: Boolean = false): List<String> = requests.filter { it.first == "POST" }.map {
        val body = JSONObject(it.third!!)
        body.getString("event") + ":" + body.getString("slide_id")
    }.filter { all || it.substringBefore(':') !in setOf("complete", "view_time", "close") }

    private fun <T : View> find(view: View, type: Class<T>): T? {
        if (type.isInstance(view)) return type.cast(view)
        if (view !is ViewGroup) return null
        for (index in 0 until view.childCount) find(view.getChildAt(index), type)?.let { return it }
        return null
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private companion object {
        /** A media campaign, a link campaign, another media campaign. */
        const val FEED = """{"status":"success","payload":{"id":1,"stories":[
            {"id":40,"type":"default","name":"Media","start_position":0,"slides":[
            {"id":36,"type":"image","background":"https://cdn.test/a.jpg","elements":[]}]},
            {"id":42,"type":"link","name":"Tariffs","avatar":"https://cdn.test/icon.png","viewed":false,"start_position":0,
             "link":"https://shop.test/tariffs","link_ios":"t2app://tariff/1","link_android":"t2app://tariff/1","slides":[]},
            {"id":41,"type":"default","name":"Second","start_position":0,"slides":[
            {"id":50,"type":"image","background":"https://cdn.test/b.jpg","elements":[]}]}]}}"""
    }
}
