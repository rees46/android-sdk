package com.personalization.ui.widgets

import com.personalization.stories.models.Story
import com.personalization.stories.models.StoryReaction
import org.json.JSONObject

/**
 * Лента сторис: кампании и, на API v3, `settings` темы блока и `saved_count`. Старая лента настроек не
 * несёт — у неё [StoriesFeedSettings.DEFAULT].
 */
internal class StoriesFeed(
    val stories: List<Story>,
    val settings: StoriesFeedSettings = StoriesFeedSettings.DEFAULT,
    /** Сколько сохранённых кампаний блока показываются сейчас (папка «Сохранённые»); 0 — папки нет. */
    val savedCount: Int = 0
)

/**
 * Настройки темы блока из `settings` ленты API v3, которые читают мобильные SDK (контракты dashboard:
 * `reactions.md`, `player_behavior.md`). Нет ключа или значение незнакомо — умолчание, прежнее поведение.
 */
internal data class StoriesFeedSettings(
    /** `like_button: visible` — кнопка «Нравится»; по умолчанию скрыта. */
    val likeButton: Boolean = false,
    /** `dislike_button: visible` — кнопка «Не нравится». */
    val dislikeButton: Boolean = false,
    /** `save_button: visible` — кнопка «Сохранить» и папка «Сохранённые». */
    val saveButton: Boolean = false,
    /** `action_color` — цвет кнопок, как пришёл. */
    val actionColor: String? = null,
    /** `action_active_color` — цвет нажатой кнопки. */
    val actionActiveColor: String? = null,
    /** `close_swipe` — каким вертикальным свайпом закрывается плеер. */
    val closeSwipe: CloseSwipe = CloseSwipe.ANY,
    /** `slow_network_video` — видео-слайд на медленной сети показывается постером или видео. */
    val slowNetworkVideo: SlowNetworkVideo = SlowNetworkVideo.POSTER,
    /** `viewed_order` — просмотренные кампании остаются на месте или уходят в конец ленты. */
    val viewedOrder: ViewedOrder = ViewedOrder.KEEP
) {
    enum class CloseSwipe(val value: String) { ANY("any"), DOWN("down"), UP("up") }

    enum class SlowNetworkVideo(val value: String) { POSTER("poster"), VIDEO("video") }

    enum class ViewedOrder(val value: String) { KEEP("keep"), END("end") }

    /** Кнопки плеера, включённые в теме, в порядке показа (сверху вниз), как `enabledActions` веб-SDK. */
    val actions: List<StoryAction>
        get() = listOfNotNull(
            StoryAction.LIKE.takeIf { likeButton },
            StoryAction.DISLIKE.takeIf { dislikeButton },
            StoryAction.SAVE.takeIf { saveButton }
        )

    /** Папка «Сохранённые» в конце ленты: кнопка «Сохранить» включена и сохранённые есть ([savedCount]). */
    fun savedFolderShown(savedCount: Int): Boolean = saveButton && savedCount > 0

    companion object {
        val DEFAULT = StoriesFeedSettings()

        /** `settings` ленты; не объект — умолчания. */
        fun parse(json: JSONObject?): StoriesFeedSettings {
            if (json == null) return DEFAULT
            fun visible(key: String) = json.optString(key).trim() == "visible"
            fun text(key: String) = json.optString(key).trim().takeIf { it.isNotEmpty() }
            fun <T : Enum<T>> choice(key: String, values: Array<T>, value: (T) -> String, default: T): T {
                val raw = json.optString(key).trim()
                return values.firstOrNull { value(it) == raw } ?: default
            }
            return StoriesFeedSettings(
                likeButton = visible("like_button"),
                dislikeButton = visible("dislike_button"),
                saveButton = visible("save_button"),
                actionColor = text("action_color"),
                actionActiveColor = text("action_active_color"),
                closeSwipe = choice("close_swipe", CloseSwipe.values(), CloseSwipe::value, CloseSwipe.ANY),
                slowNetworkVideo = choice("slow_network_video", SlowNetworkVideo.values(), SlowNetworkVideo::value, SlowNetworkVideo.POSTER),
                viewedOrder = choice("viewed_order", ViewedOrder.values(), ViewedOrder::value, ViewedOrder.KEEP)
            )
        }
    }
}

/**
 * Кнопка плеера (DEV-4937): «Нравится», «Не нравится», «Сохранить». Состояние — из кампании ленты:
 * [StoryReaction] у первых двух, `favorite` у «Сохранить».
 */
internal enum class StoryAction(val reaction: StoryReaction?) {
    LIKE(StoryReaction.LIKE),
    DISLIKE(StoryReaction.DISLIKE),
    SAVE(null)
}
