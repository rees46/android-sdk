package com.personalization.demo

import android.content.Context
import android.text.InputType
import android.widget.EditText
import androidx.appcompat.app.AlertDialog
import com.personalization.SDK

/**
 * Screen codes the demo reports to popups v3 (`sdk.popups.screenOpened`) — the codes a marketer puts
 * into a popup's `target_screens`.
 */
internal object DemoScreens {
    // The shop: both the full demo's "Shop" tab and the shop-only build.
    const val HOME = "home"
    const val CATEGORY = "category"
    const val PRODUCT = "product"
    const val SEARCH = "search"
    const val CART = "cart"
    const val ORDER_PLACED = "order_placed"
    // "account", "favorites", "subscriptions", "login", "registration" and "profile" — the kit's screens report
    // them themselves (PersonalizationAccountScreen.screenName, PersonalizationFavoritesScreen.screenName,
    // PersonalizationSubscriptionsScreen.screenName, PersonalizationLoginScreen.screenName,
    // PersonalizationRegistrationScreen.screenName, PersonalizationProfileEditScreen.screenName).

    // The other tabs of the full demo; its first tab, the API one, is its home.
    const val UI_KIT = "ui_kit"
    const val LEGACY_UI = "legacy_ui"
    const val MULTI_INSTANCE = "multi_instance"
}

/**
 * Popups of the demo shop that its Home shows by hand, from the popup button of the header (`popups.show`,
 * no trigger, screens or frequency): id → the title of the menu item. A new popup is one more line.
 */
internal val DEMO_POPUPS: Map<Int, String> = linkedMapOf(
    181 to "#181 Banner · top",
    182 to "#182 Modal · center",
    185 to "#185 Fullscreen"
)

/**
 * Popups v3 on for the demo shop. They sleep until the host turns them on; the demo also asks not to
 * wait for the `popups_v3` flag of `/init`, so they work whatever the shop's setting. The engine
 * decisions go to the SDK log (debug).
 */
internal fun SDK.enablePopupsV3() {
    popups.appHost = STORIES_API_V3_DOMAIN
    popups.debug = true
    popups.ignoreInitFlag = true
    popups.enabled = true
}

/** A newly published design can be checked without changing the bundled examples. */
internal fun showPopupById(context: Context, show: (Int) -> Unit): AlertDialog {
    val field = EditText(context).apply {
        inputType = InputType.TYPE_CLASS_NUMBER
        hint = "Popup ID"
    }
    val dialog = AlertDialog.Builder(context)
        .setTitle("Show popup")
        .setView(field)
        .setNegativeButton(android.R.string.cancel, null)
        .setPositiveButton("Show", null)
        .show()
    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
        val id = field.text.toString().toIntOrNull()
        if (id == null || id <= 0) {
            field.error = "Enter a positive popup ID"
        } else {
            dialog.dismiss()
            show(id)
        }
    }
    return dialog
}
