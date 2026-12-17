package com.personalization.ui.widgets

import android.app.Activity
import android.content.Context
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import com.personalization.R
import com.personalization.SDK
import com.personalization.SdkRegistry
import com.personalization.popups.PopupsV3
import com.personalization.ui.components.PersonalizationButton
import com.personalization.ui.components.PersonalizationOrderCard
import com.personalization.ui.components.PersonalizationOrderProduct
import com.personalization.ui.components.assertText
import com.personalization.ui.components.descendants
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The orders list on mocks: the tabs and which orders go where, the default tab, an empty tab, no orders at all,
 * the first load with its error and Retry, a load on every showing that keeps the list, a failed refresh that keeps
 * it too, the taps, the card button only with its handler, the quantity, and the screen code for popups v3.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PersonalizationOrdersScreenTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var sdk: SDK

    private val screens = mutableListOf<String>()
    private val taps = mutableListOf<String>()
    private val errors = mutableListOf<Throwable>()

    /** Answers of the host's loader, one per call, released by the test. */
    private val answers = mutableListOf<CompletableDeferred<List<PersonalizationOrder>>>()
    private val loader: suspend () -> List<PersonalizationOrder> = {
        CompletableDeferred<List<PersonalizationOrder>>().also { answers += it }.await()
    }

    private val assembling = order("1", "Being assembled", delivery = "Courier", items = 4, actionText = "Rate products")
    private val expected = order("2", "Expected on October 7", delivery = "Pickup point", items = 1)
    private val received = order("3", "Received on September 30", finished = true, status = PersonalizationOrderCard.Status.SUCCESS)
    private val cancelled = order("4", "Cancelled on September 3", finished = true, status = PersonalizationOrderCard.Status.DANGER)

    @Before
    fun setUp() {
        SdkRegistry.reset()
        sdk = mockSdk(screens)
    }

    @After
    fun tearDown() = SdkRegistry.reset()

    // --- Tabs ---------------------------------------------------------------------------------------

    @Test
    fun `the tabs split the orders by finished, in the host's order`() {
        val screen = loaded(listOf(received, assembling, cancelled, expected))

        assertEquals(View.VISIBLE, screen.tabs.visibility)
        assertEquals(listOf("Current", "Finished"), screen.tabs.texts.map { it.toString() })
        assertEquals(PersonalizationOrdersScreen.Tab.CURRENT, screen.tab)
        assertEquals(listOf("Being assembled", "Expected on October 7"), titles(screen))

        tapTab(screen, 1)
        assertEquals(PersonalizationOrdersScreen.Tab.FINISHED, screen.tab)
        assertEquals(1, screen.tabs.selectedIndex)
        assertEquals(listOf("Received on September 30", "Cancelled on September 3"), titles(screen))
        assertEquals(listOf(received, assembling, cancelled, expected), screen.orders)
    }

    @Test
    fun `a card shows the order — status, delivery, colour and products`() {
        val screen = loaded(listOf(assembling, received))
        val card = cards(screen).single()
        assertEquals("Being assembled", card.title.toString())
        assertEquals("Courier", card.delivery.toString())
        assertEquals(PersonalizationOrderCard.Status.INFO, card.status)
        assertEquals(
            listOf(
                PersonalizationOrderCard.Product("100 ₽", "https://shop.test/1-0.jpg", "1 pc"),
                PersonalizationOrderCard.Product("101 ₽", "https://shop.test/1-1.jpg", "2 pcs"),
                PersonalizationOrderCard.Product("102 ₽", "https://shop.test/1-2.jpg", "3 pcs"),
                PersonalizationOrderCard.Product("103 ₽", "https://shop.test/1-3.jpg", "4 pcs")
            ),
            card.products
        )
    }

    @Test
    fun `the quantity — 1 pc and N pcs by default, the host's text, none for zero and less`() {
        val asked = mutableListOf<Int>()
        val screen = loaded(listOf(assembling.copy(items = listOf(item("a", 1), item("b", 2), item("x", 0), item("y", -1)))))
        assertEquals(listOf("1 pc", "2 pcs", null, null), cards(screen).single().products.map { it.quantityText?.toString() })

        screen.quantityText = { quantity -> asked += quantity; "$quantity шт." }
        assertEquals(listOf("1 шт.", "2 шт.", null, null), cards(screen).single().products.map { it.quantityText?.toString() })
        assertEquals(listOf(1, 2), asked)

        screen.quantityText = PersonalizationOrdersScreen.DEFAULT_QUANTITY_TEXT
        assertEquals(listOf("1 pc", "2 pcs", null, null), cards(screen).single().products.map { it.quantityText?.toString() })
    }

    @Test
    fun `the default tab is Current, Finished when only finished orders are there`() {
        assertEquals(PersonalizationOrdersScreen.Tab.CURRENT, loaded(listOf(received, expected)).tab)
        assertEquals(PersonalizationOrdersScreen.Tab.FINISHED, loaded(listOf(received, cancelled)).tab)
        val onlyFinished = loaded(listOf(received))
        assertEquals(1, onlyFinished.tabs.selectedIndex)
        assertEquals(listOf("Received on September 30"), titles(onlyFinished))
    }

    @Test
    fun `a new list follows the default rule until a tab is picked, then keeps the pick`() {
        val screen = loaded(listOf(received))
        assertEquals(PersonalizationOrdersScreen.Tab.FINISHED, screen.tab)

        showAgain(screen)
        answer(listOf(expected, received))
        assertEquals(PersonalizationOrdersScreen.Tab.CURRENT, screen.tab)

        tapTab(screen, 1)
        showAgain(screen)
        answer(listOf(expected, received))
        assertEquals(PersonalizationOrdersScreen.Tab.FINISHED, screen.tab)
        assertEquals(listOf("Received on September 30"), titles(screen))
    }

    @Test
    fun `an empty tab says so in the middle, the other tab has the orders`() {
        val screen = loaded(listOf(assembling))
        assertEquals(View.GONE, screen.tabEmpty.visibility)

        tapTab(screen, 1)
        assertTrue(cards(screen).isEmpty())
        assertEquals(View.VISIBLE, screen.tabEmpty.visibility)
        assertTrue(screen.tabEmpty.isVisibleOnScreen())
        assertEquals("No finished orders", screen.tabEmpty.text.toString())
        assertEquals(View.VISIBLE, screen.tabs.visibility)
        // A short text alone: 18 over 28, Text/Hint, no icon and no button.
        screen.tabEmpty.assertText(18, 28, R.color.personalization_text_hint)
        assertEquals(android.view.Gravity.CENTER, screen.tabEmpty.gravity)
        assertFalse(screen.emptyState.isVisibleOnScreen())
        assertTrue(screen.status.descendants<PersonalizationButton>().none { it.isVisibleOnScreen() })

        val finishedOnly = loaded(listOf(received)) { noCurrentText = "Nothing on its way" }
        tapTab(finishedOnly, 0)
        assertEquals("Nothing on its way", finishedOnly.tabEmpty.text.toString())
    }

    // --- No orders ----------------------------------------------------------------------------------

    @Test
    fun `no orders at all — the state without tabs, the button only with its handler`() {
        val screen = loaded(emptyList())
        assertEquals(View.GONE, screen.tabs.visibility)
        assertTrue(screen.emptyState.isVisibleOnScreen())
        assertEquals(View.GONE, screen.tabEmpty.visibility)
        assertEquals("You haven't ordered anything yet.", screen.emptyState.message.toString())
        assertNull(screen.emptyState.actionText)
        assertEquals(R.drawable.personalization_ic_bags, screen.emptyState.icon)

        screen.onStartShopping = { taps += "start" }
        assertEquals("Place an order", screen.emptyState.actionText.toString())
        screen.emptyState.descendants<PersonalizationButton>().single().performClick()
        assertEquals(listOf("start"), taps)

        screen.startShoppingText = "Go shopping"
        screen.emptyText = "Nothing yet"
        assertEquals("Go shopping", screen.emptyState.actionText.toString())
        assertEquals("Nothing yet", screen.emptyState.message.toString())
        screen.emptyText = null
        assertEquals("You haven't ordered anything yet.", screen.emptyState.message.toString())
    }

    @Test
    fun `without a loader nothing is loaded — the loader of the kit, not no orders, and the first real load fails with Retry`() {
        val screen = shown(loader = null) { onStartShopping = {} }
        assertTrue(screen.loaderView.isVisibleOnScreen())
        assertEquals(View.GONE, screen.emptyState.visibility)
        assertEquals(View.GONE, screen.errorView.visibility)
        assertTrue(screen.orders.isEmpty())
        showAgain(screen)
        screen.reload()
        assertTrue(screen.loaderView.isVisibleOnScreen())
        assertEquals(View.GONE, screen.emptyState.visibility)
        assertTrue(answers.isEmpty())

        screen.loader = loader
        assertEquals(1, answers.size)
        assertTrue(screen.loaderView.isVisibleOnScreen())
        fail(IllegalStateException("offline"))
        assertTrue("the first real load fails as a first load", screen.errorView.isVisibleOnScreen())
        assertTrue(screen.retryButton.isEnabled)
        assertEquals(View.GONE, screen.emptyState.visibility)
        assertError(IllegalStateException::class.java, "offline")

        screen.retryButton.performClick()
        answer(emptyList())
        assertTrue("an answer of the loader is what says no orders", screen.emptyState.isVisibleOnScreen())
    }

    // --- Loading ------------------------------------------------------------------------------------

    @Test
    fun `a loader set after the screen is shown loads at once`() {
        val screen = shown(loader = null) { onStartShopping = {} }
        assertTrue(screen.isShown)
        assertTrue(answers.isEmpty())

        screen.loader = loader
        assertEquals(1, answers.size)
        answer(listOf(assembling))
        assertEquals(listOf(assembling), screen.orders)
        assertEquals(listOf("Being assembled"), titles(screen))
    }

    @Test
    fun `the first load shows the loader, its error the error with Retry, Retry loads again`() {
        val screen = shown()
        assertEquals(1, answers.size)
        assertTrue(screen.loaderView.isVisibleOnScreen())
        assertEquals(View.GONE, screen.errorView.visibility)
        assertEquals(View.GONE, screen.emptyState.visibility)
        assertEquals(View.GONE, screen.tabs.visibility)

        fail(IllegalStateException("offline"))
        assertError(IllegalStateException::class.java, "offline")
        assertTrue(screen.errorView.isVisibleOnScreen())
        assertEquals(View.GONE, screen.loaderView.visibility)
        assertEquals(View.GONE, screen.emptyState.visibility)
        assertEquals(listOf("Could not load the orders.", "Retry"), screen.errorView.shownTexts())

        screen.retryButton.performClick()
        assertEquals(2, answers.size)
        assertTrue(screen.loaderView.isVisibleOnScreen())
        assertEquals(View.GONE, screen.errorView.visibility)
        assertFalse(screen.retryButton.isEnabled)

        answer(listOf(assembling))
        assertEquals(listOf("Being assembled"), titles(screen))
        assertEquals(View.GONE, screen.errorView.visibility)
        assertEquals(View.GONE, screen.loaderView.visibility)
    }

    @Test
    fun `showing again after a failed first load is the loader, as Retry, not the error with a dead Retry`() {
        val screen = shown()
        fail(IllegalStateException("offline"))
        assertTrue(screen.errorView.isVisibleOnScreen())

        showAgain(screen)
        assertEquals(2, answers.size)
        assertTrue(screen.loaderView.isVisibleOnScreen())
        assertEquals(View.GONE, screen.errorView.visibility)

        fail(IllegalStateException("still offline"))
        assertTrue(screen.errorView.isVisibleOnScreen())
        assertTrue(screen.retryButton.isEnabled)

        val host = screen.parent as ViewGroup
        host.removeView(screen)
        host.addView(screen)
        idle()
        assertEquals(3, answers.size)
        assertTrue(screen.loaderView.isVisibleOnScreen())
        answer(listOf(assembling))
        assertEquals(listOf("Being assembled"), titles(screen))
    }

    @Test
    fun `the error texts of the host, empty ones fall back`() {
        val screen = shown {
            errorText = "No orders today"
            retryText = "Again"
        }
        fail(RuntimeException())
        assertEquals(listOf("No orders today", "Again"), screen.errorView.shownTexts())
        screen.errorText = ""
        screen.retryText = null
        assertEquals(listOf("Could not load the orders.", "Retry"), screen.errorView.shownTexts())
    }

    @Test
    fun `every showing loads again and the list stays while it does`() {
        val screen = loaded(listOf(assembling))
        showAgain(screen)
        assertEquals(2, answers.size)
        assertTrue(screen.loading)
        assertEquals(listOf("Being assembled"), titles(screen))
        assertEquals(View.GONE, screen.loaderView.visibility)

        answer(listOf(assembling.copy(statusText = "Expected on October 9"), received))
        assertEquals(listOf("Expected on October 9"), titles(screen))
        assertFalse(screen.loading)
    }

    @Test
    fun `a failed refresh keeps the list and only tells the host`() {
        val screen = loaded(listOf(assembling))
        showAgain(screen)
        fail(RuntimeException("timeout"))

        assertError(RuntimeException::class.java, "timeout")
        assertEquals(listOf("Being assembled"), titles(screen))
        assertEquals(View.GONE, screen.errorView.visibility)
        assertEquals(View.GONE, screen.status.visibility)
    }

    @Test
    fun `a showing while a load is on its way does not start another`() {
        val screen = shown()
        showAgain(screen)
        screen.reload()
        assertEquals(1, answers.size)
        answer(listOf(assembling))
        screen.reload()
        assertEquals(2, answers.size)
    }

    @Test
    fun `a new loader on a shown screen with a list waits for the next showing, the list stays`() {
        val screen = loaded(listOf(assembling))
        val calls = mutableListOf<String>()
        screen.loader = { calls += "fresh"; listOf(received) }
        assertTrue(calls.isEmpty())
        assertEquals(listOf(assembling), screen.orders)
        assertFalse(screen.loading)

        showAgain(screen)
        assertEquals(listOf("fresh"), calls)
        assertEquals(listOf(received), screen.orders)

        screen.loader = null
        assertEquals("null loads nothing and keeps the list", listOf(received), screen.orders)
        assertTrue(screen.cards.isVisibleOnScreen())
        showAgain(screen)
        assertEquals(listOf(received), screen.orders)
    }

    @Test
    fun `a loader set anew on every binding loads once per showing, no loop of requests`() {
        var calls = 0
        lateinit var screen: PersonalizationOrdersScreen
        // As a host on Compose: every update gives a new lambda, and the loader changes the host's state. A loop
        // is cut at 10 calls so that it fails instead of running forever.
        fun bind() {
            screen.loader = {
                calls++
                if (calls < 10) bind()
                listOf(assembling)
            }
        }
        screen = shown(loader = null)
        bind()
        idle()
        assertEquals(1, calls)
        assertEquals(listOf(assembling), screen.orders)
        repeat(3) { bind() }
        idle()
        assertEquals(1, calls)

        showAgain(screen)
        assertEquals(2, calls)
    }

    @Test
    fun `a new loader while the first load is on its way starts no second one, the next showing asks it`() {
        val screen = shown()
        val old = answers.single()
        val fresh = mutableListOf<String>()
        screen.loader = { fresh += "fresh"; listOf(assembling) }
        assertTrue(fresh.isEmpty())
        assertTrue(screen.loading)
        assertTrue(screen.loaderView.isVisibleOnScreen())

        old.complete(listOf(received))
        idle()
        assertEquals(listOf(received), screen.orders)
        showAgain(screen)
        assertEquals(listOf("fresh"), fresh)
        assertEquals(listOf(assembling), screen.orders)
    }

    @Test
    fun `leaving the window drops the answer on its way, the next showing loads again`() {
        val screen = shown()
        val host = screen.parent as ViewGroup
        host.removeView(screen)
        answers.single().complete(listOf(assembling))
        idle()
        assertTrue(screen.orders.isEmpty())

        host.addView(screen)
        idle()
        assertEquals(2, answers.size)
        answer(listOf(assembling))
        assertEquals(listOf(assembling), screen.orders)
    }

    // --- Taps ---------------------------------------------------------------------------------------

    @Test
    fun `a tap on a card, on a product and on the card's button`() {
        val clicked = mutableListOf<Any>()
        val screen = loaded(listOf(assembling, expected)) {
            onOrderClick = { clicked += it }
            onProductClick = { order, item -> clicked += order.id to item.id }
            onOrderAction = { clicked += "action ${it.id}" }
        }
        val (first, second) = cards(screen)
        second.performClick()
        first.descendants<PersonalizationOrderProduct>()[2].performClick()
        button(first)?.performClick()

        assertEquals(listOf(expected, "1" to "1-2", "action 1"), clicked)
        assertNull("the order without an action text has no button", button(second))
    }

    @Test
    fun `an action text without its handler — no button, and nothing is clickable without handlers`() {
        val screen = loaded(listOf(assembling))
        val card = cards(screen).single()
        assertNull(button(card))
        assertNull(card.onAction)
        assertFalse(card.isClickable)
        assertTrue(card.descendants<PersonalizationOrderProduct>().none { it.isClickable })

        screen.onOrderAction = { taps += "rate" }
        val rebuilt = cards(screen).single()
        button(rebuilt)?.performClick()
        assertEquals(listOf("rate"), taps)
        assertEquals("Rate products", button(rebuilt)?.text.toString())
    }

    @Test
    fun `back only with its handler`() {
        val screen = loaded(listOf(assembling))
        assertFalse(screen.title.showBack)
        screen.onBack = { taps += "back" }
        assertTrue(screen.title.showBack)
        screen.title.onBack?.invoke()
        assertEquals(listOf("back"), taps)
        assertEquals("Orders", screen.title.text.toString())
    }

    // --- Screen code for popups v3 ------------------------------------------------------------------

    @Test
    fun `every showing reports the screen code`() {
        val screen = shown()
        assertEquals(listOf("orders"), screens)
        showAgain(screen)
        assertEquals(listOf("orders", "orders"), screens)
    }

    @Test
    fun `a screen code of the host, or none`() {
        shown { screenName = "my-orders" }
        assertEquals(listOf("my-orders"), screens)
        screens.clear()
        shown { screenName = null }
        assertTrue(screens.isEmpty())
    }

    @Test
    fun `without an SDK the screen loads and works and reports nothing`() {
        val screen = shown(attach = false)
        answer(listOf(assembling))
        assertEquals(listOf("Being assembled"), titles(screen))
        assertTrue(screens.isEmpty())
    }

    @Test
    fun `the shop's instance found later reports the code of the showing`() {
        val screen = shown(attach = false) { shopId = "shop-a" }
        assertTrue(screens.isEmpty())
        SdkRegistry.register("shop-a", sdk)
        idle()
        assertEquals(listOf("orders"), screens)
        assertTrue(screen.isAttachedToWindow)
    }

    @Test
    fun `a screen not on screen neither loads nor reports`() {
        PersonalizationOrdersScreen(context).apply {
            dispatcher = Dispatchers.Unconfined
            loader = this@PersonalizationOrdersScreenTest.loader
            attach(sdk)
        }
        assertTrue(answers.isEmpty())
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

    private fun item(id: String, quantity: Int, index: Int = 0) =
        PersonalizationOrderItem(id = id, price = "${100 + index} ₽", name = "Product $id", imageUrl = "https://shop.test/$id.jpg", quantity = quantity)

    private fun order(
        id: String,
        statusText: String,
        delivery: String? = null,
        items: Int = 2,
        finished: Boolean = false,
        status: PersonalizationOrderCard.Status = PersonalizationOrderCard.Status.INFO,
        actionText: String? = null
    ) = PersonalizationOrder(
        id = id,
        statusText = statusText,
        delivery = delivery,
        status = status,
        finished = finished,
        items = (0 until items).map { index -> item("$id-$index", index + 1, index) },
        actionText = actionText
    )

    /** The screen in an activity's window, its loader answering by hand; attached to [sdk] unless [attach] is false. */
    private fun shown(
        attach: Boolean = true,
        loader: (suspend () -> List<PersonalizationOrder>)? = this.loader,
        configure: PersonalizationOrdersScreen.() -> Unit = {}
    ): PersonalizationOrdersScreen {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val screen = PersonalizationOrdersScreen(activity).apply {
            dispatcher = Dispatchers.Unconfined
            imageLoader = { _, _ -> }
            onError = { errors += it }
            this.loader = loader
            configure()
            if (attach) attach(sdk)
        }
        activity.setContentView(FrameLayout(activity).apply {
            addView(screen, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        })
        idle()
        return screen
    }

    /** Shown, its first load answered with [orders]. */
    private fun loaded(
        orders: List<PersonalizationOrder>,
        configure: PersonalizationOrdersScreen.() -> Unit = {}
    ): PersonalizationOrdersScreen = shown(configure = configure).also { answer(orders) }

    private fun answer(orders: List<PersonalizationOrder>) {
        answers.last().complete(orders)
        idle()
    }

    private fun fail(error: Throwable) {
        answers.last().completeExceptionally(error)
        idle()
    }

    /** Hidden and shown again: a new showing. */
    private fun showAgain(screen: PersonalizationOrdersScreen) {
        val parent = screen.parent as View
        parent.visibility = View.GONE
        parent.visibility = View.VISIBLE
        idle()
    }

    private fun tapTab(screen: PersonalizationOrdersScreen, index: Int) {
        (screen.tabs.getChildAt(index)).performClick()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /**
     * The one error the host got. Not the same instance: with assertions on, coroutines recover the stack trace of
     * an exception by copying it.
     */
    private fun assertError(type: Class<out Throwable>, message: String) {
        val error = errors.single()
        assertEquals(type, error.javaClass)
        assertEquals(message, error.message)
    }

    private fun cards(screen: PersonalizationOrdersScreen): List<PersonalizationOrderCard> =
        (0 until screen.cards.childCount).map { screen.cards.getChildAt(it) as PersonalizationOrderCard }
            .filter { screen.cards.visibility == View.VISIBLE }

    private fun titles(screen: PersonalizationOrdersScreen): List<String> = cards(screen).map { it.title.toString() }

    /** The card's button when it shows. */
    private fun button(card: PersonalizationOrderCard): PersonalizationButton? =
        card.descendants<PersonalizationButton>().singleOrNull { it.visibility == View.VISIBLE }

    private fun View.isVisibleOnScreen(): Boolean {
        var current: View? = this
        while (current != null) {
            if (current.visibility != View.VISIBLE) return false
            current = current.parent as? View
        }
        return true
    }

    private fun View.shownTexts(): List<String> =
        descendants<android.widget.TextView>().filter { it.isVisibleOnScreen() && it.text.isNotEmpty() }.map { it.text.toString() }
}
