package com.personalization

import android.os.Handler
import android.os.Looper
import com.personalization.logs.LogCodes
import com.personalization.logs.SdkLogs
import java.util.concurrent.CopyOnWriteArrayList

/** Where an [SdkEvent] comes from; [value] — the name of the source in the event, as in the web SDK. */
enum class SdkEventSource(val value: String) {
    STORIES("stories"),
    POPUP("popup"),

    /** Games (DEV-4968): `game_open`, `game_start`, `game_finish`, `game_close`; `campaign_id` is the code of the game. */
    GAME("game");

    companion object {
        /** The source named [value] (`stories`, `popup`, `game`); `null` — no such source. */
        @JvmStatic
        fun of(value: String): SdkEventSource? = entries.firstOrNull { it.value == value }
    }
}

/**
 * An event of stories or popups for an external analytics (for example AppMetrica): the same format, types
 * and units as the web SDK and the other mobile SDKs.
 *
 * Stories: `campaign_open`, `slide_view`, `slide_time` (`duration` ms, `progress` 0–100), `campaign_complete`,
 * `close`, `click` (`url`, `product_id`), `like`, `dislike`, `unlike`, `favorite`, `unfavorite`, `share`,
 * `shared_open`, `widget_answer`, `link_open` (`url`; a tap on a link campaign, slide `{campaign_id}_0`).
 *
 * `widget_answer` has one of two sets of `params`, by where the answer was given:
 * - a poll of a slide (`mini_poll`, `nps`, `csat`, `ces`): `widget_type`, `widget_code`, and `option_ids` / `text`
 *   of a mini poll or `rate` / `comment` of a review;
 * - an interactive widget of a stories v3 slide (`vote`): `widget_type`, `widget_id`, `option_ids`, `value`, `text`
 *   and `score` of the server's answer.
 * Popups: `show`, `click`, `close`, `submit`, `subscribe` (`channel`), `prize`.
 *
 * `text` and `comment` of `widget_answer` are what the visitor typed: they may hold personal data.
 *
 * @property blockId the code of the stories block; `null` for popups.
 * @property campaignId the id of the stories campaign or the popup: a number ([Int] or [Long]), a string if
 *   it is not one.
 * @property slideId the slide of the campaign, a number or a string (`39_0` of a product campaign); `null`
 *   for popups.
 * @property params the parameters of the event without empty values (null, empty string); the map and its lists
 *   are read-only.
 */
data class SdkEvent(
    val source: SdkEventSource,
    val type: String,
    val blockId: String?,
    val campaignId: Any?,
    val slideId: Any?,
    val params: Map<String, Any>,
) {
    /**
     * The event as the web SDK passes it — `source`, `type`, `block_id`, `campaign_id`, `slide_id`, `params` —
     * for the bridges and for analytics that take a map.
     */
    fun toMap(): Map<String, Any?> = mapOf(
        "source" to source.value,
        "type" to type,
        "block_id" to blockId,
        "campaign_id" to campaignId,
        "slide_id" to slideId,
        "params" to params,
    )
}

/**
 * Hears the events of stories and popups ([SdkEvent]), to forward them to an external analytics. Subscribe
 * with [Rees46.addEventListener]. Called on the main thread; an exception it throws is logged and costs the SDK
 * nothing.
 */
fun interface SdkEventListener {
    fun onEvent(event: SdkEvent)
}

/**
 * The listeners of [SdkEvent]s of the process: every shop, before any initialization and without consent —
 * the events of a viewer or a popup already on screen come too.
 */
internal object SdkEvents {

    private class Subscription(val source: SdkEventSource?, val listener: SdkEventListener)

    private val subscriptions = CopyOnWriteArrayList<Subscription>()

    /** Where the listeners are called: the main thread. Replaced in tests. */
    @Volatile
    internal var post: (Runnable) -> Unit = { task ->
        if (Looper.myLooper() == Looper.getMainLooper()) task.run() else Handler(Looper.getMainLooper()).post(task)
    }

    /**
     * [listener] hears [source] (`null` — every source); the same listener on the same source is added once. The
     * handle takes away this subscription only: what the listener was added for besides stays.
     */
    fun add(source: SdkEventSource?, listener: SdkEventListener): Cancellable {
        val subscription = synchronized(subscriptions) {
            subscriptions.firstOrNull { it.source == source && it.listener === listener }
                ?: Subscription(source, listener).also { subscriptions += it }
        }
        return Cancellable { subscriptions.remove(subscription) }
    }

    /**
     * [listener] stops hearing [source]: its subscription to that source goes, a subscription to every source stays;
     * `null` — every subscription of the listener.
     */
    fun remove(listener: SdkEventListener, source: SdkEventSource? = null) {
        subscriptions.removeAll { it.listener === listener && (source == null || it.source == source) }
    }

    val hasListeners: Boolean get() = subscriptions.isNotEmpty()

    /**
     * Passes an event to the listeners of its source: empty `params` (null, empty string) are dropped,
     * lists (even empty, as the web SDK) are copied. A listener that hears the source and every source is called once.
     */
    fun emit(
        source: SdkEventSource,
        type: String,
        blockId: String? = null,
        campaignId: Any? = null,
        slideId: Any? = null,
        params: Map<String, Any?> = emptyMap(),
    ) {
        val listeners = subscriptions.filter { it.source == null || it.source == source }.map { it.listener }.distinct()
        if (listeners.isEmpty()) return
        val event = SdkEvent(source, type, blockId?.takeIf { it.isNotEmpty() }, id(campaignId), id(slideId), params(params))
        post(Runnable {
            listeners.forEach { listener ->
                try {
                    listener.onEvent(event)
                } catch (throwable: Throwable) {
                    SdkLogs.log(LogLevel.ERROR, LogCodes.CALLBACK_FAILED, "SdkEventListener threw on ${source.value} ${event.type}", null, throwable = throwable)
                }
            }
        })
    }

    /** An id as the feed has it: a number, or the string when it is not one; empty — `null`. */
    internal fun id(value: Any?): Any? = when (value) {
        null -> null
        is String -> value.takeIf { it.isNotEmpty() }?.let { it.toIntOrNull() ?: it.toLongOrNull() ?: it }
        else -> value
    }

    private fun params(params: Map<String, Any?>): Map<String, Any> {
        val result = LinkedHashMap<String, Any>()
        params.forEach { (key, value) ->
            when (value) {
                null -> Unit
                is String -> if (value.isNotEmpty()) result[key] = value
                is Collection<*> -> result[key] = java.util.Collections.unmodifiableList(value.toList())
                else -> result[key] = value
            }
        }
        return java.util.Collections.unmodifiableMap(result)
    }

    /** Tests: no listeners. */
    internal fun clear() = subscriptions.clear()
}
