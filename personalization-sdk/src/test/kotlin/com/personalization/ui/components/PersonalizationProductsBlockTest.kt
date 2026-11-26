package com.personalization.ui.components

import android.content.Context
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.personalization.R
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The products block: the section title, the cards 16 under it in every layout. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PersonalizationProductsBlockTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun block(layout: PersonalizationProductsBlock.Layout) = PersonalizationProductsBlock(context).apply {
        this.layout = layout
        text = "We also recommend"
        showAllText = "Show all"
        products = List(4) { PersonalizationProduct(id = "$it", name = "Product $it", price = "$1") }
    }

    @Test
    fun `the cards stand 16 under the title in every layout`() {
        PersonalizationProductsBlock.Layout.values().forEach { layout ->
            val block = block(layout).measured(370)
            val title = block.getChildAt(0)
            val list = block.getChildAt(1)
            assertEquals(layout.name, context.px(16), list.top - title.bottom)
        }
    }

    @Test
    fun `the title is 20 over 32, show all only at the carousel`() {
        PersonalizationProductsBlock.Layout.values().forEach { layout ->
            val block = block(layout)
            block.descendants<PersonalizationTitle>().single().descendants<android.widget.TextView>()
                .first { it.text == "We also recommend" }.assertText(20, 32, R.color.personalization_text_primary)
            val showAll = block.descendants<PersonalizationButton>().filter { it.isVisibleUpTo(block) && it.text == "Show all" }
            assertEquals(layout.name, if (layout == PersonalizationProductsBlock.Layout.CAROUSEL) 1 else 0, showAll.size)
            showAll.firstOrNull()?.let {
                assertEquals(PersonalizationButton.Size.SM to PersonalizationButton.ButtonView.GHOST, it.size to it.buttonView)
                assertEquals(R.drawable.personalization_ic_angle_large_right, it.iconEnd)
            }
        }
    }

    @Test
    fun `dots only under the carousel and only when asked`() {
        val block = block(PersonalizationProductsBlock.Layout.CAROUSEL)
        val dots = block.descendants<PersonalizationDots>().single()
        assertEquals(View.GONE, dots.visibility)
        block.showDots = true
        assertEquals(View.VISIBLE, dots.visibility)
        block.layout = PersonalizationProductsBlock.Layout.GRID
        assertEquals(View.GONE, dots.visibility)
    }
}
