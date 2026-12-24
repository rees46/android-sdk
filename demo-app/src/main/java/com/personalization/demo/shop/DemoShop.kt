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
import com.personalization.ui.widgets.PersonalizationFavorites
import com.personalization.ui.widgets.PersonalizationLoyaltyAuthSource
import com.personalization.ui.widgets.PersonalizationRegistrationForm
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
 * - Order placed ([ShopOrderPlaced]) — "Thank you for your order" after it;
 * - Account ([ShopAccount]) — the kit's account main screen, from the Header's account button;
 * - Orders ([ShopOrdersList]) and an order ([ShopOrderDetails]) — the kit's orders screens, from Account;
 * - Favorites ([ShopFavorites]) — the kit's favorites screen, from Account;
 * - Subscriptions ([ShopSubscriptions]) — the kit's subscriptions screen, from Account;
 * - Log in ([ShopLogin]) and Sign up ([ShopRegistration]) — the kit's screens of a code from an SMS, from
 *   Account's "Log in": with [shopSecret] on the loyalty program's OTP (the kit's
 *   [PersonalizationLoyaltyAuthSource]), without it on the demo's stub of codes ([DemoAuthSource]) — see [codes];
 * - Personal info ([ShopProfileEdit]) — the kit's profile edit, from the pencil of Account's profile card;
 * - Messages ([ShopMessages]) and a group of them ([ShopMessageGroup]) — the kit's messages screens, from Account of a
 *   signed-in customer: with [shopSecret] the mailings of the server, without it the demo's stub ([DemoInboxSource]);
 * - Reviews ([ShopReviewsList]) and a new one ([ShopNewReview]) — the kit's reviews screens, from Account of a signed-in
 *   customer: with [shopSecret] the reviews of the server, without it the demo's stub ([DemoReviewsSource]).
 *
 * Every screen has the kit's Header on top ([header]): the shop's title, the cart with the number of
 * units in it and the account button, which opens Account. Home has the instant search field under
 * it ([ShopSearchBar]); Search and Category sort with the shop's sheet ([pickSort]). There is no app bar
 * over the shop.
 *
 * The cart is the demo's own store ([CartStore]), kept between launches, and sends the SDK's cart
 * events. The favorites are the kit's store ([PersonalizationFavorites]): it keeps product snapshots
 * between launches and sends the favorites events itself; every heart of the shop — the cart rows, the
 * recommender blocks, Category and Search — follows it. "Add to cart" anywhere puts a snapshot of the
 * product into the cart and shows the kit's toast. Attribution of the recommender block is set by the
 * block itself before it hands over a product. The orders are the shop's "backend" ([ShopOrders]): those
 * placed in the cart, kept on the device, and with [shopSecret] the customer's orders of the server. Who is
 * signed in is the demo's own too ([ShopSession]), kept on the device; a sign-in writes the profile ([ShopAuth]).
 */
internal class DemoShop(
    override val context: Context,
    val sdk: SDK,
    override val shopId: String,
    val storiesCode: String,
    container: FrameLayout,
    /**
     * `shop.secret` of local.properties, for `orders/by_user`, the loyalty program's OTP, the messages and the
     * reviews; empty or the placeholder — none. Never logged.
     */
    shopSecret: String? = null
) : MessagesHost, ReviewsHost {
    private val navigator = ShopNavigator(container, ::screen) { route -> onScreen?.invoke(route.screen) }

    private val stores = storesOf(context, sdk, shopId, shopSecretOrNull(shopSecret))
    private val server get() = stores.server

    /**
     * The demo's cart: lines of product snapshots, kept between launches. One per shop for the whole process:
     * a recreated activity (rotation, the theme) finds the same cart, and late answers land in it.
     */
    val cart: CartStore get() = stores.cart

    /**
     * The kit's favorites of the shop: one per shop for the whole process; every heart of the shop and the
     * favorites screen show it.
     */
    val favorites: PersonalizationFavorites get() = stores.favorites

    /** The shop's orders for the kit's orders screens: one per shop for the whole process, like the cart. */
    val orders: ShopOrders get() = stores.orders

    /** Who is signed in, and the profile written on a sign-in: one per shop for the whole process, like the cart. */
    val auth: ShopAuth get() = stores.auth

    /** The messages the shop has sent to the signed-in customer: one per shop for the whole process, like the cart. */
    override val inbox: ShopInbox get() = stores.inbox

    /** The customer's reviews and the products waiting for one: one per shop for the whole process, like the cart. */
    override val reviews: ShopReviews get() = stores.reviews

    override val session: ShopSession get() = auth.session

    /**
     * The codes of the login and the registration: with the shop's secret the loyalty program's OTP (a real SMS,
     * 4 digits), without it the demo's stub (no SMS and no network, 6 digits).
     */
    val codes: ShopCodes = shopCodesOf(shopSecretOrNull(shopSecret)) { secret -> PersonalizationLoyaltyAuthSource(sdk, secret) }

    /**
     * Code of the shop screen on top, for popups v3; `null` — the screen reports its own code (the kit's
     * account, orders, messages, reviews, favorites and subscriptions screens do).
     */
    val currentScreen: String? get() = navigator.top.screen

    /**
     * The shop screen on top changed — its code goes to `sdk.popups.screenOpened`; `null` for a screen that
     * reports its own.
     */
    var onScreen: ((String?) -> Unit)? = null

    /** Shows the saved stack, or Home. */
    fun start(state: Bundle?) = navigator.restore(state)

    fun save(): Bundle = navigator.save()

    override fun open(route: ShopRoute) = navigator.push(route)

    /** A screen's own back button. */
    override fun close() {
        navigator.pop()
    }

    /** [screen] leaves the stack wherever it is in it ([ShopNavigator.remove]). */
    override fun remove(screen: ShopScreen) = navigator.remove(screen)

    /** "Continue shopping": back to Home. */
    override fun home() = navigator.home()

    /**
     * The simplified purchase of the cart lines [ids]: Order placed takes the cart's place first, then the
     * bought lines leave the cart — the empty cart never flashes. The order goes into the device's orders.
     */
    fun buy(ids: List<String>) {
        val bought = cart.lines.filter { it.id in ids }
        if (bought.isEmpty()) return
        navigator.replace(ShopRoute.OrderPlaced)
        cart.purchase(ids)?.let { orderId -> orders.record(orderId, bought, System.currentTimeMillis()) }
    }

    /**
     * "Repeat" of an order: its lines go into the cart (with their cart events) and the cart opens; an order
     * whose lines cannot go in (no prices) shows the toast instead.
     */
    fun repeat(anchor: View, orderId: String) {
        if (cart.repeat(orders.linesOf(orderId))) open(ShopRoute.Cart) else PersonalizationToast.show(anchor, NOT_ADDED_TEXT)
    }

    /** Signed in by a code: the customer is kept and the profile written, then Account again. */
    fun signedIn(phone: String) {
        auth.signedIn(phone)
        backToAccount()
    }

    /** Registered: the customer with the name and the e-mail is kept and the profile written, then Account again. */
    fun registered(form: PersonalizationRegistrationForm) {
        auth.registered(form)
        backToAccount()
    }

    private fun backToAccount() {
        if (!navigator.popTo(ShopRoute.Account)) navigator.replace(ShopRoute.Account)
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
        PersonalizationToast.show(anchor, if (cart.add(product)) ADDED_TEXT else NOT_ADDED_TEXT)
    }

    /**
     * "Add to cart" of a kit recommender card of the block [blockCode], whose prices are text: the product
     * info first, for the numbers, the currency, the name and the picture; the card's own texts when it does
     * not come, and nothing when neither has a price. The event carries the block's source of this tap. The
     * toast shows once the line is in the cart, and only while the screen that asked is on screen; a repeat
     * tap while the product info is on its way is ignored.
     */
    fun addToCart(anchor: View, card: PersonalizationProduct, blockCode: String?) {
        cart.addFrom(server, card.id, blockCode?.let(::CartSource), fallback = { card.toCartProduct() }) { added ->
            if (anchor.isShown) PersonalizationToast.show(anchor, if (added) ADDED_TEXT else NOT_ADDED_TEXT)
        }
    }

    private fun screen(route: ShopRoute, restored: Boolean): ShopScreen = when (route) {
        ShopRoute.Home -> HeaderedScreen(this, ShopHome(this))
        is ShopRoute.Category -> HeaderedScreen(this, ShopCategory(this, route))
        is ShopRoute.Product -> HeaderedScreen(this, ShopProduct(this, route, trackView = !restored))
        is ShopRoute.Search -> HeaderedScreen(this, ShopSearch(this, route))
        ShopRoute.Cart -> HeaderedScreen(this, ShopCart(this), onCartScreen = true)
        ShopRoute.OrderPlaced -> HeaderedScreen(this, ShopOrderPlaced(this))
        ShopRoute.Favorites -> HeaderedScreen(this, ShopFavorites(this))
        ShopRoute.Account -> HeaderedScreen(this, ShopAccount(this), onAccountScreen = true)
        ShopRoute.Subscriptions -> HeaderedScreen(this, ShopSubscriptions(this))
        ShopRoute.Orders -> HeaderedScreen(this, ShopOrdersList(this))
        is ShopRoute.Order -> HeaderedScreen(this, ShopOrderDetails(this, route))
        ShopRoute.Login -> HeaderedScreen(this, ShopLogin(this))
        ShopRoute.Registration -> HeaderedScreen(this, ShopRegistration(this))
        ShopRoute.Profile -> HeaderedScreen(this, ShopProfileEdit(this))
        ShopRoute.Messages -> HeaderedScreen(this, ShopMessages(this))
        is ShopRoute.MessageGroup -> HeaderedScreen(this, ShopMessageGroup(this, route))
        ShopRoute.Reviews -> HeaderedScreen(this, ShopReviewsList(this))
        ShopRoute.NewReview -> HeaderedScreen(this, ShopNewReview(this))
    }

    private companion object {
        const val TAG = "DemoShop"
        const val ADDED_TEXT = "Added to cart"
        const val NOT_ADDED_TEXT = "Could not add to cart"

        /** The cart, the favorites, the cart's server, the orders, the messages and the reviews of a shop: one set per process. */
        class Stores(
            val cart: CartStore,
            val favorites: PersonalizationFavorites,
            val server: SdkCartServer,
            val orders: ShopOrders,
            val auth: ShopAuth,
            val inbox: ShopInbox,
            val reviews: ShopReviews
        )

        private val stores = mutableMapOf<String, Stores>()

        /**
         * The stores of [shopId], made once per process; the first time, an empty cart takes the customer's
         * cart from the server, and the demo's own favorites of earlier versions (ids only) are dropped. With
         * [secret] the orders, the messages and the reviews also come from the server.
         */
        fun storesOf(context: Context, sdk: SDK, shopId: String, secret: String?): Stores = stores.getOrPut(shopId) {
            val storage = PrefsStorage(context.applicationContext, shopId)
            val events = SdkShopEvents(sdk)
            val server = SdkCartServer(sdk)
            storage.remove(LEGACY_FAVORITES_KEY)
            val orders = ShopOrders(
                history = OrderHistory(storage, log = { Log.w(TAG, it) }),
                server = secret?.let { SdkOrdersServer(sdk, it) },
                log = { Log.w(TAG, it) }
            )
            Stores(
                cart = CartStore(storage, events, log = { Log.w(TAG, it) }),
                favorites = PersonalizationFavorites.of(sdk),
                server = server,
                orders = orders,
                auth = ShopAuth(ShopSession(storage, log = { Log.w(TAG, it) }), SdkShopProfile(sdk)),
                inbox = ShopInbox(
                    source = inboxSourceOf(secret) { ServerInboxSource(shopId, it) },
                    reads = InboxReads(storage, shopId, log = { Log.w(TAG, it) }),
                    log = { Log.w(TAG, it) }
                ),
                reviews = ShopReviews(
                    source = reviewsSourceOf(
                        secret,
                        server = { ServerReviewsSource(shopId, it, orders::products) },
                        stub = { DemoReviewsSource(storage, shopId, log = { Log.w(TAG, it) }) }
                    ),
                    products = server::awaitProduct,
                    log = { Log.w(TAG, it) }
                )
            ).also { it.cart.restore(server) }
        }
    }
}

/**
 * Search results for a submitted phrase: the kit's screen as it is. The screen runs the search, its
 * paging and filters itself and tracks `search`; a tap remembers the `full_search` source and opens the
 * product page. Sorting is the shop's sheet; the hearts follow the kit's favorites.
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
        followFavorites(shop.favorites)
        query = route.query
    }

    override val view: View = listingFrame(screen)

    override fun onBack(): Boolean = screen.closeOpenFilters()
}
