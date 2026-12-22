package com.personalization.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.text.method.PasswordTransformationMethod
import android.text.method.SingleLineTransformationMethod
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewTreeObserver
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Spinner
import androidx.appcompat.widget.AppCompatEditText
import androidx.appcompat.widget.AppCompatImageView
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.isVisible
import androidx.core.widget.TextViewCompat
import com.personalization.ui.PersonalizationTheme
import com.personalization.R

/**
 * Поле ввода дизайн-системы.
 *
 * Источник: Figma Mobile SDK UI Kit, секция Input (167:3746), фрейм Input Field (205:10194),
 * подпись и сообщение — Label (665:14922) и Message (665:14927).
 * Матрица: 3 размера x 5 состояний x 5 типов.
 *
 * Состояния из макета не задаются снаружи, а выводятся из самого поля:
 * Default — пусто, Filled — есть текст, Focus — поле в фокусе, Disabled — [setEnabled].
 * Ошибку [danger] задаёт хост: рамка, подпись и сообщение становятся Semantic/Danger.
 */
class PersonalizationInputField @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    enum class Size(
        val radiusRes: Int,
        val paddingVerticalRes: Int,
        /** Горизонтальный отступ типа Input. У Search он равен вертикальному. */
        val paddingInputRes: Int,
        /** Отступ слева у типа Select. Справа там тоже вертикальный. */
        val paddingSelectStartRes: Int,
        val fontSizeRes: Int,
        val lineHeightRes: Int,
        val letterSpacingPx: Float,
        val iconSizeDp: Int
    ) {
        // LG берёт кегль со ступени lg, а интерлиньяж со ступени xl: в макете 18/32,
        // тогда как ступень lg — это 18/28. SM так же смешан: 14/24 против 14/20.
        LG(
            R.dimen.personalization_radius_button_lg,
            R.dimen.personalization_spacing_lg,
            R.dimen.personalization_spacing_xl,
            R.dimen.personalization_spacing_xl,
            R.dimen.personalization_font_size_lg,
            R.dimen.personalization_line_height_xl,
            0f,
            32
        ),
        MD(
            R.dimen.personalization_radius_button_md,
            R.dimen.personalization_spacing_md,
            R.dimen.personalization_spacing_lg,
            R.dimen.personalization_spacing_lg,
            R.dimen.personalization_font_size_base,
            R.dimen.personalization_line_height_base,
            0f,
            24
        ),
        SM(
            R.dimen.personalization_radius_button_sm,
            R.dimen.personalization_spacing_sm,
            R.dimen.personalization_spacing_lg,
            R.dimen.personalization_spacing_md,
            R.dimen.personalization_font_size_sm,
            R.dimen.personalization_line_height_base,
            0.05f,
            24
        )
    }

    /**
     * NUMBER — число с кнопками минус и плюс, см. [value]. PASSWORD — текст скрыт, глаз справа
     * его показывает; своего вида у показанного пароля в макете нет, глаз красится в Text/Brand.
     */
    enum class Type { SEARCH, INPUT, SELECT, NUMBER, PASSWORD }

    private val labelView = PersonalizationFieldLabel(context)
    private val messageView = PersonalizationFieldMessage(context)

    /** Само поле с рамкой; подпись над ним и сообщение под ним — снаружи рамки. */
    internal val box = LinearLayout(context)

    private val startIcon = AppCompatImageView(context)
    private val endIcon = AppCompatImageView(context)

    private var statusIconView: AppCompatImageView? = null

    /**
     * Значок состояния справа в рамке, после иконки типа, — для экранов кита (например, «подтверждён» у телефона в
     * правке профиля). Размер — как у иконок поля, отступ 8; картинку, цвет и видимость ставит экран. В рамку он
     * кладётся при первом обращении: у остальных полей его нет вовсе.
     */
    internal val statusIcon: AppCompatImageView
        get() = statusIconView ?: AppCompatImageView(context).also { icon ->
            statusIconView = icon
            box.addView(icon, statusIconParams())
        }

    private fun statusIconParams() = dpToPx(size.iconSizeDp).let { side ->
        LayoutParams(side, side).apply { marginStart = resources.getDimensionPixelSize(R.dimen.personalization_spacing_md) }
    }

    /** Само поле ввода: наружу отдано, чтобы можно было задать inputType и слушателей. */
    val editText: AppCompatEditText = LineEditText(context)

    // Слот OnFocusChangeListener у editText один, а поле публичное — заняв его,
    // мы бы молча ломали подсветку фокуса любому, кто поставит свой слушатель.
    private val focusWatcher = ViewTreeObserver.OnGlobalFocusChangeListener { _, _ ->
        // Недобранное число или число вне границ — обратно к последнему годному.
        if (type == Type.NUMBER && !editText.hasFocus()) showValue()
        applyStateStyle()
    }

    // Ключ последнего применённого фона: пересобирать его на каждый символ незачем,
    // он меняется только со сменой фокуса, доступности или размера.
    private var appliedBackgroundKey: Int? = null

    var text: CharSequence?
        get() = editText.text
        set(value) {
            editText.setText(value)
        }

    var placeholder: CharSequence? = null
        set(value) {
            field = value
            editText.hint = value
        }

    var size: Size = Size.LG
        set(value) {
            field = value
            applyAll()
        }

    var type: Type = Type.SEARCH
        set(value) {
            field = value
            applyAll()
        }

    /**
     * Несколько строк — только у типа Input: поле не ниже двух с половиной строк, текст сверху,
     * растёт до шести строк и дальше прокручивается внутри; Enter переносит строку.
     */
    var multiline: Boolean = false
        set(value) {
            field = value
            applyAll()
        }

    /** Нажатие на крестик у типа Search. Не задан — поле просто очищается. */
    var onClear: (() -> Unit)? = null

    /** Нажатие на поле у типа Select: список открывает потребитель. */
    var onSelectClick: (() -> Unit)? = null

    /** Подпись над полем. Пусто — без неё. */
    var label: CharSequence? = null
        set(value) {
            field = value
            labelView.text = value
            labelView.isVisible = !value.isNullOrEmpty()
        }

    /** Сообщение под полем: подсказка или текст ошибки. Пусто — без него. */
    var message: CharSequence? = null
        set(value) {
            field = value
            messageView.text = value
            messageView.isVisible = !value.isNullOrEmpty()
        }

    /** Ошибка в поле. У неактивного поля не показывается. */
    var danger: Boolean = false
        set(value) {
            field = value
            applyStateStyle()
        }

    /**
     * Число у типа Number, всегда в пределах [minValue] и [maxValue]. Набранное за пределами
     * поправляется, когда поле теряет фокус.
     */
    var value: Int = 0
        set(value) {
            field = limited(value)
            if (type == Type.NUMBER) showValue()
        }

    /** Наименьшее число; null — без границы. */
    var minValue: Int? = null
        set(value) {
            field = value
            applyLimits()
        }

    /** Наибольшее число; null — без границы. */
    var maxValue: Int? = null
        set(value) {
            field = value
            applyLimits()
        }

    /** На сколько меняют число минус и плюс. */
    var step: Int = 1

    /** Зовётся, когда число изменил пользователь — кнопками или набором. */
    var onValueChange: ((Int) -> Unit)? = null

    /** Показан ли пароль у типа Password. */
    var isPasswordRevealed: Boolean = false
        set(value) {
            field = value
            applyPassword()
            applyStateStyle()
        }

    /** Число на экране меняем мы сами, а не пользователь. */
    private var settingText = false

    /** Тип, под который настроены клавиатура и вид текста; у остальных их задаёт хост. */
    private var keyboardType: Type? = null

    /** Настроено ли поле на несколько строк. */
    private var linesApplied = false

    init {
        orientation = VERTICAL

        box.orientation = HORIZONTAL
        box.gravity = Gravity.CENTER_VERTICAL
        labelView.isVisible = false
        messageView.isVisible = false
        addView(labelView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        // Вес — чтобы поле, которому хост задал высоту, занимало её целиком.
        addView(box, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, 1f))
        addView(messageView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        editText.background = null
        editText.setPadding(0, 0, 0, 0)
        editText.includeFontPadding = false
        editText.isSingleLine = true

        box.addView(startIcon)
        box.addView(editText, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        box.addView(endIcon)

        editText.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                readTypedValue()
                applyStateStyle()
            }
        })
        startIcon.setOnClickListener { if (type == Type.NUMBER) stepBy(-step) }
        endIcon.setOnClickListener {
            when (type) {
                Type.SEARCH -> {
                    editText.setText("")
                    onClear?.invoke()
                }
                Type.SELECT -> onSelectClick?.invoke()
                Type.NUMBER -> stepBy(step)
                Type.PASSWORD -> isPasswordRevealed = !isPasswordRevealed
                Type.INPUT -> Unit
            }
        }
        setOnClickListener { if (type == Type.SELECT) onSelectClick?.invoke() }
        startIcon.kitRole(Button::class.java)
        endIcon.kitRole(Button::class.java)
        PersonalizationTouchTarget.install(startIcon)
        PersonalizationTouchTarget.install(endIcon)
        describeForReaders()

        applyAll()
    }

    /** У Select нажимается поле целиком: иначе касание текста забирает сам EditText. */
    override fun onInterceptTouchEvent(event: MotionEvent): Boolean =
        type == Type.SELECT || super.onInterceptTouchEvent(event)

    override fun getAccessibilityClassName(): CharSequence =
        if (type == Type.SELECT) Spinner::class.java.name else super.getAccessibilityClassName()

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        if (type != Type.SELECT) return
        val value = editText.text.takeUnless { it.isNullOrEmpty() } ?: placeholder
        info.contentDescription = listOfNotNull(label, value, message).filter { it.isNotEmpty() }.joinToString(", ")
    }

    /** Подпись и ошибка поля для чтеца: сами по себе это соседние тексты, с полем не связанные. */
    private fun describeForReaders() {
        ViewCompat.setAccessibilityDelegate(editText, object : AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                if (labelView.isVisible) info.setLabeledBy(labelView)
                if (danger && isEnabled) {
                    info.isContentInvalid = true
                    if (messageView.isVisible) info.error = messageView.text
                }
            }
        })
        ViewCompat.setAccessibilityLiveRegion(messageView, ViewCompat.ACCESSIBILITY_LIVE_REGION_POLITE)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        viewTreeObserver.addOnGlobalFocusChangeListener(focusWatcher)
    }

    override fun onDetachedFromWindow() {
        viewTreeObserver.removeOnGlobalFocusChangeListener(focusWatcher)
        super.onDetachedFromWindow()
    }

    override fun setEnabled(enabled: Boolean) {
        super.setEnabled(enabled)
        editText.isEnabled = enabled
        applyStateStyle()
    }

    private fun limited(value: Int): Int {
        val atLeast = minValue?.let { maxOf(it, value) } ?: value
        return maxValue?.let { minOf(it, atLeast) } ?: atLeast
    }

    private fun applyLimits() {
        value = limited(value)
        if (type == Type.NUMBER) applyNumberKeyboard()
        applyStateStyle()
    }

    /** [value] плюс [delta] в пределах границ; у края Int не переполняется. */
    private fun stepped(delta: Int): Int =
        limited((value.toLong() + delta).coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt())

    private fun stepBy(delta: Int) {
        val next = stepped(delta)
        if (next == value) return
        value = next
        onValueChange?.invoke(next)
    }

    /** Число из набранного текста. Пустое и вне границ не считается: его поправит потеря фокуса. */
    private fun readTypedValue() {
        if (settingText || type != Type.NUMBER) return
        val typed = editText.text?.toString()?.toIntOrNull() ?: return
        if (typed == value || typed != limited(typed)) return
        settingText = true
        value = typed
        settingText = false
        onValueChange?.invoke(typed)
    }

    private fun showValue() {
        // Пользователь набирает число сам — не мешать курсору.
        if (!settingText && editText.text?.toString() != value.toString()) {
            settingText = true
            editText.setText(value.toString())
            editText.setSelection(editText.text?.length ?: 0)
            settingText = false
        }
        applyStateStyle()
    }

    private fun applyAll() {
        val textSize = when (size) {
            Size.LG -> PersonalizationFieldLabel.Size.LG
            Size.MD -> PersonalizationFieldLabel.Size.MD
            Size.SM -> PersonalizationFieldLabel.Size.SM
        }
        labelView.size = textSize
        messageView.size = textSize
        applyTypography()
        applyContent()
        applyStateStyle()
    }

    private fun applyTypography() {
        editText.setTextSize(
            TypedValue.COMPLEX_UNIT_PX,
            resources.getDimension(size.fontSizeRes)
        )
        TextViewCompat.setLineHeight(editText, resources.getDimensionPixelSize(size.lineHeightRes))
        // В макете трекинг задан в px, у Android он в em.
        editText.setLetterSpacingCompat(
            if (size.letterSpacingPx == 0f) {
                0f
            } else {
                size.letterSpacingPx / pxToSp(resources.getDimension(size.fontSizeRes))
            }
        )
    }

    private fun applyContent() {
        val iconSize = dpToPx(size.iconSizeDp)
        val gap = resources.getDimensionPixelSize(R.dimen.personalization_spacing_md)

        startIcon.isVisible = type == Type.SEARCH || type == Type.NUMBER
        when (type) {
            Type.SEARCH -> startIcon.setImageResource(R.drawable.personalization_ic_magnifier)
            Type.NUMBER -> startIcon.setImageResource(R.drawable.personalization_ic_minus_large)
            else -> Unit
        }
        startIcon.layoutParams = LayoutParams(iconSize, iconSize).apply { marginEnd = gap }

        endIcon.layoutParams = LayoutParams(iconSize, iconSize).apply { marginStart = gap }
        statusIconView?.layoutParams = statusIconParams()
        when (type) {
            Type.SELECT -> endIcon.setImageResource(R.drawable.personalization_ic_angle_down)
            Type.SEARCH -> endIcon.setImageResource(R.drawable.personalization_ic_cross)
            Type.NUMBER -> endIcon.setImageResource(R.drawable.personalization_ic_plus_large)
            Type.PASSWORD -> endIcon.setImageResource(R.drawable.personalization_ic_eye_slash)
            Type.INPUT -> Unit
        }

        // Select — не поле ввода: текст не редактируется, нажатие ловит контейнер.
        val editable = type != Type.SELECT
        editText.isFocusable = editable
        editText.isFocusableInTouchMode = editable
        editText.isCursorVisible = editable
        editText.importantForAccessibility = if (editable) IMPORTANT_FOR_ACCESSIBILITY_AUTO else IMPORTANT_FOR_ACCESSIBILITY_NO
        isClickable = !editable
        startIcon.isClickable = type == Type.NUMBER
        applyKeyboard()
        applyLines()

        val vertical = resources.getDimensionPixelSize(size.paddingVerticalRes)
        val start = when (type) {
            Type.SEARCH, Type.NUMBER -> vertical
            Type.INPUT, Type.PASSWORD -> resources.getDimensionPixelSize(size.paddingInputRes)
            Type.SELECT -> resources.getDimensionPixelSize(size.paddingSelectStartRes)
        }
        val end = when (type) {
            Type.INPUT -> resources.getDimensionPixelSize(size.paddingInputRes)
            Type.SEARCH, Type.SELECT, Type.NUMBER, Type.PASSWORD -> vertical
        }
        box.setPaddingRelative(start, vertical, end, vertical)
        // Без иконки поле было бы высотой со шрифт: в макете оно одинаковое у всех типов.
        val lineHeight = resources.getDimensionPixelSize(size.lineHeightRes)
        val lines = if (isMultiline) (lineHeight * MULTILINE_MIN).toInt() else lineHeight
        box.minimumHeight = lines + vertical * 2
        // Нажатие ниже последней строки — тоже в поле. Предел — высотой, а не числом строк: у
        // прокручиваемого текста Android считает их иначе.
        editText.minHeight = if (isMultiline) lines else 0
        if (isMultiline) editText.maxHeight = lineHeight * MULTILINE_MAX
    }

    private val isMultiline: Boolean
        get() = multiline && type == Type.INPUT

    /** Одна строка или несколько; клавиатура хоста (почта, имя) при этом остаётся. */
    private fun applyLines() {
        if (linesApplied == isMultiline) return
        linesApplied = isMultiline
        val flag = InputType.TYPE_TEXT_FLAG_MULTI_LINE
        if (isMultiline) {
            val text = editText.inputType and InputType.TYPE_MASK_CLASS == InputType.TYPE_CLASS_TEXT
            editText.isSingleLine = false
            editText.setRawInputType((if (text) editText.inputType else InputType.TYPE_CLASS_TEXT) or flag)
            editText.gravity = Gravity.TOP or Gravity.START
            editText.isVerticalScrollBarEnabled = true
            box.gravity = Gravity.TOP
        } else {
            // Снимает и перенос строки, и прежний предел строк.
            editText.isSingleLine = true
            editText.setRawInputType(editText.inputType and flag.inv())
            editText.gravity = if (type == Type.NUMBER) Gravity.CENTER else Gravity.CENTER_VERTICAL or Gravity.START
            editText.isVerticalScrollBarEnabled = false
            box.gravity = Gravity.CENTER_VERTICAL
            applyPassword()
        }
    }

    /**
     * `setRawInputType`, а не `inputType`: второй для пароля подменяет шрифт моноширинным
     * и сбрасывает однострочность.
     */
    private fun applyKeyboard() {
        val special = type.takeIf { it == Type.NUMBER || it == Type.PASSWORD }
        if (special == keyboardType) return
        keyboardType = special
        when (special) {
            Type.NUMBER -> applyNumberKeyboard()
            Type.PASSWORD -> editText.setRawInputType(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
            else -> editText.setRawInputType(InputType.TYPE_CLASS_TEXT)
        }
        applyPassword()
        editText.gravity = if (special == Type.NUMBER) Gravity.CENTER else Gravity.CENTER_VERTICAL or Gravity.START
        if (special == Type.NUMBER) value = limited(value)
    }

    /** Знак минуса на клавиатуре — только когда отрицательное число возможно. */
    private fun applyNumberKeyboard() {
        val signed = if ((minValue ?: Int.MIN_VALUE) < 0) InputType.TYPE_NUMBER_FLAG_SIGNED else 0
        editText.setRawInputType(InputType.TYPE_CLASS_NUMBER or signed)
    }

    private fun applyPassword() {
        val hidden = type == Type.PASSWORD && !isPasswordRevealed
        val method = if (hidden) PasswordTransformationMethod.getInstance() else SingleLineTransformationMethod.getInstance()
        if (editText.transformationMethod === method) return
        val start = editText.selectionStart
        val end = editText.selectionEnd
        editText.transformationMethod = method
        if (start >= 0 && end >= 0) editText.setSelection(start, end)
    }

    private fun applyStateStyle() {
        val filled = !editText.text.isNullOrEmpty()
        // Крестик — это очистка, поэтому он появляется только когда есть что чистить.
        endIcon.isVisible = when (type) {
            Type.SELECT, Type.NUMBER, Type.PASSWORD -> true
            Type.SEARCH -> filled && isEnabled
            Type.INPUT -> false
        }

        editText.setTextColor(
            PersonalizationTheme.color(
                context,
                if (filled && isEnabled) R.color.personalization_text_primary
                else R.color.personalization_text_hint
            )
        )
        editText.setHintTextColor(
            PersonalizationTheme.color(context, R.color.personalization_text_hint)
        )
        applyIcons()

        val failed = danger && isEnabled
        val fieldState = when {
            !isEnabled -> PersonalizationFieldLabel.State.DISABLED
            failed -> PersonalizationFieldLabel.State.DANGER
            else -> PersonalizationFieldLabel.State.DEFAULT
        }
        if (labelView.state != fieldState) labelView.state = fieldState
        if (messageView.state != fieldState) messageView.state = fieldState

        val focused = editText.hasFocus() && isEnabled
        val key = (if (focused) 1 else 0) or (if (isEnabled) 2 else 0) or (if (failed) 4 else 0) or (size.ordinal shl 3)
        if (key == appliedBackgroundKey) return
        appliedBackgroundKey = key

        val borderColor = when {
            failed -> R.color.personalization_semantic_danger
            focused -> R.color.personalization_line_input_focus
            else -> R.color.personalization_line_input
        }
        val fillColor = if (isEnabled) {
            R.color.personalization_background_input
        } else {
            R.color.personalization_background_input_disabled
        }
        box.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = PersonalizationTheme.radius(context, size.radiusRes)
            setColor(PersonalizationTheme.color(context, fillColor))
            setStroke(dpToPx(1), PersonalizationTheme.color(context, borderColor))
        }
    }

    /**
     * Лупа всегда Text/Secondary, крестик, стрелка и глаз — Text/Hint (показанный пароль —
     * Text/Brand). Минус и плюс — Text/Secondary, на границе и у неактивного поля Text/Hint.
     */
    private fun applyIcons() {
        val canDecrease = isEnabled && stepped(-step) < value
        val canIncrease = isEnabled && stepped(step) > value
        startIcon.kitTint(
            if (type == Type.NUMBER && !canDecrease) R.color.personalization_text_hint
            else R.color.personalization_text_secondary
        )
        endIcon.kitTint(
            when {
                type == Type.NUMBER && canIncrease -> R.color.personalization_text_secondary
                type == Type.PASSWORD && isPasswordRevealed && isEnabled -> R.color.personalization_text_brand
                else -> R.color.personalization_text_hint
            }
        )
        startIcon.isEnabled = type != Type.NUMBER || canDecrease
        endIcon.isEnabled = if (type == Type.NUMBER) canIncrease else isEnabled

        startIcon.contentDescription =
            if (type == Type.NUMBER) resources.getString(R.string.personalization_ui_decrease) else null
        endIcon.contentDescription = when (type) {
            Type.SEARCH -> resources.getString(R.string.personalization_ui_clear)
            Type.NUMBER -> resources.getString(R.string.personalization_ui_increase)
            Type.PASSWORD -> resources.getString(
                if (isPasswordRevealed) R.string.personalization_ui_hide_password
                else R.string.personalization_ui_show_password
            )
            Type.SELECT, Type.INPUT -> null
        }
        // У Select нажимается всё поле, стрелка отдельно чтецу не нужна.
        startIcon.importantForAccessibility =
            if (type == Type.NUMBER) IMPORTANT_FOR_ACCESSIBILITY_YES else IMPORTANT_FOR_ACCESSIBILITY_NO
        endIcon.importantForAccessibility =
            if (type == Type.SELECT) IMPORTANT_FOR_ACCESSIBILITY_NO else IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    /** Строка поля — ровно интерлиньяж, как у остального текста кита. */
    private class LineEditText(context: Context) : AppCompatEditText(context) {
        override fun getCompoundPaddingTop(): Int = super.getCompoundPaddingTop() + kitLeadingTop

        override fun getCompoundPaddingBottom(): Int = super.getCompoundPaddingBottom() + kitLeadingBottom

        /** Текст, который не поместился, прокручивается в поле, а не вместе со страницей. */
        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            val isMultiline = inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0
            if (event.actionMasked == MotionEvent.ACTION_DOWN && isMultiline &&
                (canScrollVertically(1) || canScrollVertically(-1))
            ) {
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            return super.onTouchEvent(event)
        }
    }

    private fun dpToPx(dp: Int): Int =
        (dp * resources.displayMetrics.density).toInt()

    private fun pxToSp(px: Float): Float =
        px / resources.displayMetrics.scaledDensity

    private companion object {
        const val MULTILINE_MIN = 2.5f
        const val MULTILINE_MAX = 6
    }
}
