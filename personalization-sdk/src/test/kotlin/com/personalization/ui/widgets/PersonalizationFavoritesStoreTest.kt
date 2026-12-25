package com.personalization.ui.widgets

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import com.personalization.SDK
import com.personalization.api.managers.TrackingApi
import com.personalization.ui.components.PersonalizationProduct
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.lang.reflect.Modifier
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The favorites store of the kit: kept on the device and read back, broken data dropped, the order,
 * the removal marks (30 days, 500 at most, a new add lifts one), the `wish` / `remove_wish` events and
 * no `full_wish` ever, and the merge of a favorites block's answer.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PersonalizationFavoritesStoreTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val preferences: SharedPreferences = context.getSharedPreferences("favorites_test", Context.MODE_PRIVATE)
    private lateinit var tracking: TrackingApi
    private val events = mutableListOf<String>()
    private var time = 1_700_000_000_000L

    @Before
    fun setUp() {
        preferences.edit().clear().commit()
        tracking = mockk(relaxed = true)
        every { tracking.addToFavorites(any(), any(), any()) } answers { events += "wish ${firstArg<String>()}" }
        every { tracking.removeFromFavorites(any(), any()) } answers { events += "remove_wish ${firstArg<String>()}" }
        every { tracking.syncFavorites(any(), any()) } answers { events += "full_wish" }
        PersonalizationFavorites.reset()
    }

    @After
    fun tearDown() {
        PersonalizationFavorites.reset()
    }

    private fun store() = PersonalizationFavorites(preferences, { tracking }, { time })

    // --- Kept on the device -------------------------------------------------------------------------

    @Test
    fun `items are kept and read back after a restart, snapshots whole`() {
        val favorites = store()
        val full = product("a", price = "9 999 ₽").copy(
            brand = "Brand", ratingValue = "4,7", reviews = 257, oldPrice = "15 999 ₽", discount = "-15%",
            url = "https://shop.test/a", deeplink = "shop://a", actionText = "To cart"
        )
        favorites.add(full)
        time += 1000
        favorites.add(product("b"))

        val again = store()
        assertEquals(listOf("b", "a"), again.items.map { it.id })
        val a = again.items.last()
        assertEquals(full.copy(actionText = null), a.product)
        assertEquals(1_700_000_000_000L, a.addedAt)
        assertEquals(PersonalizationFavorites.Origin.LOCAL, a.origin)
        assertEquals(setOf("b", "a"), again.ids)
        assertTrue(again.contains("a"))
        assertFalse(again.contains("c"))
    }

    @Test
    fun `a removal mark and the server origin are read back too`() {
        val favorites = store()
        favorites.add(product("a"))
        favorites.merge(listOf(product("s")))
        favorites.remove("a")

        val again = store()
        assertEquals(listOf("s"), again.items.map { it.id })
        assertEquals(PersonalizationFavorites.Origin.SERVER, again.items.single().origin)
        assertEquals(setOf("a"), again.removedIds.keys)
    }

    // --- Broken data --------------------------------------------------------------------------------

    @Test
    fun `a stored value that does not parse is dropped, and the store keeps working`() {
        preferences.edit().putString(PersonalizationFavorites.KEY, "{nope").commit()
        val favorites = store()
        assertTrue(favorites.items.isEmpty())
        assertNull(preferences.getString(PersonalizationFavorites.KEY, null))
        favorites.add(product("a"))
        assertEquals(listOf("a"), store().items.map { it.id })
    }

    @Test
    fun `a stored value of another type is dropped`() {
        preferences.edit().putInt(PersonalizationFavorites.KEY, 5).commit()
        val favorites = store()
        assertTrue(favorites.items.isEmpty())
        favorites.add(product("a"))
        assertEquals(listOf("a"), store().items.map { it.id })
    }

    @Test
    fun `a broken record is dropped, the rest stays`() {
        val good = { id: String ->
            JSONObject().put("id", id).put("added_at", 1).put("origin", "local")
                .put("product", JSONObject().put("name", "Product $id").put("price", "1 ₽"))
        }
        val items = JSONArray()
            .put(good("a"))
            .put(JSONObject().put("id", 5).put("added_at", 1).put("origin", "local").put("product", JSONObject().put("name", "x").put("price", "1")))
            .put(good("b").put("added_at", "yesterday"))
            .put(good("c").put("origin", "elsewhere"))
            .put(good("d").put("product", JSONObject().put("name", "no price")))
            .put(good(""))
            .put("not an object")
            .put(good("a"))
            .put(good("e").put("product", JSONObject().put("name", "E").put("price", "2 ₽").put("brand", 7).put("reviews", "many")))
        val removed = JSONArray()
            .put(JSONObject().put("id", "r").put("removed_at", time))
            .put(JSONObject().put("id", "q"))
            .put(JSONObject().put("id", "e").put("removed_at", time))
        preferences.edit().putString(
            PersonalizationFavorites.KEY,
            JSONObject().put("items", items).put("removed", removed).toString()
        ).commit()

        val favorites = store()
        assertEquals(listOf("a", "e"), favorites.items.map { it.id })
        assertNull("a field of the wrong type is left out", favorites.items.last().product.brand)
        assertEquals(0, favorites.items.last().product.reviews)
        assertEquals("a product in the list has no mark", setOf("r"), favorites.removedIds.keys)
    }

    // --- Order ----------------------------------------------------------------------------------------

    @Test
    fun `new adds go on top, server products after everything, in the answer's order`() {
        val favorites = store()
        favorites.add(product("a"))
        favorites.add(product("b"))
        favorites.merge(listOf(product("c"), product("d")))
        favorites.add(product("e"))
        assertEquals(listOf("e", "b", "a", "c", "d"), favorites.items.map { it.id })
        assertEquals(
            listOf("LOCAL", "LOCAL", "LOCAL", "SERVER", "SERVER"),
            favorites.items.map { it.origin.name }
        )
    }

    // --- Events -------------------------------------------------------------------------------------

    @Test
    fun `add sends wish, remove sends remove_wish, a repeated state sends nothing`() {
        val favorites = store()
        favorites.add(product("a"))
        favorites.add(product("a", price = "2 ₽"))
        favorites.set(product("b"), true)
        favorites.remove("a")
        favorites.remove("a")
        favorites.remove("never")
        favorites.set(product("b"), false)
        favorites.set(product("b"), false)

        assertEquals(listOf("wish a", "wish b", "remove_wish a", "remove_wish b"), events)
        verify(exactly = 0) { tracking.syncFavorites(any(), any()) }
    }

    @Test
    fun `a repeated add keeps the first snapshot`() {
        val favorites = store()
        favorites.add(product("a", price = "1 ₽"))
        favorites.add(product("a", price = "2 ₽"))
        assertEquals("1 ₽", favorites.items.single().product.price)
    }

    @Test
    fun `a product without an id is not added`() {
        val favorites = store()
        favorites.add(product(""))
        assertTrue(favorites.items.isEmpty())
        assertTrue(events.isEmpty())
    }

    @Test
    fun `the merge sends no event and never a full sync`() {
        val favorites = store()
        favorites.add(product("a"))
        events.clear()
        favorites.merge(listOf(product("a", price = "5 ₽"), product("b"), product("c")))
        assertTrue(events.isEmpty())
        verify(exactly = 0) { tracking.syncFavorites(any(), any()) }
        verify(exactly = 1) { tracking.addToFavorites(any(), any(), any()) }
    }

    // --- Removal marks ----------------------------------------------------------------------------

    @Test
    fun `a removal mark keeps the product out of a block's answer, a new add lifts it`() {
        val favorites = store()
        favorites.add(product("a"))
        favorites.remove("a")
        favorites.merge(listOf(product("a"), product("b")))
        assertEquals(listOf("b"), favorites.items.map { it.id })

        favorites.add(product("a"))
        assertFalse("a" in favorites.removedIds)
        favorites.remove("a")
        favorites.add(product("a"))
        favorites.merge(listOf(product("a", price = "7 ₽")))
        assertEquals("7 ₽", favorites.items.first { it.id == "a" }.product.price)
    }

    @Test
    fun `a removal mark lives 30 days`() {
        val favorites = store()
        favorites.add(product("a"))
        favorites.remove("a")

        time += PersonalizationFavorites.TOMBSTONE_TTL_MS
        favorites.merge(listOf(product("a")))
        assertTrue("on the 30th day still", favorites.items.isEmpty())

        time += 1
        favorites.merge(listOf(product("a")))
        assertEquals(listOf("a"), favorites.items.map { it.id })
        assertEquals(PersonalizationFavorites.Origin.SERVER, favorites.items.single().origin)
        assertTrue(favorites.removedIds.isEmpty())
    }

    @Test
    fun `an expired mark is gone after a restart`() {
        val favorites = store()
        favorites.add(product("a"))
        favorites.remove("a")
        time += PersonalizationFavorites.TOMBSTONE_TTL_MS + 1
        assertTrue(store().removedIds.isEmpty())
    }

    @Test
    fun `at most 500 marks, the oldest go`() {
        val favorites = store()
        val ids = (0..PersonalizationFavorites.TOMBSTONE_LIMIT).map { "p$it" }
        ids.forEach { favorites.add(product(it)) }
        ids.forEach {
            time += 1
            favorites.remove(it)
        }
        val marks = favorites.removedIds
        assertEquals(PersonalizationFavorites.TOMBSTONE_LIMIT, marks.size)
        assertFalse("p0" in marks)
        assertTrue("p500" in marks)
        assertEquals(PersonalizationFavorites.TOMBSTONE_LIMIT, store().removedIds.size)
    }

    // --- Merge ----------------------------------------------------------------------------------------

    @Test
    fun `a product already there gets a fresh snapshot in its place`() {
        val favorites = store()
        favorites.add(product("b"))
        favorites.add(
            product("a", price = "10 ₽").copy(
                oldPrice = "12 ₽", discount = "-15%", ratingValue = "4,7", reviews = 257, brand = "Brand", imageUrl = "old.jpg"
            )
        )
        val addedAt = favorites.items.first().addedAt
        time += 5000

        val changed = favorites.merge(listOf(product("a", price = "9 ₽").copy(imageUrl = "new.jpg")))

        assertTrue(changed)
        assertEquals(listOf("a", "b"), favorites.items.map { it.id })
        val a = favorites.items.first()
        assertEquals("9 ₽", a.product.price)
        assertNull("no old price in the answer — no discount any more", a.product.oldPrice)
        assertNull(a.product.discount)
        assertEquals("new.jpg", a.product.imageUrl)
        assertEquals("the API has no rating: the one kept stays", "4,7", a.product.ratingValue)
        assertEquals(257, a.product.reviews)
        assertEquals("Brand", a.product.brand)
        assertEquals(addedAt, a.addedAt)
        assertEquals(PersonalizationFavorites.Origin.LOCAL, a.origin)
    }

    @Test
    fun `products missing from the answer stay, an empty answer changes nothing`() {
        val favorites = store()
        favorites.add(product("a"))
        favorites.add(product("b"))
        val before = favorites.items

        assertFalse(favorites.merge(emptyList()))
        assertFalse(favorites.merge(listOf(product("a"))))
        assertEquals(before, favorites.items)
    }

    @Test
    fun `a product repeated in the answer is added once`() {
        val favorites = store()
        favorites.merge(listOf(product("a"), product("a", price = "3 ₽"), product("")))
        assertEquals(listOf("a"), favorites.items.map { it.id })
        assertEquals("3 ₽", favorites.items.single().product.price)
    }

    // --- Listeners and one store per shop -----------------------------------------------------------

    @Test
    fun `listeners hear every change and nothing else, until they cancel`() {
        val favorites = store()
        var heard = 0
        val handle = favorites.addListener { heard++ }
        favorites.add(product("a"))
        favorites.add(product("a"))
        favorites.merge(listOf(product("b")))
        favorites.merge(listOf(product("b")))
        favorites.remove("a")
        favorites.remove("a")
        assertEquals(3, heard)

        handle.cancel()
        favorites.add(product("c"))
        assertEquals(3, heard)
    }

    @Test
    fun `one store per shop for the whole process`() {
        val sdk = mockk<SDK>(relaxed = true)
        every { sdk.contextOrNull } returns context
        every { sdk.tracking } returns tracking
        val first = PersonalizationFavorites.of(sdk)
        assertSame(first, PersonalizationFavorites.of(sdk))

        context.getSharedPreferences("personalization_sdk_default_favorites", Context.MODE_PRIVATE).edit().clear().commit()
        PersonalizationFavorites.reset()
        val favorites = PersonalizationFavorites.of(sdk)
        favorites.add(product("a"))
        assertEquals(listOf("wish a"), events)
    }

    @Test
    fun `an instance not initialized yet gets empty favorites that keep and send nothing, not an exception`() {
        val sdk = mockk<SDK>(relaxed = true)
        every { sdk.contextOrNull } returns null
        every { sdk.tracking } returns tracking

        val early = PersonalizationFavorites.of(sdk)
        var heard = 0
        early.addListener { heard++ }
        early.add(product("a"))
        early.set(product("b"), true)
        early.remove("a")
        assertFalse(early.merge(listOf(product("c"))))

        assertTrue(early.inert)
        assertTrue(early.items.isEmpty())
        assertEquals(0, heard)
        assertTrue(events.isEmpty())

        context.getSharedPreferences("personalization_sdk_default_favorites", Context.MODE_PRIVATE).edit().clear().commit()
        every { sdk.contextOrNull } returns context
        val favorites = PersonalizationFavorites.of(sdk)
        assertFalse(favorites.inert)
        favorites.add(product("a"))
        assertEquals(listOf("wish a"), events)
        assertTrue(early.items.isEmpty())
    }

    // --- The host's merge ----------------------------------------------------------------------------

    @Test
    fun `merge is public - a host merges its own server favorites`() {
        val merge = PersonalizationFavorites::class.java.getMethod("merge", List::class.java)
        assertTrue(Modifier.isPublic(merge.modifiers))
        assertEquals(Boolean::class.javaPrimitiveType, merge.returnType)
    }

    // --- The customer forgotten ----------------------------------------------------------------------

    @Test
    fun `forget empties the shop's live store with its removal marks, without events`() {
        val sdk = mockk<SDK>(relaxed = true)
        every { sdk.tracking } returns tracking
        context.getSharedPreferences("personalization_sdk_shop-a_favorites", Context.MODE_PRIVATE).edit().clear().commit()
        val favorites = PersonalizationFavorites.forShop(context, "shop-a", sdk)
        favorites.add(product("a"))
        favorites.add(product("b"))
        favorites.remove("b")
        var heard = 0
        favorites.addListener { heard++ }
        events.clear()

        assertTrue(PersonalizationFavorites.forget(context, "shop-a"))

        assertTrue(favorites.items.isEmpty())
        assertTrue(favorites.removedIds.isEmpty())
        assertEquals(1, heard)
        assertTrue(events.isEmpty())
        PersonalizationFavorites.reset()
        val again = PersonalizationFavorites.forShop(context, "shop-a", null)
        assertTrue(again.items.isEmpty())
        assertTrue(again.removedIds.isEmpty())
    }

    @Test
    fun `an answer asked for before a wipe is not merged, one asked for after is`() {
        val favorites = store()
        favorites.add(product("a"))
        val before = favorites.generation

        favorites.clear()

        assertFalse(favorites.mergeUnlessWiped(listOf(product("b")), before))
        assertTrue(favorites.items.isEmpty())
        assertNull(preferences.getString(PersonalizationFavorites.KEY, null))
        assertTrue(favorites.mergeUnlessWiped(listOf(product("c")), favorites.generation))
        assertEquals(listOf("c"), favorites.items.map { it.id })
        // The public merge knows no generations: the host's own merge always goes.
        assertTrue(favorites.merge(listOf(product("d"))))
        assertEquals(listOf("c", "d"), favorites.items.map { it.id })
    }

    @Test
    fun `forget of a shop not loaded clears its file, another shop keeps its favorites`() {
        val first = context.getSharedPreferences("personalization_sdk_shop-a_favorites", Context.MODE_PRIVATE)
        val second = context.getSharedPreferences("personalization_sdk_shop-b_favorites", Context.MODE_PRIVATE)
        first.edit().clear().commit()
        second.edit().clear().commit()
        PersonalizationFavorites.forShop(context, "shop-a", null).add(product("a"))
        PersonalizationFavorites.forShop(context, "shop-b", null).add(product("b"))
        PersonalizationFavorites.reset()

        assertTrue(PersonalizationFavorites.forget(context, "shop-a"))
        assertTrue(PersonalizationFavorites.forget(context, "shop-c"))

        assertNull(first.getString(PersonalizationFavorites.KEY, null))
        assertEquals(listOf("b"), PersonalizationFavorites.forShop(context, "shop-b", null).items.map { it.id })
        second.edit().clear().commit()
    }

    private fun product(id: String, price: String = "1 ₽") = PersonalizationProduct(
        id = id,
        name = "Product $id",
        price = price,
        imageUrl = "https://shop.test/$id.jpg"
    )
}
