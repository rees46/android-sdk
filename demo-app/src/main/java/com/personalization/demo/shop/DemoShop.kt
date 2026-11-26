package com.personalization.demo.shop

import android.content.Context
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.FrameLayout
import com.personalization.OnClickListener
import com.personalization.R as SdkR
import com.personalization.Product
import com.personalization.SDK
import com.personalization.demo.openGameLink
import com.personalization.ui.PersonalizationTheme
import com.personalization.ui.components.PersonalizationProduct
import com.personalization.ui.components.PersonalizationToast
import com.personalization.ui.widgets.PersonalizationSearchResultsScreen

/**
 * "Shop" tab — a small shop put together from the UI kit and the public SDK methods, the way a host
 * app would build one. It is the live integration example of the kit:
 * - Home ([ShopHome]) — search behind a button, the stories bar, a recommender block and the shop's
 *   top-level categories;
 * - Category ([ShopCategory]) — the kit's category screen: `getCategory` with filters and sorting;
 * - Product ([ShopProduct]) — `getProductInfo`, the view tracked, similar products under it;
 * - Search ([ShopSearch]) — the kit's search results screen;
 * - Cart ([ShopCart]) — the lines of [cart] with "Select all", the cart bar and the simplified purchase;
 * - Order placed ([ShopOrderPlaced]) — "Thank you for your order" after it.
 *
 * Every screen has the kit's Header on top ([header]): the shop's title and the cart with the number of
 * units in it. Home has the instant search field under it ([ShopSearchBar]); Search and Category sort with
 * the shop's sheet ([pickSort]). There is no app bar over the shop.
 *
 * The cart and the favorites are the demo's own stores ([CartStore], [FavoritesStore]), kept between
 * launches, and send the SDK's cart and favorites events. "Add to cart" anywhere puts a snapshot of the
 * product into the cart and shows the kit's toast. Attribution of the recommender block is set by the
 * block itself before it hands over a product.
 */
internal class DemoShop(
    val context: Context,
    val sdk: SDK,
    val shopId: String,
    val storiesCode: String,
    container: FrameLayout
) {
    private val navigator = ShopNavigator(container, ::screen) { route -> onScreen?.invoke(route.screen) }

    private val storage = PrefsStorage(context, shopId)
    private val events = SdkShopEvents(sdk)
    private val server = SdkCartServer(sdk)

    /** The demo's cart: lines of product snapshots, kept between launches. */
    val cart = CartStore(storage, events, log = { Log.w(TAG, it) })

    /** The demo's favorites: the hearts of the cart rows. */
    val favorites = FavoritesStore(storage, events, log = { Log.w(TAG, it) })

    init {
        // Once per launch, an empty cart takes the customer's cart from the server.
        if (restoredShops.add(shopId)) cart.restore(server)
    }

    /** Code of the shop screen on top, for popups v3. */
    val currentScreen: String get() = navigator.top.screen

    /** The shop screen on top changed — its code goes to `sdk.popups.screenOpened`. */
    var onScreen: ((String) -> Unit)? = null

    /** Shows the saved stack, or Home. */
    fun start(state: Bundle?) = navigator.restore(state)

    fun save(): Bundle = navigator.save()

    fun open(route: ShopRoute) = navigator.push(route)

    /** A screen's own back button. */
    fun close() {
        navigator.pop()
    }

    /** "Continue shopping": back to Home. */
    fun home() = navigator.home()

    /** The simplified purchase of the cart lines [ids]; Order placed takes the cart's place. */
    fun buy(ids: List<String>) {
        if (cart.purchase(ids) != null) navigator.replace(ShopRoute.OrderPlaced)
    }

    /** System back; `false` — the shop is at Home with nothing open. */
    fun back(): Boolean = navigator.back()

    /** Colour of the top edge of the screen on top: the status bar over the shop takes it. */
    val topColor: Int
        get() = PersonalizationTheme.color(
            context, navigator.topScreen?.topSurface ?: SdkR.color.personalization_background_generic
        )

    /**
     * Clicks of the shop's stories, also of a campaign opened by a link: links stay with the SDK (it
     * opens them itself); the game link opens the game and a product its page here — `false`, the host
     * handled it, the viewer closes.
     */
    val storiesClicks: OnClickListener = object : OnClickListener {
        override fun onClick(url: String): Boolean = !openGameLink(context, url)

        override fun onClick(product: Product): Boolean {
            open(ShopRoute.Product(product.id))
            return false
        }
    }

    /** "Add to cart": the product's snapshot goes into the cart (with its cart event), and the toast. */
    fun addToCart(anchor: View, product: CartProduct) {
        cart.add(product)
        PersonalizationToast.show(anchor, "Added to cart")
    }

    /**
     * "Add to cart" of a kit recommender card, whose prices are text: the product info first, for the
     * numbers, the currency, the name and the picture; the card's own texts when it does not come. The
     * toast shows once the line is in the cart.
     */
    fun addToCart(anchor: View, card: PersonalizationProduct) {
        cart.addFrom(server, card.id, fallback = { card.toCartProduct() }) {
            if (anchor.isAttachedToWindow) PersonalizationToast.show(anchor, "Added to cart")
        }
    }

    private fun screen(route: ShopRoute, restored: Boolean): ShopScreen = when (route) {
        ShopRoute.Home -> HeaderedScreen(this, ShopHome(this))
        is ShopRoute.Category -> HeaderedScreen(this, ShopCategory(this, route))
        is ShopRoute.Product -> HeaderedScreen(this, ShopProduct(this, route, trackView = !restored))
        is ShopRoute.Search -> HeaderedScreen(this, ShopSearch(this, route))
        ShopRoute.Cart -> HeaderedScreen(this, ShopCart(this), onCartScreen = true)
        ShopRoute.OrderPlaced -> HeaderedScreen(this, ShopOrderPlaced(this))
    }

    private companion object {
        const val TAG = "DemoShop"

        /** Shops whose cart was restored in this launch: once per process, not per recreated activity. */
        val restoredShops = mutableSetOf<String>()
    }
}

/**
 * Search results for a submitted phrase: the kit's screen as it is. The screen runs the search, its
 * paging and filters itself and tracks `search`; a tap remembers the `full_search` source and opens the
 * product page. Sorting is the shop's sheet.
 */
internal class ShopSearch(private val shop: DemoShop, route: ShopRoute.Search) : ShopScreen {

    private val screen = PersonalizationSearchResultsScreen(shop.context).apply {
        shopId = shop.shopId
        productActionText = ADD_TO_CART_TEXT
        onSortClick = { pickSort(context, this) }
        useShopFacetTitles()
        onBack = { shop.close() }
        onProductClick = { product -> shop.open(ShopRoute.Product(product.id)) }
        onProductAction = { product -> shop.addToCart(this, product.toCartProduct()) }
        query = route.query
    }

    override val view: View = listingFrame(screen)

    override fun onBack(): Boolean = screen.closeOpenFilters()
}
