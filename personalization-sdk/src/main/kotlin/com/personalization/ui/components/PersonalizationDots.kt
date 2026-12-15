package com.personalization.ui.components

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import com.personalization.ui.PersonalizationTheme
import com.personalization.R

/**
 * Точки-индикатор карусели.
 *
 * Источник: Figma Mobile SDK UI Kit, секция Navigation (90:660),
 * символы Dots (90:669) и Dot (90:685). В макете точки — только полоски [DotsView.BAR]: это вид
 * по умолчанию, кружки [DotsView.ROUND] — прежний вид на выбор.
 * В макете нарисовано пять точек, число вынесено в API.
 */
class PersonalizationDots @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    /** [ROUND] — кружки 16 через 12, [BAR] — полоски 24x4 через 4; невыбранные — Line/Generic и Semantic/Neutral Subtle. */
    enum class DotsView(
        internal val widthDp: Int,
        internal val heightDp: Int,
        internal val gapRes: Int,
        internal val colorRes: Int
    ) {
        ROUND(16, 16, R.dimen.personalization_spacing_lg, R.color.personalization_line_generic),
        BAR(24, 4, R.dimen.personalization_spacing_sm, R.color.personalization_semantic_neutral_subtle)
    }

    var dotsView: DotsView = DotsView.BAR
        set(value) {
            if (field == value) return
            field = value
            rebuild()
        }

    var count: Int = 0
        set(value) {
            field = value
            if (selectedIndex >= value) selectedIndex = 0
            rebuild()
        }

    var selectedIndex: Int = 0
        set(value) {
            field = value
            applySelection()
        }

    /** Точки поверх тёмного (просмотр фото): остальные точки Text/Light/Hint, выбранная та же. */
    var onDark: Boolean = false
        set(value) {
            field = value
            applySelection()
        }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER
        val vertical = resources.getDimensionPixelSize(R.dimen.personalization_spacing_md)
        setPadding(0, vertical, 0, vertical)
    }

    private fun rebuild() {
        removeAllViews()
        val gap = resources.getDimensionPixelSize(dotsView.gapRes)
        repeat(count) { index ->
            addView(
                View(context),
                LayoutParams(dpToPx(dotsView.widthDp), dpToPx(dotsView.heightDp)).apply {
                    if (index > 0) marginStart = gap
                }
            )
        }
        applySelection()
    }

    private fun applySelection() {
        for (index in 0 until childCount) {
            getChildAt(index).background = GradientDrawable().apply {
                if (dotsView == DotsView.ROUND) {
                    shape = GradientDrawable.OVAL
                } else {
                    cornerRadius = PersonalizationTheme.radius(context, R.dimen.personalization_radius_rounded)
                }
                setColor(
                    PersonalizationTheme.color(context,
                        when {
                            index == selectedIndex -> R.color.personalization_brand_primary
                            onDark -> R.color.personalization_text_light_hint
                            else -> dotsView.colorRes
                        }
                    )
                )
            }
        }
    }

    private fun dpToPx(dp: Int): Int =
        (dp * resources.displayMetrics.density).toInt()
}
