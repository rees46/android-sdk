package com.personalization.demo.shop

import android.view.View
import android.widget.FrameLayout
import com.personalization.Cancellable
import com.personalization.ui.widgets.PersonalizationFavorites
import com.personalization.ui.widgets.PersonalizationFavoritesScreen
import com.personalization.ui.widgets.PersonalizationListingScreen
import com.personalization.ui.widgets.PersonalizationRecommenderBlock

/**
 * Code of the demo shop's recommender block with the "Favorites" algorithm, for the favorites screen. Empty —
 * no such block yet: the screen shows the kit's store on the device only and asks the server nothing.
 */
internal const val FAVORITES_BLOCK_CODE = ""

/**
 * Favorites (Figma, page PersonalAccount: Favorites and No favorites): the kit's favorites screen as it is,
 * opened by the Header's account button. The screen draws the kit's store, reports its own code `favorites`
 * to popups v3 and, with [FAVORITES_BLOCK_CODE], merges the favorites block into the store. A tap opens the
 * product page, "Add to cart" puts the product into the cart (the product info first, for the numbers),
 * a heart removes the product, and "Continue shopping" of the empty favorites goes back to Home.
 */
internal class ShopFavorites(private val shop: DemoShop) : ShopScreen {

    private val screen = PersonalizationFavoritesScreen(shop.context).apply {
        shopId = shop.shopId
        blockCode = FAVORITES_BLOCK_CODE.takeIf { it.isNotEmpty() }
        productActionText = ADD_TO_CART_TEXT
        onBack = { shop.close() }
        onProductClick = { product -> shop.open(ShopRoute.Product(product.id)) }
        onProductAction = { product -> shop.addToCart(this, product, blockCode = null) }
        onContinueShopping = { shop.home() }
    }

    override val view: View = FrameLayout(shop.context).apply {
        setBackgroundColor(context.pageBackground())
        addView(screen, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        // The Header above takes the status bar; the screen keeps clear of the navigation bar.
        onSystemBars { _, bottom -> setPadding(0, 0, 0, bottom) }
    }
}

/**
 * The hearts of a kit listing (Category, Search) show the kit's favorites and change them: a heart puts the
 * card's snapshot in, or takes the product out. The listing follows the store while it is attached, so a
 * heart tapped on another screen shows when it comes back.
 */
internal fun PersonalizationListingScreen.followFavorites(favorites: PersonalizationFavorites) {
    onFavoriteChange = { product, favorite -> favorites.set(product.toCard(actionText = null), favorite) }
    follow(favorites) { ids -> favoriteIds = ids }
}

/** The hearts of a kit recommender block, as [PersonalizationListingScreen.followFavorites]. */
internal fun PersonalizationRecommenderBlock.followFavorites(favorites: PersonalizationFavorites) {
    onFavoriteChange = { product, favorite -> favorites.set(product, favorite) }
    follow(favorites) { ids -> favoriteIds = ids }
}

/** [apply] gets the ids of [favorites] now and on every change while the view is attached. */
private fun View.follow(favorites: PersonalizationFavorites, apply: (Set<String>) -> Unit) {
    apply(favorites.ids)
    val listener = PersonalizationFavorites.Listener { apply(it.ids) }
    var handle: Cancellable? = null
    fun subscribe() {
        apply(favorites.ids)
        if (handle == null) handle = favorites.addListener(listener)
    }
    addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(view: View) = subscribe()

        override fun onViewDetachedFromWindow(view: View) {
            handle?.cancel()
            handle = null
        }
    })
    if (isAttachedToWindow) subscribe()
}
