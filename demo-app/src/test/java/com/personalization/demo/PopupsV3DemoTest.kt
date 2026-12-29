package com.personalization.demo

import android.widget.EditText
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.descendants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PopupsV3DemoTest {
    @Test fun `only a valid popup id is passed to the manual show action`() {
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java)
            .also { it.get().setTheme(R.style.Theme_PersonalizationDemo) }.setup().get()
        val shown = mutableListOf<Int>()
        val dialog = showPopupById(activity) { shown += it }
        val field = dialog.findViewById<android.view.ViewGroup>(android.R.id.content)!!
            .descendants.filterIsInstance<EditText>().single()
        val show = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
        for (value in listOf("", "0", "2147483648")) {
            field.setText(value)
            show.performClick()
            assertTrue(dialog.isShowing)
            assertTrue(shown.isEmpty())
        }
        field.setText("777")
        show.performClick()
        assertFalse(dialog.isShowing)
        assertEquals(listOf(777), shown)
    }
}
