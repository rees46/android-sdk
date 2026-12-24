package com.personalization.demo.shop

import android.app.Activity
import android.content.Context
import android.os.Looper
import android.widget.FrameLayout
import com.personalization.ui.widgets.PersonalizationReviewForm
import com.personalization.ui.widgets.PersonalizationReviewSubmitResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
        override suspend fun reviews(customer: String): List<ShopReview> {
            if (failing) throw InboxError("HTTP 500")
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

    private inner class Shop : ReviewsHost {
        override val context: Context = this@ShopReviewScreensTest.context
        override val shopId = "shop-1"
        override val session = ShopSession(MemoryStorage()).apply { signIn(phone) }
        val source = HeldSource(DemoReviewsSource(MemoryStorage(), shopId, delayMs = 0))
        override val reviews = ShopReviews(source, products = { null })
        val window = FrameLayout(context)
        val screens = mutableListOf<ShopScreen>()
        val stack = ShopNavigator(window, { route, _ ->
            when (route) {
                ShopRoute.Reviews -> ShopReviewsList(this)
                ShopRoute.NewReview -> ShopNewReview(this)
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

    private fun idle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))

    private fun Shop.send(index: Int = 0) = runBlocking {
        form.submit!!.invoke(form.items[index], PersonalizationReviewForm(5))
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
        val shop = Shop()
        shop.open(ShopRoute.NewReview)
        assertEquals(3, shop.form.items.size)
        val failing = Shop().apply { source.failing = true }
        failing.open(ShopRoute.NewReview)
        idle()
        assertEquals(ShopRoute.Account, failing.stack.top)
    }

    @Test
    fun `all reviewed, the form closes and the list shows the new ones`() {
        val shop = Shop()
        shop.open(ShopRoute.Reviews)
        shop.open(ShopRoute.NewReview)
        repeat(3) { index -> assertEquals(PersonalizationReviewSubmitResult.Ok, shop.send(index)) }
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
