package com.personalization.stories.models

import com.personalization.stories.models.elements.ButtonElement
import com.personalization.stories.models.elements.Element
import com.personalization.stories.models.elements.HeaderElement
import com.personalization.stories.models.elements.ProductElement
import com.personalization.stories.models.elements.ProductsElement
import com.personalization.stories.models.elements.TextBlockElement
import com.personalization.ui.widgets.StoryPoll
import java.io.Serializable
import java.util.Objects
import org.json.JSONObject

class Slide(json: JSONObject) : Serializable {
    val id: String = json.optString("id", "")
    val background: String = json.optString("background", "")
    val backgroundColor: String = json.optString("background_color", DEFAULT_BACKGROUND_COLOR)
    val preview: String = json.optString("preview", "")
    val type: String = json.optString("type", "")
    var duration: Long = json.optLong("duration", DEFAULT_DURATION_SECONDS.toLong()) * 1000L

    /**
     * The admin duration in seconds as sent, 0 when absent. [duration] already folds a default in,
     * so Stories V2 reads this one to apply its own default.
     */
    internal val adminDurationSeconds: Long = json.optLong("duration", 0L)

    /**
     * Stories V2, API v3 only: `background_color` as the feed sent it, `null` when it sent none — the slide is
     * painted with it, as the web SDK does. Not part of equals: V1 reads [backgroundColor].
     */
    internal val ownBackgroundColor: String? =
        if (json.has("background_color") && !json.isNull("background_color")) json.optString("background_color") else null

    /** Stories V2, API v3 only: the slide's own "Share" link. Not part of equals: V1 ignores it. */
    internal val shareUrl: String = if (json.isNull("share_url")) "" else json.optString("share_url", "")

    /**
     * Stories V2, API v3 only: polls of the slide (`poll` elements). Kept apart from [getElements],
     * so V1 never sees them; not part of equals. Serialized with the slide; no polls — an empty list.
     */
    internal val polls: List<StoryPoll> = StoryPoll.parseAll(json.optJSONArray("elements"))
    /**
     * API v3 (DEV-4948): цвет слоя затемнения `overlay` с прозрачностью `opacity / 100` — над фоном, под элементами;
     * `null` — слоя нет. Not part of equals.
     */
    internal val overlayColor: Int? = com.personalization.ui.widgets.StoriesAppearance.overlayColor(json.opt("overlay"))
    private val elements: MutableList<Element> = ArrayList()
    var isPrepared: Boolean = false

    init {
        val elementsJsonArray = json.optJSONArray("elements")
        if (elementsJsonArray != null) {
            for (i in 0 until elementsJsonArray.length()) {
                val element = createElement(elementsJsonArray.optJSONObject(i))
                if (element != null) {
                    elements.add(element)
                }
            }
        }
    }

    fun getElements(): List<Element> {
        return elements
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is Slide) return false
        return duration == other.duration
            && isPrepared == other.isPrepared
            && id == other.id
            && background == other.background
            && backgroundColor == other.backgroundColor
            && preview == other.preview
            && type == other.type
            && elements == other.elements
    }

    override fun hashCode(): Int {
        return Objects.hash(
            id,
            background,
            backgroundColor,
            preview,
            type,
            elements,
            duration,
            isPrepared
        )
    }

    override fun toString(): String {
        return "Slide{id='$id', background='$background', backgroundColor='$backgroundColor', preview='$preview', type='$type', elements=$elements, duration=$duration, prepared=$isPrepared}"
    }

    companion object {
        private const val DEFAULT_DURATION_SECONDS = 5
        private const val DEFAULT_BACKGROUND_COLOR = "#000000"

        private fun createElement(json: JSONObject): Element? {
            val type = json.optString("type", "")

            return when (type) {
                "text_block" -> TextBlockElement(json)
                "header" -> HeaderElement(json)
                "products" -> ProductsElement(json)
                "product" -> ProductElement(json)
                "button" -> ButtonElement(json)
                else -> null
            }
        }
    }
}
