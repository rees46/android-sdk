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
class PersonalizationBadgeTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun badge(
        view: PersonalizationBadge.BadgeView? = null,
        size: PersonalizationBadge.Size = PersonalizationBadge.Size.MD
    ) = PersonalizationBadge(context).apply {
        text = "5"
        this.size = size
        view?.let { badgeView = it }
    }

    private val light = R.color.personalization_text_light_primary

    @Test
    fun `the default theme stays warning`() {
        assertEquals(PersonalizationBadge.BadgeView.WARNING, badge().badgeView)
        assertEquals(context.token(R.color.personalization_semantic_warning), badge().fill())
    }

    @Test
    fun `each theme has its fill, all texts are light except secondary`() {
        val expected = mapOf(
            PersonalizationBadge.BadgeView.PRIMARY to (R.color.personalization_brand_primary to light),
            PersonalizationBadge.BadgeView.SECONDARY to
                (R.color.personalization_semantic_neutral_subtle to R.color.personalization_text_primary),
            PersonalizationBadge.BadgeView.SUCCESS to (R.color.personalization_semantic_success to light),
            PersonalizationBadge.BadgeView.INFO to (R.color.personalization_semantic_info to light),
            PersonalizationBadge.BadgeView.WARNING to (R.color.personalization_semantic_warning to light),
            PersonalizationBadge.BadgeView.DANGER to (R.color.personalization_semantic_danger to light)
        )
        assertEquals(PersonalizationBadge.BadgeView.values().toSet(), expected.keys)
        expected.forEach { (view, colors) ->
            val badge = badge(view)
            assertEquals(view.name, context.token(colors.first), badge.fill())
            assertEquals(view.name, context.token(colors.second), badge.currentTextColor)
        }
    }

    @Test
    @Config(qualifiers = "night")
    fun `secondary in the dark theme`() {
        val badge = badge(PersonalizationBadge.BadgeView.SECONDARY)
        assertEquals(0xFF333333.toInt(), badge.fill())
        assertEquals(0xFFFFFFFF.toInt(), badge.currentTextColor)
    }

    @Test
    fun `sizes, and a single digit stands in a square`() {
        fun check(size: PersonalizationBadge.Size, side: Int, padH: Int, padV: Int, sp: Int, line: Int, radius: Int) {
            val badge = badge(PersonalizationBadge.BadgeView.PRIMARY, size).measured()
            badge.assertText(sp, line, light)
            badge.assertPadding(padH, padV, padH, padV)
            badge.assertBoxHeight(side)
            assertEquals(context.px(side), badge.minWidth)
            assertEquals(context.resources.getDimension(radius), badge.radius()!!, 0.01f)
        }
        check(PersonalizationBadge.Size.LG, 40, 12, 8, 20, 24, R.dimen.personalization_radius_button_lg)
        check(PersonalizationBadge.Size.MD, 28, 8, 4, 16, 20, R.dimen.personalization_radius_button_md)
        check(PersonalizationBadge.Size.SM, 20, 4, 2, 14, 16, R.dimen.personalization_radius_button_sm)
    }
}
