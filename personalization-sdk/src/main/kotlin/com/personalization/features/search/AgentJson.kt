package com.personalization.features.search

import com.personalization.api.models.search.AgentDialogResponse
import com.personalization.api.models.search.AgentMessage
import com.personalization.api.models.search.AgentMessageRole
import com.personalization.api.models.search.AgentProduct
import com.personalization.api.models.search.AgentResponse
import com.personalization.api.models.search.AgentSession
import com.personalization.core.internal.arrayOrNull
import com.personalization.core.internal.doubleOrNull
import com.personalization.core.internal.longOrNull
import com.personalization.core.internal.mapObjects
import com.personalization.core.internal.nonBlankStringOrNull
import com.personalization.core.internal.objectOrNull
import com.personalization.core.internal.stringOrNull
import org.json.JSONObject

/**
 * Reading the search agent's answers (`api/v3/storefront/search/agent`) into the `Agent*` models. The fields
 * are read from the `payload` of `{"status": "success", "payload": {…}}`; an answer without a `payload`, or
 * with a `status` other than `success`, is null (`decoding`). Inside the payload the reading is tolerant: a
 * session or a product without its id is left out, a message without one is kept with a null id, a product
 * without a reason has an empty one, and a role the SDK does not know reads as it is.
 */
internal object AgentJson {

    /** The sessions and the chosen one of the `payload`; an answer without a successful payload is null (`decoding`). */
    fun dialog(body: Any?): AgentDialogResponse? {
        val payload = payload(body) ?: return null
        return AgentDialogResponse(
            sessions = payload.arrayOrNull("sessions")?.mapObjects(::session).orEmpty(),
            session = payload.objectOrNull("session")?.let(::session),
        )
    }

    /**
     * The session and the agent's answer of the `payload`; null (`decoding`) without a successful payload, without
     * either object in it, or with a session without its id.
     */
    fun answer(body: Any?): AgentResponse? {
        val payload = payload(body) ?: return null
        val session = payload.objectOrNull("session")?.let(::session) ?: return null
        val message = payload.objectOrNull("message")?.let(::message) ?: return null
        return AgentResponse(session = session, message = message)
    }

    /**
     * The `payload` of a successful answer; null for an answer that is not an object, has no `payload`, or whose
     * `status` is not `success` — a `fail` that came with HTTP 200 is not read as a success.
     */
    private fun payload(body: Any?): JSONObject? {
        val json = body as? JSONObject ?: return null
        if (json.stringOrNull("status") != "success") return null
        return json.objectOrNull("payload")
    }

    private fun session(json: JSONObject): AgentSession? {
        val id = json.longOrNull("id") ?: return null
        return AgentSession(
            id = id,
            title = json.stringOrNull("title"),
            updatedAt = json.stringOrNull("updated_at"),
            messages = json.arrayOrNull("messages")?.mapObjects(::message).orEmpty(),
        )
    }

    /** Never null: a message without its id is still the agent's answer, kept with a null id. */
    private fun message(json: JSONObject): AgentMessage =
        AgentMessage(
            id = json.longOrNull("id"),
            role = json.nonBlankStringOrNull("role")?.let(::AgentMessageRole),
            content = json.stringOrNull("content"),
            createdAt = json.stringOrNull("created_at"),
            products = json.arrayOrNull("products")?.mapObjects(::product).orEmpty(),
        )

    private fun product(json: JSONObject): AgentProduct? {
        val id = json.nonBlankStringOrNull("id") ?: return null
        return AgentProduct(
            id = id,
            name = json.stringOrNull("name"),
            price = json.doubleOrNull("price"),
            // The server sends 0.0 for a product without an old price.
            oldPrice = json.doubleOrNull("oldprice")?.takeIf { it != 0.0 },
            priceFormatted = json.stringOrNull("price_formatted"),
            oldPriceFormatted = json.stringOrNull("oldprice_formatted"),
            picture = json.stringOrNull("picture"),
            url = json.stringOrNull("url"),
            reason = json.stringOrNull("reason").orEmpty(),
        )
    }
}
