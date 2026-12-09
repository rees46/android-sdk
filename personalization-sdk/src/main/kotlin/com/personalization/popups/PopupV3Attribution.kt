package com.personalization.popups

import com.personalization.SDK

/**
 * Атрибуция заказов попапу (DEV-4970, как `markPopupUrl` веб-SDK): после тапа по ссылке попапа
 * источник `popup` + id попапа запоминается на 48 ч тем же хранилищем, что `tracking.setSource`,
 * — он уходит со следующими `view` / `cart` без своего источника. Ссылка, которую получает
 * приложение или система, размечается `recommended_by=popup&recommended_code=<id>`.
 *
 * `popup` — внутренняя строка, а не значение `TrackingSourceType`: новое значение публичного enum
 * сломало бы хостов с исчерпывающим `when` (так же сделано в iOS SDK).
 */
internal object PopupV3Attribution {

    const val SOURCE = "popup"
    const val RECOMMENDED_BY = "recommended_by"
    const val RECOMMENDED_CODE = "recommended_code"

    private val SCHEME = Regex("^([a-zA-Z][a-zA-Z0-9+.-]*):")

    /** Схемы не на страницу приложения или магазина: метки им ни к чему. */
    private val UNMARKED = setOf("mailto", "tel", "sms", "smsto", "mms", "geo", "facetime")

    /**
     * [url] с метками попапа [popupId]: только адрес со схемой (сайт или диплинк приложения), без
     * `{{…}}` и без своего `recommended_by`. Запрос дописывается, фрагмент остаётся в конце.
     */
    fun mark(url: String, popupId: Int): String {
        val scheme = SCHEME.find(url)?.groupValues?.get(1)?.lowercase() ?: return url
        if (scheme in UNMARKED || url.contains("{{")) return url
        val hashAt = url.indexOf('#')
        val base = if (hashAt >= 0) url.substring(0, hashAt) else url
        val fragment = if (hashAt >= 0) url.substring(hashAt) else ""
        val queryAt = base.indexOf('?')
        if (queryAt >= 0) {
            val names = base.substring(queryAt + 1).split('&').map { it.substringBefore('=') }
            if (RECOMMENDED_BY in names) return url
        }
        val separator = when {
            queryAt < 0 -> "?"
            base.endsWith("?") || base.endsWith("&") -> ""
            else -> "&"
        }
        return "$base$separator$RECOMMENDED_BY=$SOURCE&$RECOMMENDED_CODE=$popupId$fragment"
    }

    /** Источник `popup` + [popupId] на 48 ч для следующих `view` / `cart`. */
    fun remember(sdk: SDK, popupId: Int) {
        runCatching { sdk.storiesManager.setTrackingSourceUseCase(SOURCE, popupId.toString()) }
    }
}
