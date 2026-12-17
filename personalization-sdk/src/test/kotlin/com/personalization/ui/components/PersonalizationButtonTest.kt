package com.personalization.ui.components

import android.content.Context
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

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
    fun `an icon button is a square of 48, 40 and 32 with the icon in the middle`() {
        PersonalizationButton.ButtonView.values().forEach { view ->
            listOf(
                PersonalizationButton.Size.LG to (48 to 32),
                PersonalizationButton.Size.MD to (40 to 24),
                PersonalizationButton.Size.SM to (32 to 20)
            ).forEach { (buttonSize, expected) ->
                listOf(true, false).forEach { enabled ->
                    listOf(true, false).forEach { round ->
                        val button = PersonalizationButton(context).apply {
                            size = buttonSize
                            buttonView = view
                            rounded = round
                            isEnabled = enabled
                            iconStart = com.personalization.R.drawable.personalization_ic_cross_large
                        }.measured()
                        button.assertSize(expected.first, expected.first)
                        val icon = button.descendants<ImageView>().single { it.visibility == View.VISIBLE }
                        icon.assertSize(expected.second, expected.second)
                        assertEquals(button.width - icon.right, icon.left)
                        assertEquals(button.height - icon.bottom, icon.top)
                    }
                }
            }
        }
    }

    @Test
    fun `an icon at the end alone is an icon button too, a text takes its paddings back`() {
        val button = PersonalizationButton(context).apply {
            size = PersonalizationButton.Size.SM
            iconEnd = com.personalization.R.drawable.personalization_ic_angle_down
        }.measured()
        button.assertSize(32, 32)
        button.text = "Sort"
        button.assertPadding(12, 4, 8, 4)
        button.text = null
        button.measured().assertSize(32, 32)
        button.size = PersonalizationButton.Size.LG
        button.measured().assertSize(48, 48)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `a long text keeps one line and ends with an ellipsis, both icons stay inside next to it`() {
        val button = PersonalizationButton(context).apply {
            size = PersonalizationButton.Size.MD
            buttonView = PersonalizationButton.ButtonView.SECONDARY
            text = "Repeat the whole order once again"
            iconStart = com.personalization.R.drawable.personalization_ic_arrow_rotate_cw
            iconEnd = com.personalization.R.drawable.personalization_ic_angle_right
        }.measured(widthDp = 160)
        val label = button.descendants<TextView>().single()
        val (start, end) = button.descendants<ImageView>().filter { it.visibility == View.VISIBLE }
        assertEquals(1, label.lineCount)
        assertTrue(label.layout.getEllipsisCount(0) > 0)
        assertEquals(start.right + context.px(8), label.left)
        assertEquals(label.right + context.px(8), end.left)
        assertTrue(start.left >= button.paddingLeft)
        assertTrue(end.right <= button.width - button.paddingRight)

        // With room to spare the text is whole and the row sits in the middle.
        button.text = "Repeat"
        button.measured(widthDp = 320)
        assertEquals(0, label.layout.getEllipsisCount(0))
        assertTrue(kotlin.math.abs((start.left - button.paddingLeft) - (button.width - button.paddingRight - end.right)) <= 1)
    }

    @Test
    fun `the height follows a change of the size`() {
        val button = PersonalizationButton(context).apply { text = "Button"; size = PersonalizationButton.Size.SM }
        assertEquals(context.px(32), textHeight(button))
        button.size = PersonalizationButton.Size.LG
        assertEquals(context.px(48), textHeight(button))
    }
}
