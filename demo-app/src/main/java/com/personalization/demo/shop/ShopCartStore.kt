package com.personalization.demo.shop

import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * A product as the cart keeps it: a snapshot taken from the card or the page the product was added from,
 * so the cart screen never asks the server for products. [price] and [oldPrice] are numbers for the sums,
 * [priceText] and [oldPriceText] what the shop shows; [currency] goes after the sums of the cart bar.
 */
internal data class CartProduct(
    val id: String,
    val name: String,
    val imageUrl: String?,
    val price: Double,
    val priceText: String,
    val oldPrice: Double? = null,
    val oldPriceText: String? = null,
    val currency: String? = null
)

/** A line of the cart: the product snapshot, how many, and whether it is ticked for the purchase. */
internal data class CartLine(
    val product: CartProduct,
    val quantity: Int = 1,
    val selected: Boolean = true
) {
    val id: String get() = product.id
}

/** The state of "Select all": every line ticked, some, none. */
internal enum class Selection { ALL, SOME, NONE }

/** Where the demo keeps its small stores between launches: a string per key. */
internal interface ShopStorage {
    fun read(key: String): String?
    fun write(key: String, value: String)
}

/**
 * The events the cart and the favorites send — the SDK's public tracking methods (see [SdkShopEvents]).
 * An interface, so the stores can be tested with a fake.
 */
internal interface ShopEvents {
    fun addToCart(id: String, quantity: Int, price: Double, source: CartSource? = null)
    fun syncCart(lines: List<CartLine>)
    fun removeFromCart(id: String)
    fun purchase(orderId: String, lines: List<CartLine>, sum: Double)
    fun addToFavorites(id: String)
    fun removeFromFavorites(id: String)
}

/**
 * The server cart of the customer, for the restore at launch, and the product info of an id: its items
 * (product id and quantity) and the product of an id. A callback gets `null` for a failed call (and a
 * missing product).
 */
internal interface CartServer {
    fun items(done: (List<Pair<String, Int>>?) -> Unit)
    fun product(id: String, done: (CartProduct?) -> Unit)
}

/** The largest quantity of a line: a typed number is clamped to it, so no sum can overflow. */
internal const val MAX_QUANTITY = 999

/**
 * The demo's cart, one per shop for the whole process: lines of product snapshots, kept as JSON under [KEY]
 * and read back at the next launch. Every change goes to the [listeners] — the Header counters and the cart
 * screen — and sends its cart event:
 * - a new line → `addToCart` (quantity 1, with the [CartSource] of the tap when there is one);
 * - one more of a line already there, or a new quantity → `syncCart` with every line;
 * - the trash of a row → `removeFromCart`;
 * - the selected lines removed, or bought → `syncCart` with what is left (an empty list when nothing is).
 *
 * The cart never holds two lines of one id, nor a line without an id: the restore and the stored value
 * merge such lines (quantities summed). A stored value that does not parse is dropped, and so is a stored
 * line with a field of the wrong type; the rest stays.
 */
internal class CartStore(
    private val storage: ShopStorage,
    private val events: ShopEvents,
    private val clock: () -> Long = System::currentTimeMillis,
    private val log: (String) -> Unit = {}
) {
    var lines: List<CartLine> = read()
        private set

    private val listeners = mutableListOf<() -> Unit>()

    /** Products of recommender cards whose product info is on its way: a repeat tap waits for it. */
    private val pending = mutableSetOf<String>()

    /** Ids the user removed while the restore was loading: it must not bring them back. */
    private var removedDuringRestore: MutableSet<String>? = null

    fun addListener(listener: () -> Unit) {
        listeners += listener
    }

    fun removeListener(listener: () -> Unit) {
        listeners -= listener
    }

    /** All units in the cart, ticked or not: the Header's badge. */
    val units: Int get() = lines.sumOf { it.quantity }

    val selectedLines: List<CartLine> get() = lines.filter { it.selected }

    /** Units of the ticked lines: "Total for N items". */
    val selectedUnits: Int get() = selectedLines.sumOf { it.quantity }

    /** Σ price × quantity of the ticked lines. */
    val selectedTotal: Double get() = selectedLines.sumOf { it.product.price * it.quantity }

    /** Σ (old price, or the price) × quantity of the ticked lines. */
    val selectedOldTotal: Double get() = selectedLines.sumOf { (it.product.oldPrice ?: it.product.price) * it.quantity }

    val selection: Selection
        get() = when {
            lines.isNotEmpty() && lines.all { it.selected } -> Selection.ALL
            lines.any { it.selected } -> Selection.SOME
            else -> Selection.NONE
        }

    /** The currency of the sums: the one of the first line that has it. */
    val currency: String? get() = lines.firstNotNullOfOrNull { it.product.currency?.takeIf(String::isNotEmpty) }

    /**
     * "Add to cart": a new line, ticked, quantity 1; a product already in the cart gets one more (up to
     * [MAX_QUANTITY]). A product without an id is not added: `false`.
     */
    fun add(product: CartProduct, source: CartSource? = null): Boolean {
        if (product.id.isEmpty() || !product.price.isFinite()) return false
        val existing = lines.indexOfFirst { it.id == product.id }
        if (existing < 0) {
            change(lines + CartLine(product))
            events.addToCart(product.id, 1, product.price, source)
        } else {
            val line = lines[existing]
            if (line.quantity < MAX_QUANTITY) {
                change(lines.mapIndexed { index, it -> if (index == existing) it.copy(quantity = it.quantity + 1) else it })
                events.syncCart(lines)
            }
        }
        removedDuringRestore?.remove(product.id)
        return true
    }

    /**
     * "Add to cart" from a card that has text prices only (the kit's recommender block): the product info
     * of [id] first, and [fallback] — the card's own texts — when it does not come. [done] hears whether the
     * line is in the cart: `false` when neither gave a price. A tap on a product whose info is still on its
     * way is ignored (`false` returned at once, [done] not called).
     */
    fun addFrom(
        server: CartServer,
        id: String,
        source: CartSource? = null,
        fallback: () -> CartProduct?,
        done: (Boolean) -> Unit = {}
    ): Boolean {
        if (id.isEmpty() || !pending.add(id)) return false
        server.product(id) { product ->
            pending.remove(id)
            if (product == null) log("add to cart: the product info of $id did not come, the card's texts are used")
            val snapshot = product ?: fallback()
            done(snapshot != null && add(snapshot, source))
        }
        return true
    }

    /** The quantity of a row — a tap of `+` / `−`, or a typed number once editing ends; 1…[MAX_QUANTITY]. */
    fun setQuantity(id: String, quantity: Int) {
        val value = quantity.coerceIn(1, MAX_QUANTITY)
        val line = lines.firstOrNull { it.id == id } ?: return
        if (line.quantity == value) return
        change(lines.map { if (it.id == id) it.copy(quantity = value) else it })
        events.syncCart(lines)
    }

    fun setSelected(id: String, selected: Boolean) {
        if (lines.none { it.id == id && it.selected != selected }) return
        change(lines.map { if (it.id == id) it.copy(selected = selected) else it })
    }

    /** "Select all": every line ticked → none; otherwise every line. */
    fun toggleAll() {
        val select = selection != Selection.ALL
        change(lines.map { it.copy(selected = select) })
    }

    /** The trash of a row. */
    fun remove(id: String) {
        if (lines.none { it.id == id }) return
        change(lines.filterNot { it.id == id })
        removedDuringRestore?.add(id)
        events.removeFromCart(id)
    }

    /** The trash of the title: the ticked lines go. */
    fun removeSelected() {
        if (selectedLines.isEmpty()) return
        removedDuringRestore?.addAll(selectedLines.map { it.id })
        change(lines.filterNot { it.selected })
        events.syncCart(lines)
    }

    /**
     * The simplified purchase of the lines [ids]: `purchase` with an order id of the demo, those lines and
     * their sum (rounded to 2 decimals); then the lines leave the cart and `syncCart` tells what is left.
     * The order id is returned, `null` when none of [ids] is in the cart.
     */
    fun purchase(ids: Collection<String>): String? {
        val bought = lines.filter { it.id in ids }
        if (bought.isEmpty()) return null
        val orderId = "demo-${clock()}"
        events.purchase(orderId, bought, roundSum(bought.sumOf { it.product.price * it.quantity }))
        change(lines.filterNot { it.id in ids })
        events.syncCart(lines)
        return orderId
    }

    /**
     * Once per launch, with nothing stored: the customer's cart on the server, its items merged by id
     * (quantities summed), each product asked for in parallel; an item whose product does not come is left
     * out. The quantity is the server's, every line ticked. Lines the user added meanwhile keep their place
     * and theirs win; lines the user removed meanwhile do not come back. No events go out — the server
     * already has this cart.
     */
    fun restore(server: CartServer, done: () -> Unit = {}) {
        if (lines.isNotEmpty()) return done()
        removedDuringRestore = mutableSetOf()
        server.items { answer ->
            val items = answer.orEmpty()
                .filter { it.first.isNotEmpty() }
                .groupBy({ it.first }, { it.second.coerceAtLeast(1) })
                .map { (id, quantities) -> id to quantities.sum().coerceAtMost(MAX_QUANTITY) }
            if (items.isEmpty()) {
                if (answer == null) log("cart restore: the server cart did not come")
                removedDuringRestore = null
                return@items done()
            }
            val products = arrayOfNulls<CartProduct>(items.size)
            var left = items.size
            items.forEachIndexed { index, (id, _) ->
                server.product(id) { product ->
                    if (product == null) log("cart restore: product $id did not come, skipped")
                    products[index] = product?.takeIf { it.id == id }
                    if (--left == 0) {
                        val removed = removedDuringRestore.orEmpty()
                        removedDuringRestore = null
                        val known = lines.map { it.id }.toSet()
                        val fresh = items.indices.mapNotNull { i ->
                            products[i]?.let { CartLine(it, quantity = items[i].second) }
                        }.filterNot { it.id in known || it.id in removed }
                        if (fresh.isNotEmpty()) change(lines + fresh)
                        done()
                    }
                }
            }
        }
    }

    private fun change(next: List<CartLine>) {
        lines = next
        storage.write(KEY, toJson(next))
        listeners.toList().forEach { it() }
    }

    private fun read(): List<CartLine> {
        val text = try {
            storage.read(KEY)
        } catch (error: Exception) {
            log("cart: the stored value cannot be read, dropped: $error")
            null
        } ?: return emptyList()
        return try {
            fromJson(text, log)
        } catch (error: Exception) {
            log("cart: the stored value does not parse, dropped: $error")
            emptyList()
        }
    }

    companion object {
        const val KEY = "demo_shop_cart"

        fun toJson(lines: List<CartLine>): String = JSONArray().apply {
            lines.forEach { line ->
                val product = line.product
                put(JSONObject().apply {
                    put("id", product.id)
                    put("name", product.name)
                    put("image_url", product.imageUrl ?: JSONObject.NULL)
                    put("price", product.price)
                    put("price_text", product.priceText)
                    put("old_price", product.oldPrice ?: JSONObject.NULL)
                    put("old_price_text", product.oldPriceText ?: JSONObject.NULL)
                    put("currency", product.currency ?: JSONObject.NULL)
                    put("quantity", line.quantity)
                    put("selected", line.selected)
                })
            }
        }.toString()

        /**
         * The stored lines. A line with a field of the wrong type, or without an id, is dropped (and
         * logged); lines of one id are merged into the first, quantities summed.
         */
        fun fromJson(text: String, log: (String) -> Unit = {}): List<CartLine> {
            val array = JSONArray(text)
            val lines = (0 until array.length()).mapNotNull { index ->
                try {
                    val item = array.getJSONObject(index)
                    CartLine(
                        product = CartProduct(
                            id = item.string("id"),
                            name = item.string("name"),
                            imageUrl = item.optionalString("image_url"),
                            price = item.number("price"),
                            priceText = item.string("price_text"),
                            oldPrice = if (item.isNull("old_price")) null else item.number("old_price"),
                            oldPriceText = item.optionalString("old_price_text"),
                            currency = item.optionalString("currency")
                        ),
                        quantity = (item.get("quantity") as? Number ?: error("quantity is not a number")).toInt()
                            .coerceIn(1, MAX_QUANTITY),
                        selected = item.get("selected") as? Boolean ?: error("selected is not a boolean")
                    ).takeIf { it.id.isNotEmpty() }
                } catch (error: Exception) {
                    log("cart: stored line $index dropped: $error")
                    null
                }
            }
            return lines.groupBy { it.id }.map { (_, same) ->
                same.first().copy(quantity = same.sumOf { it.quantity }.coerceAtMost(MAX_QUANTITY))
            }
        }

        /** A string field, strictly: a number or anything else in its place is an error. */
        private fun JSONObject.string(name: String): String = get(name) as? String ?: error("$name is not a string")

        private fun JSONObject.optionalString(name: String): String? =
            if (!has(name) || isNull(name)) null else string(name)

        private fun JSONObject.number(name: String): Double =
            (get(name) as? Number ?: error("$name is not a number")).toDouble().takeIf { it.isFinite() }
                ?: error("$name is not finite")
    }
}

/**
 * The tracking source of the tap that started an add — the recommender block's code — so an add that waits
 * for the product info still carries its own source, whatever was tapped meanwhile.
 */
internal data class CartSource(val blockCode: String)

/**
 * The demo's favorites, one per shop for the whole process: a set of product ids under [KEY], read back at
 * the next launch. The heart of a cart row turns one on (`addToFavorites`) or off (`removeFromFavorites`).
 */
internal class FavoritesStore(
    private val storage: ShopStorage,
    private val events: ShopEvents,
    private val log: (String) -> Unit = {}
) {
    var ids: Set<String> = read()
        private set

    private val listeners = mutableListOf<() -> Unit>()

    fun addListener(listener: () -> Unit) {
        listeners += listener
    }

    fun removeListener(listener: () -> Unit) {
        listeners -= listener
    }

    fun contains(id: String): Boolean = id in ids

    fun set(id: String, favorite: Boolean) {
        if (id.isEmpty() || favorite == (id in ids)) return
        ids = if (favorite) ids + id else ids - id
        storage.write(KEY, JSONArray(ids.toList()).toString())
        if (favorite) events.addToFavorites(id) else events.removeFromFavorites(id)
        listeners.toList().forEach { it() }
    }

    private fun read(): Set<String> {
        val text = try {
            storage.read(KEY)
        } catch (error: Exception) {
            log("favorites: the stored value cannot be read, dropped: $error")
            null
        } ?: return emptySet()
        return try {
            val array = JSONArray(text)
            (0 until array.length()).mapNotNull { array.get(it) as? String }.filter { it.isNotEmpty() }.toSet()
        } catch (error: Exception) {
            log("favorites: the stored value does not parse, dropped: $error")
            emptySet()
        }
    }

    companion object {
        const val KEY = "demo_shop_favorites"
    }
}

/**
 * A typed quantity of a cart row while its field has the focus: nothing goes to the cart per keystroke;
 * when editing ends, [end] commits the last typed number once, clamped to 1…[MAX_QUANTITY]. Text that is
 * not a number keeps the line's quantity.
 */
internal class QuantityDraft(private val commit: (id: String, quantity: Int) -> Unit) {
    var id: String? = null
        private set
    private var text: String? = null

    fun begin(id: String) {
        this.id = id
        text = null
    }

    fun typed(text: CharSequence?) {
        if (id != null) this.text = text?.toString()
    }

    /** Ends editing; the committed quantity, or `null` when nothing was typed or it was not a number. */
    fun end(): Int? {
        val editing = id ?: return null
        id = null
        val typed = text?.trim()?.takeIf { it.isNotEmpty() && it.all(Char::isDigit) } ?: return null
        text = null
        val value = (typed.trimStart('0').take(4).toIntOrNull() ?: 0).coerceIn(1, MAX_QUANTITY)
        commit(editing, value)
        return value
    }
}

/** A sum for the `purchase` event: 2 decimals at most. */
internal fun roundSum(value: Double): Double =
    if (value.isFinite()) BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).toDouble() else value

/** The lines of a cart event as the demo's log shows them, `[id x quantity @ price, …]`: a run reads what went out. */
internal fun linesLog(lines: List<CartLine>): String =
    lines.joinToString(", ", "[", "]") { "${it.id} x${it.quantity} @${it.product.price}" }

/** The non-breaking space of the shop's numbers: a sum never breaks across lines. */
internal const val NBSP = '\u00A0'

/**
 * A sum of the cart, and a price that has no formatted text, the same on all four demos: the thousands
 * grouped with a non-breaking space; a whole number without decimals, any other with exactly two after a
 * `.`; then a non-breaking space and the currency. `203 960 ₽`, `1 299.50 ₽`.
 */
internal fun formatSum(value: Double, currency: String?): String {
    if (!value.isFinite()) return listOfNotNull(value.toString(), currency?.takeIf { it.isNotBlank() }).joinToString(NBSP.toString())
    val number = BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP)
    val whole = number.setScale(0, RoundingMode.DOWN)
    val plain = if (number.compareTo(whole) == 0) whole.toPlainString() else number.toPlainString()
    val negative = plain.startsWith("-")
    val digits = plain.removePrefix("-").substringBefore('.')
    val fraction = plain.substringAfter('.', "")
    val grouped = digits.reversed().chunked(3).joinToString(NBSP.toString()).reversed()
    val text = (if (negative) "-" else "") + grouped + (if (fraction.isEmpty()) "" else ".$fraction")
    return listOfNotNull(text, currency?.takeIf { it.isNotBlank() }).joinToString(NBSP.toString())
}

/**
 * The old price of the shop's cards, the product page and the cart lines: shown whenever [oldPrice] is
 * greater than [price] — the server's `oldprice_formatted` when it sends one, otherwise the number by
 * [formatSum]. `products/get` sends `oldprice` alone (as a string), with no formatted text.
 */
internal fun oldPriceText(price: Double, oldPrice: Double?, oldPriceFormatted: String?, currency: String?): String? {
    if (oldPrice == null || oldPrice <= price) return null
    return oldPriceFormatted?.takeIf { it.isNotEmpty() } ?: formatSum(oldPrice, currency)
}

/** Separators that join the digits of one number: spaces of every kind, and `,` / `.`. */
private const val NUMBER_SEPARATORS = "     ,."

/**
 * The number and the currency of a price as a card shows it — the recommender block hands over a kit product,
 * whose price is text only. One algorithm on all four demos:
 * - the number is the first run of digits joined by separators (spaces of every kind, `,` and `.` between
 *   digits); a `,` or `.` followed by exactly 1 or 2 digits at the end of the run is the decimal mark, every
 *   other separator groups thousands;
 * - the currency is the token right after the number, or else the one right before it: a symbol, or letters
 *   with their own trailing dot ("руб.", "kr."). A word such as "от" or "from" is not a currency.
 * `null` — no digits, or a number that is not finite.
 */
internal fun parsePrice(text: String?): Pair<Double, String?>? {
    if (text.isNullOrBlank()) return null
    val match = Regex("""\d+(?:[ \u00A0\u202F\u2009\u2007,.]\d+)*""").find(text) ?: return null
    val run = match.value
    val lastMark = run.indexOfLast { it == ',' || it == '.' }
    val digitsAfter = if (lastMark >= 0) run.length - lastMark - 1 else 0
    val number = if (lastMark >= 0 && digitsAfter in 1..2) {
        run.substring(0, lastMark).filter(Char::isDigit) + "." + run.substring(lastMark + 1)
    } else {
        run.filter(Char::isDigit)
    }
    val value = number.toDoubleOrNull()?.takeIf { it.isFinite() } ?: return null
    val after = text.substring(match.range.last + 1).trimStart { it.isWhitespace() || it in NUMBER_SEPARATORS }
        .takeWhile { !it.isWhitespace() && it !in "    " }
    val before = text.substring(0, match.range.first).trimEnd { it.isWhitespace() || it in "    " }
        .takeLastWhile { !it.isWhitespace() && it !in "    " }
    val currency = currencyToken(after) ?: currencyToken(before)
    return value to currency
}

/** A currency token: symbols only (`₽`, `$`, `€`), or letters with their own trailing dot (`руб.`). */
private fun currencyToken(token: String): String? {
    if (token.isEmpty() || token.any(Char::isDigit)) return null
    if (token.none(Char::isLetter)) return token
    val letters = token.dropLast(1)
    return token.takeIf { it.endsWith('.') && letters.isNotEmpty() && letters.all(Char::isLetter) }
}
