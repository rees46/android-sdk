package com.personalization.ui.components

import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.CheckBox
import androidx.core.graphics.PathParser
import com.personalization.R

/**
 * Сердце «в избранном»: 24x24 на карточке товара и 32x32 на странице товара.
 *
 * Источник: Figma Mobile SDK UI Kit, секция Badge, фрейм Badge/Favorites (669:18405).
 * Пустое — заливка Background/Generic с рамкой 2 Line/Generic внутрь контура, отмеченное —
 * Semantic/Danger. Метка закреплённой сторис (звезда) — [PersonalizationFavoritesBadge].
 *
 * Нажимается только с [onChange]: без него это метка.
 */
class PersonalizationHeartBadge @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    enum class Size(internal val sideDp: Int) { MD(24), LG(32) }

    var size: Size = Size.MD
        set(value) {
            field = value
            requestLayout()
            invalidate()
        }

    var isChecked: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    /** Нажатие: новое состояние, уже показанное. `null` — сердце не нажимается. */
    var onChange: ((Boolean) -> Unit)? = null
        set(value) {
            field = value
            isClickable = value != null
            isFocusable = value != null
        }

    private val glyph = PathParser.createPathFromPathData(HEART)
    private val path = Path()
    private val matrix = Matrix()
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    init {
        contentDescription = resources.getString(R.string.personalization_ui_favorite)
        PersonalizationTouchTarget.install(this)
    }

    override fun performClick(): Boolean {
        val onChange = onChange
        if (onChange == null || !isEnabled) return super.performClick()
        isChecked = !isChecked
        onChange(isChecked)
        super.performClick()
        return true
    }

    override fun getAccessibilityClassName(): CharSequence =
        if (onChange != null) CheckBox::class.java.name else super.getAccessibilityClassName()

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.isCheckable = true
        info.isChecked = isChecked
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val side = kitDp(size.sideDp)
        setMeasuredDimension(resolveSize(side, widthMeasureSpec), resolveSize(side, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        val side = minOf(width, height).toFloat()
        if (side <= 0f) return
        val scale = side / GLYPH_DP
        matrix.setScale(scale, scale)
        matrix.postTranslate((width - side) / 2f, (height - side) / 2f)
        glyph.transform(matrix, path)

        fillPaint.color = kitColor(
            if (isChecked) R.color.personalization_semantic_danger else R.color.personalization_background_generic
        )
        canvas.drawPath(path, fillPaint)
        if (isChecked) return

        // Рамка внутрь контура: штрих вдвое толще, наружная половина отрезана контуром.
        // Толщина в обоих размерах одна.
        borderPaint.strokeWidth = BORDER_DP * 2 * resources.displayMetrics.density
        borderPaint.color = kitColor(R.color.personalization_line_generic)
        val save = canvas.save()
        canvas.clipPath(path)
        canvas.drawPath(path, borderPaint)
        canvas.restoreToCount(save)
    }

    private companion object {
        /** Сторона, в которой задан контур. */
        const val GLYPH_DP = 24
        const val BORDER_DP = 2

        /** Контур иконки heart-fill — тот же, что в personalization_ic_heart_fill. */
        const val HEART =
            "M12.0585 4.15052C14.6186 1.61649 18.7665 1.61649 21.3266 4.15052C23.8907 6.68876 23.8908 " +
                "10.8071 21.3266 13.3453L20.7399 13.9247V13.9262L13.4281 21.1639C12.6386 21.9453 11.3612 " +
                "21.9453 10.5717 21.1639L2.67324 13.3453C0.108907 10.8071 0.108935 6.68877 2.67324 " +
                "4.15052C5.23329 1.61653 9.38048 1.6166 11.9406 4.15052L11.9992 4.20838L12.0585 4.15052Z"
    }
}
