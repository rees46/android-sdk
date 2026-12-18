package com.personalization.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.os.Looper
import android.text.InputType
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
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
import org.robolectric.shadows.ShadowPopupMenu
import org.robolectric.util.ReflectionHelpers

/**
 * The code field: digits only, typing, a whole code pasted or filled in by autofill, backspace, onComplete once per
 * full code, the error and how it goes, clear, lengths 4 and 6 with their groups, the cells' colours and one field
 * for a screen reader.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PersonalizationCodeFieldTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private val changes = mutableListOf<String>()
    private val completes = mutableListOf<String>()

    private fun field(length: Int = 6): PersonalizationCodeField = PersonalizationCodeField(context).apply {
        this.length = length
        onChange = { changes += it }
        onComplete = { completes += it }
    }.onScreen(widthDp = 360)

    /** A key typed on the keyboard: the text goes in where the cursor is. */
    private fun PersonalizationCodeField.type(text: String) {
        text.forEach { char ->
            val edit = editText.text ?: return
            edit.insert(editText.selectionStart.coerceAtLeast(0), char.toString())
        }
    }

    private fun PersonalizationCodeField.backspace() {
        editText.requestFocus()
        editText.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL))
        editText.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL))
    }

    private fun PersonalizationCodeField.paste(text: String) {
        clipboard().setPrimaryClip(ClipData.newPlainText("code", text))
        editText.requestFocus()
        editText.onTextContextMenuItem(android.R.id.paste)
    }

    private fun clipboard() = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

    private fun cells(field: PersonalizationCodeField): List<TextView> =
        (0 until field.cellsRow.childCount).map { field.cellsRow.getChildAt(it) as TextView }

    private fun digits(field: PersonalizationCodeField): String = cells(field).joinToString("") { it.text }

    private fun border(cell: View): Int {
        val state = (cell.background as GradientDrawable).constantState ?: error("no background")
        return ReflectionHelpers.getField<ColorStateList>(state, "mStrokeColors").defaultColor
    }

    private fun fill(cell: View): Int = (cell.background as GradientDrawable).color?.defaultColor ?: error("no fill")

    private fun token(id: Int) = context.token(id)

    // --- Typing ---------------------------------------------------------------------------------------

    @Test
    fun `digits go into the cells one by one, onComplete once with the whole code`() {
        val field = field()
        field.type("123")
        assertEquals("123", field.code)
        assertEquals("123", digits(field))
        assertFalse(field.isComplete)
        assertTrue(completes.isEmpty())

        field.type("456")
        assertEquals("123456", field.code)
        assertTrue(field.isComplete)
        assertEquals(listOf("123456"), completes)
        assertEquals(listOf("1", "12", "123", "1234", "12345", "123456"), changes)

        // A seventh digit has no cell: nothing changes and nothing is called again.
        field.type("7")
        assertEquals("123456", field.code)
        assertEquals(listOf("123456"), completes)
        assertEquals(6, changes.size)
    }

    @Test
    fun `only digits are taken, the keyboard is the number one`() {
        val field = field()
        field.type("1a2 -3")
        assertEquals("123", field.code)
        assertEquals("123", field.editText.text.toString())
        assertEquals(InputType.TYPE_CLASS_NUMBER, field.editText.inputType and InputType.TYPE_MASK_CLASS)
        assertArrayEquals(arrayOf("smsOTPCode"), field.editText.autofillHints)
    }

    @Test
    fun `backspace takes the last digit away`() {
        val field = field()
        field.type("12345")
        field.backspace()
        assertEquals("1234", field.code)
        assertEquals("1234", digits(field))
        assertEquals("1234", changes.last())
    }

    @Test
    fun `the cursor stays at the end, so digits keep their order`() {
        val field = field()
        field.type("12")
        field.editText.setSelection(0)
        assertEquals(2, field.editText.selectionStart)
        field.type("3")
        assertEquals("123", field.code)
    }

    @Test
    fun `no selection — a range or a long press with an empty clipboard leave the cursor at the end, no handles`() {
        val field = field()
        field.type("123")
        field.editText.setSelection(0, 2)
        assertEquals(3, field.editText.selectionStart)
        assertEquals(3, field.editText.selectionEnd)

        clipboard().clearPrimaryClip()
        field.editText.performLongClick()
        assertEquals(3, field.editText.selectionStart)
        assertEquals(3, field.editText.selectionEnd)
        assertFalse(field.editText.isCursorVisible)
        field.type("4")
        assertEquals("1234", field.code)
    }

    // --- Touch ----------------------------------------------------------------------------------------

    @Test
    fun `the input covers the whole row of cells, as high as a cell`() {
        val field = field()
        field.measured(360)
        val row = field.cellsRow
        assertEquals(row.height, field.editText.height)
        val rowAt = IntArray(2).also(row::getLocationInWindow)
        val inputAt = IntArray(2).also(field.editText::getLocationInWindow)
        assertEquals(rowAt[1], inputAt[1])
        assertTrue(field.editText.width >= row.width)
    }

    @Test
    fun `a tap in the middle of a cell, low in it, puts the focus in the field`() {
        // A context without the AppCompat theme, whose EditText style alone makes a field focusable by a touch.
        val field = field()
        val cell = cells(field)[4]
        val cellAt = IntArray(2).also(cell::getLocationInWindow)
        val fieldAt = IntArray(2).also(field::getLocationInWindow)
        val x = (cellAt[0] - fieldAt[0] + cell.width / 2).toFloat()
        val y = (cellAt[1] - fieldAt[1] + cell.height * 3 / 4).toFloat()
        assertFalse(field.editText.hasFocus())
        field.touch(MotionEvent.ACTION_DOWN, x, y)
        field.touch(MotionEvent.ACTION_UP, x, y)
        assertTrue(field.editText.hasFocus())
    }

    // --- A whole code at once --------------------------------------------------------------------------

    @Test
    fun `a pasted code of 6 digits fills the field and calls onComplete once`() {
        val field = field()
        field.paste("123456")
        assertEquals("123456", field.code)
        assertEquals("123456", digits(field))
        assertEquals(listOf("123456"), completes)
        assertEquals(listOf("123456"), changes)
    }

    @Test
    fun `a pasted code takes the place of what was typed, the digits of an SMS text only`() {
        val field = field()
        field.type("12")
        field.paste("Your code: 654-321")
        assertEquals("654321", field.code)
        assertEquals(listOf("654321"), completes)
    }

    @Test
    fun `a whole code set at once, as autofill does, fills the field`() {
        val field = field()
        field.editText.setText("987654")
        assertEquals("987654", digits(field))
        assertEquals(listOf("987654"), completes)
    }

    @Test
    fun `a long press offers Paste when the clipboard has text`() {
        val field = field()
        clipboard().setPrimaryClip(ClipData.newPlainText("code", "111222"))
        assertTrue(field.editText.performLongClick())
        val menu = ShadowPopupMenu.getLatestPopupMenu() ?: error("no menu")
        val paste = menu.menu.findItem(android.R.id.paste)
        assertEquals(context.getString(android.R.string.paste), paste.title.toString())
        menu.menu.performIdentifierAction(android.R.id.paste, 0)
        assertEquals("111222", field.code)
        assertEquals(listOf("111222"), completes)
    }

    // --- Error ----------------------------------------------------------------------------------------

    @Test
    fun `the error colours the cells and shows Wrong code under them, until the next input`() {
        val field = field()
        field.type("123456")
        field.danger = true
        assertTrue(field.messageView.isShown)
        assertEquals("Wrong code", field.messageView.text.toString())
        // 18/28 Danger, 16 under the cells: nothing more above the line.
        field.messageView.assertText(18, 28, R.color.personalization_semantic_danger)
        assertEquals(context.px(16), (field.messageView.layoutParams as ViewGroup.MarginLayoutParams).topMargin)
        assertEquals(0, field.messageView.paddingTop)
        cells(field).forEach { assertEquals(token(R.color.personalization_semantic_danger), border(it)) }

        field.backspace()
        assertFalse(field.danger)
        assertFalse(field.messageView.isShown)
        cells(field).dropLast(1).forEach { assertEquals(token(R.color.personalization_line_input), border(it)) }
    }

    @Test
    fun `the host's error text, the default back for null and empty`() {
        val field = field()
        field.errorText = "Неверный код"
        field.danger = true
        assertEquals("Неверный код", field.messageView.text.toString())
        field.errorText = ""
        assertEquals("Wrong code", field.messageView.text.toString())
    }

    @Test
    fun `clear empties the field and takes the error away, without onChange`() {
        val field = field()
        field.type("1234")
        changes.clear()
        field.danger = true
        field.clear()
        assertEquals("", field.code)
        assertEquals("", digits(field))
        assertFalse(field.danger)
        assertFalse(field.messageView.isShown)
        assertTrue(changes.isEmpty())
    }

    @Test
    fun `a code set by the host calls nothing`() {
        val field = field()
        field.code = "12a3456789"
        assertEquals("123456", field.code)
        assertEquals("123456", digits(field))
        assertTrue(changes.isEmpty())
        assertTrue(completes.isEmpty())
    }

    // --- Lengths and groups ----------------------------------------------------------------------------

    @Test
    fun `6 cells in two groups of 3 — 36 by 56, 4 between cells, 16 between groups`() {
        val field = field()
        field.measured(360)
        val cells = cells(field)
        assertEquals(6, cells.size)
        cells.forEach { it.assertSize(36, 56) }
        val gaps = cells.zipWithNext { a, b -> b.left - a.right }
        assertEquals(listOf(4, 4, 16, 4, 4).map(context::px), gaps)
        assertEquals(context.px(36 * 6 + 4 * 4 + 16), field.cellsRow.width)
        // The row stands in the middle of the field.
        assertEquals(field.width - field.cellsRow.right, field.cellsRow.left)
    }

    @Test
    fun `length 4 — one group of 4, onComplete at the fourth digit`() {
        val field = field(length = 4)
        field.measured(360)
        val cells = cells(field)
        assertEquals(4, cells.size)
        assertEquals(listOf(4, 4, 4).map(context::px), cells.zipWithNext { a, b -> b.left - a.right })
        field.type("12345")
        assertEquals("1234", field.code)
        assertEquals(listOf("1234"), completes)
    }

    @Test
    fun `a shorter length cuts the typed code`() {
        val field = field()
        field.type("12345")
        field.length = 4
        assertEquals("1234", field.code)
        assertEquals(4, cells(field).size)
        field.length = 0
        assertEquals(1, field.length)
    }

    @Test
    fun `a narrow field gives the cells less width, the gaps stay`() {
        val field = field()
        field.measured(200)
        val cells = cells(field)
        val gaps = context.px(4) * 4 + context.px(16)
        assertEquals((context.px(200) - gaps) / 6, cells.first().width)
        assertTrue(field.cellsRow.width <= context.px(200))
    }

    // --- Look -----------------------------------------------------------------------------------------

    @Test
    fun `the cells take the Input Field's tokens, the next one in focus`() {
        val field = field()
        val cells = cells(field)
        cells.forEach {
            assertEquals(token(R.color.personalization_background_input), fill(it))
            assertEquals(token(R.color.personalization_line_input), border(it))
            (it as TextView).assertText(24, 36, R.color.personalization_text_primary)
        }
        field.editText.requestFocus()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(token(R.color.personalization_line_input_focus), border(cells[0]))
        field.type("12")
        assertEquals(token(R.color.personalization_line_input_focus), border(cells[2]))
        assertEquals(token(R.color.personalization_line_input), border(cells[0]))
    }

    @Test
    fun `an empty cell shows _ in Text Hint, a typed one its digit in Text Primary`() {
        val field = field()
        field.type("12")
        val cells = cells(field)
        assertEquals(listOf("1", "2", "", "", "", ""), cells.map { it.text.toString() })
        cells.forEach { assertEquals("_", it.hint?.toString()) }
        cells.forEach { assertEquals(token(R.color.personalization_text_hint), it.currentHintTextColor) }
        cells.forEach { assertEquals(token(R.color.personalization_text_primary), it.currentTextColor) }
        // What is drawn: the digit where there is one, the placeholder elsewhere.
        assertEquals("12____", cells.joinToString("") { it.text.ifEmpty { it.hint } })
    }

    @Test
    fun `a disabled field takes no input and greys its cells`() {
        val field = field()
        field.isEnabled = false
        assertFalse(field.editText.isEnabled)
        cells(field).forEach { assertEquals(token(R.color.personalization_background_input_disabled), fill(it)) }
        field.danger = true
        assertFalse(field.messageView.isShown)
    }

    @Test
    fun `a screen reader hears one field with its hint and error, not the cells`() {
        val field = field()
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS, field.cellsRow.importantForAccessibility)
        val node = AccessibilityNodeInfoCompat.obtain()
        androidx.core.view.ViewCompat.onInitializeAccessibilityNodeInfo(field.editText, node)
        assertEquals("Confirmation code", node.hintText.toString())
        assertEquals(6, node.maxTextLength)
        assertFalse(node.isContentInvalid)

        field.danger = true
        val failed = AccessibilityNodeInfoCompat.obtain()
        androidx.core.view.ViewCompat.onInitializeAccessibilityNodeInfo(field.editText, failed)
        assertTrue(failed.isContentInvalid)
        assertEquals("Wrong code", failed.error.toString())
    }
}
