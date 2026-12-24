package com.personalization.demo.shop

import android.content.Context
import android.util.Log
import com.personalization.SDK
import com.personalization.api.OnApiCallbackListener
import com.personalization.api.models.purchase.PurchaseItemRequest
import com.personalization.api.models.purchase.PurchaseTrackingRequest
import com.personalization.api.models.tracking.TrackingItem
import com.personalization.api.models.tracking.TrackingSource
import com.personalization.api.models.tracking.TrackingSourceType
import com.personalization.api.responses.product.Product
import com.personalization.ui.components.PersonalizationProduct
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONObject
import kotlin.coroutines.resume

private const val TAG = "DemoShopCart"

/** The demo's small stores in the shop's own preferences file. */
internal class PrefsStorage(context: Context, shopId: String) : ShopStorage {
    private val prefs = context.getSharedPreferences("demo_shop_$shopId", Context.MODE_PRIVATE)

    override fun read(key: String): String? = prefs.getString(key, null)

    override fun write(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }

    override fun remove(key: String) {
        if (prefs.contains(key)) prefs.edit().remove(key).apply()
    }
}

/**
 * The cart events through the SDK's public tracking methods. Nothing waits for an answer: a failure is
 * only logged, as for the other events of the demo. The favorites events are sent by the kit's store.
 */
internal class SdkShopEvents(private val sdk: SDK) : ShopEvents {

    override fun addToCart(id: String, quantity: Int, price: Double, source: CartSource?) {
        sdk.tracking.addToCart(
            TrackingItem(id = id, quantity = quantity, price = price),
            // The source of the tap that started the add, not whichever block was tapped since.
            source = source?.let { TrackingSource(TrackingSourceType.DYNAMIC, it.blockCode) },
            listener = logged("addToCart($id x$quantity @$price" + (source?.let { ", source ${it.blockCode}" } ?: "") + ")")
        )
    }

    override fun syncCart(lines: List<CartLine>) {
        sdk.tracking.syncCart(
            lines.map { TrackingItem(id = it.id, quantity = it.quantity, price = it.product.price) },
            logged("syncCart(${linesLog(lines)})")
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
            listener = logged("purchase($orderId, ${linesLog(lines)}, sum $sum)")
        )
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
                Log.w(TAG, "getProductInfo($id) failed: $code $message")
                onMain { done(null) }
            }
        )
    }
}

/** [CartServer.product] as a suspending call: `null` — there is none, or it did not come. */
internal suspend fun CartServer.awaitProduct(id: String): CartProduct? = suspendCancellableCoroutine { continuation ->
    product(id) { product -> if (continuation.isActive) continuation.resume(product) }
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
        oldPriceText = if (old != null) card.oldPrice?.toString() else null,
        currency = currencyText?.takeIf { it.isNotEmpty() } ?: parsePrice(card.price.toString())?.second
    )
}

/**
 * The cart's snapshot of a kit product (the recommender block hands over these) when its product info does
 * not come: the card's texts as shown, the numbers read out of them ([parsePrice]). `null` — the price text
 * has no number, or there is no id: such a product is not added.
 */
internal fun PersonalizationProduct.toCartProduct(): CartProduct? {
    val priceText = price.toString()
    val parsed = parsePrice(priceText) ?: return null
    if (id.isEmpty()) return null
    val oldText = oldPrice?.toString()?.takeIf { it.isNotEmpty() }
    val old = parsePrice(oldText)?.first?.takeIf { it > parsed.first }
    return CartProduct(
        id = id,
        name = name.toString(),
        imageUrl = imageUrl,
        price = parsed.first,
        priceText = priceText,
        oldPrice = old,
        oldPriceText = if (old != null) oldText else null,
        currency = parsed.second
    )
}

/**
 * The favorites snapshot of a cart line (its heart): what the cart keeps — the name, the picture and the
 * prices as shown. The cart keeps no brand and no discount, so neither has the snapshot.
 */
internal fun CartProduct.toFavorite(): PersonalizationProduct = PersonalizationProduct(
    id = id,
    name = name,
    price = priceText,
    imageUrl = imageUrl,
    oldPrice = oldPriceText?.takeIf { oldPrice != null && oldPrice > price }
)
