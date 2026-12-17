package com.personalization.demo.shop

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.util.Log
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import com.personalization.R as SdkR
import com.personalization.ui.components.PersonalizationMenuItem
import com.personalization.ui.components.PersonalizationPageTitle
import com.personalization.ui.widgets.PersonalizationSubscriptionLink
import com.personalization.ui.widgets.PersonalizationSubscriptionsScreen

/**
 * Account — a stand-in of the demo until the kit has the account's main screen: the kit's page title and a
 * list of the kit's menu items, one per account screen there is — Favorites, Subscriptions. Opened by the
 * Header's account button.
 */
internal class ShopAccount(private val shop: DemoShop) : ShopScreen {

    override val view: View = ScrollView(shop.context).apply {
        setBackgroundColor(context.pageBackground())
        val padding = context.dp(16)
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, 0, padding, padding)
            addView(PersonalizationPageTitle(context).apply {
                text = ACCOUNT_TITLE_TEXT
                setPadding(0, 0, 0, 0)
                onBack = { shop.close() }
            })
            item(FAVORITES_TEXT, SdkR.drawable.personalization_ic_heart) { shop.open(ShopRoute.Favorites) }
            item(SUBSCRIPTIONS_TEXT, SdkR.drawable.personalization_ic_envelope) { shop.open(ShopRoute.Subscriptions) }
        })
        // The Header above takes the status bar; the list keeps clear of the navigation bar.
        onSystemBars { _, bottom -> setPadding(0, 0, 0, bottom) }
    }

    private fun LinearLayout.item(label: String, icon: Int, open: () -> Unit) {
        addView(
            PersonalizationMenuItem(context).apply {
                text = label
                this.icon = icon
                setOnClickListener { open() }
            },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = context.dp(16) }
        )
    }

    private companion object {
        const val ACCOUNT_TITLE_TEXT = "Account"
        const val FAVORITES_TEXT = "Favorites"
        const val SUBSCRIPTIONS_TEXT = "Subscriptions"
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
