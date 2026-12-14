package com.personalization.ui.widgets

import android.app.Activity
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.core.graphics.Insets
import androidx.viewpager2.widget.ViewPager2
import com.bumptech.glide.load.resource.gif.GifDrawable
import com.personalization.Product
import com.personalization.SDK
import com.personalization.core.BridgeApi
import com.personalization.stories.StoriesManager
import com.personalization.stories.models.Slide
import com.personalization.stories.models.Story
import com.personalization.stories.models.StoryReaction
import com.personalization.stories.models.elements.ButtonElement
import com.personalization.ui.components.PersonalizationStoryCover
import com.personalization.ui.components.PersonalizationStoryPreview
import io.mockk.every
import io.mockk.mockk
import java.time.Duration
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

/** DEV-4937: "Like", "Dislike" and "Save" of the player, the "Saved" folder at the end of the feed, "Pinned". */
@OptIn(BridgeApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class StoriesReactionsTest {

    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val sdk = mockk<SDK>(relaxed = true)
    private val requests = mutableListOf<Triple<String, String, String?>>()
    private var feed = FEED
    private var saved = SAVED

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
            when {
                method != "GET" -> StoriesApiV3.Response(200, """{"status":"success"}""")
                url.contains("/saved?") -> StoriesApiV3.Response(200, saved)
                else -> StoriesApiV3.Response(200, feed)
            }
        }
    }

    @After
    fun tearDown() {
        StoriesApiV3.runner = { Thread(it).start() }
        StoriesApiV3.http = StoriesApiV3.defaultHttp
        ShadowDialog.getShownDialogs().forEach { it.dismiss() }
        idle()
    }

    // --- Logic -------------------------------------------------------------------------------------

    @Test
    fun `the buttons on in the theme are shown in the order like, dislike, save, the folder needs save and a count`() {
        val all = StoriesFeedSettings(likeButton = true, dislikeButton = true, saveButton = true)
        assertEquals(listOf(StoryAction.LIKE, StoryAction.DISLIKE, StoryAction.SAVE), all.actions)
        assertEquals(listOf(StoryAction.SAVE), StoriesFeedSettings(saveButton = true).actions)
        assertTrue(StoriesFeedSettings.DEFAULT.actions.isEmpty())

        assertTrue(all.savedFolderShown(1))
        assertFalse(all.savedFolderShown(0))
        assertFalse(StoriesFeedSettings(likeButton = true).savedFolderShown(3))
    }

    @Test
    fun `a second tap takes the reaction back, the other one switches it, save follows favorite`() {
        assertEquals(StoryReaction.LIKE, StoriesActions.nextReaction(null, StoryAction.LIKE))
        assertNull(StoriesActions.nextReaction(StoryReaction.LIKE, StoryAction.LIKE))
        assertEquals(StoryReaction.DISLIKE, StoriesActions.nextReaction(StoryReaction.LIKE, StoryAction.DISLIKE))
        assertEquals(StoryReaction.LIKE, StoriesActions.nextReaction(StoryReaction.DISLIKE, StoryAction.LIKE))

        val story = StoriesApiV3.parse(FEED)[0]
        assertTrue(StoriesActions.isActive(StoryAction.LIKE, story))
        assertFalse(StoriesActions.isActive(StoryAction.DISLIKE, story))
        assertTrue(StoriesActions.isActive(StoryAction.SAVE, story))
    }

    @Test
    fun `the colors come from the theme, without them white and the web default`() {
        val themed = StoriesFeedSettings(actionColor = "#00ff00", actionActiveColor = "rgba(255,0,0,1)")
        assertEquals(0xFF00FF00.toInt(), StoryActionButton.color(themed))
        assertEquals(0xFFFF0000.toInt(), StoryActionButton.activeColor(themed))
        assertEquals(android.graphics.Color.WHITE, StoryActionButton.color(StoriesFeedSettings(actionColor = "nope")))
        assertEquals(0xFFFD7C50.toInt(), StoryActionButton.activeColor(StoriesFeedSettings.DEFAULT))
    }

    // --- Player ------------------------------------------------------------------------------------

    @Test
    fun `buttons on in the theme are in the player with the state of the feed, off ones are not`() {
        val viewer = open(widget())
        val buttons = buttons(viewer)
        assertEquals(listOf(StoryAction.LIKE, StoryAction.DISLIKE, StoryAction.SAVE), buttons.map { it.action })
        // The feed says like and saved: the state is restored when the campaign is opened again.
        assertEquals(listOf(true, false, true), buttons.map { it.active })
        assertEquals(listOf("Like", "Dislike", "Save"), buttons.map { it.contentDescription.toString() })
        viewer.dismiss()
        idle()

        feed = FEED.replace("\"dislike_button\":\"visible\"", "\"dislike_button\":\"hidden\"").replace("\"save_button\":\"visible\"", "\"save_button\":\"hidden\"")
        assertEquals(listOf(StoryAction.LIKE), buttons(open(widget())).map { it.action })
        ShadowDialog.getLatestDialog().dismiss()
        idle()

        feed = FEED.replace(Regex("\"settings\":\\{[^}]*\\}"), "\"settings\":{}")
        assertTrue(buttons(open(widget())).isEmpty())
    }

    @Test
    fun `the old api has no buttons whatever the settings`() {
        val viewer = PersonalizationStoriesViewer(activity, StoriesApiV3.parse(FEED)).apply {
            code = "main"
            sdk = this@StoriesReactionsTest.sdk
            apiV3Domain = null
            feedSettings = StoriesFeedSettings(likeButton = true, saveButton = true)
            imageLoader = { _, _ -> }
            pause()
            show()
        }
        idle()
        assertTrue(buttons(viewer).isEmpty())
    }

    @Test
    fun `taps on like and dislike send like, unlike and dislike with the slide on screen and change the state at once`() {
        val widget = widget()
        val story = widget.stories[0]
        val viewer = open(widget)
        requests.clear()

        fun tap(action: StoryAction) {
            buttons(viewer).first { it.action == action }.performClick()
            idle()
        }

        tap(StoryAction.LIKE)
        assertNull(story.reaction)
        assertEquals(listOf(false, false), buttons(viewer).take(2).map { it.active })
        tap(StoryAction.DISLIKE)
        assertEquals(StoryReaction.DISLIKE, story.reaction)
        tap(StoryAction.LIKE)
        assertEquals(StoryReaction.LIKE, story.reaction)
        assertEquals(listOf(true, false), buttons(viewer).take(2).map { it.active })

        assertEquals(listOf("unlike:36", "dislike:36", "like:36"), events())
        // The buttons do not move the slide.
        assertTrue(viewer.isShowing)
        assertEquals(0, pager(viewer).currentItem)
    }

    @Test
    fun `save and its removal send favorite and unfavorite and show or hide the folder without a new feed`() {
        val widget = widget()
        assertNotNull(folder(widget))
        val viewer = open(widget)
        requests.clear()

        val save = buttons(viewer).first { it.action == StoryAction.SAVE }
        save.performClick()
        idle()
        assertFalse(widget.stories[0].isFavorite)
        assertFalse(save.active)
        assertEquals(0, widget.savedCount)
        assertNull(folder(widget))

        save.performClick()
        idle()
        assertTrue(widget.stories[0].isFavorite)
        assertEquals(1, widget.savedCount)
        assertNotNull(folder(widget))

        assertEquals(listOf("unfavorite:36", "favorite:36"), events())
        assertEquals(0, requests.count { it.first == "GET" })
    }

    @Test
    fun `the host's setReaction and setFavorite update the buttons and the folder too`() {
        val widget = widget()
        val viewer = open(widget)
        assertTrue(widget.setReaction(40, StoryReaction.DISLIKE))
        assertTrue(widget.setFavorite(40, false))
        idle()
        assertEquals(listOf(false, true, false), buttons(viewer).map { it.active })
        assertEquals(0, widget.savedCount)
        viewer.dismiss()
        idle()
        // Without an open viewer, and the same value twice counts once.
        assertTrue(widget.setFavorite(41, true))
        assertTrue(widget.setFavorite(41, true))
        assertEquals(1, widget.savedCount)
    }

    @Test
    fun `after a link campaign in the feed the buttons show and send the state of their own campaign`() {
        feed = LINKED
        val widget = widget()
        assertEquals(listOf(40, 41, 42, 43, 44), widget.stories.map { it.id })
        // The player has no link campaign: the last campaign is the fourth in it, the fifth in the feed.
        val viewer = open(widget, 4)
        requests.clear()

        // The last campaign is liked and not saved, the one before it has neither.
        assertEquals(listOf(true, false, false), buttons(viewer).map { it.active })
        buttons(viewer).first { it.action == StoryAction.LIKE }.performClick()
        buttons(viewer).first { it.action == StoryAction.SAVE }.performClick()
        idle()

        val sent = requests.filter { it.first == "POST" }.mapNotNull { it.third?.let(::JSONObject) }
            .filter { it.getString("event") in setOf("like", "unlike", "favorite", "unfavorite") }
            .map { it.getString("event") + ":" + it.getInt("story_id") + ":" + it.getString("slide_id") }
        assertEquals(listOf("unlike:44:50", "favorite:44:50"), sent)
        assertEquals(listOf(false, false, true), buttons(viewer).map { it.active })
        assertNull(widget.stories[4].reaction)
        assertTrue(widget.stories[4].isFavorite)
        assertNull(widget.stories[3].reaction)
        assertFalse(widget.stories[3].isFavorite)
    }

    @Test
    fun `a tap or a long press on a button neither pauses nor moves the slide, a swipe from it does not close`() {
        val host = ActionsHost()
        val slide = Slide(JSONObject("""{"id":"36","type":"image","background":"https://cdn.test/a.jpg"}"""))
        val root = StoryDismissLayout(activity)
        var dragged = false
        root.onDragChange = { dragged = dragged || it }
        val view = StorySlideView(activity, 0, 0, slide, 1, host)
        root.addView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        activity.setContentView(root, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        idle()
        val like = view.actionButtons.first()
        // The root gets the events in its own coordinates.
        val location = IntArray(2).also(like::getLocationOnScreen)
        val origin = IntArray(2).also(root::getLocationOnScreen)
        val x = location[0] - origin[0] + like.width / 2f
        val y = location[1] - origin[1] + like.height / 2f

        // Long press, then a swipe down from the button.
        val start = SystemClock.uptimeMillis()
        root.dispatchTouchEvent(MotionEvent.obtain(start, start, MotionEvent.ACTION_DOWN, x, y, 0))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
        root.dispatchTouchEvent(MotionEvent.obtain(start, start + 500, MotionEvent.ACTION_MOVE, x, y + 400, 0))
        root.dispatchTouchEvent(MotionEvent.obtain(start, start + 600, MotionEvent.ACTION_UP, x, y + 400, 0))
        idle()
        assertTrue(host.holds.isEmpty())
        assertTrue(host.taps.isEmpty())
        assertFalse(dragged)

        // A tap is the button's only.
        val now = SystemClock.uptimeMillis()
        root.dispatchTouchEvent(MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0))
        root.dispatchTouchEvent(MotionEvent.obtain(now, now + 50, MotionEvent.ACTION_UP, x, y, 0))
        idle()
        assertEquals(listOf(StoryAction.LIKE), host.actionsTapped)
        assertTrue(host.taps.isEmpty())
    }

    // --- The "Saved" folder ------------------------------------------------------------------------

    @Test
    fun `the folder is at the end of the feed and opens the saved campaigns in the same player`() {
        val widget = widget()
        val preview = folder(widget)!!
        assertEquals("Saved", preview.title.toString())
        val row = widget.bar.getChildAt(0) as ViewGroup
        assertTrue(row.getChildAt(row.childCount - 1) === preview)

        requests.clear()
        preview.performClick()
        idle()
        assertEquals("https://app.rees46.ru/api/v3/storefront/stories/main/saved?$IDENTITY", requests.first().second)
        val viewer = ShadowDialog.getLatestDialog() as PersonalizationStoriesViewer
        assertTrue(viewer.isShowing)
        assertEquals("preview_click:36", events(all = true).first())

        // A dislike and a removal in the folder go back to the campaign of the feed when it is closed.
        buttons(viewer).first { it.action == StoryAction.DISLIKE }.performClick()
        buttons(viewer).first { it.action == StoryAction.SAVE }.performClick()
        idle()
        assertEquals(StoryReaction.LIKE, widget.stories[0].reaction)
        viewer.dismiss()
        idle()
        assertEquals(StoryReaction.DISLIKE, widget.stories[0].reaction)
        assertFalse(widget.stories[0].isFavorite)
        assertEquals(0, widget.savedCount)
        assertNull(folder(widget))
    }

    @Test
    fun `no saved count or save off - no folder, an empty folder disappears without a player`() {
        feed = FEED.replace("\"saved_count\":1", "\"saved_count\":0")
        assertNull(folder(widget()))
        feed = FEED.replace("\"save_button\":\"visible\"", "\"save_button\":\"hidden\"")
        assertNull(folder(widget()))

        feed = FEED
        saved = """{"status":"success","payload":{"id":1,"stories":[]}}"""
        val widget = widget()
        folder(widget)!!.performClick()
        idle()
        assertEquals(0, ShadowDialog.getShownDialogs().size)
        assertEquals(0, widget.savedCount)
        assertNull(folder(widget))
    }

    // --- "Pinned" ----------------------------------------------------------------------------------

    @Test
    fun `a pinned campaign has the Pinned star, a saved one does not`() {
        val cover = PersonalizationStoryCover(activity).apply { state = PersonalizationStoryCover.State.PINNED }
        val badge = all(cover).first { it.contentDescription == "Pinned" }
        assertEquals(View.VISIBLE, badge.visibility)
        val story = StoriesApiV3.parse(FEED)[0]
        assertTrue(story.isFavorite && !story.isPinned)
        assertEquals(PersonalizationStoryCover.State.DEFAULT, StoriesMapping.itemV3(story).state)
    }

    // --- Helpers -----------------------------------------------------------------------------------

    private fun widget() = PersonalizationStories(activity).apply {
        code = "main"
        apiV3Domain = "app.rees46.ru"
        imageLoader = { _, _ -> }
        attach(sdk)
        idle()
    }

    private fun open(widget: PersonalizationStories, index: Int = 0): PersonalizationStoriesViewer {
        widget.open(index)
        idle()
        return (ShadowDialog.getLatestDialog() as PersonalizationStoriesViewer).also {
            it.pause()
            idle()
        }
    }

    private fun folder(widget: PersonalizationStories): PersonalizationStoryPreview? {
        val row = widget.bar.getChildAt(0) as ViewGroup
        return (0 until row.childCount).map(row::getChildAt).filterIsInstance<PersonalizationStoryPreview>()
            .firstOrNull { it.title?.toString() == "Saved" }
    }

    private fun pager(viewer: PersonalizationStoriesViewer) = find(viewer.window!!.decorView, ViewPager2::class.java)!!

    /** Buttons of the slide on screen. */
    private fun buttons(viewer: PersonalizationStoriesViewer): List<StoryActionButton> {
        val current = pager(viewer).currentItem
        return all(viewer.window!!.decorView).filterIsInstance<StorySlideView>().firstOrNull { it.storyIndex == current }
            ?.actionButtons.orEmpty()
    }

    private fun events(all: Boolean = false): List<String> = requests.filter { it.first == "POST" }.map {
        val body = JSONObject(it.third!!)
        body.getString("event") + ":" + body.getString("slide_id")
    }.filter { all || it.substringBefore(':') !in setOf("preview_click", "view", "complete", "view_time", "close") }

    private fun <T : View> find(view: View, type: Class<T>): T? = all(view).firstOrNull(type::isInstance)?.let(type::cast)

    private fun all(view: View): List<View> =
        if (view !is ViewGroup) listOf(view) else listOf(view) + (0 until view.childCount).flatMap { all(view.getChildAt(it)) }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private class ActionsHost : StorySlideHost {
        override val texts = StoriesTexts("Promo code", "Copied", "More info", "Used products", "Hide products", "Retry", "Close", "Sound on", "Sound off", "Share")
        override val v3 = true
        override val muted = true
        override val sheetOpen = false
        override val insets: Insets = Insets.NONE
        override val actions = listOf(StoryAction.LIKE, StoryAction.SAVE)
        val taps = mutableListOf<Float>()
        val holds = mutableListOf<Boolean>()
        val actionsTapped = mutableListOf<StoryAction>()

        override fun onAction(view: StorySlideView, action: StoryAction) {
            actionsTapped += action
        }
        override fun loadImage(view: ImageView, url: String, onReady: (() -> Unit)?, onFailed: (() -> Unit)?) = Unit
        override fun loadSlideImage(view: ImageView, url: String, onAnimation: (Long?, GifDrawable) -> Unit, onReady: () -> Unit, onFailed: () -> Unit) = Unit
        override fun onTap(x: Float, width: Int, rtl: Boolean) {
            taps += x
        }
        override fun onHold(hold: Boolean) {
            holds += hold
        }
        override fun onOutsideSheetTap() = Unit
        override fun onSheet(open: Boolean) = Unit
        override fun onButton(button: ButtonElement, product: Product?) = Unit
        override fun onProduct(product: Product) = Unit
        override fun onCarouselProduct(product: Product) = Unit
        override fun onPromoCopied() = Unit
        override fun onSoundToggle() = Unit
        override fun onRetry(view: StorySlideView) = Unit
        override fun onClose() = Unit
        override fun onShare(url: String) = Unit
    }

    private companion object {
        const val IDENTITY = "shop_id=shop1&did=did1&sid=sid1&segment=A&stream=android"

        const val FEED = """{"status":"success","payload":{"id":1,"saved_count":1,"settings":{"like_button":"visible",
            "dislike_button":"visible","save_button":"visible","action_color":"#00ff00","action_active_color":"#ff0000"},"stories":[
            {"id":40,"name":"Media","reaction":"like","favorite":true,"start_position":0,"slides":[
            {"id":36,"type":"image","background":"https://cdn.test/a.jpg","elements":[]},
            {"id":37,"type":"image","background":"https://cdn.test/b.jpg","elements":[]}]},
            {"id":41,"name":"Second","start_position":0,"slides":[{"id":38,"type":"image","background":"https://cdn.test/c.jpg","elements":[]}]}]}}"""

        /** A, B, a link campaign, D and E: E is liked, D has nothing. */
        const val LINKED = """{"status":"success","payload":{"id":1,"saved_count":0,"settings":{"like_button":"visible",
            "dislike_button":"visible","save_button":"visible"},"stories":[
            {"id":40,"name":"A","start_position":0,"slides":[{"id":36,"type":"image","background":"https://cdn.test/a.jpg","elements":[]}]},
            {"id":41,"name":"B","start_position":0,"slides":[{"id":38,"type":"image","background":"https://cdn.test/b.jpg","elements":[]}]},
            {"id":42,"type":"link","name":"Tariffs","link":"https://shop.test/t","link_android":"t2app://tariff/1","slides":[]},
            {"id":43,"name":"D","start_position":0,"slides":[{"id":49,"type":"image","background":"https://cdn.test/d.jpg","elements":[]}]},
            {"id":44,"name":"E","reaction":"like","start_position":0,"slides":[{"id":50,"type":"image","background":"https://cdn.test/e.jpg","elements":[]}]}]}}"""

        const val SAVED = """{"status":"success","payload":{"id":1,"stories":[
            {"id":40,"name":"Media","reaction":"like","favorite":true,"start_position":0,"slides":[
            {"id":36,"type":"image","background":"https://cdn.test/a.jpg","elements":[]}]}]}}"""
    }
}
