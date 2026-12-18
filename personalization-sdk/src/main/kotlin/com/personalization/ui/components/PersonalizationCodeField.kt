package com.personalization.ui.components

import android.annotation.SuppressLint
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.AttributeSet
import android.view.Gravity
import android.view.Menu
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupMenu
import androidx.appcompat.widget.AppCompatEditText
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.isVisible
import com.personalization.R
import com.personalization.ui.PersonalizationTheme

/**
 * Поле кода подтверждения из SMS: цифры по ячейкам.
 *
 * Источник: Figma, страница PersonalAccount — «Registration» (678:20330), «Submit code» (678:20467), «Code fill»
 * (679:23558) и «Code error» (678:20547). Своего символа в секции Components у поля нет: ячейки берут токены Input
 * Field LG (Input 205:10194) — фон Background/Input (у неактивного Background/Input Disabled), рамка 1 Line/Input,
 * у ячейки, куда пойдёт следующая цифра, — Line/Input Focus, при ошибке — Semantic/Danger; радиус Button LG (12,
 * как у Input Field LG), цифра 2XL 24/36 Text/Primary по центру; пустая ячейка показывает «_» в Text/Hint. Ячейка
 * 36 × 56; [length], кратная 3, — группы по 3 с зазором 4 внутри и 16 между ними, иначе одна группа. Узкому полю
 * ячейки уступают ширину. В 16 под ячейками — сообщение ошибки 18/28 Semantic/Danger по центру.
 *
 * Ввод — одно поле [editText] поверх ячеек и во всю высоту их ряда: касание любой ячейки ставит в него фокус.
 * Клавиатура цифровая, принимаются только цифры, лишнее отрезается. Вставка из буфера (долгое нажатие) и
 * автозаполнение кода из SMS раскладывают код по ячейкам: вставленный целый код заменяет набранное. Стирание назад
 * убирает последнюю цифру; курсор всегда в конце.
 *
 * - [onChange] — каждый ввод пользователя; [onComplete] — набраны все [length] цифр (один раз на набор).
 * - [danger] — ошибка: ячейки в Danger и под ними [errorText] («Wrong code»). Снимается сама при следующем вводе.
 * - [clear] — пустое поле без ошибки. [code] задаёт код программно: без [onChange] и [onComplete].
 *
 * Для экранного чтеца поле одно — поле ввода с подсказкой «Confirmation code» и ошибкой; ячейки ему не видны.
 */
class PersonalizationCodeField @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    /** Само поле ввода поверх ячеек: наружу — для фокуса, `imeOptions` и слушателей хоста. */
    val editText: AppCompatEditText = CodeEditText(context)

    /** Цифр в коде; не меньше 1. Новая длина отрезает лишние цифры набранного. */
    var length: Int = DEFAULT_LENGTH
        set(value) {
            val next = value.coerceAtLeast(1)
            if (field == next) return
            field = next
            buildCells()
            if (typed.length > next) setProgrammatically(typed.take(next)) else renderCells()
        }

    /** Набранные цифры. Заданный код — только цифры и не длиннее [length]; [onChange] и [onComplete] не зовутся. */
    var code: String
        get() = typed
        set(value) = setProgrammatically(value.filter(Char::isDigit).take(length))

    /** Набран ли код целиком. */
    val isComplete: Boolean
        get() = typed.length == length

    /** Каждый ввод пользователя: набранные цифры. */
    var onChange: ((String) -> Unit)? = null

    /** Набраны все [length] цифр — один раз на набор; стёр и набрал снова — снова. */
    var onComplete: ((String) -> Unit)? = null

    /** Для экранов кита: любая смена набранного, и ввода, и программная, — после [onChange] и [onComplete]. */
    internal var onCodeChanged: ((String) -> Unit)? = null

    /** Ошибка: ячейки в Danger, под ними [errorText]. Снимается при следующем вводе и [clear]. */
    var danger: Boolean = false
        set(value) {
            field = value
            applyDanger()
        }

    /** Сообщение ошибки под ячейками; `null` и пустая строка — «Wrong code». */
    var errorText: CharSequence? = DEFAULT_ERROR_TEXT
        set(value) {
            field = value?.takeIf { it.isNotEmpty() } ?: DEFAULT_ERROR_TEXT
            applyDanger()
        }

    private val cellsFrame = FrameLayout(context)
    internal val cellsRow = CellsRow(context)
    internal val messageView = PersonalizationTextView(context)

    private var typed = ""

    // Свой вызов setText: ни ввода пользователя, ни правки текста.
    private var programmatic = false
    private var replacing = false

    // Вставленный целиком код: он заменяет набранное, а не дописывается к нему.
    private var pasted: String? = null

    private val focusWatcher = ViewTreeObserver.OnGlobalFocusChangeListener { _, _ -> renderCells() }

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL

        cellsRow.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        // Код читается слева направо и в языках справа налево.
        cellsRow.layoutDirection = View.LAYOUT_DIRECTION_LTR
        cellsFrame.addView(cellsRow, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL))

        // Поле ввода поверх ячеек, во всю их ширину и высоту: нажатие ставит фокус, долгое — вставку.
        editText.background = null
        editText.setPadding(0, 0, 0, 0)
        editText.setTextColor(Color.TRANSPARENT)
        editText.setHintTextColor(Color.TRANSPARENT)
        editText.highlightColor = Color.TRANSPARENT
        editText.isCursorVisible = false
        editText.isSingleLine = true
        editText.inputType = InputType.TYPE_CLASS_NUMBER
        editText.gravity = Gravity.CENTER
        // Касание ставит фокус и без стиля поля в теме хоста (его даёт только тема AppCompat).
        editText.isFocusableInTouchMode = true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            editText.setAutofillHints(AUTOFILL_HINT_SMS_OTP)
            editText.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_YES
        }
        // Высота — ряда: FrameLayout по содержимому растягивает единственного MATCH_PARENT-ребёнка только до его
        // собственной высоты, и поле осталось бы в строку над верхом ячеек.
        cellsFrame.addView(editText, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, kitDp(CELL_HEIGHT_DP)))
        addView(cellsFrame, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        messageView.kitText(18, 28)
        messageView.kitTextColor(R.color.personalization_semantic_danger)
        messageView.gravity = Gravity.CENTER_HORIZONTAL
        messageView.isVisible = false
        // Появившуюся ошибку чтец произносит сам, как у Input Field.
        messageView.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        addView(messageView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = kitDimen(R.dimen.personalization_spacing_xl)
        })

        editText.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit

            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                if (replacing || programmatic || s == null || count < length) return
                val inserted = s.subSequence(start, start + count).filter(Char::isDigit)
                if (inserted.length >= length) pasted = inserted.substring(0, length)
            }

            override fun afterTextChanged(s: Editable?) {
                if (replacing || s == null) return
                val next = pasted ?: s.filter(Char::isDigit).take(length).toString()
                pasted = null
                if (next != s.toString()) {
                    replacing = true
                    s.replace(0, s.length, next)
                    replacing = false
                }
                onText(next)
            }
        })
        // Курсора нет, поэтому у пустого поля нет и системного «Вставить»: долгое нажатие показывает его само.
        editText.setOnLongClickListener { showPaste() }
        describeForReaders()
        buildCells()
        applyDanger()
    }

    /** «Вставить» долгим нажатием, когда в буфере есть текст. */
    private fun showPaste(): Boolean {
        if (!isEnabled) return false
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return false
        if (!clipboard.hasPrimaryClip()) return false
        editText.requestFocus()
        PopupMenu(context, editText, Gravity.CENTER_HORIZONTAL).apply {
            menu.add(Menu.NONE, android.R.id.paste, Menu.NONE, android.R.string.paste)
            setOnMenuItemClickListener { item -> editText.onTextContextMenuItem(item.itemId) }
            show()
        }
        return true
    }

    /** Пустое поле без ошибки; [onChange] не зовётся. */
    fun clear() {
        setProgrammatically("")
        danger = false
    }

    override fun setEnabled(enabled: Boolean) {
        super.setEnabled(enabled)
        editText.isEnabled = enabled
        renderCells()
        applyDanger()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        viewTreeObserver.addOnGlobalFocusChangeListener(focusWatcher)
    }

    override fun onDetachedFromWindow() {
        viewTreeObserver.removeOnGlobalFocusChangeListener(focusWatcher)
        super.onDetachedFromWindow()
    }

    private fun setProgrammatically(value: String) {
        programmatic = true
        editText.setText(value)
        programmatic = false
        // setText того же текста afterTextChanged не зовёт.
        if (typed != value) onText(value) else renderCells()
    }

    /** Текст поля стал [next]: ячейки, а у ввода пользователя — снятие ошибки и колбэки. */
    private fun onText(next: String) {
        if (editText.selectionStart != next.length || editText.selectionEnd != next.length) editText.setSelection(next.length)
        val changed = next != typed
        typed = next
        renderCells()
        if (!changed) return
        if (!programmatic) {
            if (danger) danger = false
            onChange?.invoke(next)
            if (next.length == length) onComplete?.invoke(next)
        }
        onCodeChanged?.invoke(next)
    }

    private fun buildCells() {
        cellsRow.removeAllViews()
        repeat(length) { cellsRow.addView(CellView(context)) }
        cellsRow.groupSize = if (length % GROUP == 0) GROUP else length
        renderCells()
    }

    private fun renderCells() {
        val focused = editText.hasFocus() && isEnabled
        // Следующая цифра пойдёт сюда; код набран — подсвечена последняя.
        val active = minOf(typed.length, length - 1)
        for (index in 0 until cellsRow.childCount) {
            val cell = cellsRow.getChildAt(index) as CellView
            cell.text = typed.getOrNull(index)?.toString().orEmpty()
            cell.render(enabled = isEnabled, focused = focused && index == active, danger = danger && isEnabled)
        }
    }

    private fun applyDanger() {
        val failed = danger && isEnabled
        messageView.text = errorText
        messageView.isVisible = failed
        renderCells()
    }

    /** Подсказка и ошибка поля для чтеца: ячеек он не видит, слышит одно поле. */
    private fun describeForReaders() {
        val hint = resources.getString(R.string.personalization_ui_code)
        ViewCompat.setAccessibilityDelegate(editText, object : AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.hintText = hint
                info.setMaxTextLength(length)
                if (danger && isEnabled) {
                    info.isContentInvalid = true
                    info.error = errorText
                }
            }
        })
    }

    /** Поле ввода, у которого курсор всегда в конце: цифры идут по ячейкам по порядку. */
    @SuppressLint("ViewConstructor")
    private class CodeEditText(context: Context) : AppCompatEditText(context) {
        override fun onSelectionChanged(selStart: Int, selEnd: Int) {
            super.onSelectionChanged(selStart, selEnd)
            val end = text?.length ?: 0
            if (selStart != end || selEnd != end) setSelection(end)
        }
    }

    /** Ячейка одной цифры; пустая показывает «_» в Text/Hint, как в макете. */
    @SuppressLint("ViewConstructor")
    internal class CellView(context: Context) : AppCompatTextView(context) {
        private var key: Int? = null

        init {
            gravity = Gravity.CENTER
            kitText(24, 36)
            hint = PLACEHOLDER
            setHintTextColor(kitColor(R.color.personalization_text_hint))
            isFocusable = false
            isClickable = false
        }

        fun render(enabled: Boolean, focused: Boolean, danger: Boolean) {
            kitTextColor(if (enabled) R.color.personalization_text_primary else R.color.personalization_text_hint)
            setHintTextColor(kitColor(R.color.personalization_text_hint))
            val next = (if (enabled) 1 else 0) or (if (focused) 2 else 0) or (if (danger) 4 else 0)
            if (next == key) return
            key = next
            val border = when {
                danger -> R.color.personalization_semantic_danger
                focused -> R.color.personalization_line_input_focus
                else -> R.color.personalization_line_input
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = PersonalizationTheme.radius(context, R.dimen.personalization_radius_button_lg)
                setColor(kitColor(if (enabled) R.color.personalization_background_input else R.color.personalization_background_input_disabled))
                setStroke(kitDp(1), kitColor(border))
            }
        }
    }

    /**
     * Ряд ячеек: группы по [groupSize] с зазором 4 внутри и 16 между группами. Ячейка 36 × 56; когда ряд шире
     * места, ячейки уступают ширину поровну, зазоры остаются.
     */
    @SuppressLint("ViewConstructor")
    internal class CellsRow(context: Context) : ViewGroup(context) {
        var groupSize: Int = GROUP
            set(value) {
                field = value.coerceAtLeast(1)
                requestLayout()
            }

        private val cellWidth = kitDp(CELL_WIDTH_DP)
        private val cellHeight = kitDp(CELL_HEIGHT_DP)
        private val gap = kitDimen(R.dimen.personalization_spacing_sm)
        private val groupGap = kitDimen(R.dimen.personalization_spacing_xl)

        private fun gapsWidth(): Int {
            val count = childCount
            if (count < 2) return 0
            val groups = (count + groupSize - 1) / groupSize
            return (count - groups) * gap + (groups - 1) * groupGap
        }

        /** Ширина ячейки при этой ширине ряда. */
        internal fun cellWidthFor(available: Int): Int {
            val count = childCount
            if (count == 0) return 0
            val natural = cellWidth * count + gapsWidth()
            return if (available in 1 until natural) ((available - gapsWidth()) / count).coerceAtLeast(1) else cellWidth
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val mode = MeasureSpec.getMode(widthMeasureSpec)
            val available = if (mode == MeasureSpec.UNSPECIFIED) 0 else MeasureSpec.getSize(widthMeasureSpec)
            val width = cellWidthFor(available)
            for (index in 0 until childCount) {
                getChildAt(index).measure(
                    MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(cellHeight, MeasureSpec.EXACTLY)
                )
            }
            val total = if (childCount == 0) 0 else width * childCount + gapsWidth()
            setMeasuredDimension(resolveSize(total, widthMeasureSpec), cellHeight)
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            var x = 0
            for (index in 0 until childCount) {
                val child = getChildAt(index)
                if (index > 0) x += if (index % groupSize == 0) groupGap else gap
                child.layout(x, 0, x + child.measuredWidth, child.measuredHeight)
                x += child.measuredWidth
            }
        }
    }

    companion object {
        const val DEFAULT_LENGTH = 6
        const val DEFAULT_ERROR_TEXT = "Wrong code"

        /** Что видно в пустой ячейке. */
        internal const val PLACEHOLDER = "_"

        /** Ячеек в группе: код из 6 цифр — две группы по 3. */
        private const val GROUP = 3
        private const val CELL_WIDTH_DP = 36
        private const val CELL_HEIGHT_DP = 56

        /** `HintConstants.AUTOFILL_HINT_SMS_OTP` из androidx.autofill: код из SMS. */
        private const val AUTOFILL_HINT_SMS_OTP = "smsOTPCode"
    }
}
