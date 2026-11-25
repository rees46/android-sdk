package com.personalization.ui.components

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.personalization.R
import org.junit.Assert.assertEquals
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
