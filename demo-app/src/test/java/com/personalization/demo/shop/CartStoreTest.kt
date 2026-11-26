package com.personalization.demo.shop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The demo's cart and favorites: lines, sums, persistence, the events of each action, the restore. */
class CartStoreTest {

    private class MemoryStorage : ShopStorage {
        val values = mutableMapOf<String, String>()
        override fun read(key: String): String? = values[key]
        override fun write(key: String, value: String) {
            values[key] = value
        }
    }

    /** Every event as a line of text, in the order they went out. */
    private class FakeEvents : ShopEvents {
        val sent = mutableListOf<String>()
        override fun addToCart(id: String, quantity: Int, price: Double) {
            sent += "addToCart $id $quantity $price"
        }

        override fun syncCart(lines: List<CartLine>) {
            sent += "syncCart " + lines.joinToString(",") { "${it.id}x${it.quantity}@${it.product.price}" }
        }

        override fun removeFromCart(id: String) {
            sent += "removeFromCart $id"
        }

        override fun purchase(orderId: String, lines: List<CartLine>, sum: Double) {
            sent += "purchase $orderId " + lines.joinToString(",") { "${it.id}x${it.quantity}@${it.product.price}" } + " = $sum"
        }

        override fun addToFavorites(id: String) {
            sent += "addToFavorites $id"
        }

        override fun removeFromFavorites(id: String) {
            sent += "removeFromFavorites $id"
        }
    }

    private val storage = MemoryStorage()
    private val events = FakeEvents()

    private fun store() = CartStore(storage, events, clock = { 1700000000000L })

    private fun product(id: String, price: Double, oldPrice: Double? = null) = CartProduct(
        id = id,
        name = "Product $id",
        imageUrl = "https://example.test/$id.jpg",
        price = price,
        priceText = formatSum(price, "₽"),
        oldPrice = oldPrice,
        oldPriceText = oldPrice?.let { formatSum(it, "₽") },
        currency = "₽"
    )

    @Test
    fun `a new product is a ticked line of 1 and sends addToCart`() {
        val cart = store()
        cart.add(product("a", 100.0))
        assertEquals(listOf(CartLine(product("a", 100.0), 1, true)), cart.lines)
        assertEquals(listOf("addToCart a 1 100.0"), events.sent)
    }

    @Test
    fun `the same product again adds 1 and sends the whole cart`() {
        val cart = store()
        cart.add(product("a", 100.0))
        cart.add(product("b", 50.0))
        cart.add(product("a", 100.0))
        assertEquals(listOf(2, 1), cart.lines.map { it.quantity })
        assertEquals("syncCart ax2@100.0,bx1@50.0", events.sent.last())
        assertEquals(3, cart.units)
    }

    @Test
    fun `a quantity is at least 1 and sends the whole cart`() {
        val cart = store()
        cart.add(product("a", 100.0))
        cart.setQuantity("a", 5)
        assertEquals(5, cart.lines.single().quantity)
        assertEquals("syncCart ax5@100.0", events.sent.last())
        cart.setQuantity("a", 0)
        assertEquals(1, cart.lines.single().quantity)
        val count = events.sent.size
        cart.setQuantity("a", 1)
        assertEquals("the same quantity sends nothing", count, events.sent.size)
    }

    @Test
    fun `the trash of a row removes the line and sends removeFromCart`() {
        val cart = store()
        cart.add(product("a", 100.0))
        cart.add(product("b", 50.0))
        cart.remove("a")
        assertEquals(listOf("b"), cart.lines.map { it.id })
        assertEquals("removeFromCart a", events.sent.last())
    }

    @Test
    fun `removing the selected lines sends what is left, an empty list at the end`() {
        val cart = store()
        cart.add(product("a", 100.0))
        cart.add(product("b", 50.0))
        cart.setSelected("b", false)
        cart.removeSelected()
        assertEquals(listOf("b"), cart.lines.map { it.id })
        assertEquals("syncCart bx1@50.0", events.sent.last())
        cart.setSelected("b", true)
        cart.removeSelected()
        assertTrue(cart.lines.isEmpty())
        assertEquals("syncCart ", events.sent.last())
    }

    @Test
    fun `select all — all, some, none, and a tap takes all off or puts all on`() {
        val cart = store()
        assertEquals(Selection.NONE, cart.selection)
        cart.add(product("a", 100.0))
        cart.add(product("b", 50.0))
        assertEquals(Selection.ALL, cart.selection)
        cart.toggleAll()
        assertEquals(Selection.NONE, cart.selection)
        cart.setSelected("a", true)
        assertEquals(Selection.SOME, cart.selection)
        cart.toggleAll()
        assertEquals(Selection.ALL, cart.selection)
        assertEquals("ticking sends no events", listOf("addToCart a 1 100.0", "addToCart b 1 50.0"), events.sent)
    }

    @Test
    fun `totals, old totals and units of the ticked lines`() {
        val cart = store()
        cart.add(product("a", 100.0, oldPrice = 150.0))
        cart.add(product("b", 50.0))
        cart.setQuantity("a", 2)
        assertEquals(250.0, cart.selectedTotal, 0.0)
        assertEquals(350.0, cart.selectedOldTotal, 0.0)
        assertEquals(3, cart.selectedUnits)
        cart.setSelected("a", false)
        assertEquals(50.0, cart.selectedTotal, 0.0)
        assertEquals("no old price — the price counts", 50.0, cart.selectedOldTotal, 0.0)
        assertEquals(1, cart.selectedUnits)
        assertEquals("every unit counts for the badge", 3, cart.units)
        assertEquals("₽", cart.currency)
    }

    @Test
    fun `the cart comes back at the next launch, a corrupt value is an empty cart`() {
        val cart = store()
        cart.add(product("a", 100.0, oldPrice = 150.0))
        cart.add(CartProduct("b", "Product b", null, 50.5, "50.5"))
        cart.setSelected("b", false)
        cart.setQuantity("a", 3)
        assertEquals(cart.lines, store().lines)
        storage.values[CartStore.KEY] = "{not json"
        assertTrue(store().lines.isEmpty())
        storage.values[CartStore.KEY] = """[{"id":"x"}]"""
        assertTrue(store().lines.isEmpty())
    }

    @Test
    fun `listeners hear every change`() {
        val cart = store()
        var heard = 0
        val listener = { heard++; Unit }
        cart.addListener(listener)
        cart.add(product("a", 100.0))
        cart.setSelected("a", false)
        cart.remove("a")
        assertEquals(3, heard)
        cart.removeListener(listener)
        cart.add(product("a", 100.0))
        assertEquals(3, heard)
    }

    @Test
    fun `a purchase sends the bought lines and their sum, then what is left`() {
        val cart = store()
        cart.add(product("a", 100.0))
        cart.add(product("b", 50.0))
        cart.setQuantity("a", 2)
        events.sent.clear()
        val order = cart.purchase(listOf("a"))
        assertEquals("demo-1700000000000", order)
        assertEquals(
            listOf("purchase demo-1700000000000 ax2@100.0 = 200.0", "syncCart bx1@50.0"),
            events.sent
        )
        assertEquals(listOf("b"), cart.lines.map { it.id })
        cart.purchase(listOf("b"))
        assertEquals("syncCart ", events.sent.last())
        assertNull("nothing to buy — no order", cart.purchase(listOf("b")))
    }

    private class FakeServer(
        private val items: List<Pair<String, Int>>?,
        private val products: Map<String, CartProduct?>
    ) : CartServer {
        val asked = mutableListOf<String>()
        override fun items(done: (List<Pair<String, Int>>?) -> Unit) = done(items)
        override fun product(id: String, done: (CartProduct?) -> Unit) {
            asked += id
            done(products[id])
        }
    }

    @Test
    fun `an empty cart is restored from the server without events, missing products skipped`() {
        val cart = store()
        val server = FakeServer(
            items = listOf("a" to 2, "gone" to 1, "b" to 0),
            products = mapOf("a" to product("a", 100.0), "b" to product("b", 50.0), "gone" to null)
        )
        var done = false
        cart.restore(server) { done = true }
        assertTrue(done)
        assertEquals(listOf("a" to 2, "b" to 1), cart.lines.map { it.id to it.quantity })
        assertTrue(cart.lines.all { it.selected })
        assertTrue("no events for a restore", events.sent.isEmpty())
        assertEquals(cart.lines, store().lines)
    }

    @Test
    fun `a stored cart is not restored, a failed server cart changes nothing`() {
        val cart = store()
        cart.add(product("a", 100.0))
        val server = FakeServer(listOf("b" to 1), mapOf("b" to product("b", 50.0)))
        cart.restore(server)
        assertEquals(listOf("a"), cart.lines.map { it.id })
        assertTrue(server.asked.isEmpty())

        storage.values.clear()
        val empty = store()
        empty.restore(FakeServer(null, emptyMap()))
        assertTrue(empty.lines.isEmpty())
    }

    @Test
    fun `favorites are kept and send wish events`() {
        val favorites = FavoritesStore(storage, events)
        favorites.set("a", true)
        favorites.set("a", true)
        favorites.set("b", true)
        favorites.set("a", false)
        assertEquals(listOf("addToFavorites a", "addToFavorites b", "removeFromFavorites a"), events.sent)
        assertEquals(setOf("b"), FavoritesStore(storage, events).ids)
        storage.values[FavoritesStore.KEY] = "nope"
        assertTrue(FavoritesStore(storage, events).ids.isEmpty())
    }

    @Test
    fun `sums are grouped, prices are read out of the card's text`() {
        // Thousands and the currency after a non-breaking space; whole numbers without decimals, others with two.
        assertEquals("203\u00A0960\u00A0₽", formatSum(203960.0, "₽"))
        assertEquals("16\u00A0499\u00A0000\u00A0₽", formatSum(16499000.0, "₽"))
        assertEquals("1\u00A0299.50\u00A0₽", formatSum(1299.5, "₽"))
        assertEquals("0.05", formatSum(0.05, null))
        assertEquals("90", formatSum(90.0, null))
        assertEquals(16499000.0 to "₽", parsePrice("16\u00A0499\u00A0000\u00A0₽"))
        assertEquals(16499000.0 to "₽", parsePrice("16 499 000 ₽"))
        assertEquals(1299.5 to "$", parsePrice("$1,299.50"))
        assertEquals(1299.5 to "руб.", parsePrice("1 299,50 руб."))
        assertEquals(2400.0 to null, parsePrice("2400"))
        assertNull(parsePrice("free"))
    }

    @Test
    fun `the old price shows whenever it is greater, formatted by the rule when the server sends no text`() {
        assertEquals("99\u00A0990\u00A0₽", oldPriceText(69990.0, 99990.0, null, "₽"))
        assertEquals("99 990 ₽", oldPriceText(69990.0, 99990.0, "99 990 ₽", "₽"))
        assertEquals("99\u00A0990\u00A0₽", oldPriceText(69990.0, 99990.0, "", "₽"))
        assertNull(oldPriceText(69990.0, 69990.0, "69 990 ₽", "₽"))
        assertNull(oldPriceText(69990.0, null, null, "₽"))
    }

    @Test
    fun `a recommender card is added from the product info, or from its own texts when that fails`() {
        val cart = store()
        val server = FakeServer(null, mapOf("a" to product("a", 69990.0, oldPrice = 99990.0), "gone" to null))
        var added = 0
        cart.addFrom(server, "a", fallback = { product("a", 1.0) }) { added++ }
        assertEquals(69990.0 to 99990.0, cart.lines.single().product.price to cart.lines.single().product.oldPrice)
        cart.addFrom(server, "gone", fallback = { product("gone", 15990.0) }) { added++ }
        assertEquals(listOf("a", "gone"), cart.lines.map { it.id })
        assertEquals(15990.0, cart.lines.last().product.price, 0.0)
        assertEquals("the callback comes once the line is in the cart", 2, added)
        assertEquals(listOf("addToCart a 1 69990.0", "addToCart gone 1 15990.0"), events.sent)
    }
}
