package com.personalization.ui.widgets

import com.personalization.SDK
import com.personalization.stories.models.Story
import com.personalization.stories.models.StoryReaction

/**
 * Отправка событий сторис — общая у просмотра и ленты: слушателям событий SDK на любом API, серверу — на API v3
 * (`events`) или старый `track/stories`. События, которые знает только API v3 ([V3_ONLY]), на старый API не
 * уходят, как `trackV3` веб-SDK.
 */
internal object StoriesActions {

    /** События только API v3 (DEV-4921). */
    val V3_ONLY = setOf("preview_click", "complete", "close", "view_time", "like", "dislike", "unlike", "favorite", "unfavorite")

    /**
     * Событие [event] кампании [storyId], слайд [slideId], блок [code]. [params] — только слушателям, [fields] —
     * и слушателям, и серверу (`duration`, `progress` у `view_time`). Старый `track/stories`: id не целые
     * положительные не трекаются (A6). API v3 принимает и виртуальные слайды товарных кампаний (`39_0`).
     * [emit] `false` — слушателям не отдавать: вызывающий отдаёт им своё событие.
     */
    fun track(
        sdk: SDK?,
        domain: String?,
        code: String?,
        event: String,
        storyId: Int,
        slideId: String,
        params: Map<String, Any?> = emptyMap(),
        fields: Map<String, Any> = emptyMap(),
        emit: Boolean = true
    ) {
        if (emit) StoriesSdkEvents.emit(code, event, storyId, slideId, params + fields)
        val blockCode = code ?: return
        sdk ?: return
        if (domain != null) {
            if (storyId > 0 && slideId.isNotEmpty()) StoriesApiV3.track(sdk, domain, blockCode, event, storyId, slideId, fields)
            return
        }
        if (event in V3_ONLY || !StoriesMapping.isTrackable(storyId, slideId)) return
        runCatching { sdk.storiesManager.trackStory(event, blockCode, storyId, slideId) }
    }

    /** Реакция на кампанию [story] со слайда [slideId]: `like`, `dislike`, `null` — `unlike`. */
    fun react(sdk: SDK?, domain: String?, code: String?, story: Story, reaction: StoryReaction?, slideId: String = startSlideId(story)) {
        story.reaction = reaction
        track(sdk, domain, code, reaction?.value ?: "unlike", story.id, slideId)
    }

    /** Избранное кампании [story] со слайда [slideId]: `favorite` или `unfavorite`. */
    fun favorite(sdk: SDK?, domain: String?, code: String?, story: Story, favorite: Boolean, slideId: String = startSlideId(story)) {
        story.isFavorite = favorite
        track(sdk, domain, code, if (favorite) "favorite" else "unfavorite", story.id, slideId)
    }

    /** Кнопка [action] нажата у кампании [story]: стоит эта реакция или кампания сохранена. */
    fun isActive(action: StoryAction, story: Story): Boolean =
        if (action == StoryAction.SAVE) story.isFavorite else story.reaction == action.reaction

    /**
     * Реакция после нажатия [action] (лайк или дизлайк) при реакции [current]: повторное нажатие снимает её
     * (`null` — `unlike`), нажатие другой — переключает, как `nextReaction` веб-SDK.
     */
    fun nextReaction(current: StoryReaction?, action: StoryAction): StoryReaction? =
        if (current == action.reaction) null else action.reaction

    /**
     * Тап на превью кампании-ссылки (DEV-4942): `preview_click`, `view` и `click` с виртуальным слайдом
     * `"{story_id}_0"` — серверу; слушателям — одно событие `link_open` с `url`, как в веб-SDK. По `view` лента
     * отметит кампанию просмотренной, локально она отмечается сразу.
     */
    fun followLink(sdk: SDK?, domain: String?, code: String?, story: Story) {
        val slideId = linkSlideId(story)
        story.isViewed = true
        StoriesSdkEvents.emit(code, "link_open", story.id, slideId, mapOf("url" to story.link))
        for (event in LINK_EVENTS) track(sdk, domain, code, event, story.id, slideId, emit = false)
    }

    /** Виртуальный слайд кампании-ссылки в событиях. */
    fun linkSlideId(story: Story): String = "${story.id}_0"

    private val LINK_EVENTS = listOf("preview_click", "view", "click")

    /** Слайд, с которого кампания откроется (`start_position`); без слайдов — пусто. */
    private fun startSlideId(story: Story): String =
        if (story.slidesCount == 0) "" else story.getSlide(story.startPosition.coerceIn(0, story.slidesCount - 1)).id
}
