package com.personalization.ui.components

import android.content.Context
import android.text.TextUtils
import android.util.AttributeSet
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.annotation.DrawableRes
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import com.personalization.R

/**
 * Шапка магазина: меню слева, название по центру, корзина и кабинет справа.
 *
 * Источник: Figma Mobile SDK UI Kit, фрейм Header (656:11761). Высота 48: кнопки 40 и отступ
 * снизу 8; поля по бокам 16, между кнопками 4. Название 18/28 Emphasized Text/Secondary стоит
 * по центру шапки, какие бы кнопки ни были видны. На корзине — [PersonalizationBadge] SM с числом
 * товаров, у пустой корзины его нет.
 */
class PersonalizationHeader @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    private val menuButton = iconButton(R.drawable.personalization_ic_spacing_md)
    private val cartButton = iconButton(R.drawable.personalization_ic_shopping_cart)
    private val accountButton = iconButton(R.drawable.personalization_ic_user_hexagon)
    private val cart = FrameLayout(context)
    private val actions = LinearLayout(context)
    private val titleView = AppCompatTextView(context)
    internal val cartBadge = PersonalizationBadge(context)

    /** Название магазина. */
    var text: CharSequence?
        get() = titleView.text
        set(value) {
            titleView.text = value
        }

    /** Товаров в корзине; 0 — без бейджа. */
    var cartCount: Int = 0
        set(value) {
            field = value
            applyCart()
        }

    /** Показывать ли число на корзине. */
    var showCartCount: Boolean = true
        set(value) {
            field = value
            applyCart()
        }

    var showMenu: Boolean = true
        set(value) {
            field = value
            applyButtons()
        }

    var showCart: Boolean = true
        set(value) {
            field = value
            applyButtons()
        }

    var showAccount: Boolean = true
        set(value) {
            field = value
            applyButtons()
        }

    var onMenu: (() -> Unit)? = null
    var onCart: (() -> Unit)? = null
    var onAccount: (() -> Unit)? = null

    init {
        val horizontal = kitDimen(R.dimen.personalization_spacing_padding_x)
        setPadding(horizontal, 0, horizontal, kitDimen(R.dimen.personalization_spacing_md))

        titleView.gravity = Gravity.CENTER
        titleView.maxLines = 1
        titleView.ellipsize = TextUtils.TruncateAt.END
        titleView.kitText(18, 28, emphasized = true)
        titleView.kitTextColor(R.color.personalization_text_secondary)
        ViewCompat.setAccessibilityHeading(titleView, true)
        addView(titleView, LayoutParams(LayoutParams.MATCH_PARENT, side(), Gravity.CENTER_VERTICAL))

        menuButton.contentDescription = resources.getString(R.string.personalization_ui_menu)
        menuButton.setOnClickListener { onMenu?.invoke() }
        addView(menuButton, LayoutParams(side(), side(), Gravity.START or Gravity.TOP))

        cartButton.setOnClickListener { onCart?.invoke() }
        cart.addView(cartButton, LayoutParams(side(), side()))
        cartBadge.size = PersonalizationBadge.Size.SM
        cartBadge.badgeView = PersonalizationBadge.BadgeView.PRIMARY
        // Число читается вместе с корзиной.
        cartBadge.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        cart.addView(cartBadge, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END))

        accountButton.contentDescription = resources.getString(R.string.personalization_ui_account)
        accountButton.setOnClickListener { onAccount?.invoke() }

        actions.orientation = LinearLayout.HORIZONTAL
        actions.addView(cart, LinearLayout.LayoutParams(side(), side()))
        actions.addView(accountButton, LinearLayout.LayoutParams(side(), side()))
        addView(actions, LayoutParams(LayoutParams.WRAP_CONTENT, side(), Gravity.END or Gravity.TOP))

        applyButtons()
        applyCart()
    }

    private fun iconButton(@DrawableRes icon: Int) = PersonalizationButton(context).apply {
        size = PersonalizationButton.Size.MD
        buttonView = PersonalizationButton.ButtonView.GHOST
        iconStart = icon
    }

    private fun applyButtons() {
        menuButton.isVisible = showMenu
        cart.isVisible = showCart
        accountButton.isVisible = showAccount
        val gap = kitDimen(R.dimen.personalization_spacing_sm)
        (accountButton.layoutParams as LinearLayout.LayoutParams).marginStart = if (showCart) gap else 0
        accountButton.requestLayout()

        // Поля с обеих сторон одинаковые, по широкой: иначе название съезжает с центра.
        val right = listOf(showCart, showAccount).count { it }
        val widest = maxOf(if (showMenu) side() else 0, right * side() + (right - 1).coerceAtLeast(0) * gap)
        val margin = if (widest > 0) widest + gap else 0
        (titleView.layoutParams as LayoutParams).setMargins(margin, 0, margin, 0)
        titleView.requestLayout()
    }

    private fun applyCart() {
        val visible = showCartCount && cartCount > 0
        cartBadge.text = cartCount.toString()
        cartBadge.isVisible = visible
        cartButton.contentDescription = if (visible) {
            resources.getString(R.string.personalization_ui_cart_count, cartCount)
        } else {
            resources.getString(R.string.personalization_ui_cart)
        }
    }

    private fun side(): Int = kitDp(SIDE_DP)

    private companion object {
        const val SIDE_DP = 40
    }
}
