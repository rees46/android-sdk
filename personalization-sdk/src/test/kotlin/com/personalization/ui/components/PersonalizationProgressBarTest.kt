package com.personalization.ui.components

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.test.core.app.ApplicationProvider
import com.personalization.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PersonalizationProgressBarTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private class Drawn : Canvas() {
        var track = 0
        var clipped = false
        var fill: Pair<Float, Float>? = null
        var fillColor = 0

        override fun drawPath(path: Path, paint: Paint) {
            track = paint.color
        }

        override fun clipPath(path: Path): Boolean {
            clipped = true
            return true
        }

        override fun drawRect(left: Float, top: Float, right: Float, bottom: Float, paint: Paint) {
            fill = left to right
            fillColor = paint.color
        }
    }

    private fun draw(value: Float): Drawn {
        val bar = PersonalizationProgressBar(context).apply { this.value = value }.measured(200)
        bar.assertSize(200, 8)
        return Drawn().also { bar.draw(it) }
    }

    @Test
    fun `the track and the fill`() {
        val half = draw(0.5f)
        assertEquals(context.token(R.color.personalization_line_generic_subtle), half.track)
        assertEquals(context.token(R.color.personalization_semantic_info), half.fillColor)
        assertEquals(0f to 100f, half.fill)
        assertTrue(half.clipped)
        assertEquals(0f to 200f, draw(1f).fill)
        assertEquals(null, draw(0f).fill)
        assertEquals(0f to 66f, draw(0.33f).fill)
    }

    @Test
    fun `out of range values`() {
        assertEquals(0f to 200f, draw(7f).fill)
        assertEquals(null, draw(-1f).fill)
        assertEquals(null, draw(Float.NaN).fill)
    }

    @Test
    fun `a reader gets the percent`() {
        val node = PersonalizationProgressBar(context).apply { value = 0.25f }.node()
        assertEquals("android.widget.ProgressBar", node.className)
        assertEquals(25f, node.rangeInfo.current, 0.01f)
        assertEquals(100f, node.rangeInfo.max, 0.01f)
    }
}
