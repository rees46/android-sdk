package com.personalization.popups

import org.json.JSONArray
import org.json.JSONObject

internal sealed class PopupV3WheelReply {
    data class Success(val index: Int?, val type: String?, val prize: String, val repeat: Boolean) : PopupV3WheelReply()
    data class Error(val reason: String) : PopupV3WheelReply()

    companion object {
        fun parse(code: Int, body: String): PopupV3WheelReply = try {
            val json = JSONObject(body)
            if (code in 200..299 && json.optString("status") == "success") {
                val payload = json.getJSONObject("payload")
                Success((payload.opt("sector_index") as? Number)?.toInt(), PopupV3Values.string(payload.opt("prize_type")),
                    PopupV3Values.string(payload.opt("prize")).orEmpty(), payload.optBoolean("repeat"))
            } else Error(if (code == 409) json.optString("message") else "error")
        } catch (_: Exception) { Error("error") }
    }
}

internal class PopupV3WheelSpec(element: PopupV3Element, texts: PopupV3Texts) {
    data class Sector(val id: String, val label: String, val color: Int, val prizeType: String)

    private val style = element.style
    val sectors = mutableListOf<Sector>().apply {
        val array = style.raw("wheelSectors") as? JSONArray
        if (array != null) for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            if (size == 12) break
            add(Sector(PopupV3Values.present(item.opt("id")) ?: "sector-$size", PopupV3Values.string(item.opt("label")).orEmpty(),
                CssColor.parse(item.opt("color")) ?: 0xfff97316.toInt(), item.optString("prizeType").takeIf { it in setOf("promo", "text", "none") } ?: "text"))
        }
        while (size < 2) add(Sector("empty-$size", "", 0xffe5e7eb.toInt(), "none"))
    }.toList()
    val size = style.num("wheelSize", 280.0).coerceIn(120.0, 560.0)
    val border = style.color("wheelBorderColor", -1)
    val labelColor = 0xff111827.toInt()
    val pointer = style.color("wheelPointerColor", 0xff111827.toInt())
    val button = style.text("wheelButtonText") ?: texts.spin
    val buttonBackground = style.color("buttonBgColor", 0xff111827.toInt())
    val buttonColor = style.color("buttonTextColor", -1)
    val buttonFontSize = style.num("buttonFontSize", 14.0).coerceAtLeast(1.0)
    val buttonRadius = style.num("buttonRadius", 10.0).coerceAtLeast(0.0)
    val buttonPaddingX = style.num("buttonPaddingX", 18.0).coerceAtLeast(0.0)
    val buttonPaddingY = style.num("buttonPaddingY", 10.0).coerceAtLeast(0.0)
    val duration = style.num("wheelSpinDurationMs", 4000.0).toLong().coerceAtLeast(1000L)
    val result = style.text("wheelResultTemplate") ?: "{{wheel_prize}}"
    val lose = style.text("wheelLoseTemplate").orEmpty()
    val requireForm = PopupV3Values.bool(style.raw("wheelRequireForm")) == true
    val oncePerVisitor = PopupV3Values.bool(style.raw("wheelOncePerVisitor")) != false

    fun angle(index: Int): Float = 360f - (index + 0.5f) * 360f / sectors.size

    /** Compare the rendered text so markup can surround or split a literal code. */
    fun needsPromoLine(prize: String, rendered: CharSequence): Boolean {
        if (prize.isBlank() || PopupV3Variables.hasPrizeToken(result)) return false
        // A separator can connect two parts of a code (SAVE.20), but a final period is punctuation.
        val codeChar = """[\p{L}\p{M}\p{N}]"""
        val wholeCode = Regex("(?<!$codeChar[_.+-]?)" + Regex.escape(prize) + "(?![_.+-]?$codeChar)")
        return !wholeCode.containsMatchIn(rendered)
    }
}
