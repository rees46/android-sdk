package com.personalization.ui.components

import android.content.Context
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Robolectric draws text with made-up metrics taller than the line, so the test checks what makes
 * the height — the label as tall as its line and the paddings — and not the measured height.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PersonalizationButtonTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun textHeight(button: PersonalizationButton): Int =
        button.descendants<TextView>().single().minHeight + button.paddingTop + button.paddingBottom

    @Test
    fun `a text button is 48, 40 and 32 high`() {
        listOf(
            PersonalizationButton.Size.LG to 48,
            PersonalizationButton.Size.MD to 40,
            PersonalizationButton.Size.SM to 32
        ).forEach { (buttonSize, expected) ->
            val button = PersonalizationButton(context).apply { size = buttonSize; text = "Button" }
            assertEquals("$buttonSize", context.px(expected), textHeight(button))
        }
    }

    @Test
    fun `the height follows a change of the size`() {
        val button = PersonalizationButton(context).apply { text = "Button"; size = PersonalizationButton.Size.SM }
        assertEquals(context.px(32), textHeight(button))
        button.size = PersonalizationButton.Size.LG
        assertEquals(context.px(48), textHeight(button))
    }
}
