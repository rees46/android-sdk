package com.personalization.demo

import android.content.Context
import android.view.View
import android.widget.ImageView
import com.personalization.ui.components.PersonalizationOrderCard.Status
import com.personalization.ui.components.PersonalizationOrderTotals
import com.personalization.ui.components.PersonalizationOrderTotals.Row
import com.personalization.ui.components.PersonalizationToast
import com.personalization.ui.widgets.PersonalizationOrder
import com.personalization.ui.widgets.PersonalizationOrderItem
import com.personalization.ui.widgets.PersonalizationOrderScreen
import com.personalization.ui.widgets.PersonalizationOrdersScreen

/*
 * The kit's orders screens with the data of the mock-up (PersonalAccount / Orders and Order details) — what a host
 * with its own orders backend would give them. Every tap is a toast; no screen code (`screenName` null), so the
 * exhibits look for no instance and send nothing anywhere. The pictures ship with the app: the loader decodes them
 * from the assets. In the gallery a screen is as tall as its content: the gallery scrolls it.
 */

/** The list: two current orders and three finished ones, "Rate products" on those received. */
internal fun Context.ordersScreen(): View = PersonalizationOrdersScreen(this).apply {
    screenName = null
    imageLoader = assetImages()
    val orders = MOCK_UP_ORDERS
    loader = { orders }
    onOrderClick = { order -> PersonalizationToast.show(this, "Order #${order.number ?: order.id}") }
    onProductClick = { _, item -> PersonalizationToast.show(this, item.name ?: item.id) }
    onOrderAction = { order -> PersonalizationToast.show(this, "Rate the products of order #${order.number ?: order.id}") }
    onBack = { PersonalizationToast.show(this, "Back") }
}

/** The details of a finished order (Repeat and Return) or of a current one (Repeat and Cancel). */
internal fun Context.orderScreen(finished: Boolean): View = PersonalizationOrderScreen(this).apply {
    screenName = null
    imageLoader = assetImages()
    order = if (finished) FINISHED_ORDER else CURRENT_ORDER
    onBack = { PersonalizationToast.show(this, "Back") }
    onProductClick = { _, item -> PersonalizationToast.show(this, item.name ?: item.id) }
    onRepeat = { PersonalizationToast.show(this, "Repeat") }
    if (finished) {
        onReturn = { PersonalizationToast.show(this, "Return") }
    } else {
        onCancel = { PersonalizationToast.show(this, "Cancel") }
    }
}

/** Pictures of the showcase by their asset path; decoded straight from the APK, as the other exhibits do. */
private fun Context.assetImages(): (ImageView, String) -> Unit = { view, path -> view.setImageBitmap(assetBitmap(path)) }

private fun item(asset: String, name: String, price: String, quantity: Int = 1) =
    PersonalizationOrderItem(id = asset, price = price, name = name, imageUrl = "uikit/$asset.jpg", quantity = quantity)

private val MOCK_UP_ORDERS = listOf(
    PersonalizationOrder(
        id = "348",
        statusText = "Being assembled",
        delivery = "Courier",
        status = Status.WARNING,
        items = listOf(
            item("sneakers", "Court sneakers", "9 990 ₽", 2),
            item("bottle", "Insulated bottle", "1 290 ₽"),
            item("watch", "Watch", "24 990 ₽"),
            item("sunglasses", "Sunglasses", "4 490 ₽")
        )
    ),
    PersonalizationOrder(
        id = "347",
        statusText = "Expected on October 7",
        delivery = "Pickup point",
        status = Status.INFO,
        items = listOf(item("headphones", "Wireless headphones", "12 990 ₽"))
    ),
    PersonalizationOrder(
        id = "345",
        statusText = "Received on September 30",
        delivery = "Courier",
        status = Status.SUCCESS,
        finished = true,
        items = listOf(item("jacket", "Trail running jacket", "1 500 ₽"), item("backpack", "Everyday backpack", "500 ₽")),
        actionText = "Rate products"
    ),
    PersonalizationOrder(
        id = "341",
        statusText = "Received on September 15",
        delivery = "Pickup point",
        status = Status.SUCCESS,
        finished = true,
        items = listOf(item("pegasus", "Running shoes", "8 990 ₽"), item("bottle", "Insulated bottle", "1 290 ₽", 3)),
        actionText = "Rate products"
    ),
    PersonalizationOrder(
        id = "339",
        statusText = "Cancelled on September 3",
        delivery = "Courier",
        status = Status.DANGER,
        finished = true,
        items = listOf(item("watch", "Watch", "24 990 ₽"))
    )
)

private val FINISHED_ORDER = MOCK_UP_ORDERS[2].copy(
    number = "345",
    totals = PersonalizationOrderTotals(
        title = "2 items",
        rows = listOf(
            Row("Subtotal", "2 000 ₽"),
            Row("Discount", "−500 ₽"),
            Row("Bonuses", "−500"),
            Row("Delivery", "250 ₽", note = "Courier:")
        ),
        total = Row("Paid", "1 250 ₽")
    )
)

private val CURRENT_ORDER = PersonalizationOrder(
    id = "349",
    number = "349",
    statusText = "Expected on October 5",
    delivery = "Pickup point",
    status = Status.INFO,
    items = listOf(
        item("headphones", "Wireless headphones", "12 990 ₽"),
        item("sneakers", "Court sneakers", "4 990 ₽", 2),
        item("sunglasses", "Sunglasses", "2 990 ₽"),
        item("bottle", "Insulated bottle", "1 390 ₽")
    ),
    totals = PersonalizationOrderTotals(
        title = "5 items",
        rows = listOf(
            Row("Subtotal", "27 350 ₽"),
            Row("Discount", "−500 ₽"),
            Row("Bonuses", "−500"),
            Row("Delivery", "Free", note = "Pickup point:")
        ),
        total = Row("To pay", "25 000 ₽")
    )
)
