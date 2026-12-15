package com.personalization.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.os.Bundle
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.RatingBar
import androidx.appcompat.widget.AppCompatImageView
import com.personalization.R
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Пять звёзд отзыва.
 *
 * Источник: Figma Mobile SDK UI Kit, фрейм Rating/Review (708:10763). Звёзды 32 (LG), 24 (MD)
 * или 20 (SM), зазор 2; заполненные Semantic/Warning Subtle, пустые Semantic/Neutral Subtle.
 * Половинок в макете нет: оценка округляется до целой звезды.
 *
 * С [onChange] оценка меняется нажатием и протяжкой. Вертикальное движение остаётся
 * прокрутке экрана: оценка от него не меняется.
 */
class PersonalizationReviewStars @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    enum class Size(internal val starDp: Int) { LG(32), MD(24), SM(20) }

    var size: Size = Size.MD
        set(value) {
            field = value
            applySize()
        }

    /** Оценка от 0 до 5. */
    var rating: Float = 0f
        set(value) {
            field = value.coerceIn(0f, COUNT.toFloat())
            applyStars()
        }

    /** Сколько звёзд закрашено. */
    val filledStars: Int
        get() = rating.roundToInt()

    /** Пользователь поставил оценку, 1…5. `null` — звёзды только показывают. */
    var onChange: ((Int) -> Unit)? = null
        set(value) {
            field = value
            isClickable = value != null
            isFocusable = value != null
        }

    private val stars = List(COUNT) { AppCompatImageView(context) }
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var scrolling = false

    init {
        orientation = HORIZONTAL
        stars.forEach { star ->
            star.setImageResource(R.drawable.personalization_ic_star_fill)
            star.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            addView(star)
        }
        PersonalizationTouchTarget.install(this)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        applySize()
        applyStars()
    }

    private fun applySize() {
        val side = kitDp(size.starDp)
        val gap = kitDimen(R.dimen.personalization_spacing_xs)
        stars.forEachIndexed { index, star ->
            star.layoutParams = LayoutParams(side, side).apply { marginStart = if (index > 0) gap else 0 }
        }
    }

    private fun applyStars() {
        val filled = filledStars
        stars.forEachIndexed { index, star ->
            star.kitTint(
                if (index < filled) R.color.personalization_semantic_warning_subtle
                else R.color.personalization_semantic_neutral_subtle
            )
        }
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean = onChange != null

    // Нажатие без координаты ничего не значит: оценку задаёт место касания, чтец меняет её действиями.
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (onChange == null || !isEnabled) return super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                dragging = false
                scrolling = false
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = abs(event.x - downX)
                val dy = abs(event.y - downY)
                if (!dragging && !scrolling) {
                    if (dy > touchSlop && dy > dx) scrolling = true
                    else if (dx > touchSlop) {
                        dragging = true
                        parent?.requestDisallowInterceptTouchEvent(true)
                    }
                }
                if (dragging) choose(starAt(event.x))
            }
            MotionEvent.ACTION_UP -> {
                if (!scrolling) choose(starAt(event.x))
                parent?.requestDisallowInterceptTouchEvent(false)
            }
            MotionEvent.ACTION_CANCEL -> parent?.requestDisallowInterceptTouchEvent(false)
        }
        return true
    }

    private fun starAt(x: Float): Int {
        val fromStart = if (layoutDirection == LAYOUT_DIRECTION_RTL) width - x else x
        val step = kitDp(size.starDp) + kitDimen(R.dimen.personalization_spacing_xs)
        return ((fromStart / step).toInt() + 1).coerceIn(1, COUNT)
    }

    private fun choose(star: Int) {
        if (filledStars == star) return
        rating = star.toFloat()
        onChange?.invoke(star)
    }

    override fun getAccessibilityClassName(): CharSequence = RatingBar::class.java.name

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.rangeInfo = AccessibilityNodeInfo.RangeInfo.obtain(
            AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT, 0f, COUNT.toFloat(), filledStars.toFloat()
        )
        if (contentDescription.isNullOrEmpty()) {
            info.contentDescription = resources.getString(R.string.personalization_ui_rating, filledStars, COUNT)
        }
        if (onChange == null || !isEnabled) return
        info.isClickable = false
        if (filledStars < COUNT) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
        if (filledStars > 1) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        if (onChange != null && isEnabled) {
            when (action) {
                AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> {
                    choose((filledStars + 1).coerceAtMost(COUNT))
                    return true
                }
                AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> {
                    choose((filledStars - 1).coerceAtLeast(1))
                    return true
                }
            }
        }
        return super.performAccessibilityAction(action, arguments)
    }

    private companion object {
        const val COUNT = 5
    }
}
