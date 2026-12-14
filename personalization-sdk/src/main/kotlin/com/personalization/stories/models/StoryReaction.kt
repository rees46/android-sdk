package com.personalization.stories.models

/** The visitor's reaction to a stories campaign (API v3); [value] — as the feed and the events name it. */
enum class StoryReaction(val value: String) {
    LIKE("like"),
    DISLIKE("dislike");

    companion object {
        /** The reaction named [value]; anything else — `null`. */
        @JvmStatic
        fun of(value: String?): StoryReaction? = entries.firstOrNull { it.value == value }
    }
}
