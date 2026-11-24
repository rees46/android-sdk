package com.personalization.ui.components

import android.content.Context
import android.view.View
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.personalization.R
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PersonalizationHeaderTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun header() = PersonalizationHeader(context).apply { text = "Demo Store" }

    private fun buttons(header: PersonalizationHeader) =
        header.descendants<PersonalizationButton>().filter { it.isVisibleUpTo(header) }

    private fun title(header: PersonalizationHeader): TextView =
        header.descendants<TextView>().first { it.text == "Demo Store" }

    private fun leftIn(root: View, view: View): Int {
        var left = 0
        var current: View = view
        while (current !== root) {
            left += current.left
            current = current.parent as View
        }
        return left
    }

    @Test
    fun `48 high, three buttons of 40, the title in the middle`() {
        val header = header().measured(402)
        header.assertSize(402, 48)
        header.assertPadding(16, 0, 16, 8)
        val (menu, cart, account) = buttons(header)
        listOf(menu, cart, account).forEach { it.assertSize(40, 40) }
        assertEquals(listOf(16, 302, 346), listOf(menu, cart, account).map { leftIn(header, it) })
        val title = title(header)
        title.assertText(18, 28, R.color.personalization_text_secondary)
        assertEquals(402 / 2, leftIn(header, title) + title.width / 2)
    }

    @Test
    fun `the title stays in the middle whatever buttons are shown`() {
        listOf<(PersonalizationHeader) -> Unit>(
            { it.showMenu = false }, { it.showCart = false }, { it.showAccount = false },
            { it.showMenu = false; it.showCart = false; it.showAccount = false }
        ).forEach { change ->
            val header = header().apply(change).measured(402)
            val title = title(header)
            assertEquals(402 / 2, leftIn(header, title) + title.width / 2)
        }
        val one = header().apply { showCart = false }.measured(402)
        assertEquals(listOf(16, 346), buttons(one).map { leftIn(one, it) })
        assertEquals(0, buttons(header().apply { showMenu = false; showCart = false; showAccount = false }).size)
    }

    @Test
    fun `the badge of the cart — top right, only with a count and only when allowed`() {
        val header = header()
        val badge = header.cartBadge
        assertEquals(View.GONE, badge.visibility)
        header.cartCount = 5
        assertEquals(View.VISIBLE, badge.visibility)
        assertEquals("5", badge.text.toString())
        assertEquals(PersonalizationBadge.Size.SM, badge.size)
        assertEquals(PersonalizationBadge.BadgeView.PRIMARY, badge.badgeView)
        header.measured(402)
        val cart = buttons(header)[1]
        assertEquals(leftIn(header, cart) + cart.width, leftIn(header, badge) + badge.width)
        assertEquals(0, badge.top)

        header.showCartCount = false
        assertEquals(View.GONE, badge.visibility)
        header.showCartCount = true
        header.cartCount = 0
        assertEquals(View.GONE, badge.visibility)
    }

    @Test
    fun `callbacks and labels`() {
        val header = header().apply { cartCount = 5 }
        val events = mutableListOf<String>()
        header.onMenu = { events += "menu" }
        header.onCart = { events += "cart" }
        header.onAccount = { events += "account" }
        buttons(header).forEach { it.performClick() }
        assertEquals(listOf("menu", "cart", "account"), events)
        assertEquals(listOf("Menu", "Cart: 5", "Account"), buttons(header).map { it.contentDescription })
        header.cartCount = 0
        assertEquals("Cart", buttons(header)[1].contentDescription)
        assertEquals("android.widget.Button", buttons(header)[0].node().className)
    }
}
