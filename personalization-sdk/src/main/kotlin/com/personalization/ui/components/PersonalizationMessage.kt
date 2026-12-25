package com.personalization.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.Button
import android.widget.LinearLayout
import androidx.core.graphics.PathParser
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import com.personalization.R
import com.personalization.ui.PersonalizationTheme

/**
 * Входящее сообщение.
 *
 * Источник: Figma Mobile SDK UI Kit, фрейм Card/Messages/Message (688:8276). Пузырь Background/Card
 * с радиусом Card и прямым углом у хвоста, тень Elevation 1, поля 12; заголовок 12/16 Emphasized,
 * текст 12/16 Text/Secondary, время 12/16 Text/Hint отдельной строкой справа. Хвост 9x9 у нижнего
 * края: 8 из них снаружи пузыря — это место компонент оставляет сам.
 *
 * Пузырь шириной с текст, но не шире 85% отданной ширины.
 */
class PersonalizationMessage @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : ViewGroup(context, attrs, defStyleAttr) {

    private val titleView = PersonalizationTextView(context)
    private val textView = PersonalizationTextView(context)
    private val timeView = PersonalizationTextView(context)
    internal val bubble = Bubble(context)
    private val shadow = Path()

    /** Заголовок. `null` — без него. */
    var title: CharSequence? = null
        set(value) {
            field = value
            titleView.text = value
            titleView.isVisible = !value.isNullOrEmpty()
        }

    var text: CharSequence?
        get() = textView.text
        set(value) {
            textView.text = value
        }

    /** Время готовой строкой. `null` — без него. */
    var time: CharSequence? = null
        set(value) {
            field = value
            timeView.text = value
            timeView.isVisible = !value.isNullOrEmpty()
        }

    /** Нажатие на сообщение: всё облачко — кнопка, и для чтеца экрана. `null` — сообщение не нажимается. */
    var onClick: (() -> Unit)? = null
        set(value) {
            field = value
            if (value == null) setOnClickListener(null) else setOnClickListener { onClick?.invoke() }
            isClickable = value != null
        }

    init {
        titleView.kitText(12, 16, emphasized = true)
        titleView.kitTextColor(R.color.personalization_text_primary)
        titleView.isVisible = false
        textView.kitText(12, 16)
        textView.kitTextColor(R.color.personalization_text_secondary)
        timeView.kitText(12, 16)
        timeView.kitTextColor(R.color.personalization_text_hint)
        timeView.isVisible = false
        bubble.addView(titleView, wrap())
        bubble.addView(textView, wrap())
        bubble.addView(timeView, wrap().apply { gravity = Gravity.END })
        addView(bubble)
        // Тень у самого компонента, а не у пузыря: у ребёнка её обрезал бы край компонента, и она
        // ложилась бы поверх хвоста.
        elevation = resources.getDimension(R.dimen.personalization_elevation_e1)
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                if (!shadow.isEmpty) @Suppress("DEPRECATION") outline.setConvexPath(shadow)
            }
        }
        ViewCompat.setScreenReaderFocusable(this, true)
    }

    override fun getAccessibilityClassName(): CharSequence =
        if (isClickable) Button::class.java.name else super.getAccessibilityClassName()

    private fun wrap() = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val tail = kitDp(TAIL_OUT_DP)
        val horizontal = paddingLeft + paddingRight + tail
        val unlimited = MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED
        val available = MeasureSpec.getSize(widthMeasureSpec)
        bubble.measure(
            if (unlimited) {
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
            } else {
                val limit = minOf((available * MAX_SHARE).toInt(), available - horizontal).coerceAtLeast(0)
                MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST)
            },
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        )
        setMeasuredDimension(
            resolveSize(bubble.measuredWidth + horizontal, widthMeasureSpec),
            resolveSize(bubble.measuredHeight + paddingTop + paddingBottom, heightMeasureSpec)
        )
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val tail = kitDp(TAIL_OUT_DP)
        val left = if (layoutDirection == View.LAYOUT_DIRECTION_RTL) {
            r - l - paddingRight - tail - bubble.measuredWidth
        } else {
            paddingLeft + tail
        }
        bubble.layout(left, paddingTop, left + bubble.measuredWidth, paddingTop + bubble.measuredHeight)
        bubble.shape.offset(left.toFloat(), paddingTop.toFloat(), shadow)
        invalidateOutline()
    }

    /** Хвост рисует сам компонент, под пузырём: за границы пузыря тот рисовать не может. */
    override fun dispatchDraw(canvas: Canvas) {
        val scale = resources.displayMetrics.density
        val save = canvas.save()
        if (layoutDirection == View.LAYOUT_DIRECTION_RTL) {
            canvas.translate(bubble.right + kitDp(TAIL_OUT_DP).toFloat(), bubble.bottom - TAIL_DP * scale)
            canvas.scale(-scale, scale)
        } else {
            canvas.translate(bubble.left - kitDp(TAIL_OUT_DP).toFloat(), bubble.bottom - TAIL_DP * scale)
            canvas.scale(scale, scale)
        }
        canvas.drawPath(TAIL, tailPaint)
        canvas.restoreToCount(save)
        super.dispatchDraw(canvas)
    }

    private val tailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = kitColor(R.color.personalization_background_card) }

    @SuppressLint("ViewConstructor")
    internal class Bubble(context: Context) : LinearLayout(context) {
        val shape = Path()
        private val rect = RectF()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = kitColor(R.color.personalization_background_card) }

        init {
            orientation = VERTICAL
            val padding = kitDimen(R.dimen.personalization_spacing_lg)
            setPadding(padding, padding, padding, padding)
            setWillNotDraw(false)
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            super.onLayout(changed, l, t, r, b)
            shape.reset()
            rect.set(0f, 0f, (r - l).toFloat(), (b - t).toFloat())
            shape.addRoundRect(rect, corners(), Path.Direction.CW)
        }

        /** Угол у хвоста прямой. */
        internal fun corners(): FloatArray {
            val radius = PersonalizationTheme.radius(context, R.dimen.personalization_radius_card)
                .coerceAtMost(minOf(width, height) / 2f)
            return if (layoutDirection == View.LAYOUT_DIRECTION_RTL) {
                floatArrayOf(radius, radius, radius, radius, 0f, 0f, radius, radius)
            } else {
                floatArrayOf(radius, radius, radius, radius, radius, radius, 0f, 0f)
            }
        }

        override fun onDraw(canvas: Canvas) {
            canvas.drawPath(shape, paint)
        }
    }

    private companion object {
        const val MAX_SHARE = 0.85f
        const val TAIL_DP = 9
        const val TAIL_OUT_DP = 8

        /** Контур хвоста в координатах 9x9. */
        val TAIL: Path = PathParser.createPathFromPathData("M9 0 L9 9 L0 9 A8 8 0 0 0 8 1 L8 0 Z")
    }
}
