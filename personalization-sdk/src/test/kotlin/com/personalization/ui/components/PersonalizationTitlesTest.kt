package com.personalization.ui.components

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.ImageView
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

/** Page title, section title and the date of messages. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PersonalizationTitlesTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun buttons(view: View) = view.descendants<PersonalizationButton>().filter { it.isVisibleUpTo(view) }

    @Test
    fun `a page title — back, text, close`() {
        val title = PersonalizationPageTitle(context).apply { text = "Title"; showClose = true }.measured(402)
        assertEquals(context.px(40), title.minimumHeight)
        val (back, close) = buttons(title)
        back.assertSize(40, 40)
        close.assertSize(40, 40)
        assertEquals(listOf("Back", "Close"), listOf(back, close).map { it.contentDescription })
        title.descendants<TextView>().first { it.text == "Title" }.assertText(20, 32, R.color.personalization_text_primary)
        assertEquals(listOf("Title"), title.shownTexts())

        val events = mutableListOf<String>()
        title.onBack = { events += "back" }
        title.onClose = { events += "close" }
        buttons(title).forEach { it.performClick() }
        assertEquals(listOf("back", "close"), events)

        title.showBack = false
        title.showClose = false
        assertEquals(0, buttons(title).size)
    }

    private fun iconColour(button: PersonalizationButton): Int? =
        button.descendants<ImageView>().first { it.visibility == View.VISIBLE }.tint

    @Test
    fun `the back icon is primary and the close icon a hint, in both variants`() = checkIconColours()

    @Test
    @Config(qualifiers = "night")
    fun `the icons of a page title in the dark theme`() = checkIconColours()

    private fun checkIconColours() {
        val title = PersonalizationPageTitle(context).apply { text = "Title"; showClose = true }
        PersonalizationPageTitle.Variant.values().forEach { variant ->
            title.variant = variant
            val (back, close) = buttons(title)
            assertEquals(context.token(R.color.personalization_text_primary), iconColour(back))
            assertEquals(context.token(R.color.personalization_text_hint), iconColour(close))
        }
    }

    @Test
    fun `an own icon colour of a button leaves its label and its disabled look alone`() {
        val button = PersonalizationButton(context).apply {
            buttonView = PersonalizationButton.ButtonView.GHOST
            text = "Label"
            iconStart = R.drawable.personalization_ic_cross_large
            iconColorRes = R.color.personalization_text_brand
        }
        val label = button.descendants<TextView>().single()
        val icon = button.descendants<ImageView>().first()
        assertEquals(context.token(R.color.personalization_text_brand), icon.tint)
        assertEquals(context.token(R.color.personalization_text_primary), label.textColors.defaultColor)
        val disabled = intArrayOf(-android.R.attr.state_enabled)
        assertEquals(
            context.token(R.color.personalization_text_hint),
            icon.imageTintList!!.getColorForState(disabled, 0)
        )
        // Changing the look keeps it, and it can be taken back.
        button.size = PersonalizationButton.Size.SM
        assertEquals(context.token(R.color.personalization_text_brand), icon.tint)
        button.iconColorRes = null
        assertEquals(context.token(R.color.personalization_text_primary), icon.tint)
    }

    @Test
    fun `actions of the host stand between the text and the close button`() {
        val title = PersonalizationPageTitle(context).apply { text = "Title"; showClose = true }
        val first = View(context)
        val second = View(context)
        title.setActions(first, second)
        assertTrue(first.isVisibleUpTo(title) && second.isVisibleUpTo(title))
        assertEquals(context.px(4), (second.layoutParams as android.widget.LinearLayout.LayoutParams).marginStart)
        title.setActions()
        assertEquals(null, first.parent)
    }

    @Test
    fun `the avatar's letters in a title are not read apart, the name is next to them`() {
        val title = PersonalizationPageTitle(context).apply {
            variant = PersonalizationPageTitle.Variant.DETAILS
            text = "Orders"
            avatar.initials = "O"
        }
        val letters = title.descendants<TextView>().first { it.text == "O" }
        assertFalse(letters.isImportantForAccessibility)
        assertTrue(title.descendants<TextView>().first { it.text == "Orders" }.isImportantForAccessibility)
    }

    @Test
    fun `the details variant — avatar, text and description`() {
        val title = PersonalizationPageTitle(context).apply {
            text = "Title"
            description = "Description"
            avatar.initials = "AV"
        }
        assertEquals(listOf("Title"), title.shownTexts())
        title.variant = PersonalizationPageTitle.Variant.DETAILS
        assertEquals(listOf("AV", "Title", "Description"), title.shownTexts())
        assertEquals(PersonalizationAvatar.Size.SM, title.avatar.size)
        title.descendants<TextView>().first { it.text == "Title" }.assertText(20, 20, R.color.personalization_text_primary)
        title.descendants<TextView>().first { it.text == "Description" }.assertText(14, 16, R.color.personalization_text_hint)
        title.variant = PersonalizationPageTitle.Variant.PAGE
        assertEquals(listOf("Title"), title.shownTexts())
    }

    @Test
    fun `the arrow to subcategories stands between the title and the trailing view, only with a callback`() {
        val title = PersonalizationTitle(context).apply { text = "Sneakers" }
        assertEquals(0, buttons(title).size)
        val trailing = View(context)
        title.setTrailing(trailing)
        title.setLeading(View(context))
        var opened = 0
        title.onSubcategories = { opened++ }
        val arrow = buttons(title).single()
        arrow.measured().assertSize(40, 40)
        assertEquals(context.token(R.color.personalization_text_hint), iconColour(arrow))
        assertEquals(R.drawable.personalization_ic_angle_large_down, arrow.iconStart)
        assertEquals("Subcategories", arrow.contentDescription)
        assertEquals(title.indexOfChild(trailing) - 1, title.indexOfChild(arrow))
        assertEquals(2, title.indexOfChild(arrow))
        arrow.performClick()
        assertEquals(1, opened)

        // Another callback keeps the arrow, none takes it away.
        title.onSubcategories = { opened += 10 }
        assertEquals(arrow, buttons(title).single())
        arrow.performClick()
        assertEquals(11, opened)
        title.onSubcategories = null
        assertEquals(0, buttons(title).size)
    }

    @Test
    fun `the arrow in the title of results follows the text`() {
        val title = PersonalizationSearchResultsTitle(context).apply { text = "Sneakers"; onSubcategories = {} }
        val arrow = title.descendants<PersonalizationButton>().single { it.contentDescription == "Subcategories" }
        val row = arrow.parent as android.view.ViewGroup
        assertEquals(row.childCount - 1, row.indexOfChild(arrow))
        assertTrue(row.getChildAt(row.indexOfChild(arrow) - 1) is TextView)
        title.onSubcategories = null
        assertEquals(null, arrow.parent)
    }

    private fun resultsTitle() = PersonalizationSearchResultsTitle(context).apply {
        text = "Search results"
        setResults("found", 128, "products")
        setFilters(listOf(PersonalizationSearchResultsTitle.Filter("42-43") {}, PersonalizationSearchResultsTitle.Filter("Black") {}))
    }

    /** Left and top of a view inside the title. */
    private fun at(root: View, view: View): Pair<Int, Int> {
        var x = 0
        var y = 0
        var current = view
        while (current !== root) {
            x += current.left
            y += current.top
            current = current.parent as View
        }
        return context.dp(x) to context.dp(y)
    }

    private fun Context.dp(px: Int) = (px / resources.displayMetrics.density).toInt()

    private fun checkResultsTitle() {
        val title = resultsTitle().measured(370)
        val back = buttons(title).first()
        assertEquals(R.drawable.personalization_ic_angle_large_left, back.iconStart)
        assertEquals("Back", back.contentDescription)
        assertEquals(context.token(R.color.personalization_text_primary), iconColour(back))
        title.descendants<TextView>().first { it.text == "Search results" }.assertText(20, 32, R.color.personalization_text_primary)

        // The row of results under the title, 4 apart: filters, sort, the count, the switch at the end.
        val switch = title.descendants<PersonalizationButtonGroup>().single()
        val (filters, sort) = buttons(title).filter { it.iconStart == R.drawable.personalization_ic_equalizer_horizontal || it.iconStart == R.drawable.personalization_ic_arrows_up_down }
        assertEquals(R.drawable.personalization_ic_equalizer_horizontal, filters.iconStart)
        assertEquals(R.drawable.personalization_ic_arrows_up_down, sort.iconStart)
        assertEquals(0 to 44, at(title, filters))
        assertEquals(44 to 44, at(title, sort))
        val found = title.descendants<TextView>().first { it.text == "found" }
        assertEquals(96, at(title, found).first)
        found.assertText(14, 20, R.color.personalization_text_secondary)
        assertEquals(370, at(title, switch).first + context.dp(switch.width))
        assertEquals(44, at(title, switch).second)
        assertTrue(title.descendants<PersonalizationTitle>().single().descendants<PersonalizationButtonGroup>().isEmpty())

        // Tags 4 under the row of results.
        val tags = title.descendants<PersonalizationTag>()
        assertEquals(listOf(0 to 88, (context.dp(tags[0].width) + 4) to 88), tags.map { at(title, it) })
        assertEquals(PersonalizationTag.TagView.SECONDARY, tags[0].tagView)
    }

    @Test
    fun `the title of results — three rows 4 apart, the switch at the end of the row of results`() = checkResultsTitle()

    @Test
    @Config(qualifiers = "night")
    fun `the title of results in the dark theme`() = checkResultsTitle()

    @Test
    fun `without results the row keeps only the switch, without tags there is no row of tags`() {
        val title = PersonalizationSearchResultsTitle(context).apply { text = "Subcategory" }.measured(370)
        val switch = title.descendants<PersonalizationButtonGroup>().single()
        assertTrue(switch.isVisibleUpTo(title))
        assertEquals(370 to 44, at(title, switch).first + context.dp(switch.width) to at(title, switch).second)
        assertEquals(listOf("Subcategory"), title.shownTexts())
        assertEquals(1, buttons(title).size)

        // A count without a word before it starts the row when the buttons are off.
        title.showFiltersButton = false
        title.showSortButton = false
        title.setResults(null, 12, "products")
        title.measured(370)
        assertEquals(listOf("Subcategory", "12", "products"), title.shownTexts())
        assertEquals(0, at(title, title.descendants<TextView>().first { it.text == "12" }).first)
        title.showSortButton = true
        title.measured(370)
        // The sort button alone stands at the start.
        assertEquals(0, at(title, title.descendants<PersonalizationButton>().first { it.iconStart == R.drawable.personalization_ic_arrows_up_down }).first)
        assertEquals(52, at(title, title.descendants<TextView>().first { it.text == "12" }).first)

        // The switch still works where it is now.
        var chosen = -1
        title.onViewChanged = { chosen = it }
        switch.descendants<View>().filter { it.isClickable }.last().performClick()
        assertEquals(1, chosen)
        assertEquals(1, title.selectedViewIndex)
        // Plain grid-2x2 and list in both states.
        assertEquals(
            listOf(R.drawable.personalization_ic_grid_2x2, R.drawable.personalization_ic_list),
            switch.items.map { it.icon }
        )
        assertEquals(switch.items.map { it.icon }, switch.items.map { it.activeIcon })
    }

    @Test
    fun `a section title with and without show all`() {
        val title = PersonalizationSectionTitle(context).apply { text = "Title" }
        assertEquals(listOf("Title"), title.shownTexts())
        title.descendants<TextView>().first().assertText(20, 32, R.color.personalization_text_primary)
        assertEquals(context.px(32), title.minimumHeight)

        var clicked = 0
        title.showAllText = "Show all"
        title.onShowAll = { clicked++ }
        assertEquals(listOf("Title", "Show all"), title.shownTexts())
        val button = buttons(title).single()
        assertEquals(PersonalizationButton.Size.SM to PersonalizationButton.ButtonView.GHOST, button.size to button.buttonView)
        assertEquals(R.drawable.personalization_ic_angle_large_right, button.iconEnd)
        button.performClick()
        assertEquals(1, clicked)
        title.showAllText = null
        assertEquals(listOf("Title"), title.shownTexts())
    }

    @Test
    fun `the date of messages`() {
        val date = PersonalizationMessageDate(context).apply { text = "20 December 2026" }
        date.assertText(14, 20, R.color.personalization_text_hint)
        assertEquals(Gravity.CENTER, date.gravity)
    }
}
