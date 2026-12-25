// The feed of popups v3 is internal to the SDK: the tests put their own under the real banner group.
@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package com.personalization.demo.shop

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.descendants
import com.personalization.SDK
import com.personalization.demo.R
import com.personalization.popups.PopupV3
import com.personalization.popups.PopupsV3Engine
import com.personalization.popups.PopupsV3Frequency
import com.personalization.popups.PopupsV3List
import com.personalization.popups.PopupsV3ListResult
import com.personalization.popups.PopupsV3ListResult.Success
import com.personalization.popups.PopupsV3MemoryStorage
import com.personalization.popups.PopupsV3Presenter
import com.personalization.popups.PopupsV3Scheduler
import com.personalization.popups.PopupsV3Transport
import com.personalization.ui.popups.PersonalizationBannerGroupView
import com.personalization.ui.widgets.PersonalizationInstantSearchField
import com.personalization.ui.widgets.PersonalizationStories
import io.mockk.every
import io.mockk.mockk
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The banner group of Home between the search row and the stories: the gaps of the page with and without
 * banners, and no show of a banner the search mode hides. The feed is made here, no server.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w390dp-h844dp-mdpi")
class ShopHomeBannersTest {

    private class Feed(var banners: List<JSONObject>) : PopupsV3Transport {
        val events = mutableListOf<String>()

        override fun list(testMode: Boolean, debug: Boolean, callback: (PopupsV3ListResult) -> Unit) {
            val payload = JSONObject().put("ttl", 300).put("popups", JSONArray(banners))
            callback(Success(PopupsV3List.parse(JSONObject().put("status", "success").put("payload", payload).toString())))
        }

        override fun one(id: Int, testMode: Boolean, callback: (PopupV3?) -> Unit) = callback(null)

        override fun event(id: Int, event: String, channel: String?) {
            events += "$event $id"
        }

        override fun promoCode(listId: String, callback: (String?) -> Unit) = callback(null)
    }

    private class NoTimers : PopupsV3Scheduler {
        override fun schedule(delayMs: Long, task: () -> Unit): () -> Unit = {}
    }

    private class NoPopups : PopupsV3Presenter {
        override fun canOpen(popup: PopupV3): String? = "no popups here"
        override fun present(popup: PopupV3, variables: Map<String, String>, listener: PopupsV3Presenter.Listener) = Unit
    }

    private fun banner(id: Int, code: String = "mntest", rotation: String = "priority"): JSONObject {
        val text = JSONObject().put("id", "t").put("type", "text").put("rowId", "r").put("partIndex", 0)
            .put("style", JSONObject().put("message", "Banner $id"))
        val row = JSONObject().put("id", "r").put("columns", JSONArray().put(100)).put("minHeight", 40)
        return JSONObject().put("id", id).put("layout", "inline").put("placement", "slot").put("trigger_type", JSONObject.NULL)
            .put("frequency", "every_page").put("priority", 100 - id)
            .put("banner_group", JSONObject().put("code", code).put("rotation", rotation).put("interval_seconds", 5))
            .put("design", JSONObject().put("rows", JSONArray().put(row)).put("elements", JSONArray().put(text)))
    }

    /** Home on a screen of 390, with the feed of [banners] under its group. */
    private inner class Home(banners: List<JSONObject>) {
        val feed = Feed(banners)
        private var now = 0L
        private val sdk = mockk<SDK>(relaxed = true)
        private val activity = Robolectric.buildActivity(AppCompatActivity::class.java)
            .also { it.get().setTheme(R.style.Theme_PersonalizationDemo) }.setup().get()
        private val shop = mockk<DemoShop>(relaxed = true).also {
            every { it.context } returns activity
            every { it.sdk } returns sdk
            every { it.shopId } returns "shop-1"
            every { it.storiesCode } returns "stories"
        }
        private val engine = PopupsV3Engine(
            transport = feed, presenter = NoPopups(),
            frequency = PopupsV3Frequency(PopupsV3MemoryStorage(), { now }, { "SID" }, { false }),
            scheduler = NoTimers(), clock = { now }, sid = { "SID" }, testMode = { false }, debug = { false }, log = {}
        )
        private val home = ShopHome(shop)
        private val views get() = (home.view as ViewGroup).descendants
        val group = views.filterIsInstance<PersonalizationBannerGroupView>().single()
        private val stories = views.filterIsInstance<PersonalizationStories>().single()
        private val field = views.filterIsInstance<PersonalizationInstantSearchField>().single()

        init {
            activity.setContentView(home.view)
            group.attachHost(PersonalizationBannerGroupView.Host(sdk, engine, feed, { "app.test" }, { null }, { null }))
            engine.start()
            layout()
        }

        fun layout() {
            shadowOf(Looper.getMainLooper()).idle()
            home.view.measure(exactly(390), exactly(844))
            home.view.layout(0, 0, 390, 844)
            home.view.viewTreeObserver.dispatchOnGlobalLayout()
        }

        /** The feed again, past its ttl. */
        fun reload() {
            now += 301_000
            engine.start()
            layout()
        }

        private fun exactly(size: Int) = View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY)

        fun search() {
            field.view.input.editText.requestFocus()
            layout()
        }

        fun cancel() {
            assertTrue(home.onBack())
            layout()
        }

        /** The bottom of the search row, whose only visible part besides the button is the field. */
        val rowBottom get() = (field.parent as View).bottom
        val sectionsTop get() = (group.parent as View).top
        val groupTop get() = sectionsTop + group.top
        val groupBottom get() = sectionsTop + group.bottom
        val storiesTop get() = sectionsTop + stories.top
    }

    @Test
    fun `a banner is a card of the page's width, 12 under the search row and 24 over the stories`() {
        val home = Home(listOf(banner(1)))
        assertEquals("mntest", home.group.code)
        assertEquals(listOf(1), home.group.bannerIds)
        assertEquals(16, home.group.left)
        assertEquals(390 - 16, home.group.right)
        assertTrue(home.group.height > 0)
        assertEquals(12, home.groupTop - home.rowBottom)
        assertEquals(24, home.storiesTop - home.groupBottom)
        assertEquals(listOf("show 1"), home.feed.events)
    }

    @Test
    fun `a carousel has the same gaps, its dots inside the group`() {
        val home = Home(listOf(banner(1, rotation = "carousel"), banner(2, rotation = "carousel")))
        assertEquals(listOf(1, 2), home.group.bannerIds)
        assertEquals(12, home.groupTop - home.rowBottom)
        assertEquals(24, home.storiesTop - home.groupBottom)
        assertEquals(listOf("show 1"), home.feed.events)
    }

    @Test
    fun `without banners of the group the stories stay 12 under the search row`() {
        listOf(emptyList(), listOf(banner(1, code = "other"))).forEach { feed ->
            val home = Home(feed)
            assertTrue(home.group.isEmpty)
            assertEquals(12, home.storiesTop - home.rowBottom)
            assertTrue(home.feed.events.isEmpty())
        }
    }

    @Test
    fun `the search mode hides the group, a banner that comes meanwhile is shown only after it`() {
        val home = Home(emptyList())
        home.search()
        assertFalse(home.group.isShown)
        home.feed.banners = listOf(banner(1))
        home.reload()
        assertEquals(listOf(1), home.group.bannerIds)
        assertTrue("hidden — no show", home.feed.events.isEmpty())
        home.cancel()
        assertTrue(home.group.isShown)
        assertEquals(listOf("show 1"), home.feed.events)
        assertEquals(12, home.groupTop - home.rowBottom)
        assertEquals(24, home.storiesTop - home.groupBottom)
    }
}
