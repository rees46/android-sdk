package com.personalization.ui.components

import android.content.Context
import android.graphics.Outline
import android.graphics.Paint
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.personalization.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A list row is as tall as the larger of its image and its text: a short 4:3 image must not cut
 * the button off, and a tall 3:4 image still pushes the price and button to its bottom edge.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PersonalizationProductCardTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    // Robolectric has no real fonts: every text line comes out 35 px whatever its line height,
    // so the full card is taller than even a 3:4 image here. The cases where the image must set
    // the height use a card without brand and rating.

    @Test
    fun `a landscape image does not cut the button off`() {
        val card = listCard(PersonalizationProductImage.Aspect.LANDSCAPE, full = true)

        layOut(card)

        assertTrue(card.measuredHeight > imageOf(card).measuredHeight)
        assertEquals(card.measuredHeight, bottomIn(card, buttonOf(card)))
    }

    @Test
    fun `a portrait image sets the row height and the button sits at its bottom`() {
        val card = listCard(PersonalizationProductImage.Aspect.PORTRAIT, full = false)

        layOut(card)

        assertEquals(imageOf(card).measuredHeight, card.measuredHeight)
        assertEquals(card.measuredHeight, bottomIn(card, buttonOf(card)))
    }

    @Test
    fun `changing the aspect after the type follows the new image height`() {
        val card = listCard(PersonalizationProductImage.Aspect.LANDSCAPE, full = false)
        layOut(card)

        card.imageAspect = PersonalizationProductImage.Aspect.PORTRAIT
        layOut(card)

        assertEquals(imageOf(card).measuredHeight, card.measuredHeight)
        assertEquals(card.measuredHeight, bottomIn(card, buttonOf(card)))
    }

    @Test
    fun `price and button share the bottom line of a wide list card`() {
        val card = listCard(PersonalizationProductImage.Aspect.SQUARE, full = false).apply { discount = "-15%" }

        layOut(card)

        assertFalse(bottomRowOf(card).isWrapped)
    }

    @Test
    fun `a narrow list card moves the button under the price instead of squeezing the badge`() {
        val card = listCard(PersonalizationProductImage.Aspect.SQUARE, full = false).apply { discount = "-15%" }

        layOut(card, width = 160)

        assertTrue(bottomRowOf(card).isWrapped)
        assertEquals(1, badgeOf(card).maxLines)
        assertTrue(topIn(card, buttonOf(card)) > topIn(card, badgeOf(card)))
    }

    @Test
    fun `the image is rounded by the type — 12, 10 and 8 — and clipped`() {
        mapOf(
            PersonalizationProductCard.Type.CAROUSEL to 12f,
            PersonalizationProductCard.Type.GRID to 10f,
            PersonalizationProductCard.Type.LIST to 8f
        ).forEach { (type, radius) ->
            val card = PersonalizationProductCard(context).apply { this.type = type; name = "Product"; price = "Price" }
            card.measured(if (type == PersonalizationProductCard.Type.LIST) 391 else 220)
            val image = imageOf(card)
            val outline = Outline().also { image.outlineProvider.getOutline(image, it) }
            assertEquals(type.name, radius * context.resources.displayMetrics.density, outline.radius, 0.01f)
            assertTrue(type.name, image.clipToOutline)
        }
    }

    @Test
    fun `prices of the three types — the old one is 14 over 20 in every type`() {
        mapOf(
            PersonalizationProductCard.Type.CAROUSEL to (20 to 32),
            PersonalizationProductCard.Type.GRID to (18 to 28),
            PersonalizationProductCard.Type.LIST to (16 to 24)
        ).forEach { (type, price) ->
            val card = PersonalizationProductCard(context).apply {
                this.type = type
                name = "Product"
                this.price = "Price"
                oldPrice = "Old price"
            }
            val texts = all(card).filterIsInstance<TextView>()
            texts.single { it.text.toString() == "Price" }.assertText(price.first, price.second, R.color.personalization_text_primary)
            val old = texts.single { it.text.toString() == "Old price" }
            old.assertText(14, 20, R.color.personalization_text_hint)
            assertTrue(type.name, old.paintFlags and Paint.STRIKE_THRU_TEXT_FLAG != 0)
        }
    }

    @Test
    fun `the price of a list card stays 4 under the rating when the text is tall`() {
        val card = listCard(PersonalizationProductImage.Aspect.LANDSCAPE, full = true)
        layOut(card, width = 391)
        val rating = all(card).filterIsInstance<PersonalizationRating>().single()
        assertEquals(4, topIn(card, bottomRowOf(card)) - bottomIn(card, rating))
    }

    private fun listCard(aspect: PersonalizationProductImage.Aspect, full: Boolean) =
        PersonalizationProductCard(context).apply {
            type = PersonalizationProductCard.Type.LIST
            imageAspect = aspect
            name = "Trail running jacket"
            price = "$175"
            actionText = "Add to cart"
            if (full) {
                brand = "Salomon"
                setRating("4.5", 77)
            }
        }

    /** Measured the way the kit's lists measure a row: exact width, height by content. */
    private fun layOut(card: View, width: Int = 1080) {
        card.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        card.layout(0, 0, card.measuredWidth, card.measuredHeight)
    }

    private fun bottomIn(root: View, view: View): Int = topIn(root, view) + view.height

    private fun topIn(root: View, view: View): Int {
        var top = 0
        var current: View = view
        while (current !== root) {
            top += current.top
            current = current.parent as View
        }
        return top
    }

    private fun all(root: View): List<View> = when (root) {
        is ViewGroup -> listOf(root) + (0 until root.childCount).flatMap { all(root.getChildAt(it)) }
        else -> listOf(root)
    }

    private fun imageOf(card: View) = all(card).filterIsInstance<PersonalizationProductImage>().single()
    private fun buttonOf(card: View) = all(card).filterIsInstance<PersonalizationButton>().single()
    private fun badgeOf(card: View) = all(card).filterIsInstance<PersonalizationBadge>().single { it.visibility == View.VISIBLE }
    private fun bottomRowOf(card: View) = buttonOf(card).parent as PersonalizationWrapRow
}
