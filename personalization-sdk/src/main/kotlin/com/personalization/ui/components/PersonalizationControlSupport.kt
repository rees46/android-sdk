package com.personalization.ui.components

import android.content.Context
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.TextView
import androidx.annotation.ColorRes
import androidx.annotation.DimenRes
import androidx.annotation.DrawableRes
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.widget.ImageViewCompat
import androidx.core.widget.TextViewCompat
import com.personalization.R
import com.personalization.ui.PersonalizationTheme

/** Общее для компонентов: размеры, текст, заливки — чтобы не повторять это в каждом файле. */

internal fun View.kitDp(dp: Int): Int = (dp * resources.displayMetrics.density).toInt()

internal fun View.kitDimen(@DimenRes id: Int): Int = resources.getDimensionPixelSize(id)

internal fun View.kitColor(@ColorRes id: Int): Int = PersonalizationTheme.color(context, id)

/** Непрозрачность выключенного контрола целиком — токен Opacity/Disabled. */
internal fun View.kitDisabledOpacity(): Float =
    ResourcesCompat.getFloat(resources, R.dimen.personalization_opacity_disabled)

/**
 * Кегль, интерлиньяж и начертание. Размеры заданы числами, а не стилем: у компонентов они
 * часто смешаны с соседних ступеней (18/24, 14/16, 20/24).
 * Трекинг — со ступени кегля: 0.05px у 12 и 14, -0.5px у 30, у остальных ноль.
 *
 * Высота строки в макете — вся строка, а Android прибавляет её только между строками: однострочный
 * текст 16/24 занял бы 19. Недостающее добавляют поля сверху и снизу поровну, поэтому свои
 * поля вью задаются здесь же — [horizontal], [top] и [bottom] в пикселях.
 */
internal fun TextView.kitText(
    sizeSp: Int,
    lineHeightSp: Int,
    emphasized: Boolean = false,
    horizontal: Int = 0,
    top: Int = 0,
    bottom: Int = 0
) {
    includeFontPadding = false
    typeface = PersonalizationTheme.typeface(context, emphasized)
    setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp.toFloat())
    val lineHeight = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_SP, lineHeightSp.toFloat(), resources.displayMetrics
    ).toInt()
    TextViewCompat.setLineHeight(this, lineHeight)
    val leading = (lineHeight - paint.getFontMetricsInt(null)).coerceAtLeast(0)
    setPadding(horizontal, top + leading / 2, horizontal, bottom + leading - leading / 2)
    setLetterSpacingCompat(
        when (sizeSp) {
            12, 14 -> 0.05f / sizeSp
            30 -> -0.5f / sizeSp
            else -> 0f
        }
    )
}

internal fun TextView.kitTextColor(@ColorRes id: Int) = setTextColor(kitColor(id))

internal fun ImageView.kitIcon(@DrawableRes icon: Int, @ColorRes tint: Int) {
    setImageResource(icon)
    kitTint(tint)
}

internal fun ImageView.kitTint(@ColorRes tint: Int) {
    ImageViewCompat.setImageTintList(this, PersonalizationTheme.colorStateList(context, tint))
}

internal fun kitRounded(context: Context, @ColorRes color: Int, @DimenRes radius: Int): GradientDrawable =
    GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = PersonalizationTheme.radius(context, radius)
        setColor(PersonalizationTheme.color(context, color))
    }

/** Нижняя плашка: Background/Modal, скруглены только верхние углы радиусом Modal, и содержимое по ним обрезано. */
internal fun View.kitBottomBar() {
    val radius = PersonalizationTheme.radius(context, R.dimen.personalization_radius_modal)
    background = GradientDrawable().apply {
        cornerRadii = floatArrayOf(radius, radius, radius, radius, 0f, 0f, 0f, 0f)
        setColor(kitColor(R.color.personalization_background_modal))
    }
    // Обрезать умеет только контур с одним радиусом: нижние его углы уходят за край плашки.
    outlineProvider = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            outline.setRoundRect(0, 0, view.width, view.height + radius.toInt(), radius)
        }
    }
    clipToOutline = true
}

/** Роль для экранного чтеца у вью, которую незачем наследовать ради неё. */
internal fun View.kitRole(role: Class<out View>, describe: (AccessibilityNodeInfoCompat) -> Unit = {}) {
    ViewCompat.setAccessibilityDelegate(this, object : AccessibilityDelegateCompat() {
        override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            info.className = role.name
            describe(info)
        }
    })
}
