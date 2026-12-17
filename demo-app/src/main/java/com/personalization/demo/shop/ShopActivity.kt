package com.personalization.demo.shop

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.updateLayoutParams
import com.personalization.Rees46
import com.personalization.demo.BuildConfig
import com.personalization.demo.R
import com.personalization.demo.openGameLink
import com.personalization.demo.openLinkIntent

/**
 * The "shop only" demo — the launcher activity of the `shop` build type (see `src/shop/AndroidManifest.xml`):
 * the demo shop full screen, without the API / UI Kit tabs and the developer buttons. The SDK is the
 * same shop instance [com.personalization.demo.DemoApplication] initializes for the full demo.
 *
 * Stories links (`rees46://…`, `https://demo.rees46.ru/…`) open their campaign over the shop, on a cold
 * start and while the shop is open; a product tapped in that campaign opens its page in the shop. The
 * game link (`rees46://game`) opens the game over the shop, so does a popup's or a story's one.
 *
 * No action bar, edge to edge: the system bars are transparent, with icons for the light or dark theme,
 * and the shop's screens make room for them themselves. The status bar shows the surface of the screen
 * on top, as in the full demo.
 */
class ShopActivity : AppCompatActivity() {

    private lateinit var shop: DemoShop

    /** System back walks the shop's own stack; at Home it falls through to the system. */
    private val shopBack = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            if (shop.back()) return
            isEnabled = false
            onBackPressedDispatcher.onBackPressed()
            isEnabled = true
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val container = FrameLayout(this)
        // Under the transparent status bar a strip of the top screen's surface, so the page scrolls
        // under it rather than under the bar's icons.
        val statusBar = View(this)
        setContentView(FrameLayout(this).apply {
            addView(container, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            addView(statusBar, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, 0, Gravity.TOP))
        })
        statusBar.onSystemBars { top, _ -> statusBar.updateLayoutParams { height = top } }
        shop = DemoShop(
            context = this,
            sdk = Rees46.instance(BuildConfig.SHOP_ID),
            shopId = BuildConfig.SHOP_ID,
            storiesCode = getString(R.string.shop_stories_code),
            container = container,
            shopSecret = BuildConfig.SHOP_SECRET
        )
        // Popups v3: every screen of the shop reports its code; a product of a popup's recommendations
        // opens here, in the shop.
        shop.onScreen = { screen ->
            // A screen without a code reports its own (the kit's account, orders, favorites and subscriptions screens).
            screen?.let(shop.sdk.popups::screenOpened)
            statusBar.setBackgroundColor(shop.topColor)
        }
        shop.sdk.popups.productHandler = { product ->
            shop.open(ShopRoute.Product(product.id))
            true
        }
        // A popup's game link opens the game over the shop, not through the system, and the popup closes,
        // as after a product; the other links go on as before.
        shop.sdk.popups.linkHandler = { url -> openGameLink(this, url) }
        shop.start(savedInstanceState?.getBundle(STATE_SHOP))
        onBackPressedDispatcher.addCallback(this, shopBack)
        // A recreated activity (rotation, theme) must not handle its push or link again.
        if (savedInstanceState == null) handle(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    /** A tapped push reports its click, as in the full demo; a stories link opens its campaign, the game link the game. */
    private fun handle(intent: Intent?) {
        intent?.extras
            ?.takeIf { it.getString("NOTIFICATION_TYPE") != null || it.getString("NOTIFICATION_ID") != null }
            ?.let { shop.sdk.notificationClicked(it) }
        openLinkIntent(this, intent, BuildConfig.SHOP_ID, shop.storiesClicks)
    }

    override fun onDestroy() {
        // The handlers hold this activity and its shop; a recreated activity sets its own.
        shop.sdk.popups.productHandler = null
        shop.sdk.popups.linkHandler = null
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBundle(STATE_SHOP, shop.save())
    }

    private companion object {
        const val STATE_SHOP = "shop"
    }
}
