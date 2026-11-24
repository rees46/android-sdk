package com.personalization.ui.components

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.view.isVisible
import com.personalization.R

/**
 * Статус: точка и подпись.
 *
 * Источник: Figma Mobile SDK UI Kit, фрейм Status (686:7073). Точка 12, 10 или 8, подпись
 * 16/24, 14/20 или 12/16 Text/Secondary, зазор 4. Цвет точки — семантический, у disabled
 * Semantic/Neutral Subtle. Подпись можно спрятать — для экранного чтеца она остаётся.
 */
class PersonalizationStatus @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    enum class Size(internal val dotDp: Int, internal val textSizeSp: Int, internal val lineHeightSp: Int) {
        LG(12, 16, 24),
        MD(10, 14, 20),
        SM(8, 12, 16)
    }

    enum class Status(internal val colorRes: Int) {
        SUCCESS(R.color.personalization_semantic_success),
        DANGER(R.color.personalization_semantic_danger),
        WARNING(R.color.personalization_semantic_warning),
        INFO(R.color.personalization_semantic_info),
        DISABLED(R.color.personalization_semantic_neutral_subtle)
    }

    private val dot = View(context)
    private val label = AppCompatTextView(context)

    var size: Size = Size.MD
        set(value) {
            field = value
            applyStyle()
        }

    var status: Status = Status.SUCCESS
        set(value) {
            field = value
            applyStyle()
        }

    var text: CharSequence? = null
        set(value) {
            field = value
            label.text = value
            applyLabel()
        }

    /** Видна ли подпись. */
    var showLabel: Boolean = true
        set(value) {
            field = value
            applyLabel()
        }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        dot.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        addView(dot)
        addView(label, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginStart = kitDimen(R.dimen.personalization_spacing_sm)
        })
        label.kitTextColor(R.color.personalization_text_secondary)
        applyStyle()
        applyLabel()
    }

    private fun applyStyle() {
        val side = kitDp(size.dotDp)
        dot.layoutParams = LayoutParams(side, side)
        dot.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(kitColor(status.colorRes))
        }
        label.kitText(size.textSizeSp, size.lineHeightSp)
    }

    private fun applyLabel() {
        val visible = showLabel && !text.isNullOrEmpty()
        label.isVisible = visible
        contentDescription = if (visible) null else text
    }
}
