package com.personalization.demo.shop

import com.google.gson.Gson
import com.personalization.api.responses.orders.Order
import com.personalization.ui.components.PersonalizationOrderCard.Status
import com.personalization.ui.components.PersonalizationOrderTotals.Row
import com.personalization.ui.components.PersonalizationOrderTotals.Tone
import com.personalization.ui.widgets.PersonalizationOrderItem
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.TimeZone
import kotlin.coroutines.resume

/**
 * The shop's orders on fakes: the device's history (record, read back, forget), the server's orders mapped for the
 * kit's screens, the two merged by id (the device's copy filling what the server lacks), the short numbers, the
 * tones of the totals, the failures of the server, and "Repeat" putting the lines into the cart.
 */
class ShopOrdersTest {

    private val utc = TimeZone.getTimeZone("UTC")
    private val storage = MemoryStorage()
    private val logs = mutableListOf<String>()

    /** 2026-12-17 10:00 UTC. */
    private val placedAt = 1_797_501_600_000L

    private fun history() = OrderHistory(storage, log = { logs += it })

    private fun orders(server: OrdersServer? = null, history: OrderHistory = history()) =
        ShopOrders(history, server, zone = { utc }, log = { logs += it })

    private class FakeOrdersServer(private val answer: () -> List<ServerOrder>) : OrdersServer {
        var asked = 0
        override suspend fun orders(): List<ServerOrder> {
            asked++
            return answer()
        }
    }

    /** A server that answers through a callback, as the SDK does, when the test calls [answer]. */
    private class CallbackOrdersServer : OrdersServer {
        var answer: ((List<ServerOrder>) -> Unit)? = null
        override suspend fun orders(): List<ServerOrder> = suspendCancellableCoroutine { continuation ->
            answer = { orders -> continuation.resume(orders) }
        }
    }

    /** An order of `orders/by_user` as the SDK reads it. */
    private fun apiOrder(json: String): Order = Gson().fromJson(json, Order::class.java)

    private val lines = listOf(
        CartLine(product("p1", 1000.0), quantity = 2),
        CartLine(product("p2", 250.5), quantity = 1, selected = false)
    )

    private val received = ServerOrder(
        id = "345",
        date = "2026-09-30T12:00:00+03:00",
        status = "delivered",
        deliveryType = "courier",
        value = 1250.0,
        bonuses = 500.0,
        delivery = 250.0,
        items = listOf(
            ServerOrderItem("s1", "Sneakers", "https://shop.test/s1.jpg", 1500.0, "₽", 1),
            ServerOrderItem("s2", "Bottle", null, 250.0, "₽", 2)
        )
    )

    // --- The device's history -----------------------------------------------------------------------

    @Test
    fun `a placed order is kept, read back at the next launch, newest first`() {
        val history = history()
        history.record(LocalOrder("demo-1", placedAt, lines))
        history.record(LocalOrder("demo-2", placedAt + 1, lines.take(1)))

        val again = history()
        assertEquals(listOf("demo-2", "demo-1"), again.orders.map { it.id })
        assertEquals(lines, again.orders[1].lines)
        assertEquals(placedAt, again.orders[1].placedAt)
    }

    @Test
    fun `an order of the same id replaces the old one, an empty one is not kept`() {
        val history = history()
        history.record(LocalOrder("demo-1", placedAt, lines))
        history.record(LocalOrder("demo-1", placedAt + 5, lines.take(1)))
        history.record(LocalOrder("demo-3", placedAt, emptyList()))
        history.record(LocalOrder("", placedAt, lines))
        assertEquals(listOf("demo-1"), history().orders.map { it.id })
        assertEquals(1, history().orders.single().lines.size)
    }

    @Test
    fun `forgetting the history wipes it from the device`() {
        val history = history()
        history.record(LocalOrder("demo-1", placedAt, lines))
        history.clear()
        assertTrue(history.orders.isEmpty())
        assertNull(storage.values[OrderHistory.KEY])
        assertTrue(history().orders.isEmpty())
    }

    @Test
    fun `a stored value that does not parse is dropped, a broken order alone too`() {
        storage.values[OrderHistory.KEY] = "{not json"
        assertTrue(history().orders.isEmpty())
        assertTrue(logs.single().contains("does not parse"))

        storage.values[OrderHistory.KEY] = OrderHistory.toJson(listOf(LocalOrder("demo-1", placedAt, lines)))
            .replace("[{", "[{\"id\":5,\"placed_at\":1,\"lines\":[]},{")
        assertEquals(listOf("demo-1"), history().orders.map { it.id })
    }

    @Test
    fun `a history that cannot be read is not written over this session, a broken value is`() {
        storage.values[OrderHistory.KEY] = OrderHistory.toJson(listOf(LocalOrder("demo-1", placedAt, lines)))
        val failing = object : ShopStorage by storage {
            override fun read(key: String): String? = throw IllegalStateException("the disk")
        }
        val history = OrderHistory(failing, log = { logs += it })
        assertTrue(history.orders.isEmpty())
        val shop = orders(history = history)
        shop.record("demo-2", lines, placedAt + 1)
        assertEquals(listOf("demo-2"), history.orders.map { it.id })
        assertEquals("the device's history stays as it was", listOf("demo-1"), history().orders.map { it.id })
        assertTrue(logs.single().contains("cannot be read"))

        // A value that is not a string is broken, not unread: it is dropped and written over.
        val notString = object : ShopStorage by storage {
            override fun read(key: String): String? = throw ClassCastException("not a string")
        }
        OrderHistory(notString).record(LocalOrder("demo-3", placedAt, lines))
        assertEquals(listOf("demo-3"), history().orders.map { it.id })
    }

    @Test
    fun `a device order — placed, current, by courier, to pay`() = runBlocking {
        val history = history().apply { record(LocalOrder("demo-1", placedAt, lines)) }
        val order = orders(history = history).load().single()

        assertEquals("demo-1", order.id)
        assertEquals("demo-1", order.number)
        assertEquals("Placed on December 17", order.statusText)
        assertEquals("Courier", order.delivery)
        assertEquals(Status.INFO, order.status)
        assertFalse(order.finished)
        assertEquals(
            listOf(
                PersonalizationOrderItem("p1", formatSum(1000.0, "₽"), "Product p1", "https://example.test/p1.jpg", 2),
                PersonalizationOrderItem("p2", formatSum(250.5, "₽"), "Product p2", "https://example.test/p2.jpg", 1)
            ),
            order.items
        )
        val totals = order.totals!!
        assertEquals("3 items", totals.title)
        assertEquals(
            listOf(Row("Subtotal", formatSum(2250.5, "₽")), Row("Delivery", "Free", note = "Courier:", tone = Tone.SUCCESS)),
            totals.rows
        )
        assertEquals(Row("To pay", formatSum(2250.5, "₽")), totals.total)
    }

    // --- The server's orders ------------------------------------------------------------------------

    @Test
    fun `a received order of the server — finished, green, its totals`() = runBlocking {
        val order = orders(FakeOrdersServer { listOf(received) }).load().single()

        assertEquals("Received on September 30", order.statusText)
        assertEquals("345", order.number)
        assertEquals("Courier", order.delivery)
        assertEquals(Status.SUCCESS, order.status)
        assertTrue(order.finished)
        assertEquals(listOf("1 500 ₽", "250 ₽"), order.items.map { it.price.toString().replace(NBSP, ' ') })
        assertEquals(listOf(1, 2), order.items.map { it.quantity })
        val totals = order.totals!!
        assertEquals("3 items", totals.title)
        assertEquals(
            listOf("Subtotal" to "2 000 ₽", "Bonuses" to "−500", "Delivery" to "250 ₽"),
            totals.rows.map { it.label to it.value.toString().replace(NBSP, ' ') }
        )
        assertEquals("Courier:", totals.rows[2].note)
        assertEquals(listOf(Tone.NEUTRAL, Tone.WARNING, Tone.NEUTRAL), totals.rows.map { it.tone })
        assertEquals("Paid" to "1 250 ₽", totals.total!!.let { it.label to it.value.toString().replace(NBSP, ' ') })
    }

    @Test
    fun `the statuses of the server — received, cancelled as a warning, new and created Placed, others with the status`() {
        assertEquals(OrderKind(true, Status.SUCCESS, "Received"), orderKind("Completed"))
        assertEquals(OrderKind(true, Status.SUCCESS, "Received"), orderKind("received"))
        assertEquals(OrderKind(true, Status.SUCCESS, "Received"), orderKind("delivered"))
        assertEquals(OrderKind(true, Status.WARNING, "Cancelled"), orderKind("cancelled_by_shop"))
        assertEquals(OrderKind(false, Status.INFO, "Placed"), orderKind("new"))
        assertEquals(OrderKind(false, Status.INFO, "Placed"), orderKind("Created"))
        assertEquals(OrderKind(false, Status.INFO, "Ready for pickup"), orderKind("ready_for_pickup"))
        assertEquals(OrderKind(false, Status.INFO, "Placed"), orderKind(" "))
        assertEquals(OrderKind(false, Status.INFO, "Placed"), orderKind(null))
    }

    @Test
    fun `a current order of the server — to pay, free delivery, no date`() = runBlocking {
        val order = orders(FakeOrdersServer {
            listOf(ServerOrder(id = "9", status = "created", value = 99.0, delivery = 0.0, items = listOf(ServerOrderItem("x", "X", null, 99.0, null, 1))))
        }).load().single()
        assertEquals("Placed", order.statusText)
        assertFalse(order.finished)
        assertNull(order.delivery)
        assertEquals(Row("Delivery", "Free", tone = Tone.SUCCESS), order.totals!!.rows.last())
        assertEquals("To pay", order.totals!!.total!!.label)
        assertEquals("1 item", order.totals!!.title)
    }

    @Test
    fun `the dates of the server — a day, a time with its offset, epoch seconds and milliseconds`() {
        assertEquals("September 30", orderTime("2026-09-30", utc)?.day)
        val evening = orderTime("2026-09-30T23:30:00-02:00", utc)!!
        assertEquals("September 30", evening.day)
        assertEquals(orderTime("2026-10-01T01:30:00Z", utc)!!.millis, evening.millis)
        assertEquals("December 17", orderTime((placedAt / 1000).toString(), utc)?.day)
        assertEquals("December 17", orderTime(placedAt.toString(), utc)?.day)
        assertNull(orderTime("yesterday", utc))
        assertNull(orderTime(null, utc))
    }

    // --- Merged ----------------------------------------------------------------------------------------

    @Test
    fun `the server's order wins over the device's of the same id, the device's alone stay, newest first`() = runBlocking {
        val history = history().apply {
            record(LocalOrder("demo-old", 1_000L, lines))
            record(LocalOrder("345", placedAt, lines))
            record(LocalOrder("demo-new", placedAt + 60_000, lines))
        }
        val result = orders(FakeOrdersServer { listOf(received) }, history).load()
        assertEquals(listOf("demo-new", "345", "demo-old"), result.map { it.id })
        assertEquals("Received on September 30", result[1].statusText)
    }

    @Test
    fun `what the server lacks comes from the device's copy — the courier, the Delivery row, the date, the pictures`() = runBlocking {
        val id = "demo-1797520541858"
        val history = history().apply { record(LocalOrder(id, placedAt, lines)) }
        val bare = ServerOrder(
            id = id,
            status = "new",
            value = 2250.5,
            items = listOf(ServerOrderItem("p1", "", null, 1000.0, null, 2), ServerOrderItem("p2", "Server name", null, 250.5, "₽", 1))
        )
        val order = orders(FakeOrdersServer { listOf(bare) }, history).load().single()

        assertEquals("541858", order.number)
        assertEquals("Placed on December 17", order.statusText)
        assertEquals(Status.INFO, order.status)
        assertEquals("Courier", order.delivery)
        assertEquals(Row("Delivery", "Free", note = "Courier:", tone = Tone.SUCCESS), order.totals!!.rows.last())
        assertEquals(listOf("Product p1", "Server name"), order.items.map { it.name.toString() })
        assertEquals(listOf("https://example.test/p1.jpg", "https://example.test/p2.jpg"), order.items.map { it.imageUrl })
        assertEquals("To pay", order.totals!!.total!!.label)

        // What the server has stays its own: a paid delivery of another kind, its date.
        val own = orders(
            FakeOrdersServer { listOf(bare.copy(date = "2026-12-20", deliveryType = "pickup", delivery = 150.0)) },
            history
        ).load().single()
        assertEquals("Placed on December 20", own.statusText)
        assertEquals("Pickup", own.delivery)
        assertEquals(Tone.NEUTRAL, own.totals!!.rows.last().tone)
        assertEquals("Pickup:", own.totals!!.rows.last().note)
    }

    @Test
    fun `a server order without lines takes the device's lines, their sum and the date`() = runBlocking {
        val history = history().apply { record(LocalOrder("demo-2", placedAt, lines)) }
        val orders = orders(FakeOrdersServer { listOf(ServerOrder(id = "demo-2", status = "created")) }, history)
        val order = orders.load().single()
        assertEquals(listOf("p1" to 2, "p2" to 1), order.items.map { it.id to it.quantity })
        assertEquals("Placed on December 17", order.statusText)
        assertEquals(formatSum(2250.5, "₽"), order.totals!!.total!!.value)
        assertEquals(listOf("p1" to 2, "p2" to 1), orders.linesOf("demo-2").map { it.id to it.quantity })
    }

    @Test
    fun `the number of an order is the last six characters of its id`() {
        assertEquals("541858", orderNumber("demo-1797520541858"))
        assertEquals("345", orderNumber("345"))
    }

    @Test
    fun `a failed server with orders on the device shows those and logs`() = runBlocking {
        val history = history().apply { record(LocalOrder("demo-1", placedAt, lines)) }
        val result = orders(FakeOrdersServer { throw OrdersServerError(500) }, history).load()
        assertEquals(listOf("demo-1"), result.map { it.id })
        assertTrue(logs.single().contains("orders/by_user failed (500)"))
    }

    @Test
    fun `a server that does not answer in time — the device's orders, its late answer dropped until the next load`() = runBlocking {
        withTimeout(5_000) {
            val history = history().apply { record(LocalOrder("demo-1", placedAt, lines)) }
            val server = CallbackOrdersServer()
            val orders = ShopOrders(history, server, zone = { utc }, log = { logs += it }, serverTimeoutMs = 200)
            assertEquals(listOf("demo-1"), orders.load().map { it.id })
            assertTrue(logs.single(), logs.single().contains("did not answer"))

            server.answer!!(listOf(received))
            assertEquals(listOf("demo-1"), orders.last.map { it.id })

            val next = async { orders.load() }
            yield()
            server.answer!!(listOf(received))
            assertEquals(listOf("demo-1", "345"), next.await().map { it.id })
        }
    }

    @Test
    fun `a server that does not answer in time with nothing on the device is the screen's error`() = runBlocking {
        withTimeout(5_000) {
            try {
                ShopOrders(history(), CallbackOrdersServer(), serverTimeoutMs = 50).load()
                fail("the timeout did not reach the screen")
            } catch (error: OrdersServerTimeout) {
                assertEquals(50L, error.timeoutMs)
            }
        }
    }

    @Test
    fun `a failed server with nothing on the device is the screen's error`() = runBlocking {
        try {
            orders(FakeOrdersServer { throw OrdersServerError(403) }).load()
            fail("the failure did not reach the screen")
        } catch (error: OrdersServerError) {
            assertEquals(403, error.code)
        }
    }

    @Test
    fun `without the secret the server is not asked`() = runBlocking {
        assertTrue(orders(server = null).load().isEmpty())
        assertNull(shopSecretOrNull(SHOP_SECRET_PLACEHOLDER))
        assertNull(shopSecretOrNull(" "))
        assertNull(shopSecretOrNull(null))
        assertEquals("abc", shopSecretOrNull(" abc "))
    }

    @Test
    fun `an order is found after the load, or on the device before any`() = runBlocking {
        val history = history().apply { record(LocalOrder("demo-1", placedAt, lines)) }
        val orders = orders(FakeOrdersServer { listOf(received) }, history)
        assertEquals("Placed on December 17", orders.find("demo-1")?.statusText)
        assertNull(orders.find("345"))
        orders.load()
        assertEquals("Received on September 30", orders.find("345")?.statusText)
        assertNull(orders.find("nope"))
    }

    // --- An order of the API as the demo reads it -----------------------------------------------------

    @Test
    fun `a line's price — its own, else the product's, none when neither is above zero`() {
        val order = apiOrder(
            """{"id":"345","order_status":"delivered","value":"2400","items":[
                {"amount":2,"price":"1500","item":{"id":"a","name":"A","price":900.0,"currency":"₽"}},
                {"amount":1,"item":{"id":"b","name":"B","price":700.0}},
                {"amount":1,"price":"0","item":{"id":"c","name":"C","price":300.0}},
                {"amount":1,"price":"1 500","item":{"id":"d","name":"D"}},
                {"amount":1,"item":{"id":"e","name":"E"}},
                {"amount":1,"price":"-5","item":{"id":"f","name":"F","price":0}},
                {"amount":0,"price":"10","item":{"id":"g"}},
                {"amount":1,"price":"10","item":{"name":"no id"}}
            ]}"""
        ).toServerOrder()!!
        assertEquals("345", order.id)
        assertEquals(listOf("a", "b", "c", "d", "e", "f", "g"), order.items.map { it.id })
        assertEquals(listOf(1500.0, 700.0, 300.0, null, null, null, 10.0), order.items.map { it.price })
        assertEquals(listOf(2, 1, 1, 1, 1, 1, 1), order.items.map { it.quantity })
        assertEquals("₽", order.items[0].currency)
        assertNull(order.items[1].currency)
        assertEquals("", order.items[6].name)
        assertEquals("delivered", order.status)
        assertEquals(2400.0, order.value!!, 0.0)
        assertNull(apiOrder("""{"items":[]}""").toServerOrder())
    }

    @Test
    fun `a server line without a price takes the device's, with neither it has no price and Repeat skips it`() = runBlocking {
        val api = apiOrder(
            """{"id":"demo-7","order_status":"new","value":"2000","items":[
                {"amount":2,"item":{"id":"p1","name":"Product p1"}},
                {"amount":1,"price":"0","item":{"id":"gift","name":"Gift"}}
            ]}"""
        ).toServerOrder()!!
        val history = history().apply { record(LocalOrder("demo-7", placedAt, lines)) }
        val orders = orders(FakeOrdersServer { listOf(api) }, history)
        val order = orders.load().single()

        assertEquals(listOf(formatSum(1000.0, "₽"), ""), order.items.map { it.price.toString() })
        assertTrue(order.items.none { it.price.toString().startsWith("0") })
        assertEquals(listOf("p1" to 1000.0), orders.linesOf("demo-7").map { it.id to it.product.price })
        assertEquals(formatSum(2000.0, "₽"), order.totals!!.rows.first().value)
    }

    // --- Repeat ---------------------------------------------------------------------------------------

    @Test
    fun `the lines of an order for Repeat — the device's as kept, the server's with a price`() = runBlocking {
        val history = history().apply { record(LocalOrder("demo-1", placedAt, lines)) }
        val server = FakeOrdersServer {
            listOf(received.copy(items = received.items + ServerOrderItem("free", "No price", null, null, null, 1)))
        }
        val orders = orders(server, history)
        assertEquals(lines, orders.linesOf("demo-1"))
        orders.load()
        assertEquals(listOf("s1" to 1, "s2" to 2), orders.linesOf("345").map { it.id to it.quantity })
        assertEquals(1500.0, orders.linesOf("345")[0].product.price, 0.0)
        assertTrue(orders.linesOf("nope").isEmpty())
    }

    @Test
    fun `Repeat puts new lines with their quantity and adds to lines already there`() {
        val events = FakeEvents()
        val cart = CartStore(MemoryStorage(), events)
        cart.add(product("p1", 1000.0))
        cart.setSelected("p1", false)
        events.sent.clear()

        assertTrue(cart.repeat(lines))
        assertEquals(listOf("p1" to 3, "p2" to 1), cart.lines.map { it.id to it.quantity })
        assertTrue(cart.lines.all { it.selected })
        assertEquals(listOf("addToCart p2 1 250.5", "syncCart p1x3@1000.0,p2x1@250.5"), events.sent)
    }

    @Test
    fun `Repeat of new lines only sends their adds, nothing to repeat is false`() {
        val events = FakeEvents()
        val cart = CartStore(MemoryStorage(), events)
        assertTrue(cart.repeat(listOf(CartLine(product("p1", 10.0), quantity = 2))))
        assertEquals(listOf("addToCart p1 2 10.0"), events.sent)

        events.sent.clear()
        assertFalse(cart.repeat(emptyList()))
        assertFalse(cart.repeat(listOf(CartLine(product("", 10.0)), CartLine(product("p9", Double.NaN)))))
        assertTrue(events.sent.isEmpty())
    }

    @Test
    fun `Repeat stops at the largest quantity`() {
        val cart = CartStore(MemoryStorage(), FakeEvents())
        cart.repeat(listOf(CartLine(product("p1", 10.0), quantity = MAX_QUANTITY)))
        cart.repeat(listOf(CartLine(product("p1", 10.0), quantity = 5)))
        assertEquals(MAX_QUANTITY, cart.lines.single().quantity)
    }

    @Test
    fun `the products of the orders for the reviews — once per order, a cancelled one marked, the last load stays`() = runBlocking {
        fun line(id: String, name: String = "Name $id") = ServerOrderItem(id, name, "https://example.test/$id.jpg", 10.0, null, 1)
        val orders = orders(
            FakeOrdersServer {
                listOf(
                    ServerOrder("new", date = "2026-12-02", status = "delivered", items = listOf(line("a"), line("a"), line("b", ""))),
                    ServerOrder("old", date = "2026-12-01", status = "canceled", items = listOf(line("a")))
                )
            },
            OrderHistory(MemoryStorage())
        )
        assertEquals(
            listOf(
                OrderedProduct("new", "a", "Name a", "https://example.test/a.jpg"),
                OrderedProduct("new", "b", "", "https://example.test/b.jpg"),
                OrderedProduct("old", "a", "Name a", "https://example.test/a.jpg", cancelled = true)
            ),
            orders.products().also { assertTrue(it.complete) }.products
        )
        assertTrue(orders.last.isEmpty())
    }

    @Test
    fun `the products without the server's orders are told to be not all, Orders shows the device's as before`() = runBlocking {
        val history = history()
        history.record(LocalOrder("demo-1", placedAt, lines))
        assertTrue("no server — all", orders(null, history).products().complete)
        val failed = orders(FakeOrdersServer { throw OrdersServerError(500) }, history)
        val products = failed.products()
        assertFalse(products.complete)
        assertEquals(listOf("p1", "p2"), products.products.map { it.product })
        assertEquals(listOf("demo-1"), failed.load().map { it.id })
    }
}
