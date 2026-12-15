package com.personalization.ui.components

import android.content.Context
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.LinearLayout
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
import com.personalization.ui.widgets.SearchImages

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
 * Трекинг — со ступени кегля: 0.05px у 12 и 14, -0.5px с 30, у остальных ноль.
 * Высота однострочного текста — забота вью, см. [PersonalizationTextView].
 */
internal fun TextView.kitText(sizeSp: Int, lineHeightSp: Int, emphasized: Boolean = false) {
    includeFontPadding = false
    typeface = PersonalizationTheme.typeface(context, emphasized)
    setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp.toFloat())
    TextViewCompat.setLineHeight(
        this,
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP, lineHeightSp.toFloat(), resources.displayMetrics
        ).toInt()
    )
    setLetterSpacingCompat(
        when (sizeSp) {
            12, 14 -> 0.05f / sizeSp
            30, 36, 48, 60 -> -0.5f / sizeSp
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

/** Зазор — только между видимыми детьми: спрятанная часть места не оставляет. */
internal fun LinearLayout.kitGaps(gap: Int) {
    var first = true
    for (index in 0 until childCount) {
        val child = getChildAt(index)
        if (child.visibility == View.GONE) continue
        val params = child.layoutParams as LinearLayout.LayoutParams
        val top = if (first) 0 else gap
        if (params.topMargin != top) {
            params.topMargin = top
            child.layoutParams = params
        }
        first = false
    }
}

/** Картинка по адресу: загрузчиком хоста, а без него — Glide из SDK. Пока её нет, виден плейсхолдер. */
internal fun ImageView.kitLoad(url: String?, loader: ((ImageView, String) -> Unit)?) {
    if (loader != null && !url.isNullOrEmpty()) loader(this, url) else SearchImages.load(this, url)
}

/** Обрезать содержимое скруглением: у картинок и карточек кита углы общие с содержимым. */
internal fun View.kitClip(@DimenRes radius: Int) {
    val px = PersonalizationTheme.radius(context, radius)
    outlineProvider = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            outline.setRoundRect(0, 0, view.width, view.height, px)
        }
    }
    clipToOutline = true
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
