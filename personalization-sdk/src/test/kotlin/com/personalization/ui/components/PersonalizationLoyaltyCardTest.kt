package com.personalization.ui.components

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.personalization.R
import com.personalization.ui.PersonalizationTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The card is a Wallet pass: never shorter than 370×560, and every part the host gave nothing for
 * is gone rather than drawn empty.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PersonalizationLoyaltyCardTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `keeps the pass proportions`() {
        val card = PersonalizationLoyaltyCard(context).apply {
            balanceLabel = "Bonuses"
            balance = "50 550"
            code = "2000012345678"
        }
        val width = 1110

        card.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )

        assertEquals(width * 560 / 370, card.measuredHeight)
    }

    @Test
    fun `an empty card shows none of its parts`() {
        val card = PersonalizationLoyaltyCard(context)

        assertEquals(emptyList<String>(), visibleTexts(card))
        assertEquals(0, stampIcons(card).size)
        assertFalse(barcodeShown(card))
    }

    @Test
    fun `collected stamps are capped by the total`() {
        val card = PersonalizationLoyaltyCard(context).apply {
            stampsTotal = 5
            stamps = 7
        }

        assertEquals(5, stampIcons(card).size)
        assertEquals(5, stampIcons(card).count { it == R.drawable.personalization_ic_check_rosette_fill })

        card.stamps = 4

        assertEquals(
            listOf(4, 1),
            listOf(
                stampIcons(card).count { it == R.drawable.personalization_ic_check_rosette_fill },
                stampIcons(card).count { it == R.drawable.personalization_ic_rosette }
            )
        )
    }

    @Test
    fun `fields and balance show what was given`() {
        val card = PersonalizationLoyaltyCard(context).apply {
            balance = "50 550"
            fields = listOf(
                PersonalizationLoyaltyCard.Field("Owner", "Oleg"),
                PersonalizationLoyaltyCard.Field("Level", "Basic")
            )
        }

        assertEquals(listOf("50 550", "Owner", "Oleg", "Level", "Basic"), visibleTexts(card))
    }

    @Test
    fun `labels are regular 11 over 14 in capitals with tracking 4, values regular with tracking -5`() {
        val card = PersonalizationLoyaltyCard(context).apply {
            balanceLabel = "Bonuses"
            balance = "50 550"
            fields = listOf(PersonalizationLoyaltyCard.Field("Owner", "Oleg"), PersonalizationLoyaltyCard.Field("Level", "Basic"))
            logoLoader = {}
        }.measured(370)
        val texts = card.descendants<TextView>()
        val regular = PersonalizationTheme.typeface(context, emphasized = false)
        texts.filter { it.text.toString() in listOf("Bonuses", "Owner", "Level") }.forEach { label ->
            assertEquals(label.text.toString(), 11f * context.resources.displayMetrics.scaledDensity, label.textSize, 0.01f)
            assertEquals(0.04f, label.letterSpacing, 0.001f)
            assertTrue(label.isAllCaps)
            assertEquals(regular, label.typeface)
        }
        mapOf("50 550" to 24f, "Oleg" to 28f, "Basic" to 28f).forEach { (text, size) ->
            val value = texts.single { it.text.toString() == text }
            assertEquals(text, size * context.resources.displayMetrics.scaledDensity, value.textSize, 0.01f)
            assertEquals(-0.05f, value.letterSpacing, 0.001f)
            assertEquals(regular, value.typeface)
        }
        // Header and info: padding 16, 20 between the logo and the balance and between the fields.
        val balance = texts.single { it.text.toString() == "50 550" }.parent as ViewGroup
        val header = balance.parent as ViewGroup
        header.assertPadding(16, 16, 16, 16)
        assertEquals(context.px(20), (balance.layoutParams as ViewGroup.MarginLayoutParams).marginStart)
        val level = texts.single { it.text.toString() == "Level" }.parent as ViewGroup
        assertEquals(context.px(20), (level.layoutParams as ViewGroup.MarginLayoutParams).marginStart)
        (level.parent as ViewGroup).assertPadding(16, 16, 16, 16)
    }

    @Test
    fun `a code Code 128 cannot carry leaves no barcode`() {
        val card = PersonalizationLoyaltyCard(context).apply { code = "2000012345678" }
        assertTrue(barcodeShown(card))

        card.code = "номер"

        assertFalse(barcodeShown(card))
    }

    private fun visibleIn(view: View, root: View): Boolean {
        var current: View? = view
        while (current != null && current !== root) {
            if (current.visibility != View.VISIBLE) return false
            current = current.parent as? View
        }
        return true
    }

    private fun all(root: View): List<View> = when (root) {
        is ViewGroup -> listOf(root) + (0 until root.childCount).flatMap { all(root.getChildAt(it)) }
        else -> listOf(root)
    }

    private fun visibleTexts(card: PersonalizationLoyaltyCard): List<String> =
        all(card).filterIsInstance<TextView>().filter { visibleIn(it, card) }.map { it.text.toString() }

    private fun stampIcons(card: PersonalizationLoyaltyCard): List<Int> =
        all(card).filterIsInstance<ImageView>()
            .filter { visibleIn(it, card) && it.drawable != null }
            .map { shadowOf(it.drawable).createdFromResId }

    private fun barcodeShown(card: PersonalizationLoyaltyCard): Boolean =
        all(card).filterIsInstance<PersonalizationBarcode>().single().let { visibleIn(it, card) }
}
