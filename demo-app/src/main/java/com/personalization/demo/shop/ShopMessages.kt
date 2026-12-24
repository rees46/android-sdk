package com.personalization.demo.shop

import android.content.Context
import android.util.Log
import android.view.View
import android.widget.FrameLayout
import com.personalization.demo.openInBrowser
import com.personalization.ui.widgets.PersonalizationMessageGroupScreen
import com.personalization.ui.widgets.PersonalizationMessagesScreen

/**
 * [screen] belongs to the customer it was opened for ([openedFor], [ShopUser.customer]): signed out or another customer
 * signed in, it leaves the stack ([close]) wherever in it it is, as Personal info does. Hidden under another screen it
 * stays in the window and goes on following the session.
 */
internal fun View.closeWithCustomer(session: ShopSession, openedFor: String?, close: () -> Unit) {
    // After the dispatch it came from: not while the stack is being built or the view attached.
    val follow: () -> Unit = { if (openedFor == null || session.user?.customer != openedFor) post { close() } }
    addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) {
            session.addListener(follow)
            follow()
        }

        override fun onViewDetachedFromWindow(v: View) = session.removeListener(follow)
    })
}

/**
 * [load] for the customer a screen was opened for, only while it is the one signed in — before the request, so nothing
 * is asked for one who has left, and after it, so a late answer is not shown to another.
 */
internal suspend fun <T> ShopSession.loadFor(openedFor: String?, load: suspend (customer: String) -> T): T {
    if (openedFor == null || user?.customer != openedFor) throw InboxError("the customer has signed out")
    val answer = load(openedFor)
    if (user?.customer != openedFor) throw InboxError("the customer has signed out")
    return answer
}

/** What the screens of a signed-in customer need of the shop ([DemoShop]). */
internal interface CustomerHost {
    val context: Context
    val shopId: String
    val session: ShopSession
    fun open(route: ShopRoute)
    fun close()

    /** [screen] leaves the stack wherever it is in it. */
    fun remove(screen: ShopScreen)
}

/** What the messages screens need besides. */
internal interface MessagesHost : CustomerHost {
    val inbox: ShopInbox
}

/**
 * Messages (Figma, page PersonalAccount: Messages): the kit's messages screen with the groups of the shop's "backend"
 * ([ShopInbox]). A card opens the group's feed, the button of the title marks everything as read. It is the signed-in
 * customer's: signed out or another customer signed in, it leaves the stack. It reports its own code `messages`.
 */
internal class ShopMessages(private val shop: MessagesHost) : ShopScreen {

    private val session = shop.session
    private val openedFor = session.user?.customer

    private val screen = PersonalizationMessagesScreen(shop.context).apply {
        shopId = shop.shopId
        loader = { session.loadFor(openedFor, shop.inbox::groups) }
        onReadAll = { session.loadFor(openedFor, shop.inbox::readAll) }
        onBack = { shop.close() }
        onGroupClick = { group -> shop.open(ShopRoute.MessageGroup(group.id)) }
        onError = { error -> Log.w(TAG, "messages: ${inboxErrorLog(error)}") }
    }

    override val view: View = FrameLayout(shop.context).apply {
        setBackgroundColor(context.pageBackground())
        addView(screen, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        // The Header above takes the status bar; the screen keeps clear of the navigation bar.
        onSystemBars { _, bottom -> setPadding(0, 0, 0, bottom) }
        closeWithCustomer(session, openedFor) { shop.remove(this@ShopMessages) }
    }

    private companion object {
        const val TAG = "ShopMessages"
    }
}

/**
 * The feed of a group of messages (Figma, page PersonalAccount: Messages, the feed): the kit's message group screen with
 * the pages of [ShopInbox]. What it has shown is read, on the device and on the server. A tap on a message with a link
 * opens it in the browser; the others are not buttons. The customer's as [ShopMessages]; it reports `message_group`.
 */
internal class ShopMessageGroup(private val shop: MessagesHost, route: ShopRoute.MessageGroup) : ShopScreen {

    private val session = shop.session
    private val openedFor = session.user?.customer

    private val screen = PersonalizationMessageGroupScreen(shop.context).apply {
        shopId = shop.shopId
        openedFor?.let { group = shop.inbox.group(it, route.id) }
        loader = { page -> session.loadFor(openedFor) { customer -> shop.inbox.page(customer, route.id, page) } }
        onRead = { messages -> openedFor?.let { shop.inbox.read(it, messages.map { message -> message.id }) } }
        onMessageClick = { message ->
            openedFor?.let { shop.inbox.linkOf(it, message.id) }?.let { url -> openInBrowser(shop.context, url) }
        }
        onBack = { shop.close() }
        onError = { error -> Log.w(TAG, "message group: ${inboxErrorLog(error)}") }
    }

    override val view: View = FrameLayout(shop.context).apply {
        setBackgroundColor(context.pageBackground())
        addView(screen, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        onSystemBars { _, bottom -> setPadding(0, 0, 0, bottom) }
        closeWithCustomer(session, openedFor) { shop.remove(this@ShopMessageGroup) }
    }

    private companion object {
        const val TAG = "ShopMessages"
    }
}
