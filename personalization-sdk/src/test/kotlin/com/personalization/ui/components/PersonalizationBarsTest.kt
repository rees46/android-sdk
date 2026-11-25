package com.personalization.ui.components

import android.content.Context
import android.graphics.Outline
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.personalization.R
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The modal bar and the alert bar. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PersonalizationBarsTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun corners(view: View): FloatArray = (view.background as GradientDrawable).cornerRadii!!

    /** The content is cut by the upper corners; the lower ones of the outline are below the bar. */
    private fun assertClips(bar: View) {
        assertTrue(bar.clipToOutline)
        val outline = Outline().also { bar.outlineProvider.getOutline(bar, it) }
        val rect = Rect()
        assertTrue(outline.canClip() && outline.getRect(rect))
        val radius = context.resources.getDimension(R.dimen.personalization_radius_modal)
        assertEquals(radius, outline.radius, 0.01f)
        assertEquals(Rect(0, 0, bar.width, bar.height + radius.toInt()), rect)
    }

    private val top = context.resources.getDimension(R.dimen.personalization_radius_modal)
        .let { floatArrayOf(it, it, it, it, 0f, 0f, 0f, 0f) }

    @Test
    fun `the modal bar — surface, paddings and a gap between whatever is in it`() = checkModal()

    @Test
    @Config(qualifiers = "night")
    fun `the modal bar in the dark theme`() = checkModal()

    private fun checkModal() {
        val bar = PersonalizationModalBar(context)
        bar.addView(View(context), 50, 40)
        bar.addView(View(context), 60, 40)
        bar.measured()
        bar.assertPadding(20, 16, 20, 16)
        // Dark in both themes, and so is what the host makes with the bar's context.
        assertEquals(0xFF333333.toInt(), bar.fill())
        assertEquals(0xFFFFFFFF.toInt(), bar.context.token(R.color.personalization_text_primary))
        assertArrayEquals(top, corners(bar), 0.01f)
        assertClips(bar)
        bar.assertSize(20 + 50 + 20 + 60 + 20, 72)
        assertEquals(20, bar.getChildAt(1).left - bar.getChildAt(0).right)
    }

    @Test
    fun `the alert bar is dark in the light theme`() = checkAlert()

    @Test
    @Config(qualifiers = "night")
    fun `the alert bar is dark in the dark theme`() = checkAlert()

    private fun checkAlert() {
        val bar = PersonalizationAlertBar(context).apply { text = "Keep one channel" }.measured(381)
        bar.assertPadding(20, 16, 20, 16)
        assertEquals(0xFF333333.toInt(), bar.fill())
        assertArrayEquals(top, corners(bar), 0.01f)
        assertClips(bar)
        val label = bar.descendants<TextView>().single()
        assertEquals("%08X".format(0xCCFFFFFF.toInt()), "%08X".format(label.currentTextColor))
        val (icon, close) = bar.descendants<ImageView>()
        icon.assertSize(48, 48)
        close.assertSize(32, 32)
        assertEquals(0xFFFFAE5C.toInt(), icon.tint)
        assertEquals(0xCCFFFFFF.toInt(), close.tint)
        // The icon and the cross are faded by the layer, the message is not.
        assertEquals(listOf(0.65f, 0.65f, 1f), listOf(icon.alpha, close.alpha, label.alpha))
        assertEquals(R.drawable.personalization_ic_exclamation_circle, shadowOf(icon.drawable).createdFromResId)
        assertEquals(R.drawable.personalization_ic_cross, shadowOf(close.drawable).createdFromResId)
        assertEquals(listOf(76, 381 - 20 - 32 - 8), listOf(label.left, label.right))
    }

    @Test
    fun `the cross of the alert bar`() {
        val bar = PersonalizationAlertBar(context).apply { text = "Keep one channel" }
        var closed = 0
        bar.onClose = { closed++ }
        val close = bar.descendants<ImageView>().last()
        close.performClick()
        assertEquals(1, closed)
        assertEquals("Close", close.contentDescription)
        assertEquals("android.widget.Button", close.node().className)
        bar.showClose = false
        assertEquals(View.GONE, close.visibility)
    }
}
