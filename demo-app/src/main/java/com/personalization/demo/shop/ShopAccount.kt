package com.personalization.demo.shop

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.util.Log
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.personalization.ui.components.PersonalizationButton
import com.personalization.ui.components.PersonalizationPageTitle
import com.personalization.ui.widgets.PersonalizationAccountScreen
import com.personalization.ui.widgets.PersonalizationProfileEditScreen
import com.personalization.ui.widgets.PersonalizationSubscriptionLink
import com.personalization.ui.widgets.PersonalizationSubscriptionsScreen

/** What Account needs of the shop ([DemoShop]): the numbers of both screens it opens, and who is signed in. */
internal interface AccountHost : MessagesHost, ReviewsHost {
    val auth: ShopAuth
}

/**
 * Account (Figma, page PersonalAccount: Main): the kit's account main screen under the shop's Header, opened by
 * its account button. The menu has the account screens the kit has — "Orders" opens the kit's orders screen,
 * "Favorites" the kit's favorites screen, "Subscriptions" the kit's subscriptions screen, and for a signed-in customer
 * "Messages" the kit's messages screen, with the number of the unread ([MessagesBadge]), and "Reviews" the kit's reviews
 * screen, with the number of the products waiting for one ([ReviewsBadge]); both numbers are new on every showing. No
 * loyalty card: the screen shows only the items it has handlers for. It reports its own code `account` to popups v3.
 *
 * Signed out, the kit's "Log in" button stands where the profile card goes and opens the login ([ShopLogin]).
 * Signed in ([ShopSession]), the kit's profile card shows the first and the last name — the phone when there is no
 * name — with the phone under it, its pencil opens Personal info ([ShopProfileEdit]), and "Log out" signs the demo
 * out: only its own state goes, the favorites and the orders stay and `deleteUserCredentials` is not called. The
 * screen follows the session while it is in the window, so coming back from the login or Personal info finds it as
 * it is now.
 *
 * The kit's screen has no title of its own, as the mock-up; the demo puts the kit's page title with "back" over
 * it, as on the other account screens, so the screen can be left without the system back.
 */
internal class ShopAccount(private val shop: AccountHost) : ShopScreen {

    private val session = shop.auth.session

    internal val screen = PersonalizationAccountScreen(shop.context).apply {
        shopId = shop.shopId
        onOrders = { shop.open(ShopRoute.Orders) }
        onFavorites = { shop.open(ShopRoute.Favorites) }
        onSubscriptions = { shop.open(ShopRoute.Subscriptions) }
    }

    /** "Log in" of a signed-out customer: the kit's button with the screen's side margins. */
    internal val logIn = PersonalizationButton(shop.context).apply {
        size = PersonalizationButton.Size.LG
        buttonView = PersonalizationButton.ButtonView.PRIMARY
        text = LOG_IN_TEXT
        setOnClickListener { shop.open(ShopRoute.Login) }
    }

    private val badges = listOf(
        MessagesBadge(session, shop.inbox, log = { Log.w(TAG, it) }) { unread -> screen.messagesBadge = unread },
        ReviewsBadge(session, shop.reviews, log = { Log.w(TAG, it) }) { waiting -> screen.reviewsBadge = waiting }
    )

    private val sessionListener: () -> Unit = {
        render()
        refreshShown()
    }

    /** An answer to a review that came after its screen had gone, or late orders. */
    private val changeListener: () -> Unit = ::refreshShown

    override val view: View = ShownLinearLayout(shop.context) { refreshBadges() }.apply {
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
        addView(
            logIn,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                setMargins(padding, padding, padding, 0)
            }
        )
        addView(screen, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        // The Header above takes the status bar; the screen keeps clear of the navigation bar.
        onSystemBars { _, bottom -> setPadding(0, 0, 0, bottom) }
        addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                session.addListener(sessionListener)
                shop.reviews.addListener(changeListener)
                render()
            }

            override fun onViewDetachedFromWindow(v: View) {
                session.removeListener(sessionListener)
                shop.reviews.removeListener(changeListener)
                badges.forEach { it.stop() }
            }
        })
    }

    init {
        render()
    }

    private fun refreshBadges() = badges.forEach { it.refresh() }

    /** Under another screen the numbers wait for the next showing. */
    private fun refreshShown() {
        if (view.isShown) refreshBadges()
    }

    private fun render() {
        val state = accountStateOf(session.user?.let { it.copy(phone = demoPhoneText(it.phone)) }) { shop.open(ShopRoute.Profile) }
        screen.profile = state.profile
        screen.onMessages = if (state.signedIn) { { shop.open(ShopRoute.Messages) } } else null
        screen.onReviews = if (state.signedIn) { { shop.open(ShopRoute.Reviews) } } else null
        screen.onLogout = if (state.signedIn) shop.auth::logout else null
        logIn.visibility = if (state.signedIn) View.GONE else View.VISIBLE
    }

    private companion object {
        const val TAG = "ShopAccount"
        const val ACCOUNT_TITLE_TEXT = "Account"
        const val LOG_IN_TEXT = "Log in"
    }
}

/**
 * Personal info (Figma, page PersonalAccount: Profile edit): the kit's profile edit with the signed-in customer of the
 * device ([profileFormOf]) — the first and the last name, the phone as on the code step ([demoPhoneText]) and the
 * e-mail. The phone has the check while it is the one confirmed by the code ([ShopUser.phoneConfirmed]); an e-mail the
 * demo cannot confirm, so there is no "Confirm e-mail" (no `onConfirmEmail`: REES46 has no such call). The phone is
 * checked as on the login ([demoPhoneError]) when it is not empty. Save writes the SDK's profile and then keeps the
 * customer on the device ([ShopAuth.saveProfile]); Account, under it, follows the session. The screen belongs to the
 * customer it was opened for: signed out or another customer signed in, it leaves the stack. It reports its own code
 * `profile`.
 */
internal class ShopProfileEdit(private val shop: DemoShop) : ShopScreen {

    private val session = shop.auth.session

    /** The customer it was opened for: another one never sees or saves these fields. */
    private val openedFor = session.user?.customer

    private val screen = PersonalizationProfileEditScreen(shop.context).apply {
        shopId = shop.shopId
        validatePhone = ::demoPhoneError
        formatPhone = ::demoPhoneText
        emailVerified = false
        onBack = { shop.close() }
        save = { form -> shop.auth.saveProfile(form, openedFor) }
    }

    private val sessionListener: () -> Unit = { follow() }

    override val view: View = FrameLayout(shop.context).apply {
        setBackgroundColor(context.pageBackground())
        addView(screen, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        // The Header above takes the status bar; the screen and its Save keep clear of the navigation bar and the
        // keyboard.
        onSystemBars { _, bottom -> setPadding(0, 0, 0, bottom) }
        // Hidden under another screen (the Header's account button opens Account over it) it stays in the window and
        // goes on following the session.
        addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                session.addListener(sessionListener)
                follow()
            }

            override fun onViewDetachedFromWindow(v: View) {
                session.removeListener(sessionListener)
            }
        })
    }

    init {
        follow()
    }

    /**
     * The session as it is now ([profileEditUpdate]): the same customer's newer data replace the fields (only when they
     * differ: the screen's own save leaves them as they are), signed out or another customer — the screen leaves the
     * stack, wherever in it it is.
     */
    private fun follow() {
        when (val update = profileEditUpdate(openedFor, session.user)) {
            // After the dispatch it came from: not while the stack is being built or the view attached.
            ProfileEditUpdate.Close -> view.post { shop.remove(this) }
            is ProfileEditUpdate.Show -> {
                if (screen.profile != update.form) screen.profile = update.form
                screen.phoneVerified = update.phoneVerified
            }
        }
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
