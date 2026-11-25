package com.personalization.ui.components

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.os.Looper
import android.view.MotionEvent
import android.widget.FrameLayout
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
class PersonalizationHeartBadgeTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private class Drawn : Canvas() {
        val fills = mutableListOf<Int>()
        val borders = mutableListOf<Pair<Int, Float>>()
        var clipped = false

        override fun drawPath(path: Path, paint: Paint) {
            if (paint.style == Paint.Style.FILL) fills += paint.color else borders += paint.color to paint.strokeWidth
        }

        override fun clipPath(path: Path): Boolean {
            clipped = true
            return true
        }
    }

    private fun draw(heart: PersonalizationHeartBadge): Drawn = Drawn().also { heart.measured().draw(it) }

    @Test
    fun `empty is the background with an inner border of 2, checked is danger`() {
        val heart = PersonalizationHeartBadge(context)
        heart.measured().assertSize(24, 24)
        draw(heart).let {
            assertEquals(listOf(context.token(R.color.personalization_background_generic)), it.fills)
            // Half of the stroke is cut by the outline of the heart.
            assertEquals(listOf(context.token(R.color.personalization_line_generic) to 4f), it.borders)
            assertTrue(it.clipped)
        }
        heart.isChecked = true
        draw(heart).let {
            assertEquals(listOf(context.token(R.color.personalization_semantic_danger)), it.fills)
            assertEquals(emptyList<Pair<Int, Float>>(), it.borders)
        }
    }

    @Test
    fun `two sizes with the same border and the same touch area`() {
        val heart = PersonalizationHeartBadge(context).apply { size = PersonalizationHeartBadge.Size.LG }
        heart.measured().assertSize(32, 32)
        assertEquals(listOf(context.token(R.color.personalization_line_generic) to 4f), draw(heart).borders)
        heart.size = PersonalizationHeartBadge.Size.MD
        heart.measured().assertSize(24, 24)

        PersonalizationHeartBadge.Size.values().forEach { size ->
            var changed = 0
            val badge = PersonalizationHeartBadge(context).apply { this.size = size; onChange = { changed++ } }
            val frame = FrameLayout(context)
            frame.addView(badge, FrameLayout.LayoutParams(-2, -2).apply { leftMargin = 50; topMargin = 50 })
            frame.onScreen(200)
            frame.measured(200, 200)
            // 22 from the middle is in the 44 of the touch area, 24 is out of it.
            val middle = 50f + badge.width / 2f
            listOf(middle - 21f, middle + 21f, middle - 24f).forEach { y ->
                frame.touch(MotionEvent.ACTION_DOWN, middle, y)
                frame.touch(MotionEvent.ACTION_UP, middle, y)
                shadowOf(Looper.getMainLooper()).idle()
            }
            assertEquals(size.name, 2, changed)
        }
    }

    @Test
    @Config(qualifiers = "night")
    fun `empty in the dark theme`() {
        val drawn = draw(PersonalizationHeartBadge(context))
        assertEquals(listOf(0xFF0D0D0D.toInt()), drawn.fills)
        assertEquals(listOf(0x33FFFFFF to 4f), drawn.borders)
    }

    @Test
    fun `it is a button only with onChange`() {
        val heart = PersonalizationHeartBadge(context)
        assertFalse(heart.isClickable)
        heart.performClick()
        assertFalse(heart.isChecked)

        val changes = mutableListOf<Boolean>()
        heart.onChange = { changes += it }
        assertTrue(heart.isClickable)
        heart.performClick()
        heart.performClick()
        assertEquals(listOf(true, false), changes)
        heart.isEnabled = false
        heart.performClick()
        assertEquals(listOf(true, false), changes)
        heart.onChange = null
        assertFalse(heart.isClickable)
    }

    @Test
    fun `a screen reader gets the label and the state`() {
        val heart = PersonalizationHeartBadge(context).apply { onChange = {}; isChecked = true }
        val node = heart.node()
        assertEquals("android.widget.CheckBox", node.className)
        assertEquals("Favorite", node.contentDescription)
        assertTrue(node.isChecked)
    }
}
