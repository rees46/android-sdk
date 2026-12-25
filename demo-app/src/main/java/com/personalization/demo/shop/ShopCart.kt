package com.personalization.demo.shop

import android.content.Context
import android.graphics.Rect
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import com.bumptech.glide.Glide
import com.personalization.R as SdkR
import com.personalization.ui.components.PersonalizationButton
import com.personalization.ui.components.PersonalizationCartBar
import com.personalization.ui.components.PersonalizationCartItem
import com.personalization.ui.components.PersonalizationCheckbox
import com.personalization.ui.components.PersonalizationCheckboxWithLabel
import com.personalization.ui.components.PersonalizationState
import com.personalization.ui.components.PersonalizationTitle
import com.personalization.ui.widgets.PersonalizationFavorites

internal const val CART_TITLE_TEXT = "Cart"
internal const val CONTINUE_SHOPPING_TEXT = "Continue shopping"

/**
 * The cart (Figma, page ShoppingCart: the cart with and without the bar, the empty cart).
 *
 * - The title: back and "Cart"; with lines in the cart, under it "Select all" (all, some or none of the
 *   lines ticked) and the trash for the ticked lines, disabled while none is.
 * - The lines: the kit's cart item each, 16 around and between them — the checkbox ticks the line, the
 *   heart puts the line's product into the kit's favorites or takes it out, the trash removes the line,
 *   the quantity is at least 1, "Buy" buys that line alone, the picture or the name opens the product.
 * - The kit's cart bar over the bottom while a line is ticked: the units and the sum of the ticked lines,
 *   the old sum when it is greater, "Check out" buys them. The list makes room for it at its end.
 * - An empty cart: the title alone and the kit's state "There are no products in your cart yet." with
 *   "Continue shopping", back to Home.
 *
 * The rows are kept and updated in place, so typing a quantity keeps the field and its cursor. A typed
 * quantity is a draft ([QuantityDraft]) until editing ends — a tap anywhere outside the field (a scroll, "Buy",
 * `+` / `−`), the keyboard's Done, or the keyboard going down — and then goes to the cart once, clamped to
 * 1…999. While the keyboard is up the bar hides and the list ends above the keyboard, the edited row in view.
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
    private var keyboardInset = 0
    private var keyboardUp = false
    private val listener = { render() }
    private val favoritesListener = PersonalizationFavorites.Listener { render() }
    private val draft = QuantityDraft { id, quantity -> cart.setQuantity(id, quantity) }
    private var editing: PersonalizationCartItem? = null

    private val keyboard: InputMethodManager?
        get() = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager

    /** A touch that starts outside the edited field ends editing first, before it reaches its target. */
    override val view: View = object : FrameLayout(context) {
        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                val field = editing?.let(::quantityText)
                if (field != null && !field.contains(event.rawX, event.rawY)) endEditing()
            }
            return super.dispatchTouchEvent(event)
        }
    }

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
        // The navigation bar under the bar and the list; the keyboard (the shop-only build draws edge to edge
        // and gets it as an inset) lifts the whole screen above itself, and going down ends editing.
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            navigationInset = insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            val up = insets.isVisible(WindowInsetsCompat.Type.ime())
            bar.setPadding(bar.paddingLeft, bar.paddingTop, bar.paddingRight, barPadding + navigationInset)
            keyboardInset = if (up) ime else 0
            root.setPadding(0, 0, 0, keyboardInset)
            // The keyboard went down (back, the keyboard's own button): editing ends with it.
            val wentDown = keyboardUp && !up
            keyboardUp = up
            if (wentDown && editing != null) endEditing()
            applyListInset()
            editing?.let { row -> root.post { row.requestRectangleOnScreen(Rect(0, 0, row.width, row.height)) } }
            insets
        }
        root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) {
                cart.addListener(listener)
                shop.favorites.addListener(favoritesListener)
                ViewCompat.requestApplyInsets(view)
                render()
            }

            override fun onViewDetachedFromWindow(view: View) {
                endEditing()
                cart.removeListener(listener)
                shop.favorites.removeListener(favoritesListener)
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
        // While a quantity is typed the bar is out of the way; it comes back when editing ends.
        bar.isVisible = selected > 0 && editing == null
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
        val row = this
        minQuantity = 1
        maxQuantity = MAX_QUANTITY
        actionText = "Buy"
        onSelectedChange = { selected -> cart.setSelected(id, selected) }
        onFavoriteChange = { favorite ->
            cart.lines.firstOrNull { it.id == id }?.let { line -> shop.favorites.set(line.product.toFavorite(), favorite) }
        }
        onRemove = { cart.remove(id) }
        // `+` / `−` go to the cart at once; a typed number waits for the end of editing.
        onQuantityChange = { quantity -> if (editing === row) draft.typed(quantity.toString()) else cart.setQuantity(id, quantity) }
        onAction = { shop.buy(listOf(id)) }
        onClick = { shop.open(ShopRoute.Product(id)) }
        quantityText(this)?.let { field ->
            field.imeOptions = EditorInfo.IME_ACTION_DONE
            field.setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_DONE) endEditing()
                action == EditorInfo.IME_ACTION_DONE
            }
            field.doAfterTextChanged { text -> if (editing === row) draft.typed(text) }
            field.setOnFocusChangeListener { _, focused ->
                if (focused) startEditing(row, id) else if (editing === row) endEditing()
            }
        }
    }

    private fun startEditing(row: PersonalizationCartItem, id: String) {
        if (editing === row) return
        endEditing()
        editing = row
        draft.begin(id)
        render()
    }

    /**
     * Ends the typing of a quantity: the draft goes to the cart once (clamped to 1…999), the field shows the
     * committed number, the field lets the focus go and the keyboard goes down.
     */
    private fun endEditing() {
        val row = editing ?: return
        editing = null
        val committed = draft.end()
        if (committed != null) row.quantity = committed
        quantityText(row)?.let { field ->
            keyboard?.hideSoftInputFromWindow(field.windowToken, 0)
            if (field.hasFocus()) {
                // The screen takes the focus, so it does not jump to another field.
                view.isFocusableInTouchMode = true
                view.requestFocus()
            }
        }
        render()
    }

    /** The text field of a row's quantity: the kit row keeps it inside. */
    private fun quantityText(row: View): EditText? = when (row) {
        is EditText -> row
        is ViewGroup -> (0 until row.childCount).firstNotNullOfOrNull { quantityText(row.getChildAt(it)) }
        else -> null
    }

    private fun View.contains(x: Float, y: Float): Boolean {
        val location = IntArray(2)
        getLocationOnScreen(location)
        return x >= location[0] && x < location[0] + width && y >= location[1] && y < location[1] + height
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
        // The edited row keeps what is being typed.
        if (row !== editing && row.quantity != line.quantity) row.quantity = line.quantity
    }

    /**
     * The end of the list: above the bar while it shows; otherwise above the bottom safe area (the keyboard,
     * when it is up, already lifted the screen).
     */
    private fun applyListInset() {
        val edge = context.spacing(SdkR.dimen.personalization_spacing_padding_x)
        val bottom = when {
            bar.isVisible && barInset > 0 -> barInset + edge
            keyboardInset > 0 -> edge
            else -> edge + navigationInset
        }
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
