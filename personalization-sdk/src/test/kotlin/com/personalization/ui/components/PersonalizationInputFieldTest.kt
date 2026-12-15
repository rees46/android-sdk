package com.personalization.ui.components

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Looper
import android.text.InputType
import android.text.method.PasswordTransformationMethod
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.ImageView
import androidx.test.core.app.ApplicationProvider
import com.personalization.R
import com.personalization.ui.components.PersonalizationInputField.Size
import com.personalization.ui.components.PersonalizationInputField.Type
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PersonalizationInputFieldTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun field(type: Type = Type.INPUT, size: Size = Size.LG) = PersonalizationInputField(context).apply {
        this.size = size
        this.type = type
    }

    private fun icons(field: PersonalizationInputField): List<ImageView> = field.box.descendants<ImageView>()
    private fun start(field: PersonalizationInputField) = icons(field)[0]
    private fun end(field: PersonalizationInputField) = icons(field)[1]
    private fun icon(view: ImageView) = shadowOf(view.drawable).createdFromResId
    private fun token(id: Int) = context.token(id)
    private fun shown(view: View) = view.visibility == View.VISIBLE

    private fun border(field: PersonalizationInputField): Int {
        val state = (field.box.background as GradientDrawable).constantState!!
        val colors = ReflectionHelpers.getField<android.content.res.ColorStateList>(state, "mStrokeColors")
        return colors.defaultColor
    }

    // --- label and message

    @Test
    fun `a plain field is only the box`() {
        val field = field()
        assertEquals(emptyList<String>(), field.shownTexts())
        val box = field.measured(320).box
        assertEquals(0, box.top)
        assertEquals(field.height, box.height)
        assertEquals(context.px(320), box.width)
    }

    @Test
    fun `a label above and a message below, in the size of the field`() {
        val field = field().apply { label = "Email"; message = "We will not share it" }
        val label = field.descendants<PersonalizationFieldLabel>().single()
        val message = field.descendants<PersonalizationFieldMessage>().single()
        assertTrue(shown(label) && shown(message))
        mapOf(
            Size.LG to (18 to 24), Size.MD to (16 to 20), Size.SM to (14 to 16)
        ).forEach { (size, text) ->
            field.size = size
            label.assertText(text.first, text.second, R.color.personalization_text_secondary)
            message.assertText(text.first, text.second, R.color.personalization_text_secondary)
        }
        label.assertPadding(0, 0, 0, 8)
        message.assertPadding(0, 4, 0, 0)
        field.measured(320)
        assertEquals(label.bottom, field.box.top)
        assertEquals(field.box.bottom, message.top)

        field.label = null
        field.message = ""
        assertFalse(shown(label) || shown(message))
    }

    @Test
    fun `danger colours the border, the label and the message, and not a disabled field`() {
        val field = field().apply { label = "Email"; message = "Wrong"; danger = true }
        val label = field.descendants<PersonalizationFieldLabel>().single()
        val message = field.descendants<PersonalizationFieldMessage>().single()
        val danger = token(R.color.personalization_semantic_danger)
        assertEquals(listOf(danger, danger, danger), listOf(border(field), label.currentTextColor, message.currentTextColor))

        field.isEnabled = false
        val hint = token(R.color.personalization_text_hint)
        assertEquals(token(R.color.personalization_line_input), border(field))
        assertEquals(listOf(hint, hint), listOf(label.currentTextColor, message.currentTextColor))
        assertEquals(token(R.color.personalization_background_input_disabled), (field.box.background as GradientDrawable).color!!.defaultColor)

        field.isEnabled = true
        field.danger = false
        assertEquals(token(R.color.personalization_line_input), border(field))
        assertEquals(token(R.color.personalization_text_secondary), label.currentTextColor)
        assertEquals(token(R.color.personalization_background_input), (field.box.background as GradientDrawable).color!!.defaultColor)
    }

    @Test
    fun `danger wins over the focus`() {
        val field = field().onScreen(320)
        field.editText.requestFocus()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(token(R.color.personalization_line_input_focus), border(field))
        field.danger = true
        assertEquals(token(R.color.personalization_semantic_danger), border(field))
    }

    @Test
    fun `a reader gets the error of the field`() {
        val field = field().apply { label = "Email"; message = "Wrong"; danger = true }
        val node = field.onScreen(320).editText.node()
        assertTrue(node.isContentInvalid)
        assertEquals("Wrong", node.error)
    }

    // --- sizes and paddings

    @Test
    fun `paddings per type and size`() {
        fun check(type: Type, size: Size, start: Int, vertical: Int, end: Int) =
            field(type, size).box.assertPadding(start, vertical, end, vertical)
        check(Type.INPUT, Size.LG, 16, 12, 16)
        check(Type.INPUT, Size.MD, 12, 8, 12)
        check(Type.INPUT, Size.SM, 12, 4, 12)
        check(Type.SEARCH, Size.LG, 12, 12, 12)
        check(Type.SEARCH, Size.MD, 8, 8, 8)
        check(Type.SEARCH, Size.SM, 4, 4, 4)
        check(Type.SELECT, Size.LG, 16, 12, 12)
        check(Type.SELECT, Size.MD, 12, 8, 8)
        check(Type.SELECT, Size.SM, 8, 4, 4)
        check(Type.NUMBER, Size.LG, 12, 12, 12)
        check(Type.NUMBER, Size.MD, 8, 8, 8)
        check(Type.NUMBER, Size.SM, 4, 4, 4)
        check(Type.PASSWORD, Size.LG, 16, 12, 12)
        check(Type.PASSWORD, Size.MD, 12, 8, 8)
        check(Type.PASSWORD, Size.SM, 12, 4, 4)
    }

    @Test
    fun `icons of the size`() {
        mapOf(Size.LG to 32, Size.MD to 24, Size.SM to 24).forEach { (size, side) ->
            val field = field(Type.NUMBER, size).measured(320)
            icons(field).forEach { it.assertSize(side, side) }
        }
    }

    @Test
    fun `a field stretched by the host is all box`() {
        val field = field().measured(320, 100)
        assertEquals(context.px(100), field.box.height)
    }

    // --- search and select

    @Test
    fun `search — the magnifier is secondary, the cross is a hint and only with a text`() {
        val field = field(Type.SEARCH)
        assertEquals(token(R.color.personalization_text_secondary), start(field).tint)
        assertFalse(shown(end(field)))
        field.text = "boots"
        assertTrue(shown(end(field)))
        assertEquals(token(R.color.personalization_text_hint), end(field).tint)
        var cleared = 0
        field.onClear = { cleared++ }
        end(field).performClick()
        assertEquals(1, cleared)
        assertEquals("", field.text.toString())
    }

    @Test
    fun `a tap anywhere on a select opens the list`() {
        val field = field(Type.SELECT).apply { text = "Size 42" }
        var opened = 0
        field.onSelectClick = { opened++ }
        field.onScreen(320)
        listOf(40f, field.width - 20f).forEach { x ->
            field.touch(MotionEvent.ACTION_DOWN, x, field.height / 2f)
            field.touch(MotionEvent.ACTION_UP, x, field.height / 2f)
            shadowOf(Looper.getMainLooper()).idle()
        }
        assertEquals(2, opened)
        assertEquals(token(R.color.personalization_text_hint), end(field).tint)
        field.isEnabled = false
        field.touch(MotionEvent.ACTION_DOWN, 40f, field.height / 2f)
        field.touch(MotionEvent.ACTION_UP, 40f, field.height / 2f)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(2, opened)
    }

    @Test
    fun `a reader gets a select as one spinner with its label and value`() {
        val field = field(Type.SELECT).apply { label = "Size"; placeholder = "Choose" }
        assertEquals("android.widget.Spinner", field.node().className)
        assertEquals("Size, Choose", field.node().contentDescription)
        field.text = "42"
        assertEquals("Size, 42", field.node().contentDescription)
    }

    // --- number

    @Test
    fun `number — minus, the value in the middle, plus`() {
        val field = field(Type.NUMBER).apply { value = 1 }
        assertEquals("1", field.text.toString())
        assertEquals(R.drawable.personalization_ic_minus_large, icon(start(field)))
        assertEquals(R.drawable.personalization_ic_plus_large, icon(end(field)))
        assertEquals(Gravity.CENTER, field.editText.gravity)
        assertTrue(shown(start(field)) && shown(end(field)))
        val secondary = token(R.color.personalization_text_secondary)
        assertEquals(listOf(secondary, secondary), icons(field).map { it.tint })
        assertEquals(token(R.color.personalization_text_primary), field.editText.currentTextColor)

        field.isEnabled = false
        val hint = token(R.color.personalization_text_hint)
        assertEquals(listOf(hint, hint), icons(field).map { it.tint })
        assertEquals(hint, field.editText.currentTextColor)
    }

    @Test
    fun `the buttons change the number by the step within the limits`() {
        val field = field(Type.NUMBER).apply { minValue = 1; maxValue = 6; step = 2; value = 3 }
        val changes = mutableListOf<Int>()
        field.onValueChange = { changes += it }
        end(field).performClick()
        end(field).performClick()
        end(field).performClick()
        assertEquals(listOf(5, 6), changes)
        assertEquals("6", field.text.toString())
        assertEquals(token(R.color.personalization_text_hint), end(field).tint)
        assertFalse(end(field).isEnabled)
        repeat(4) { start(field).performClick() }
        assertEquals(listOf(5, 6, 4, 2, 1), changes)
        assertEquals(token(R.color.personalization_text_hint), start(field).tint)
        assertEquals(token(R.color.personalization_text_secondary), end(field).tint)
    }

    @Test
    fun `limits hold the value, also when they come later`() {
        val field = field(Type.NUMBER).apply { value = 10; maxValue = 5 }
        assertEquals(5, field.value)
        assertEquals("5", field.text.toString())
        field.minValue = 1
        field.value = -3
        assertEquals(1, field.value)
        field.minValue = null
        field.maxValue = null
        field.value = Int.MAX_VALUE
        end(field).performClick()
        assertEquals(Int.MAX_VALUE, field.value)
    }

    @Test
    fun `a typed number is reported, one out of the limits returns to the last good one`() {
        val field = field(Type.NUMBER).apply { minValue = 1; maxValue = 20; value = 2 }.onScreen(320)
        val changes = mutableListOf<Int>()
        field.onValueChange = { changes += it }
        field.editText.requestFocus()
        field.editText.setText("15")
        assertEquals(15, field.value)
        field.editText.setText("")
        field.editText.setText("99")
        assertEquals(listOf(15), changes)
        assertEquals(15, field.value)
        field.isFocusableInTouchMode = true
        field.requestFocus()
        field.editText.clearFocus()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("15", field.text.toString())
    }

    @Test
    fun `the keyboard is numeric, the sign only when a negative number is possible`() {
        val field = field(Type.NUMBER)
        assertEquals(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED, field.editText.inputType)
        field.minValue = 0
        assertEquals(InputType.TYPE_CLASS_NUMBER, field.editText.inputType)
        field.type = Type.INPUT
        assertEquals(InputType.TYPE_CLASS_TEXT, field.editText.inputType)
        assertNotEquals(Gravity.CENTER, field.editText.gravity)
        assertFalse(shown(start(field)) || shown(end(field)))
    }

    @Test
    fun `the buttons have labels for a reader`() {
        val field = field(Type.NUMBER)
        assertEquals(listOf("Decrease", "Increase"), icons(field).map { it.contentDescription })
        assertTrue(icons(field).all { it.node().className == "android.widget.Button" })
    }

    // --- password

    @Test
    fun `password is hidden, the eye shows it and turns brand`() {
        val field = field(Type.PASSWORD).apply { text = "secret" }
        val typeface = field.editText.typeface
        assertTrue(field.editText.transformationMethod is PasswordTransformationMethod)
        assertEquals(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD, field.editText.inputType)
        assertEquals(R.drawable.personalization_ic_eye_slash, icon(end(field)))
        assertEquals(token(R.color.personalization_text_hint), end(field).tint)
        assertEquals("Show password", end(field).contentDescription)

        end(field).performClick()
        assertTrue(field.isPasswordRevealed)
        assertFalse(field.editText.transformationMethod is PasswordTransformationMethod)
        assertEquals(token(R.color.personalization_text_brand), end(field).tint)
        assertEquals("Hide password", end(field).contentDescription)
        assertEquals(typeface, field.editText.typeface)

        end(field).performClick()
        assertTrue(field.editText.transformationMethod is PasswordTransformationMethod)
        field.type = Type.INPUT
        assertFalse(field.editText.transformationMethod is PasswordTransformationMethod)
        assertEquals("secret", field.text.toString())
    }

    // --- many lines

    @Test
    fun `return adds a line, and one line takes the field back`() {
        val field = field(Type.INPUT).apply { multiline = true }
        assertTrue(field.editText.inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0)
        assertEquals(6 * field.editText.lineHeight, field.editText.maxHeight)
        assertEquals(Gravity.TOP, field.box.gravity and Gravity.VERTICAL_GRAVITY_MASK)
        field.text = "First\nSecond"
        assertEquals("First\nSecond", field.text.toString())

        field.multiline = false
        assertFalse(field.editText.inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0)
        assertEquals(1, field.editText.maxLines)
        assertEquals(Gravity.CENTER_VERTICAL, field.box.gravity and Gravity.VERTICAL_GRAVITY_MASK)
        assertEquals("First\nSecond", field.text.toString())
    }

    @Test
    fun `only a text field has many lines`() {
        Type.values().filter { it != Type.INPUT }.forEach { type ->
            val field = field(type).apply { multiline = true }
            assertEquals(type.name, 1, field.editText.maxLines)
            assertFalse(type.name, field.editText.inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0)
            field.type = Type.INPUT
            assertEquals(type.name, 6 * field.editText.lineHeight, field.editText.maxHeight)
            field.type = type
            assertEquals(type.name, 1, field.editText.maxLines)
        }
        val number = field(Type.NUMBER).apply { multiline = true }
        assertEquals(Gravity.CENTER, number.editText.gravity)
        val password = field(Type.INPUT).apply { multiline = true; type = Type.PASSWORD }
        assertTrue(password.editText.transformationMethod is PasswordTransformationMethod)
    }

    @Test
    fun `many lines keep the label, the message, the danger and the disabled looks`() {
        val field = field().apply { multiline = true; label = "Pros"; message = "Too long"; danger = true }
        val label = field.descendants<PersonalizationFieldLabel>().single()
        val message = field.descendants<PersonalizationFieldMessage>().single()
        val danger = token(R.color.personalization_semantic_danger)
        assertEquals(listOf(danger, danger, danger), listOf(border(field), label.currentTextColor, message.currentTextColor))
        field.isEnabled = false
        assertEquals(token(R.color.personalization_text_hint), label.currentTextColor)
        assertEquals(
            token(R.color.personalization_background_input_disabled),
            (field.box.background as GradientDrawable).color!!.defaultColor
        )
    }

    @Test
    fun `many lines keep the keyboard of the host`() {
        val field = field(Type.INPUT)
        field.editText.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        field.multiline = true
        assertTrue(field.editText.inputType and InputType.TYPE_TEXT_FLAG_CAP_SENTENCES != 0)
        field.multiline = false
        assertEquals(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, field.editText.inputType)
    }

    @Test
    fun `the keyboard a host set on a text field stays`() {
        val field = field(Type.INPUT)
        field.editText.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
        field.size = Size.SM
        field.danger = true
        field.type = Type.SEARCH
        assertEquals(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, field.editText.inputType)
    }
}
