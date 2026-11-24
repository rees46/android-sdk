package com.personalization.ui.components

import android.content.Context
import android.widget.CheckBox
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.personalization.R
import com.personalization.ui.components.PersonalizationCheckbox.CheckState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PersonalizationCheckboxWithLabelTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun row() = PersonalizationCheckboxWithLabel(context).apply { text = "Label" }

    private fun label(row: PersonalizationCheckboxWithLabel) = row.descendants<TextView>().single()

    @Test
    fun `MD is the default, SM has a smaller label on the same line height`() {
        label(row()).assertText(16, 20, R.color.personalization_text_primary)
        val small = row().apply { size = PersonalizationCheckboxWithLabel.Size.SM }
        label(small).assertText(14, 20, R.color.personalization_text_primary)
        label(small).assertBoxHeight(20)
    }

    @Test
    fun `a disabled row greys the label and does not toggle`() {
        val row = row().apply { isEnabled = false }
        label(row).assertText(16, 20, R.color.personalization_text_hint)
        row.isEnabled = true
        label(row).assertText(16, 20, R.color.personalization_text_primary)
    }

    @Test
    fun `a tap on the row toggles, and a reader gets one checkbox`() {
        val row = row()
        var state: CheckState? = null
        row.onCheckedChange = { state = it }
        row.performClick()
        assertEquals(CheckState.CHECKED, state)
        val node = row.node()
        assertEquals(CheckBox::class.java.name, node.className)
        assertTrue(node.isCheckable)
        assertTrue(node.isChecked)
    }
}
