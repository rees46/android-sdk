package com.personalization.ui.components

import android.content.Context
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.personalization.R
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PersonalizationStateTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun state() = PersonalizationState(context).apply {
        icon = R.drawable.personalization_ic_check_circle
        title = "Title"
        message = "Message"
        actionText = "Action"
    }

    private fun icon(state: PersonalizationState) = state.descendants<ImageView>().first()
    private fun button(state: PersonalizationState) = state.descendants<PersonalizationButton>().single()
    private fun top(view: View) = (view.layoutParams as LinearLayout.LayoutParams).topMargin

    @Test
    fun `all parts`() {
        val state = state().measured(402)
        state.assertPadding(16, 16, 16, 64)
        assertEquals(listOf("Title", "Message", "Action"), state.shownTexts())
        icon(state).assertSize(80, 80)
        val (title, message) = state.descendants<TextView>()
        title.assertText(24, 36, R.color.personalization_text_primary)
        message.assertText(18, 28, R.color.personalization_text_secondary)
        assertEquals(listOf(8, 8, 24).map(context::px), listOf(top(title), top(message), top(button(state))))
        assertEquals(PersonalizationButton.Size.MD, button(state).size)
        assertEquals(PersonalizationButton.ButtonView.PRIMARY, button(state).buttonView)
    }

    @Test
    fun `tones of the icon`() {
        val state = state()
        assertEquals(context.token(R.color.personalization_semantic_neutral_subtle), icon(state).tint)
        state.tone = PersonalizationState.Tone.SUCCESS
        assertEquals(context.token(R.color.personalization_semantic_success), icon(state).tint)
    }

    @Test
    fun `every part is optional and leaves no gap`() {
        val empty = PersonalizationState(context)
        assertEquals(emptyList<String>(), empty.shownTexts())
        assertEquals(false, icon(empty).isVisibleUpTo(empty))
        assertEquals(false, button(empty).isVisibleUpTo(empty))

        val onlyTexts = PersonalizationState(context).apply { title = "Title"; message = "Message" }
        val (titleView, messageView) = onlyTexts.descendants<TextView>()
        assertEquals(listOf(0, 8).map(context::px), listOf(top(titleView), top(messageView)))

        val onlyMessage = PersonalizationState(context).apply { message = "Message"; actionText = "Action" }
        assertEquals(listOf("Message", "Action"), onlyMessage.shownTexts())
        assertEquals(0, top(onlyMessage.descendants<TextView>()[1]))

        val onlyAction = PersonalizationState(context).apply { actionText = "Action" }
        assertEquals(0, top(button(onlyAction)))

        val back = state().apply { icon = null; title = null; message = null; actionText = null }
        assertEquals(emptyList<String>(), back.shownTexts())
    }

    @Test
    fun `the action`() {
        var clicked = 0
        val state = state().apply { onAction = { clicked++ } }
        button(state).performClick()
        assertEquals(1, clicked)
    }
}
