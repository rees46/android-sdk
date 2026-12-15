package com.personalization.ui.components

import android.content.Context
import android.graphics.Outline
import android.widget.ImageView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.personalization.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Small parts of the kit against the design: the accordion, the empty state, the product image. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PersonalizationSmallPartsTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun check() {
        val accordion = PersonalizationAccordion(context).apply { text = "Show more"; count = 13 }
        val texts = accordion.descendants<TextView>()
        texts.first { it.text == "Show more" }.assertText(16, 24, R.color.personalization_text_primary)
        texts.first { it.text == "(13)" }.assertText(16, 24, R.color.personalization_text_secondary)
        assertEquals(context.token(R.color.personalization_text_hint), accordion.descendants<ImageView>().single().tint)

        val empty = PersonalizationEmptyState(context).apply { text = "No results for your request." }
        empty.assertText(18, 28, R.color.personalization_text_secondary)
        empty.assertPadding(16, 92, 16, 92)
    }

    @Test
    fun `accordion and empty state`() = check()

    @Test
    @Config(qualifiers = "night")
    fun `accordion and empty state in the dark theme`() = check()

    @Test
    fun `a product image is rounded by 12 by itself`() {
        val image = PersonalizationProductImage(context).measured(200)
        val outline = Outline().also { image.outlineProvider.getOutline(image, it) }
        assertEquals(12f * context.resources.displayMetrics.density, outline.radius, 0.01f)
        assertTrue(image.clipToOutline)
    }
}
