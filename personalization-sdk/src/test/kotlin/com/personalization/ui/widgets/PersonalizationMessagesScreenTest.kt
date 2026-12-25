package com.personalization.ui.widgets

import android.app.Activity
import android.content.Context
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import com.personalization.R
import com.personalization.SDK
import com.personalization.SdkRegistry
import com.personalization.popups.PopupsV3
import com.personalization.ui.components.PersonalizationAvatar
import com.personalization.ui.components.PersonalizationButton
import com.personalization.ui.components.PersonalizationMessageGroup
import com.personalization.ui.components.PersonalizationState
import com.personalization.ui.components.PersonalizationToast
import com.personalization.ui.components.descendants
import com.personalization.ui.components.px
import com.personalization.ui.components.shownTexts
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The groups of messages on mocks: the cards, the first load with its error and Retry, no messages, a load on every
 * showing that keeps the list, "Mark all as read" — when it shows, one call at a time, its success, its error and an
 * answer after the screen has gone — and the screen code for popups v3.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PersonalizationMessagesScreenTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var sdk: SDK
    private lateinit var activity: Activity

    private val screens = mutableListOf<String>()
    private val errors = mutableListOf<Throwable>()

    /** Answers of the host's loader and of its onReadAll, one per call, released by the test. */
    private val answers = mutableListOf<CompletableDeferred<List<PersonalizationInboxGroup>>>()
    private val loader: suspend () -> List<PersonalizationInboxGroup> = {
        CompletableDeferred<List<PersonalizationInboxGroup>>().also { answers += it }.await()
    }
    private val reads = mutableListOf<CompletableDeferred<Unit>>()
    private val readAll: suspend () -> Unit = { CompletableDeferred<Unit>().also { reads += it }.await() }

    private val orders = PersonalizationInboxGroup("orders", "Orders", "Order updates", "Now", 5, avatarView = PersonalizationAvatar.AvatarView.INFO)
    private val promotions = PersonalizationInboxGroup("promotions", "promotions", "New deals", "14:20", 2, initials = "%")
    private val bonuses = PersonalizationInboxGroup("bonuses", "Bonuses", imageUrl = "https://shop.test/bonuses.png")

    @Before
    fun setUp() {
        SdkRegistry.reset()
        val popups = mockk<PopupsV3>(relaxed = true)
        every { popups.screenOpened(any()) } answers { screens += firstArg<String>() }
        sdk = mockk(relaxed = true)
        every { sdk.popups } returns popups
        every { sdk.handedToApp() } returns sdk
    }

    @After
    fun tearDown() = SdkRegistry.reset()

    // --- Cards --------------------------------------------------------------------------------------

    @Test
    fun `the cards in the host's order, with the texts, the avatar and the unread number`() {
        val images = mutableListOf<String>()
        val screen = loaded(listOf(promotions, orders, bonuses)) { imageLoader = { _, url -> images += url } }
        assertEquals(listOf("promotions", "Orders", "Bonuses"), cards(screen).map { it.title.toString() })
        val (first, second, third) = cards(screen)
        assertEquals("New deals" to "14:20", first.details.toString() to first.time.toString())
        assertEquals(listOf(2, 5, 0), cards(screen).map { it.unreadCount })
        assertEquals("the host's initials, else the first letter of the title", listOf("%", "O", "B"), listOf(first, second, third).map { it.avatar.initials.toString() })
        assertEquals(PersonalizationAvatar.AvatarView.INFO, second.avatarView)
        assertEquals(PersonalizationAvatar.AvatarView.NEUTRAL, third.avatarView)
        assertEquals(listOf("https://shop.test/bonuses.png"), images)
    }

    @Test
    fun `the first letter of a title is a whole character, capital`() {
        val screen = loaded(listOf(orders.copy(title = " sale"), orders.copy(id = "2", title = "\uD83C\uDF81 Gifts"), orders.copy(id = "3", title = "")))
        assertEquals(listOf("S", "\uD83C\uDF81", ""), cards(screen).map { it.avatar.initials.toString() })
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `the layout — 16 at the sides and under the title, 8 between the cards`() {
        val screen = loaded(listOf(orders, promotions, bonuses))
        val (first, second) = cards(screen)
        assertEquals(context.px(16), screen.cards.left)
        assertEquals(screen.width - context.px(16), screen.cards.right)
        assertEquals(context.px(16), screen.cards.top - screen.title.bottom)
        assertEquals(context.px(8), second.top - first.bottom)
        assertEquals("a card is as tall as its texts", listOf(64, 64, 64).map(context::px), cards(screen).map { it.height })
    }

    @Test
    fun `a tap gives the group, without a handler the cards are not clickable`() {
        val screen = loaded(listOf(orders, promotions))
        assertTrue(cards(screen).none { it.isClickable })
        val clicked = mutableListOf<PersonalizationInboxGroup>()
        screen.onGroupClick = { clicked += it }
        cards(screen)[1].performClick()
        assertEquals(listOf(promotions), clicked)
    }

    @Test
    fun `back only with its handler`() {
        val screen = loaded(listOf(orders))
        assertFalse(screen.title.showBack)
        var backs = 0
        screen.onBack = { backs++ }
        assertTrue(screen.title.showBack)
        screen.title.onBack?.invoke()
        assertEquals(1, backs)
        assertEquals("Messages", screen.title.text.toString())
    }

    // --- Loading ------------------------------------------------------------------------------------

    @Test
    fun `no messages — the state with its icon and without a button`() {
        val screen = loaded(emptyList()) { onReadAll = readAll }
        assertTrue(screen.emptyState.isVisibleOnScreen())
        assertEquals("You have no messages yet.", screen.emptyState.message.toString())
        assertEquals(R.drawable.personalization_ic_message_center, screen.emptyState.icon)
        assertEquals(PersonalizationState.Tone.NEUTRAL, screen.emptyState.tone)
        assertNull(screen.emptyState.actionText)
        assertNull(screen.readAllButton.parent)
        screen.emptyText = "Nothing"
        assertEquals("Nothing", screen.emptyState.message.toString())
        screen.emptyText = ""
        assertEquals("You have no messages yet.", screen.emptyState.message.toString())
    }

    @Test
    fun `the first load shows the loader, its error the error with Retry, Retry loads again`() {
        val screen = shown()
        assertTrue(screen.loaderView.isVisibleOnScreen())
        assertEquals(View.GONE, screen.emptyState.visibility)

        fail(IllegalStateException("offline"))
        assertEquals("offline", errors.single().message)
        assertEquals(View.GONE, screen.loaderView.visibility)
        assertEquals(listOf("Could not load the messages.", "Retry"), screen.errorView.shownTexts())

        screen.retryButton.performClick()
        assertEquals(2, answers.size)
        assertTrue(screen.loaderView.isVisibleOnScreen())
        assertEquals(View.GONE, screen.errorView.visibility)
        answer(listOf(orders))
        assertEquals(listOf("Orders"), cards(screen).map { it.title.toString() })
        assertEquals(View.GONE, screen.status.visibility)
    }

    @Test
    fun `without a loader — the loader of the kit, a loader set later loads at once`() {
        val screen = shown(loader = null)
        assertTrue(screen.loaderView.isVisibleOnScreen())
        assertEquals(View.GONE, screen.emptyState.visibility)
        screen.loader = loader
        answer(listOf(orders))
        assertEquals(listOf(orders), screen.groups)
    }

    @Test
    fun `every showing loads again, the list stays while it does and when it fails`() {
        val screen = loaded(listOf(orders))
        showAgain(screen)
        assertEquals(2, answers.size)
        assertEquals(listOf(orders), screen.groups)
        assertEquals(View.GONE, screen.loaderView.visibility)
        fail(RuntimeException("timeout"))
        assertEquals("timeout", errors.single().message)
        assertEquals(1, cards(screen).size)
        assertEquals(View.GONE, screen.errorView.visibility)

        showAgain(screen)
        answer(listOf(promotions, orders.copy(unreadCount = 0)))
        assertEquals(listOf(2, 0), cards(screen).map { it.unreadCount })
    }

    @Test
    fun `a showing while a load is on its way starts no other, leaving the window drops its answer`() {
        val screen = shown()
        showAgain(screen)
        assertEquals(1, answers.size)

        val host = screen.parent as ViewGroup
        host.removeView(screen)
        answers.single().complete(listOf(orders))
        idle()
        assertTrue(screen.groups.isEmpty())
        host.addView(screen)
        idle()
        assertEquals(2, answers.size)
        answer(listOf(promotions))
        assertEquals(listOf(promotions), screen.groups)
    }

    // --- Mark all as read ------------------------------------------------------------------------------

    @Test
    fun `the button only with its handler and with unread messages`() {
        val screen = loaded(listOf(orders, promotions))
        assertNull(screen.readAllButton.parent)
        screen.onReadAll = readAll
        assertTrue(screen.readAllButton.isVisibleOnScreen())
        assertEquals("Mark all as read", screen.readAllButton.contentDescription.toString())
        assertEquals(PersonalizationButton.Size.MD, screen.readAllButton.size)
        assertEquals(PersonalizationButton.ButtonView.GHOST, screen.readAllButton.buttonView)

        showAgain(screen)
        answer(listOf(orders.copy(unreadCount = 0), bonuses))
        assertNull("nothing unread", screen.readAllButton.parent)
        showAgain(screen)
        answer(listOf(orders))
        assertNotNull(screen.readAllButton.parent)
        screen.onReadAll = null
        assertNull(screen.readAllButton.parent)
    }

    @Test
    fun `read all — one call at a time, then the badges go at once and the groups load again`() {
        val screen = loaded(listOf(orders, promotions)) { onReadAll = readAll }
        screen.readAllButton.performClick()
        assertFalse(screen.readAllButton.isEnabled)
        screen.readAllButton.performClick()
        assertEquals(1, reads.size)
        assertEquals("until the answer the badges stay", listOf(5, 2), cards(screen).map { it.unreadCount })

        reads.single().complete(Unit)
        idle()
        assertEquals(listOf(0, 0), cards(screen).map { it.unreadCount })
        assertNull(screen.readAllButton.parent)
        assertEquals("a new load", 2, answers.size)
        assertNull(toast())
        answer(listOf(orders.copy(unreadCount = 1)))
        assertEquals(listOf(1), cards(screen).map { it.unreadCount })
        assertTrue(screen.readAllButton.isEnabled)
    }

    @Test
    fun `a load begun before the read does not bring the old numbers back`() {
        val screen = loaded(listOf(orders)) { onReadAll = readAll }
        showAgain(screen)
        val before = answers.last()
        screen.readAllButton.performClick()
        reads.single().complete(Unit)
        idle()
        assertEquals("the load on its way is not enough", 3, answers.size)
        before.complete(listOf(orders))
        idle()
        assertEquals(listOf(0), cards(screen).map { it.unreadCount })
        answer(listOf(orders.copy(unreadCount = 0)))
        assertEquals(listOf(0), cards(screen).map { it.unreadCount })
    }

    @Test
    fun `read all failed — the toast, the badges stay, the button works again`() {
        val screen = loaded(listOf(orders)) { onReadAll = readAll }
        screen.readAllButton.performClick()
        reads.single().completeExceptionally(IllegalStateException("offline"))
        idle()
        assertEquals("Could not mark the messages as read. Try again.", toast()?.text.toString())
        assertEquals("offline", errors.single().message)
        assertEquals(listOf(5), cards(screen).map { it.unreadCount })
        assertEquals("no new load", 1, answers.size)
        assertTrue(screen.readAllButton.isEnabled)
        screen.readAllButton.performClick()
        assertEquals(2, reads.size)
    }

    @Test
    fun `an answer of read all after the screen has gone shows nothing, the next showing loads the numbers`() {
        val screen = loaded(listOf(orders)) { onReadAll = readAll }
        val host = screen.parent as View
        screen.readAllButton.performClick()
        host.visibility = View.GONE
        idle()
        reads.single().completeExceptionally(IllegalStateException("offline"))
        idle()
        assertNull(toast())
        assertTrue(errors.isEmpty())
        assertEquals(1, answers.size)

        host.visibility = View.VISIBLE
        idle()
        assertEquals(2, answers.size)
        answer(listOf(orders.copy(unreadCount = 0)))
        assertEquals(listOf(0), cards(screen).map { it.unreadCount })
    }

    @Test
    fun `read all still on its way when the screen comes back is not started again, its success loads the numbers anew`() {
        val screen = loaded(listOf(orders)) { onReadAll = readAll }
        screen.readAllButton.performClick()
        showAgain(screen)
        assertFalse(screen.readAllButton.isEnabled)
        screen.readAllButton.performClick()
        assertEquals(1, reads.size)
        val stale = answers.last()
        reads.single().complete(Unit)
        idle()
        assertEquals(3, answers.size)
        stale.complete(listOf(orders))
        answer(listOf(orders.copy(unreadCount = 0)))
        assertEquals(listOf(0), cards(screen).map { it.unreadCount })
        assertNull(screen.readAllButton.parent)
    }

    // --- Screen code for popups v3 ------------------------------------------------------------------

    @Test
    fun `every showing reports the screen code, the host's own or none`() {
        val screen = shown()
        showAgain(screen)
        assertEquals(listOf("messages", "messages"), screens)
        screens.clear()
        shown { screenName = "inbox" }
        assertEquals(listOf("inbox"), screens)
        screens.clear()
        shown { screenName = null }
        assertTrue(screens.isEmpty())
    }

    @Test
    fun `the shop's instance found later reports the code of the showing`() {
        val screen = shown(attach = false) { shopId = "shop-a" }
        answer(listOf(orders))
        assertEquals("without an instance it works", 1, cards(screen).size)
        assertTrue(screens.isEmpty())
        SdkRegistry.register("shop-a", sdk)
        idle()
        assertEquals(listOf("messages"), screens)
    }

    // --- Helpers ------------------------------------------------------------------------------------

    private fun shown(
        attach: Boolean = true,
        loader: (suspend () -> List<PersonalizationInboxGroup>)? = this.loader,
        configure: PersonalizationMessagesScreen.() -> Unit = {}
    ): PersonalizationMessagesScreen {
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val screen = PersonalizationMessagesScreen(activity).apply {
            dispatcher = Dispatchers.Unconfined
            imageLoader = { _, _ -> }
            onError = { errors += it }
            this.loader = loader
            configure()
            if (attach) attach(sdk)
        }
        activity.setContentView(FrameLayout(activity).apply {
            addView(screen, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        })
        idle()
        return screen
    }

    private fun loaded(
        groups: List<PersonalizationInboxGroup>,
        configure: PersonalizationMessagesScreen.() -> Unit = {}
    ): PersonalizationMessagesScreen = shown(configure = configure).also { answer(groups) }

    private fun answer(groups: List<PersonalizationInboxGroup>) {
        answers.last().complete(groups)
        idle()
    }

    private fun fail(error: Throwable) {
        answers.last().completeExceptionally(error)
        idle()
    }

    /** Hidden and shown again: a new showing. */
    private fun showAgain(screen: View) {
        val parent = screen.parent as View
        parent.visibility = View.GONE
        parent.visibility = View.VISIBLE
        idle()
    }

    private fun toast(): PersonalizationToast? = activity.window.decorView.descendants<PersonalizationToast>().singleOrNull()

    private fun cards(screen: PersonalizationMessagesScreen): List<PersonalizationMessageGroup> =
        screen.cards.descendants<PersonalizationMessageGroup>()

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun View.isVisibleOnScreen(): Boolean {
        var current: View? = this
        while (current != null) {
            if (current.visibility != View.VISIBLE) return false
            current = current.parent as? View
        }
        return isAttachedToWindow
    }
}
