package com.personalization.demo

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import com.personalization.demo.shop.DemoInboxSource
import com.personalization.demo.shop.InboxReads
import com.personalization.demo.shop.ShopInbox
import com.personalization.demo.shop.ShopStorage
import com.personalization.ui.components.PersonalizationToast
import com.personalization.ui.widgets.PersonalizationMessageGroupScreen
import com.personalization.ui.widgets.PersonalizationMessagesScreen

/*
 * The kit's messages screens with the demo shop's stub — with the shop's secret too: the gallery asks no server. What
 * is read here is kept by the exhibit only. No screen code (`screenName` null), so they look for no instance and send
 * nothing anywhere.
 */

private const val EXHIBIT_CUSTOMER = "exhibit"

/** What an exhibit keeps, gone with it. */
internal class ExhibitStorage : ShopStorage {
    private val values = mutableMapOf<String, String>()
    override fun read(key: String): String? = values[key]
    override fun write(key: String, value: String) {
        values[key] = value
    }

    override fun remove(key: String) {
        values.remove(key)
    }
}

private fun exhibitInbox() = ShopInbox(DemoInboxSource(), InboxReads(ExhibitStorage(), EXHIBIT_CUSTOMER))

/** The groups; "Mark all as read" puts the badges out. As tall as its content: the gallery scrolls it. */
internal fun Context.messagesScreen(): View = PersonalizationMessagesScreen(this).apply {
    screenName = null
    val inbox = exhibitInbox()
    loader = { inbox.groups(EXHIBIT_CUSTOMER) }
    onReadAll = { inbox.readAll(EXHIBIT_CUSTOMER) }
    onGroupClick = { group -> PersonalizationToast.show(this, group.title) }
    onBack = { PersonalizationToast.show(this, "Back") }
}

/** The feed of Orders in a window of its own height: it scrolls inside, from the newest message up. */
internal fun Context.messageGroupScreen(): View = FrameLayout(this).apply {
    val inbox = exhibitInbox()
    val screen = PersonalizationMessageGroupScreen(context).apply {
        screenName = null
        group = inbox.group(EXHIBIT_CUSTOMER, DemoInboxSource.ORDERS)
        loader = { page -> inbox.page(EXHIBIT_CUSTOMER, DemoInboxSource.ORDERS, page) }
        onRead = { messages -> inbox.read(EXHIBIT_CUSTOMER, messages.map { it.id }) }
        onBack = { PersonalizationToast.show(this, "Back") }
    }
    addView(screen, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(600)))
}
