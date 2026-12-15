package com.personalization.demo.shop

import com.personalization.api.responses.product.ImageUrlResized
import com.personalization.api.responses.product.Product
import com.personalization.ui.components.PersonalizationProduct
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rules of the cart review (Amendment 2): typed quantities, card prices, ids and restore, recommender adds. */
class CartReviewTest {

    private val storage = MemoryStorage()
    private val events = FakeEvents()

    private fun store() = CartStore(storage, events, clock = { 1700000000000L })

    // --- 1. A typed quantity

    @Test
    fun `a typed quantity goes to the cart once, when editing ends, clamped to 1 to 999`() {
        val cart = store()
        cart.add(product("a", 10.0))
        events.sent.clear()
        val draft = QuantityDraft { id, quantity -> cart.setQuantity(id, quantity) }
        draft.begin("a")
        draft.typed("1")
        draft.typed("12")
        assertTrue("nothing while typing", events.sent.isEmpty())
        assertEquals(12, draft.end())
        assertEquals(listOf("syncCart ax12@10.0"), events.sent)
        draft.begin("a")
        draft.typed("1000")
        assertEquals(999, draft.end())
        draft.begin("a")
        draft.typed("0")
        assertEquals(1, draft.end())
        draft.begin("a")
        draft.typed("")
        assertNull("an empty field keeps the quantity", draft.end())
        draft.begin("a")
        assertNull("nothing typed — nothing committed", draft.end())
        assertNull("no editing — nothing", draft.end())
        assertEquals(1, cart.lines.single().quantity)
        assertEquals(3, events.sent.size)
    }

    @Test
    fun `plus and minus go to the cart at once, clamped to 1 to 999`() {
        val cart = store()
        cart.add(product("a", 10.0))
        events.sent.clear()
        cart.setQuantity("a", 2)
        assertEquals(listOf("syncCart ax2@10.0"), events.sent)
        cart.setQuantity("a", 5000)
        assertEquals(999, cart.lines.single().quantity)
        cart.add(product("a", 10.0))
        assertEquals("adding stops at 999 as well", 999, cart.lines.single().quantity)
    }

    // --- 2. Card prices

    @Test
    fun `card prices — one algorithm on all four demos`() {
        assertEquals(1299.5 to "руб.", parsePrice("1 299,50 руб."))
        assertEquals(12.5 to "kr.", parsePrice("12,5 kr."))
        assertEquals(1299.0 to "$", parsePrice("$1,299"))
        assertEquals(990.0 to "₽", parsePrice("от 990 ₽"))
        assertEquals(69990.0 to "₽", parsePrice("69 990 ₽"))
        assertEquals(1234567.0 to "₸", parsePrice("1 234 567 ₸"))
        assertEquals("non-breaking and narrow spaces group", 69990.0 to "₽", parsePrice("69 990 ₽"))
        assertEquals("thin and figure spaces group", 1299.0 to "₽", parsePrice("1 299 ₽"))
        assertEquals(1299.5 to "$", parsePrice("$1,299.50"))
        assertEquals("a word is not a currency", 990.0 to null, parsePrice("from 990"))
        assertEquals(2400.0 to null, parsePrice("2400"))
        assertNull(parsePrice("Price on request"))
        assertNull("not finite", parsePrice("9".repeat(400)))
    }

    @Test
    fun `a card with no price is not added, the kit product mapper`() {
        val card = PersonalizationProduct(id = "7", name = "Boots", price = "от 1 299,50 руб.", imageUrl = "u", oldPrice = "1 500 руб.")
        val snapshot = card.toCartProduct()!!
        assertEquals(CartProduct("7", "Boots", "u", 1299.5, "от 1 299,50 руб.", 1500.0, "1 500 руб.", "руб."), snapshot)
        assertNull("old price not greater — none", PersonalizationProduct(id = "7", name = "B", price = "10 ₽", oldPrice = "5 ₽").toCartProduct()!!.oldPrice)
        assertNull(PersonalizationProduct(id = "7", name = "B", price = "Price on request").toCartProduct())
        assertNull(PersonalizationProduct(id = "", name = "B", price = "10 ₽").toCartProduct())
        val cart = store()
        val added = mutableListOf<Boolean>()
        cart.addFrom(FakeServer(null, emptyMap()), "7", null, fallback = { PersonalizationProduct(id = "7", name = "B", price = "?").toCartProduct() }) {
            added += it
        }
        assertEquals(listOf(false), added)
        assertTrue(cart.lines.isEmpty())
        assertTrue(events.sent.isEmpty())
    }

    @Test
    fun `the API product mapper — numbers, the old price without its text, the currency`() {
        val snapshot = apiProduct(price = 69990.0, priceFormatted = "69 990 ₽", oldPrice = 99990.0, oldPriceFormatted = null).toCartProduct()
        assertEquals("284730", snapshot.id)
        assertEquals(69990.0 to "69 990 ₽", snapshot.price to snapshot.priceText)
        assertEquals(99990.0 to "99 990 ₽", snapshot.oldPrice to snapshot.oldPriceText)
        assertEquals("₽", snapshot.currency)
        assertEquals("https://example.test/picture.jpg", snapshot.imageUrl)
        val plain = apiProduct(price = 1299.5, priceFormatted = "", oldPrice = 1000.0, oldPriceFormatted = "1 000 ₽").toCartProduct()
        assertEquals("1 299.50 ₽", plain.priceText)
        assertNull("an old price below the price is none", plain.oldPrice)
        assertEquals("NaN", formatSum(Double.NaN, null))
    }

    // --- 3. Ids, restore and storage

    @Test
    fun `the restore merges ids, keeps lines added meanwhile and skips lines removed meanwhile, answers in any order`() {
        val cart = store()
        val server = SlowServer()
        cart.restore(server)
        server.items!!(listOf("a" to 1, "b" to 2, "a" to 2, "" to 5, "c" to 1, "d" to 1))
        assertEquals("one request per id, none for an empty id", listOf("a", "b", "c", "d"), server.products.keys.toList())
        // Meanwhile the user adds b and c, and removes c.
        cart.add(product("b", 50.0))
        cart.add(product("c", 10.0))
        cart.remove("c")
        events.sent.clear()
        server.products.getValue("d")(product("d", 5.0))
        server.products.getValue("b")(product("b", 55.0))
        assertEquals("nothing until every answer is in", listOf("b"), cart.lines.map { it.id })
        server.products.getValue("c")(product("c", 10.0))
        server.products.getValue("a")(product("a", 100.0))
        assertEquals(listOf("b" to 1, "a" to 3, "d" to 1), cart.lines.map { it.id to it.quantity })
        assertEquals("the user's own line wins", 50.0, cart.lines.first().product.price, 0.0)
        assertTrue("no events for a restore", events.sent.isEmpty())
    }

    @Test
    fun `stored lines — duplicates merged, empty ids and lines with a wrong type dropped, the rest kept`() {
        val good = CartStore.toJson(listOf(CartLine(product("a", 100.0), 2), CartLine(product("a", 100.0), 3), CartLine(product("", 1.0))))
        val wrongId = """{"id":5,"name":"x","price":1,"price_text":"1","quantity":1,"selected":true}"""
        val wrongPrice = """{"id":"q","name":"q","price":"1","price_text":"1","quantity":1,"selected":true}"""
        storage.values[CartStore.KEY] = good.dropLast(1) + ",$wrongId,$wrongPrice]"
        val cart = store()
        assertEquals(listOf("a" to 5), cart.lines.map { it.id to it.quantity })
        cart.add(product("b", 1.0))
        assertEquals("the store keeps working", listOf("a", "b"), store().lines.map { it.id })
    }

    @Test
    fun `a failed storage read is an empty cart that keeps working`() {
        val broken = object : ShopStorage {
            override fun read(key: String): String? = throw ClassCastException("not a string")
            override fun write(key: String, value: String) = Unit
        }
        val cart = CartStore(broken, events)
        assertTrue(cart.lines.isEmpty())
        cart.add(product("a", 1.0))
        assertEquals(listOf("a"), cart.lines.map { it.id })
        assertTrue(FavoritesStore(broken, events).ids.isEmpty())
    }

    @Test
    fun `no line without an id, the purchase sum rounded to 2 decimals`() {
        val cart = store()
        assertFalse(cart.add(product("", 1.0)))
        assertTrue(cart.lines.isEmpty())
        cart.add(product("a", 0.1))
        cart.setQuantity("a", 3)
        events.sent.clear()
        cart.purchase(listOf("a"))
        assertEquals("purchase demo-1700000000000 ax3@0.1 = 0.3", events.sent.first())
    }

    // --- 4. A recommender card while its product info loads

    @Test
    fun `a repeat tap while the product info is on its way is ignored, the source is the first tap's`() {
        val cart = store()
        val server = SlowServer()
        val added = mutableListOf<Boolean>()
        assertTrue(cart.addFrom(server, "a", CartSource("first"), fallback = { null }) { added += it })
        assertFalse(cart.addFrom(server, "a", CartSource("second"), fallback = { null }) { added += it })
        assertEquals("one request", listOf("a"), server.products.keys.toList())
        server.products.remove("a")!!(product("a", 100.0))
        assertEquals(listOf(true), added)
        assertEquals(1, cart.lines.single().quantity)
        assertEquals(listOf("addToCart a 1 100.0 from first"), events.sent)
        assertTrue("once the answer is in, the next tap asks again", cart.addFrom(server, "a", null, fallback = { null }))
    }

    @Test
    fun `a recommender card is added from the product info, or from its own texts when that fails`() {
        val cart = store()
        val server = FakeServer(null, mapOf("a" to product("a", 69990.0, oldPrice = 99990.0), "gone" to null))
        val added = mutableListOf<Boolean>()
        cart.addFrom(server, "a", CartSource("block1"), fallback = { product("a", 1.0) }) { added += it }
        assertEquals(69990.0 to 99990.0, cart.lines.single().product.price to cart.lines.single().product.oldPrice)
        cart.addFrom(server, "gone", CartSource("block2"), fallback = { product("gone", 15990.0) }) { added += it }
        assertEquals(listOf("a", "gone"), cart.lines.map { it.id })
        assertEquals(15990.0, cart.lines.last().product.price, 0.0)
        assertEquals(listOf(true, true), added)
        assertEquals(listOf("addToCart a 1 69990.0 from block1", "addToCart gone 1 15990.0 from block2"), events.sent)
    }

    private fun apiProduct(price: Double, priceFormatted: String, oldPrice: Double?, oldPriceFormatted: String?) = Product(
        brand = "Apple",
        categories = emptyList(),
        categoryIds = emptyList(),
        locationIds = emptyList(),
        currency = "₽",
        description = "",
        _id = "284730",
        id = "284730",
        imageUrl = "https://example.test/image.jpg",
        imageUrlHandle = "",
        imageUrlResized = ImageUrlResized("", "", "", "", "", "", "", ""),
        name = "AirPods 4",
        picture = "https://example.test/picture.jpg",
        price = price,
        priceFormatted = priceFormatted,
        priceFull = price,
        priceFullFormatted = priceFormatted,
        relativeSalesRate = 0.0,
        salesRate = 0,
        url = "",
        urlHandle = "",
        oldPrice = oldPrice,
        oldPriceFormatted = oldPriceFormatted
    )

    // --- The demo's log of the events

    @Test
    fun `the event log names every line with its quantity and price`() {
        val lines = listOf(CartLine(product("284730", 69990.0), quantity = 3), CartLine(product("b", 0.5)))
        assertEquals("[284730 x3 @69990.0, b x1 @0.5]", linesLog(lines))
        assertEquals("[]", linesLog(emptyList()))
    }
}
