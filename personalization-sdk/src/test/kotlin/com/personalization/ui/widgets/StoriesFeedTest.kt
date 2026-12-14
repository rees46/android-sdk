package com.personalization.ui.widgets

import com.personalization.stories.models.StoryReaction
import com.personalization.ui.widgets.StoriesFeedSettings.CloseSwipe
import com.personalization.ui.widgets.StoriesFeedSettings.SlowNetworkVideo
import com.personalization.ui.widgets.StoriesFeedSettings.ViewedOrder
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The v3 feed (DEV-4921): `reaction` and `favorite` of a campaign, `settings` of the block, `saved_count`. */
@RunWith(RobolectricTestRunner::class)
class StoriesFeedTest {

    private fun feed(payload: String) = StoriesApiV3.parseFeed("""{"status":"success","payload":$payload}""")

    @Test
    fun `reaction and favorite of a campaign come from the feed, absent or unknown is none`() {
        val stories = feed(
            """{"id":1,"stories":[
            {"id":1,"reaction":"like","favorite":true,"slides":[{"id":10,"type":"image","background":"a"}]},
            {"id":2,"reaction":"dislike","favorite":false,"slides":[{"id":20,"type":"image","background":"a"}]},
            {"id":3,"reaction":null,"slides":[{"id":30,"type":"image","background":"a"}]},
            {"id":4,"reaction":"love","slides":[{"id":40,"type":"image","background":"a"}]}]}"""
        ).stories
        assertEquals(listOf(StoryReaction.LIKE, StoryReaction.DISLIKE, null, null), stories.map { it.reaction })
        assertEquals(listOf(true, false, false, false), stories.map { it.isFavorite })
    }

    @Test
    fun `the settings of the block are read, the saved count too`() {
        val feed = feed(
            """{"id":1,"saved_count":3,"settings":{"like_button":"visible","dislike_button":"hidden","save_button":"visible",
            "action_color":"#ff0000","action_active_color":"rgba(0,0,0,.5)","close_swipe":"down","slow_network_video":"video",
            "viewed_order":"end","css_url":"https://cdn.test/a.css"},"stories":[]}"""
        )
        assertEquals(
            StoriesFeedSettings(
                likeButton = true, dislikeButton = false, saveButton = true, actionColor = "#ff0000",
                actionActiveColor = "rgba(0,0,0,.5)", closeSwipe = CloseSwipe.DOWN,
                slowNetworkVideo = SlowNetworkVideo.VIDEO, viewedOrder = ViewedOrder.END
            ),
            feed.settings
        )
        assertEquals(3, feed.savedCount)
    }

    @Test
    fun `without settings, with nulls or unknown values the defaults keep the old behaviour`() {
        assertEquals(StoriesFeedSettings.DEFAULT, feed("""{"id":1,"stories":[]}""").settings)
        assertEquals(0, feed("""{"id":1,"stories":[]}""").savedCount)
        val odd = feed(
            """{"id":1,"saved_count":-2,"settings":{"like_button":"yes","save_button":null,"action_color":"","close_swipe":"left",
            "slow_network_video":1,"viewed_order":"start"},"stories":[]}"""
        )
        assertEquals(StoriesFeedSettings.DEFAULT, odd.settings)
        assertEquals(0, odd.savedCount)
        val defaults = StoriesFeedSettings.DEFAULT
        assertFalse(defaults.likeButton || defaults.dislikeButton || defaults.saveButton)
        assertNull(defaults.actionColor)
        assertEquals(CloseSwipe.ANY, defaults.closeSwipe)
        assertEquals(SlowNetworkVideo.POSTER, defaults.slowNetworkVideo)
        assertEquals(ViewedOrder.KEEP, defaults.viewedOrder)
    }

    @Test
    fun `the view_time body carries duration and progress, other events only their fields`() {
        val identity = StoriesApiV3.Identity("shop1", "did1", "sid1", "A")
        val body = StoriesApiV3.eventBody(identity, "view_time", 40, "37", mapOf("duration" to 1500L, "progress" to 42))
        assertEquals(1500L, body.getLong("duration"))
        assertEquals(42, body.getInt("progress"))
        assertEquals("37", body.getString("slide_id"))
        val like = StoriesApiV3.eventBody(identity, "like", 40, "37")
        assertFalse(like.has("duration") || like.has("progress"))
        assertTrue(JSONObject(like.toString()).getString("event") == "like")
    }
}
