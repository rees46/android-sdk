package com.personalization.ui.widgets

import android.app.Activity
import android.content.Context
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import com.personalization.R
import com.personalization.SDK
import com.personalization.SdkRegistry
import com.personalization.popups.PopupsV3
import com.personalization.ui.components.PersonalizationAvatar
import com.personalization.ui.components.PersonalizationButton
import com.personalization.ui.components.PersonalizationLoader
import com.personalization.ui.components.PersonalizationMessage
import com.personalization.ui.components.PersonalizationMessageDate
import com.personalization.ui.components.PersonalizationPageTitle
import com.personalization.ui.components.assertText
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
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The feed of a group on mocks: the days and the order, the scroll at the newest message, the pages and where the
 * scroll stays when they come, their errors, the refresh of every showing merged with the list, another group, the
 * read messages given once, the taps and the screen code for popups v3.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w400dp-h800dp")
class PersonalizationMessageGroupScreenTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var sdk: SDK

    private val screens = mutableListOf<String>()
    private val errors = mutableListOf<Throwable>()
    private val reads = mutableListOf<List<String>>()

    /** The pages asked and their answers, released by the test. */
    private val asked = mutableListOf<Int>()
    private val answers = mutableListOf<CompletableDeferred<PersonalizationInboxPage>>()
    private val loader: suspend (Int) -> PersonalizationInboxPage = { page ->
        asked += page
        CompletableDeferred<PersonalizationInboxPage>().also { answers += it }.await()
    }

    private val orders = PersonalizationInboxGroup("orders", "Orders", "Order and return status updates", avatarView = PersonalizationAvatar.AvatarView.INFO)
    private val bonuses = PersonalizationInboxGroup("bonuses", "Bonuses")

    @Before
    fun setUp() {
        SdkRegistry.reset()
        sdk = mockSdk()
    }

    @After
    fun tearDown() = SdkRegistry.reset()

    // --- The title and the days ----------------------------------------------------------------------

    @Test
    fun `the title of the group is pinned over the feed`() {
        val screen = loaded(messages(1..3))
        assertEquals(PersonalizationPageTitle.Variant.DETAILS, screen.title.variant)
        assertEquals("Orders", screen.title.text.toString())
        assertEquals("Order and return status updates", screen.title.description.toString())
        assertEquals("O", screen.title.avatar.initials.toString())
        assertEquals(PersonalizationAvatar.AvatarView.INFO, screen.title.avatar.avatarView)
        assertTrue(screen.feed.descendants<PersonalizationPageTitle>().isEmpty())
        assertFalse(screen.title.showBack)
        var backs = 0
        screen.onBack = { backs++ }
        assertTrue(screen.title.showBack)
        screen.title.onBack?.invoke()
        assertEquals(1, backs)
    }

    @Test
    fun `the days — old on top, new at the bottom, one date over the messages of a day`() {
        val screen = loaded(
            listOf(message(5, "Today"), message(4, "Yesterday"), message(3, "Yesterday"), message(2, "20 December 2026"), message(1, "Yesterday"))
        )
        assertEquals(
            listOf("[Yesterday]", "m1", "[20 December 2026]", "m2", "[Yesterday]", "m3", "m4", "[Today]", "m5"),
            rows(screen)
        )
        assertEquals("as the loader gave them", listOf("m5", "m4", "m3", "m2", "m1"), screen.messages.map { it.id })
    }

    @Test
    fun `a message without a date has none over it`() {
        assertEquals(listOf("m1", "[Today]", "m2"), rows(loaded(listOf(message(2, "Today"), message(1, "")))))
    }

    @Test
    fun `the layout — few messages from the top, 16 under the title and between the days, 8 inside a day`() {
        val screen = loaded(listOf(message(3, "Today"), message(2, "Yesterday"), message(1, "Yesterday")))
        val dates = screen.feed.descendants<PersonalizationMessageDate>()
        val bubbles = screen.feed.descendants<PersonalizationMessage>()
        assertFalse(screen.feed.canScrollVertically(-1) || screen.feed.canScrollVertically(1))
        assertEquals("from the top, not at the bottom", context.px(16), dates[0].topIn(screen) - screen.title.bottom)
        assertEquals(context.px(8), bubbles[0].topIn(screen) - dates[0].bottomIn(screen))
        assertEquals(context.px(8), bubbles[1].topIn(screen) - bubbles[0].bottomIn(screen))
        assertEquals(context.px(16), dates[1].topIn(screen) - bubbles[1].bottomIn(screen))
        assertEquals("the bubble at 16, its tail in the margin", context.px(16), bubbles[0].leftIn(screen) + bubbles[0].bubble.left)
        val long = loaded(listOf(message(1).copy(text = "word ".repeat(100))))
        val bubble = long.feed.descendants<PersonalizationMessage>().single().bubble
        assertTrue("85% of the place between the margins", bubble.width <= ((context.px(400) - 2 * context.px(16)) * 0.85f).toInt())
    }

    // --- The scroll and the pages ---------------------------------------------------------------------

    @Test
    fun `the feed opens at the newest message, the end of a tall one too`() {
        val screen = loaded(messages(1..40))
        assertAtEnd(screen, "m40")
        assertTrue("the rows are built as they come on screen", screen.feed.childCount < 40)

        val tall = loaded(listOf(message(2).copy(text = "line\n".repeat(200))) + messages(1..1))
        assertAtEnd(tall, "m2")
    }

    @Test
    fun `scrolled to the top the next page comes, and what is on screen stays where it was`() {
        val screen = loaded(messages(41..60), hasMore = true)
        assertEquals(listOf(1), asked)
        assertAtEnd(screen, "m60")

        scrollToTop(screen)
        assertEquals(listOf(1, 2), asked)
        assertEquals("the loader over the feed", 1, screen.feed.descendants<PersonalizationLoader>().size)
        val before = places(screen)
        assertTrue(before.isNotEmpty())
        answer(messages(21..40), hasMore = true)
        assertPlacesKept(before, screen)
        assertEquals(40, screen.messages.size)
        assertEquals("not at the top any more: no page by itself", listOf(1, 2), asked)

        scrollToTop(screen)
        assertEquals(listOf(1, 2, 3), asked)
        answer(messages(1..20), hasMore = false)
        scrollToTop(screen)
        assertEquals("no more", listOf(1, 2, 3), asked)
        assertEquals("m1", screen.feed.feedRows.filterIsInstance<FeedRow.Message>().first().message.id)
        assertTrue(screen.feed.descendants<PersonalizationLoader>().isEmpty())
    }

    @Test
    fun `the date of the day goes over its older messages, the ones on screen stay`() {
        val screen = loaded(messages(41..60, date = "Yesterday"), hasMore = true)
        scrollToTop(screen)
        val before = places(screen)
        answer(messages(21..40, date = "Yesterday"), hasMore = false)
        assertPlacesKept(before, screen)
        assertEquals(1, screen.feed.feedRows.count { it is FeedRow.Date })
    }

    @Test
    fun `a page that leaves room on the screen brings the next one by itself, the newest stays at the bottom`() {
        val screen = loaded(messages(59..60), hasMore = true)
        assertEquals(listOf(1, 2), asked)
        answer(messages(57..58), hasMore = true)
        assertEquals(listOf(1, 2, 3), asked)
        answer(messages(20..56), hasMore = true)
        assertEquals("the screen is full", listOf(1, 2, 3), asked)
        assertAtEnd(screen, "m60")
    }

    @Test
    fun `an empty page is the end, whatever hasMore says`() {
        val screen = loaded(messages(59..60), hasMore = true)
        answer(emptyList(), hasMore = true)
        assertEquals(listOf(1, 2), asked)
        assertTrue(screen.feed.descendants<PersonalizationLoader>().isEmpty())
        val empty = loaded(emptyList(), hasMore = true)
        assertTrue(empty.emptyView.isVisibleOnScreen())
        assertEquals("the first page of the second screen only", listOf(1, 2, 1), asked)
    }

    @Test
    fun `messages known already are not repeated, five pages in a row of only such end the feed`() {
        val screen = loaded(messages(51..60), hasMore = true) { }
        scrollToTop(screen)
        answer(messages(45..54), hasMore = true)
        assertEquals((60 downTo 45).map { "m$it" }, screen.messages.map { it.id })
        scrollToTop(screen)
        // A source that does not page: the same page again and again.
        repeat(5) { answer(messages(45..54), hasMore = true) }
        assertEquals((1..7).toList(), asked)
        assertEquals(16, screen.messages.size)
        assertTrue(screen.feed.descendants<PersonalizationLoader>().isEmpty())
    }

    @Test
    fun `pages of messages known already are passed over, the history goes on after them`() {
        val screen = loaded(messages(41..60), hasMore = true)
        scrollToTop(screen)
        repeat(4) { answer(messages(41..60), hasMore = true) }
        assertEquals("each brings the next by itself", (1..6).toList(), asked)
        answer(messages(21..40), hasMore = true)
        assertEquals((60 downTo 21).map { "m$it" }, screen.messages.map { it.id })
        scrollToTop(screen)
        repeat(4) { answer(messages(21..40), hasMore = true) }
        assertEquals("counted anew", (1..11).toList(), asked)
        assertEquals(1, screen.feed.descendants<PersonalizationLoader>().size)
    }

    @Test
    fun `a failed page is Retry over the feed and one onError, not a loop`() {
        val screen = loaded(messages(41..60), hasMore = true)
        scrollToTop(screen)
        val before = places(screen)
        fail(IllegalStateException("offline"))
        assertEquals("offline", errors.single().message)
        assertPlacesKept(before, screen)
        assertTrue(screen.feed.descendants<PersonalizationLoader>().isEmpty())
        screen.feed.scrollBy(0, 200)
        scrollToTop(screen)
        assertEquals("not repeated by itself", listOf(1, 2), asked)

        val retry = screen.feed.descendants<PersonalizationButton>().single()
        assertEquals("Retry", retry.text.toString())
        retry.performClick()
        idle()
        assertEquals(listOf(1, 2, 2), asked)
        assertEquals(1, screen.feed.descendants<PersonalizationLoader>().size)
        answer(messages(21..40), hasMore = false)
        assertEquals(40, screen.messages.size)
        assertEquals(1, errors.size)
    }

    // --- The first load ----------------------------------------------------------------------------------

    @Test
    fun `the first load shows the loader, its error the error with Retry`() {
        val screen = shown()
        assertTrue(screen.loaderView.isVisibleOnScreen())
        fail(IllegalStateException("offline"))
        assertEquals("offline", errors.single().message)
        assertEquals(listOf("Could not load the messages.", "Retry"), screen.errorView.shownTexts())
        assertEquals(View.GONE, screen.loaderView.visibility)

        screen.retryButton.performClick()
        assertTrue(screen.loaderView.isVisibleOnScreen())
        answer(messages(1..2))
        assertEquals(View.GONE, screen.status.visibility)
        assertEquals(listOf(1, 1), asked)
    }

    @Test
    fun `no messages — a short text in the middle`() {
        val screen = loaded(emptyList())
        assertTrue(screen.emptyView.isVisibleOnScreen())
        assertEquals("No messages here yet.", screen.emptyView.text.toString())
        screen.emptyView.assertText(18, 28, R.color.personalization_text_hint)
        screen.emptyText = "Nothing"
        assertEquals("Nothing", screen.emptyView.text.toString())
    }

    @Test
    fun `without a group nothing is asked`() {
        val screen = shown(group = null)
        assertTrue(asked.isEmpty())
        assertTrue(screen.loaderView.isVisibleOnScreen())
        screen.group = orders
        idle()
        assertEquals(listOf(1), asked)
    }

    // --- Every showing ----------------------------------------------------------------------------------

    @Test
    fun `shown again at the bottom — the new messages come and are seen, the known ones are updated`() {
        val screen = loaded(messages(1..20))
        showAgain(screen)
        assertEquals(listOf(1, 1), asked)
        assertEquals("the feed stays while it loads", 20, screen.messages.size)
        assertEquals(View.GONE, screen.status.visibility)
        answer(messages(12..22).map { if (it.id == "m20") it.copy(text = "edited") else it })
        assertEquals((22 downTo 1).map { "m$it" }, screen.messages.map { it.id })
        assertEquals("edited", screen.messages.single { it.id == "m20" }.text)
        assertAtEnd(screen, "m22")
    }

    @Test
    fun `shown again away from the bottom — the scroll does not move`() {
        val screen = loaded(messages(1..40))
        screen.feed.scrollBy(0, -900)
        idle()
        val before = places(screen)
        showAgain(screen)
        answer(messages(30..45))
        assertEquals(45, screen.messages.size)
        assertPlacesKept(before, screen)
        assertTrue(screen.feed.canScrollVertically(1))
    }

    @Test
    fun `shown again after a message was deleted — the old one that took its place in the page is on top, not new at the bottom`() {
        val screen = loaded(messages(21..40, date = "Today"), hasMore = true)
        showAgain(screen)
        answer(messages(20..40, date = "Today").filter { it.id != "m35" }, hasMore = true)
        assertEquals((40 downTo 20).filter { it != 35 }.map { "m$it" }, screen.messages.map { it.id })
        assertEquals("m20", screen.feed.feedRows.filterIsInstance<FeedRow.Message>().first().message.id)
        assertAtEnd(screen, "m40")
    }

    @Test
    fun `a message of the first page was deleted with three pages loaded — the last one is asked again, nothing is left out`() {
        var host = messages(21..100)
        fun page(number: Int) = host.drop((number - 1) * 20).take(20)
        val screen = loaded(page(1), hasMore = true)
        for (number in 2..3) {
            scrollToTop(screen)
            answer(page(number), hasMore = true)
        }
        toEnd(screen)
        host = host.filter { it.id != "m95" }
        showAgain(screen)
        answer(page(1), hasMore = true)
        scrollToTop(screen)
        assertEquals("the third again", listOf(1, 2, 3, 1, 3), asked)
        answer(page(3), hasMore = true)
        scrollToTop(screen)
        assertEquals(listOf(1, 2, 3, 1, 3, 4), asked)
        answer(page(4), hasMore = false)
        assertEquals(host.map { it.id }, screen.messages.map { it.id })
    }

    @Test
    fun `a page on its way when a deletion is found is dropped, the last loaded one is asked instead`() {
        var host = messages(21..100)
        fun page(number: Int) = host.drop((number - 1) * 20).take(20)
        val screen = loaded(page(1), hasMore = true)
        scrollToTop(screen)
        answer(page(2), hasMore = true)
        scrollToTop(screen)
        val onItsWay = answers.last()
        host = host.filter { it.id != "m95" }
        showAgain(screen)
        assertEquals(listOf(1, 2, 3, 1), asked)
        answer(page(1), hasMore = true)
        // The host has answered after the deletion: m60, the last of the second page now, is not here.
        onItsWay.complete(PersonalizationInboxPage(page(3), hasMore = true))
        idle()
        assertEquals("the second again", listOf(1, 2, 3, 1, 2), asked)
        answer(page(2), hasMore = true)
        scrollToTop(screen)
        answer(page(3), hasMore = true)
        assertEquals(host.take(60).map { it.id }, screen.messages.map { it.id })
    }

    @Test
    fun `the second page on its way when a deletion is found is dropped too and asked again, with new messages as well`() {
        listOf(100, 103).forEach { newest ->
            asked.clear()
            var host = messages(41..100)
            fun page(number: Int) = host.drop((number - 1) * 20).take(20)
            val screen = loaded(page(1), hasMore = true)
            scrollToTop(screen)
            val onItsWay = answers.last()
            host = messages(41..newest).filter { it.id != "m95" }
            showAgain(screen)
            assertEquals(listOf(1, 2, 1), asked)
            answer(page(1), hasMore = true)
            scrollToTop(screen)
            assertEquals("asked again", listOf(1, 2, 1, 2), asked)
            onItsWay.complete(PersonalizationInboxPage(messages(1..5), hasMore = false))
            idle()
            assertEquals("the late answer is not shown", 0, screen.messages.count { it.id == "m5" })
            assertEquals("the loader is of the new request", 1, screen.feed.descendants<PersonalizationLoader>().size)
            answer(page(2), hasMore = true)
            scrollToTop(screen)
            answer(page(3), hasMore = false)
            assertEquals(host.take(60).map { it.id }, screen.messages.map { it.id })
            assertTrue(screen.feed.descendants<PersonalizationLoader>().isEmpty())
        }
    }

    @Test
    fun `the first page took the place of the whole feed — the older ones are asked again from the second`() {
        val screen = loaded(messages(41..60), hasMore = true)
        scrollToTop(screen)
        answer(messages(39..40), hasMore = false)
        toEnd(screen)
        showAgain(screen)
        // m40…m60 are gone: the page reaches further back than all that was loaded.
        answer(messages(22..39), hasMore = true)
        assertEquals((39 downTo 22).map { "m$it" }, screen.messages.map { it.id })
        scrollToTop(screen)
        assertEquals(listOf(1, 2, 1, 2), asked)
        answer(messages(10..21), hasMore = false)
        assertEquals((39 downTo 10).map { "m$it" }, screen.messages.map { it.id })
    }

    @Test
    fun `the first page is the truth of its stretch — its order, the deleted gone, one that was missing in its place, older pages stay`() {
        val screen = loaded(messages(41..60).filter { it.id != "m55" }, hasMore = true)
        scrollToTop(screen)
        answer(messages(21..40), hasMore = false)
        showAgain(screen)
        answer(messages(43..62).filter { it.id != "m50" }, hasMore = true)
        assertEquals((62 downTo 21).filter { it != 50 }.map { "m$it" }, screen.messages.map { it.id })
    }

    @Test
    fun `the message at the top of the screen was deleted — the next ones stay where they were`() {
        val screen = loaded(messages(1..40, date = "Today"))
        screen.feed.scrollBy(0, -900)
        idle()
        val before = places(screen)
        val top = before.minByOrNull { it.value }!!.key
        showAgain(screen)
        answer(messages(1..40, date = "Today").filter { it.title != top })
        assertPlacesKept(before - top, screen)
    }

    @Test
    fun `shown again after midnight — the days of the older pages are old too, the feed is the first page and its pages start anew`() {
        val screen = loaded(messages(41..60, date = "Today"), hasMore = true)
        scrollToTop(screen)
        answer(messages(21..40, date = "Today"), hasMore = false)
        toEnd(screen)
        showAgain(screen)
        answer(messages(42..61).map { if (it.id == "m61") it.copy(date = "Today") else it.copy(date = "Yesterday") }, hasMore = true)
        assertEquals(listOf("[Yesterday]", "[Today]"), rows(screen).filter { it.startsWith("[") })
        assertEquals((61 downTo 42).map { "m$it" }, screen.messages.map { it.id })
        assertAtEnd(screen, "m61")
        scrollToTop(screen)
        assertEquals("page 2 again", listOf(1, 2, 1, 2), asked)
        answer(messages(22..41, date = "Yesterday"), hasMore = false)
        assertEquals(listOf("[Yesterday]", "[Today]"), rows(screen).filter { it.startsWith("[") })
    }

    @Test
    fun `after midnight away from the bottom — a message still in the feed stays where it was, else the newest is shown`() {
        val screen = loaded(messages(41..60, date = "Today"), hasMore = true)
        scrollToTop(screen)
        answer(messages(21..40, date = "Today"), hasMore = false)
        toEnd(screen)
        screen.feed.scrollBy(0, -300)
        idle()
        val before = places(screen)
        showAgain(screen)
        answer(messages(41..60, date = "Yesterday"), hasMore = true)
        assertPlacesKept(before, screen)
        assertTrue(screen.feed.canScrollVertically(1))

        val old = loaded(messages(41..60, date = "Today"), hasMore = true)
        scrollToTop(old)
        answer(messages(21..40, date = "Today"), hasMore = false)
        scrollToTop(old)
        showAgain(old)
        answer(messages(41..60, date = "Yesterday"), hasMore = true)
        assertAtEnd(old, "m60")
    }

    @Test
    fun `shown again with no common message — the feed is replaced and its pages start anew, a page on its way is dropped`() {
        val screen = loaded(messages(41..60), hasMore = true)
        scrollToTop(screen)
        val old = answers.last()
        showAgain(screen)
        assertEquals(listOf(1, 2, 1), asked)
        answer(messages(181..200), hasMore = true)
        old.complete(PersonalizationInboxPage(messages(21..40), hasMore = false))
        idle()
        assertEquals((200 downTo 181).map { "m$it" }, screen.messages.map { it.id })
        assertAtEnd(screen, "m200")
        scrollToTop(screen)
        assertEquals("page 2 of the new feed", listOf(1, 2, 1, 2), asked)
    }

    @Test
    fun `a page on its way survives the merge`() {
        val screen = loaded(messages(41..60), hasMore = true)
        scrollToTop(screen)
        val older = answers.last()
        showAgain(screen)
        answer(messages(42..61), hasMore = true)
        older.complete(PersonalizationInboxPage(messages(22..41), hasMore = false))
        idle()
        assertEquals((61 downTo 22).map { "m$it" }, screen.messages.map { it.id })
    }

    @Test
    fun `a failed refresh keeps the feed and only tells the host`() {
        val screen = loaded(messages(1..5))
        showAgain(screen)
        fail(RuntimeException("timeout"))
        assertEquals("timeout", errors.single().message)
        assertEquals(5, screen.messages.size)
        assertEquals(View.GONE, screen.status.visibility)
    }

    @Test
    fun `leaving the window drops the answer on its way, the next showing asks again`() {
        val screen = shown()
        val host = screen.parent as ViewGroup
        host.removeView(screen)
        answers.single().complete(PersonalizationInboxPage(messages(1..2), false))
        idle()
        assertTrue(screen.messages.isEmpty())
        host.addView(screen)
        idle()
        assertEquals(listOf(1, 1), asked)
    }

    // --- Another group -----------------------------------------------------------------------------------

    @Test
    fun `another group starts anew, late answers of the old one are dropped, the loader may be set after it`() {
        val screen = loaded(messages(41..60), hasMore = true)
        scrollToTop(screen)
        val latePage = answers.last()
        showAgain(screen)
        val lateFirst = answers.last()

        val fresh = mutableListOf<Int>()
        val answer = CompletableDeferred<PersonalizationInboxPage>()
        screen.group = bonuses
        assertTrue(screen.loaderView.isVisibleOnScreen())
        assertTrue(screen.messages.isEmpty())
        screen.loader = { page -> fresh += page; answer.await() }
        idle()
        assertEquals("the old loader is not asked for the new group", listOf(1, 2, 1), asked)
        assertEquals(listOf(1), fresh)

        latePage.complete(PersonalizationInboxPage(messages(21..40), true))
        lateFirst.complete(PersonalizationInboxPage(messages(41..61), true))
        idle()
        assertTrue(screen.messages.isEmpty())
        answer.complete(PersonalizationInboxPage(listOf(message(1).copy(id = "b1")), false))
        idle()
        assertEquals(listOf("b1"), screen.messages.map { it.id })
        assertEquals("Bonuses", screen.title.text.toString())
        assertEquals("", screen.title.description?.toString().orEmpty())
    }

    @Test
    fun `the same group with new data only changes the title`() {
        val screen = loaded(messages(1..3))
        screen.group = orders.copy(details = "Other", unreadCount = 0)
        idle()
        assertEquals("Other", screen.title.description.toString())
        assertEquals(3, screen.messages.size)
        assertEquals(listOf(1), asked)
    }

    @Test
    fun `another instance starts anew`() {
        val screen = loaded(messages(1..3))
        screen.attach(mockSdk())
        assertTrue(screen.messages.isEmpty())
        idle()
        assertEquals(listOf(1, 1), asked)
        assertEquals(listOf("message_group", "message_group"), screens)
    }

    // --- Read ---------------------------------------------------------------------------------------------

    @Test
    fun `the unread messages go to the host once, of every page, not from the middle of the loading`() {
        val screen = shown()
        val unread = messages(41..60).map { it.copy(unread = it.id == "m60" || it.id == "m42") }
        answers.last().complete(PersonalizationInboxPage(unread, true))
        assertTrue("not in the middle of the answer", reads.isEmpty())
        idle()
        assertEquals(listOf(listOf("m42", "m60")), reads)

        scrollToTop(screen)
        answer(messages(21..40).map { it.copy(unread = it.id == "m30") }, hasMore = false)
        assertEquals(listOf(listOf("m42", "m60"), listOf("m30")), reads)

        showAgain(screen)
        answer((messages(41..61)).map { it.copy(unread = true) })
        val again = reads.last()
        assertFalse("each once", again.contains("m60") || again.contains("m42"))
        assertTrue(again.contains("m61"))
    }

    @Test
    fun `messages that came while the screen was hidden are read when it shows`() {
        val screen = shown()
        val host = screen.parent as View
        host.visibility = View.GONE
        answer(listOf(message(1).copy(unread = true)))
        assertTrue(reads.isEmpty())
        host.visibility = View.VISIBLE
        idle()
        assertEquals(listOf(listOf("m1")), reads)
    }

    // --- Taps -----------------------------------------------------------------------------------------------

    @Test
    fun `a tap gives the message, only with the handler and only where it is clickable`() {
        val screen = loaded(listOf(message(2).copy(clickable = false), message(1)))
        assertTrue(bubbles(screen).none { it.isClickable })
        val clicked = mutableListOf<String>()
        screen.onMessageClick = { clicked += it.id }
        idle()
        val (first, second) = bubbles(screen)
        assertTrue(first.isClickable)
        assertEquals(Button::class.java.name, first.accessibilityClassName)
        assertFalse(second.isClickable)
        assertNotEquals(Button::class.java.name, second.accessibilityClassName)
        first.performClick()
        assertEquals(listOf("m1"), clicked)
        screen.onMessageClick = null
        idle()
        assertTrue(bubbles(screen).none { it.isClickable })
    }

    // --- Screen code for popups v3 ------------------------------------------------------------------------

    @Test
    fun `every showing reports the screen code, the host's own or none`() {
        val screen = shown()
        showAgain(screen)
        assertEquals(listOf("message_group", "message_group"), screens)
        screens.clear()
        shown { screenName = null }
        assertTrue(screens.isEmpty())
        shown { screenName = "feed" }
        assertEquals(listOf("feed"), screens)
    }

    // --- Helpers ------------------------------------------------------------------------------------------

    private fun mockSdk(): SDK {
        val popups = mockk<PopupsV3>(relaxed = true)
        every { popups.screenOpened(any()) } answers { screens += firstArg<String>() }
        val sdk = mockk<SDK>(relaxed = true)
        every { sdk.popups } returns popups
        every { sdk.handedToApp() } returns sdk
        return sdk
    }

    private fun message(number: Int, date: String = "Today") =
        PersonalizationInboxMessage("m$number", "Text of $number", date, title = "Title $number", time = "9:00")

    /** Messages of the numbers, the newest (the last number) first, as the API gives them. */
    private fun messages(numbers: IntRange, date: String? = null) =
        numbers.reversed().map { message(it, date ?: "Day ${it / 10}") }

    private fun shown(
        group: PersonalizationInboxGroup? = orders,
        configure: PersonalizationMessageGroupScreen.() -> Unit = {}
    ): PersonalizationMessageGroupScreen {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val screen = PersonalizationMessageGroupScreen(activity).apply {
            dispatcher = Dispatchers.Unconfined
            imageLoader = { _, _ -> }
            onError = { errors += it }
            onRead = { messages -> reads += messages.map { it.id } }
            this.group = group
            loader = this@PersonalizationMessageGroupScreenTest.loader
            configure()
            attach(sdk)
        }
        activity.setContentView(FrameLayout(activity).apply {
            addView(screen, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        })
        idle()
        return screen
    }

    private fun loaded(
        messages: List<PersonalizationInboxMessage>,
        hasMore: Boolean = false,
        configure: PersonalizationMessageGroupScreen.() -> Unit = {}
    ): PersonalizationMessageGroupScreen = shown(configure = configure).also { answer(messages, hasMore) }

    private fun answer(messages: List<PersonalizationInboxMessage>, hasMore: Boolean = false) {
        answers.last().complete(PersonalizationInboxPage(messages, hasMore))
        idle()
    }

    private fun fail(error: Throwable) {
        answers.last().completeExceptionally(error)
        idle()
    }

    private fun showAgain(screen: View) {
        val parent = screen.parent as View
        parent.visibility = View.GONE
        parent.visibility = View.VISIBLE
        idle()
    }

    private fun scrollToTop(screen: PersonalizationMessageGroupScreen) {
        while (screen.feed.canScrollVertically(-1)) screen.feed.scrollBy(0, -300)
        idle()
    }

    private fun toEnd(screen: PersonalizationMessageGroupScreen) {
        while (screen.feed.canScrollVertically(1)) screen.feed.scrollBy(0, 300)
        idle()
    }

    private fun rows(screen: PersonalizationMessageGroupScreen): List<String> = screen.feed.feedRows.map { row ->
        when (row) {
            is FeedRow.Date -> "[${row.text}]"
            is FeedRow.Message -> row.message.id
            else -> row.key
        }
    }

    private fun bubbles(screen: PersonalizationMessageGroupScreen) =
        screen.feed.descendants<PersonalizationMessage>().sortedBy { it.topIn(screen) }

    /** Where the messages on screen are: the title of each to its top. */
    private fun places(screen: PersonalizationMessageGroupScreen): Map<String, Int> =
        screen.feed.descendants<PersonalizationMessage>()
            .filter { it.bottomIn(screen) > screen.title.bottom && it.topIn(screen) < screen.height }
            .associate { it.title.toString() to it.topIn(screen) }

    private fun assertPlacesKept(before: Map<String, Int>, screen: PersonalizationMessageGroupScreen) {
        val after = places(screen)
        assertEquals(before, after.filterKeys { it in before })
    }

    private fun assertAtEnd(screen: PersonalizationMessageGroupScreen, id: String) {
        assertFalse("at the bottom", screen.feed.canScrollVertically(1))
        val last = bubbles(screen).last()
        assertEquals("Title ${id.drop(1)}", last.title.toString())
        assertEquals(screen.height - context.px(16), last.bottomIn(screen))
    }

    private fun View.topIn(root: View): Int {
        var top = 0
        var current = this
        while (current !== root) {
            top += current.top
            current = current.parent as View
        }
        return top
    }

    private fun View.leftIn(root: View): Int {
        var left = 0
        var current = this
        while (current !== root) {
            left += current.left
            current = current.parent as View
        }
        return left
    }

    private fun View.bottomIn(root: View): Int = topIn(root) + height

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
