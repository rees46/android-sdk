package com.personalization.stories.models

import java.util.Objects
import org.json.JSONObject

class Story(json: JSONObject) {
    val id: Int = json.optInt("id", 0)
    val avatar: String = json.optString("avatar", "")
    val name: String = json.optString("name", "")
    var isViewed: Boolean = json.optBoolean("viewed", false)
    /** Pinned in the feed by the block rules (`pinned`, the "Pinned" star of the cover); not the "Save" button. */
    val isPinned: Boolean = json.optBoolean("pinned", false)
    var startPosition: Int = json.optInt("start_position", 0)

    /**
     * Stories V2, API v3 only: sharing is off when the campaign says `shareable: false`, and the
     * campaign link (product campaigns have no slide links). Not part of equals: V1 ignores them.
     */
    internal val isShareable: Boolean = json.optBoolean("shareable", true)

    /**
     * API v3: the visitor's reaction to the campaign — `reaction` of the feed, `null` when there is none.
     * [com.personalization.ui.widgets.PersonalizationStories.setReaction] changes it. Not part of equals.
     */
    var reaction: StoryReaction? = StoryReaction.of(json.optString("reaction", ""))
        internal set

    /**
     * API v3: the visitor saved the campaign (`favorite` of the feed) — the "Save" button of the player and the
     * "Saved" folder of the feed. Not the same as [isPinned]. Not part of equals.
     */
    var isFavorite: Boolean = json.optBoolean("favorite", false)
        internal set
    internal val shareUrl: String = if (json.isNull("share_url")) "" else json.optString("share_url", "")
    private val slides: MutableList<Slide> = ArrayList()

    init {
        val slidesJsonArray = json.optJSONArray("slides")
        if (slidesJsonArray != null) {
            for (i in 0 until slidesJsonArray.length()) {
                slides.add(Slide(slidesJsonArray.optJSONObject(i)))
            }
        }
    }

    fun getSlide(position: Int): Slide {
        return slides[position]
    }

    val slidesCount: Int
        get() = slides.size

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is Story) return false
        return id == other.id
            && isViewed == other.isViewed
            && isPinned == other.isPinned
            && startPosition == other.startPosition
            && avatar == other.avatar
            && name == other.name
            && slides == other.slides
    }

    override fun hashCode(): Int {
        return Objects.hash(id, avatar, name, isViewed, isPinned, startPosition, slides)
    }

    override fun toString(): String {
        return "Story{id='$id', avatar='$avatar', name='$name', viewed=$isViewed, pinned=$isPinned, startPosition=$startPosition, slides=$slides}"
    }
}
