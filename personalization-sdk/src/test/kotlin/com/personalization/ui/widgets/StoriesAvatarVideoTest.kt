package com.personalization.ui.widgets

import android.app.Activity
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkInfo
import android.os.Looper
import android.provider.Settings
import android.telephony.TelephonyManager
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.ui.AspectRatioFrameLayout
import com.personalization.SDK
import com.personalization.core.BridgeApi
import com.personalization.stories.StoriesManager
import com.personalization.stories.models.Story
import io.mockk.every
import io.mockk.mockk
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
import org.robolectric.shadows.ShadowNetworkInfo

/** DEV-4943: the video preview of a campaign in the feed (`avatar_video`). */
@OptIn(BridgeApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class StoriesAvatarVideoTest {

    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val sdk = mockk<SDK>(relaxed = true)
    private var feed = feed(8)

    /** A fake player: what was asked of it. */
    private inner class FakePlayer(val url: String, val listener: StoryAvatarPlayer.Listener) : StoryAvatarPlayer {
        var playing = false
        var released = false
        override fun play() {
            playing = true
        }
        override fun pause() {
            playing = false
        }
        override fun release() {
            released = true
            playing = false
        }
    }

    private val players = mutableListOf<FakePlayer>()
    private val alive get() = players.filter { !it.released }

    @Before
    fun setUp() {
        every { sdk.storiesManager } returns mockk<StoriesManager>(relaxed = true)
        every { sdk.getDid() } returns "did1"
        every { sdk.getUserSettingsValueUseCase.getShopId() } returns "shop1"
        every { sdk.sessionId } returns "sid1"
        every { sdk.segments.getAbGroup() } returns "A"
        every { sdk.requestStream } returns "android"
        every { sdk.popupsV3 } returns null
        // Wi-Fi: Robolectric's default network is mobile.
        shadowOf(activity.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).setActiveNetworkInfo(
            ShadowNetworkInfo.newInstance(NetworkInfo.DetailedState.CONNECTED, ConnectivityManager.TYPE_WIFI, 0, true, NetworkInfo.State.CONNECTED)
        )
        StoriesApiV3.runner = { it.run() }
        StoriesApiV3.http = StoriesApiV3.Http { method, _, _ ->
            if (method == "GET") StoriesApiV3.Response(200, feed) else StoriesApiV3.Response(200, """{"status":"success"}""")
        }
    }

    @After
    fun tearDown() {
        Settings.Global.putFloat(activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        StoriesApiV3.runner = { Thread(it).start() }
        StoriesApiV3.http = StoriesApiV3.defaultHttp
        ShadowDialog.getShownDialogs().forEach { it.dismiss() }
        idle()
    }

    @Test
    fun `avatar_video is an http link, other values are none`() {
        fun video(value: String) = Story(JSONObject("""{"id":1,"avatar":"a.png"$value}""")).avatarVideo
        assertEquals("https://cdn.test/a.mp4", video(""","avatar_video":" https://cdn.test/a.mp4 """"))
        assertEquals("HTTP://cdn.test/a.mp4", video(""","avatar_video":"HTTP://cdn.test/a.mp4""""))
        assertEquals("", video(""","avatar_video":"ftp://cdn.test/a.mp4""""))
        assertEquals("", video(""","avatar_video":null"""))
        assertEquals("", video(""))
    }

    @Test
    fun `only previews on the screen get a player, under the poster until the first frame, scrolling moves them`() {
        val widget = widget()
        val previews = widget.bar.previews
        val visible = previews.indices.filter { isOnScreen(previews[it]) }
        assertTrue("some, not all, previews are on the screen: $visible", visible.isNotEmpty() && visible.size < previews.size)
        assertEquals(visible.map { "https://cdn.test/$it.mp4" }, alive.map { it.url })
        assertTrue(alive.all { it.playing })
        val first = previews[visible.first()].cover
        assertNotNull(first.videoView)
        assertEquals("the poster is over the video", View.VISIBLE, first.imageView.visibility)
        assertNull("no video off the screen", previews.last().cover.videoView)

        alive.first().listener.onFirstFrame()
        assertEquals(View.INVISIBLE, first.imageView.visibility)

        widget.bar.scrollTo(100_000, 0)
        idle()
        val now = previews.indices.filter { isOnScreen(previews[it]) }
        assertTrue(now.last() == previews.lastIndex)
        assertEquals("no more players than previews on the screen", now.size, alive.size)
        assertEquals(now.map { "https://cdn.test/$it.mp4" }, alive.map { it.url })
        assertNull("the preview off the screen is the picture again", first.videoView)
        assertEquals(View.VISIBLE, first.imageView.visibility)
        assertTrue(players.size <= visible.size + now.size)
    }

    @Test
    fun `a video that fails is its poster and is not tried again`() {
        val widget = widget()
        val player = alive.first()
        val cover = widget.bar.previews[0].cover
        player.listener.onError()
        assertTrue(player.released)
        assertNull(cover.videoView)
        assertEquals(View.VISIBLE, cover.imageView.visibility)
        widget.bar.scrollTo(100_000, 0)
        idle()
        widget.bar.scrollTo(0, 0)
        idle()
        assertTrue(alive.none { it.url == player.url })
        assertEquals(1, players.count { it.url == player.url })
    }

    @Test
    fun `the videos pause in the background and while the player of stories is open`() {
        val widget = widget()
        assertTrue(alive.isNotEmpty() && alive.all { it.playing })
        widget.dispatchWindowVisibilityChanged(View.GONE)
        assertTrue(alive.isNotEmpty() && alive.none { it.playing })
        widget.dispatchWindowVisibilityChanged(View.VISIBLE)
        assertTrue(alive.all { it.playing })

        widget.open(1)
        idle()
        assertTrue(alive.isNotEmpty() && alive.none { it.playing })
        (ShadowDialog.getLatestDialog() as PersonalizationStoriesViewer).dismiss()
        idle()
        assertTrue(alive.isNotEmpty() && alive.all { it.playing })
        // Campaigns without the video and the "Saved" folder keep the picture.
        assertTrue(widget.bar.previews.indices.filter { isOnScreen(widget.bar.previews[it]) }.size == alive.size)
    }

    @Test
    fun `removing the widget releases its players`() {
        val widget = widget()
        assertTrue(alive.isNotEmpty())
        (widget.parent as ViewGroup).removeView(widget)
        assertTrue(alive.isEmpty())
    }

    @Test
    fun `taken off the window and put back three times, the widget hears a scroll or a layout once, and none once off`() {
        val widget = widget()
        val parent = widget.parent as ViewGroup
        val window = parent.viewTreeObserver
        repeat(3) {
            parent.removeView(widget)
            parent.addView(widget, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
            idle()
        }
        val videos = widget.avatarVideos
        var before = videos.updates
        window.scrolled()
        assertEquals("one update per scroll", 1, videos.updates - before)
        before = videos.updates
        window.dispatchOnGlobalLayout()
        assertEquals("one update per layout", 1, videos.updates - before)

        parent.removeView(widget)
        before = videos.updates
        window.scrolled()
        window.dispatchOnGlobalLayout()
        assertEquals("no update once the widget is off the window", before, videos.updates)
    }

    @Test
    fun `no video with animations off in the system, on Data Saver or on 2G or 3G`() {
        Settings.Global.putFloat(activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        widget()
        assertTrue(players.isEmpty())
        Settings.Global.putFloat(activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)

        val connectivity = activity.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val shadow = shadowOf(connectivity)
        fun mobile(subtype: Int) = ShadowNetworkInfo.newInstance(NetworkInfo.DetailedState.CONNECTED, ConnectivityManager.TYPE_MOBILE, subtype, true, NetworkInfo.State.CONNECTED)
        for (subtype in listOf(TelephonyManager.NETWORK_TYPE_EDGE, TelephonyManager.NETWORK_TYPE_UMTS, TelephonyManager.NETWORK_TYPE_HSPAP)) {
            shadow.setActiveNetworkInfo(mobile(subtype))
            assertTrue("subtype $subtype", StoriesNetwork.isSlow(activity, threeG = true))
        }
        assertFalse("3G is no slow network for the slides", StoriesNetwork.isSlow(activity))
        widget()
        assertTrue(players.isEmpty())

        shadow.setActiveNetworkInfo(mobile(TelephonyManager.NETWORK_TYPE_LTE))
        assertFalse(StoriesNetwork.isSlow(activity, threeG = true))
        shadow.setRestrictBackgroundStatus(ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED)
        assertTrue("Data Saver", StoriesNetwork.isSlow(activity, threeG = true))
        widget()
        assertTrue(players.isEmpty())

        shadow.setRestrictBackgroundStatus(ConnectivityManager.RESTRICT_BACKGROUND_STATUS_DISABLED)
        shadow.setActiveNetworkInfo(ShadowNetworkInfo.newInstance(NetworkInfo.DetailedState.CONNECTED, ConnectivityManager.TYPE_WIFI, 0, true, NetworkInfo.State.CONNECTED))
        widget()
        assertTrue(players.isNotEmpty())
    }

    @Test
    fun `campaigns without avatar_video show the picture`() {
        feed = feed(8, videos = setOf(1))
        val widget = widget()
        assertEquals(listOf("https://cdn.test/1.mp4"), alive.map { it.url })
        assertNull(widget.bar.previews[0].cover.videoView)
    }

    @Test
    fun `the player of the preview is muted, looped, has no audio track`() {
        val surface = TextureView(activity)
        val frame = AspectRatioFrameLayout(activity)
        val player = StoryAvatarExoPlayer(activity, "https://cdn.test/a.mp4", surface, frame, object : StoryAvatarPlayer.Listener {
            override fun onFirstFrame() = Unit
            override fun onError() = Unit
        })
        assertEquals(0f, player.exo.volume)
        assertEquals(Player.REPEAT_MODE_ONE, player.exo.repeatMode)
        assertTrue(C.TRACK_TYPE_AUDIO in player.exo.trackSelectionParameters.disabledTrackTypes)
        assertFalse(player.exo.playWhenReady)
        player.play()
        assertTrue(player.exo.playWhenReady)
        player.release()
    }

    // --- Helpers -----------------------------------------------------------------------------------

    private fun widget(): PersonalizationStories {
        val widget = PersonalizationStories(activity).apply {
            code = "main"
            apiV3Domain = "app.rees46.ru"
            imageLoader = { _, _ -> }
            avatarVideos.factory = StoryAvatarPlayer.Factory { _, url, _, _, listener -> FakePlayer(url, listener).also { players += it } }
        }
        activity.setContentView(FrameLayout(activity).apply {
            addView(widget, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        })
        widget.attach(sdk)
        idle()
        return widget
    }

    private fun isOnScreen(view: View): Boolean {
        val rect = android.graphics.Rect()
        return view.getGlobalVisibleRect(rect) && rect.width() > 0
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /** What the window does after a view in it scrolled; `dispatchOnScrollChanged` is hidden from apps. */
    private fun ViewTreeObserver.scrolled() {
        ViewTreeObserver::class.java.getDeclaredMethod("dispatchOnScrollChanged").apply { isAccessible = true }.invoke(this)
    }

    private fun feed(count: Int, videos: Set<Int>? = null): String {
        val stories = (0 until count).joinToString(",") { index ->
            val video = if (videos == null || index in videos) ""","avatar_video":"https://cdn.test/$index.mp4"""" else ""
            """{"id":${index + 1},"name":"S$index","avatar":"https://cdn.test/$index.png"$video,"start_position":0,
                "slides":[{"id":${index + 10},"type":"image","background":"https://cdn.test/$index.jpg"}]}"""
        }
        return """{"status":"success","payload":{"id":1,"settings":{},"stories":[$stories]}}"""
    }
}
