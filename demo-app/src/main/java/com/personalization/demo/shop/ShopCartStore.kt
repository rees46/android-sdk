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
    fun addToCart(id: String, quantity: Int, price: Double)
    fun syncCart(lines: List<CartLine>)
    fun removeFromCart(id: String)
    fun purchase(orderId: String, lines: List<CartLine>, sum: Double)
    fun addToFavorites(id: String)
    fun removeFromFavorites(id: String)
}

/**
 * The server cart of the customer, for the restore at launch: its items (product id and quantity) and
 * the product of an id. A callback gets `null` for a failed call (and a missing product).
 */
internal interface CartServer {
    fun items(done: (List<Pair<String, Int>>?) -> Unit)
    fun product(id: String, done: (CartProduct?) -> Unit)
}

/**
 * The demo's cart, one per shop: lines of product snapshots, kept as JSON under [KEY] and read back at the
 * next launch (a value that does not parse is dropped: the cart is empty). Every change goes to the
 * [listeners] — the Header counters and the cart screen — and sends its cart event:
 * - a new line → `addToCart` (quantity 1);
 * - one more of a line already there, or a new quantity → `syncCart` with every line;
 * - the trash of a row → `removeFromCart`;
 * - the selected lines removed, or bought → `syncCart` with what is left (an empty list when nothing is).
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

    /** "Add to cart": a new line, ticked, quantity 1; a product already in the cart gets one more. */
    fun add(product: CartProduct) {
        val existing = lines.indexOfFirst { it.id == product.id }
        if (existing < 0) {
            change(lines + CartLine(product))
            events.addToCart(product.id, 1, product.price)
        } else {
            change(lines.mapIndexed { index, line -> if (index == existing) line.copy(quantity = line.quantity + 1) else line })
            events.syncCart(lines)
        }
    }

    /**
     * "Add to cart" from a card that has text prices only (the kit's recommender block): the product info
     * of [id] first, and [fallback] — the card's own texts — when it does not come. [done] hears it once
     * the line is in the cart.
     */
    fun addFrom(server: CartServer, id: String, fallback: () -> CartProduct, done: () -> Unit = {}) {
        server.product(id) { product ->
            add(product ?: fallback())
            done()
        }
    }

    /** The quantity field of a row; at least 1. */
    fun setQuantity(id: String, quantity: Int) {
        val value = quantity.coerceAtLeast(1)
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
        events.removeFromCart(id)
    }

    /** The trash of the title: the ticked lines go. */
    fun removeSelected() {
        if (selectedLines.isEmpty()) return
        change(lines.filterNot { it.selected })
        events.syncCart(lines)
    }

    /**
     * The simplified purchase of the lines [ids]: `purchase` with an order id of the demo, those lines and
     * their sum; then the lines leave the cart and `syncCart` tells what is left. The order id is returned.
     */
    fun purchase(ids: Collection<String>): String? {
        val bought = lines.filter { it.id in ids }
        if (bought.isEmpty()) return null
        val orderId = "demo-${clock()}"
        events.purchase(orderId, bought, bought.sumOf { it.product.price * it.quantity })
        change(lines.filterNot { it.id in ids })
        events.syncCart(lines)
        return orderId
    }

    /**
     * Once per launch, with nothing stored: the customer's cart on the server, each product asked for in
     * parallel; an item whose product does not come is left out. The quantity is the server's, every line
     * ticked. No events go out — the server already has this cart.
     */
    fun restore(server: CartServer, done: () -> Unit = {}) {
        if (lines.isNotEmpty()) return done()
        server.items { items ->
            if (items.isNullOrEmpty()) {
                if (items == null) log("cart restore: the server cart did not come")
                return@items done()
            }
            val products = arrayOfNulls<CartProduct>(items.size)
            var left = items.size
            items.forEachIndexed { index, (id, _) ->
                server.product(id) { product ->
                    if (product == null) log("cart restore: product $id did not come, skipped")
                    products[index] = product
                    if (--left == 0) {
                        val restored = items.indices.mapNotNull { i ->
                            products[i]?.let { CartLine(it, quantity = items[i].second.coerceAtLeast(1)) }
                        }
                        // Whatever was added meanwhile stays; the server's lines come after it.
                        val known = lines.map { it.id }.toSet()
                        val fresh = restored.filterNot { it.id in known }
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
        val text = storage.read(KEY) ?: return emptyList()
        return try {
            fromJson(text)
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

        fun fromJson(text: String): List<CartLine> {
            val array = JSONArray(text)
            return (0 until array.length()).map { index ->
                val item = array.getJSONObject(index)
                CartLine(
                    product = CartProduct(
                        id = item.getString("id"),
                        name = item.getString("name"),
                        imageUrl = item.optStringOrNull("image_url"),
                        price = item.getDouble("price"),
                        priceText = item.getString("price_text"),
                        oldPrice = if (item.isNull("old_price")) null else item.getDouble("old_price"),
                        oldPriceText = item.optStringOrNull("old_price_text"),
                        currency = item.optStringOrNull("currency")
                    ),
                    quantity = item.getInt("quantity").coerceAtLeast(1),
                    selected = item.getBoolean("selected")
                )
            }
        }

        private fun JSONObject.optStringOrNull(name: String): String? =
            if (!has(name) || isNull(name)) null else getString(name)
    }
}

/**
 * The demo's favorites, one per shop: a set of product ids under [KEY], read back at the next launch. The
 * heart of a cart row turns one on (`addToFavorites`) or off (`removeFromFavorites`).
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
        if (favorite == (id in ids)) return
        ids = if (favorite) ids + id else ids - id
        storage.write(KEY, JSONArray(ids.toList()).toString())
        if (favorite) events.addToFavorites(id) else events.removeFromFavorites(id)
        listeners.toList().forEach { it() }
    }

    private fun read(): Set<String> {
        val text = storage.read(KEY) ?: return emptySet()
        return try {
            val array = JSONArray(text)
            (0 until array.length()).map { array.getString(it) }.toSet()
        } catch (error: Exception) {
            log("favorites: the stored value does not parse, dropped: $error")
            emptySet()
        }
    }

    companion object {
        const val KEY = "demo_shop_favorites"
    }
}

/** The non-breaking space of the shop's numbers: a sum never breaks across lines. */
internal const val NBSP = '\u00A0'

/**
 * A sum of the cart, and a price that has no formatted text, the same on all four demos: the thousands
 * grouped with a non-breaking space; a whole number without decimals, any other with exactly two after a
 * `.`; then a non-breaking space and the currency. `203 960 ₽`, `1 299.50 ₽`.
 */
internal fun formatSum(value: Double, currency: String?): String {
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

/**
 * The number and the currency of a price as the kit's card shows it ("16 499 000 ₽", "$1,299.50"): the
 * recommender block hands over a kit product, whose price is text only. Spaces and the grouping mark go;
 * a "," or "." followed by one or two digits at the end of the number is the decimal mark. `null` — no
 * number in the text.
 */
internal fun parsePrice(text: String?): Pair<Double, String?>? {
    if (text.isNullOrBlank()) return null
    val match = Regex("""\d[\d\s  .,']*""").find(text) ?: return null
    val raw = match.value.trimEnd { it == '.' || it == ',' || it.isWhitespace() || it == ' ' || it == ' ' }
    val compact = raw.filter { it.isDigit() || it == '.' || it == ',' }
    val lastMark = compact.indexOfLast { it == '.' || it == ',' }
    val number = if (lastMark >= 0 && compact.length - lastMark - 1 in 1..2) {
        compact.substring(0, lastMark).filter(Char::isDigit) + "." + compact.substring(lastMark + 1)
    } else {
        compact.filter(Char::isDigit)
    }
    val value = number.toDoubleOrNull() ?: return null
    val currency = (text.substring(0, match.range.first) + text.substring(match.range.first + raw.length))
        .trim { it.isWhitespace() || it == ' ' || it == ' ' }
        .takeIf { it.isNotEmpty() }
    return value to currency
}
