package com.personalization.demo.shop

import android.content.Context
import android.util.Log
import com.personalization.SDK
import com.personalization.api.OnApiCallbackListener
import com.personalization.api.models.purchase.PurchaseItemRequest
import com.personalization.api.models.purchase.PurchaseTrackingRequest
import com.personalization.api.models.tracking.TrackingItem
import com.personalization.api.responses.product.Product
import com.personalization.ui.components.PersonalizationProduct
import org.json.JSONObject

private const val TAG = "DemoShopCart"

/** The demo's small stores in the shop's own preferences file. */
internal class PrefsStorage(context: Context, shopId: String) : ShopStorage {
    private val prefs = context.getSharedPreferences("demo_shop_$shopId", Context.MODE_PRIVATE)

    override fun read(key: String): String? = prefs.getString(key, null)

    override fun write(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }
}

/**
 * The cart and favorites events through the SDK's public tracking methods. Nothing waits for an answer:
 * a failure is only logged, as for the other events of the demo.
 */
internal class SdkShopEvents(private val sdk: SDK) : ShopEvents {

    override fun addToCart(id: String, quantity: Int, price: Double) {
        sdk.tracking.addToCart(TrackingItem(id = id, quantity = quantity, price = price), listener = logged("addToCart($id)"))
    }

    override fun syncCart(lines: List<CartLine>) {
        sdk.tracking.syncCart(
            lines.map { TrackingItem(id = it.id, quantity = it.quantity, price = it.product.price) },
            logged("syncCart(${lines.size})")
        )
    }

    override fun removeFromCart(id: String) {
        sdk.tracking.removeFromCart(id, logged("removeFromCart($id)"))
    }

    override fun purchase(orderId: String, lines: List<CartLine>, sum: Double) {
        sdk.tracking.purchase(
            PurchaseTrackingRequest(
                orderId = orderId,
                orderPrice = sum,
                items = lines.map { PurchaseItemRequest(id = it.id, amount = it.quantity, price = it.product.price) }
            ),
            listener = logged("purchase($orderId)")
        )
    }

    override fun addToFavorites(id: String) {
        sdk.tracking.addToFavorites(id, listener = logged("addToFavorites($id)"))
    }

    override fun removeFromFavorites(id: String) {
        sdk.tracking.removeFromFavorites(id, logged("removeFromFavorites($id)"))
    }

    private fun logged(what: String) = object : OnApiCallbackListener() {
        override fun onSuccess(response: JSONObject?) {
            Log.d(TAG, "$what sent")
        }

        override fun onError(code: Int, msg: String?) {
            Log.w(TAG, "$what failed: $code $msg")
        }
    }
}

/**
 * The server cart and its products through the app-facing managers: `cartManager.getClientShoppingCartContent`
 * (the same `GET /products/cart` as `sdk.cart.get()`, which on Android is for the bridges) and
 * `productsManager.getProductInfo`. Their callbacks come on a background thread; the store gets them on
 * the main one.
 */
internal class SdkCartServer(private val sdk: SDK) : CartServer {

    override fun items(done: (List<Pair<String, Int>>?) -> Unit) {
        sdk.cartManager.getClientShoppingCartContent(
            onGetCartContent = { content ->
                // Gson leaves null in fields the answer lacks, the non-null types notwithstanding.
                val items = content.content.orEmpty().mapNotNull { item ->
                    val id: String? = item.id
                    id?.takeIf { it.isNotEmpty() }?.let { it to item.quantity }
                }
                onMain { done(items) }
            },
            onError = { code, message ->
                Log.w(TAG, "cart restore: getClientShoppingCartContent failed: $code $message")
                onMain { done(null) }
            }
        )
    }

    override fun product(id: String, done: (CartProduct?) -> Unit) {
        sdk.productsManager.getProductInfo(
            itemId = id,
            onSuccess = { product -> onMain { done(product.toCartProduct()) } },
            onError = { code, message ->
                Log.w(TAG, "cart restore: getProductInfo($id) failed: $code $message")
                onMain { done(null) }
            }
        )
    }
}

/** The cart's snapshot of an API product: the card's texts (see [toCard]) and the numbers behind them. */
internal fun Product.toCartProduct(): CartProduct {
    val card = toCard()
    // Gson leaves null in fields the answer lacks, the non-null types notwithstanding.
    val currencyText: String? = currency
    val old = oldPrice?.takeIf { it > price }
    return CartProduct(
        id = card.id,
        name = card.name.toString(),
        imageUrl = card.imageUrl,
        price = price,
        priceText = card.price.toString(),
        oldPrice = old,
        oldPriceText = if (old != null) card.oldPrice?.toString() ?: formatSum(old, currencyText) else null,
        currency = currencyText?.takeIf { it.isNotEmpty() } ?: parsePrice(card.price.toString())?.second
    )
}

/**
 * The cart's snapshot of a kit product (the recommender block hands over these): its prices are text, so
 * the numbers are read out of them ([parsePrice]); a price without a number counts as 0.
 */
internal fun PersonalizationProduct.toCartProduct(): CartProduct {
    val priceText = price.toString()
    val parsed = parsePrice(priceText)
    val oldText = oldPrice?.toString()?.takeIf { it.isNotEmpty() }
    val old = parsePrice(oldText)?.first?.takeIf { it > (parsed?.first ?: 0.0) }
    return CartProduct(
        id = id,
        name = name.toString(),
        imageUrl = imageUrl,
        price = parsed?.first ?: 0.0,
        priceText = priceText,
        oldPrice = old,
        oldPriceText = if (old != null) oldText else null,
        currency = parsed?.second
    )
}
