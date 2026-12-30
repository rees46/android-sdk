package com.personalization.features.search

import com.personalization.api.models.search.AgentDialogResponse
import com.personalization.api.models.search.AgentMessage
import com.personalization.api.models.search.AgentMessageRole
import com.personalization.api.models.search.AgentProduct
import com.personalization.api.models.search.AgentResponse
import com.personalization.api.models.search.AgentSession
import com.personalization.core.internal.arrayOrNull
import com.personalization.core.internal.booleanOrNull
import com.personalization.core.internal.doubleOrNull
import com.personalization.core.internal.longOrNull
import com.personalization.core.internal.mapObjects
import com.personalization.core.internal.nonBlankStringOrNull
import com.personalization.core.internal.objectOrNull
import com.personalization.core.internal.stringOrNull
import org.json.JSONObject

/**
 * Reads the search agent's successful API v3 payload or a legacy flat response. In either format a
 * session or a product without its id is left out, a message without one is kept with a null id, a product
 * without a reason has an empty one, and a role the SDK does not know reads as it is.
 */
internal object AgentJson {

    fun dialog(body: Any?): AgentDialogResponse? {
        val payload = payload(body, dialog = true) ?: return null
        return AgentDialogResponse(
            sessions = payload.arrayOrNull("sessions")?.mapObjects(::session).orEmpty(),
            session = payload.objectOrNull("session")?.let(::session),
        )
    }

    fun answer(body: Any?): AgentResponse? {
        val payload = payload(body, dialog = false) ?: return null
        val session = payload.objectOrNull("session")?.let(::session) ?: return null
        val message = payload.objectOrNull("message")?.let(::message) ?: return null
        return AgentResponse(session = session, message = message)
    }

    /** Either envelope key, even when null, rules out a flat response. */
    private fun payload(body: Any?, dialog: Boolean): JSONObject? {
        val json = body as? JSONObject ?: return null
        if (json.has("status") || json.has("payload")) {
            if (json.stringOrNull("status") != "success") return null
            return json.objectOrNull("payload")
        }
        if (json.has("error") || json.has("errors") || json.has("fail") || json.booleanOrNull("success") == false) return null
        // A flat GET must identify itself even when the customer has no sessions.
        // POST already requires both a session with an id and a message object in answer().
        if (dialog) {
            if (json.arrayOrNull("sessions") == null) return null
            if (!json.isNull("session") && json.objectOrNull("session")?.longOrNull("id") == null) return null
            if (json.has("message") && json.objectOrNull("message") == null) return null
        }
        return json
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
