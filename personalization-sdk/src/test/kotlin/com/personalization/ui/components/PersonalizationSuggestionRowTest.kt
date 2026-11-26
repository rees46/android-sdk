package com.personalization.ui.components

import android.content.Context
import android.graphics.Outline
import android.view.View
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

/** A row of the instant search: a product or a category, with an image or as text. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PersonalizationSuggestionRowTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun row(kind: PersonalizationSuggestionRow.Kind) = PersonalizationSuggestionRow(context).apply {
        this.kind = kind
        title = "Boots"
        subtitle = "Sub"
        showImage = true
    }

    private fun check() {
        PersonalizationSuggestionRow.Kind.values().forEach { kind ->
            val row = row(kind).measured(370)
            val image = row.imageView
            image.assertSize(40, 40)
            val outline = Outline().also { image.outlineProvider.getOutline(image, it) }
            assertEquals(kind.name, 12f * context.resources.displayMetrics.density, outline.radius, 0.01f)
            assertTrue(kind.name, image.clipToOutline)
            val texts = row.descendants<TextView>()
            texts.first { it.text.toString() == "Boots" }.assertText(14, 20, R.color.personalization_text_primary)
            val sub = texts.first { it.text.toString() == "Sub" }
            val chevron = row.descendants<ImageView>().last()
            if (kind == PersonalizationSuggestionRow.Kind.CATEGORY) {
                sub.assertText(14, 20, R.color.personalization_text_hint)
                assertEquals(View.VISIBLE, chevron.visibility)
                assertEquals(context.token(R.color.personalization_text_hint), chevron.tint)
            } else {
                sub.assertText(14, 20, R.color.personalization_text_primary)
                assertEquals(View.GONE, chevron.visibility)
            }
        }
    }

    @Test
    fun `rows with an image of 40 rounded by 12`() = check()

    @Test
    @Config(qualifiers = "night")
    fun `rows with an image in the dark theme`() = check()
}
