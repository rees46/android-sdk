package com.personalization.ui.components

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.ImageView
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PersonalizationCartItemTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun item(configure: PersonalizationCartItem.() -> Unit = {}) = PersonalizationCartItem(context).apply {
        price = "1 000 ₽"
        oldPrice = "1 550 ₽"
        name = "Product"
        configure()
    }

    private fun full(configure: PersonalizationCartItem.() -> Unit = {}) = item {
        actionText = "Buy"
        onSelectedChange = {}
        onFavoriteChange = {}
        onRemove = {}
        onQuantityChange = {}
        onAction = {}
        onClick = {}
        configure()
    }

    private fun text(view: View, text: String) = view.descendants<TextView>().single { it.text.toString() == text }
    private fun buttons(view: View) = view.descendants<PersonalizationButton>().filter { it.isVisibleUpTo(view) }
    private fun field(view: View) = view.descendants<PersonalizationInputField>().single()
    private fun checkbox(view: View) = view.descendants<PersonalizationCheckbox>().single()
    private fun icon(button: PersonalizationButton): ImageView = button.descendants<ImageView>().first { it.visibility == View.VISIBLE }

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

    @Test
    fun `the geometry of the design`() {
        val item = full().measured(391)
        item.assertSize(391, 156)
        item.image.assertSize(120, 120)
        assertTrue(item.image.clipToOutline)
        val price = text(item, "1 000 ₽")
        val old = text(item, "1 550 ₽")
        val name = text(item, "Product")
        price.assertText(16, 24, R.color.personalization_text_primary)
        old.assertText(14, 20, R.color.personalization_text_hint)
        name.assertText(14, 20, R.color.personalization_text_primary)
        assertEquals(132 to 0, at(item, price))
        assertEquals(4, at(item, old).first - at(item, price).first - price.width)
        assertEquals(at(item, price).second + price.baseline, at(item, old).second + old.baseline)
        assertEquals(0, old.paintFlags and android.graphics.Paint.STRIKE_THRU_TEXT_FLAG)
        assertEquals(132 to 28, at(item, name))
        // The name fills the rest of the height of the image.
        assertEquals(92, name.height)
        assertEquals(4, name.maxLines)

        val (heart, remove, action) = buttons(item)
        heart.assertSize(32, 32)
        remove.assertSize(32, 32)
        assertEquals(0 to 124, at(item, heart))
        assertEquals(40 to 124, at(item, remove))
        val field = field(item)
        field.assertSize(110, 32)
        assertEquals(action.width, 391 - at(item, action).first)
        assertEquals(16, at(item, action).first - at(item, field).first - 110)
        assertEquals(PersonalizationButton.Size.SM to PersonalizationButton.ButtonView.SECONDARY, action.size to action.buttonView)
    }

    @Test
    fun `the checkbox on its plate in the corner of the image`() {
        val item = full().measured(391)
        val checkbox = checkbox(item)
        val plate = checkbox.parent as View
        plate.assertSize(24, 24)
        checkbox.assertSize(20, 20)
        assertEquals(0 to 0, at(item, checkbox))
        assertEquals(context.token(R.color.personalization_brand_background), plate.fill())
        assertArrayEquals(
            floatArrayOf(0f, 0f, 0f, 0f, 6f, 6f, 0f, 0f), (plate.background as GradientDrawable).cornerRadii!!, 0.01f
        )
        // Not cut by the corner of the image.
        assertFalse(plate.parent === item.image)
        context.supportRtl()
        item.layoutDirection = View.LAYOUT_DIRECTION_RTL
        assertArrayEquals(
            floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 6f, 6f), (plate.background as GradientDrawable).cornerRadii!!, 0.01f
        )
    }

    @Test
    fun `a part without its callback is not drawn`() {
        val item = item { actionText = "Buy" }.measured(391)
        assertFalse(checkbox(item).isVisibleUpTo(item))
        assertEquals(0, buttons(item).size)
        assertEquals(listOf("1 000 ₽", "1 550 ₽", "Product", "1"), item.shownTexts())
        // The quantity stays on the right, disabled.
        assertFalse(field(item).isEnabled)
        assertEquals(391 - 110, at(item, field(item)).first)

        item.oldPrice = null
        item.onRemove = {}
        assertEquals(listOf("1 000 ₽", "Product", "1"), item.shownTexts())
        assertEquals(listOf("Remove"), buttons(item).map { it.contentDescription })
        item.onAction = {}
        assertEquals(2, buttons(item).size)
        item.actionText = null
        assertEquals(1, buttons(item).size)
        val clickable = listOf(item.image.parent as View, text(item, "Product"))
        assertTrue(clickable.none { it.isClickable })
        item.onClick = {}
        assertTrue(clickable.all { it.isClickable })
    }

    @Test
    fun `callbacks`() {
        val events = mutableListOf<String>()
        val item = full {
            onSelectedChange = { events += "selected $it" }
            onFavoriteChange = { events += "favorite $it" }
            onRemove = { events += "remove" }
            onQuantityChange = { events += "quantity $it" }
            onAction = { events += "action" }
            onClick = { events += "click" }
        }.measured(391)
        val (heart, remove, action) = buttons(item)
        checkbox(item).performClick()
        assertTrue(item.isSelected)
        checkbox(item).performClick()
        heart.performClick()
        assertTrue(item.isFavorite)
        remove.performClick()
        field(item).descendants<ImageView>().last().performClick()
        assertEquals(2, item.quantity)
        action.performClick()
        (item.image.parent as View).performClick()
        text(item, "Product").performClick()
        assertEquals(
            listOf("selected true", "selected false", "favorite true", "remove", "quantity 2", "action", "click", "click"),
            events
        )
    }

    @Test
    fun `properties set by the host report nothing`() {
        val events = mutableListOf<String>()
        val item = full {
            onSelectedChange = { events += "selected" }
            onFavoriteChange = { events += "favorite" }
            onQuantityChange = { events += "quantity" }
        }
        item.isSelected = true
        item.isFavorite = true
        item.quantity = 3
        assertEquals(emptyList<String>(), events)
        assertEquals(PersonalizationCheckbox.CheckState.CHECKED, checkbox(item).checkState)
        assertEquals("3", field(item).text.toString())
    }

    @Test
    fun `limits and availability of the quantity`() {
        val item = full { maxQuantity = 2; quantity = 5 }
        assertEquals(2, item.quantity)
        item.minQuantity = 2
        assertEquals(2, item.quantity)
        assertTrue(field(item).isEnabled)
        item.quantityEnabled = false
        assertFalse(field(item).isEnabled)
        item.quantityEnabled = true
        item.onQuantityChange = null
        assertFalse(field(item).isEnabled)
        assertEquals(1, item().quantity)
    }

    private fun checkColours() {
        val item = full()
        val (heart, remove) = buttons(item)
        assertEquals(context.token(R.color.personalization_text_secondary), icon(heart).tint)
        assertEquals(R.drawable.personalization_ic_heart, shadowOf(icon(heart).drawable).createdFromResId)
        assertEquals(context.token(R.color.personalization_text_secondary), icon(remove).tint)
        assertEquals(R.drawable.personalization_ic_trash_can_alt, shadowOf(icon(remove).drawable).createdFromResId)
        item.isFavorite = true
        assertEquals(context.token(R.color.personalization_semantic_danger), icon(heart).tint)
        assertEquals(R.drawable.personalization_ic_heart_fill, shadowOf(icon(heart).drawable).createdFromResId)
    }

    @Test
    fun `colours of the icons`() = checkColours()

    @Test
    @Config(qualifiers = "night")
    fun `colours of the icons in the dark theme`() {
        checkColours()
        assertEquals(0xFF0D0D0D.toInt(), (checkbox(full()).parent as View).fill())
    }

    @Test
    fun `a narrow card takes the quantity and the button to the second line`() {
        val item = full { actionText = "Buy with one click" }.measured(288)
        val (heart, remove, action) = buttons(item)
        assertEquals(at(item, heart).second, at(item, remove).second)
        assertTrue(at(item, field(item)).second >= at(item, heart).second + 32)
        assertEquals(at(item, field(item)).second, at(item, action).second)
        assertEquals(288, at(item, action).first + action.width)
    }

    @Test
    fun `when the quantity and the button do not fit together either, both are at the end`() {
        val item = full { actionText = "Buy this product with one click" }.measured(250)
        val action = buttons(item)[2]
        assertTrue(at(item, action).second >= at(item, field(item)).second + 32)
        assertEquals(250, at(item, action).first + action.width)
        assertEquals(250, at(item, field(item)).first + field(item).width)
    }

    @Test
    @Config(qualifiers = "w320dp")
    fun `a long name and a large font`() {
        val item = full { name = "A very long name of a product ".repeat(12) }.measured(391)
        val name = item.descendants<TextView>().single { it.text.startsWith("A very long") }
        assertEquals(4, name.lineCount)
        item.assertSize(391, 156)

        val large = context.createConfigurationContext(
            android.content.res.Configuration(context.resources.configuration).apply { fontScale = 2f }
        )
        val big = PersonalizationCartItem(large).apply {
            price = "1 000 ₽"
            oldPrice = "1 550 ₽"
            this.name = "A long name of a product that takes several lines of a large font"
            actionText = "Buy"
            onRemove = {}
            onFavoriteChange = {}
            onQuantityChange = {}
            onAction = {}
        }
        big.measured(288)
        // Nothing is cut: every text is inside its line box and the card.
        big.descendants<TextView>().filter { it.isVisibleUpTo(big) }.forEach {
            val (left, top) = at(big, it)
            assertTrue("${it.text}", left >= 0 && left + it.width <= 288 && top + it.height <= big.height)
        }
        assertTrue(big.height > 156)
    }

    @Test
    fun `a screen reader gets the controls with their names and states`() {
        val item = full { isSelected = true; isFavorite = true }
        assertEquals("Product", checkbox(item).contentDescription)
        val (heart, remove) = buttons(item)
        item.onScreen(391)
        assertEquals("android.widget.CheckBox", heart.node().className)
        assertTrue(heart.node().isChecked)
        assertEquals("Favorite", heart.contentDescription)
        assertEquals("Remove", remove.contentDescription)
        assertTrue(checkbox(item).node().isChecked)
        // The mark is of the item, not of its controls.
        assertTrue(item.isSelected)
        assertTrue(item.all().drop(1).none { it.isSelected })
    }
}
