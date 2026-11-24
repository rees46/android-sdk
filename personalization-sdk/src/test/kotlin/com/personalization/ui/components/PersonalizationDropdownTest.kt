package com.personalization.ui.components

import android.app.Activity
import android.content.Context
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.personalization.R
import com.personalization.ui.components.PersonalizationDropdown.Item
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PersonalizationDropdownTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun dropdown(context: Context = this.context) = PersonalizationDropdown(context).apply {
        items = listOf(Item("1", "First"), Item("2", "Second"), Item("3", "Third", isEnabled = false))
        selectedId = "1"
    }

    private fun label(row: View): TextView = row.descendants<TextView>().single()

    @Test
    fun `the container`() {
        val dropdown = dropdown()
        dropdown.assertPadding(4, 4, 4, 4)
        assertEquals(context.token(R.color.personalization_background_modal), dropdown.fill())
        assertEquals(context.resources.getDimension(R.dimen.personalization_radius_button_md), dropdown.radius()!!, 0.01f)
        assertEquals(context.resources.getDimension(R.dimen.personalization_elevation_e2), dropdown.elevation, 0.01f)
        val gaps = dropdown.rows.map { (it.layoutParams as ViewGroup.MarginLayoutParams).topMargin }
        assertEquals(listOf(0, 2, 2).map(context::px), gaps)
    }

    @Test
    fun `selected, plain and disabled rows`() {
        val (selected, plain, disabled) = dropdown().rows
        label(selected).assertText(16, 24, R.color.personalization_text_light_primary)
        assertEquals(context.token(R.color.personalization_text_brand), selected.fill())
        assertEquals(context.resources.getDimension(R.dimen.personalization_radius_md), selected.radius()!!, 0.01f)
        val check = selected.descendants<ImageView>().single()
        assertEquals(R.drawable.personalization_ic_check_large, shadowOf(check.drawable).createdFromResId)
        assertEquals(context.token(R.color.personalization_text_light_primary), check.tint)

        label(plain).assertText(16, 24, R.color.personalization_text_secondary)
        assertEquals(null, plain.fill())
        assertEquals(emptyList<ImageView>(), plain.descendants<ImageView>())

        label(disabled).assertText(16, 24, R.color.personalization_text_hint)
        listOf(selected, plain, disabled).forEach {
            it.assertPadding(12, 4, 12, 4)
            assertEquals(context.px(32), it.minimumHeight)
        }
    }

    @Test
    fun `a tap selects one and reports, a disabled row does nothing`() {
        val dropdown = dropdown()
        val selected = mutableListOf<String>()
        dropdown.onSelect = { selected += it.id }
        dropdown.rows[1].performClick()
        assertEquals(listOf("2"), selected)
        assertEquals(listOf(false, true, false), dropdown.rows.map { it.isSelected })
        assertFalse(dropdown.rows[2].isClickable)
        assertFalse(dropdown.rows[2].isEnabled)
    }

    private fun anchored(width: Int, gravity: Int = Gravity.TOP): View {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val anchor = View(activity)
        activity.setContentView(FrameLayout(activity).apply { addView(anchor, FrameLayout.LayoutParams(width, 40, gravity)) })
        shadowOf(Looper.getMainLooper()).idle()
        return anchor
    }

    private fun popup() = shadowOf(ApplicationProvider.getApplicationContext<android.app.Application>()).latestPopupWindow

    @Test
    fun `shown under the anchor, not narrower than it, and closed by a choice`() {
        val anchor = anchored(250)
        val dropdown = dropdown(anchor.context)
        var dismissed = 0
        dropdown.onDismiss = { dismissed++ }
        dropdown.show(anchor)
        assertTrue(dropdown.isShowing)
        assertEquals(dropdown, popup().contentView)
        assertEquals(250, popup().width)
        assertTrue(popup().isFocusable)
        assertTrue(popup().isOutsideTouchable)

        dropdown.rows[1].performClick()
        assertFalse(dropdown.isShowing)
        assertEquals(1, dismissed)
        assertEquals("2", dropdown.selectedId)
    }

    @Test
    fun `closed from outside, and the same view can be shown again`() {
        val anchor = anchored(100)
        val dropdown = dropdown(anchor.context)
        dropdown.show(anchor)
        popup().dismiss()
        assertFalse(dropdown.isShowing)
        dropdown.show(anchor)
        assertTrue(dropdown.isShowing)
        dropdown.dismiss()
        assertFalse(dropdown.isShowing)
        assertEquals("1", dropdown.selectedId)
    }

    @Test
    fun `longer than the screen — cut to it and scrolled`() {
        val anchor = anchored(100)
        val dropdown = PersonalizationDropdown(anchor.context).apply { items = List(80) { Item("$it", "Item $it") } }
        dropdown.show(anchor)
        val window = popup()
        assertTrue("${window.height}", window.height in 1 until 80 * context.px(32))
        assertTrue(window.height <= window.getMaxAvailableHeight(anchor))
    }

    @Test
    fun `at the bottom of the screen it opens above the anchor and does not cover it`() {
        val anchor = anchored(100, Gravity.BOTTOM)
        val dropdown = PersonalizationDropdown(anchor.context).apply { items = List(80) { Item("$it", "Item $it") } }
        dropdown.show(anchor)
        val top = IntArray(2).also(anchor::getLocationOnScreen)[1]
        assertTrue("${popup().height} above $top", popup().height in 1..(top - 2 * context.px(4)))
    }
}
