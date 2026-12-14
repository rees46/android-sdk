package com.personalization.games

import com.personalization.SdkEventSource
import com.personalization.SdkEvents
import java.net.URLEncoder
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/** Откуда открыта игра: кнопка сторис, кнопка попапа или код приложения. */
enum class PersonalizationGameSource(val value: String) {
    STORY("story"),
    POPUP("popup"),
    SDK("sdk")
}

/**
 * Адрес страницы игры (DEV-4968, как `gamePageUrl` веб-SDK): `https://{cdn}/games/index.html#shop_id&did&sid
 * &code&api&source[&source_id]&platform=android&lang[&testmode=1]`. Параметры — в хэше: в логи CDN они
 * не попадают и кеш страницы не ломают.
 */
internal object GamePage {

    const val PATH = "/games/index.html"
    const val PLATFORM = "android"

    private val SCHEME = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://")

    class Params(
        val shopId: String,
        val did: String,
        val sid: String,
        val code: String,
        /** Хост ЛК без схемы: `app.rees46.ru`. */
        val apiHost: String,
        val source: PersonalizationGameSource,
        val sourceId: String?,
        val lang: String,
        val testMode: Boolean
    )

    fun url(cdnHost: String, params: Params): String {
        val query = linkedMapOf(
            "shop_id" to params.shopId,
            "did" to params.did,
            "sid" to params.sid,
            "code" to params.code,
            "api" to "https://" + params.apiHost,
            "source" to params.source.value
        )
        params.sourceId?.takeIf { it.isNotEmpty() }?.let { query["source_id"] = it }
        query["platform"] = PLATFORM
        query["lang"] = params.lang
        if (params.testMode) query["testmode"] = "1"
        return "https://$cdnHost$PATH#" + query.entries.joinToString("&") { (key, value) -> key + "=" + encode(value) }
    }

    /**
     * Строгое кодирование значения: `URLSearchParams` страницы прочтёт `+` как пробел, поэтому пробел —
     * `%20`, а `+`, `&`, `/`, `=` — `%XX`.
     */
    fun encode(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    /** Хост без схемы, пути и порта; пустой — `null`. */
    fun host(raw: String?): String? {
        val text = raw?.trim()?.replace(SCHEME, "")?.substringBefore('/')?.substringBefore('?')?.substringBefore('#')
        return text?.substringBefore(':')?.lowercase()?.takeIf { it.isNotEmpty() }
    }

    /**
     * Origin страницы игры [pageUrl] — `https://{host}`, единственный, откуда мост принимает сообщения; не https-адрес
     * или без хоста — `null`. Адрес страницы ([url]) без порта.
     */
    fun origin(pageUrl: String): String? {
        val page = pageUrl.trim()
        if (!page.startsWith("https://", ignoreCase = true)) return null
        return host(page)?.let { "https://$it" }
    }

    /** CDN кластера по хосту API SDK: `api.rees46.ru` → `cdn.rees46.ru`, иначе `cdn.` + хост. */
    fun cdnHost(apiDomain: String?): String {
        val host = host(apiDomain) ?: return DEFAULT_CDN_HOST
        return if (host.startsWith("api.")) "cdn." + host.removePrefix("api.") else "cdn.$host"
    }

    /** Язык страницы: `ru` или `en`. */
    fun lang(locale: Locale = Locale.getDefault()): String = if (locale.language == "ru") "ru" else "en"

    const val DEFAULT_CDN_HOST = "cdn.rees46.ru"
}

/** Что контейнер умеет для игры: `capabilities` сообщения `init` — объект флагов, как читает страница. */
internal class GameCapabilities(val vibrate: Boolean, val share: Boolean, val openLink: Boolean, val motion: Boolean) {
    fun toJson(): JSONObject = JSONObject()
        .put("vibrate", vibrate)
        .put("share", share)
        .put("open_link", openLink)
        .put("motion", motion)
}

/**
 * Мост протокола игры (DEV-4968, как `container.ts` веб-SDK) без WebView: сообщения
 * `{r46_game: 1, type, payload}` от страницы и ответы ей; события игры — слушателям SDK
 * (`source: game`, `campaign_id` — код игры). `pause` / `resume` не шлются: страница их не ждёт.
 */
internal class GameBridge(
    private val code: String,
    private val source: PersonalizationGameSource,
    private val sourceId: String?,
    private val device: Device
) {
    /** Возможности устройства и ответ странице. Всё — на главном потоке. */
    interface Device {
        val capabilities: GameCapabilities
        val locale: String

        /** JSON сообщения для `window.r46GameHost.receive(…)`. */
        fun send(message: JSONObject)
        fun close()
        fun vibrate(ms: Long)
        fun share(text: String, url: String?)
        fun openLink(url: String)

        /** Акселерометр ~30 Гц, м/с²; `false` — нет датчика. */
        fun startMotion(listener: (x: Float, y: Float, z: Float) -> Unit): Boolean
        fun stopMotion()
    }

    var isReady: Boolean = false
        private set

    private var motion = false
    private var closed = false

    /** Игра открыта: `game_open`. */
    fun opened() = emit("game_open")

    /** Сообщение страницы: объект JSON строкой (или строка с ним); чужое — мимо. */
    fun receive(raw: String?) {
        if (closed) return
        val message = parse(raw) ?: return
        val payload = message.optJSONObject("payload") ?: JSONObject()
        when (message.optString("type")) {
            "ready" -> {
                isReady = true
                device.send(
                    message("init", JSONObject().put("platform", GamePage.PLATFORM).put("capabilities", device.capabilities.toJson()).put("locale", device.locale))
                )
            }
            "started" -> emit("game_start", mapOf("session_id" to value(payload.opt("session_id"))))
            "finished" -> emit(
                "game_finish",
                linkedMapOf(
                    "session_id" to value(payload.opt("session_id")),
                    "won" to value(payload.opt("won")),
                    "outcome" to value(payload.opt("outcome")),
                    "value" to value(payload.opt("value")),
                    "score" to value(payload.opt("score"))
                )
            )
            "close" -> device.close()
            "vibrate" -> {
                val ms = (payload.opt("ms") as? Number)?.toLong()?.coerceIn(0L, VIBRATE_MAX_MS) ?: 0L
                if (ms > 0 && device.capabilities.vibrate) device.vibrate(ms)
            }
            "share" -> {
                if (!device.capabilities.share) return
                val text = payload.opt("text") as? String ?: ""
                val url = safeLink(payload.opt("url"))
                if (text.isNotEmpty() || url != null) device.share(text, url)
            }
            "open_link" -> safeLink(payload.opt("url"))?.let(device::openLink)
            "motion_subscribe" -> {
                if (motion || !device.capabilities.motion) return
                motion = device.startMotion { x, y, z ->
                    if (!closed) device.send(message("motion", JSONObject().put("x", x.toDouble()).put("y", y.toDouble()).put("z", z.toDouble())))
                }
            }
        }
    }

    /** Игра закрыта (любым способом): датчики стоп, `game_close`. Повторно — ничего. */
    fun closed() {
        if (closed) return
        closed = true
        if (motion) device.stopMotion()
        motion = false
        emit("game_close")
    }

    private fun emit(type: String, params: Map<String, Any?> = emptyMap()) {
        SdkEvents.emit(
            SdkEventSource.GAME,
            type,
            campaignId = code,
            params = linkedMapOf<String, Any?>("source" to source.value, "source_id" to sourceId) + params
        )
    }

    companion object {
        const val PROTOCOL = 1
        const val VIBRATE_MAX_MS = 1000L

        fun message(type: String, payload: JSONObject? = null): JSONObject =
            JSONObject().put("r46_game", PROTOCOL).put("type", type).apply { if (payload != null) put("payload", payload) }

        private fun parse(raw: String?): JSONObject? {
            var value: Any? = raw ?: return null
            // JSON-строка с объектом внутри — тоже сообщение.
            repeat(2) {
                if (value is String) value = runCatching { org.json.JSONTokener(value as String).nextValue() }.getOrNull()
            }
            val json = value as? JSONObject ?: return null
            val protocol = json.opt("r46_game")
            if (protocol !is Number || protocol.toInt() != PROTOCOL || protocol.toDouble() != PROTOCOL.toDouble()) return null
            if (json.opt("type") !is String) return null
            return json
        }

        /** Ссылка только http(s). */
        fun safeLink(raw: Any?): String? {
            val text = (raw as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val scheme = text.substringBefore(':', "").lowercase()
            if (scheme != "http" && scheme != "https") return null
            if (!text.substring(scheme.length).startsWith("://") || text.length <= scheme.length + 3) return null
            return text
        }

        /** Значение JSON для слушателя: объект — `Map`, массив — `List`, `null` — нет значения. */
        fun value(raw: Any?): Any? = when (raw) {
            null, JSONObject.NULL -> null
            is JSONObject -> raw.keys().asSequence().associateWith { value(raw.opt(it)) }
            is JSONArray -> (0 until raw.length()).map { value(raw.opt(it)) }
            else -> raw
        }
    }
}
