package com.personalization.ui.components

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.widget.RadioButton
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

/** Radio, radio with label and the single choice group. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PersonalizationRadioTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private data class Circle(val radius: Float, val color: Int, val stroke: Float?)

    private class Drawn : Canvas() {
        val circles = mutableListOf<Circle>()

        override fun drawCircle(cx: Float, cy: Float, radius: Float, paint: Paint) {
            circles += Circle(radius, paint.color, paint.strokeWidth.takeIf { paint.style == Paint.Style.STROKE })
        }
    }

    private fun draw(checked: Boolean, enabled: Boolean): List<Circle> {
        val radio = PersonalizationRadio(context).apply { isChecked = checked; isEnabled = enabled }
        radio.measured().assertSize(20, 20)
        return Drawn().also { radio.draw(it) }.circles
    }

    private fun token(id: Int) = context.token(id)

    @Test
    fun `off is an input with a border, on is a dot on the button colour`() {
        assertEquals(
            listOf(
                Circle(10f, token(R.color.personalization_background_input), null),
                Circle(9.5f, token(R.color.personalization_line_input), 1f)
            ),
            draw(checked = false, enabled = true)
        )
        assertEquals(
            listOf(
                Circle(10f, token(R.color.personalization_button_primary), null),
                Circle(4f, token(R.color.personalization_text_light_primary), null)
            ),
            draw(checked = true, enabled = true)
        )
    }

    @Test
    fun `disabled colours`() {
        assertEquals(
            listOf(
                Circle(10f, token(R.color.personalization_background_input_disabled), null),
                Circle(9.5f, token(R.color.personalization_line_input), 1f)
            ),
            draw(checked = false, enabled = false)
        )
        assertEquals(
            listOf(
                Circle(10f, token(R.color.personalization_button_primary_disabled), null),
                Circle(4f, token(R.color.personalization_text_light_hint), null)
            ),
            draw(checked = true, enabled = false)
        )
    }

    @Test
    @Config(qualifiers = "night")
    fun `off in the dark theme`() {
        assertEquals(
            listOf(Circle(10f, 0xFF0D0D0D.toInt(), null), Circle(9.5f, 0x33FFFFFF, 1f)),
            draw(checked = false, enabled = true)
        )
    }

    @Test
    fun `a tap selects once and cannot take the choice back`() {
        val radio = PersonalizationRadio(context)
        val changes = mutableListOf<Boolean>()
        radio.onCheckedChange = { changes += it }
        radio.performClick()
        radio.performClick()
        assertEquals(listOf(true), changes)
        assertTrue(radio.isChecked)
        assertEquals(RadioButton::class.java.name, radio.node().className)
        assertTrue(radio.node().isChecked)
    }

    @Test
    fun `a disabled radio does not select`() {
        val radio = PersonalizationRadio(context).apply { isEnabled = false }
        radio.performClick()
        assertFalse(radio.isChecked)
    }

    @Test
    fun `with label — sizes, disabled label, the whole row selects`() {
        val row = PersonalizationRadioWithLabel(context).apply { text = "Label" }
        val label = row.descendants<TextView>().single()
        label.assertText(16, 20, R.color.personalization_text_primary)
        row.size = PersonalizationRadioWithLabel.Size.SM
        label.assertText(14, 20, R.color.personalization_text_primary)
        row.measured()
        assertEquals(context.px(28), label.left)

        val changes = mutableListOf<Boolean>()
        row.onCheckedChange = { changes += it }
        row.performClick()
        assertEquals(listOf(true), changes)
        assertEquals(RadioButton::class.java.name, row.node().className)
        assertTrue(row.node().isChecked)

        row.isChecked = false
        row.isEnabled = false
        label.assertText(14, 20, R.color.personalization_text_hint)
        row.performClick()
        assertEquals(listOf(true), changes)
    }

    @Test
    fun `a group keeps one choice`() {
        val group = PersonalizationRadioGroup(context).apply {
            items = listOf(
                PersonalizationRadioGroup.Item("1", "One"),
                PersonalizationRadioGroup.Item("2", "Two"),
                PersonalizationRadioGroup.Item("3", "Three", isEnabled = false)
            )
            selectedId = "1"
        }
        val rows = group.descendants<PersonalizationRadioWithLabel>()
        assertEquals(listOf(true, false, false), rows.map { it.isChecked })
        val selected = mutableListOf<String>()
        group.onSelected = { selected += it.id }
        rows[1].performClick()
        rows[1].performClick()
        rows[2].performClick()
        assertEquals(listOf("2"), selected)
        assertEquals("2", group.selectedId)
        assertEquals(listOf(false, true, false), rows.map { it.isChecked })

        group.isEnabled = false
        assertEquals(listOf(false, false, false), rows.map { it.isEnabled })
        group.isEnabled = true
        assertEquals(listOf(true, true, false), rows.map { it.isEnabled })
        group.size = PersonalizationRadioWithLabel.Size.SM
        assertTrue(rows.all { it.size == PersonalizationRadioWithLabel.Size.SM })
    }
}
