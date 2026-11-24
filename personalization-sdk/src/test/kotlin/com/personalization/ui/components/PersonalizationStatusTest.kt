package com.personalization.ui.components

import android.content.Context
import android.view.View
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.personalization.R
import com.personalization.ui.components.PersonalizationStatus.Size
import com.personalization.ui.components.PersonalizationStatus.Status
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PersonalizationStatusTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun status() = PersonalizationStatus(context).apply { text = "Delivered" }
    private fun dot(view: PersonalizationStatus): View = view.getChildAt(0)
    private fun label(view: PersonalizationStatus): TextView = view.descendants<TextView>().single()

    @Test
    fun `the dot takes the colour of the status`() {
        val expected = mapOf(
            Status.SUCCESS to R.color.personalization_semantic_success,
            Status.DANGER to R.color.personalization_semantic_danger,
            Status.WARNING to R.color.personalization_semantic_warning,
            Status.INFO to R.color.personalization_semantic_info,
            Status.DISABLED to R.color.personalization_semantic_neutral_subtle
        )
        assertEquals(Status.values().toSet(), expected.keys)
        val view = status()
        expected.forEach { (status, color) ->
            view.status = status
            assertEquals(status.name, context.token(color), dot(view).fill())
            assertEquals(context.token(R.color.personalization_text_secondary), label(view).currentTextColor)
        }
    }

    @Test
    fun `sizes`() {
        fun check(size: Size, dot: Int, sp: Int, line: Int) {
            val view = status().apply { this.size = size }.measured()
            dot(view).assertSize(dot, dot)
            label(view).assertText(sp, line, R.color.personalization_text_secondary)
            assertEquals(context.px(dot + 4), label(view).left)
        }
        check(Size.LG, 12, 16, 24)
        check(Size.MD, 10, 14, 20)
        check(Size.SM, 8, 12, 16)
    }

    @Test
    fun `a hidden label stays for a screen reader`() {
        val view = status()
        assertEquals(null, view.contentDescription)
        view.showLabel = false
        assertEquals(emptyList<String>(), view.shownTexts())
        assertEquals("Delivered", view.contentDescription)
        view.text = "Returned"
        assertEquals("Returned", view.contentDescription)
        view.showLabel = true
        assertEquals(listOf("Returned"), view.shownTexts())
        assertEquals(null, view.contentDescription)
    }
}
