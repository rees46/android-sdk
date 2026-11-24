package com.personalization.ui.components

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.Switch
import androidx.test.core.app.ApplicationProvider
import com.personalization.R
import com.personalization.ui.components.PersonalizationToggle.Size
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
class PersonalizationToggleTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private class Drawn : Canvas() {
        var track = 0
        var trackRect = RectF()
        var knob = 0
        var knobX = 0f
        var knobRadius = 0f
        var layerAlpha: Int? = null

        override fun drawRoundRect(rect: RectF, rx: Float, ry: Float, paint: Paint) {
            track = paint.color
            trackRect = RectF(rect)
        }

        override fun drawCircle(cx: Float, cy: Float, radius: Float, paint: Paint) {
            knob = paint.color
            knobX = cx
            knobRadius = radius
        }

        override fun saveLayerAlpha(left: Float, top: Float, right: Float, bottom: Float, alpha: Int): Int {
            layerAlpha = alpha
            return 1
        }

        override fun restoreToCount(saveCount: Int) = Unit
    }

    private fun draw(toggle: PersonalizationToggle): Drawn = Drawn().also { toggle.measured().draw(it) }

    @Test
    fun `on and off colours`() {
        val toggle = PersonalizationToggle(context)
        draw(toggle).let {
            assertEquals(context.token(R.color.personalization_semantic_neutral_subtle), it.track)
            assertEquals(context.token(R.color.personalization_text_hint), it.knob)
            assertEquals(null, it.layerAlpha)
        }
        toggle.isChecked = true
        draw(toggle).let {
            assertEquals(context.token(R.color.personalization_brand_primary), it.track)
            assertEquals(context.token(R.color.personalization_text_light_primary), it.knob)
        }
    }

    @Test
    @Config(qualifiers = "night")
    fun `off in the dark theme`() {
        val off = draw(PersonalizationToggle(context))
        assertEquals(0xFF333333.toInt(), off.track)
        assertEquals(0x80FFFFFF.toInt(), off.knob)
    }

    @Test
    fun `sizes and the way of the knob`() {
        fun check(size: Size, width: Int, height: Int, knob: Int) {
            val toggle = PersonalizationToggle(context).apply { this.size = size }
            toggle.measured().assertSize(width, height)
            val off = draw(toggle)
            assertEquals(knob / 2f, off.knobRadius, 0.01f)
            assertEquals(4 + knob / 2f, off.knobX, 0.01f)
            toggle.isChecked = true
            assertEquals(width - 4 - knob / 2f, draw(toggle).knobX, 0.01f)
        }
        check(Size.MD, 56, 32, 24)
        check(Size.SM, 42, 24, 16)
    }

    @Test
    fun `a disabled toggle is the same toggle at 55 percent and does not switch`() {
        val toggle = PersonalizationToggle(context).apply { isEnabled = false }
        val changes = mutableListOf<Boolean>()
        toggle.onCheckedChange = { changes += it }
        assertEquals((0.55f * 255).toInt(), draw(toggle).layerAlpha)
        assertFalse(toggle.performClick())
        assertEquals(emptyList<Boolean>(), changes)
        assertFalse(toggle.isChecked)
    }

    @Test
    fun `a tap switches and reports, the host's own change does not report`() {
        val toggle = PersonalizationToggle(context)
        val changes = mutableListOf<Boolean>()
        toggle.onCheckedChange = { changes += it }
        toggle.performClick()
        toggle.performClick()
        toggle.isChecked = true
        assertEquals(listOf(true, false), changes)
    }

    @Test
    fun `the knob moves with an animation on screen and at once off screen`() {
        val off = PersonalizationToggle(context).apply { isChecked = true }
        assertEquals(1f, off.progress, 0f)

        val shown = PersonalizationToggle(context).onScreen()
        shown.isChecked = true
        assertTrue(shown.progress < 1f)
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(500))
        assertEquals(1f, shown.progress, 0f)
    }

    @Test
    fun `a screen reader gets a switch with its state`() {
        val toggle = PersonalizationToggle(context).apply { contentDescription = "Email" }
        assertEquals(Switch::class.java.name, toggle.node().className)
        assertTrue(toggle.node().isCheckable)
        assertFalse(toggle.node().isChecked)
        toggle.isChecked = true
        assertTrue(toggle.node().isChecked)
        assertEquals("Email", toggle.node().contentDescription)
    }

    /** 42x24 in a tight frame inside a larger one: a touch 8 dp above the control is still its. */
    @Test
    fun `the touch area is at least 44 dp`() {
        val toggle = PersonalizationToggle(context).apply { size = Size.SM }
        val tight = FrameLayout(context).apply { addView(toggle, FrameLayout.LayoutParams(42, 24)) }
        val outer = FrameLayout(context).apply {
            addView(tight, FrameLayout.LayoutParams(42, 24).apply { leftMargin = 50; topMargin = 50 })
        }
        outer.onScreen(200)
        outer.measure(
            View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY)
        )
        outer.layout(0, 0, 200, 200)

        fun tap(x: Float, y: Float) {
            outer.touch(MotionEvent.ACTION_DOWN, x, y)
            outer.touch(MotionEvent.ACTION_UP, x, y)
            shadowOf(Looper.getMainLooper()).idle()
        }
        tap(60f, 42f)
        assertTrue(toggle.isChecked)
        tap(60f, 38f)
        assertTrue("out of the area", toggle.isChecked)
        tap(60f, 82f)
        assertFalse(toggle.isChecked)
        toggle.isEnabled = false
        tap(60f, 42f)
        assertFalse(toggle.isChecked)
    }
}
