package com.personalization.ui.components

import android.content.Context
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.widget.ImageView
import androidx.test.core.app.ApplicationProvider
import com.personalization.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PersonalizationProductGalleryTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val loaded = mutableListOf<String>()

    private fun gallery(count: Int = 5, configure: PersonalizationProductGallery.() -> Unit = {}) =
        PersonalizationProductGallery(context).apply {
            imageLoader = { _, url -> loaded += url }
            images = List(count) { "https://shop.test/$it.jpg" }
            configure()
        }

    private fun frame(view: View) = (heart(view).parent as View).parent as View
    private fun heart(view: View) = view.descendants<PersonalizationHeartBadge>().single()
    private fun badge(view: View) = view.descendants<PersonalizationBadge>().single()
    private fun pages(view: View) = view.descendants<PersonalizationProductGallery.Page>()

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    @Test
    fun `square images of the full width, badge and heart of the design`() {
        val gallery = gallery { badgeText = "2+1"; onFavoriteChange = {} }.measured(370)
        val frame = frame(gallery)
        frame.assertSize(370, 370)
        assertTrue(frame.clipToOutline)
        val badge = badge(gallery)
        assertEquals(PersonalizationBadge.Size.SM to PersonalizationBadge.BadgeView.WARNING, badge.size to badge.badgeView)
        assertEquals(12 to 358, badge.left to badge.bottom)
        val heart = heart(gallery)
        heart.assertSize(32, 32)
        val area = heart.parent as View
        assertEquals(12 to 358, area.top + heart.top to area.left + heart.right)
        // Bars under the image: 4 + 20.
        assertEquals(374, gallery.dots.top)
        assertEquals(5, gallery.dots.count)
        assertEquals(PersonalizationDots.DotsView.BAR, gallery.dots.dotsView)
        gallery.assertSize(370, 394)
        gallery.badgeView = PersonalizationBadge.BadgeView.SUCCESS
        assertEquals(context.token(R.color.personalization_semantic_success), badge.fill())
    }

    @Test
    fun `badge and heart are optional and do not move with the images`() {
        val gallery = gallery().measured(370)
        assertEquals(View.GONE, badge(gallery).visibility)
        assertFalse(heart(gallery).isVisibleUpTo(gallery))
        gallery.badgeText = "New"
        gallery.onFavoriteChange = {}
        assertTrue(badge(gallery).isVisibleUpTo(gallery) && heart(gallery).isVisibleUpTo(gallery))
        assertTrue(generateSequence(heart(gallery).parent as View) { it.parent as? View }.none { it === gallery.pager })
        gallery.badgeText = null
        gallery.onFavoriteChange = null
        assertFalse(badge(gallery).isVisibleUpTo(gallery) || heart(gallery).isVisibleUpTo(gallery))
    }

    @Test
    fun `the heart`() {
        val events = mutableListOf<Boolean>()
        val gallery = gallery { onFavoriteChange = { events += it } }
        heart(gallery).performClick()
        assertTrue(gallery.isFavorite)
        gallery.isFavorite = false
        assertFalse(heart(gallery).isChecked)
        assertEquals(listOf(true), events)
    }

    @Test
    fun `the touch area of the heart is 44, over the pages`() {
        val events = mutableListOf<String>()
        val gallery = gallery { onFavoriteChange = { events += "heart" }; onImageClick = { events += "image $it" } }.onScreen(370)
        idle()
        fun tap(x: Float, y: Float) {
            gallery.touch(MotionEvent.ACTION_DOWN, x, y)
            gallery.touch(MotionEvent.ACTION_UP, x, y)
            idle()
        }
        // The middle of the heart is 342, 28.
        tap(342f, 28f)
        tap(342f, 8f)
        tap(322f, 48f)
        tap(318f, 28f)
        assertEquals(listOf("heart", "heart", "heart", "image 0"), events)
    }

    @Test
    fun `paging by the user and by the host`() {
        val indexes = mutableListOf<Int>()
        val gallery = gallery { onIndexChange = { indexes += it } }.onScreen(370)
        idle()
        assertEquals(0, gallery.selectedIndex)
        // The user's page.
        gallery.pager.setCurrentItem(2, false)
        idle()
        assertEquals(listOf(2), indexes)
        assertEquals(2 to 2, gallery.selectedIndex to gallery.dots.selectedIndex)
        // The host's page reports nothing.
        gallery.selectedIndex = 4
        idle()
        assertEquals(4 to 4, gallery.pager.currentItem to gallery.dots.selectedIndex)
        gallery.selectedIndex = 40
        assertEquals(4, gallery.selectedIndex)
        assertEquals(listOf(2), indexes)
        // A shorter list keeps the page in range.
        gallery.images = gallery.images.take(2)
        idle()
        assertEquals(1, gallery.selectedIndex)
        assertEquals(listOf(2), indexes)
    }

    @Test
    fun `one image has no dots and does not page, none shows the placeholder`() {
        val one = gallery(1).measured(370)
        assertEquals(View.GONE, one.dots.visibility)
        assertFalse(one.pager.isUserInputEnabled)
        one.assertSize(370, 370)

        val none = gallery(0).measured(370)
        assertEquals(View.GONE, none.pager.visibility)
        val placeholder = none.descendants<PersonalizationProductImage>().single { it.isVisibleUpTo(none) }
        placeholder.assertSize(370, 370)
        none.images = listOf("a", "b")
        none.measured(370)
        assertTrue(none.pager.isVisibleUpTo(none) && none.dots.isVisibleUpTo(none))
        assertTrue(none.pager.isUserInputEnabled)
    }

    @Test
    fun `clicks and labels of the pages`() {
        val clicks = mutableListOf<Int>()
        val gallery = gallery().onScreen(370)
        idle()
        val page = pages(gallery).first()
        assertFalse(page.isClickable)
        assertEquals("Photo 1 of 5", page.contentDescription)
        gallery.onImageClick = { clicks += it }
        gallery.measured(370)
        pages(gallery).first { it.contentDescription == "Photo 1 of 5" }.performClick()
        assertEquals(listOf(0), clicks)
        gallery.photoDescription = { index, count -> "Image ${index + 1} from $count" }
        gallery.measured(370)
        assertTrue(pages(gallery).any { it.contentDescription == "Image 1 from 5" })
        assertEquals("android.widget.Button", pages(gallery).first().node().className)
        assertEquals("android.widget.CheckBox", heart(gallery.apply { onFavoriteChange = {} }).node().className)
    }

    @Test
    fun `right to left turns the order`() {
        fun leftOf(gallery: PersonalizationProductGallery, index: Int): Int {
            gallery.pager.offscreenPageLimit = 1
            gallery.onScreen(370)
            idle()
            return IntArray(2).also(pages(gallery).first { it.contentDescription == "Photo ${index + 1} of 5" }::getLocationInWindow)[0]
        }
        assertTrue(gallery().let { leftOf(it, 1) > leftOf(it, 0) })
        context.supportRtl()
        assertTrue(gallery { layoutDirection = View.LAYOUT_DIRECTION_RTL }.let { leftOf(it, 1) < leftOf(it, 0) })
    }

    @Test
    fun `images come through the loader`() {
        gallery().onScreen(370)
        idle()
        assertTrue(loaded.contains("https://shop.test/0.jpg"))
        val before = loaded.size
        val other = gallery()
        other.onScreen(370)
        other.imageLoader = { view, _ -> view.setImageResource(R.drawable.personalization_ic_bags) }
        other.measured(370)
        assertTrue(pages(other).first().descendants<ImageView>().single().drawable != null)
        assertTrue(loaded.size > before)
    }
}
