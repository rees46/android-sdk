package com.personalization.ui.components

import android.content.Context
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.personalization.R
import com.personalization.ui.components.PersonalizationButtonGroup.GroupView
import com.personalization.ui.components.PersonalizationButtonGroup.Item
import com.personalization.ui.components.PersonalizationButtonGroup.Size
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PersonalizationButtonGroupTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun icons(view: GroupView = GroupView.PRIMARY, size: Size = Size.MD) = PersonalizationButtonGroup(context).apply {
        this.size = size
        groupView = view
        items = listOf(
            Item(R.drawable.personalization_ic_grid_2x2, R.drawable.personalization_ic_grid_2x2_fill),
            Item(R.drawable.personalization_ic_list, R.drawable.personalization_ic_list_fill)
        )
    }

    private fun texts(view: GroupView = GroupView.PRIMARY, size: Size = Size.MD) = PersonalizationButtonGroup(context).apply {
        this.size = size
        groupView = view
        texts = listOf("First", "Second")
    }

    private fun segment(group: PersonalizationButtonGroup, index: Int): View = group.getChildAt(index)

    private fun assertColors(group: PersonalizationButtonGroup, background: Int, foreground: Int) {
        fun color(view: View) = (view as? TextView)?.currentTextColor ?: (view as ImageView).tint
        assertEquals(context.token(background), segment(group, 0).fill())
        assertEquals(context.token(foreground), color(segment(group, 0)))
        assertEquals(context.token(R.color.personalization_background_transparent), segment(group, 1).fill())
        assertEquals(context.token(R.color.personalization_text_hint), color(segment(group, 1)))
    }

    @Test
    fun `primary and secondary colours for icons and texts`() {
        listOf(icons(), texts()).forEach {
            assertColors(it, R.color.personalization_brand_primary, R.color.personalization_text_light_primary)
        }
        listOf(icons(GroupView.SECONDARY), texts(GroupView.SECONDARY)).forEach {
            assertColors(it, R.color.personalization_button_secondary_focus, R.color.personalization_text_primary)
        }
    }

    @Test
    @Config(qualifiers = "night")
    fun `the active segment of the primary view stays white in the dark theme`() {
        assertEquals(0xFFFFFFFF.toInt(), (segment(icons(), 0) as ImageView).tint)
    }

    @Test
    fun `the view can be switched after the segments are set`() {
        val group = texts().apply { groupView = GroupView.SECONDARY }
        assertColors(group, R.color.personalization_button_secondary_focus, R.color.personalization_text_primary)
    }

    @Test
    fun `text segments, MD 40 over 36 and SM 32 over 28`() {
        val md = texts().measured()
        md.assertPadding(2, 2, 2, 2)
        (segment(md, 0) as TextView).assertBoxHeight(36)
        segment(md, 0).assertPadding(16, 6, 16, 6)
        (segment(md, 0) as TextView).assertText(16, 24, R.color.personalization_text_light_primary)

        val sm = texts(size = Size.SM).measured()
        sm.assertPadding(2, 2, 2, 2)
        (segment(sm, 0) as TextView).assertBoxHeight(28)
        segment(sm, 0).assertPadding(12, 2, 12, 2)
        (segment(sm, 0) as TextView).assertText(14, 24, R.color.personalization_text_light_primary)
    }

    @Test
    fun `icon segments keep their sizes, the group takes the radius of its size`() {
        val md = icons().measured()
        md.assertSize(78, 40)
        segment(md, 0).assertSize(36, 36)
        assertEquals(context.resources.getDimension(R.dimen.personalization_radius_button_md), md.radius()!!, 0.01f)
        assertEquals(context.resources.getDimension(R.dimen.personalization_radius_segmented_md), segment(md, 0).radius()!!, 0.01f)

        val sm = icons(size = Size.SM).measured()
        sm.assertSize(54, 28)
        segment(sm, 0).assertSize(24, 24)
        assertEquals(context.resources.getDimension(R.dimen.personalization_radius_button_sm), sm.radius()!!, 0.01f)
        assertEquals(context.resources.getDimension(R.dimen.personalization_radius_segmented_sm), segment(sm, 0).radius()!!, 0.01f)
    }

    @Test
    fun `a tap selects, the icon of the active segment is its own`() {
        val group = icons()
        val selected = mutableListOf<Int>()
        group.onSelected = { selected += it }
        fun icon(index: Int) = shadowOf((segment(group, index) as ImageView).drawable).createdFromResId
        assertEquals(R.drawable.personalization_ic_grid_2x2_fill, icon(0))
        segment(group, 1).performClick()
        assertEquals(listOf(1), selected)
        assertEquals(1, group.selectedIndex)
        assertEquals(R.drawable.personalization_ic_grid_2x2, icon(0))
        assertEquals(R.drawable.personalization_ic_list_fill, icon(1))
    }

    @Test
    fun `texts take over the icons, and a shorter list drops the selection to the first`() {
        val group = icons().apply { texts = listOf("A", "B", "C"); selectedIndex = 2 }
        assertEquals(listOf("A", "B", "C"), group.shownTexts())
        group.texts = listOf("A", "B")
        assertEquals(0, group.selectedIndex)
        group.texts = emptyList()
        assertEquals(2, group.descendants<ImageView>().size)
    }

    @Test
    fun `a reader gets buttons, the selected one marked, icons with the given labels`() {
        val group = icons().apply { itemDescriptions = listOf("Grid", "List") }
        assertEquals("android.widget.Button", segment(group, 0).node().className)
        assertEquals(listOf(true, false), (0..1).map { segment(group, it).node().isSelected })
        assertEquals("List", segment(group, 1).contentDescription)
    }
}
