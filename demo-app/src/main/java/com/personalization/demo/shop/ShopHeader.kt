package com.personalization.demo.shop

import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import com.personalization.ui.PersonalizationTheme
import com.personalization.ui.components.PersonalizationHeader

/**
 * The kit's Header of the shop screens: the shop's title, the cart with the number of units in it (no
 * badge for an empty cart) and the account, no menu. The cart opens the cart screen (the screen under it
 * leaves a passing mode first — Home its search, see [ShopScreen.onCovered]); on the cart screen itself
 * ([onCartScreen]) it does nothing. The account opens Account, the kit's account main screen; on
 * Account itself ([onAccountScreen]) it does nothing. The number follows the cart
 * while the Header is on screen. It takes the status bar's height above itself, so its surface runs under
 * the bar.
 */
internal fun DemoShop.header(
    onCartScreen: Boolean = false,
    onAccountScreen: Boolean = false
): PersonalizationHeader = PersonalizationHeader(context).apply {
    text = SHOP_TITLE_TEXT
    showMenu = false
    showAccount = true
    onCart = { if (!onCartScreen) open(ShopRoute.Cart) }
    onAccount = { if (!onAccountScreen) open(ShopRoute.Account) }
    val update = { cartCount = cart.units }
    update()
    addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(view: View) {
            update()
            cart.addListener(update)
        }

        override fun onViewDetachedFromWindow(view: View) {
            cart.removeListener(update)
        }
    })
    val bottom = paddingBottom
    onSystemBars { top, _ -> setPadding(paddingLeft, top, paddingRight, bottom) }
}

/**
 * A shop screen under the Header: the Header pinned on top, the screen in the rest (it scrolls under the
 * Header). The Header takes the screen's top surface — the page background, the card on the product page —
 * and so does the status bar strip above it.
 */
internal class HeaderedScreen(
    shop: DemoShop,
    private val screen: ShopScreen,
    onCartScreen: Boolean = false,
    onAccountScreen: Boolean = false
) : ShopScreen {

    override val topSurface: Int get() = screen.topSurface

    override val view: View = LinearLayout(shop.context).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(context.pageBackground())
        addView(
            shop.header(onCartScreen, onAccountScreen).apply { setBackgroundColor(PersonalizationTheme.color(context, screen.topSurface)) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        addView(screen.view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
    }

    override fun onBack(): Boolean = screen.onBack()

    override fun onCovered() = screen.onCovered()

    override val inner: ShopScreen get() = screen
}
