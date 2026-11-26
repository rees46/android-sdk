package com.personalization.demo.shop

/** Fakes of the shop tests: storage in memory, events as text, servers that answer at once or by hand. */
internal class MemoryStorage : ShopStorage {
    val values = mutableMapOf<String, String>()
    override fun read(key: String): String? = values[key]
    override fun write(key: String, value: String) {
        values[key] = value
    }
}

/** Every event as a line of text, in the order they went out. */
internal class FakeEvents : ShopEvents {
    val sent = mutableListOf<String>()
    override fun addToCart(id: String, quantity: Int, price: Double, source: CartSource?) {
        sent += "addToCart $id $quantity $price" + (source?.let { " from ${it.blockCode}" } ?: "")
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

/** A server that answers at once. */
internal class FakeServer(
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

/** A server whose answers the test releases by hand, in any order. */
internal class SlowServer : CartServer {
    var items: ((List<Pair<String, Int>>?) -> Unit)? = null
    val products = linkedMapOf<String, (CartProduct?) -> Unit>()
    override fun items(done: (List<Pair<String, Int>>?) -> Unit) {
        items = done
    }

    override fun product(id: String, done: (CartProduct?) -> Unit) {
        products[id] = done
    }
}

internal fun product(id: String, price: Double, oldPrice: Double? = null) = CartProduct(
    id = id,
    name = "Product $id",
    imageUrl = "https://example.test/$id.jpg",
    price = price,
    priceText = formatSum(price, "₽"),
    oldPrice = oldPrice,
    oldPriceText = oldPrice?.let { formatSum(it, "₽") },
    currency = "₽"
)
