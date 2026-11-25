package com.personalization.ui.components

import android.content.Context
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
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PersonalizationCategoryCardTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun card() = PersonalizationCategoryCard(context).apply { title = "Category" }

    private fun check() {
        val card = card().measured(177)
        card.assertSize(177, 205)
        card.image.assertSize(177, 177)
        assertTrue(card.image.clipToOutline)
        val title = card.descendants<TextView>().single()
        title.assertText(16, 24, R.color.personalization_text_primary)
        assertEquals(181, title.top)
    }

    @Test
    fun `the card of the design`() = check()

    @Test
    @Config(qualifiers = "night")
    fun `the dark theme`() = check()

    @Test
    fun `a long title wraps, another width keeps the square`() {
        val card = card().apply { title = "A long name of the category" }.measured(100)
        card.image.assertSize(100, 100)
        val lines = card.descendants<TextView>().single().lineCount
        assertTrue(lines > 1)
        card.assertSize(100, 104 + 24 * lines)
    }

    @Test
    fun `the callback`() {
        val card = card()
        assertFalse(card.isClickable)
        var clicked = 0
        card.onClick = { clicked++ }
        card.performClick()
        assertEquals(1, clicked)
        assertEquals("android.widget.Button", card.node().className)
        card.onClick = null
        assertFalse(card.isClickable)
    }
}
