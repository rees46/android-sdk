package com.personalization.demo.shop

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import com.personalization.R as SdkR
import com.personalization.demo.DemoScreens

/** A screen of the shop: where it is in the stack, and what it shows. */
internal sealed class ShopRoute {
    object Home : ShopRoute()
    data class Category(val id: String, val name: String) : ShopRoute()
    data class Product(val id: String) : ShopRoute()
    data class Search(val query: String) : ShopRoute()
    object Cart : ShopRoute()
    object OrderPlaced : ShopRoute()
    object Favorites : ShopRoute()
    object Account : ShopRoute()
    object Subscriptions : ShopRoute()
    object Orders : ShopRoute()
    data class Order(val id: String) : ShopRoute()
    object Login : ShopRoute()
    object Registration : ShopRoute()
    object Profile : ShopRoute()
    object Messages : ShopRoute()
    data class MessageGroup(val id: String) : ShopRoute()
    object Reviews : ShopRoute()
    object NewReview : ShopRoute()

    /**
     * Code of the screen for popups v3 (`sdk.popups.screenOpened`). `null` — the screen reports its own:
     * the kit's account, favorites, subscriptions, orders, login, registration, profile edit, messages and reviews
     * screens send `account`, `favorites`, `subscriptions`, `orders`, `order`, `login`, `registration`, `profile`,
     * `messages`, `message_group`, `reviews` and `new_review` themselves on every showing.
     */
    val screen: String?
        get() = when (this) {
            Home -> DemoScreens.HOME
            is Category -> DemoScreens.CATEGORY
            is Product -> DemoScreens.PRODUCT
            is Search -> DemoScreens.SEARCH
            Cart -> DemoScreens.CART
            OrderPlaced -> DemoScreens.ORDER_PLACED
            Favorites -> null
            Account -> null
            Subscriptions -> null
            Orders -> null
            is Order -> null
            Login -> null
            Registration -> null
            Profile -> null
            Messages -> null
            is MessageGroup -> null
            Reviews -> null
            NewReview -> null
        }

    /** Three strings per route, so the stack fits a plain string list in the saved state. */
    fun fields(): List<String> = when (this) {
        Home -> listOf(HOME, "", "")
        is Category -> listOf(CATEGORY, id, name)
        is Product -> listOf(PRODUCT, id, "")
        is Search -> listOf(SEARCH, query, "")
        Cart -> listOf(CART, "", "")
        OrderPlaced -> listOf(ORDER_PLACED, "", "")
        Favorites -> listOf(FAVORITES, "", "")
        Account -> listOf(ACCOUNT, "", "")
        Subscriptions -> listOf(SUBSCRIPTIONS, "", "")
        Orders -> listOf(ORDERS, "", "")
        is Order -> listOf(ORDER, id, "")
        Login -> listOf(LOGIN, "", "")
        Registration -> listOf(REGISTRATION, "", "")
        Profile -> listOf(PROFILE, "", "")
        Messages -> listOf(MESSAGES, "", "")
        is MessageGroup -> listOf(MESSAGE_GROUP, id, "")
        Reviews -> listOf(REVIEWS, "", "")
        NewReview -> listOf(NEW_REVIEW, "", "")
    }

    companion object {
        private const val HOME = "home"
        private const val CATEGORY = "category"
        private const val PRODUCT = "product"
        private const val SEARCH = "search"
        private const val CART = "cart"
        private const val ORDER_PLACED = "order_placed"
        private const val FAVORITES = "favorites"
        private const val ACCOUNT = "account"
        private const val SUBSCRIPTIONS = "subscriptions"
        private const val ORDERS = "orders"
        private const val ORDER = "order"
        private const val LOGIN = "login"
        private const val REGISTRATION = "registration"
        private const val PROFILE = "profile"
        private const val MESSAGES = "messages"
        private const val MESSAGE_GROUP = "message_group"
        private const val REVIEWS = "reviews"
        private const val NEW_REVIEW = "new_review"

        fun of(fields: List<String>): ShopRoute? = when (fields.getOrNull(0)) {
            HOME -> Home
            CATEGORY -> Category(fields[1], fields[2])
            PRODUCT -> Product(fields[1])
            SEARCH -> Search(fields[1])
            CART -> Cart
            ORDER_PLACED -> OrderPlaced
            FAVORITES -> Favorites
            ACCOUNT -> Account
            SUBSCRIPTIONS -> Subscriptions
            ORDERS -> Orders
            ORDER -> Order(fields[1])
            LOGIN -> Login
            REGISTRATION -> Registration
            PROFILE -> Profile
            MESSAGES -> Messages
            MESSAGE_GROUP -> MessageGroup(fields[1])
            REVIEWS -> Reviews
            NEW_REVIEW -> NewReview
            else -> null
        }
    }
}

internal interface ShopScreen {
    val view: View

    /** Kit colour token of the screen's top edge, the one under the status bar. */
    val topSurface: Int get() = SdkR.color.personalization_background_generic

    /** System back inside the screen — closing an open panel. `false` — the screen itself goes. */
    fun onBack(): Boolean = false

    /** Another screen opens over this one: a passing mode (Home's search) ends, so coming back finds the page. */
    fun onCovered() = Unit

    /** The screen this one wraps (the Header over it); `null` — none. */
    val inner: ShopScreen? get() = null
}

/** This screen is [screen] or wraps it, at any depth. */
internal fun ShopScreen.holds(screen: ShopScreen): Boolean = this === screen || inner?.holds(screen) == true

/**
 * The shop's own stack of screens with back. Screens under the top one stay in the container, only
 * hidden, so coming back finds them as they were — scrolled, loaded, without a second request.
 * The routes survive the activity being recreated (rotation, the appearance switch of the UI Kit tab);
 * the screens are built again from them.
 */
internal class ShopNavigator(
    private val container: FrameLayout,
    private val build: (route: ShopRoute, restored: Boolean) -> ShopScreen,
    /** The screen on top changed: a new one opened, or back uncovered the one under it. */
    private val onTop: (ShopRoute) -> Unit = {}
) {
    private class Entry(val route: ShopRoute, val screen: ShopScreen)

    private val stack = mutableListOf<Entry>()

    fun push(route: ShopRoute, restored: Boolean = false) {
        add(route, restored)
        onTop(route)
    }

    private fun add(route: ShopRoute, restored: Boolean) {
        stack.lastOrNull()?.screen?.let { below ->
            below.onCovered()
            below.view.visibility = View.GONE
        }
        val screen = build(route, restored)
        stack += Entry(route, screen)
        container.addView(
            screen.view,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
    }

    /** The route on top. */
    val top: ShopRoute get() = stack.lastOrNull()?.route ?: ShopRoute.Home

    /** The screen on top; `null` before the stack is built. */
    val topScreen: ShopScreen? get() = stack.lastOrNull()?.screen

    /** Back from a screen's own button: the screen under it comes back. */
    fun pop(): Boolean {
        if (stack.size < 2) return false
        val top = stack.removeAt(stack.lastIndex)
        container.removeView(top.screen.view)
        stack.last().screen.view.visibility = View.VISIBLE
        onTop(stack.last().route)
        return true
    }

    /**
     * [screen] leaves the stack wherever it is in it — itself or the screen that wraps it ([holds]): on top — as back;
     * under others — at once, the screens above stay and back from them skips it. Not in the stack — nothing.
     */
    fun remove(screen: ShopScreen) {
        val index = stack.indexOfFirst { it.screen.holds(screen) }
        if (index < 0) return
        if (index == stack.lastIndex) {
            pop()
            return
        }
        container.removeView(stack.removeAt(index).screen.view)
    }

    /** [route] takes the place of the screen on top: Order placed replaces the cart. */
    fun replace(route: ShopRoute) {
        if (stack.size > 1) {
            val top = stack.removeAt(stack.lastIndex)
            container.removeView(top.screen.view)
        }
        push(route)
    }

    /**
     * Back to [route]: every screen above the nearest one of it goes. `false` — [route] is not in the stack, nothing
     * changes.
     */
    fun popTo(route: ShopRoute): Boolean {
        val index = stack.indexOfLast { it.route == route }
        if (index < 0) return false
        if (index == stack.lastIndex) return true
        while (stack.size > index + 1) {
            val top = stack.removeAt(stack.lastIndex)
            container.removeView(top.screen.view)
        }
        stack.last().screen.view.visibility = View.VISIBLE
        onTop(stack.last().route)
        return true
    }

    /** Back to Home: every screen above it goes. */
    fun home() {
        if (stack.size < 2) return
        while (stack.size > 1) {
            val top = stack.removeAt(stack.lastIndex)
            container.removeView(top.screen.view)
        }
        stack.last().screen.view.visibility = View.VISIBLE
        onTop(stack.last().route)
    }

    /** System back: the top screen first, then the stack. `false` — nothing left to go back to. */
    fun back(): Boolean = stack.lastOrNull()?.screen?.onBack() == true || pop()

    fun save(): Bundle = Bundle().apply {
        putStringArrayList(KEY_ROUTES, ArrayList(stack.flatMap { it.route.fields() }))
    }

    /** Builds the saved stack again, or starts at Home. */
    fun restore(state: Bundle?) {
        val routes = state?.getStringArrayList(KEY_ROUTES).orEmpty()
            .chunked(3)
            .mapNotNull(ShopRoute::of)
            .takeIf { it.firstOrNull() == ShopRoute.Home }
            ?: listOf(ShopRoute.Home)
        routes.forEach { add(it, restored = state != null) }
        onTop(top)
    }

    private companion object {
        const val KEY_ROUTES = "routes"
    }
}
