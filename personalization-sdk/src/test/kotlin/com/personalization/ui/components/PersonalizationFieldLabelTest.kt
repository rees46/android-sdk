package com.personalization.ui.components

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.personalization.R
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PersonalizationFieldLabelTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private val sizes = mapOf(
        PersonalizationFieldLabel.Size.LG to (18 to 24),
        PersonalizationFieldLabel.Size.MD to (16 to 20),
        PersonalizationFieldLabel.Size.SM to (14 to 16)
    )

    private val states = mapOf(
        PersonalizationFieldLabel.State.DEFAULT to R.color.personalization_text_secondary,
        PersonalizationFieldLabel.State.DANGER to R.color.personalization_semantic_danger,
        PersonalizationFieldLabel.State.DISABLED to R.color.personalization_text_hint
    )

    @Test
    fun `label and message in every size and state`() {
        val label = PersonalizationFieldLabel(context).apply { text = "Label" }
        val message = PersonalizationFieldMessage(context).apply { text = "Message" }
        sizes.forEach { (size, text) ->
            states.forEach { (state, color) ->
                label.size = size
                label.state = state
                label.assertText(text.first, text.second, color)
                label.assertBoxHeight(text.second + 8)
                message.size = size
                message.state = state
                message.assertText(text.first, text.second, color)
                message.assertBoxHeight(text.second + 4)
            }
        }
        assertEquals(states.keys, PersonalizationFieldLabel.State.values().toSet())
    }
}
