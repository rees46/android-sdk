package com.personalization.ui.components

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.personalization.R
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The reviewed product and the photos of a review. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PersonalizationReviewPhotosTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val loaded = mutableListOf<String>()

    private fun text(view: View, text: String) = view.descendants<TextView>().single { it.text.toString() == text }

    // --- product

    private fun checkProduct() {
        val product = PersonalizationReviewedProduct(context).apply { brand = "Brand"; name = "Product" }.measured(391)
        product.assertSize(391, 120)
        product.image.assertSize(120, 120)
        assertTrue(product.image.clipToOutline)
        val brand = text(product, "Brand")
        val name = text(product, "Product")
        brand.assertText(12, 16, R.color.personalization_text_hint)
        name.assertText(14, 20, R.color.personalization_text_primary)
        val column = brand.parent as View
        assertEquals(listOf(132, 0, 0, 18), listOf(column.left, column.top, brand.top, name.top))
    }

    @Test
    fun `the reviewed product of the design`() = checkProduct()

    @Test
    @Config(qualifiers = "night")
    fun `the reviewed product in the dark theme`() = checkProduct()

    @Test
    fun `the brand is optional, a long name makes the row higher than the image`() {
        val product = PersonalizationReviewedProduct(context).apply { name = "Product" }.measured(391)
        assertEquals(0, text(product, "Product").top)
        product.name = "A long name ".repeat(40)
        product.measured(391)
        assertTrue(product.height > 120)
        assertFalse(product.isClickable)
        var clicked = 0
        product.onClick = { clicked++ }
        product.performClick()
        assertEquals(1, clicked)
        assertEquals("android.widget.Button", product.node().className)
    }

    // --- photos

    private fun photos(count: Int, configure: PersonalizationReviewPhotos.() -> Unit = {}) =
        PersonalizationReviewPhotos(context).apply {
            imageLoader = { _, url -> loaded += url }
            photos = List(count) { "content://photos.test/$it" }
            configure()
        }

    private fun row(view: PersonalizationReviewPhotos) = view.getChildAt(0) as ViewGroup
    private fun tiles(view: PersonalizationReviewPhotos) = view.descendants<PersonalizationReviewPhotos.PhotoTile>()
    private fun addTile(view: PersonalizationReviewPhotos): ImageView? =
        view.descendants<ImageView>().firstOrNull { it.contentDescription == "Add photo" }
    private fun corner(tile: View) = tile.all().firstOrNull { it.contentDescription?.startsWith("Remove") == true }

    @Test
    fun `tiles of the design, only to look at`() {
        val view = photos(3).measured(332)
        assertEquals(listOf(0 to 60, 68 to 128, 136 to 196), tiles(view).map { it.left to it.right })
        tiles(view).forEach {
            it.assertSize(60, 60)
            assertTrue(it.clipToOutline)
            assertEquals(8f, (it.foreground as GradientDrawable).cornerRadius, 0f)
            assertEquals(null, corner(it))
            assertFalse(it.isClickable)
        }
        view.assertSize(332, 60)
        assertEquals(null, addTile(view))
        assertEquals(List(3) { "content://photos.test/$it" }, loaded)
        assertEquals(ImageView.ScaleType.CENTER_CROP, tiles(view)[0].image.imageView.scaleType)
    }

    private fun checkRemove() {
        val view = photos(2) { onRemove = {} }.measured(332)
        val icon = tiles(view)[0].descendants<ImageView>().last()
        icon.assertSize(18, 18)
        // The plate in the corner, the icon of 16 in the corner of the plate.
        assertEquals(60, (corner(tiles(view)[0]) as View).right)
        assertEquals(0, (corner(tiles(view)[0]) as View).top)
        icon.assertPadding(2, 0, 0, 2)
        assertEquals(context.token(R.color.personalization_semantic_danger), icon.tint)
        assertEquals(context.token(R.color.personalization_brand_background), icon.fill())
        assertArrayEquals(
            floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 6f, 6f), (icon.background as GradientDrawable).cornerRadii!!, 0f
        )
        assertEquals(R.drawable.personalization_ic_trash_can_alt_fill, shadowOf(icon.drawable).createdFromResId)
    }

    @Test
    fun `the remove corner`() = checkRemove()

    @Test
    @Config(qualifiers = "night")
    fun `the remove corner in the dark theme`() = checkRemove()

    private fun tap(view: View, x: Float, y: Float) {
        view.touch(MotionEvent.ACTION_DOWN, x, y)
        view.touch(MotionEvent.ACTION_UP, x, y)
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun `the tile opens, its corner of 28 removes`() {
        val events = mutableListOf<String>()
        val view = photos(2) { onPhotoClick = { events += "open $it" }; onRemove = { events += "remove $it" } }
        view.onScreen(332)
        view.measured(332)
        (corner(tiles(view)[0]) as View).assertSize(28, 28)
        tap(view, 30f, 50f)
        tap(view, 58f, 2f)
        // The edge of the corner, and the middle of the tile next to it.
        tap(view, 33f, 27f)
        tap(view, 30f, 30f)
        tap(view, 30f, 10f)
        tap(view, 50f, 30f)
        tap(view, 98f, 30f)
        tap(view, 101f, 5f)
        assertEquals(
            listOf("open 0", "remove 0", "remove 0", "open 0", "open 0", "open 0", "open 1", "remove 1"), events
        )
        // The host gives the new list.
        assertEquals(2, view.photos.size)
    }

    @Test
    fun `right to left the corner is at the top left`() {
        context.supportRtl()
        val events = mutableListOf<String>()
        val view = photos(2) { onPhotoClick = { events += "open $it" }; onRemove = { events += "remove $it" } }
        view.layoutDirection = View.LAYOUT_DIRECTION_RTL
        view.onScreen(332)
        view.measured(332)
        // The first tile is at the right: 272 to 332.
        assertEquals(0, (corner(tiles(view)[0]) as View).left)
        tap(view, 274f, 2f)
        tap(view, 299f, 27f)
        tap(view, 302f, 30f)
        tap(view, 302f, 10f)
        assertEquals(listOf("remove 0", "remove 0", "open 0", "open 0"), events)
    }

    @Test
    fun `the plus is there while there is a place`() {
        var added = 0
        val view = photos(0) { onAdd = { added++ } }.measured(332)
        val add = addTile(view)!!
        add.assertSize(60, 60)
        add.assertPadding(18, 18, 18, 18)
        assertEquals(context.token(R.color.personalization_text_hint), add.tint)
        assertEquals(R.drawable.personalization_ic_plus_large, shadowOf(add.drawable).createdFromResId)
        add.performClick()
        assertEquals(1, added)

        view.photos = List(4) { "$it" }
        view.measured(332)
        assertEquals(5, row(view).childCount)
        assertEquals(addTile(view), row(view).getChildAt(4))
        view.photos = List(5) { "$it" }
        assertEquals(null, addTile(view))
        view.maxPhotos = 6
        assertTrue(addTile(view) != null)
        view.onAdd = null
        assertEquals(null, addTile(view))
    }

    @Test
    fun `more tiles than fit scroll`() {
        assertFalse(photos(4).measured(332).canScrollHorizontally(1))
        assertTrue(photos(6).measured(332).canScrollHorizontally(1))
    }

    @Test
    fun `callbacks come and go`() {
        val view = photos(2)
        view.onPhotoClick = {}
        assertTrue(tiles(view).all { it.isClickable })
        view.onPhotoClick = null
        assertTrue(tiles(view).none { it.isClickable })
        view.onRemove = {}
        assertTrue(tiles(view).all { corner(it) != null })
        view.onRemove = null
        assertTrue(tiles(view).all { corner(it) == null })
    }

    @Test
    fun `labels for a reader`() {
        val view = photos(2) { onRemove = {}; onPhotoClick = {} }
        assertEquals(listOf("Photo 1 of 2", "Photo 2 of 2"), tiles(view).map { it.contentDescription })
        assertEquals("Remove, Photo 2 of 2", corner(tiles(view)[1])!!.contentDescription)
        view.photoDescription = { index, _ -> "Image ${index + 1}" }
        assertEquals("Remove, Image 2", corner(tiles(view)[1])!!.contentDescription)
        view.onScreen(332)
        assertEquals("android.widget.Button", tiles(view)[0].node().className)
        assertEquals("android.widget.Button", corner(tiles(view)[0])!!.node().className)
    }

    @Test
    fun `a disabled row takes no taps on its tiles, bins and plus, new tiles too`() {
        val calls = mutableListOf<String>()
        val row = PersonalizationReviewPhotos(context).apply {
            imageLoader = { _, _ -> }
            photos = listOf("a")
            onPhotoClick = { calls += "open $it" }
            onRemove = { calls += "remove $it" }
            onAdd = { calls += "add" }
        }.measured(370)
        fun tapAll() = row.descendants<View>().filter { it.isClickable && it.isEnabled }.forEach { it.performClick() }
        row.isEnabled = false
        row.photos = listOf("a", "b")
        tapAll()
        assertEquals(emptyList<String>(), calls)
        row.isEnabled = true
        tapAll()
        assertEquals(setOf("open 0", "open 1", "remove 0", "remove 1", "add"), calls.toSet())
    }
}
