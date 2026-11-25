package com.personalization.ui.components

import android.content.Context
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.personalization.R
import com.personalization.ui.components.PersonalizationOrderCard.Product
import com.personalization.ui.components.PersonalizationOrderCard.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The order card and the product preview it is made of. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PersonalizationOrderCardTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private val loaded = mutableListOf<String>()

    private fun card(configure: PersonalizationOrderCard.() -> Unit = {}) = PersonalizationOrderCard(context).apply {
        imageLoader = { _, url -> loaded += url }
        title = "Order info"
        delivery = "Delivery info"
        products = listOf(
            Product("500 ₽", "https://shop.test/1.jpg", "2 pcs"), Product("1 500 ₽", null, "1 pc"),
            Product("350 ₽", "https://shop.test/3.jpg"), Product("1 500 ₽")
        )
        configure()
    }

    private fun full(configure: PersonalizationOrderCard.() -> Unit = {}) = card {
        actionText = "Rate the products"
        onAction = {}
        configure()
    }

    private fun text(view: View, text: String) = view.descendants<TextView>().first { it.text.toString() == text }
    private fun products(card: View) = card.descendants<PersonalizationOrderProduct>()
    private fun button(card: View) = card.descendants<PersonalizationButton>().single()
    private fun scroll(card: View) = card.descendants<HorizontalScrollView>().single()
    private fun bar(card: PersonalizationOrderCard) = (card.getChildAt(0) as android.view.ViewGroup).getChildAt(0)

    private fun at(root: View, view: View): Pair<Int, Int> {
        var left = 0
        var top = 0
        var current: View = view
        while (current !== root) {
            left += current.left
            top += current.top
            current = current.parent as View
        }
        return left to top
    }

    @Test
    fun `a product preview`() {
        val view = PersonalizationOrderProduct(context).apply { price = "500 ₽"; quantityText = "2 pcs" }.measured()
        view.assertSize(100, 128)
        view.image.assertSize(100, 100)
        assertTrue(view.image.clipToOutline)
        text(view, "500 ₽").assertText(16, 24, R.color.personalization_text_primary)
        val badge = view.descendants<PersonalizationBadge>().single()
        assertEquals(PersonalizationBadge.Size.SM to PersonalizationBadge.BadgeView.SECONDARY, badge.size to badge.badgeView)
        assertEquals(4 to 96, at(view, badge).first to at(view, badge).second + badge.height)
        view.quantityText = null
        assertEquals(View.GONE, badge.visibility)

        assertFalse(view.isClickable)
        var clicked = 0
        view.onClick = { clicked++ }
        view.performClick()
        assertEquals(1, clicked)
        view.onClick = null
        assertFalse(view.isClickable)
    }

    @Test
    fun `the geometry of the design`() {
        val card = full().measured(360)
        card.assertSize(360, 270)
        val title = text(card, "Order info")
        val delivery = text(card, "Delivery info")
        title.assertText(20, 28, R.color.personalization_text_primary)
        delivery.assertText(16, 20, R.color.personalization_text_primary)
        assertEquals(17 to 13, at(card, bar(card)))
        bar(card).assertSize(4, 48)
        assertEquals(2f, bar(card).radius()!!, 0f)
        assertEquals(33 to 13, at(card, title))
        assertEquals(33 to 41, at(card, delivery))
        assertEquals(listOf(17, 121, 225, 329), products(card).map { at(card, it).first })
        assertEquals(73, at(card, products(card)[0]).second)
        assertEquals(17 to 213, at(card, button(card)))
        button(card).assertSize(326, 40)
        assertEquals(PersonalizationButton.ButtonView.PRIMARY, button(card).buttonView)
        assertTrue(card.clipToOutline)
        assertEquals(null, card.background)
    }

    @Test
    fun `the products run under the right edge and the last one keeps the padding`() {
        val card = full().measured(360)
        val scroll = scroll(card)
        assertEquals(0 to 360, at(card, scroll).first to scroll.width)
        val row = scroll.getChildAt(0)
        assertEquals(17, row.width - products(card).last().right)
        assertTrue(scroll.canScrollHorizontally(1))
        assertFalse(card(configure = { products = products.take(2) }).measured(360).let { scroll(it).canScrollHorizontally(1) })
    }

    @Test
    fun `the status colours the bar`() {
        val expected = mapOf(
            Status.NEUTRAL to R.color.personalization_semantic_neutral_subtle,
            Status.INFO to R.color.personalization_semantic_info,
            Status.SUCCESS to R.color.personalization_semantic_success,
            Status.WARNING to R.color.personalization_semantic_warning,
            Status.DANGER to R.color.personalization_semantic_danger
        )
        assertEquals(Status.values().toSet(), expected.keys)
        val card = card()
        assertEquals(Status.NEUTRAL, card.status)
        expected.forEach { (status, color) ->
            card.status = status
            assertEquals(status.name, context.token(color), bar(card).fill())
        }
    }

    @Test
    @Config(qualifiers = "night")
    fun `the dark theme`() {
        assertEquals(0xFF333333.toInt(), bar(card()).fill())
        text(card(), "Order info").assertText(20, 28, R.color.personalization_text_primary)
    }

    @Test
    fun `optional parts`() {
        val card = PersonalizationOrderCard(context).apply { title = "Order info"; actionText = "Rate" }.measured(360)
        assertEquals(listOf("Order info"), card.shownTexts())
        assertEquals(13 + 28 + 17, card.height)
        bar(card).assertSize(4, 28)
        assertFalse(scroll(card).isVisibleUpTo(card))
        card.onAction = {}
        assertEquals(listOf("Order info", "Rate"), card.shownTexts())
        card.products = listOf(Product("500 ₽"))
        assertTrue(scroll(card).isVisibleUpTo(card))
        card.products = emptyList()
        assertFalse(scroll(card).isVisibleUpTo(card))
    }

    @Test
    fun `images come through the loader of the host, and a product without one keeps the placeholder`() {
        val card = card()
        assertEquals(listOf("https://shop.test/1.jpg", "https://shop.test/3.jpg"), loaded)
        assertEquals(null, products(card)[1].descendants<ImageView>().first().drawable)
    }

    @Test
    fun `callbacks`() {
        val events = mutableListOf<String>()
        val card = full {
            onClick = { events += "card" }
            onProductClick = { events += "product $it" }
            onAction = { events += "action" }
        }
        card.performClick()
        products(card)[2].performClick()
        button(card).performClick()
        assertEquals(listOf("card", "product 2", "action"), events)
        card.products = listOf(Product("1 ₽"), Product("2 ₽"))
        products(card)[1].performClick()
        assertEquals("product 1", events.last())
        card.onProductClick = null
        assertFalse(products(card)[1].isClickable)
        card.onClick = null
        assertFalse(card.isClickable)
    }
}
