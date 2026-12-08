package com.personalization.ui.widgets

import com.personalization.SdkEventSource
import com.personalization.SdkEvents

/**
 * События сторис для слушателей SDK ([com.personalization.SdkEventListener]), как `emitEvent` веб-SDK: на
 * любом API — они про посетителя, а не про сервер. Публичный тип — по внутреннему событию API ([type]).
 */
internal object StoriesSdkEvents {

    /** Публичные типы внутренних событий; остальные называются так же. */
    private val TYPES = mapOf(
        "preview_click" to "campaign_open",
        "view" to "slide_view",
        "view_time" to "slide_time",
        "complete" to "campaign_complete",
    )

    fun type(event: String): String = TYPES[event] ?: event

    /** Событие [event] сторис [storyId], слайд [slideId], блок [code]. */
    fun emit(code: String?, event: String, storyId: Int, slideId: String, params: Map<String, Any?> = emptyMap()) =
        SdkEvents.emit(SdkEventSource.STORIES, type(event), code, storyId, slideId, params)

    /**
     * Транспорт опросов, после принятого сервером ответа отдающий слушателям `widget_answer`, как
     * `withAnswerEvents` веб-SDK: `widget_type` (`mini_poll`, `nps`, `csat`, `ces`), `widget_code`,
     * `option_ids` / `text` / `rate` / `comment`. Кампания и слайд — источник ответа из тела. Ответ с ошибкой
     * не отдаётся: посетитель отправит его снова.
     */
    class Polls(private val transport: StoriesPollsTransport, private val code: String?) : StoriesPollsTransport {

        override fun answerMiniPoll(code: String, body: Map<String, Any>, callback: (StoriesPollsResult) -> Unit) =
            transport.answerMiniPoll(code, body) { result ->
                if (result is StoriesPollsResult.Success) {
                    answered(body, mapOf("widget_type" to "mini_poll", "widget_code" to code, "option_ids" to body["option_ids"], "text" to body["text"]))
                }
                callback(result)
            }

        override fun review(kind: String, body: Map<String, Any>, callback: (StoriesPollsResult) -> Unit) =
            transport.review(kind, body) { result ->
                if (result is StoriesPollsResult.Success) {
                    val widgetCode = (if (kind == "nps") body["category"] else body["campaign"])?.toString().orEmpty()
                    answered(body, mapOf("widget_type" to kind, "widget_code" to widgetCode, "rate" to body["rate"], "comment" to body["comment"]))
                }
                callback(result)
            }

        private fun answered(body: Map<String, Any>, params: Map<String, Any?>) {
            val storyId = body["source_id"]?.toString()?.toIntOrNull()
            SdkEvents.emit(SdkEventSource.STORIES, "widget_answer", this.code, storyId, body["source_item_id"]?.toString(), params)
        }
    }
}
