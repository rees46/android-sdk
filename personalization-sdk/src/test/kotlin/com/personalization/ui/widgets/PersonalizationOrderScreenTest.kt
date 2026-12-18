package com.personalization.ui.widgets

import android.app.Activity
import android.content.Context
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.personalization.R
import com.personalization.SDK
import com.personalization.SdkRegistry
import com.personalization.popups.PopupsV3
import com.personalization.ui.components.PersonalizationButton
import com.personalization.ui.components.PersonalizationOrderCard
import com.personalization.ui.components.PersonalizationOrderTotals
import com.personalization.ui.components.PersonalizationOrderTotalsView
import com.personalization.ui.components.assertText
import com.personalization.ui.components.descendants
import com.personalization.ui.components.px
import io.mockk.every
import io.mockk.mockk
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The order details on mocks: the title from the number or the id by the host's format, the header, the products,
 * the totals, the action buttons only with their handlers (no panel without any) and three of them on a narrow phone,
 * the taps and the screen code.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PersonalizationOrderScreenTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var sdk: SDK

    private val screens = mutableListOf<String>()
    private val taps = mutableListOf<Any>()

    private val totals = PersonalizationOrderTotals(
        title = "2 items",
        rows = listOf(
            PersonalizationOrderTotals.Row("Subtotal", "2 000 ₽"),
            PersonalizationOrderTotals.Row("Delivery", "250 ₽", note = "Courier:")
        ),
        total = PersonalizationOrderTotals.Row("Paid", "1 250 ₽")
    )

    private val order = PersonalizationOrder(
        id = "ord-345",
        number = "345",
        statusText = "Received on September 30",
        delivery = "Courier",
        status = PersonalizationOrderCard.Status.SUCCESS,
        finished = true,
        items = listOf(
            PersonalizationOrderItem("p1", "1 000 ₽", name = "Sneakers", imageUrl = "https://shop.test/p1.jpg", quantity = 2),
            PersonalizationOrderItem("p2", "500 ₽", name = "Bottle", quantity = 1)
        ),
        totals = totals
    )

    @Before
    fun setUp() {
        SdkRegistry.reset()
        sdk = mockSdk(screens)
    }

    @After
    fun tearDown() = SdkRegistry.reset()

    // --- Title --------------------------------------------------------------------------------------

    @Test
    fun `the title is the number by the format, the id without a number`() {
        val screen = shown()
        assertEquals("Order #345", screen.title.text.toString())

        screen.order = order.copy(number = null)
        assertEquals("Order #ord-345", screen.title.text.toString())
        screen.order = order.copy(number = " ")
        assertEquals("Order #ord-345", screen.title.text.toString())

        screen.titleFormat = "Заказ № %s"
        assertEquals("Заказ № ord-345", screen.title.text.toString())
        screen.titleFormat = null
        assertEquals("Order #ord-345", screen.title.text.toString())

        screen.order = null
        assertTrue(screen.title.text.isNullOrEmpty())
    }

    @Test
    fun `back only with its handler`() {
        val screen = shown()
        assertFalse(screen.title.showBack)
        screen.onBack = { taps += "back" }
        assertTrue(screen.title.showBack)
        screen.title.onBack?.invoke()
        assertEquals(listOf<Any>("back"), taps)
    }

    // --- Header and products ------------------------------------------------------------------------

    @Test
    fun `the header — the status, the delivery and the colour of the bar`() {
        val screen = shown()
        assertEquals("Received on September 30", screen.header.statusView.text.toString())
        assertEquals("Courier", screen.header.deliveryView.text.toString())
        assertEquals(PersonalizationOrderCard.Status.SUCCESS, screen.header.status)
        screen.header.statusView.assertText(20, 28, R.color.personalization_text_primary)
        screen.header.deliveryView.assertText(16, 20, R.color.personalization_text_hint)

        screen.order = order.copy(delivery = null, status = PersonalizationOrderCard.Status.INFO)
        assertEquals(View.GONE, screen.header.deliveryView.visibility)
        assertEquals(PersonalizationOrderCard.Status.INFO, screen.header.status)
    }

    @Test
    fun `the products with their quantity, 1 pc and N pcs or the host's text, a tap gives the order and the product`() {
        val screen = shown()
        val products = screen.products.products
        assertEquals(listOf("1 000 ₽", "500 ₽"), products.map { it.price.toString() })
        assertEquals(listOf("2 pcs", "1 pc"), products.map { it.quantityText.toString() })
        assertTrue(products.none { it.isClickable })

        screen.order = order.copy(items = order.items + PersonalizationOrderItem("p3", "1 ₽", quantity = 0))
        assertEquals(listOf("2 pcs", "1 pc", null), screen.products.products.map { it.quantityText?.toString() })
        screen.order = order
        screen.quantityText = { quantity -> "$quantity шт." }
        screen.onProductClick = { order, item -> taps += order.id to item.id }
        assertEquals(listOf("2 шт.", "1 шт."), screen.products.products.map { it.quantityText.toString() })
        screen.products.products[1].performClick()
        assertEquals(listOf<Any>("ord-345" to "p2"), taps)
    }

    @Test
    fun `the blocks — 16 apart, the products from the edge to under the right edge`() {
        val screen = shown()
        val padding = context.px(16)
        listOf(screen.header, screen.totals).forEach { block ->
            val params = block.layoutParams as LinearLayout.LayoutParams
            assertEquals(listOf(padding, padding, padding), listOf(params.topMargin, params.marginStart, params.marginEnd))
        }
        val strip = screen.products.layoutParams as LinearLayout.LayoutParams
        assertEquals(listOf(padding, 0, 0), listOf(strip.topMargin, strip.marginStart, strip.marginEnd))
        assertEquals(padding, (screen.products.getChildAt(0)).paddingStart)
    }

    // --- Totals -------------------------------------------------------------------------------------

    @Test
    fun `the totals of the order, none without them`() {
        val screen = shown()
        assertEquals(View.VISIBLE, screen.totals.visibility)
        assertEquals(totals, screen.totals.totals)
        val rows = screen.totals.descendants<PersonalizationOrderTotalsView.RowView>()
        assertEquals(listOf("Subtotal", "Delivery", "Paid"), rows.map { it.label.text.toString() })
        assertEquals(listOf(View.GONE, View.VISIBLE, View.GONE), rows.map { it.note.visibility })

        screen.order = order.copy(totals = null)
        assertEquals(View.GONE, screen.totals.visibility)
    }

    // --- Actions ------------------------------------------------------------------------------------

    @Test
    fun `a button only with its handler, no panel without any`() {
        val screen = shown()
        assertEquals(View.GONE, screen.actions.visibility)

        screen.onRepeat = { taps += "repeat ${it.id}" }
        screen.onReturn = { taps += "return ${it.id}" }
        assertEquals(View.VISIBLE, screen.actions.visibility)
        assertEquals(listOf(View.VISIBLE, View.VISIBLE, View.GONE), buttons(screen).map { it.visibility })

        screen.onReturn = null
        screen.onCancel = { taps += "cancel ${it.id}" }
        assertEquals(listOf(View.VISIBLE, View.GONE, View.VISIBLE), buttons(screen).map { it.visibility })

        screen.onRepeat = null
        screen.onCancel = null
        assertEquals(View.GONE, screen.actions.visibility)
    }

    @Test
    fun `the buttons — Secondary MD with their icons and texts, equal widths, 16 apart`() {
        val screen = shown {
            onRepeat = {}
            onReturn = {}
            onCancel = {}
        }
        val (repeat, back, cancel) = buttons(screen)
        assertEquals(listOf("Repeat", "Return", "Cancel"), buttons(screen).map { it.text.toString() })
        assertEquals(
            listOf(R.drawable.personalization_ic_arrow_rotate_cw, R.drawable.personalization_ic_arrow_to_top_bar, R.drawable.personalization_ic_cross_large),
            buttons(screen).map { it.iconStart }
        )
        buttons(screen).forEach { button ->
            assertEquals(PersonalizationButton.Size.MD, button.size)
            assertEquals(PersonalizationButton.ButtonView.SECONDARY, button.buttonView)
            assertEquals(1f, (button.layoutParams as LinearLayout.LayoutParams).weight, 0f)
        }
        assertEquals(listOf(0, context.px(16), context.px(16)), listOf(repeat, back, cancel).map { (it.layoutParams as LinearLayout.LayoutParams).marginStart })
        assertEquals(List(4) { context.px(16) }, screen.actions.run { listOf(paddingLeft, paddingTop, paddingRight, paddingBottom) })

        screen.onRepeat = null
        assertEquals(0, (back.layoutParams as LinearLayout.LayoutParams).marginStart)

        screen.repeatText = "Again"
        screen.returnText = ""
        screen.cancelText = "Отменить"
        assertEquals(listOf("Again", "Return", "Отменить"), buttons(screen).map { it.text.toString() })
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w360dp-h800dp")
    fun `three buttons fit a 360 wide phone, a long text cut with an ellipsis`() = assertThreeButtonsFit(360)

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w402dp-h874dp")
    fun `three buttons fit a 402 wide phone, a long text cut with an ellipsis`() = assertThreeButtonsFit(402)

    /** Each button inside the panel, its icon right next to its one-line text in the middle; the long text ends with "…". */
    private fun assertThreeButtonsFit(widthDp: Int) {
        val screen = shown {
            onRepeat = {}
            onReturn = {}
            onCancel = {}
            cancelText = "Cancel the whole order"
        }
        assertEquals(context.px(widthDp), screen.width)
        val panel = screen.actions
        buttons(screen).forEach { button ->
            assertTrue(button.left >= panel.paddingLeft)
            assertTrue(button.right <= panel.width - panel.paddingRight)
            val label = button.descendants<TextView>().single()
            val icon = button.descendants<ImageView>().first { it.visibility == View.VISIBLE }
            assertEquals(1, label.lineCount)
            assertEquals("${button.text}", icon.right + context.px(8), label.left)
            assertTrue("${button.text}", icon.left >= button.paddingLeft)
            assertTrue("${button.text}", label.right <= button.width - button.paddingRight)
            val before = icon.left - button.paddingLeft
            val after = button.width - button.paddingRight - label.right
            assertTrue("${button.text}: $before vs $after", kotlin.math.abs(before - after) <= 1)
        }
        val cancel = screen.cancelButton.descendants<TextView>().single()
        assertTrue(cancel.layout.getEllipsisCount(0) > 0)
    }

    @Test
    fun `every button gives its handler the order`() {
        val screen = shown {
            onRepeat = { taps += "repeat ${it.id}" }
            onReturn = { taps += "return ${it.id}" }
            onCancel = { taps += "cancel ${it.id}" }
        }
        buttons(screen).forEach { it.performClick() }
        assertEquals(listOf<Any>("repeat ord-345", "return ord-345", "cancel ord-345"), taps)
    }

    @Test
    fun `without an order — no header, products, totals or buttons`() {
        val screen = shown(order = null) { onRepeat = {} }
        assertEquals(View.GONE, screen.header.visibility)
        assertEquals(View.GONE, screen.products.visibility)
        assertEquals(View.GONE, screen.totals.visibility)
        assertEquals(View.GONE, screen.actions.visibility)
    }

    @Test
    fun `the content scrolls and makes room for the panel`() {
        val screen = shown { onRepeat = {} }
        val scroll = screen.descendants<ScrollView>().single()
        assertTrue(scroll.isFillViewport)
        assertEquals(screen.actions.height, scroll.paddingBottom)
        assertTrue(screen.actions.height > 0)
        assertEquals(Gravity.BOTTOM, (screen.actions.layoutParams as FrameLayout.LayoutParams).gravity)

        screen.onRepeat = null
        idle()
        assertEquals(0, scroll.paddingBottom)
    }

    // --- Screen code for popups v3 ------------------------------------------------------------------

    @Test
    fun `every showing reports the screen code, a code of the host or none`() {
        val screen = shown()
        assertEquals(listOf("order"), screens)
        val parent = screen.parent as View
        parent.visibility = View.GONE
        parent.visibility = View.VISIBLE
        assertEquals(listOf("order", "order"), screens)

        screens.clear()
        shown { screenName = "order-details" }
        assertEquals(listOf("order-details"), screens)
        screens.clear()
        shown { screenName = null }
        assertTrue(screens.isEmpty())
    }

    @Test
    fun `without an SDK the screen works and reports nothing`() {
        val screen = shown(attach = false) { onRepeat = { taps += "repeat" } }
        buttons(screen).first().performClick()
        assertEquals(listOf<Any>("repeat"), taps)
        assertTrue(screens.isEmpty())
    }

    // --- Helpers ------------------------------------------------------------------------------------

    private fun mockSdk(screens: MutableList<String>): SDK {
        val popups = mockk<PopupsV3>(relaxed = true)
        every { popups.screenOpened(any()) } answers { screens += firstArg<String>() }
        val sdk = mockk<SDK>(relaxed = true)
        every { sdk.popups } returns popups
        every { sdk.handedToApp() } returns sdk
        return sdk
    }

    private fun shown(
        attach: Boolean = true,
        order: PersonalizationOrder? = this.order,
        configure: PersonalizationOrderScreen.() -> Unit = {}
    ): PersonalizationOrderScreen {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val screen = PersonalizationOrderScreen(activity).apply {
            imageLoader = { _, _ -> }
            this.order = order
            configure()
            if (attach) attach(sdk)
        }
        activity.setContentView(FrameLayout(activity).apply {
            addView(screen, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        })
        idle()
        return screen
    }

    private fun buttons(screen: PersonalizationOrderScreen): List<PersonalizationButton> =
        listOf(screen.repeatButton, screen.returnButton, screen.cancelButton)

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
}
