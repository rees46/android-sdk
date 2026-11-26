package com.personalization.ui.components

import android.content.Context
import android.view.View
import android.view.ViewGroup
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The catalogue is one scrolling list: header, cards and footer are its rows. Given a bounded
 * height it creates cards for what is on screen only, however many pages it holds.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PersonalizationCatalogTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `a long catalogue creates cards for the screen, not for every product`() {
        val catalog = PersonalizationCatalog(context).apply { products = products(200) }

        layOut(catalog)

        val cards = descendants<PersonalizationProductCard>(catalog).size
        assertTrue("expected a screenful of cards, got $cards", cards in 1..30)
    }

    @Test
    fun `scrolling to the end reuses cards instead of adding them`() {
        val catalog = PersonalizationCatalog(context).apply { products = products(200) }
        layOut(catalog)
        val before = descendants<PersonalizationProductCard>(catalog).size

        repeat(40) { catalog.scrollBy(0, 1500) }
        catalog.scrollToPosition(catalog.adapter!!.itemCount - 1)
        layOut(catalog)

        assertTrue(descendants<PersonalizationProductCard>(catalog).size <= before + 4)
        assertFalse("reached the end", catalog.canScrollVertically(1))
    }

    @Test
    fun `the loader takes the place of count and load more`() {
        val catalog = PersonalizationCatalog(context).apply {
            products = products(4)
            setCount("Showing", 4, "of", 40)
            loadMoreText = "Load more"
        }
        layOut(catalog)
        assertEquals(1, descendants<PersonalizationCount>(catalog).size)
        assertEquals(0, descendants<PersonalizationLoader>(catalog).size)

        catalog.isLoading = true
        layOut(catalog)

        assertEquals(0, descendants<PersonalizationCount>(catalog).size)
        assertEquals(1, descendants<PersonalizationLoader>(catalog).size)
        assertTrue(descendants<PersonalizationButton>(catalog).none { it.text == "Load more" })
    }

    @Test
    fun `no products and an empty text show the empty state under the header`() {
        val header = View(context)
        val catalog = PersonalizationCatalog(context).apply {
            setHeader(header)
            emptyText = "Nothing found"
        }

        layOut(catalog)

        assertEquals(1, descendants<PersonalizationEmptyState>(catalog).size)
        assertTrue(header.isAttachedToWindow || header.parent != null)
    }

    private fun checkEmptyIcon() {
        val catalog = PersonalizationCatalog(context).apply { emptyText = "No results for your request." }
        layOut(catalog)
        val empty = descendants<PersonalizationEmptyState>(catalog).single()
        val icon = empty.compoundDrawablesRelative[1]!!
        assertEquals(context.px(80), icon.bounds.width())
        assertEquals(context.px(80), icon.bounds.height())
        assertEquals(context.px(8), empty.compoundDrawablePadding)
        empty.assertText(18, 28, com.personalization.R.color.personalization_text_secondary)
        val color = context.token(com.personalization.R.color.personalization_semantic_neutral_subtle)
        val pixels = android.graphics.Bitmap.createBitmap(icon.bounds.width(), icon.bounds.height(), android.graphics.Bitmap.Config.ARGB_8888)
        icon.draw(android.graphics.Canvas(pixels))
        val drawn = (0 until pixels.width).flatMap { x -> (0 until pixels.height).map { y -> pixels.getPixel(x, y) } }
            .filter { it ushr 24 == 0xFF }.toSet()
        assertTrue("$drawn", drawn.isEmpty() || drawn == setOf(color))
    }

    @Test
    fun `the empty state shows a magnifier of 80 over its text`() = checkEmptyIcon()

    @Test
    @org.robolectric.annotation.Config(qualifiers = "night")
    fun `the magnifier of the empty state in the dark theme`() = checkEmptyIcon()

    @Test
    fun `an error replaces the empty state and its button retries`() {
        var retries = 0
        val catalog = PersonalizationCatalog(context).apply {
            emptyText = "Nothing found"
            errorText = "Something went wrong"
            retryText = "Retry"
            onRetry = { retries++ }
        }
        layOut(catalog)

        assertEquals(listOf("Something went wrong"), descendants<PersonalizationEmptyState>(catalog).map { it.text.toString() })
        descendants<PersonalizationButton>(catalog).single { it.text == "Retry" }.performClick()
        assertEquals(1, retries)

        catalog.products = products(2)
        layOut(catalog)

        assertTrue(descendants<PersonalizationEmptyState>(catalog).isEmpty())
        assertTrue(descendants<PersonalizationButton>(catalog).none { it.text == "Retry" })
    }

    @Test
    fun `switching to the list keeps the products`() {
        val catalog = PersonalizationCatalog(context).apply { products = products(6) }

        catalog.view = PersonalizationProductsGrid.View.LIST
        layOut(catalog)

        assertEquals(6, catalog.products.size)
        assertTrue(descendants<PersonalizationProductCard>(catalog).isNotEmpty())
    }

    @Test
    fun `inside another scroll it lays out whole and does not scroll itself`() {
        val catalog = PersonalizationCatalog(context).apply {
            products = products(6)
            setCount("Showing", 6, "of", 6)
        }

        // Height left open, as a vertical scroll parent measures its content.
        catalog.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        catalog.layout(0, 0, 1080, catalog.measuredHeight)

        assertEquals(6, descendants<PersonalizationProductCard>(catalog).size)
        assertEquals(1, descendants<PersonalizationCount>(catalog).size)
        assertFalse(catalog.canScrollVertically(1))
    }

    @Test
    fun `cards draw the rating unless it is switched off`() {
        val rated = (0 until 4).map { PersonalizationProduct(id = "$it", name = "Item $it", price = "$it", ratingValue = "4,5", reviews = 10) }
        val catalog = PersonalizationCatalog(context).apply { products = rated }
        layOut(catalog)
        assertTrue(descendants<PersonalizationRating>(catalog).any { it.visibility == View.VISIBLE })

        catalog.showRating = false
        layOut(catalog)

        assertTrue(descendants<PersonalizationRating>(catalog).none { it.visibility == View.VISIBLE })
    }

    @Test
    fun `switching the rating rebinds the rating row, not the pictures`() {
        var loads = 0
        val rated = (0 until 4).map { PersonalizationProduct(id = "$it", name = "Item $it", price = "$it", ratingValue = "4,5", reviews = 10) }
        val catalog = PersonalizationCatalog(context).apply {
            products = rated
            imageLoader = { _, _ -> loads++ }
        }
        layOut(catalog)
        val before = loads
        assertTrue(before > 0)

        catalog.showRating = false
        layOut(catalog)

        assertEquals(before, loads)
        assertTrue(descendants<PersonalizationRating>(catalog).none { it.visibility == View.VISIBLE })
    }

    @Test
    fun `switching to the list keeps the rating switched off`() {
        val rated = (0 until 4).map { PersonalizationProduct(id = "$it", name = "Item $it", price = "$it", ratingValue = "4,5", reviews = 10) }
        val catalog = PersonalizationCatalog(context).apply {
            products = rated
            showRating = false
        }

        catalog.view = PersonalizationProductsGrid.View.LIST
        layOut(catalog)

        assertFalse(catalog.showRating)
        assertTrue(descendants<PersonalizationRating>(catalog).none { it.visibility == View.VISIBLE })
    }

    @Test
    fun `gaps as in the design — 16 under the header and between the parts below, 32 from the cards to them`() {
        val header = View(context).apply { minimumHeight = 100 }
        val catalog = PersonalizationCatalog(context).apply {
            setHeader(header)
            products = products(2)
            setCount("Showing", 2, "of", 40)
            loadMoreText = "Load more"
        }
        catalog.measure(
            View.MeasureSpec.makeMeasureSpec(context.px(402), View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(context.px(2000), View.MeasureSpec.EXACTLY)
        )
        catalog.layout(0, 0, catalog.measuredWidth, catalog.measuredHeight)
        val rows = (0 until catalog.childCount).map { catalog.getChildAt(it) }
        val card = rows.first { descendants<PersonalizationProductCard>(it).isNotEmpty() }
        val count = rows.single { descendants<PersonalizationCount>(it).isNotEmpty() }
        val more = rows.single { descendants<PersonalizationButton>(it).any { button -> button.text == "Load more" } }
        assertEquals(context.px(16), card.top - rows.first().bottom)
        assertEquals(context.px(32), count.top - card.bottom)
        assertEquals(context.px(16), more.top - count.bottom)
    }

    private fun layOut(view: View) {
        view.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, 1080, 1920)
    }

    private inline fun <reified T : View> descendants(root: View): List<T> =
        collect(root, T::class.java)

    private fun <T : View> collect(root: View, type: Class<T>): List<T> {
        val own = if (type.isInstance(root)) listOf(type.cast(root)!!) else emptyList()
        val nested = if (root is ViewGroup) {
            (0 until root.childCount).flatMap { collect(root.getChildAt(it), type) }
        } else {
            emptyList()
        }
        return own + nested
    }

    private fun products(count: Int) =
        (0 until count).map { PersonalizationProduct(id = "$it", name = "Item $it", price = "$it") }
}
