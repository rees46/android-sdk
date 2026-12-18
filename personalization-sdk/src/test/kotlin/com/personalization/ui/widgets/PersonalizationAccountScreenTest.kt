package com.personalization.ui.widgets

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.test.core.app.ApplicationProvider
import com.personalization.SDK
import com.personalization.SdkRegistry
import com.personalization.popups.PopupsV3
import com.personalization.ui.components.PersonalizationButton
import com.personalization.ui.components.PersonalizationLoyaltyCard
import com.personalization.ui.components.PersonalizationMenuItem
import io.mockk.every
import io.mockk.mockk
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

/**
 * The account main screen on mocks: an item only with its handler, badges above zero, the profile and the
 * loyalty card only with data, the initials, the pencil with onEdit, every tap to its own handler, Log out
 * without the arrow, the texts, the spacing, the screen code for popups v3, and no SDK at all.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PersonalizationAccountScreenTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var sdk: SDK

    private val screens = mutableListOf<String>()
    private val taps = mutableListOf<String>()

    @Before
    fun setUp() {
        SdkRegistry.reset()
        sdk = mockSdk(screens)
    }

    @After
    fun tearDown() = SdkRegistry.reset()

    // --- Menu ---------------------------------------------------------------------------------------

    @Test
    fun `an item without its handler is not shown`() {
        val screen = PersonalizationAccountScreen(context)
        AccountMenuItem.values().forEach { assertFalse(it.name, item(screen, it).isVisible()) }

        screen.onFavorites = {}
        screen.onSubscriptions = {}
        assertEquals(
            listOf(AccountMenuItem.FAVORITES, AccountMenuItem.SUBSCRIPTIONS),
            AccountMenuItem.values().filter { item(screen, it).isVisible() }
        )

        screen.onFavorites = null
        assertFalse(item(screen, AccountMenuItem.FAVORITES).isVisible())
    }

    @Test
    fun `the items stand in the order of the mock-up with the kit's icons, Log out without the arrow`() {
        val screen = full()
        val column = item(screen, AccountMenuItem.ORDERS).parent as ViewGroup
        val order = AccountMenuItem.values().map { column.indexOfChild(item(screen, it)) }
        assertEquals(order.sorted(), order)
        assertTrue(column.indexOfChild(screen.loyaltyCard) < order.first())
        assertTrue(column.indexOfChild(screen.profileCard) < column.indexOfChild(screen.loyaltyCard))

        assertEquals(
            listOf(
                com.personalization.R.drawable.personalization_ic_bags,
                com.personalization.R.drawable.personalization_ic_heart,
                com.personalization.R.drawable.personalization_ic_message_center,
                com.personalization.R.drawable.personalization_ic_star,
                com.personalization.R.drawable.personalization_ic_envelope,
                com.personalization.R.drawable.personalization_ic_log_out
            ),
            AccountMenuItem.values().map { item(screen, it).icon }
        )
        AccountMenuItem.values().forEach { assertEquals(it.name, it != AccountMenuItem.LOGOUT, item(screen, it).showArrow) }
    }

    @Test
    fun `a badge shows only above zero`() {
        val screen = full()
        AccountMenuItem.values().forEach { assertNull(it.name, item(screen, it).badge) }

        screen.ordersBadge = 2
        screen.reviewsBadge = 33
        assertEquals("2", item(screen, AccountMenuItem.ORDERS).badge)
        assertEquals("33", item(screen, AccountMenuItem.REVIEWS).badge)

        screen.ordersBadge = 0
        screen.reviewsBadge = -1
        assertNull(item(screen, AccountMenuItem.ORDERS).badge)
        assertNull(item(screen, AccountMenuItem.REVIEWS).badge)

        screen.reviewsBadge = null
        assertNull(item(screen, AccountMenuItem.REVIEWS).badge)
    }

    @Test
    fun `every badge goes to its own item, Log out has none`() {
        val screen = full().apply {
            ordersBadge = 1
            favoritesBadge = 2
            messagesBadge = 3
            reviewsBadge = 4
            subscriptionsBadge = 5
        }
        assertEquals(
            listOf("1", "2", "3", "4", "5", null),
            AccountMenuItem.values().map { item(screen, it).badge?.toString() }
        )
    }

    @Test
    fun `every tap calls its own handler`() {
        val screen = full()
        AccountMenuItem.values().forEach { menuItem ->
            taps.clear()
            item(screen, menuItem).performClick()
            assertEquals(listOf(menuItem.name), taps)
        }
    }

    @Test
    fun `Log out only calls onLogout`() {
        val screen = shown {
            onLogout = { taps += "logout" }
            profile = PersonalizationAccountProfile("User Name", "+7 (123) 123-45-67")
            loyalty = PersonalizationAccountLoyalty(balance = "50 550")
        }
        screens.clear()

        item(screen, AccountMenuItem.LOGOUT).performClick()
        idle()

        assertEquals(listOf("logout"), taps)
        // The kit wipes and closes nothing: the screen is as it was.
        assertTrue(screen.profileCard.isVisible())
        assertTrue(screen.loyaltyCard.isVisible())
        assertTrue(screen.isAttachedToWindow)
        assertTrue(screens.isEmpty())
    }

    @Test
    fun `the texts are English by default and the host's when given, empty is the default`() {
        val screen = full()
        assertEquals(
            listOf("Orders", "Favorites", "Messages", "Reviews", "Subscriptions", "Log out"),
            AccountMenuItem.values().map { item(screen, it).text.toString() }
        )

        screen.ordersText = "Заказы"
        screen.logoutText = "Выход"
        screen.reviewsText = ""
        screen.messagesText = null
        assertEquals("Заказы", item(screen, AccountMenuItem.ORDERS).text.toString())
        assertEquals("Выход", item(screen, AccountMenuItem.LOGOUT).text.toString())
        assertEquals("Reviews", item(screen, AccountMenuItem.REVIEWS).text.toString())
        assertEquals("Messages", item(screen, AccountMenuItem.MESSAGES).text.toString())
        assertEquals("Reviews", screen.reviewsText.toString())
    }

    // --- Profile ------------------------------------------------------------------------------------

    @Test
    fun `no profile, no card — a profile shows the name, its details and initials`() {
        val screen = PersonalizationAccountScreen(context)
        assertFalse(screen.profileCard.isVisible())

        screen.profile = PersonalizationAccountProfile("User Name", "+7 (123) 123-45-67")
        assertTrue(screen.profileCard.isVisible())
        assertEquals("User Name", screen.profileCard.name.toString())
        assertEquals("+7 (123) 123-45-67", screen.profileCard.details.toString())
        assertEquals("UN", screen.profileCard.avatar.initials.toString())

        screen.profile = PersonalizationAccountProfile("Oleg")
        assertNull(screen.profileCard.details)
        assertEquals("O", screen.profileCard.avatar.initials.toString())

        screen.profile = null
        assertFalse(screen.profileCard.isVisible())
    }

    @Test
    fun `an empty name shows no card, even with details`() {
        val screen = PersonalizationAccountScreen(context)
        screen.profile = PersonalizationAccountProfile("   ", "+7 (123) 123-45-67", onEdit = {})
        assertFalse(screen.profileCard.isVisible())
        screen.profile = PersonalizationAccountProfile("")
        assertFalse(screen.profileCard.isVisible())
    }

    @Test
    fun `initials are the first letters of the first two words, in capitals`() {
        assertEquals("UN", PersonalizationAccountScreen.initialsOf("User Name"))
        assertEquals("UN", PersonalizationAccountScreen.initialsOf("  user   name  middle "))
        assertEquals("O", PersonalizationAccountScreen.initialsOf("oleg"))
        assertEquals("ОП", PersonalizationAccountScreen.initialsOf("олег петров"))
        assertEquals("AI", PersonalizationAccountScreen.initialsOf("anna-maria ivanova"))
        // A letter outside the basic plane stays whole; a word without letters gives none.
        assertEquals("\uD835\uDC9CB", PersonalizationAccountScreen.initialsOf("\uD835\uDC9Clice Bob"))
        assertEquals("S", PersonalizationAccountScreen.initialsOf("😀 smile"))
        // A phone as the name (signed in by phone): no letters, no initials.
        assertEquals("", PersonalizationAccountScreen.initialsOf("+7 (999) 123-45-67"))
        assertEquals("AL", PersonalizationAccountScreen.initialsOf("+7 Anna (Lee)"))
        assertEquals("", PersonalizationAccountScreen.initialsOf("   "))
        assertEquals("", PersonalizationAccountScreen.initialsOf(null))
    }

    @Test
    fun `the pencil shows only with onEdit, and its tap calls it`() {
        val screen = PersonalizationAccountScreen(context)
        screen.profile = PersonalizationAccountProfile("User Name")
        assertFalse(pencil(screen).isVisible())

        screen.profile = PersonalizationAccountProfile("User Name", onEdit = { taps += "edit" })
        assertTrue(pencil(screen).isVisible())
        pencil(screen).performClick()
        assertEquals(listOf("edit"), taps)

        assertEquals("Edit", pencil(screen).contentDescription.toString())
        screen.editLabel = "Изменить профиль"
        assertEquals("Изменить профиль", pencil(screen).contentDescription.toString())
        screen.editLabel = null
        assertEquals("Edit", pencil(screen).contentDescription.toString())
    }

    // --- Loyalty card -------------------------------------------------------------------------------

    @Test
    fun `no loyalty, no card — the data fills the card with the default labels`() {
        val screen = PersonalizationAccountScreen(context)
        assertFalse(screen.loyaltyCard.isVisible())

        screen.loyalty = PersonalizationAccountLoyalty(
            balance = "50 550", level = "Basic", code = "2000012345678", stamps = 2, stampsTotal = 5
        )
        val card = screen.loyaltyCard
        assertTrue(card.isVisible())
        assertEquals("50 550", card.balance.toString())
        assertEquals("bonuses", card.balanceLabel.toString())
        assertEquals(listOf(PersonalizationLoyaltyCard.Field("LEVEL", "Basic")), card.fields)
        assertEquals(2, card.stamps)
        assertEquals(5, card.stampsTotal)
        assertEquals("2000012345678", card.code)

        screen.loyalty = null
        assertFalse(card.isVisible())
    }

    @Test
    fun `the host's labels go to the card`() {
        val screen = PersonalizationAccountScreen(context)
        screen.loyalty = PersonalizationAccountLoyalty(
            balance = "50 550", balanceLabel = "бонусы", level = "Базовый", levelLabel = "Уровень"
        )
        assertEquals("бонусы", screen.loyaltyCard.balanceLabel.toString())
        assertEquals(listOf(PersonalizationLoyaltyCard.Field("Уровень", "Базовый")), screen.loyaltyCard.fields)
    }

    @Test
    fun `an empty balance has no label, no level no field, no code no barcode`() {
        val screen = PersonalizationAccountScreen(context)
        screen.loyalty = PersonalizationAccountLoyalty(balance = "", balanceLabel = "bonuses", level = "", code = "")
        assertTrue(screen.loyaltyCard.isVisible())
        assertNull(screen.loyaltyCard.balance)
        assertNull(screen.loyaltyCard.balanceLabel)
        assertTrue(screen.loyaltyCard.fields.isEmpty())
        assertNull(screen.loyaltyCard.code)
    }

    @Test
    fun `the card's pictures come from the host's loaders`() {
        val loaded = mutableListOf<String>()
        val screen = PersonalizationAccountScreen(context)
        screen.loyalty = PersonalizationAccountLoyalty(
            balance = "50 550",
            logoLoader = { loaded += "logo" },
            stripeLoader = { loaded += "stripe" },
            emblemLoader = { loaded += "emblem" }
        )
        assertEquals(listOf("logo", "stripe", "emblem"), loaded)
        assertTrue(screen.loyaltyCard.logoLoader != null)
    }

    @Test
    fun `the card is the screen's own for the host's fine-tuning`() {
        val screen = PersonalizationAccountScreen(context)
        screen.loyaltyCard.cardColor = Color.BLUE
        screen.loyaltyCard.contentColor = Color.WHITE
        screen.loyalty = PersonalizationAccountLoyalty(balance = "50 550")
        assertEquals(Color.BLUE, screen.loyaltyCard.cardColor)
        assertEquals(Color.WHITE, screen.loyaltyCard.contentColor)
    }

    // --- Layout -------------------------------------------------------------------------------------

    @Test
    fun `16 around the content, 24 between the shown blocks and items`() {
        val screen = full()
        val column = screen.profileCard.parent as LinearLayout
        val density = context.resources.displayMetrics.density
        val sixteen = (16 * density).toInt()
        val gap = (24 * density).toInt()
        assertEquals(listOf(sixteen, sixteen, sixteen, sixteen), listOf(column.paddingLeft, column.paddingTop, column.paddingRight, column.paddingBottom))
        assertEquals(0, topMargin(screen.profileCard))
        assertEquals(gap, topMargin(screen.loyaltyCard))
        AccountMenuItem.values().forEach { assertEquals(it.name, gap, topMargin(item(screen, it))) }

        // Without the profile the card is first: only the screen's padding above it.
        screen.profile = null
        assertEquals(0, topMargin(screen.loyaltyCard))
        screen.loyalty = null
        assertEquals(0, topMargin(item(screen, AccountMenuItem.ORDERS)))
        assertEquals(gap, topMargin(item(screen, AccountMenuItem.FAVORITES)))
    }

    @Test
    fun `the whole content scrolls`() {
        val screen = full()
        var parent = screen.profileCard.parent
        while (parent != null && parent !is ScrollView) parent = parent.parent
        assertTrue(parent is ScrollView)
        assertSame(screen, (parent as View).parent)
    }

    @Test
    fun `nothing given — an empty screen`() {
        val screen = shown()
        val column = screen.profileCard.parent as ViewGroup
        assertTrue((0 until column.childCount).all { column.getChildAt(it).visibility == View.GONE })
        assertEquals(listOf("account"), screens)
    }

    // --- Screen code for popups v3 ------------------------------------------------------------------

    @Test
    fun `every showing reports the screen code`() {
        val screen = shown()
        assertEquals(listOf("account"), screens)

        val parent = screen.parent as View
        parent.visibility = View.GONE
        parent.visibility = View.VISIBLE
        assertEquals(listOf("account", "account"), screens)
    }

    @Test
    fun `a screen code of the host, or none`() {
        shown { screenName = "cabinet" }
        assertEquals(listOf("cabinet"), screens)

        screens.clear()
        shown { screenName = null }
        assertTrue(screens.isEmpty())
    }

    @Test
    fun `a screen not on screen reports nothing`() {
        PersonalizationAccountScreen(context).apply { attach(sdk) }
        assertTrue(screens.isEmpty())
    }

    // --- Without an SDK -----------------------------------------------------------------------------

    @Test
    fun `without an SDK the screen works and reports nothing`() {
        val screen = shown(attach = false) {
            onFavorites = { taps += "favorites" }
            profile = PersonalizationAccountProfile("User Name", onEdit = { taps += "edit" })
        }
        item(screen, AccountMenuItem.FAVORITES).performClick()
        pencil(screen).performClick()

        assertEquals(listOf("favorites", "edit"), taps)
        assertTrue(screens.isEmpty())
    }

    @Test
    fun `the shop's instance is found when it registers, and reports the code`() {
        val screen = shown(attach = false) { shopId = "shop-a" }
        assertTrue(screens.isEmpty())

        SdkRegistry.register("shop-a", sdk)
        idle()

        assertEquals(listOf("account"), screens)
        assertTrue(screen.isAttachedToWindow)
    }

    @Test
    fun `several shops and no shop id — no crash and no code`() {
        val other = mutableListOf<String>()
        SdkRegistry.register("shop-a", sdk)
        SdkRegistry.register("shop-b", mockSdk(other))

        val screen = shown(attach = false) { onOrders = { taps += "orders" } }
        item(screen, AccountMenuItem.ORDERS).performClick()

        assertEquals(listOf("orders"), taps)
        assertTrue(screens.isEmpty())
        assertTrue(other.isEmpty())
    }

    @Test
    fun `without a screen code no instance is looked for`() {
        shown(attach = false) { screenName = null }
        // Registered after: nothing was waiting for it.
        SdkRegistry.register("shop-a", sdk)
        idle()
        assertTrue(screens.isEmpty())
    }

    // --- Helpers ------------------------------------------------------------------------------------

    private fun mockSdk(screens: MutableList<String>): SDK {
        val popups = mockk<PopupsV3>(relaxed = true)
        every { popups.screenOpened(any()) } answers { screens += firstArg<String>() }
        val sdk = mockk<SDK>(relaxed = true)
        every { sdk.popups } returns popups
        every { sdk.handedToApp() } returns sdk
        return sdk
    }

    /** A screen with every item, each tap noted by its item's name, the profile and the card. */
    private fun full(): PersonalizationAccountScreen = PersonalizationAccountScreen(context).apply {
        onOrders = { taps += AccountMenuItem.ORDERS.name }
        onFavorites = { taps += AccountMenuItem.FAVORITES.name }
        onMessages = { taps += AccountMenuItem.MESSAGES.name }
        onReviews = { taps += AccountMenuItem.REVIEWS.name }
        onSubscriptions = { taps += AccountMenuItem.SUBSCRIPTIONS.name }
        onLogout = { taps += AccountMenuItem.LOGOUT.name }
        profile = PersonalizationAccountProfile("User Name", "+7 (123) 123-45-67")
        loyalty = PersonalizationAccountLoyalty(balance = "50 550", level = "Basic")
    }

    /** The screen in an activity's window; attached to [sdk] unless [attach] is false. */
    private fun shown(
        attach: Boolean = true,
        configure: PersonalizationAccountScreen.() -> Unit = {}
    ): PersonalizationAccountScreen {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val screen = PersonalizationAccountScreen(activity).apply {
            configure()
            if (attach) attach(sdk)
        }
        activity.setContentView(FrameLayout(activity).apply {
            addView(screen, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        })
        idle()
        return screen
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun item(screen: PersonalizationAccountScreen, item: AccountMenuItem): PersonalizationMenuItem =
        screen.menuItems.getValue(item)

    private fun pencil(screen: PersonalizationAccountScreen): PersonalizationButton =
        collect(screen.profileCard, PersonalizationButton::class.java).single()

    private fun View.isVisible(): Boolean = visibility == View.VISIBLE

    private fun topMargin(view: View): Int = (view.layoutParams as LinearLayout.LayoutParams).topMargin

    private fun <T : View> collect(root: View, type: Class<T>): List<T> = when {
        type.isInstance(root) && root !is ViewGroup -> listOf(type.cast(root)!!)
        root is ViewGroup -> (if (type.isInstance(root)) listOf(type.cast(root)!!) else emptyList()) +
            (0 until root.childCount).flatMap { collect(root.getChildAt(it), type) }
        else -> emptyList()
    }
}
