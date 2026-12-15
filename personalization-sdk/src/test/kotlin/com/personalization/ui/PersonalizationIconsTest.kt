package com.personalization.ui

import android.content.Context
import androidx.appcompat.content.res.AppCompatResources
import androidx.test.core.app.ApplicationProvider
import com.personalization.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The icons of the design file parse as vectors and keep the box they were drawn in. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PersonalizationIconsTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private val icons = mapOf(
        R.drawable.personalization_ic_angle_large_down to 24,
        R.drawable.personalization_ic_angle_large_left to 24,
        R.drawable.personalization_ic_angle_large_up to 20,
        R.drawable.personalization_ic_angle_right to 32,
        R.drawable.personalization_ic_arrow_out_up_right to 20,
        R.drawable.personalization_ic_arrow_right to 24,
        R.drawable.personalization_ic_arrow_to_top_bar to 24,
        R.drawable.personalization_ic_bags to 32,
        R.drawable.personalization_ic_check_circle to 80,
        R.drawable.personalization_ic_check_large to 20,
        R.drawable.personalization_ic_check_rosette to 80,
        R.drawable.personalization_ic_envelope to 32,
        R.drawable.personalization_ic_exclamation_circle to 48,
        R.drawable.personalization_ic_eye_slash to 32,
        R.drawable.personalization_ic_heart to 20,
        R.drawable.personalization_ic_heart_fill to 24,
        R.drawable.personalization_ic_log_out to 32,
        R.drawable.personalization_ic_message_center to 32,
        R.drawable.personalization_ic_message_left_check to 24,
        R.drawable.personalization_ic_minus_large to 24,
        R.drawable.personalization_ic_pen_paper to 24,
        R.drawable.personalization_ic_plus_large to 24,
        R.drawable.personalization_ic_shopping_cart to 24,
        R.drawable.personalization_ic_star to 20,
        R.drawable.personalization_ic_trash_can_alt to 24,
        R.drawable.personalization_ic_trash_can_alt_fill to 16,
        R.drawable.personalization_ic_user_hexagon to 24
    )

    @Test
    fun `all twenty seven icons load in their own box`() {
        assertEquals(27, icons.size)
        icons.forEach { (id, side) ->
            val name = context.resources.getResourceEntryName(id)
            val icon = AppCompatResources.getDrawable(context, id)
            assertNotNull(name, icon)
            val px = (side * context.resources.displayMetrics.density).toInt()
            assertEquals(name, px, icon!!.intrinsicWidth)
            assertEquals(name, px, icon.intrinsicHeight)
        }
    }
}
