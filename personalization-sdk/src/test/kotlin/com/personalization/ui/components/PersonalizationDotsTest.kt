package com.personalization.ui.components

import android.content.Context
import android.graphics.drawable.GradientDrawable
import androidx.test.core.app.ApplicationProvider
import com.personalization.R
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PersonalizationDotsTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun colors(dots: PersonalizationDots): List<Int?> = (0 until dots.childCount).map { dots.getChildAt(it).fill() }

    private fun check(view: PersonalizationDots.DotsView, plain: Int) {
        val dots = PersonalizationDots(context).apply { dotsView = view; count = 3; selectedIndex = 1 }
        val brand = context.token(R.color.personalization_brand_primary)
        val line = context.token(plain)
        val light = context.token(R.color.personalization_text_light_hint)
        assertEquals(listOf(line, brand, line), colors(dots))
        dots.onDark = true
        assertEquals(listOf(light, brand, light), colors(dots))
        dots.selectedIndex = 2
        assertEquals(listOf(light, light, brand), colors(dots))
        dots.count = 4
        assertEquals(listOf(light, light, brand, light), colors(dots))
        dots.onDark = false
        assertEquals(listOf(line, line, brand, line), colors(dots))
    }

    private fun checkViews() {
        check(PersonalizationDots.DotsView.ROUND, R.color.personalization_line_generic)
        check(PersonalizationDots.DotsView.BAR, R.color.personalization_semantic_neutral_subtle)
    }

    @Test
    fun `colours and on dark in the light theme`() = checkViews()

    @Test
    @Config(qualifiers = "night")
    fun `colours and on dark in the dark theme`() = checkViews()

    /** Place and size of every dot: left, top, width, height. */
    private fun places(dots: PersonalizationDots) = (0 until dots.childCount).map { dots.getChildAt(it) }
        .map { listOf(it.left, it.top, it.width, it.height) }

    private fun shape(dots: PersonalizationDots) = dots.getChildAt(0).background as GradientDrawable

    @Test
    fun `bars by default, round dots keep their look`() {
        assertEquals(PersonalizationDots.DotsView.BAR, PersonalizationDots(context).dotsView)
        val dots = PersonalizationDots(context).apply { dotsView = PersonalizationDots.DotsView.ROUND; count = 5 }
        dots.measured().assertSize(5 * 16 + 4 * 12, 32)
        assertEquals(List(5) { listOf(it * 28, 8, 16, 16) }, places(dots))
        assertEquals(GradientDrawable.OVAL, shape(dots).shape)
    }

    @Test
    fun `bars are 24 by 4 in a row of 20`() {
        val dots = PersonalizationDots(context).apply { dotsView = PersonalizationDots.DotsView.BAR; count = 5 }
        dots.measured().assertSize(5 * 24 + 4 * 4, 20)
        assertEquals(List(5) { listOf(it * 28, 8, 24, 4) }, places(dots))
        assertEquals(GradientDrawable.RECTANGLE to 999f, shape(dots).shape to shape(dots).cornerRadius)
        // In the middle of a wide row.
        assertEquals(listOf(117, 8, 24, 4), places(dots.measured(370)).first())
        dots.assertSize(370, 20)
    }

    @Test
    fun `another view keeps the number and the chosen one`() {
        val dots = PersonalizationDots(context).apply { dotsView = PersonalizationDots.DotsView.ROUND; count = 4; selectedIndex = 2 }
        dots.dotsView = PersonalizationDots.DotsView.BAR
        assertEquals(4 to 2, dots.count to dots.selectedIndex)
        assertEquals(context.token(R.color.personalization_brand_primary), colors(dots)[2])
        assertEquals(context.token(R.color.personalization_semantic_neutral_subtle), colors(dots)[0])
        dots.measured().assertSize(4 * 24 + 3 * 4, 20)
        dots.dotsView = PersonalizationDots.DotsView.ROUND
        assertEquals(context.token(R.color.personalization_line_generic), colors(dots)[0])
        assertEquals(GradientDrawable.OVAL, shape(dots).shape)
        dots.measured().assertSize(4 * 16 + 3 * 12, 32)
    }

    @Test
    fun `the products block shows bars, 16 under the cards`() {
        val block = PersonalizationProductsBlock(context).apply {
            showDots = true
            products = List(5) { PersonalizationProduct(id = "$it", name = "Product $it", price = "$1") }
        }
        val dots = block.descendants<PersonalizationDots>().single()
        assertEquals(PersonalizationDots.DotsView.BAR, dots.dotsView)
        block.measured(402)
        dots.assertSize(402 - 32, 20)
        assertEquals(16, dots.top - block.getChildAt(1).bottom)
    }
}
