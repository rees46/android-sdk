package com.personalization.demo.shop

import android.content.Context
import android.view.View
import android.widget.FrameLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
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
}
