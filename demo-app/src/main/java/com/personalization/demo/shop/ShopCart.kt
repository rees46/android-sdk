package com.personalization.demo.shop

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.core.view.isVisible
import com.bumptech.glide.Glide
import com.personalization.R as SdkR
import com.personalization.ui.components.PersonalizationButton
import com.personalization.ui.components.PersonalizationCartBar
import com.personalization.ui.components.PersonalizationCartItem
import com.personalization.ui.components.PersonalizationCheckbox
import com.personalization.ui.components.PersonalizationCheckboxWithLabel
import com.personalization.ui.components.PersonalizationState
import com.personalization.ui.components.PersonalizationTitle

internal const val CART_TITLE_TEXT = "Cart"
internal const val CONTINUE_SHOPPING_TEXT = "Continue shopping"

/**
 * The cart (Figma, page ShoppingCart: the cart with and without the bar, the empty cart).
 *
 * - The title: back and "Cart"; with lines in the cart, under it "Select all" (all, some or none of the
 *   lines ticked) and the trash for the ticked lines, disabled while none is.
 * - The lines: the kit's cart item each, 16 around and between them — the checkbox ticks the line, the
 *   heart goes to the favorites, the trash removes the line, the quantity is at least 1, "Buy" buys that
 *   line alone, the picture or the name opens the product.
 * - The kit's cart bar over the bottom while a line is ticked: the units and the sum of the ticked lines,
 *   the old sum when it is greater, "Check out" buys them. The list makes room for it at its end.
 * - An empty cart: the title alone and the kit's state "There are no products in your cart yet." with
 *   "Continue shopping", back to Home.
 *
 * The rows are kept and updated in place, so typing a quantity keeps the field and its cursor.
 */
internal class ShopCart(private val shop: DemoShop) : ShopScreen {

    private val context: Context = shop.context
    private val cart = shop.cart
    private val selectAll = PersonalizationCheckboxWithLabel(context)
    private val removeSelected = PersonalizationButton(context)
    private val selectRow = LinearLayout(context)
    private val list = LinearLayout(context)
    private val scroll = ScrollView(context)
    private val bar = PersonalizationCartBar(context)
    private val empty = PersonalizationState(context)
    private val rows = linkedMapOf<String, PersonalizationCartItem>()
    private var barInset = 0
    private var navigationInset = 0
    private val listener = { render() }

    override val view: View = FrameLayout(context)

    init {
        val root = view as FrameLayout
        root.setBackgroundColor(context.pageBackground())
        val edge = context.spacing(SdkR.dimen.personalization_spacing_padding_x)
        val small = context.spacing(SdkR.dimen.personalization_spacing_sm)

        val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        column.addView(title(), sides(edge))
        column.addView(selectRow(), sides(edge, top = small))
        list.orientation = LinearLayout.VERTICAL
        list.setPadding(edge, edge, edge, edge)
        scroll.clipToPadding = false
        scroll.addView(list, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        column.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        empty.icon = SdkR.drawable.personalization_ic_shopping_cart
        empty.tone = PersonalizationState.Tone.NEUTRAL
        empty.message = "There are no products in your cart yet."
        empty.actionText = CONTINUE_SHOPPING_TEXT
        empty.onAction = { shop.home() }
        column.addView(empty, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(column, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        bar.actionText = "Check out"
        bar.onAction = { shop.buy(cart.selectedLines.map { it.id }) }
        root.addView(bar, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        // The last row can rise above the bar: the list ends as far above the bottom as the bar is tall.
        bar.addOnLayoutChangeListener { _, _, top, _, bottom, _, _, _, _ ->
            val height = if (bar.isVisible) bottom - top else 0
            if (height != barInset) {
                barInset = height
                applyListInset()
            }
        }
        val barPadding = bar.paddingBottom
        root.onSystemBars { _, bottom ->
            navigationInset = bottom
            bar.setPadding(bar.paddingLeft, bar.paddingTop, bar.paddingRight, barPadding + bottom)
            applyListInset()
        }
        root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) {
                cart.addListener(listener)
                render()
            }

            override fun onViewDetachedFromWindow(view: View) {
                cart.removeListener(listener)
            }
        })
        render()
    }

    /** Back and "Cart", like the kit's category title: the cart opens on top of the stack. */
    private fun title(): View = PersonalizationTitle(context).apply {
        text = CART_TITLE_TEXT
        setLeading(PersonalizationButton(context).apply {
            size = PersonalizationButton.Size.MD
            buttonView = PersonalizationButton.ButtonView.GHOST
            iconStart = SdkR.drawable.personalization_ic_angle_large_left
            contentDescription = context.getString(SdkR.string.personalization_ui_back)
            setOnClickListener { shop.close() }
        })
        minimumHeight = context.dp(TITLE_ROW_DP)
    }

    /** "Select all" across the width, the trash of the ticked lines at the end, 4 apart. */
    private fun selectRow(): View {
        selectRow.orientation = LinearLayout.HORIZONTAL
        selectRow.gravity = Gravity.CENTER_VERTICAL
        selectRow.minimumHeight = context.dp(TITLE_ROW_DP)
        selectAll.size = PersonalizationCheckboxWithLabel.Size.MD
        selectAll.text = "Select all"
        // The row is not a plain toggle: the cart decides the state, the box then shows it.
        selectAll.onCheckedChange = {
            cart.toggleAll()
            render()
        }
        selectRow.addView(selectAll, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        removeSelected.size = PersonalizationButton.Size.MD
        removeSelected.buttonView = PersonalizationButton.ButtonView.GHOST
        removeSelected.iconStart = SdkR.drawable.personalization_ic_trash_can_alt
        removeSelected.contentDescription = "Remove selected"
        removeSelected.setOnClickListener { cart.removeSelected() }
        selectRow.addView(removeSelected, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginStart = context.spacing(SdkR.dimen.personalization_spacing_sm)
        })
        return selectRow
    }

    private fun render() {
        val lines = cart.lines
        val hasLines = lines.isNotEmpty()
        selectRow.isVisible = hasLines
        scroll.isVisible = hasLines
        empty.isVisible = !hasLines

        selectAll.checkState = when (cart.selection) {
            Selection.ALL -> PersonalizationCheckbox.CheckState.CHECKED
            Selection.SOME -> PersonalizationCheckbox.CheckState.INDETERMINATE
            Selection.NONE -> PersonalizationCheckbox.CheckState.UNCHECKED
        }
        removeSelected.isEnabled = cart.selectedLines.isNotEmpty()

        // Rows of lines that left go; new lines get a row; every row shows its line.
        rows.keys.filter { id -> lines.none { it.id == id } }.forEach { id -> list.removeView(rows.remove(id)) }
        val gap = context.spacing(SdkR.dimen.personalization_spacing_xl)
        lines.forEachIndexed { index, line ->
            val row = rows.getOrPut(line.id) { row(line.id) }
            if (list.indexOfChild(row) != index) {
                list.removeView(row)
                list.addView(row, index, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
            (row.layoutParams as LinearLayout.LayoutParams).topMargin = if (index == 0) 0 else gap
            show(row, line)
        }
        list.requestLayout()

        val selected = cart.selectedUnits
        bar.isVisible = selected > 0
        if (selected > 0) {
            val currency = cart.currency
            val total = cart.selectedTotal
            val oldTotal = cart.selectedOldTotal
            bar.caption = if (selected == 1) "Total for 1 item:" else "Total for $selected items:"
            bar.total = formatSum(total, currency)
            bar.oldTotal = if (oldTotal > total) formatSum(oldTotal, currency) else null
        }
        applyListInset()
    }

    private fun row(id: String): PersonalizationCartItem = PersonalizationCartItem(context).apply {
        minQuantity = 1
        actionText = "Buy"
        onSelectedChange = { selected -> cart.setSelected(id, selected) }
        onFavoriteChange = { favorite -> shop.favorites.set(id, favorite) }
        onRemove = { cart.remove(id) }
        onQuantityChange = { quantity -> cart.setQuantity(id, quantity) }
        onAction = { shop.buy(listOf(id)) }
        onClick = { shop.open(ShopRoute.Product(id)) }
    }

    private fun show(row: PersonalizationCartItem, line: CartLine) {
        val product = line.product
        if (row.tag != product.imageUrl) {
            row.tag = product.imageUrl
            Glide.with(row.image.imageView).load(product.imageUrl).into(row.image.imageView)
        }
        row.name = product.name
        row.price = product.priceText
        row.oldPrice = product.oldPriceText?.takeIf { product.oldPrice != null && product.oldPrice != product.price }
        row.isSelected = line.selected
        row.isFavorite = shop.favorites.contains(line.id)
        if (row.quantity != line.quantity) row.quantity = line.quantity
    }

    private fun applyListInset() {
        val edge = context.spacing(SdkR.dimen.personalization_spacing_padding_x)
        val bottom = if (bar.isVisible && barInset > 0) barInset + edge else edge + navigationInset
        if (list.paddingBottom != bottom) list.setPadding(edge, edge, edge, bottom)
    }

    private fun sides(edge: Int, top: Int = 0): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginStart = edge
            marginEnd = edge
            topMargin = top
        }

    private companion object {
        const val TITLE_ROW_DP = 40
    }
}

/**
 * "Thank you for your order" after the simplified purchase (Figma 651:8214): the kit's state with the
 * success tone in the rest of the screen, "Continue shopping" back to Home. It takes the cart's place in
 * the stack, and back goes to Home too.
 */
internal class ShopOrderPlaced(private val shop: DemoShop) : ShopScreen {

    override val view: View = FrameLayout(shop.context).apply {
        setBackgroundColor(context.pageBackground())
        addView(PersonalizationState(context).apply {
            icon = SdkR.drawable.personalization_ic_check_circle
            tone = PersonalizationState.Tone.SUCCESS
            title = "Thank you for your order!"
            message = "Your order has been placed. We will check availability, pack it and hand it over for delivery."
            actionText = CONTINUE_SHOPPING_TEXT
            onAction = { shop.home() }
        }, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        onSystemBars { _, bottom -> setPadding(0, 0, 0, bottom) }
    }

    override fun onBack(): Boolean {
        shop.home()
        return true
    }
}
