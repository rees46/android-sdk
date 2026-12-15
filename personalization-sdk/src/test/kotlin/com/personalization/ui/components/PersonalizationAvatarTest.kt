package com.personalization.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.personalization.R
import com.personalization.ui.components.PersonalizationAvatar.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PersonalizationAvatarTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun avatar() = PersonalizationAvatar(context).apply { initials = "AV" }

    @Test
    fun `sizes, radius and initials`() {
        fun check(size: Size, side: Int, radius: Int, sp: Int, line: Int) {
            val avatar = avatar().apply { this.size = size }.measured()
            avatar.assertSize(side, side)
            assertEquals(context.resources.getDimension(radius), avatar.radius()!!, 0.01f)
            assertEquals(context.token(R.color.personalization_semantic_neutral_subtle), avatar.fill())
            avatar.descendants<TextView>().single().assertText(sp, line, R.color.personalization_text_secondary)
            assertTrue(avatar.clipToOutline)
        }
        check(Size.LG, 80, R.dimen.personalization_radius_button_lg, 30, 40)
        check(Size.MD, 60, R.dimen.personalization_radius_button_md, 24, 36)
        check(Size.SM, 40, R.dimen.personalization_radius_button_sm, 18, 28)
    }

    private fun checkViews(vararg expected: Pair<PersonalizationAvatar.AvatarView, Long>) {
        assertEquals(PersonalizationAvatar.AvatarView.values().toSet(), expected.map { it.first }.toSet())
        expected.forEach { (view, color) ->
            val avatar = avatar().apply { avatarView = view }
            assertEquals(view.name, "%08X".format(color), "%08X".format(avatar.fill()))
            assertEquals(context.token(R.color.personalization_text_secondary), avatar.descendants<TextView>().single().currentTextColor)
            avatar.size = Size.LG
            assertEquals(view.name, "%08X".format(color), "%08X".format(avatar.fill()))
        }
        assertEquals(PersonalizationAvatar.AvatarView.NEUTRAL, avatar().avatarView)
    }

    @Test
    fun `backgrounds in the light theme`() = checkViews(
        PersonalizationAvatar.AvatarView.NEUTRAL to 0xFFCCCCCC,
        PersonalizationAvatar.AvatarView.INFO to 0xFF32B9FF,
        PersonalizationAvatar.AvatarView.SUCCESS to 0xFF71FF6A,
        PersonalizationAvatar.AvatarView.WARNING to 0xFFFFAE5C,
        PersonalizationAvatar.AvatarView.DANGER to 0xFFFF8C8C
    )

    @Test
    @Config(qualifiers = "night")
    fun `backgrounds in the dark theme`() = checkViews(
        PersonalizationAvatar.AvatarView.NEUTRAL to 0xFF333333,
        PersonalizationAvatar.AvatarView.INFO to 0xFF0068B2,
        PersonalizationAvatar.AvatarView.SUCCESS to 0xFF0A770A,
        PersonalizationAvatar.AvatarView.WARNING to 0xFFAF4A09,
        PersonalizationAvatar.AvatarView.DANGER to 0xFF9A0000
    )

    @Test
    fun `the image covers the avatar, the initials come back without it`() {
        val avatar = avatar().measured()
        assertEquals(ImageView.ScaleType.CENTER_CROP, avatar.imageView.scaleType)
        avatar.imageView.assertSize(60, 60)
        assertEquals(listOf("AV"), avatar.shownTexts())

        avatar.imageView.setImageDrawable(ColorDrawable(0xFF00FF00.toInt()))
        assertEquals(emptyList<String>(), avatar.shownTexts())
        avatar.imageView.setImageDrawable(null)
        assertEquals(listOf("AV"), avatar.shownTexts())

        avatar.imageView.setImageBitmap(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888))
        assertEquals(emptyList<String>(), avatar.shownTexts())
        avatar.imageView.setImageBitmap(null)
        assertEquals(listOf("AV"), avatar.shownTexts())
        avatar.imageView.setImageResource(R.drawable.personalization_ic_user_hexagon)
        assertEquals(View.INVISIBLE, avatar.descendants<TextView>().single().visibility)
    }
}
