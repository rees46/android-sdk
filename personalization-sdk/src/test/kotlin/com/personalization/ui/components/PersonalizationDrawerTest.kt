package com.personalization.ui.components

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Looper
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import com.personalization.R
import com.personalization.ui.components.PersonalizationDrawer.Item
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PersonalizationDrawerTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private val tree = listOf(
        Item(
            "games", "Games", listOf(
                Item("ps", "PlayStation", listOf(Item("ps-acc", "PlayStation accessories"))),
                Item(
                    "console", "Console games", listOf(
                        Item("ps4", "PlayStation 4 games"),
                        Item("deep", "Deep", listOf(Item("deeper", "Deeper", listOf(Item("deepest", "Deepest")))))
                    )
                ),
                Item("gifts", "Gifts")
            )
        ),
        Item("sale", "Sale")
    )

    private fun drawer(items: List<Item> = tree) = PersonalizationDrawer(context).apply {
        title = "Catalog"
        this.items = items
        measured(402, 700)
    }

    private fun summary(drawer: PersonalizationDrawer) = drawer.rows.map { "${it.level}:${it.item.id}" }

    private fun list(drawer: PersonalizationDrawer) = drawer.descendants<RecyclerView>().single()

    private fun row(drawer: PersonalizationDrawer, id: String): PersonalizationDrawer.RowView {
        drawer.measured(402, 700)
        val index = drawer.rows.indexOfFirst { it.item.id == id }
        return list(drawer).findViewHolderForAdapterPosition(index)!!.itemView as PersonalizationDrawer.RowView
    }

    private fun icons(view: View) = view.descendants<ImageView>().filter { it.visibility == View.VISIBLE }

    private fun titleIcons(drawer: PersonalizationDrawer) =
        icons(drawer.getChildAt(0)).map { shadowOf(it.drawable).createdFromResId }

    private fun button(drawer: PersonalizationDrawer, description: String) =
        drawer.descendants<ImageView>().single { it.contentDescription == description }

    @Test
    fun `the first screen is the top level only, with a close button`() {
        val drawer = drawer()
        assertEquals(1, drawer.level)
        assertEquals(listOf("1:games", "1:sale"), summary(drawer))
        assertEquals("Catalog", drawer.getChildAt(0).shownTexts().single())
        assertEquals(listOf(R.drawable.personalization_ic_cross_large), titleIcons(drawer))
        drawer.descendants<TextView>().first().assertText(20, 24, R.color.personalization_text_primary)
        assertEquals(
            context.token(R.color.personalization_background_generic),
            (drawer.background as android.graphics.drawable.ColorDrawable).color
        )
    }

    @Test
    fun `the back icon is secondary and the cross a hint, the title stays primary`() = checkTitleColours()

    @Test
    @Config(qualifiers = "night")
    fun `the colours of the title row in the dark theme`() = checkTitleColours()

    private fun checkTitleColours() {
        val drawer = drawer()
        row(drawer, "games").performClick()
        assertEquals(context.token(R.color.personalization_text_secondary), button(drawer, "Back").tint)
        assertEquals(context.token(R.color.personalization_text_hint), button(drawer, "Close").tint)
        drawer.descendants<TextView>().first().assertText(20, 24, R.color.personalization_text_primary)
    }

    @Test
    fun `a top level row has an arrow when there is something inside`() {
        val drawer = drawer()
        val games = row(drawer, "games")
        games.descendants<TextView>().single().assertText(16, 24, R.color.personalization_text_primary)
        games.descendants<TextView>().single().assertBoxHeight(40)
        assertEquals(context.token(R.color.personalization_text_hint), icons(games).single().tint)
        assertEquals(R.drawable.personalization_ic_angle_right, shadowOf(icons(games).single().drawable).createdFromResId)
        assertEquals(emptyList<ImageView>(), icons(row(drawer, "sale")))
        assertEquals(0, games.paddingLeft)
    }

    @Test
    fun `an opened category lists its children with their own children under them`() {
        val drawer = drawer()
        row(drawer, "games").performClick()
        assertEquals(2, drawer.level)
        assertEquals("Games", drawer.getChildAt(0).shownTexts().single())
        assertEquals(
            listOf(R.drawable.personalization_ic_angle_large_left, R.drawable.personalization_ic_cross_large),
            titleIcons(drawer)
        )
        assertEquals(
            listOf("2:ps", "3:ps-acc", "2:console", "3:ps4", "3:deep", "2:gifts"),
            summary(drawer)
        )
        val parent = row(drawer, "ps")
        parent.descendants<TextView>().single().assertText(16, 24, R.color.personalization_text_primary)
        parent.descendants<TextView>().single().assertBoxHeight(32)
        assertEquals(context.px(32), parent.paddingLeft)
        assertEquals(emptyList<ImageView>(), icons(parent))
        val leaf = row(drawer, "ps-acc")
        leaf.descendants<TextView>().single().assertText(16, 24, R.color.personalization_text_secondary)
        assertEquals(context.px(40), leaf.paddingLeft)

        row(drawer, "console").performClick()
        assertEquals(listOf("3:ps4", "3:deep", "4:deeper"), summary(drawer))
        assertEquals(context.px(48), row(drawer, "deeper").paddingLeft)
        row(drawer, "deeper").performClick()
        // Deeper than the design draws: the last indent is kept.
        assertEquals(listOf("4:deepest"), summary(drawer))
    }

    @Test
    fun `the active row is brand with an arrow in its indent`() {
        val drawer = drawer().apply { activeId = "ps4" }
        row(drawer, "games").performClick()
        val active = row(drawer, "ps4")
        active.descendants<TextView>().single().assertText(16, 24, R.color.personalization_text_brand)
        assertEquals(context.token(R.color.personalization_text_brand), icons(active).single().tint)
        assertEquals(context.px(8), active.paddingLeft)
        assertTrue(active.isSelected)

        drawer.activeId = "ps"
        assertEquals(0, row(drawer, "ps").paddingLeft)
        assertEquals(context.px(40), row(drawer, "ps4").paddingLeft)
        row(drawer, "console").performClick()
        drawer.activeId = "deeper"
        assertEquals(context.px(16), row(drawer, "deeper").paddingLeft)
    }

    @Test
    fun `a leaf is selected, a category with children opens, back returns`() {
        val drawer = drawer()
        val events = mutableListOf<String>()
        drawer.onSelect = { events += "select ${it.id}" }
        drawer.onBack = { events += "back to ${drawer.level}" }
        drawer.onClose = { events += "close" }

        row(drawer, "sale").performClick()
        assertEquals(1, drawer.level)
        row(drawer, "games").performClick()
        row(drawer, "gifts").performClick()
        row(drawer, "console").performClick()
        assertEquals(3, drawer.level)
        button(drawer, "Back").performClick()
        assertTrue(drawer.back())
        assertFalse(drawer.back())
        button(drawer, "Close").performClick()
        assertEquals(
            listOf("select sale", "select gifts", "back to 2", "back to 1", "close"),
            events
        )
        assertEquals(listOf("1:games", "1:sale"), summary(drawer))
    }

    @Test
    fun `a new tree opens from the first screen`() {
        val drawer = drawer()
        row(drawer, "games").performClick()
        drawer.items = listOf(Item("other", "Other"))
        assertEquals(1, drawer.level)
        assertEquals(listOf("1:other"), summary(drawer))
    }

    @Test
    fun `the scrollbar is there only for a list longer than the screen and follows it`() {
        val short = drawer().onScreen()
        assertEquals(View.INVISIBLE, short.descendants<PersonalizationDrawer.Scrollbar>().single().visibility)

        val long = drawer(List(100) { Item("$it", "Item $it") })
        val bar = long.descendants<PersonalizationDrawer.Scrollbar>().single()
        assertEquals(View.VISIBLE, bar.visibility)
        bar.assertSize(10, null)
        // Six to the edge of the screen: in the padding on the right of the list.
        assertEquals(context.px(402 - 6), bar.right)
        assertEquals(0f, bar.offset, 0f)
        assertTrue(bar.extent < 0.5f)

        list(long).scrollBy(0, 100000)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1f, bar.offset + bar.extent, 0.01f)
    }

    @Test
    fun `the scrollbar colours and the thumb`() {
        val drawer = drawer(List(100) { Item("$it", "Item $it") })
        val bar = drawer.descendants<PersonalizationDrawer.Scrollbar>().single()
        val drawn = mutableListOf<Pair<RectF, Int>>()
        bar.draw(object : Canvas() {
            override fun drawRoundRect(rect: RectF, rx: Float, ry: Float, paint: Paint) {
                drawn += RectF(rect) to paint.color
            }
        })
        val (track, thumb) = drawn
        assertEquals(context.token(R.color.personalization_line_generic_subtle), track.second)
        assertEquals(10f, track.first.width(), 0f)
        assertEquals(context.token(R.color.personalization_line_generic), thumb.second)
        assertEquals(6f, thumb.first.width(), 0f)
        assertEquals(2f, thumb.first.top, 0f)
    }

    @Test
    fun `back returns to the place of the list it left`() {
        val items = List(60) { Item("$it", "Item $it", listOf(Item("$it-1", "Child"))) }
        val drawer = drawer(items)
        list(drawer).scrollBy(0, 400)
        drawer.measured(402, 700)
        val before = list(drawer).computeVerticalScrollOffset()
        assertTrue(before > 0)
        list(drawer).getChildAt(3).performClick()
        drawer.measured(402, 700)
        assertEquals(0, list(drawer).computeVerticalScrollOffset())
        drawer.back()
        drawer.measured(402, 700)
        assertEquals(before, list(drawer).computeVerticalScrollOffset())
    }

    @Test
    fun `rows are buttons for a reader`() {
        val drawer = drawer().apply { activeId = "ps" }
        row(drawer, "games").performClick()
        val node = row(drawer, "ps").node()
        assertEquals("android.widget.Button", node.className)
        assertTrue(node.isSelected)
    }
}
