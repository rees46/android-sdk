package com.personalization.ui.components

import android.content.Context
import android.view.View
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The heart of a product card, and the favorites of the lists made of cards. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PersonalizationFavoritesTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun card(type: PersonalizationProductCard.Type) = PersonalizationProductCard(context).apply {
        this.type = type
        name = "Product"
        price = "Price"
        discount = "-15%"
    }

    private fun heart(view: View) = view.descendants<PersonalizationHeartBadge>().single()

    private fun imageBadge(card: View) = card.descendants<PersonalizationBadge>().first { it.parent === heart(card).parent }

    private fun width(type: PersonalizationProductCard.Type) = if (type == PersonalizationProductCard.Type.LIST) 391 else 220

    @Test
    fun `no heart without a callback, and the discount stays in its corner`() {
        val insets = mapOf(
            PersonalizationProductCard.Type.CAROUSEL to 8, PersonalizationProductCard.Type.GRID to 4
        )
        PersonalizationProductCard.Type.values().forEach { type ->
            val card = card(type).apply { isFavorite = true }.measured(width(type))
            assertEquals(type.name, View.GONE, heart(card).visibility)
            val inset = insets[type] ?: return@forEach
            val badge = imageBadge(card)
            val frame = badge.parent as View
            assertEquals(type.name, listOf(inset, frame.width - inset), listOf(badge.top, badge.right))
        }
    }

    @Test
    fun `a heart of 24 in the top right corner of the image in every type, the discount under the image's left`() {
        PersonalizationProductCard.Type.values().forEach { type ->
            val card = card(type).apply { onFavoriteChange = {} }.measured(width(type))
            val heart = heart(card)
            val frame = heart.parent as View
            heart.assertSize(24, 24)
            assertEquals(type.name, listOf(4, frame.width - 4), listOf(heart.top, heart.right))
            if (type == PersonalizationProductCard.Type.LIST) return@forEach
            val badge = imageBadge(card)
            assertEquals(type.name, listOf(4, frame.height - 4), listOf(badge.left, badge.bottom))
            card.onFavoriteChange = null
            card.measured(width(type))
            assertEquals(type.name, View.GONE, heart.visibility)
            assertTrue(badge.top <= 8 && badge.right >= frame.width - 8)
        }
    }

    @Test
    fun `a tap on the heart flips it and does not click the card`() {
        val events = mutableListOf<String>()
        val card = card(PersonalizationProductCard.Type.GRID).apply {
            onClick = { events += "card" }
            onFavoriteChange = { events += "favorite $it" }
        }
        card.measured(161)
        heart(card).performClick()
        assertTrue(card.isFavorite)
        heart(card).performClick()
        assertFalse(card.isFavorite)
        assertEquals(listOf("favorite true", "favorite false"), events)
        assertEquals("android.widget.CheckBox", heart(card).node().className)
    }

    // --- lists

    private val products = (0 until 40).map { PersonalizationProduct(id = "$it", name = "Item $it", price = "$it") }

    private fun cards(view: View): Map<String, PersonalizationProductCard> =
        view.descendants<PersonalizationProductCard>().associateBy { it.name.toString().removePrefix("Item ") }

    private fun checkList(
        view: View,
        height: Int? = null,
        setProducts: (List<PersonalizationProduct>) -> Unit,
        getIds: () -> Set<String>,
        setIds: (Set<String>) -> Unit,
        setListener: (((PersonalizationProduct, Boolean) -> Unit)?) -> Unit
    ) {
        fun layOut() = view.measured(402, height)
        setProducts(products)
        setIds(setOf("1"))
        layOut()
        assertTrue(cards(view).values.all { heart(it).visibility == View.GONE })

        val events = mutableListOf<String>()
        setListener { product, favorite -> events += "${product.id} $favorite" }
        layOut()
        assertTrue(cards(view).values.all { heart(it).visibility == View.VISIBLE })
        assertEquals(listOf("1"), cards(view).filterValues { it.isFavorite }.keys.toList())

        // A tap flips the heart and the set of the view at once.
        heart(cards(view).getValue("0")).performClick()
        heart(cards(view).getValue("1")).performClick()
        assertEquals(listOf("0 true", "1 false"), events)
        assertEquals(setOf("0"), getIds())
        layOut()
        assertEquals(listOf("0"), cards(view).filterValues { it.isFavorite }.keys.toList())

        // Bound again, the cards read the set; the set of the host wins.
        setProducts(products.take(10))
        layOut()
        assertEquals(setOf("0"), cards(view).filterValues { it.isFavorite }.keys)
        setIds(setOf("2"))
        layOut()
        assertEquals(setOf("2").filter { it in cards(view).keys }.toSet(), cards(view).filterValues { it.isFavorite }.keys)

        setListener(null)
        layOut()
        assertTrue(cards(view).values.all { heart(it).visibility == View.GONE })
    }

    @Test
    fun `the carousel`() {
        val view = PersonalizationProductsCarousel(context)
        checkList(view, 500, { view.products = it }, { view.favoriteIds }, { view.favoriteIds = it }, { view.onFavoriteChange = it })
    }

    @Test
    fun `the grid, also after a change of the view`() {
        val view = PersonalizationProductsGrid(context)
        checkList(view, 900, { view.products = it }, { view.favoriteIds }, { view.favoriteIds = it }, { view.onFavoriteChange = it })
        view.onFavoriteChange = { _, _ -> }
        view.view = PersonalizationProductsGrid.View.LIST
        view.measured(402, 900)
        assertEquals(setOf("2"), cards(view).filterValues { it.isFavorite }.keys)
        assertTrue(cards(view).values.all { heart(it).visibility == View.VISIBLE })
    }

    @Test
    fun `the block shares the set between its layouts`() {
        val view = PersonalizationProductsBlock(context)
        checkList(view, null, { view.products = it }, { view.favoriteIds }, { view.favoriteIds = it }, { view.onFavoriteChange = it })
        view.onFavoriteChange = { _, _ -> }
        view.favoriteIds = emptySet()
        view.measured(402)
        heart(cards(view).getValue("0")).performClick()
        view.layout = PersonalizationProductsBlock.Layout.LIST
        view.measured(402)
        assertEquals(setOf("0"), cards(view).filterValues { it.isFavorite }.keys)
        heart(cards(view).getValue("3")).performClick()
        assertEquals(setOf("0", "3"), view.favoriteIds)
    }

    @Test
    fun `the catalog, also after a change of the view`() {
        val view = PersonalizationCatalog(context)
        checkList(view, 900, { view.products = it }, { view.favoriteIds }, { view.favoriteIds = it }, { view.onFavoriteChange = it })
        view.onFavoriteChange = { _, _ -> }
        view.view = PersonalizationProductsGrid.View.LIST
        view.measured(402, 900)
        assertEquals(setOf("2"), cards(view).filterValues { it.isFavorite }.keys)
    }

    @Test
    fun `cards that come by scrolling and by the next page read the set`() {
        val grid = PersonalizationProductsGrid(context).apply {
            view = PersonalizationProductsGrid.View.LIST
            products = this@PersonalizationFavoritesTest.products.take(20)
            onFavoriteChange = { _, _ -> }
            favoriteIds = setOf("19", "30")
        }
        grid.measured(402, 600)
        grid.scrollToPosition(19)
        grid.measured(402, 600)
        assertTrue(cards(grid).getValue("19").isFavorite)
        assertEquals(setOf("19"), cards(grid).filterValues { it.isFavorite }.keys)
        grid.products = products
        grid.scrollToPosition(30)
        grid.measured(402, 600)
        assertTrue(cards(grid).getValue("30").isFavorite)
    }

    @Test
    fun `a change of favorites does not bind the cards again`() {
        var images = 0
        val grid = PersonalizationProductsGrid(context).apply {
            imageLoader = { _, _ -> images++ }
            products = this@PersonalizationFavoritesTest.products.take(4)
            onFavoriteChange = { _, _ -> }
        }
        grid.measured(402, 900)
        val before = images
        heart(cards(grid).getValue("0")).performClick()
        grid.favoriteIds = setOf("1", "2")
        grid.measured(402, 900)
        assertEquals(before, images)
        assertEquals(setOf("1", "2"), cards(grid).filterValues { it.isFavorite }.keys)
    }

    @Test
    fun `a set the host keeps and changes later does not change the list behind its back`() {
        val ids = mutableSetOf("1")
        val adapter = PersonalizationProductsAdapter(PersonalizationProductCard.Type.GRID)
        adapter.items = products
        adapter.favoriteIds = ids
        ids += "2"
        assertEquals(setOf("1"), adapter.favoriteIds)
    }
}
