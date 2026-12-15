package com.personalization.ui.components

import android.content.Context
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertArrayEquals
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
class PersonalizationCartBarTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun bar(configure: PersonalizationCartBar.() -> Unit = {}) = PersonalizationCartBar(context).apply {
        caption = "5 items for"
        total = "8 450 ₽"
        oldTotal = "12 450 ₽"
        actionText = "Check out"
        onAction = {}
        configure()
    }

    private fun text(view: View, text: String) = view.descendants<TextView>().single { it.text.toString() == text }
    private fun button(view: View) = view.descendants<PersonalizationButton>().single()

    private fun at(root: View, view: View): Pair<Int, Int> {
        var left = 0
        var top = 0
        var current: View = view
        while (current !== root) {
            left += current.left
            top += current.top
            current = current.parent as View
        }
        return left to top
    }

    private fun assertText(view: TextView, sizeSp: Int, lineHeightSp: Int, color: Long) {
        assertEquals(sizeSp.toFloat(), view.textSize, 0f)
        assertEquals(lineHeightSp, view.lineHeight)
        assertEquals("%08X".format(color), "%08X".format(view.currentTextColor))
    }

    /** The colours are of the dark palette whatever the theme is. */
    private fun check() {
        val bar = bar().measured(381)
        bar.assertSize(381, 88)
        bar.assertPadding(20, 16, 20, 16)
        assertEquals(0xFF333333.toInt(), bar.fill())
        assertArrayEquals(floatArrayOf(24f, 24f, 24f, 24f, 0f, 0f, 0f, 0f), (bar.background as GradientDrawable).cornerRadii!!, 0f)
        assertTrue(bar.clipToOutline)
        val caption = text(bar, "5 items for")
        val total = text(bar, "8 450 ₽")
        val old = text(bar, "12 450 ₽")
        assertText(caption, 16, 24, 0xCCFFFFFF)
        assertText(total, 20, 32, 0xFFFFFFFF)
        assertText(old, 16, 24, 0x80FFFFFF)
        assertEquals(0, old.paintFlags and Paint.STRIKE_THRU_TEXT_FLAG)
        assertEquals(20 to 16, at(bar, caption))
        assertEquals(20 to 40, at(bar, total))
        assertEquals(8, at(bar, old).first - 20 - total.width)
        assertEquals(at(bar, total).second + total.baseline, at(bar, old).second + old.baseline)
        val button = button(bar)
        assertEquals(PersonalizationButton.Size.MD to PersonalizationButton.ButtonView.PRIMARY, button.size to button.buttonView)
        assertEquals(361, at(bar, button).first + button.width)
        assertEquals(24, at(bar, button).second)
    }

    @Test
    fun `dark in the light theme`() = check()

    @Test
    @Config(qualifiers = "night")
    fun `dark in the dark theme`() = check()

    @Test
    fun `optional parts`() {
        val bar = PersonalizationCartBar(context).apply { total = "8 450 ₽"; actionText = "Check out" }.measured(381)
        assertEquals(listOf("8 450 ₽"), bar.shownTexts())
        bar.assertSize(381, 64)
        bar.onAction = {}
        assertEquals(listOf("8 450 ₽", "Check out"), bar.shownTexts())
        bar.actionText = ""
        assertEquals(listOf("8 450 ₽"), bar.shownTexts())
    }

    @Test
    fun `the button`() {
        var clicked = 0
        val bar = bar { onAction = { clicked++ } }
        button(bar).performClick()
        assertEquals(1, clicked)
        bar.actionEnabled = false
        assertFalse(button(bar).isEnabled)
    }

    @Test
    fun `what does not fit — the button goes under the text, to its start`() {
        val bar = bar { actionText = "Proceed to the order" }.measured(320)
        val button = button(bar)
        assertTrue(at(bar, button).second >= at(bar, text(bar, "8 450 ₽")).second + 32)
        assertEquals(20, at(bar, button).first)
        assertEquals(bar.height - 16, at(bar, button).second + button.height)

        val large = context.createConfigurationContext(
            android.content.res.Configuration(context.resources.configuration).apply { fontScale = 2f }
        )
        val big = PersonalizationCartBar(large).apply {
            caption = "5 items for"
            total = "8 450 ₽"
            oldTotal = "12 450 ₽"
            actionText = "Check out"
            onAction = {}
        }.measured(381)
        big.descendants<TextView>().filter { it.isVisibleUpTo(big) }.forEach {
            val (left, top) = at(big, it)
            assertTrue("${it.text}", left >= 20 && left + it.width <= 361 && top + it.height <= big.height)
        }
        assertTrue(at(big, button(big)).second > at(big, text(big, "8 450 ₽")).second)
        assertEquals(20, at(big, button(big)).first)
    }

    @Test
    fun `right to left the button under the text is at the right`() {
        context.supportRtl()
        val bar = bar { actionText = "Proceed to the order"; layoutDirection = View.LAYOUT_DIRECTION_RTL }.measured(320)
        val button = button(bar)
        assertTrue(at(bar, button).second >= at(bar, text(bar, "8 450 ₽")).second + 32)
        assertEquals(300, at(bar, button).first + button.width)
    }
}
