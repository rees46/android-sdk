package com.personalization.ui.components

import android.content.Context
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.personalization.R
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PersonalizationProfileCardTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun card() = PersonalizationProfileCard(context).apply {
        avatar.initials = "UN"
        name = "User Name"
        details = "+7 (123) 123-45-67"
    }

    private fun text(view: View, text: String) = view.descendants<TextView>().single { it.text.toString() == text }

    private fun check() {
        val card = card().apply { onEdit = {} }.measured(402)
        card.assertSize(402, 80)
        assertEquals(PersonalizationAvatar.Size.LG, card.avatar.size)
        card.avatar.assertSize(80, 80)
        val name = text(card, "User Name")
        name.assertText(20, 32, R.color.personalization_text_primary)
        text(card, "+7 (123) 123-45-67").assertText(14, 20, R.color.personalization_text_hint)
        val column = name.parent as View
        assertEquals(listOf(96, 14, 52), listOf(column.left, column.top, column.height))
        val edit = card.descendants<PersonalizationButton>().single()
        edit.assertSize(40, 40)
        assertEquals(listOf(402, 16), listOf(edit.right, edit.left - column.right))
        val icon = edit.descendants<ImageView>().first { it.visibility == View.VISIBLE }
        assertEquals(R.drawable.personalization_ic_pen_paper, shadowOf(icon.drawable).createdFromResId)
        assertEquals(context.token(R.color.personalization_text_primary), icon.tint)
        assertEquals("Edit", edit.contentDescription)
    }

    @Test
    fun `the card of the design`() = check()

    @Test
    @Config(qualifiers = "night")
    fun `the dark theme`() = check()

    @Test
    fun `the pencil is there only with a callback, the details are optional`() {
        val card = card()
        val edit = card.descendants<PersonalizationButton>().single()
        assertEquals(View.GONE, edit.visibility)
        var edited = 0
        card.onEdit = { edited++ }
        edit.performClick()
        assertEquals(1, edited)
        card.details = null
        assertEquals(listOf("UN", "User Name"), card.shownTexts())
        card.onEdit = null
        assertEquals(View.GONE, edit.visibility)
    }
}
