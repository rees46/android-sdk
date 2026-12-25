package com.personalization.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Outline
import android.view.View
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.personalization.R
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The group of messages and a message. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PersonalizationMessagesTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun group(configure: PersonalizationMessageGroup.() -> Unit = {}) = PersonalizationMessageGroup(context).apply {
        avatar.initials = "AV"
        title = "Title"
        details = "Details"
        time = "Now"
        unreadCount = 5
        configure()
    }

    private fun text(view: View, text: String) = view.descendants<TextView>().single { it.text.toString() == text }

    private fun at(root: View, view: View): Pair<Int, Int> {
        var left = 0
        var top = 0
        var current: View = view
        while (current !== root) {
            left += current.left
            top += current.top
            current = current.parent as View
        }
        return left to top
    }

    private fun checkGroup() {
        val group = group().measured(360)
        group.assertSize(360, 64)
        group.assertPadding(12, 12, 12, 12)
        assertEquals(context.token(R.color.personalization_background_card), group.fill())
        assertEquals(16f, group.radius()!!, 0f)
        assertEquals(2f, group.elevation, 0f)
        assertEquals(PersonalizationAvatar.Size.SM, group.avatar.size)
        text(group, "Title").assertText(16, 20, R.color.personalization_text_primary)
        text(group, "Details").assertText(14, 20, R.color.personalization_text_secondary)
        text(group, "Now").assertText(12, 16, R.color.personalization_text_hint)
        assertEquals(64 to 12, at(group, text(group, "Title")))
        assertEquals(64 to 32, at(group, text(group, "Details")))
        val badge = group.descendants<PersonalizationBadge>().single()
        assertEquals(PersonalizationBadge.Size.SM to PersonalizationBadge.BadgeView.INFO, badge.size to badge.badgeView)
        // Time at the top, badge at the bottom, both at the right edge.
        assertEquals(12, at(group, text(group, "Now")).second)
        assertEquals(348, at(group, text(group, "Now")).first + text(group, "Now").width)
        assertEquals(348 to 52, at(group, badge).first + badge.width to at(group, badge).second + badge.height)
    }

    @Test
    fun `the group of the design`() = checkGroup()

    @Test
    fun `the group is as tall as its content when it may be taller — a card of a list that fills the screen`() {
        val group = group()
        group.measure(
            View.MeasureSpec.makeMeasureSpec(context.px(360), View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(context.px(800), View.MeasureSpec.AT_MOST)
        )
        assertEquals(context.px(64), group.measuredHeight)
    }

    @Test
    @Config(qualifiers = "night")
    fun `the group in the dark theme`() = checkGroup()

    @Test
    fun `details wrap, and the badge stays at the bottom`() {
        val group = group { details = "Changes of the statuses of orders and returns, and some more words to wrap" }.measured(360)
        assertTrue(group.height > 64)
        val badge = group.descendants<PersonalizationBadge>().single()
        assertEquals(group.height - 12, at(group, badge).second + badge.height)
        val details = group.descendants<TextView>().single { it.text.startsWith("Changes") }
        assertTrue(at(group, details).first + details.width <= at(group, text(group, "Now")).first)
    }

    @Test
    fun `the unread number — hidden at zero, cut above 99`() {
        val group = group { unreadCount = 0 }
        val badge = group.descendants<PersonalizationBadge>().single()
        assertEquals(View.GONE, badge.visibility)
        group.unreadCount = 99
        assertEquals("99", badge.text.toString())
        assertEquals(View.VISIBLE, badge.visibility)
        group.unreadCount = 100
        assertEquals("99+", badge.text.toString())
        group.unreadCount = 0
        assertEquals(View.GONE, badge.visibility)
    }

    @Test
    fun `the avatar takes the view and the initials`() {
        val group = group { avatarView = PersonalizationAvatar.AvatarView.INFO }
        assertEquals(context.token(R.color.personalization_semantic_info_subtle), group.avatar.fill())
        assertEquals(PersonalizationAvatar.AvatarView.INFO, group.avatarView)
    }

    @Test
    fun `a reader gets the group as one element with the unread number`() {
        val group = group().onScreen(360)
        assertEquals("Title, Details, Now, Unread: 5", group.node().contentDescription)
        assertEquals(0, group.node().childCount)
        group.unreadCount = 0
        group.details = null
        assertEquals("Title, Now", group.node().contentDescription)
        group.unreadCount = 250
        assertEquals("Title, Now, Unread: 250", group.node().contentDescription)

        assertFalse(group.isClickable)
        var clicked = 0
        group.onClick = { clicked++ }
        group.performClick()
        assertEquals(1, clicked)
        assertEquals("android.widget.Button", group.node().className)
        group.onClick = null
        assertFalse(group.isClickable)
    }

    @Test
    fun `a large font fits the time and the badge one over the other`() {
        val large = context.createConfigurationContext(
            android.content.res.Configuration(context.resources.configuration).apply { fontScale = 2f }
        )
        val group = PersonalizationMessageGroup(large).apply { title = "Title"; time = "Now"; unreadCount = 5 }.measured(360)
        val badge = group.descendants<PersonalizationBadge>().single()
        assertTrue(at(group, badge).second >= at(group, text(group, "Now")).second + text(group, "Now").height)
        assertTrue(at(group, badge).second + badge.height <= group.height)
    }

    // --- message

    private fun message(configure: PersonalizationMessage.() -> Unit = {}) = PersonalizationMessage(context).apply {
        title = "Title"
        text = "Message"
        time = "Now"
        configure()
    }

    @Test
    fun `the message of the design`() {
        val message = message().measured(300)
        message.assertSize(300, 72)
        message.bubble.assertPadding(12, 12, 12, 12)
        assertEquals(8, message.bubble.left)
        // The shadow is the message's: a child's one would be cut at the edge of the message and cover the tail.
        assertEquals(2f, message.elevation, 0f)
        assertEquals(0f, message.bubble.elevation, 0f)
        val outline = Outline().also { message.outlineProvider.getOutline(message, it) }
        assertTrue(!outline.isEmpty && outline.canClip().not())
        text(message, "Title").assertText(12, 16, R.color.personalization_text_primary)
        text(message, "Message").assertText(12, 16, R.color.personalization_text_secondary)
        text(message, "Now").assertText(12, 16, R.color.personalization_text_hint)
        assertArrayEquals(floatArrayOf(16f, 16f, 16f, 16f, 16f, 16f, 0f, 0f), message.bubble.corners(), 0f)
        // The time is on a line of its own, at the right.
        assertEquals(message.bubble.width - 12, text(message, "Now").right)
        assertEquals(44, text(message, "Now").top)
    }

    @Test
    fun `the bubble is as wide as its text and at most 85 percent`() {
        val short = message()
        short.measure(View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.AT_MOST), 0)
        assertEquals(short.bubble.measuredWidth + 8, short.measuredWidth)
        assertTrue(short.bubble.measuredWidth < 100)
        val long = message { text = "A long message that takes several lines ".repeat(6) }.measured(300)
        assertEquals(255, long.bubble.width, 12)
        assertTrue(long.bubble.width <= 255)
        assertTrue(long.height > 72)
    }

    private fun assertEquals(expected: Int, actual: Int, delta: Int) =
        assertTrue("$actual is not $expected ± $delta", actual in expected - delta..expected + delta)

    @Test
    fun `title and time are optional`() {
        val message = message { title = null; time = null }.measured(300)
        assertEquals(listOf("Message"), message.shownTexts())
        message.assertSize(300, 40)
    }

    private fun pixels(message: PersonalizationMessage): Bitmap {
        val bitmap = Bitmap.createBitmap(message.width, message.height, Bitmap.Config.ARGB_8888)
        message.draw(Canvas(bitmap))
        return bitmap
    }

    @Test
    fun `the tail is drawn to the left of the bottom edge in the colour of the bubble`() {
        val message = message().measured(300)
        val bitmap = pixels(message)
        val card = context.token(R.color.personalization_background_card)
        // The corner at the tail is straight; the tail is wide at the bottom and thin at the top.
        assertEquals(card, bitmap.getPixel(9, 71))
        assertEquals(card, bitmap.getPixel(7, 71))
        assertTrue(bitmap.getPixel(3, 71) ushr 24 > 200)
        assertEquals(card, bitmap.getPixel(7, 69))
        assertEquals(0, bitmap.getPixel(2, 64))
        assertEquals(0, bitmap.getPixel(4, 40))
        assertEquals(card, bitmap.getPixel(20, 40))
        // The opposite corner is round.
        assertEquals(0, bitmap.getPixel(message.bubble.right - 1, 71))
    }

    @Test
    @Config(qualifiers = "night")
    fun `the bubble in the dark theme`() {
        val message = message().measured(300)
        assertEquals(0xFF1A1A1A.toInt(), pixels(message).getPixel(9, 71))
        text(message, "Message").assertText(12, 16, R.color.personalization_text_secondary)
    }

    @Test
    fun `right to left the bubble and its tail are on the other side`() {
        context.supportRtl()
        val message = message().apply { layoutDirection = View.LAYOUT_DIRECTION_RTL }.measured(300)
        assertEquals(292, message.bubble.right)
        assertArrayEquals(floatArrayOf(16f, 16f, 16f, 16f, 0f, 0f, 16f, 16f), message.bubble.corners(), 0f)
        assertEquals(context.token(R.color.personalization_background_card), pixels(message).getPixel(292, 71))
        assertTrue(pixels(message).getPixel(296, 71) ushr 24 > 200)
        assertEquals(0, pixels(message).getPixel(message.bubble.left, 71))
    }
}
