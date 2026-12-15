package com.personalization.ui.components

import android.content.Context
import android.widget.ImageView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.personalization.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PersonalizationMenuItemTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun item() = PersonalizationMenuItem(context).apply { text = "Orders" }

    private fun icons(item: PersonalizationMenuItem) = item.descendants<ImageView>().filter { it.isVisibleUpTo(item) }

    @Test
    fun `a full row`() {
        val item = item().apply { icon = R.drawable.personalization_ic_bags; badge = "3" }.measured(402)
        assertEquals(context.px(32), item.minimumHeight)
        assertEquals(listOf("Orders", "3"), item.shownTexts())
        val (start, arrow) = icons(item)
        start.assertSize(32, 32)
        arrow.assertSize(32, 32)
        val hint = context.token(R.color.personalization_text_hint)
        assertEquals(listOf(hint, hint), listOf(start.tint, arrow.tint))
        assertEquals(R.drawable.personalization_ic_angle_right, shadowOf(arrow.drawable).createdFromResId)
        val label = item.descendants<TextView>().first()
        label.assertText(18, 28, R.color.personalization_text_primary)
        assertEquals(context.px(48), label.left)
        assertEquals(context.px(402), arrow.right)
        val badge = item.descendants<PersonalizationBadge>().single()
        assertEquals(PersonalizationBadge.Size.MD to PersonalizationBadge.BadgeView.PRIMARY, badge.size to badge.badgeView)
        assertEquals(arrow.left - context.px(16), badge.right)
    }

    @Test
    fun `icon, badge and arrow are optional`() {
        val item = item().apply { showArrow = false }.measured(402)
        assertEquals(emptyList<ImageView>(), icons(item))
        assertEquals(listOf("Orders"), item.shownTexts())
        assertEquals(0, item.descendants<TextView>().first().left)
        item.badge = ""
        assertEquals(listOf("Orders"), item.shownTexts())
    }

    @Test
    fun `a tap, and the role of a button only when it has one`() {
        val item = item()
        assertNotEquals("android.widget.Button", item.node().className)
        var clicked = 0
        item.setOnClickListener { clicked++ }
        item.performClick()
        assertEquals(1, clicked)
        assertEquals("android.widget.Button", item.node().className)
    }
}
