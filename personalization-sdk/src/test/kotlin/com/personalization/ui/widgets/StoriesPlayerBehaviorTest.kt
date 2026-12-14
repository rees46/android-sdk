package com.personalization.ui.widgets

import android.app.Activity
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkInfo
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.telephony.TelephonyManager
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.viewpager2.widget.ViewPager2
import com.personalization.SDK
import com.personalization.core.BridgeApi
import com.personalization.stories.StoriesManager
import com.personalization.stories.models.Story
import com.personalization.ui.widgets.StoriesFeedSettings.CloseSwipe
import com.personalization.ui.widgets.StoriesFeedSettings.SlowNetworkVideo
import com.personalization.ui.widgets.StoriesFeedSettings.ViewedOrder
import io.mockk.every
import io.mockk.mockk
import java.time.Duration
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
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowNetworkInfo

/** DEV-4951: the closing swipe, the poster of a video on a slow network, viewed campaigns to the end of the feed. */
@OptIn(BridgeApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class StoriesPlayerBehaviorTest {

    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val sdk = mockk<SDK>(relaxed = true)
    private val requests = mutableListOf<Triple<String, String, String?>>()
    private var feed = ORDER_FEED
    private val images = mutableListOf<String>()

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
        ShadowDialog.getShownDialogs().forEach { it.dismiss() }
        idle()
    }

    // --- close_swipe -------------------------------------------------------------------------------

    @Test
    fun `close_swipe picks the direction that closes, any keeps both`() {
        assertTrue(StoriesPlayerBehavior.closesDown(StoriesFeedSettings.DEFAULT) && StoriesPlayerBehavior.closesUp(StoriesFeedSettings.DEFAULT))
        assertTrue(StoriesPlayerBehavior.closesDown(StoriesFeedSettings(closeSwipe = CloseSwipe.DOWN)))
        assertFalse(StoriesPlayerBehavior.closesUp(StoriesFeedSettings(closeSwipe = CloseSwipe.DOWN)))
        assertTrue(StoriesPlayerBehavior.closesUp(StoriesFeedSettings(closeSwipe = CloseSwipe.UP)))
        assertFalse(StoriesPlayerBehavior.closesDown(StoriesFeedSettings(closeSwipe = CloseSwipe.UP)))
    }

    @Test
    fun `the player closes only by the swipe of the theme`() {
        fun closes(setting: CloseSwipe, dy: Float): Boolean {
            val viewer = viewer(IMAGES, StoriesFeedSettings(closeSwipe = setting))
            swipe(viewer, dy)
            val closed = !viewer.isShowing
            viewer.dismiss()
            idle()
            return closed
        }
        assertTrue(closes(CloseSwipe.ANY, 600f))
        assertTrue(closes(CloseSwipe.ANY, -600f))
        assertTrue(closes(CloseSwipe.DOWN, 600f))
        assertFalse(closes(CloseSwipe.DOWN, -600f))
        assertTrue(closes(CloseSwipe.UP, -600f))
        assertFalse(closes(CloseSwipe.UP, 600f))
        // Shorter than the threshold closes nothing.
        assertFalse(closes(CloseSwipe.ANY, 60f))
    }

    // --- slow_network_video ------------------------------------------------------------------------

    @Test
    fun `on a network known as slow a video slide with a poster is its picture, no sound button, no player`() {
        val viewer = viewer(VIDEOS, StoriesFeedSettings.DEFAULT, slow = true)
        val view = current(viewer)
        assertTrue(view.videoPoster)
        assertFalse(view.isVideo)
        assertTrue(view.isMedia)
        assertNull(view.playerView)
        assertTrue(images.contains("https://cdn.test/v1.jpg"))
        assertTrue(all(view).none { it is com.personalization.ui.components.PersonalizationStoryUsedProducts })
    }

    @Test
    fun `the poster needs the setting poster, a preview and api v3`() {
        val slow = StoriesApiV3.parse(VIDEOS)[0].getSlide(0)
        val noPreview = StoriesApiV3.parse(VIDEOS)[0].getSlide(2)
        assertTrue(StoriesPlayerBehavior.usePoster(StoriesFeedSettings.DEFAULT, slow, v3 = true, slow = true))
        assertFalse(StoriesPlayerBehavior.usePoster(StoriesFeedSettings.DEFAULT, slow, v3 = true, slow = false))
        assertFalse(StoriesPlayerBehavior.usePoster(StoriesFeedSettings(slowNetworkVideo = SlowNetworkVideo.VIDEO), slow, v3 = true, slow = true))
        assertFalse(StoriesPlayerBehavior.usePoster(StoriesFeedSettings.DEFAULT, noPreview, v3 = true, slow = true))
        assertFalse(StoriesPlayerBehavior.usePoster(StoriesFeedSettings.DEFAULT, slow, v3 = false, slow = true))

        val video = viewer(VIDEOS, StoriesFeedSettings(slowNetworkVideo = SlowNetworkVideo.VIDEO), slow = true)
        assertTrue(current(video).isVideo)
        assertNotNull(current(video).playerView)
    }

    @Test
    fun `no data - this and the next video slides of the opening are posters, a new opening tries the video again`() {
        val viewer = viewer(VIDEOS, StoriesFeedSettings.DEFAULT)
        assertTrue(current(viewer).isVideo)
        viewer.giveUpVideo(noData = true)
        idle()
        assertTrue(current(viewer).videoPoster)
        tapForward(viewer)
        assertEquals("v2", current(viewer).slide.id)
        assertTrue(current(viewer).videoPoster)
        // A video slide without a poster plays as before.
        tapForward(viewer)
        assertEquals("v3", current(viewer).slide.id)
        assertTrue(current(viewer).isVideo)
        viewer.dismiss()
        idle()

        assertTrue(current(viewer(VIDEOS, StoriesFeedSettings.DEFAULT)).isVideo)
    }

    @Test
    fun `data but no start in 10 s - only this slide is a poster`() {
        val viewer = viewer(VIDEOS, StoriesFeedSettings.DEFAULT)
        viewer.giveUpVideo(noData = false)
        idle()
        assertTrue(current(viewer).videoPoster)
        tapForward(viewer)
        assertEquals("v2", current(viewer).slide.id)
        assertTrue(current(viewer).isVideo)
    }

    @Test
    fun `the watch gives up after 3 s without data or 10 s without a start, data keeps it waiting`() {
        val handler = Handler(Looper.getMainLooper())
        val results = mutableListOf<Boolean>()
        val watch = StoryVideoWatch(handler) { results += it }

        watch.start()
        advance(2_999)
        assertTrue(results.isEmpty())
        advance(1)
        assertEquals(listOf(true), results)
        assertFalse(watch.isWatching)

        results.clear()
        watch.start()
        repeat(4) {
            advance(2_000)
            watch.data()
        }
        assertTrue(results.isEmpty())
        advance(2_000)
        assertEquals(listOf(false), results)
        advance(10_000)
        assertEquals(listOf(false), results)

        // The video started: nothing more.
        results.clear()
        watch.start()
        advance(1_000)
        watch.stop()
        watch.data()
        advance(20_000)
        assertTrue(results.isEmpty())

        // In the background the time stands still.
        watch.start()
        advance(1_000)
        watch.freeze(true)
        advance(30_000)
        assertTrue(results.isEmpty())
        watch.freeze(false)
        advance(1_999)
        assertTrue(results.isEmpty())
        advance(1)
        assertEquals(listOf(true), results)
    }

    @Test
    fun `data saver on a metered network and 2G are slow, 3G, LTE and wifi are not`() {
        val connectivity = activity.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val shadow = shadowOf(connectivity)
        fun mobile(subtype: Int) = ShadowNetworkInfo.newInstance(
            NetworkInfo.DetailedState.CONNECTED, ConnectivityManager.TYPE_MOBILE, subtype, true, NetworkInfo.State.CONNECTED
        )
        for (subtype in listOf(TelephonyManager.NETWORK_TYPE_EDGE, TelephonyManager.NETWORK_TYPE_GPRS, TelephonyManager.NETWORK_TYPE_1xRTT)) {
            shadow.setActiveNetworkInfo(mobile(subtype))
            assertTrue("subtype $subtype", StoriesNetwork.isSlow(activity))
        }
        for (subtype in listOf(TelephonyManager.NETWORK_TYPE_UMTS, TelephonyManager.NETWORK_TYPE_HSPA, TelephonyManager.NETWORK_TYPE_LTE)) {
            shadow.setActiveNetworkInfo(mobile(subtype))
            assertFalse("subtype $subtype", StoriesNetwork.isSlow(activity))
        }
        shadow.setActiveNetworkInfo(mobile(TelephonyManager.NETWORK_TYPE_LTE))
        shadow.setRestrictBackgroundStatus(ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED)
        assertTrue(StoriesNetwork.isSlow(activity))
        shadow.setRestrictBackgroundStatus(ConnectivityManager.RESTRICT_BACKGROUND_STATUS_WHITELISTED)
        assertFalse(StoriesNetwork.isSlow(activity))
        shadow.setActiveNetworkInfo(
            ShadowNetworkInfo.newInstance(NetworkInfo.DetailedState.CONNECTED, ConnectivityManager.TYPE_WIFI, 0, true, NetworkInfo.State.CONNECTED)
        )
        assertFalse(StoriesNetwork.isSlow(activity))
    }

    // --- viewed_order ------------------------------------------------------------------------------

    @Test
    fun `end puts pinned first, then not viewed, then viewed, newly viewed to the very end, keep changes nothing`() {
        val stories = StoriesApiV3.parse(ORDER_FEED)
        val end = StoriesFeedSettings(viewedOrder = ViewedOrder.END)
        assertEquals(listOf(1, 2, 3, 4, 5), stories.map { it.id })
        // 1 viewed, 2 pinned and viewed, 3 new, 4 viewed, 5 new.
        assertEquals(listOf(2, 3, 5, 1, 4), StoriesPlayerBehavior.orderViewed(end, stories).map { it.id })
        assertSame(stories, StoriesPlayerBehavior.orderViewed(StoriesFeedSettings.DEFAULT, stories))

        val ordered = StoriesPlayerBehavior.orderViewed(end, stories)
        val before = StoriesPlayerBehavior.viewedIds(ordered)
        assertEquals(setOf(1, 2, 4), before)
        ordered.first { it.id == 3 }.isViewed = true
        assertEquals(listOf(2, 5, 1, 4, 3), StoriesPlayerBehavior.orderViewed(end, ordered, before).map { it.id })
    }

    @Test
    fun `the feed is ordered when it loads and after the player is closed, not while it is open`() {
        feed = ORDER_FEED.replace("\"settings\":{}", "\"settings\":{\"viewed_order\":\"end\"}")
        val widget = widget()
        assertEquals(listOf(2, 3, 5, 1, 4), widget.stories.map { it.id })

        // Open campaign 3 (index 1) and leave it forward to 5: 3 is viewed now.
        widget.open(1)
        idle()
        val viewer = ShadowDialog.getLatestDialog() as PersonalizationStoriesViewer
        viewer.pause()
        tapForward(viewer)
        assertTrue(widget.stories.first { it.id == 3 }.isViewed)
        assertEquals(listOf(2, 3, 5, 1, 4), widget.stories.map { it.id })
        viewer.dismiss()
        idle()
        assertEquals(listOf(2, 5, 1, 4, 3), widget.stories.map { it.id })

        feed = ORDER_FEED
        assertEquals(listOf(1, 2, 3, 4, 5), widget().stories.map { it.id })
    }

    // --- Helpers -----------------------------------------------------------------------------------

    private fun widget() = PersonalizationStories(activity).apply {
        code = "main"
        apiV3Domain = "app.rees46.ru"
        imageLoader = { _, url -> images += url }
        attach(sdk)
        idle()
    }

    private fun viewer(feed: String, settings: StoriesFeedSettings, slow: Boolean = false): PersonalizationStoriesViewer =
        PersonalizationStoriesViewer(activity, StoriesApiV3.parse(feed)).apply {
            code = "main"
            sdk = this@StoriesPlayerBehaviorTest.sdk
            apiV3Domain = "app.rees46.ru"
            feedSettings = settings
            networkSlow = { slow }
            imageLoader = { _, url -> images += url }
            pause()
            show()
            idle()
        }

    private fun pager(viewer: PersonalizationStoriesViewer) = all(viewer.window!!.decorView).filterIsInstance<ViewPager2>().first()

    private fun current(viewer: PersonalizationStoriesViewer): StorySlideView {
        val index = pager(viewer).currentItem
        return all(viewer.window!!.decorView).filterIsInstance<StorySlideView>().first { it.storyIndex == index && it.isAttachedToWindow }
    }

    private fun tapForward(viewer: PersonalizationStoriesViewer) {
        val touch = all(current(viewer)).filterIsInstance<StoryTouchLayer>().first()
        val now = SystemClock.uptimeMillis()
        val x = touch.width - 5f
        touch.dispatchTouchEvent(MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, 5f, 0))
        touch.dispatchTouchEvent(MotionEvent.obtain(now, now + 50, MotionEvent.ACTION_UP, x, 5f, 0))
        idle()
    }

    /** A vertical swipe of [dy] px through the middle of the root of the viewer. */
    private fun swipe(viewer: PersonalizationStoriesViewer, dy: Float) {
        val root = all(viewer.window!!.decorView).filterIsInstance<StoryDismissLayout>().first()
        val x = root.width / 2f
        val y = root.height / 2f
        val start = SystemClock.uptimeMillis()
        root.dispatchTouchEvent(MotionEvent.obtain(start, start, MotionEvent.ACTION_DOWN, x, y, 0))
        for (step in 1..10) {
            root.dispatchTouchEvent(MotionEvent.obtain(start, start + step * 30L, MotionEvent.ACTION_MOVE, x, y + dy * step / 10, 0))
        }
        root.dispatchTouchEvent(MotionEvent.obtain(start, start + 400, MotionEvent.ACTION_UP, x, y + dy, 0))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
    }

    private fun advance(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun all(view: View): List<View> =
        if (view !is ViewGroup) listOf(view) else listOf(view) + (0 until view.childCount).flatMap { all(view.getChildAt(it)) }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private companion object {
        const val IMAGES = """{"status":"success","payload":{"id":1,"stories":[{"id":40,"name":"Media","start_position":0,"slides":[
            {"id":36,"type":"image","background":"https://cdn.test/a.jpg","elements":[]}]}]}}"""

        /** Video slides: v1 and v2 with a poster, v3 without. */
        const val VIDEOS = """{"status":"success","payload":{"id":1,"stories":[{"id":40,"name":"Video","start_position":0,"slides":[
            {"id":"v1","type":"video","background":"https://cdn.test/v1.mp4","preview":"https://cdn.test/v1.jpg","duration":7,"elements":[]},
            {"id":"v2","type":"video","background":"https://cdn.test/v2.mp4","preview":"https://cdn.test/v2.jpg","elements":[]},
            {"id":"v3","type":"video","background":"https://cdn.test/v3.mp4","preview":"","elements":[]}]}]}}"""

        const val ORDER_FEED = """{"status":"success","payload":{"id":1,"settings":{},"stories":[
            {"id":1,"name":"Viewed","viewed":true,"start_position":0,"slides":[{"id":11,"type":"image","background":"https://cdn.test/1.jpg"}]},
            {"id":2,"name":"Pinned","viewed":true,"pinned":true,"start_position":0,"slides":[{"id":21,"type":"image","background":"https://cdn.test/2.jpg"}]},
            {"id":3,"name":"New","start_position":0,"slides":[{"id":31,"type":"image","background":"https://cdn.test/3.jpg"}]},
            {"id":4,"name":"Viewed too","viewed":true,"start_position":0,"slides":[{"id":41,"type":"image","background":"https://cdn.test/4.jpg"}]},
            {"id":5,"name":"New too","start_position":0,"slides":[{"id":51,"type":"image","background":"https://cdn.test/5.jpg"}]}]}}"""
    }
}
