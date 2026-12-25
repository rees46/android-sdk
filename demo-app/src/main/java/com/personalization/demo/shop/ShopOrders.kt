package com.personalization.demo.shop

import android.util.Log
import android.view.View
import android.widget.FrameLayout
import com.personalization.SDK
import com.personalization.api.responses.orders.Order
import com.personalization.ui.components.PersonalizationOrderCard
import com.personalization.ui.components.PersonalizationOrderTotals
import com.personalization.ui.components.PersonalizationOrderTotals.Tone
import com.personalization.ui.widgets.PersonalizationOrder
import com.personalization.ui.widgets.PersonalizationOrderItem
import com.personalization.ui.widgets.PersonalizationOrderScreen
import com.personalization.ui.widgets.PersonalizationOrdersScreen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.text.DateFormatSymbols
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** The delivery of every order placed in the demo's cart: the simplified purchase has no choice of it. */
internal const val DEMO_DELIVERY = "Courier"

/** How many last characters of an order's id are its number on the screens: "demo-1797520541858" → "541858". */
internal const val ORDER_NUMBER_LENGTH = 6

/** The number of an order on the demo's screens: the last [ORDER_NUMBER_LENGTH] characters of its id. */
internal fun orderNumber(id: String): String = id.takeLast(ORDER_NUMBER_LENGTH)

/** The `shop.secret` of local.properties when none is set (demo-app/build.gradle): no secret. */
internal const val SHOP_SECRET_PLACEHOLDER = "demo-shop-secret"

/** The shop's secret for `orders/by_user`, or `null` when local.properties has none (empty or the placeholder). */
internal fun shopSecretOrNull(value: String?): String? =
    value?.trim()?.takeIf { it.isNotEmpty() && it != SHOP_SECRET_PLACEHOLDER }

/** An order placed in the demo's cart, kept on the device: its id (the one `purchase` sent), when, and its lines. */
internal data class LocalOrder(val id: String, val placedAt: Long, val lines: List<CartLine>)

/**
 * The orders placed in the demo's cart, newest first, kept as JSON under [KEY] next to the cart. They belong to
 * the customer like the cart does; [clear] forgets them. A stored value that does not parse (or is not a string)
 * is dropped, and so is a stored order without an id or lines. A stored value that cannot be read is not broken but
 * unknown: this session keeps its orders in memory and writes nothing over it.
 */
internal class OrderHistory(private val storage: ShopStorage, private val log: (String) -> Unit = {}) {

    // The stored value could not be read: what is on the device is unknown, it is not written over. Before [orders]:
    // its reading sets it.
    private var unread = false

    var orders: List<LocalOrder> = read()
        private set

    /** A placed order goes on top; one of the same id is replaced. */
    fun record(order: LocalOrder) {
        if (order.id.isEmpty() || order.lines.isEmpty()) return
        orders = listOf(order) + orders.filterNot { it.id == order.id }
        if (!unread) storage.write(KEY, toJson(orders))
    }

    /** Forgets the orders, on the device too: after that what is stored is known again. */
    fun clear() {
        orders = emptyList()
        storage.remove(KEY)
        unread = false
    }

    private fun read(): List<LocalOrder> {
        val text = try {
            storage.read(KEY)
        } catch (error: ClassCastException) {
            log("orders: the stored value is not a string, dropped: $error")
            null
        } catch (error: Exception) {
            unread = true
            log("orders: the stored value cannot be read, nothing is written over it this session: $error")
            null
        } ?: return emptyList()
        return try {
            fromJson(text, log)
        } catch (error: Exception) {
            log("orders: the stored value does not parse, dropped: $error")
            emptyList()
        }
    }

    companion object {
        const val KEY = "demo_shop_orders"

        fun toJson(orders: List<LocalOrder>): String = JSONArray().apply {
            orders.forEach { order ->
                put(JSONObject().apply {
                    put("id", order.id)
                    put("placed_at", order.placedAt)
                    put("lines", JSONArray(CartStore.toJson(order.lines)))
                })
            }
        }.toString()

        fun fromJson(text: String, log: (String) -> Unit = {}): List<LocalOrder> {
            val array = JSONArray(text)
            return (0 until array.length()).mapNotNull { index ->
                try {
                    val item = array.getJSONObject(index)
                    val id = item.get("id") as? String ?: error("id is not a string")
                    val placedAt = (item.get("placed_at") as? Number ?: error("placed_at is not a number")).toLong()
                    val lines = CartStore.fromJson(item.getJSONArray("lines").toString(), log)
                    LocalOrder(id, placedAt, lines).takeIf { id.isNotEmpty() && lines.isNotEmpty() }
                } catch (error: Exception) {
                    log("orders: stored order $index dropped: $error")
                    null
                }
            }
        }
    }
}

/** An order of `orders/by_user` as the demo reads it: the numbers parsed, the fields the API may leave out nullable. */
internal data class ServerOrder(
    val id: String,
    val date: String? = null,
    val status: String? = null,
    val deliveryType: String? = null,
    val value: Double? = null,
    val bonuses: Double? = null,
    val delivery: Double? = null,
    val items: List<ServerOrderItem> = emptyList()
)

/** A line of a [ServerOrder]: the product as the order has it, its price in the order (`null` — none), how many. */
internal data class ServerOrderItem(
    val id: String,
    val name: String,
    val imageUrl: String?,
    val price: Double?,
    val currency: String?,
    val quantity: Int
)

/** A product of an order, once per order: what a review is left on. [name] is empty when the order has none. */
internal data class OrderedProduct(
    val order: String,
    val product: String,
    val name: String,
    val imageUrl: String?,
    val cancelled: Boolean = false
)

/** The products of the customer's orders; not [complete] — the server's have not come, these are the device's only. */
internal data class OrderedProducts(val products: List<OrderedProduct>, val complete: Boolean = true)

/** The customer's orders on the server. Throws when they do not come. */
internal interface OrdersServer {
    suspend fun orders(): List<ServerOrder>
}

/** The failure of `orders/by_user`: the code only — the message of a failed request is the answer's body. */
internal class OrdersServerError(val code: Int) : Exception("orders/by_user failed ($code)")

/** `orders/by_user` did not answer within [timeoutMs]. */
internal class OrdersServerTimeout(val timeoutMs: Long) : Exception("orders/by_user did not answer in $timeoutMs ms")

/** How long the shop's orders wait for the server's before they show the device's: 10 s. */
internal const val ORDERS_SERVER_TIMEOUT_MS = 10_000L

/**
 * `orders/by_user` through the app-facing `ordersManager.getUserOrders` with the shop's secret, for this device's
 * customer (the SDK's did). The secret is the server's: a real app keeps it on its backend, the demo takes it from
 * local.properties to show the server path. It is never logged.
 */
internal class SdkOrdersServer(private val sdk: SDK, private val secret: String) : OrdersServer {

    override suspend fun orders(): List<ServerOrder> = suspendCancellableCoroutine { continuation ->
        sdk.ordersManager.getUserOrders(
            shopSecret = secret,
            onSuccess = { orders -> continuation.resume(orders.mapNotNull { it.toServerOrder() }) },
            onError = { code, _ -> continuation.resumeWithException(OrdersServerError(code)) }
        )
    }
}

/** A price of an order's line: above zero, or none. */
internal fun priceOrNull(value: Double?): Double? = value?.takeIf { it.isFinite() && it > 0 }

/**
 * The demo's reading of an API order; `null` without an id. Gson leaves null in fields the answer lacks, and 0 in
 * the product's price: a line's price is its own, else the product's, and neither above zero is none.
 */
internal fun Order.toServerOrder(): ServerOrder? {
    val orderId = id?.takeIf { it.isNotEmpty() } ?: return null
    val lines: List<com.personalization.api.responses.orders.OrderItem>? = items
    return ServerOrder(
        id = orderId,
        date = date,
        status = internalStatus?.takeIf { it.isNotBlank() } ?: orderStatus,
        deliveryType = deliveryType,
        value = value?.toDoubleOrNull(),
        bonuses = bonusesValue?.toDoubleOrNull(),
        delivery = deliveryValue?.toDoubleOrNull(),
        items = lines.orEmpty().mapNotNull { line ->
            val product = line.item
            val productId: String? = product?.id
            val name: String? = product?.name
            val picture: String? = product?.picture
            val image: String? = product?.imageUrl
            val currency: String? = product?.currency
            val productPrice: Double? = product?.price
            ServerOrderItem(
                id = productId?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null,
                name = name.orEmpty(),
                imageUrl = picture?.takeIf { it.isNotEmpty() } ?: image?.takeIf { it.isNotEmpty() },
                price = priceOrNull(line.price?.toDoubleOrNull()) ?: priceOrNull(productPrice),
                currency = currency?.takeIf { it.isNotEmpty() },
                quantity = (line.amount ?: 1).coerceAtLeast(1)
            )
        }
    )
}

/**
 * The shop's "backend" of orders for the kit's orders screens — what a real app would ask its own backend for:
 * 1. the orders placed in the demo's cart ([OrderHistory]): "Placed on <date>", current, by courier, to pay;
 * 2. with the shop's secret ([server]), the customer's orders of `orders/by_user`, merged with them by id: the
 *    server's fields win where it has them, the device's fill those it lacks (the demo's purchase sends no
 *    delivery, so the courier and the Delivery row come from the device). A failure of the server with orders on
 *    the device shows those and logs the error; with none it is the screen's load error. The server's orders wait
 *    [serverTimeoutMs] (10 s; without a did the legacy core holds the request until `init` answers): then they
 *    are a failure, [OrdersServerTimeout], and a later answer is dropped — the next load asks again.
 * Newest first. The number of an order is the last [ORDER_NUMBER_LENGTH] characters of its id. It keeps the lines
 * of the orders it gave last, for "Repeat".
 */
internal class ShopOrders(
    private val history: OrderHistory,
    private val server: OrdersServer?,
    private val zone: () -> TimeZone = TimeZone::getDefault,
    private val log: (String) -> Unit = {},
    private val serverTimeoutMs: Long = ORDERS_SERVER_TIMEOUT_MS
) {
    private var lines: Map<String, List<CartLine>> = emptyMap()

    /** The orders of the last load. */
    var last: List<PersonalizationOrder> = emptyList()
        private set

    /** A placed order of the cart: its id is the one `purchase` sent. */
    fun record(orderId: String, bought: List<CartLine>, placedAt: Long) {
        history.record(LocalOrder(orderId, placedAt, bought))
    }

    suspend fun load(): List<PersonalizationOrder> {
        val entries = entries().list
        lines = entries.associate { it.order.id to it.lines }
        last = entries.map { it.order }
        return last
    }

    /** The products of the same orders, newest first, for the reviews ([ShopReviews]); the last load stays as it is. */
    suspend fun products(): OrderedProducts {
        val entries = entries()
        return OrderedProducts(
            entries.list.flatMap { entry ->
                entry.order.items.distinctBy { it.id }.map { item ->
                    OrderedProduct(entry.order.id, item.id, item.name.toString(), item.imageUrl, entry.cancelled)
                }
            },
            complete = entries.complete
        )
    }

    /** The orders of a load; not [complete] — without the server's, which did not come. */
    private class Entries(val list: List<Entry>, val complete: Boolean)

    private suspend fun entries(): Entries {
        val placed = history.orders
        val local = placed.map { order -> Entry(order.toOrder(), order.lines, order.placedAt) }
        val byId = placed.associateBy { it.id }
        var complete = true
        val remote = server?.let { server ->
            try {
                val answer = withTimeoutOrNull(serverTimeoutMs) { server.orders() } ?: throw OrdersServerTimeout(serverTimeoutMs)
                answer.map { order -> order.filledFrom(byId[order.id]).toEntry() }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (local.isEmpty()) throw error
                log("orders: the server's orders did not come, the device's are shown: ${error.message}")
                complete = false
                null
            }
        }.orEmpty()
        val ids = remote.map { it.order.id }.toSet()
        // Newest first; an order without a date stays after those with one, in its place.
        val list = (remote + local.filterNot { it.order.id in ids })
            .withIndex()
            .sortedWith(compareByDescending<IndexedValue<Entry>> { it.value.time ?: Long.MIN_VALUE }.thenBy { it.index })
            .map { it.value }
        return Entries(list, complete)
    }

    /** An order of the last load, or one placed on the device (a restored screen before any load). */
    fun find(id: String): PersonalizationOrder? =
        last.firstOrNull { it.id == id } ?: history.orders.firstOrNull { it.id == id }?.toOrder()

    /** The lines of an order for "Repeat": those with a price; an unknown order has none. */
    fun linesOf(id: String): List<CartLine> =
        lines[id] ?: history.orders.firstOrNull { it.id == id }?.lines.orEmpty()

    private class Entry(
        val order: PersonalizationOrder,
        val lines: List<CartLine>,
        val time: Long?,
        val cancelled: Boolean = false
    )

    private fun LocalOrder.toOrder(): PersonalizationOrder {
        val units = lines.sumOf { it.quantity }
        val currency = lines.firstNotNullOfOrNull { it.product.currency?.takeIf(String::isNotEmpty) }
        val sum = formatSum(roundSum(lines.sumOf { it.product.price * it.quantity }), currency)
        return PersonalizationOrder(
            id = id,
            number = orderNumber(id),
            statusText = "Placed on ${dayOf(placedAt, zone())}",
            delivery = DEMO_DELIVERY,
            status = PersonalizationOrderCard.Status.INFO,
            finished = false,
            items = lines.map { line ->
                PersonalizationOrderItem(
                    id = line.id,
                    price = line.product.priceText,
                    name = line.product.name,
                    imageUrl = line.product.imageUrl,
                    quantity = line.quantity
                )
            },
            totals = PersonalizationOrderTotals(
                title = itemsText(units),
                rows = listOf(
                    PersonalizationOrderTotals.Row("Subtotal", sum),
                    PersonalizationOrderTotals.Row("Delivery", FREE_TEXT, note = "$DEMO_DELIVERY:", tone = Tone.SUCCESS)
                ),
                total = PersonalizationOrderTotals.Row(TO_PAY_TEXT, sum)
            )
        )
    }

    /**
     * The server's order with what it lacks taken from the device's copy of the same order: the date, the delivery
     * (the courier, free), the sum, the lines, and the name, the picture and the price of a line. What the server
     * has stays.
     */
    private fun ServerOrder.filledFrom(local: LocalOrder?): ServerOrder {
        if (local == null) return this
        val lines = local.lines.associateBy { it.id }
        return copy(
            date = date?.takeIf { orderTime(it, zone()) != null } ?: local.placedAt.toString(),
            deliveryType = deliveryType?.takeIf { it.isNotBlank() } ?: DEMO_DELIVERY,
            delivery = delivery ?: 0.0,
            value = value ?: roundSum(local.lines.sumOf { it.product.price * it.quantity }),
            items = if (items.isEmpty()) {
                local.lines.map { line ->
                    ServerOrderItem(line.id, line.product.name, line.product.imageUrl, priceOrNull(line.product.price), line.product.currency, line.quantity)
                }
            } else {
                items.map { item ->
                    val line = lines[item.id] ?: return@map item
                    item.copy(
                        name = item.name.ifEmpty { line.product.name },
                        imageUrl = item.imageUrl ?: line.product.imageUrl,
                        price = priceOrNull(item.price) ?: priceOrNull(line.product.price),
                        currency = item.currency ?: line.product.currency
                    )
                }
            }
        )
    }

    private fun ServerOrder.toEntry(): Entry {
        val time = orderTime(date, zone())
        val kind = orderKind(status)
        val currency = items.firstNotNullOfOrNull { it.currency }
        // A line without a price shows none and is not repeated.
        val priced = items.filter { priceOrNull(it.price) != null }
        val subtotal = if (priced.isNotEmpty()) priced.sumOf { (it.price ?: 0.0) * it.quantity } else value
        val deliveryName = deliveryType?.trim()?.takeIf { it.isNotEmpty() }?.let(::capitalized)
        val rows = listOfNotNull(
            subtotal?.let { PersonalizationOrderTotals.Row("Subtotal", formatSum(roundSum(it), currency)) },
            bonuses?.takeIf { it > 0 }?.let {
                PersonalizationOrderTotals.Row("Bonuses", "−" + formatSum(roundSum(it), null), tone = Tone.WARNING)
            },
            if (delivery != null || deliveryName != null) {
                val paid = delivery?.takeIf { it > 0 }?.let { formatSum(roundSum(it), currency) }
                PersonalizationOrderTotals.Row(
                    "Delivery",
                    paid ?: FREE_TEXT,
                    note = deliveryName?.let { "$it:" },
                    tone = if (paid == null) Tone.SUCCESS else Tone.NEUTRAL
                )
            } else {
                null
            }
        )
        val order = PersonalizationOrder(
            id = id,
            number = orderNumber(id),
            statusText = if (time != null) "${kind.word} on ${time.day}" else kind.word,
            delivery = deliveryName,
            status = kind.status,
            finished = kind.finished,
            items = items.map { item ->
                PersonalizationOrderItem(
                    id = item.id,
                    price = priceOrNull(item.price)?.let { formatSum(it, item.currency) } ?: "",
                    name = item.name,
                    imageUrl = item.imageUrl,
                    quantity = item.quantity
                )
            },
            totals = PersonalizationOrderTotals(
                title = itemsText(items.sumOf { it.quantity }),
                rows = rows,
                total = value?.let { PersonalizationOrderTotals.Row(if (kind.finished) PAID_TEXT else TO_PAY_TEXT, formatSum(roundSum(it), currency)) }
            )
        )
        val repeatable = priced.map { item ->
            val price = item.price ?: 0.0
            CartLine(
                CartProduct(
                    id = item.id,
                    name = item.name,
                    imageUrl = item.imageUrl,
                    price = price,
                    priceText = formatSum(price, item.currency),
                    currency = item.currency
                ),
                quantity = item.quantity.coerceIn(1, MAX_QUANTITY)
            )
        }
        return Entry(order, repeatable, time?.millis, cancelled = kind.word == CANCELLED_TEXT)
    }

    internal companion object {
        const val FREE_TEXT = "Free"
        const val PAID_TEXT = "Paid"
        const val TO_PAY_TEXT = "To pay"

        fun itemsText(units: Int): String = if (units == 1) "1 item" else "$units items"
    }
}

private const val CANCELLED_TEXT = "Cancelled"

/** What a status of the server means on the orders screen: the tab, the colour and the word before the date. */
internal data class OrderKind(val finished: Boolean, val status: PersonalizationOrderCard.Status, val word: String)

/**
 * delivered / completed / received — a finished order, green, "Received"; cancel… — finished, orange (warning, as
 * in the mock-up), "Cancelled"; new / created or none — current, blue, "Placed"; any other — current, blue, the
 * status itself ("Shipped").
 */
internal fun orderKind(status: String?): OrderKind {
    val value = status?.trim().orEmpty()
    val key = value.lowercase(Locale.ROOT)
    return when {
        key in setOf("delivered", "completed", "received") -> OrderKind(true, PersonalizationOrderCard.Status.SUCCESS, "Received")
        key.startsWith("cancel") -> OrderKind(true, PersonalizationOrderCard.Status.WARNING, CANCELLED_TEXT)
        value.isEmpty() || key in setOf("new", "created") -> OrderKind(false, PersonalizationOrderCard.Status.INFO, "Placed")
        else -> OrderKind(false, PersonalizationOrderCard.Status.INFO, capitalized(value.replace('_', ' ')))
    }
}

/** When an order was placed: the instant (for the order of the list) and its day as the screen shows it. */
internal data class OrderTime(val millis: Long, val day: String)

private val ISO_DATE = Regex("""^(\d{4})-(\d{2})-(\d{2})(?:[T ](\d{2}):(\d{2})(?::(\d{2}))?(?:\.\d+)?)?\s*(Z|[+-]\d{2}:?\d{2})?""")

/**
 * The date of a server order: `2026-09-30`, `2026-09-30T12:00:00+03:00` (the day as written, the instant with its
 * offset; none — UTC) or epoch seconds / milliseconds (the day in [zone]). `null` — no date, or none of these.
 */
internal fun orderTime(date: String?, zone: TimeZone): OrderTime? {
    val text = date?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    ISO_DATE.find(text)?.let { match ->
        val (year, month, day) = match.destructured.toList().take(3).map(String::toInt)
        if (month !in 1..12 || day !in 1..31) return null
        val values = match.groupValues
        val calendar = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.US).apply {
            clear()
            set(year, month - 1, day, values[4].toIntOrNull() ?: 0, values[5].toIntOrNull() ?: 0, values[6].toIntOrNull() ?: 0)
        }
        val offset = values[7].takeIf { it.isNotEmpty() && it != "Z" }?.let { zoneOffset ->
            val sign = if (zoneOffset.startsWith("-")) -1 else 1
            val digits = zoneOffset.drop(1).replace(":", "")
            sign * (digits.take(2).toInt() * 60 + digits.drop(2).toInt()) * 60_000L
        } ?: 0L
        return OrderTime(calendar.timeInMillis - offset, dayText(month, day))
    }
    val number = text.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 } ?: return null
    val millis = if (number < 1e11) (number * 1000).toLong() else number.toLong()
    return OrderTime(millis, dayOf(millis, zone))
}

/** The day of [millis] in [zone], as the orders screen shows it: "September 30". */
internal fun dayOf(millis: Long, zone: TimeZone): String {
    val calendar = Calendar.getInstance(zone, Locale.US).apply { timeInMillis = millis }
    return dayText(calendar.get(Calendar.MONTH) + 1, calendar.get(Calendar.DAY_OF_MONTH))
}

private fun dayText(month: Int, day: Int): String = "${DateFormatSymbols(Locale.US).months[month - 1]} $day"

private fun capitalized(text: String): String = text.replaceFirstChar { it.titlecase(Locale.US) }

/**
 * Orders (Figma, page PersonalAccount: Orders): the kit's orders screen, its loader the shop's backend
 * ([ShopOrders]). A card opens the order's details, a product its page, "Place an order" of no orders goes back to
 * Home. No "Rate products" on the cards: the reviews are a screen of their own, from Account. It reports its own code
 * `orders`.
 */
internal class ShopOrdersList(private val shop: DemoShop) : ShopScreen {

    private val screen = PersonalizationOrdersScreen(shop.context).apply {
        shopId = shop.shopId
        loader = { shop.orders.load() }
        onBack = { shop.close() }
        onOrderClick = { order -> shop.open(ShopRoute.Order(order.id)) }
        onProductClick = { _, item -> shop.open(ShopRoute.Product(item.id)) }
        onStartShopping = { shop.home() }
        onError = { error -> Log.w(TAG, "orders: ${error.message}") }
    }

    override val view: View = FrameLayout(shop.context).apply {
        setBackgroundColor(context.pageBackground())
        addView(screen, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        // The Header above takes the status bar; the screen keeps clear of the navigation bar.
        onSystemBars { _, bottom -> setPadding(0, 0, 0, bottom) }
    }

    private companion object {
        const val TAG = "ShopOrders"
    }
}

/**
 * An order's details (Figma, page PersonalAccount: Order details): the kit's order screen with the order of the
 * last list. "Repeat" puts the order's lines into the cart and opens it; no "Return" and no "Cancel" — the demo
 * has no API for them. A product opens its page. It reports its own code `order`.
 */
internal class ShopOrderDetails(private val shop: DemoShop, route: ShopRoute.Order) : ShopScreen {

    private val screen = PersonalizationOrderScreen(shop.context).apply {
        shopId = shop.shopId
        order = shop.orders.find(route.id)
        onBack = { shop.close() }
        onProductClick = { _, item -> shop.open(ShopRoute.Product(item.id)) }
        onRepeat = { order -> shop.repeat(this, order.id) }
    }

    override val view: View = FrameLayout(shop.context).apply {
        setBackgroundColor(context.pageBackground())
        addView(screen, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        onSystemBars { _, bottom -> setPadding(0, 0, 0, bottom) }
    }
}
