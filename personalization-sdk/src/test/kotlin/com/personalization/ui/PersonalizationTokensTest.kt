package com.personalization.ui

import android.content.Context
import android.view.ContextThemeWrapper
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.test.core.app.ApplicationProvider
import com.personalization.R
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The values of the design file, light and dark, and that a host theme can override each new token. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PersonalizationTokensTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun value(id: Int): String = "%08X".format(ContextCompat.getColor(context, id))

    private fun check(vararg expected: Pair<Int, Long>) = expected.forEach { (id, color) ->
        assertEquals(context.resources.getResourceEntryName(id), "%08X".format(color), value(id))
    }

    @Test
    fun `light values`() = check(
        R.color.personalization_background_input to 0xFFFFFFFF,
        R.color.personalization_semantic_neutral_subtle to 0xFFCCCCCC,
        R.color.personalization_semantic_success to 0xFF16AE13,
        R.color.personalization_semantic_info_heavy to 0xFF0068B2,
        R.color.personalization_semantic_info_subtle to 0xFF32B9FF,
        R.color.personalization_semantic_warning_heavy to 0xFFAF4A09,
        R.color.personalization_semantic_warning_subtle to 0xFFFFAE5C,
        R.color.personalization_semantic_success_heavy to 0xFF0A770A,
        R.color.personalization_semantic_success_subtle to 0xFF71FF6A,
        R.color.personalization_semantic_danger_heavy to 0xFF9A0000,
        R.color.personalization_semantic_danger_subtle to 0xFFFF8C8C,
        R.color.personalization_semantic_neutral to 0xFF737373,
        R.color.personalization_semantic_neutral_heavy to 0xFF262626,
        R.color.personalization_neutral_200 to 0x33000000,
        R.color.personalization_neutral_300 to 0x4D000000,
        R.color.personalization_neutral_400 to 0x66000000,
        R.color.personalization_neutral_500 to 0x80000000,
        R.color.personalization_neutral_600 to 0x99000000,
        R.color.personalization_neutral_700 to 0xB2000000,
        R.color.personalization_neutral_800 to 0xCC000000,
        R.color.personalization_neutral_900 to 0xE5000000,
        R.color.personalization_neutral_50_solid to 0xFFF2F2F2,
        R.color.personalization_neutral_100_solid to 0xFFE5E5E5,
        R.color.personalization_neutral_200_solid to 0xFFCCCCCC,
        R.color.personalization_neutral_300_solid to 0xFFB2B2B2,
        R.color.personalization_neutral_400_solid to 0xFF8C8C8C,
        R.color.personalization_neutral_500_solid to 0xFF737373,
        R.color.personalization_neutral_600_solid to 0xFF4D4D4D,
        R.color.personalization_neutral_700_solid to 0xFF333333,
        R.color.personalization_neutral_800_solid to 0xFF262626,
        R.color.personalization_neutral_900_solid to 0xFF0D0D0D,
        R.color.personalization_brand_secondary to 0xFF737373,
        R.color.personalization_brand_secondary_heavy to 0xFF262626,
        R.color.personalization_brand_secondary_subtle to 0xA6737373,
        R.color.personalization_brand_primary_heavy to 0xFF004BC0,
        R.color.personalization_brand_primary_subtle to 0xA6007DF2,
        R.color.personalization_brand_white to 0xFFFFFFFF,
        R.color.personalization_brand_black to 0xFF000000,
        R.color.personalization_brand_background to 0xFFF2F2F2,
        R.color.personalization_background_survey to 0x80FFFFFF
    )

    @Test
    @Config(qualifiers = "night")
    fun `dark values`() = check(
        R.color.personalization_background_input to 0xFF0D0D0D,
        R.color.personalization_semantic_neutral_subtle to 0xFF333333,
        R.color.personalization_semantic_success to 0xFF16AE13,
        R.color.personalization_semantic_info_heavy to 0xFF32B9FF,
        R.color.personalization_semantic_info_subtle to 0xFF0068B2,
        R.color.personalization_semantic_warning_heavy to 0xFFFFAE5C,
        R.color.personalization_semantic_warning_subtle to 0xFFAF4A09,
        R.color.personalization_semantic_success_heavy to 0xFF71FF6A,
        R.color.personalization_semantic_success_subtle to 0xFF0A770A,
        R.color.personalization_semantic_danger_heavy to 0xFFFF8C8C,
        R.color.personalization_semantic_danger_subtle to 0xFF9A0000,
        R.color.personalization_semantic_neutral to 0xFF737373,
        R.color.personalization_semantic_neutral_heavy to 0xFFCCCCCC,
        R.color.personalization_neutral_200 to 0x33FFFFFF,
        R.color.personalization_neutral_300 to 0x4DFFFFFF,
        R.color.personalization_neutral_400 to 0x66FFFFFF,
        R.color.personalization_neutral_500 to 0x80FFFFFF,
        R.color.personalization_neutral_600 to 0x99FFFFFF,
        R.color.personalization_neutral_700 to 0xB2FFFFFF,
        R.color.personalization_neutral_800 to 0xCCFFFFFF,
        R.color.personalization_neutral_900 to 0xE5FFFFFF,
        R.color.personalization_neutral_50_solid to 0xFF0D0D0D,
        R.color.personalization_neutral_100_solid to 0xFF1A1A1A,
        R.color.personalization_neutral_200_solid to 0xFF262626,
        R.color.personalization_neutral_300_solid to 0xFF333333,
        R.color.personalization_neutral_400_solid to 0xFF4D4D4D,
        R.color.personalization_neutral_500_solid to 0xFF737373,
        R.color.personalization_neutral_600_solid to 0xFF8C8C8C,
        R.color.personalization_neutral_700_solid to 0xFFB2B2B2,
        R.color.personalization_neutral_800_solid to 0xFFCCCCCC,
        R.color.personalization_neutral_900_solid to 0xFFF2F2F2,
        R.color.personalization_brand_secondary to 0xFF737373,
        R.color.personalization_brand_secondary_heavy to 0xFFCCCCCC,
        R.color.personalization_brand_secondary_subtle to 0xA6737373,
        R.color.personalization_brand_primary_heavy to 0xFF32AFFF,
        R.color.personalization_brand_primary_subtle to 0xA6007DF2,
        R.color.personalization_brand_white to 0xFFFFFFFF,
        R.color.personalization_brand_black to 0xFF000000,
        R.color.personalization_brand_background to 0xFF0D0D0D,
        R.color.personalization_background_survey to 0x80000000
    )

    @Test
    fun `the opacity of a disabled control`() {
        assertEquals(0.55f, ResourcesCompat.getFloat(context.resources, R.dimen.personalization_opacity_disabled), 0.001f)
    }

    /** A token with no pair in the theme map cannot be overridden; a wrong pair gives another colour. */
    @Test
    fun `every new colour resolves through the theme to its own default`() {
        val themed = ContextThemeWrapper(context, R.style.Theme_Personalization)
        val colors = R.color::class.java.fields
            .filter { it.name.startsWith("personalization_") }
            .filter { it.name.contains("_solid") || it.name.contains("heavy") || it.name.contains("_subtle") }
        assertEquals(true, colors.size >= 25)
        colors.forEach { field ->
            val id = field.getInt(null)
            val attribute = "personalizationColor" + field.name.removePrefix("personalization_")
                .split('_').joinToString("") { it.replaceFirstChar(Char::uppercaseChar) }
            assertEquals(attribute, true, R.attr::class.java.fields.any { it.name == attribute })
            assertEquals(field.name, ContextCompat.getColor(themed, id), PersonalizationTheme.color(themed, id))
        }
    }
}
