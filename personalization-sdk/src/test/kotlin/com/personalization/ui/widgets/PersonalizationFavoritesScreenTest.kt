package com.personalization.ui.widgets

import android.app.Activity
import android.content.Context
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import com.google.gson.Gson
import com.personalization.Fixtures
import com.personalization.SDK
import com.personalization.api.managers.RecommendationManager
import com.personalization.api.managers.TrackingApi
import com.personalization.api.responses.recommendation.GetExtendedRecommendationResponse
import com.personalization.popups.PopupsV3
import com.personalization.ui.components.PersonalizationButton
import com.personalization.ui.components.PersonalizationHeartBadge
import com.personalization.ui.components.PersonalizationLoader
import com.personalization.ui.components.PersonalizationProduct
import com.personalization.ui.components.PersonalizationProductCard
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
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

/**
 * The favorites screen: the store drawn at once, the loader while the first answer of the favorites
 * block is on its way and nothing is kept, the empty state otherwise, the merge of the answer, a heart
 * that removes, no request without a block code, and the screen code for popups v3.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PersonalizationFavoritesScreenTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val gson = Gson()
    private lateinit var recommendations: RecommendationManager
    private lateinit var tracking: TrackingApi
    private lateinit var popups: PopupsV3
    private lateinit var sdk: SDK
    private lateinit var store: PersonalizationFavorites

    private val requested = mutableListOf<String>()
    private val answers = mutableListOf<(GetExtendedRecommendationResponse) -> Unit>()
    private val failures = mutableListOf<(Int, String?) -> Unit>()
    private val screens = mutableListOf<String>()

    @Before
    fun setUp() {
        val preferences = context.getSharedPreferences("favorites_screen_test", Context.MODE_PRIVATE)
        preferences.edit().clear().commit()
        tracking = mockk(relaxed = true)
        store = PersonalizationFavorites(preferences, { tracking })
        recommendations = mockk(relaxed = true)
        every { recommendations.getExtendedRecommendation(any(), any(), any(), any()) } answers {
            requested += firstArg<String>()
            answers += thirdArg<(GetExtendedRecommendationResponse) -> Unit>()
            failures += arg<(Int, String?) -> Unit>(3)
        }
        popups = mockk(relaxed = true)
        every { popups.screenOpened(any()) } answers { screens += firstArg<String>() }
        sdk = mockk(relaxed = true)
        every { sdk.recommendationManager } returns recommendations
        every { sdk.tracking } returns tracking
        every { sdk.popups } returns popups
    }

    // --- Loader, empty state, the list ----------------------------------------------------------------

    @Test
    fun `with a block code and nothing kept, the loader shows until the first answer`() {
        val screen = shown { blockCode = CODE }

        assertTrue(loader(screen).isVisible())
        assertFalse(screen.emptyState.isVisible())
        assertEquals(listOf(CODE), requested)

        answers.last()(gson.fromJson("{}", GetExtendedRecommendationResponse::class.java))

        assertFalse(loader(screen).isVisible())
        assertTrue(screen.emptyState.isVisible())
        assertTrue(screen.catalog.products.isEmpty())
    }

    @Test
    fun `a failed block leaves the empty state, not an error`() {
        val screen = shown { blockCode = CODE }

        failures.last()(500, "body")

        assertFalse(loader(screen).isVisible())
        assertTrue(screen.emptyState.isVisible())
        assertTrue(screen.products.isEmpty())
    }

    @Test
    fun `a failed block goes to onError, the list stays as it is`() {
        store.add(product("a"))
        val errors = mutableListOf<Pair<Int, String?>>()
        val screen = shown {
            blockCode = CODE
            onError = { code, message -> errors += code to message }
        }

        failures.last()(500, "body")

        assertEquals(listOf(500 to "body"), errors)
        assertEquals(listOf("a"), screen.catalog.products.map { it.id })
        assertFalse(screen.emptyState.isVisible())
        assertFalse(loader(screen).isVisible())
    }

    @Test
    fun `an answer that came is not an error`() {
        val errors = mutableListOf<Int>()
        shown {
            blockCode = CODE
            onError = { code, _ -> errors += code }
        }

        answers.last()(recommendation())

        assertTrue(errors.isEmpty())
    }

    @Test
    fun `without a block code there is no request and no loader`() {
        val screen = shown()

        assertTrue(screen.emptyState.isVisible())
        assertFalse(loader(screen).isVisible())
        verify(exactly = 0) { recommendations.getExtendedRecommendation(any(), any(), any(), any()) }
    }

    @Test
    fun `kept products show at once, the block's answer joins them after`() {
        store.add(product("a"))
        val screen = shown { blockCode = CODE }

        assertEquals(listOf("a"), screen.catalog.products.map { it.id })
        assertFalse("something to show: no loader", loader(screen).isVisible())
        assertFalse(screen.emptyState.isVisible())

        answers.last()(recommendation())

        assertEquals(listOf("a", "52173", "300252"), screen.catalog.products.map { it.id })
        assertEquals(listOf("a", "52173", "300252"), store.items.map { it.id })
        assertEquals(recommendation().toAnswer().products.first().toPersonalizationProduct(), screen.products[1])
        assertEquals(PersonalizationFavorites.Origin.SERVER, store.items[1].origin)
        verify(exactly = 0) { tracking.addToFavorites("52173", any(), any()) }
        verify(exactly = 0) { tracking.syncFavorites(any(), any()) }
    }

    @Test
    fun `a failed or empty answer leaves the list as it is`() {
        store.add(product("a"))
        val screen = shown { blockCode = CODE }
        failures.last()(-1, null)
        assertEquals(listOf("a"), screen.catalog.products.map { it.id })
    }

    @Test
    fun `one request per showing of the screen`() {
        val screen = shown { blockCode = CODE }
        assertEquals(1, requested.size)

        // Another screen covers it and goes: a new showing.
        val parent = screen.parent as View
        parent.visibility = View.GONE
        parent.visibility = View.VISIBLE
        assertEquals("the first is still on its way", 1, requested.size)

        answers.last()(recommendation())
        parent.visibility = View.GONE
        parent.visibility = View.VISIBLE
        assertEquals(2, requested.size)
    }

    // --- The cards ------------------------------------------------------------------------------------

    @Test
    fun `every heart is filled and a tap removes the product`() {
        store.add(product("b"))
        store.add(product("a"))
        val screen = shown()
        layOut(screen)

        val hearts = screen.descendants<PersonalizationHeartBadge>()
        assertEquals(listOf(true, true), hearts.map { it.isChecked })
        hearts.first().performClick()

        assertEquals(listOf("b"), store.items.map { it.id })
        assertEquals(listOf("b"), screen.catalog.products.map { it.id })
        verify { tracking.removeFromFavorites("a", any()) }
    }

    @Test
    fun `a change made elsewhere shows at once`() {
        val screen = shown()
        assertTrue(screen.emptyState.isVisible())

        store.add(product("a"))

        assertEquals(listOf("a"), screen.catalog.products.map { it.id })
        assertTrue(screen.catalog.isVisible())
        assertFalse(screen.emptyState.isVisible())
    }

    @Test
    fun `a tap gives the kept snapshot, the button too, without a source`() {
        store.add(product("a").copy(brand = "Brand"))
        val clicked = mutableListOf<PersonalizationProduct>()
        val actions = mutableListOf<PersonalizationProduct>()
        val screen = shown {
            productActionText = "Add to cart"
            onProductClick = { clicked += it }
            onProductAction = { actions += it }
        }
        layOut(screen)

        val card = screen.descendants<PersonalizationProductCard>().first()
        assertEquals("Add to cart", card.actionText.toString())
        card.performClick()
        card.descendants<PersonalizationButton>().first { it.text.toString() == "Add to cart" }.performClick()

        assertEquals(listOf("Brand"), clicked.map { it.brand })
        assertEquals(listOf("a"), actions.map { it.id })
        verify(exactly = 0) { tracking.setSource(any()) }
    }

    @Test
    fun `the card button is "Add to cart" and is there only with its handler`() {
        store.add(product("a"))
        val screen = shown()
        assertEquals("Add to cart", screen.productActionText.toString())
        layOut(screen)
        assertEquals(listOf(null), screen.catalog.products.map { it.actionText })

        screen.onProductAction = {}
        layOut(screen)
        assertEquals(listOf("Add to cart"), screen.catalog.products.map { it.actionText?.toString() })
    }

    @Test
    fun `the title scrolls with the grid, as on the category and search screens`() {
        store.add(product("a"))
        val screen = shown()
        layOut(screen)

        assertTrue(screen.title.isInside(screen.catalog))
    }

    @Test
    fun `an odd number of products - the last card keeps half the width`() {
        store.add(product("c"))
        store.add(product("b"))
        store.add(product("a"))
        val screen = shown()
        layOut(screen)

        val cards = screen.descendants<PersonalizationProductCard>()
        assertEquals(3, cards.size)
        assertTrue(cards[0].width > 0)
        assertEquals(cards[0].width, cards[2].width)
        assertEquals(cards[0].left, cards[2].left)
    }

    @Test
    fun `a wiped customer leaves a shown screen empty`() {
        store.add(product("a"))
        val screen = shown()
        assertFalse(screen.emptyState.isVisible())

        store.clear()
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue(screen.catalog.products.isEmpty())
        assertTrue(screen.emptyState.isVisible())
    }

    @Test
    fun `an answer asked for before the customer was wiped is not merged into the wiped store`() {
        store.add(product("a"))
        val screen = shown { blockCode = CODE }

        // deleteUserCredentials() while the block's request is on its way.
        store.clear()
        shadowOf(Looper.getMainLooper()).idle()
        answers.last()(recommendation())
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue(store.items.isEmpty())
        assertTrue(screen.catalog.products.isEmpty())
        assertFalse(loader(screen).isVisible())
        assertTrue(screen.emptyState.isVisible())

        // The next showing asks again, for the new customer, and that answer joins.
        val parent = screen.parent as View
        parent.visibility = View.GONE
        parent.visibility = View.VISIBLE
        assertEquals(2, requested.size)
        answers.last()(recommendation())
        assertEquals(listOf("52173", "300252"), store.items.map { it.id })
    }

    @Test
    fun `an SDK not initialized yet - empty favorites, the real ones from the next showing`() {
        PersonalizationFavorites.reset()
        context.getSharedPreferences("personalization_sdk_default_favorites", Context.MODE_PRIVATE).edit().clear().commit()
        every { sdk.contextOrNull } returns null
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val screen = PersonalizationFavoritesScreen(activity).apply { attach(sdk) }
        val parent = FrameLayout(activity).apply { addView(screen) }
        activity.setContentView(parent)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(screen.emptyState.isVisible())
        assertEquals(true, screen.favorites?.inert)

        every { sdk.contextOrNull } returns context
        parent.visibility = View.GONE
        parent.visibility = View.VISIBLE

        assertEquals(false, screen.favorites?.inert)
        screen.favorites?.add(product("a"))
        assertEquals(listOf("a"), screen.catalog.products.map { it.id })
        PersonalizationFavorites.reset()
    }

    @Test
    fun `continue shopping is there only with its handler`() {
        val screen = shown()
        assertTrue(screen.emptyState.descendants<PersonalizationButton>().none { it.isVisible() })

        var tapped = 0
        screen.onContinueShopping = { tapped++ }
        val button = screen.emptyState.descendants<PersonalizationButton>().single { it.isVisible() }
        assertEquals("Continue shopping", button.text.toString())
        button.performClick()
        assertEquals(1, tapped)
        assertEquals("You have not added any products to favorites yet.", screen.emptyState.message.toString())
        assertEquals("Favorites", screen.title.text.toString())
    }

    // --- Screen code for popups v3 ----------------------------------------------------------------

    @Test
    fun `every showing reports the screen code`() {
        val screen = shown()
        assertEquals(listOf("favorites"), screens)

        val parent = screen.parent as View
        parent.visibility = View.GONE
        parent.visibility = View.VISIBLE
        assertEquals(listOf("favorites", "favorites"), screens)
    }

    @Test
    fun `a screen code of the host, or none`() {
        shown { screenName = "wishlist" }
        assertEquals(listOf("wishlist"), screens)

        screens.clear()
        shown { screenName = null }
        assertTrue(screens.isEmpty())
        verify(exactly = 1) { popups.screenOpened(any()) }
    }

    @Test
    fun `a screen not on screen reports nothing and asks nothing`() {
        PersonalizationFavoritesScreen(context).apply {
            favoritesOf = { store }
            blockCode = CODE
            attach(sdk)
        }
        assertTrue(screens.isEmpty())
        assertTrue(requested.isEmpty())
    }

    // --- Helpers ----------------------------------------------------------------------------------------

    /** The screen in an activity's window, attached to [sdk]. */
    private fun shown(configure: PersonalizationFavoritesScreen.() -> Unit = {}): PersonalizationFavoritesScreen {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val screen = PersonalizationFavoritesScreen(activity).apply {
            favoritesOf = { store }
            configure()
            attach(sdk)
        }
        activity.setContentView(FrameLayout(activity).apply {
            addView(screen, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        })
        shadowOf(Looper.getMainLooper()).idle()
        return screen
    }

    private fun loader(screen: View) = screen.descendants<PersonalizationLoader>().single()

    private fun View.isInside(ancestor: View): Boolean {
        var parent = parent
        while (parent != null) {
            if (parent === ancestor) return true
            parent = parent.parent
        }
        return false
    }

    private fun View.isVisible(): Boolean = visibility == View.VISIBLE

    private inline fun <reified T : View> View.descendants(): List<T> = collect(this, T::class.java)

    private fun <T : View> collect(root: View, type: Class<T>): List<T> = when {
        type.isInstance(root) -> listOf(type.cast(root)!!)
        root is ViewGroup -> (0 until root.childCount).flatMap { collect(root.getChildAt(it), type) }
        else -> emptyList()
    }

    private fun layOut(view: View) {
        view.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, 1080, 1920)
    }

    private fun recommendation(): GetExtendedRecommendationResponse =
        gson.fromJson(Fixtures.read("recommend_extended.json"), GetExtendedRecommendationResponse::class.java)

    private fun product(id: String) = PersonalizationProduct(id = id, name = "Product $id", price = "1 ₽")

    private companion object {
        const val CODE = "favorites-block"
    }
}
