package com.personalization.ui.components

import android.app.Activity
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.personalization.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PersonalizationReviewPhotoViewerTest {

    private val activity: Activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val loaded = mutableListOf<String>()

    private fun viewer(count: Int = 5, configure: PersonalizationReviewPhotoViewer.() -> Unit = {}) =
        PersonalizationReviewPhotoViewer(activity).apply {
            imageLoader = { _, url -> loaded += url }
            photos = List(count) { "content://photos.test/$it" }
            configure()
        }

    private fun PersonalizationReviewPhotoViewer.shown() = apply {
        show()
        idle()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun root(viewer: PersonalizationReviewPhotoViewer) = viewer.pager.parent as FrameLayout
    private fun button(viewer: PersonalizationReviewPhotoViewer, label: String) =
        root(viewer).descendants<PersonalizationButton>().single { it.contentDescription == label }
    private fun icon(button: PersonalizationButton) = button.descendants<ImageView>().first { it.visibility == View.VISIBLE }
    private fun fill(button: PersonalizationButton, vararg state: Int): Int? {
        val background = button.background as StateListDrawable
        background.state = state
        return (background.current as GradientDrawable).color?.defaultColor
    }

    private fun check() {
        val viewer = viewer { onRemove = {} }.shown()
        assertEquals(0xFF000000.toInt(), (root(viewer).background as ColorDrawable).color)
        val back = button(viewer, "Back")
        back.measured().assertSize(40, 40)
        assertEquals(0x0DFFFFFF, fill(back, android.R.attr.state_enabled))
        assertEquals(0xFFFFFFFF.toInt(), icon(back).tint)
        val remove = button(viewer, "Remove")
        remove.measured().assertSize(40, 40)
        assertEquals(0xFFE51919.toInt(), fill(remove, android.R.attr.state_enabled))
        assertEquals(0xFFFFFFFF.toInt(), icon(remove).tint)
        assertEquals(R.drawable.personalization_ic_trash_can_alt, shadowOf(icon(remove).drawable).createdFromResId)
        assertTrue(viewer.dots.onDark)
        assertEquals(PersonalizationDots.DotsView.BAR, viewer.dots.dotsView)
        assertEquals(0x80FFFFFF.toInt(), viewer.dots.getChildAt(1).fill())
        assertFalse(WindowCompat.getInsetsController(viewer.window!!, viewer.window!!.decorView).isAppearanceLightStatusBars)
    }

    @Test
    fun `black with light controls in the light theme`() = check()

    @Test
    @Config(qualifiers = "night")
    fun `black with light controls in the dark theme`() = check()

    private fun insets(viewer: PersonalizationReviewPhotoViewer, top: Int, bottom: Int) {
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.systemBars(), Insets.of(0, top, 0, bottom))
            .build()
        ViewCompat.dispatchApplyWindowInsets(root(viewer), insets)
    }

    @Test
    fun `the places of the parts — the design's screen`() {
        val viewer = viewer { onRemove = {} }
        insets(viewer, top = 62, bottom = 34)
        val root = root(viewer).measured(402, 874)
        val back = button(viewer, "Back")
        assertEquals(16 to 78, back.left to back.top)
        // Photos between the top inset and the bottom block, the block of 144 over a space of 64.
        assertEquals(62 to 666, viewer.pager.top to viewer.pager.bottom)
        assertEquals(666 to 810, viewer.bottom.top to viewer.bottom.bottom)
        assertEquals(402, viewer.pager.width)
        val remove = button(viewer, "Remove")
        assertEquals(32, remove.top - viewer.dots.bottom)
        // Bars from 700 to 704, the delete button from 744 to 784 — as on the design's screen.
        assertEquals(700 to 4, viewer.bottom.top + viewer.dots.top + viewer.dots.getChildAt(0).top to viewer.dots.getChildAt(0).height)
        assertEquals(744 to 784, viewer.bottom.top + remove.top to viewer.bottom.top + remove.bottom)
        assertEquals(201, remove.left + remove.width / 2)
        // A larger inset wins over the space.
        insets(viewer, top = 0, bottom = 100)
        root.measured(402, 874)
        assertEquals(774, viewer.bottom.bottom)
        assertEquals(16, back.top)
    }

    @Test
    fun `dots for several photos, the delete button with a callback`() {
        val one = viewer(1)
        assertEquals(View.GONE, one.dots.visibility)
        assertFalse(one.pager.isUserInputEnabled)
        assertEquals(View.GONE, button(one, "Remove").visibility)
        one.onRemove = {}
        assertEquals(View.VISIBLE, button(one, "Remove").visibility)
        assertEquals(0, (button(one, "Remove").layoutParams as ViewGroup.MarginLayoutParams).topMargin)
        one.photos = listOf("a", "b")
        assertEquals(View.VISIBLE, one.dots.visibility)
        assertEquals(2, one.dots.count)
        assertTrue(one.pager.isUserInputEnabled)
    }

    @Test
    fun `paging by the user and by the host`() {
        val indexes = mutableListOf<Int>()
        val viewer = viewer { selectedIndex = 1; onIndexChange = { indexes += it } }.shown()
        assertEquals(1 to 1, viewer.pager.currentItem to viewer.dots.selectedIndex)
        viewer.pager.setCurrentItem(3, false)
        idle()
        assertEquals(listOf(3), indexes)
        viewer.selectedIndex = 0
        idle()
        assertEquals(0 to listOf(3), viewer.pager.currentItem to indexes)
    }

    @Test
    fun `delete reports the photo, the host gives the new list, an empty one closes`() {
        val removed = mutableListOf<Int>()
        var closed = 0
        val viewer = viewer(3) { selectedIndex = 2; onRemove = { removed += it }; onClose = { closed++ } }.shown()
        button(viewer, "Remove").performClick()
        assertEquals(listOf(2), removed)
        assertEquals(3, viewer.photos.size)
        viewer.photos = viewer.photos.dropLast(1)
        idle()
        assertEquals(1, viewer.selectedIndex)
        assertTrue(viewer.isShowing)
        viewer.photos = emptyList()
        assertFalse(viewer.isShowing)
        assertEquals(1, closed)
    }

    @Test
    fun `closed by the button and by system back, once`() {
        var closed = 0
        val viewer = viewer { onClose = { closed++ } }.shown()
        button(viewer, "Back").performClick()
        assertFalse(viewer.isShowing)
        assertEquals(1, closed)
        viewer.dismiss()
        assertEquals(1, closed)
        val other = viewer { onClose = { closed++ } }.shown()
        @Suppress("DEPRECATION")
        other.onBackPressed()
        assertFalse(other.isShowing)
        assertEquals(2, closed)
    }

    @Test
    fun `an empty list shown by mistake closes itself`() {
        var closed = 0
        val viewer = viewer(0) { onClose = { closed++ } }.shown()
        assertFalse(viewer.isShowing)
        assertEquals(1, closed)
    }

    @Test
    fun `photos are fitted, loaded and labelled`() {
        val viewer = viewer().shown()
        val page = viewer.pager.descendants<ImageView>().first()
        assertEquals(ImageView.ScaleType.FIT_CENTER, page.scaleType)
        assertEquals("Photo 1 of 5", page.contentDescription)
        assertTrue(loaded.contains("content://photos.test/0"))
        viewer.photoDescription = { index, _ -> "Image ${index + 1}" }
        idle()
        root(viewer).measured(402, 874)
        assertTrue(viewer.pager.descendants<ImageView>().any { it.contentDescription == "Image 1" })
    }
}
