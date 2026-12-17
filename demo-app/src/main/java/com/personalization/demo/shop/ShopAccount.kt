package com.personalization.demo.shop

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.util.Log
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.personalization.ui.components.PersonalizationPageTitle
import com.personalization.ui.widgets.PersonalizationAccountScreen
import com.personalization.ui.widgets.PersonalizationSubscriptionLink
import com.personalization.ui.widgets.PersonalizationSubscriptionsScreen

/**
 * Account (Figma, page PersonalAccount: Main): the kit's account main screen under the shop's Header, opened by
 * its account button. The menu has the account screens the kit has — "Orders" opens the kit's orders screen,
 * "Favorites" the kit's favorites screen, "Subscriptions" the kit's subscriptions screen. No messages or reviews
 * yet, and no sign-in — so no profile, no loyalty card and no "Log out": the screen shows only the items it has
 * handlers for. It reports its own code `account` to popups v3.
 *
 * The kit's screen has no title of its own, as the mock-up; the demo puts the kit's page title with "back" over
 * it, as on the other account screens, so the screen can be left without the system back.
 */
internal class ShopAccount(private val shop: DemoShop) : ShopScreen {

    private val screen = PersonalizationAccountScreen(shop.context).apply {
        shopId = shop.shopId
        onOrders = { shop.open(ShopRoute.Orders) }
        onFavorites = { shop.open(ShopRoute.Favorites) }
        onSubscriptions = { shop.open(ShopRoute.Subscriptions) }
    }

    override val view: View = LinearLayout(shop.context).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(context.pageBackground())
        val padding = context.dp(16)
        addView(
            PersonalizationPageTitle(context).apply {
                text = ACCOUNT_TITLE_TEXT
                setPadding(padding, 0, padding, 0)
                onBack = { shop.close() }
            },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        )
        addView(screen, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        // The Header above takes the status bar; the screen keeps clear of the navigation bar.
        onSystemBars { _, bottom -> setPadding(0, 0, 0, bottom) }
    }

    private companion object {
        const val ACCOUNT_TITLE_TEXT = "Account"
    }
}

/**
 * Subscriptions (Figma, page PersonalAccount: Subscriptions and its Alert): the kit's subscriptions screen as
 * it is. It loads and saves the subscriptions of this device's customer itself (`sdk.subscriptions.check` and
 * `manage`) and reports its own code `subscriptions` to popups v3. The links of the layout open the shop's
 * site, the support address a mail app. No rows of the host here: the API has no call channels.
 */
internal class ShopSubscriptions(private val shop: DemoShop) : ShopScreen {

    private val screen = PersonalizationSubscriptionsScreen(shop.context).apply {
        shopId = shop.shopId
        onBack = { shop.close() }
        links = SUBSCRIPTION_LINKS.map { (title, url) -> PersonalizationSubscriptionLink(title, url) }
        contacts = SUPPORT_EMAIL
        onContactClick = { email -> writeTo(email) }
        onError = { error -> Log.w(TAG, "subscriptions: ${error.message}") }
    }

    override val view: View = FrameLayout(shop.context).apply {
        setBackgroundColor(context.pageBackground())
        addView(screen, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        // The Header above takes the status bar; the screen keeps clear of the navigation bar.
        onSystemBars { _, bottom -> setPadding(0, 0, 0, bottom) }
    }

    private fun writeTo(email: String) {
        try {
            shop.context.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$email")))
        } catch (_: ActivityNotFoundException) {
            Log.w(TAG, "No mail app for $email")
        }
    }

    private companion object {
        const val TAG = "ShopSubscriptions"
    }
}

/** The links of the subscriptions screen: title → address. The layout's documents; the demo opens the site. */
internal val SUBSCRIPTION_LINKS: List<Pair<String, String>> = listOf(
    "Mailing rules" to "https://rees46.ru",
    "Privacy policy" to "https://rees46.ru",
    "Advertising consent" to "https://rees46.ru"
)

/** The support address of the layout's Contacts block. */
internal const val SUPPORT_EMAIL = "support@demostore.ru"
