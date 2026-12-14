package com.personalization.ui.widgets

import android.app.Activity
import android.content.Context
import android.graphics.Typeface
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import com.personalization.LogLevel
import com.personalization.SdkLogHandler
import com.personalization.SdkLogMessage
import com.personalization.logs.SdkLogs
import com.personalization.stories.models.Slide
import com.personalization.stories.models.elements.TextBlockElement
import com.personalization.ui.components.PersonalizationStoryTextBlock
import java.util.concurrent.Executor
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** DEV-4947: the font of the project in a text block by its name, the base family without it, any font size. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class StoriesFontsTest {

    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val regular = Typeface.create("serif", Typeface.NORMAL)
    private val boldFile = Typeface.create("monospace", Typeface.NORMAL)
    private val italicFile = Typeface.create("cursive", Typeface.NORMAL)
    private val logs = mutableListOf<SdkLogMessage>()
    private val defaultExecutor = SdkLogs.handlerExecutor

    /** Fonts of a fake app: resources by name and asset files. */
    private class FakeSource(
        val resources: Map<String, Typeface> = emptyMap(),
        val files: Map<String, Typeface> = emptyMap()
    ) : StoriesFonts.Source {
        val asked = mutableListOf<String>()
        override fun resource(name: String): Typeface? = resources[name].also { asked += "res:$name" }
        override fun assets(): List<String> = files.keys.toList()
        override fun asset(path: String): Typeface? = files[path].also { asked += "asset:$path" }
    }

    private var source = FakeSource()

    @Before
    fun setUp() {
        StoriesFonts.reset()
        StoriesFonts.source = { _: Context -> source }
        SdkLogs.handlerExecutor = Executor { it.run() }
        SdkLogs.handler = SdkLogHandler { logs += it }
    }

    @After
    fun tearDown() {
        StoriesFonts.source = null
        StoriesFonts.reset()
        SdkLogs.handler = null
        SdkLogs.handlerExecutor = defaultExecutor
    }

    @Test
    fun `the name is cleaned as the dashboard allows it and maps to a resource name`() {
        assertEquals("Tele2 Sans", StoriesFonts.clean("  \"Tele2 Sans\" "))
        assertNull(StoriesFonts.clean(" "))
        assertNull(StoriesFonts.clean(null))
        assertEquals(64, StoriesFonts.clean("a".repeat(80))!!.length)
        assertEquals("tele2_sans", StoriesFonts.resourceName("Tele2 Sans"))
        assertEquals("pt_root_ui_1_0", StoriesFonts.resourceName("PT-Root UI.1.0"))
    }

    @Test
    fun `a font resource is found by the name, bold and italic files are its styles, others are drawn by the system`() {
        source = FakeSource(resources = mapOf("tele2_sans" to regular, "tele2_sans_bold" to boldFile))
        val plain = StoriesFonts.resolve(activity, "Tele2 Sans", bold = false, italic = false)!!
        assertSame(regular, plain.typeface)
        assertEquals(Typeface.NORMAL, plain.style)
        val bold = StoriesFonts.resolve(activity, "Tele2 Sans", bold = true, italic = false)!!
        assertSame(boldFile, bold.typeface)
        assertEquals(Typeface.NORMAL, bold.style)
        val italic = StoriesFonts.resolve(activity, "Tele2 Sans", bold = false, italic = true)!!
        assertSame("no italic file: the regular one, slanted by the system", regular, italic.typeface)
        assertEquals(Typeface.ITALIC, italic.style)
        val both = StoriesFonts.resolve(activity, "Tele2 Sans", bold = true, italic = true)!!
        assertSame(boldFile, both.typeface)
        assertEquals(Typeface.ITALIC, both.style)
    }

    @Test
    fun `one font family resource gives its own styles`() {
        source = FakeSource(resources = mapOf("brand" to regular))
        val bold = StoriesFonts.resolve(activity, "Brand", bold = true, italic = false)!!
        assertSame(regular, bold.typeface)
        assertEquals("the family picks its bold font", Typeface.BOLD, bold.style)
    }

    @Test
    fun `an asset is found in fonts or in the root whatever the case and spaces, with its bold and italic files`() {
        source = FakeSource(files = mapOf(
            "fonts/Tele2Sans-Regular.ttf" to regular,
            "fonts/Tele2Sans-Bold.otf" to boldFile,
            "Tele2Sans-Italic.ttf" to italicFile
        ))
        assertSame(regular, StoriesFonts.resolve(activity, "Tele2 Sans", bold = false, italic = false)!!.typeface)
        assertSame(boldFile, StoriesFonts.resolve(activity, "Tele2 Sans", bold = true, italic = false)!!.typeface)
        assertSame(italicFile, StoriesFonts.resolve(activity, "Tele2 Sans", bold = false, italic = true)!!.typeface)

        StoriesFonts.reset()
        source = FakeSource(files = mapOf("fonts/my_font.otf" to regular))
        assertSame(regular, StoriesFonts.resolve(activity, "My Font", bold = false, italic = false)!!.typeface)
    }

    @Test
    fun `a missing font is null, looked up and logged once per name`() {
        assertNull(StoriesFonts.resolve(activity, "Tele2 Sans", bold = false, italic = false))
        val asked = source.asked.size
        assertNull(StoriesFonts.resolve(activity, "Tele2 Sans", bold = true, italic = false))
        assertEquals("looked up once", asked, source.asked.size)
        assertNull(StoriesFonts.resolve(activity, "Other", bold = false, italic = false))
        val warnings = logs.filter { it.level == LogLevel.WARNING && it.message.contains("font") }
        assertEquals(2, warnings.size)
        assertTrue(warnings[0].message.contains("Tele2 Sans"))
    }

    @Test
    fun `the text block draws the font of the project, without it the base family of the same size`() {
        source = FakeSource(resources = mapOf("tele2_sans" to regular))
        val own = block(""""font_family":"Tele2 Sans","font_type":"sans-serif","font_size":"17","bold":true""")
        assertSame(regular, own.fontTypeface)
        assertEquals(Typeface.BOLD, own.fontStyle)
        assertEquals(17f, own.textSizeSp)

        val missing = block(""""font_family":"Nope","font_type":"serif","font_size":"17"""")
        assertEquals("serif", missing.fontFamily)
        assertSame(Typeface.SERIF, missing.typeface)
        assertEquals(17f, missing.textSizeSp)
        assertTrue("the block is laid out", missing.width > 0 && missing.height > 0)

        // The old feed knows no font_family.
        val old = block(""""font_family":"Tele2 Sans","font_type":"serif"""", v3 = false)
        assertSame(Typeface.SERIF, old.typeface)
    }

    @Test
    fun `any font size from 8 to 96 is kept, not only the old list`() {
        for (size in listOf(8, 13, 17, 41, 96)) {
            assertEquals(size.toFloat(), block(""""font_size":"$size"""").textSizeSp)
            assertEquals(size.toFloat(), block(""""font_size":$size""", v3 = false).textSizeSp)
        }
        val element = TextBlockElement(JSONObject("""{"type":"text_block","font_family":" Tele2 Sans ","font_type":"serif"}"""))
        assertEquals("Tele2 Sans", element.fontFamily)
        assertNull(TextBlockElement(JSONObject("""{"type":"text_block","font_type":"serif"}""")).fontFamily)
    }

    private fun block(json: String, v3: Boolean = true): PersonalizationStoryTextBlock {
        val slide = Slide(JSONObject("""{"id":"1","type":"","elements":[{"type":"text_block","text_input":"Hi",$json}]}"""))
        val view = StorySlideView(activity, 0, 0, slide, 1, TestStorySlideHost(v3))
        activity.setContentView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        shadowOf(Looper.getMainLooper()).idle()
        return all(view).filterIsInstance<PersonalizationStoryTextBlock>().first()
    }

    private fun all(view: View): List<View> =
        if (view !is ViewGroup) listOf(view) else listOf(view) + (0 until view.childCount).flatMap { all(view.getChildAt(it)) }
}
