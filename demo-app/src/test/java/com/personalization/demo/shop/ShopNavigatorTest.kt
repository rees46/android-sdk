package com.personalization.demo.shop

import android.app.Activity
import android.content.Context
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import com.personalization.ui.widgets.PersonalizationProfileForm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The shop's stack with the real navigator: a screen leaves it wherever it is, also when the stack holds it wrapped,
 * as the shop wraps every screen in the Header.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ShopNavigatorTest {

    private val context: Context = RuntimeEnvironment.getApplication()
    private val container = FrameLayout(context)

    private class Plain(context: Context) : ShopScreen {
        override val view: View = View(context)
    }

    /** As the shop's HeaderedScreen: its own view, the screen inside. */
    private class Wrapped(context: Context, override val inner: ShopScreen) : ShopScreen {
        override val view: View = FrameLayout(context)
    }

    /** The inner screen of every route, as the screen itself knows it. */
    private val inners = mutableMapOf<ShopRoute, ShopScreen>()

    private val navigator = ShopNavigator(container, { route, _ ->
        Wrapped(context, Plain(context).also { inners[route] = it })
    })

    @Test
    fun `Personal info under a second Account leaves the stack by its inner screen, and back skips it`() {
        navigator.push(ShopRoute.Home)
        navigator.push(ShopRoute.Account)
        navigator.push(ShopRoute.Profile)
        val profile = inners.getValue(ShopRoute.Profile)
        navigator.push(ShopRoute.Account)
        assertEquals(4, container.childCount)

        navigator.remove(profile)
        assertEquals(3, container.childCount)
        assertEquals(ShopRoute.Account, navigator.top)
        assertTrue(navigator.pop())
        assertEquals("back goes to the first Account", ShopRoute.Account, navigator.top)
        assertTrue(navigator.pop())
        assertEquals(ShopRoute.Home, navigator.top)
        assertFalse(navigator.pop())
    }

    @Test
    fun `on top it leaves as back, the one under it shows again, a second removal changes nothing`() {
        navigator.push(ShopRoute.Home)
        navigator.push(ShopRoute.Account)
        navigator.push(ShopRoute.Profile)
        val profile = inners.getValue(ShopRoute.Profile)
        navigator.remove(profile)
        assertEquals(ShopRoute.Account, navigator.top)
        assertEquals(View.VISIBLE, navigator.topScreen?.view?.visibility)
        navigator.remove(profile)
        assertEquals(ShopRoute.Account, navigator.top)
        assertEquals(2, container.childCount)
    }

    /** The shop of the real messages screens, on the stub of messages. */
    private inner class Host(override val session: ShopSession, private val stack: () -> ShopNavigator) : MessagesHost {
        override val context: Context = this@ShopNavigatorTest.context
        override val shopId = "shop-1"
        override val inbox = ShopInbox(DemoInboxSource(delayMs = 0), InboxReads(MemoryStorage(), shopId))
        override fun open(route: ShopRoute) = stack().push(route)
        override fun close() {
            stack().pop()
        }

        override fun remove(screen: ShopScreen) = stack().remove(screen)
    }

    @Test
    fun `signed out or another customer — Messages and its group leave the stack from under a second Account`() {
        listOf<(ShopSession) -> Unit>({ it.logout() }, { it.signIn("70000000000") }).forEach { leave ->
            val session = ShopSession(MemoryStorage())
            session.signIn("79123456789")
            val window = FrameLayout(context)
            lateinit var stack: ShopNavigator
            val host = Host(session) { stack }
            stack = ShopNavigator(window, { route, _ ->
                val screen = when (route) {
                    ShopRoute.Messages -> ShopMessages(host)
                    is ShopRoute.MessageGroup -> ShopMessageGroup(host, route)
                    else -> Plain(context)
                }
                Wrapped(context, screen).also { (it.view as FrameLayout).addView(screen.view) }
            })
            Robolectric.buildActivity(Activity::class.java).setup().get().setContentView(window)
            listOf(ShopRoute.Home, ShopRoute.Account, ShopRoute.Messages, ShopRoute.MessageGroup("orders"), ShopRoute.Account)
                .forEach { stack.push(it) }
            idle()
            assertEquals(5, window.childCount)

            session.update(PersonalizationProfileForm("Anna", "", "79123456789", ""))
            idle()
            assertEquals("the same customer stays", 5, window.childCount)
            leave(session)
            idle()
            assertEquals(3, window.childCount)
            assertEquals(ShopRoute.Account, stack.top)
            assertTrue(stack.pop())
            assertEquals(ShopRoute.Account, stack.top)
        }
    }

    @Test
    fun `restored without a customer, Messages closes`() {
        val session = ShopSession(MemoryStorage())
        var closed = 0
        val view = View(context).apply { closeWithCustomer(session, null) { closed++ } }
        Robolectric.buildActivity(Activity::class.java).setup().get().setContentView(view)
        idle()
        assertEquals(1, closed)
    }

    @Test
    fun `a layout tells of every showing once`() {
        var shown = 0
        val layout = ShownLinearLayout(context) { shown++ }
        val host = FrameLayout(context).apply { addView(layout) }
        assertEquals(0, shown)
        Robolectric.buildActivity(Activity::class.java).setup().get().setContentView(host)
        idle()
        assertEquals(1, shown)
        host.visibility = View.GONE
        host.visibility = View.VISIBLE
        assertEquals(2, shown)
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
}
