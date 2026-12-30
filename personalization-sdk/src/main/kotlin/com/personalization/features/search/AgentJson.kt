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
import kotlin.math.abs

/**
 * Reads the search agent's successful API v3 payload or a legacy flat response. In either format a
 * session or a product without its id is left out, a message without one is kept with a null id, a product
 * without a reason has an empty one, and a role the SDK does not know reads as it is.
 */
internal object AgentJson {

    fun dialog(body: Any?): AgentDialogResponse? {
        val (payload, selected) = payloadAndSession(body, dialog = true) ?: return null
        return AgentDialogResponse(
            sessions = payload.arrayOrNull("sessions")?.mapObjects(::session).orEmpty(),
            session = selected,
        )
    }

    fun answer(body: Any?): AgentResponse? {
        val (payload, session) = payloadAndSession(body, dialog = false) ?: return null
        if (session == null) return null
        val message = payload.objectOrNull("message")?.let(::message) ?: return null
        return AgentResponse(session = session, message = message)
    }

    /** Either envelope key, even when null, rules out a flat response. */
    private fun payloadAndSession(body: Any?, dialog: Boolean): Pair<JSONObject, AgentSession?>? {
        val json = body as? JSONObject ?: return null
        if (json.has("status") || json.has("payload")) {
            if (json.stringOrNull("status") != "success") return null
            val payload = json.objectOrNull("payload") ?: return null
            return payload to payload.objectOrNull("session")?.let(::session)
        }
        if (json.has("error") || json.has("errors") || json.has("fail") || json.booleanOrNull("success") == false) return null
        // A flat GET must identify itself even when the customer has no sessions.
        if (dialog) {
            if (json.arrayOrNull("sessions") == null) return null
            if (json.has("message") && json.objectOrNull("message") == null) return null
            if (json.isNull("session")) return json to null
        }
        val selected = json.objectOrNull("session") ?: return null
        val id = flatSessionId(selected.opt("id")) ?: return null
        return json to session(selected, id)
    }

    private fun flatSessionId(value: Any?): Long? {
        if (value is Long) return value
        if (value is Int) return value.toLong()
        if (value !is Number && value !is String) return null
        // JSONTokener may already have rounded an adjacent integer at 2^53 (2^24 for Float).
        if (value is Double && abs(value) >= 9_007_199_254_740_992.0) return null
        if (value is Float && abs(value) >= 16_777_216f) return null
        return try {
            value.toString().trim().toBigDecimalOrNull()?.longValueExact()
        } catch (_: ArithmeticException) {
            null
        }
    }

    private fun session(json: JSONObject): AgentSession? {
        val id = json.longOrNull("id") ?: return null
        return session(json, id)
    }

    private fun session(json: JSONObject, id: Long): AgentSession =
        AgentSession(
            id = id,
            title = json.stringOrNull("title"),
            updatedAt = json.stringOrNull("updated_at"),
            messages = json.arrayOrNull("messages")?.mapObjects(::message).orEmpty(),
        )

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
