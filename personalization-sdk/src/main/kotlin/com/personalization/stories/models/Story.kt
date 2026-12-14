package com.personalization.stories.models

import java.util.Objects
import org.json.JSONObject

class Story(json: JSONObject) {
    val id: Int = json.optInt("id", 0)
    val avatar: String = json.optString("avatar", "")

    /**
     * API v3 (DEV-4943): видео-превью кампании в ленте — http(s)-ссылка на mp4 (`avatar_video`), пусто — нет. Играет
     * в превью без звука и по кругу, [avatar] — его постер. Плеер и папка «Сохранённые» показывают [avatar]. Not part
     * of equals.
     */
    val avatarVideo: String = (json.opt("avatar_video") as? String)?.trim()?.takeIf { it.matches(HTTP_URL) }.orEmpty()
    val name: String = json.optString("name", "")
    var isViewed: Boolean = json.optBoolean("viewed", false)
    /** Pinned in the feed by the block rules (`pinned`, the "Pinned" star of the cover); not the "Save" button. */
    val isPinned: Boolean = json.optBoolean("pinned", false)
    var startPosition: Int = json.optInt("start_position", 0)

    /**
     * API v3: the type of the campaign — [TYPE_DEFAULT], `product` or [TYPE_LINK]; the old feed has none, it is
     * [TYPE_DEFAULT]. Not part of equals.
     */
    val type: String = json.optString("type", "").ifEmpty { TYPE_DEFAULT }

    /** API v3: a link campaign — no slides, a tap on its cover follows [link] and opens no player. */
    val isLink: Boolean get() = type == TYPE_LINK

    /**
     * API v3, a link campaign: where a tap on its cover leads — the Android deep link (`link_android`), without it
     * the website link (`link`); empty — no link, and the feed does not show the campaign. Other types — empty.
     */
    val link: String = if (type == TYPE_LINK) json.optString("link_android", "").trim().ifEmpty { json.optString("link", "").trim() } else ""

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
    /**
     * API v3 (DEV-4962): сумма баллов посетителя за ответы на виджеты кампании (`widget_score`); `null` — не отвечал
     * или у вариантов нет баллов. Меняется ответом на виджет в плеере.
     */
    var widgetScore: Int? = (json.opt("widget_score") as? Number)?.toInt()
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

    companion object {
        const val TYPE_DEFAULT = "default"
        const val TYPE_LINK = "link"

        private val HTTP_URL = Regex("^https?://.+", RegexOption.IGNORE_CASE)
    }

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
