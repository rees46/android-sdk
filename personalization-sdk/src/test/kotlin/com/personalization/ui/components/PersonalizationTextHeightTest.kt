package com.personalization.ui.components

import android.content.Context
import android.content.res.Configuration
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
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
import org.robolectric.annotation.GraphicsMode

/**
 * Heights of texts with the real font metrics: the usual graphics of Robolectric makes them up.
 * A line takes its whole line height, as in the design, whether it is the only one or the last one.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PersonalizationTextHeightTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun height(view: View, width: Int? = null): Int = view.measured(width).measuredHeight

    private fun card(type: PersonalizationProductCard.Type, rating: Boolean) = PersonalizationProductCard(context).apply {
        this.type = type
        brand = "Brand"
        name = "Product"
        price = "Price"
        oldPrice = "Old price"
        discount = "-15%"
        actionText = "Action"
        setRating(if (rating) "0" else null, 0)
    }

    @Test
    fun `product cards are as high as in the design`() {
        assertEquals(390, height(card(PersonalizationProductCard.Type.CAROUSEL, rating = true), 220))
        assertEquals(327, height(card(PersonalizationProductCard.Type.GRID, rating = true), 161))
        assertEquals(120, height(card(PersonalizationProductCard.Type.LIST, rating = true), 391))
        // Without the rating: its 24 and the gap above it.
        assertEquals(390 - 32, height(card(PersonalizationProductCard.Type.CAROUSEL, rating = false), 220))
        assertEquals(327 - 32, height(card(PersonalizationProductCard.Type.GRID, rating = false), 161))
        assertEquals(120, height(card(PersonalizationProductCard.Type.LIST, rating = false), 391))
    }

    @Test
    fun `one line and several`() {
        val one = PersonalizationTextView(context).apply { kitText(16, 24); text = "Product" }
        assertEquals(24, height(one, 300))
        val two = PersonalizationTextView(context).apply { kitText(16, 24); text = "Product\nname" }
        assertEquals(48, height(two, 300))
        val three = PersonalizationTextView(context).apply { kitText(18, 28, emphasized = true); text = "a\nb\nc" }
        assertEquals(84, height(three, 300))
        val limited = PersonalizationTextView(context).apply { kitText(16, 24); text = "a\nb\nc\nd"; maxLines = 2 }
        assertEquals(48, height(limited, 300))
        // A place kept for the second line keeps the first one at the top.
        val reserved = PersonalizationTextView(context).apply { kitText(16, 24); text = "Product"; minLines = 2 }
        assertEquals(48, height(reserved, 300))
        assertEquals(one.baseline, reserved.baseline)
    }

    @Test
    fun `the text is in the middle of its line and the paddings stay the view's own`() {
        val view = PersonalizationTextView(context).apply { kitText(20, 32); text = "Title"; setPadding(1, 2, 3, 4) }
        assertEquals(38, height(view, 300))
        view.assertPadding(1, 2, 3, 4)
        val font = view.paint.getFontMetricsInt(null)
        assertEquals(2 + (32 - font) / 2 - view.paint.fontMetricsInt.ascent, view.baseline)
    }

    @Test
    fun `a line lower than the font is not cut`() {
        val view = PersonalizationTextView(context).apply { kitText(20, 20); text = "Title" }
        assertEquals(view.paint.getFontMetricsInt(null), height(view, 300))
    }

    @Test
    fun `a toast of one line is 16 + the font + 16 as before, and each of two lines holds the font`() {
        val one = PersonalizationToast(context).apply { text = "Copied" }
        val font = one.paint.getFontMetricsInt(null)
        assertEquals(context.px(16) * 2 + font, height(one))

        // The server's message the demo showed, in a screen of 390 less 16 a side.
        val two = PersonalizationToast(context).apply {
            text = "Transactional campaign for SMS notifications is not configured"
        }.measured(358)
        assertEquals(2, two.lineCount)
        for (line in 0 until 2) {
            assertTrue("line $line holds the font", two.layout.getLineBottom(line) - two.layout.getLineTop(line) >= font)
        }
        assertEquals(context.px(16) * 2 + font * 2, two.measuredHeight)
    }

    @Test
    fun `components with one line of text`() {
        assertEquals(24, height(PersonalizationTag(context).apply { text = "Tag" }))
        assertEquals(24, height(PersonalizationTag(context).apply { text = "Tag"; onRemove = {} }))
        assertEquals(24, height(PersonalizationLink(context).apply { text = "Cancel" }))
        assertEquals(32, height(PersonalizationTitle(context).apply { text = "Title" }, 300))
        assertEquals(32, height(PersonalizationSectionTitle(context).apply { text = "Title" }, 300))
        assertEquals(20, height(PersonalizationListLabel(context).apply { text = "Label" }))
        assertEquals(32, height(PersonalizationCount(context).apply { set("Showing", 12, "of", 128) }))
        assertEquals(24, height(PersonalizationRating(context).apply { set("4,7", 257) }))
        assertEquals(24, height(PersonalizationAccordion(context).apply { text = "Brand"; count = 12 }))
        assertEquals(28 + 92 * 2, height(PersonalizationEmptyState(context).apply { text = "Nothing" }, 300))
        assertEquals(20, height(PersonalizationMessageDate(context).apply { text = "Today" }, 300))
        assertEquals(20, height(PersonalizationCheckboxWithLabel(context).apply { text = "Label" }))
        assertEquals(20, height(PersonalizationRadioWithLabel(context).apply { text = "Label" }))
        assertEquals(24, height(PersonalizationRatingFull(context).apply { set(4.7f, "4,7", 257) }))
        assertEquals(24, height(PersonalizationStatus(context).apply { text = "Label"; size = PersonalizationStatus.Size.LG }))
        assertEquals(28, height(PersonalizationFieldLabel(context).apply { text = "Label" }))
        assertEquals(24, height(PersonalizationFieldMessage(context).apply { text = "Message" }))
        assertEquals(32, height(PersonalizationMenuItem(context).apply { text = "Label" }, 300))
        assertEquals(40, height(PersonalizationPageTitle(context).apply { text = "Title" }, 300))
        assertEquals(40, height(PersonalizationButtonGroup(context).apply { texts = listOf("A", "B") }))
        assertEquals(48, height(PersonalizationHeader(context).apply { text = "Store" }, 402))
    }

    @Test
    fun `a long checkbox label goes on in lines, the box stays at the first one`() {
        val row = PersonalizationCheckboxWithLabel(context).apply {
            text = "I agree to the processing of personal data under the terms of the shop and its partners"
        }.measured(200)
        val box = row.getChildAt(0)
        val label = row.getChildAt(1) as TextView
        assertTrue("the label wraps", label.lineCount > 1)
        assertEquals(context.px(20 * label.lineCount), height(row, 200))
        // The box of 20 on the first line of 20.
        assertEquals(0, box.top)
        assertEquals(0, label.top)
        assertEquals(context.px(20), box.height)
        assertTrue("the label stays in the row", label.right <= context.px(200))
    }

    @Test
    @Config(fontScale = 1.3f)
    fun `with a large font the box stands in the middle of the label's line, one line as before`() {
        val row = PersonalizationCheckboxWithLabel(context).apply { text = "Label" }.measured(360)
        val box = row.getChildAt(0)
        val label = row.getChildAt(1) as TextView
        // A line of 20 sp is 26 dp at 1.3; the box stays 20.
        assertEquals((20 * 1.3f * context.resources.displayMetrics.density).toInt(), label.lineHeight)
        assertEquals(context.px(20), box.height)
        // As with CENTER_VERTICAL before: the row is the line, the box 3 below its top.
        assertEquals(label.lineHeight, row.measuredHeight)
        assertEquals((label.lineHeight - box.height) / 2, box.top)
        assertEquals(0, label.top)
    }

    @Test
    @Config(fontScale = 1.3f)
    fun `with a large font a long label goes on in lines, the box in the middle of the first one`() {
        val row = PersonalizationCheckboxWithLabel(context).apply {
            text = "I agree to the processing of personal data under the terms of the shop and its partners"
        }.measured(200)
        val box = row.getChildAt(0)
        val label = row.getChildAt(1) as TextView
        assertTrue("the label wraps", label.lineCount > 1)
        // Every line takes its line height, so the first one is the label's top line height.
        assertEquals(label.lineHeight * label.lineCount, label.height)
        assertEquals(0, label.top)
        assertEquals(label.lineHeight / 2f, box.top + box.height / 2f, 1f)
    }

    @Test
    @Config(fontScale = 0.85f)
    fun `with a small font the label's line is lower than the box and goes to its middle`() {
        val row = PersonalizationCheckboxWithLabel(context).apply { text = "Label" }.measured(360)
        val box = row.getChildAt(0)
        val label = row.getChildAt(1) as TextView
        assertTrue(label.lineHeight < box.height)
        assertEquals(0, box.top)
        assertEquals((box.height - label.lineHeight) / 2, label.top)
        assertEquals(box.height, row.measuredHeight)
    }

    @Test
    fun `components of several parts`() {
        val details = PersonalizationPageTitle(context).apply {
            variant = PersonalizationPageTitle.Variant.DETAILS
            text = "Title"
            description = "Description"
        }
        assertEquals(40, height(details, 402))
        val state = PersonalizationState(context).apply {
            icon = R.drawable.personalization_ic_check_circle
            title = "Title"
            message = "Message"
            actionText = "Action"
        }
        assertEquals(16 + 160 + 24 + 40 + 64, height(state, 402))
        val row = PersonalizationSuggestionRow(context).apply { title = "Boots"; subtitle = "\$140"; showImage = true }
        assertEquals(40, height(row, 300))
        assertEquals(20, height(PersonalizationSuggestionRow(context).apply { title = "Boots" }, 300))
        val results = PersonalizationSearchResultsTitle(context).apply {
            text = "Sneakers"
            setResults("Found", 128, "products")
            setFilters(listOf(PersonalizationSearchResultsTitle.Filter("Nike") {}))
        }
        assertEquals(40 + 4 + 40 + 4 + 24, height(results, 402))
        // Without the count and the tags: the title and the row with the switch.
        assertEquals(40 + 4 + 40, height(PersonalizationSearchResultsTitle(context).apply { text = "Sneakers" }, 402))
        val dropdown = PersonalizationDropdown(context).apply {
            items = listOf("1", "2", "3", "4", "5").map { PersonalizationDropdown.Item(it, "Menuitem") }
        }
        assertEquals(176, height(dropdown, 173))
    }

    @Test
    fun `the old price stands on the line of the price, 8 after it`() {
        mapOf(PersonalizationProductCard.Type.CAROUSEL to 220, PersonalizationProductCard.Type.GRID to 161).forEach { (type, width) ->
            val card = card(type, rating = false).measured(width)
            val (price, old) = listOf("Price", "Old price").map { text -> card.descendants<TextView>().single { it.text.toString() == text } }
            assertEquals(type.name, price.top + price.baseline, old.top + old.baseline)
            assertEquals(type.name, 8, old.left - price.right)
        }
    }

    @Test
    fun `a field of many lines grows from two and a half lines to six`() {
        mapOf(
            PersonalizationInputField.Size.LG to (32 to 12),
            PersonalizationInputField.Size.MD to (24 to 8),
            PersonalizationInputField.Size.SM to (24 to 4)
        ).forEach { (size, metrics) ->
            val (line, padding) = metrics
            val field = PersonalizationInputField(context).apply {
                this.size = size
                type = PersonalizationInputField.Type.INPUT
                multiline = true
            }
            assertEquals("$size", line * 5 / 2 + padding * 2, height(field, 320))
            assertEquals(Gravity.TOP, field.editText.gravity and Gravity.VERTICAL_GRAVITY_MASK)
            assertEquals(padding, field.editText.top)
            // A tap under the text is in the field too.
            assertEquals(line * 5 / 2, field.editText.height)
            listOf(1 to 2.5f, 2 to 2.5f, 3 to 3f, 6 to 6f, 9 to 6f).forEach { (lines, expected) ->
                field.text = (1..lines).joinToString("\n") { "Line $it" }
                assertEquals("$size $lines", (line * expected).toInt() + padding * 2, height(field, 320))
            }
            field.multiline = false
            assertEquals("$size", line + padding * 2, height(field, 320))
        }
    }

    @Test
    fun `the time and the badge of a message group are whole with any font`() {
        listOf(1f, 1.3f, 1.5f, 2f).forEach { scale ->
            val large = context.createConfigurationContext(
                Configuration(context.resources.configuration).apply { fontScale = scale }
            )
            val group = PersonalizationMessageGroup(large).apply { title = "Title"; time = "Now"; unreadCount = 5 }.measured(360)
            val badge = group.descendants<PersonalizationBadge>().single()
            val whole = PersonalizationBadge(large).apply { size = PersonalizationBadge.Size.SM; text = "5" }.measured().height
            val side = badge.parent as View
            val time = group.descendants<TextView>().single { it.text.toString() == "Now" }
            assertEquals("$scale", whole, badge.height)
            assertEquals("$scale", side.height, badge.bottom)
            assertEquals("$scale", group.height - 12, side.bottom)
            assertTrue("$scale", badge.top >= time.bottom + 4)
        }
        assertEquals(64, PersonalizationMessageGroup(context).apply { title = "Title"; time = "Now"; unreadCount = 5 }.measured(360).height)
    }

    /** Whether a touch of the text is kept from the page the field stands in. */
    private fun keepsTouch(size: PersonalizationInputField.Size, lines: Int, multiline: Boolean = true): Boolean {
        var kept = false
        val page = object : FrameLayout(context) {
            override fun requestDisallowInterceptTouchEvent(disallowIntercept: Boolean) {
                kept = disallowIntercept
            }
        }
        val field = PersonalizationInputField(context).apply {
            this.size = size
            type = PersonalizationInputField.Type.INPUT
            this.multiline = multiline
            text = (1..lines).joinToString("\n") { "Line $it" }
        }
        page.addView(field)
        page.measured(320)
        field.editText.dispatchTouchEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 20f, 20f, 0))
        return kept
    }

    @Test
    fun `text that does not fit scrolls in the field and not with the page`() {
        PersonalizationInputField.Size.values().forEach { size ->
            listOf(1, 2, 3, 6).forEach { assertFalse("$size $it", keepsTouch(size, it)) }
            listOf(7, 9).forEach { assertTrue("$size $it", keepsTouch(size, it)) }
            assertFalse("$size", keepsTouch(size, 9, multiline = false))
        }
    }

    @Test
    fun `a field of every type is 56, 40 and 32`() {
        PersonalizationInputField.Type.values().forEach { type ->
            mapOf(
                PersonalizationInputField.Size.LG to 56,
                PersonalizationInputField.Size.MD to 40,
                PersonalizationInputField.Size.SM to 32
            ).forEach { (size, expected) ->
                val field = PersonalizationInputField(context).apply { this.size = size; this.type = type; text = "1" }
                assertEquals("$type $size", expected, height(field, 320))
                assertTrue(field.descendants<EditText>().single().measuredHeight <= expected)
            }
        }
    }
}
