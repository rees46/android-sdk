package com.personalization.ui.components

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.personalization.R
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PersonalizationDotsTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun colors(dots: PersonalizationDots): List<Int?> = (0 until dots.childCount).map { dots.getChildAt(it).fill() }

    private fun check() {
        val dots = PersonalizationDots(context).apply { count = 3; selectedIndex = 1 }
        val brand = context.token(R.color.personalization_brand_primary)
        val line = context.token(R.color.personalization_line_generic)
        val light = context.token(R.color.personalization_text_light_hint)
        assertEquals(listOf(line, brand, line), colors(dots))
        dots.onDark = true
        assertEquals(listOf(light, brand, light), colors(dots))
        dots.selectedIndex = 2
        assertEquals(listOf(light, light, brand), colors(dots))
        dots.count = 4
        assertEquals(listOf(light, light, brand, light), colors(dots))
        dots.onDark = false
        assertEquals(listOf(line, line, brand, line), colors(dots))
    }

    @Test
    fun `on dark in the light theme`() = check()

    @Test
    @Config(qualifiers = "night")
    fun `on dark in the dark theme`() = check()
}
