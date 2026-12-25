package com.personalization.demo.shop

import android.app.Activity
import android.content.Context
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.core.view.children
import com.personalization.ui.components.PersonalizationMenuItem
import com.personalization.ui.widgets.PersonalizationReviewForm
import com.personalization.ui.widgets.PersonalizationReviewSubmitResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/**
 * The shop's reviews screens in a stack of their own on the stub: the form gets the waiting products, has no photos,
 * closes with the last of them; the list follows a review whose form has gone; both leave with their customer.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ShopReviewScreensTest {

    private val context: Context = RuntimeEnvironment.getApplication()
    private val phone = "79123456789"

    /** The stub whose sending the test holds. */
    private class HeldSource(private val stub: DemoReviewsSource) : ReviewsSource by stub {
        var gate: CompletableDeferred<Unit>? = null
        var failing = false

        /** The lists asked from now on do not come. */
        var silent = false

        /** The orders instead of the stub's; they wait for [ordersGate]. */
        var ordered: OrderedProducts? = null
        var ordersGate: CompletableDeferred<Unit>? = null
        override suspend fun products(customer: String): OrderedProducts {
            if (failing) throw InboxError("HTTP 500")
            ordersGate?.await()
            return ordered ?: stub.products(customer)
        }

        override suspend fun reviews(customer: String): List<ShopReview> {
            if (failing) throw InboxError("HTTP 500")
            if (silent) awaitCancellation()
            return stub.reviews(customer)
        }

        override suspend fun create(customer: String, product: OrderedProduct, rating: Int, comment: String?) {
            gate?.await()
            stub.create(customer, product, rating, comment)
        }
    }

    private class Plain(context: Context) : ShopScreen {
        override val view = FrameLayout(context)
    }

    private inner class Shop(failing: Boolean = false) : AccountHost {
        override val context: Context = this@ShopReviewScreensTest.context
        override val shopId = "shop-1"
        override val session = ShopSession(MemoryStorage()).apply { signIn(phone) }
        val source = HeldSource(DemoReviewsSource(MemoryStorage(), shopId, delayMs = 0)).also { it.failing = failing }
        override val reviews = ShopReviews(source, products = { null })
        override val inbox = ShopInbox(DemoInboxSource(delayMs = 0), InboxReads(MemoryStorage(), shopId))
        override val auth = ShopAuth(session, object : ShopProfile {
            override fun set(phone: String?, email: String?, firstName: String?, lastName: String?) = Unit
            override suspend fun save(phone: String?, email: String?, firstName: String?, lastName: String?) = true
        })
        val window = FrameLayout(context)
        val screens = mutableListOf<ShopScreen>()
        val stack = ShopNavigator(window, { route, _ ->
            when (route) {
                ShopRoute.Reviews -> ShopReviewsList(this)
                ShopRoute.NewReview -> ShopNewReview(this)
                ShopRoute.Account -> ShopAccount(this)
                else -> Plain(context)
            }.also { screens += it }
        })
        val list get() = screens.filterIsInstance<ShopReviewsList>().last().screen
        val form get() = screens.filterIsInstance<ShopNewReview>().last().screen

        init {
            Robolectric.buildActivity(Activity::class.java).setup().get().setContentView(window)
            stack.push(ShopRoute.Home)
            stack.push(ShopRoute.Account)
        }

        override fun open(route: ShopRoute) {
            stack.push(route)
            idle()
        }

        override fun close() {
            stack.pop()
        }

        override fun remove(screen: ShopScreen) = stack.remove(screen)
        override fun home() = stack.home()
    }

    /** The number of the list's "Waiting for your reviews"; `null` — there is no such row. */
    private fun Shop.waitingRow(): String? = list.descendants().filterIsInstance<PersonalizationMenuItem>().single()
        .takeIf { row -> generateSequence<View>(row) { it.parent as? View }.takeWhile { it !== list }.all { it.visibility == View.VISIBLE } }
        ?.badge?.toString()

    private fun View.descendants(): List<View> = listOf(this) + ((this as? ViewGroup)?.children?.flatMap { it.descendants() }?.toList().orEmpty())

    private fun idle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))

    private fun Shop.send() = runBlocking {
        form.submit!!.invoke(form.items.first(), PersonalizationReviewForm(5))
    }

    @Test
    fun `the list with its waiting row, the form with the products it had loaded, and no photos`() {
        val shop = Shop()
        shop.open(ShopRoute.Reviews)
        assertEquals(10, shop.list.reviews.size)
        shop.list.onWaitingClick!!.invoke()
        idle()
        assertEquals(ShopRoute.NewReview, shop.stack.top)
        assertEquals(3, shop.form.items.size)
        assertNull("the API takes no photos", shop.form.onAddPhotos)
        assertNull("the stub's products are not in the shop", shop.list.onProductClick)
    }

    @Test
    fun `a restored form loads its products itself, when they do not come it closes`() {
        val shop = Shop(failing = true)
        shop.source.failing = false
        assertNull("nothing loaded yet", shop.reviews.knownWaiting(shop.session.user!!.customer))
        shop.open(ShopRoute.NewReview)
        assertEquals(3, shop.form.items.size)
        val failing = Shop(failing = true)
        failing.open(ShopRoute.NewReview)
        idle()
        assertEquals(ShopRoute.Account, failing.stack.top)
    }

    @Test
    fun `all reviewed, the form closes and the list shows the new ones`() {
        val shop = Shop()
        shop.open(ShopRoute.Reviews)
        shop.open(ShopRoute.NewReview)
        repeat(3) { assertEquals(PersonalizationReviewSubmitResult.Ok, shop.send()) }
        shop.form.onFinished!!.invoke()
        idle()
        assertEquals(ShopRoute.Reviews, shop.stack.top)
        assertEquals(List(3) { "On moderation" }, shop.list.reviews.take(3).map { it.statusText })
        assertTrue(shop.list.reviews.take(3).all { it.id.startsWith("sent-") })
    }

    @Test
    fun `a review whose form has gone is in the list at once`() {
        val shop = Shop()
        shop.open(ShopRoute.Reviews)
        shop.open(ShopRoute.NewReview)
        val form = shop.form
        val gate = CompletableDeferred<Unit>().also { shop.source.gate = it }
        CoroutineScope(Dispatchers.Unconfined).launch { form.submit!!.invoke(form.items.first(), PersonalizationReviewForm(5)) }
        shop.close()
        idle()
        assertEquals("demo-12", shop.list.reviews.first().id)
        gate.complete(Unit)
        idle()
        assertTrue(shop.list.reviews.first().id.startsWith("sent-"))
        assertEquals("2", shop.waitingRow())
    }

    @Test
    fun `the same while the list itself is still on its way`() {
        val shop = Shop()
        shop.open(ShopRoute.Reviews)
        shop.open(ShopRoute.NewReview)
        val form = shop.form
        val gate = CompletableDeferred<Unit>().also { shop.source.gate = it }
        CoroutineScope(Dispatchers.Unconfined).launch { form.submit!!.invoke(form.items.first(), PersonalizationReviewForm(5)) }
        shop.source.silent = true
        shop.close()
        idle()
        assertEquals("demo-12", shop.list.reviews.first().id)
        gate.complete(Unit)
        idle()
        assertTrue(shop.list.reviews.first().id.startsWith("sent-"))
        assertEquals("2", shop.waitingRow())
    }

    @Test
    fun `Account's number follows a review whose form has gone, though the source is silent`() {
        listOf(null to 2, InboxError("HTTP 500") to 3).forEach { (failure, number) ->
            val shop = Shop()
            shop.open(ShopRoute.NewReview)
            val account = shop.screens.filterIsInstance<ShopAccount>().single().screen
            val form = shop.form
            val gate = CompletableDeferred<Unit>().also { shop.source.gate = it }
            CoroutineScope(Dispatchers.Unconfined).launch {
                try {
                    form.submit!!.invoke(form.items.first(), PersonalizationReviewForm(5))
                } catch (_: InboxError) {
                }
            }
            shop.close()
            idle()
            assertEquals("on its way it does not wait", 2, account.reviewsBadge)
            shop.source.silent = true
            if (failure == null) gate.complete(Unit) else gate.completeExceptionally(failure)
            idle()
            assertEquals(number, account.reviewsBadge)
        }
    }

    @Test
    fun `back while a review is on its way — it does not wait, a failure brings it back to the row and to the new form`() {
        val shop = Shop()
        shop.open(ShopRoute.Reviews)
        shop.open(ShopRoute.NewReview)
        val form = shop.form
        val gate = CompletableDeferred<Unit>().also { shop.source.gate = it }
        val sent = form.items.first()
        CoroutineScope(Dispatchers.Unconfined).launch {
            try {
                form.submit!!.invoke(sent, PersonalizationReviewForm(5))
            } catch (_: InboxError) {
            }
        }
        shop.source.silent = true
        shop.close()
        idle()
        assertEquals("2", shop.waitingRow())
        shop.open(ShopRoute.NewReview)
        assertEquals(2, shop.form.items.size)
        gate.completeExceptionally(InboxError("HTTP 500"))
        idle()
        assertEquals(3, shop.form.items.size)
        assertEquals("what is shown stays", shop.form.items.take(2), shop.form.items.filter { it.id != sent.id })
        shop.close()
        idle()
        assertEquals("3", shop.waitingRow())
    }

    @Test
    fun `the server's orders fail under an open form — the products stay in it`() {
        val shop = Shop()
        shop.open(ShopRoute.Reviews)
        shop.open(ShopRoute.NewReview)
        shop.source.ordered = OrderedProducts(DEMO_ORDERED.take(1), complete = false)
        runBlocking { assertEquals(3, shop.reviews.waitingCount(shop.session.user!!.customer)) }
        assertEquals(PersonalizationReviewSubmitResult.Ok, shop.send())
        idle()
        assertEquals(ShopRoute.NewReview, shop.stack.top)
        assertEquals(2, shop.form.items.size)
    }

    @Test
    fun `hanging orders — the reviews in 5 s, the row when they come`() {
        val shop = Shop(failing = true)
        shop.source.failing = false
        val gate = CompletableDeferred<Unit>().also { shop.source.ordersGate = it }
        shop.open(ShopRoute.Reviews)
        assertTrue(shop.list.reviews.isEmpty())
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(5))
        assertEquals(10, shop.list.reviews.size)
        assertNull(shop.waitingRow())
        gate.complete(Unit)
        idle()
        assertEquals("3", shop.waitingRow())
    }

    @Test
    fun `after a sending the list shows it without waiting for the source`() {
        val shop = Shop()
        shop.open(ShopRoute.Reviews)
        shop.open(ShopRoute.NewReview)
        shop.send()
        shop.source.silent = true
        shop.close()
        idle()
        assertTrue(shop.list.reviews.first().id.startsWith("sent-"))
        assertEquals("2", shop.waitingRow())
    }

    @Test
    fun `a tap on the waiting row when none waits any more opens no form, the row goes`() {
        val shop = Shop()
        shop.open(ShopRoute.Reviews)
        val customer = shop.session.user!!.customer
        // The form's answers come while the list is being loaded: its row is of the former number.
        runBlocking { shop.reviews.knownWaiting(customer)!!.forEach { shop.reviews.submit(customer, it.id, PersonalizationReviewForm(5)) } }
        shop.list.onWaitingClick!!.invoke()
        idle()
        assertEquals(ShopRoute.Reviews, shop.stack.top)
        assertNull(shop.waitingRow())
    }

    @Test
    fun `a form with none left waiting closes itself — opened so, or the last one sent from an earlier form`() {
        val opened = Shop()
        opened.open(ShopRoute.Reviews)
        opened.open(ShopRoute.NewReview)
        repeat(3) { opened.send() }
        idle()
        opened.stack.home()
        opened.open(ShopRoute.Account)
        opened.open(ShopRoute.NewReview)
        idle()
        assertEquals(ShopRoute.Account, opened.stack.top)

        val shop = Shop()
        shop.open(ShopRoute.Reviews)
        shop.open(ShopRoute.NewReview)
        val customer = shop.session.user!!.customer
        val (first, second, last) = shop.form.items.map { it.id }
        runBlocking { listOf(first, second).forEach { shop.reviews.submit(customer, it, PersonalizationReviewForm(5)) } }
        idle()
        assertEquals(listOf(last), shop.form.items.map { it.id })
        assertEquals(ShopRoute.NewReview, shop.stack.top)
        runBlocking { shop.reviews.submit(customer, last, PersonalizationReviewForm(5)) }
        idle()
        assertEquals(ShopRoute.Reviews, shop.stack.top)
    }

    @Test
    fun `signed out or another customer — both leave the stack from under a second Account`() {
        listOf<(ShopSession) -> Unit>({ it.logout() }, { it.signIn("70000000000") }).forEach { leave ->
            val shop = Shop()
            listOf(ShopRoute.Reviews, ShopRoute.NewReview, ShopRoute.Account).forEach(shop::open)
            assertEquals(5, shop.window.childCount)
            leave(shop.session)
            idle()
            assertEquals(3, shop.window.childCount)
            assertTrue(shop.stack.pop())
            assertEquals(ShopRoute.Account, shop.stack.top)
        }
    }
}
