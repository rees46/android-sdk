package com.personalization.ui.components

import android.content.Context
import android.widget.ImageView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.personalization.R
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The tag: its colours by view, and the cross paler than the text. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PersonalizationTagTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun tag(view: PersonalizationTag.TagView) = PersonalizationTag(context).apply {
        text = "Tag"
        tagView = view
        onRemove = {}
    }

    private fun check() {
        mapOf(
            PersonalizationTag.TagView.PRIMARY to Triple(
                R.color.personalization_button_primary, R.color.personalization_text_light_primary, R.color.personalization_text_light_hint
            ),
            PersonalizationTag.TagView.SECONDARY to Triple(
                R.color.personalization_button_secondary, R.color.personalization_text_primary, R.color.personalization_text_hint
            )
        ).forEach { (view, colours) ->
            val (fill, text, cross) = colours
            val tag = tag(view)
            assertEquals(view.name, context.token(fill), tag.fill())
            tag.descendants<TextView>().single().assertText(12, 16, text)
            assertEquals(view.name, context.token(cross), tag.descendants<ImageView>().single().tint)
            tag.assertPadding(8, 4, 4, 4)
            tag.onRemove = null
            tag.assertPadding(8, 4, 8, 4)
        }
    }

    @Test
    fun `colours of the tag and its cross`() = check()

    @Test
    @Config(qualifiers = "night")
    fun `colours of the tag and its cross in the dark theme`() = check()
}
