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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PersonalizationRatingTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun star(rating: PersonalizationRating) = rating.descendants<ImageView>().single().tint

    @Test
    fun `the star is warning subtle with reviews and neutral subtle without`() {
        val rating = PersonalizationRating(context)
        assertEquals(context.token(R.color.personalization_semantic_neutral_subtle), star(rating))
        rating.set("4,7", 257)
        assertEquals(context.token(R.color.personalization_semantic_warning_subtle), star(rating))
        rating.set("0", 0)
        assertEquals(context.token(R.color.personalization_semantic_neutral_subtle), star(rating))
    }

    @Test
    fun `value and count`() {
        val rating = PersonalizationRating(context).apply { set("4,7", 257) }
        assertEquals(listOf("4,7", "(257)"), rating.shownTexts())
        val (value, count) = rating.descendants<TextView>()
        value.assertText(16, 20, R.color.personalization_text_secondary)
        count.assertText(16, 20, R.color.personalization_text_hint)
        rating.assertPadding(0, 0, 0, 4)
    }
}
