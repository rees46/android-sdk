package com.personalization.stories.models.elements

import com.personalization.ui.widgets.StoriesAppearance
import com.personalization.ui.widgets.StoryAnimation
import java.util.Objects
import org.json.JSONObject

class ButtonElement(json: JSONObject) : LinkElement {
    val title: String = json.optString("title", "")
    val background: String = json.optString("background", DEFAULT_BACKGROUND)
    val color: String = json.optString("color", DEFAULT_COLOR)
    val textBold: Boolean = json.optBoolean("text_bold", false)
    override val link: String = getLink(json)

    /**
     * API v3 (DEV-4968): действие кнопки — `link` (по умолчанию) или `game`; `game` без [gameCode]
     * работает как ссылка. Not part of equals.
     */
    val action: String = if (json.optString("action") == ACTION_GAME && json.optString("game_code").isNotBlank()) ACTION_GAME else ACTION_LINK

    /** Код игры кнопки `action: game`; ссылки кнопки — запасные. Not part of equals. */
    val gameCode: String? = json.optString("game_code").trim().takeIf { it.isNotEmpty() && action == ACTION_GAME }

    /** Кнопка открывает игру. */
    val isGame: Boolean get() = action == ACTION_GAME

    /** API v3 (DEV-4948): анимация появления; `null` — кнопка видна сразу. Not part of equals. */
    internal val animation: StoryAnimation? = StoryAnimation.of(json)

    /** API v3 (DEV-4948): скругление, dp, 0–28; `null` — как у кнопки кита. Not part of equals. */
    internal val borderRadius: Int? = (json.opt("border_radius") as? Number)
        ?.let { StoriesAppearance.clamp(it, 0, StoriesAppearance.BUTTON_BORDER_RADIUS_MAX.toLong())?.toInt() }

    /** API v3 (DEV-4948): толщина рамки, dp, 1–4; 0 — рамки нет (нет ключа или цвета). Not part of equals. */
    internal val borderWidth: Int =
        if (StoriesAppearance.hex(json.opt("border_color")) == null) 0
        else StoriesAppearance.clamp(json.opt("border_width"), 0, StoriesAppearance.BUTTON_BORDER_WIDTH_MAX.toLong())?.toInt() ?: 0

    /** Цвет рамки, есть при [borderWidth] больше 0. */
    internal val borderColor: Int? = StoriesAppearance.hex(json.opt("border_color")).takeIf { borderWidth > 0 }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ButtonElement) return false
        return textBold == other.textBold
            && title == other.title
            && background == other.background
            && color == other.color
            && link == other.link
    }

    override fun hashCode(): Int {
        return Objects.hash(title, background, color, textBold, link)
    }

    override fun toString(): String {
        return "ButtonElement{title='$title', background='$background', color='$color', textBold=$textBold, link='$link'}"
    }

    companion object {
        private const val DEFAULT_BACKGROUND = "#FFFFFF"
        private const val DEFAULT_COLOR = "#000000"
        const val ACTION_LINK = "link"
        const val ACTION_GAME = "game"
    }
}
