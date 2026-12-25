package com.personalization.demo.shop

import com.personalization.ui.components.PersonalizationAvatar.AvatarView
import com.personalization.ui.widgets.PersonalizationProfileForm
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.net.URI
import java.net.URLDecoder
import java.util.TimeZone

/**
 * The shop's messages on fakes, no server: the requests of the source with the secret, its answers read (no channel, no
 * body, HTML, 404, broken JSON), the groups by channel, what is read — kept on the device by customer, sent four at a
 * time, its failures of no matter —, the stub, the times in words, the badge, and nothing secret in the logs.
 */
class ShopInboxTest {

    private val utc = TimeZone.getTimeZone("UTC")

    /** 2026-12-20 12:00 UTC. */
    private val now = 1_797_768_000_000L
    private val minute = 60_000L
    private val hour = 60 * minute
    private val phone = "79123456789"
    private val secret = "the+secret&"

    private val storage = MemoryStorage()
    private val logs = mutableListOf<String>()

    /** What the source asked, and the answers in order; the last one again when they are over. */
    private class FakeHttp(private vararg val answers: InboxAnswer) : InboxHttp {
        val gets = mutableListOf<String>()
        val posts = mutableListOf<Pair<String, String>>()
        var onPost: suspend () -> InboxAnswer = { InboxAnswer(204, "") }
        override suspend fun get(url: String): InboxAnswer {
            gets += url
            return answers[minOf(gets.size, answers.size) - 1]
        }

        override suspend fun post(url: String, json: String): InboxAnswer {
            posts += url to json
            return onPost()
        }
    }

    private fun source(http: InboxHttp, timeoutMs: Long = 10_000) =
        ServerInboxSource("shop-1", secret, http, clock = { now }, zone = { utc }, timeoutMs = timeoutMs)

    private fun inbox(source: InboxSource, storage: ShopStorage = this.storage) = ShopInbox(
        source = source,
        reads = InboxReads(storage, "shop-1", log = { logs += it }),
        zone = { utc },
        clock = { now },
        scope = CoroutineScope(Dispatchers.Unconfined),
        log = { logs += it }
    )

    private fun sent(
        code: String?,
        channel: String? = "sms",
        subject: Any? = null,
        body: Any? = "Text of $code",
        sentAt: String? = "2026-12-20T11:00:00.000Z",
        opened: Boolean = false,
        url: String? = null
    ) = JSONObject().apply {
        code?.let { put("code", it) }
        channel?.let { put("channel", it) }
        subject?.let { put("subject", it) }
        body?.let { put("body", it) }
        sentAt?.let { put("sent_at", it) }
        url?.let { put("url", it) }
        put("type", "bulk")
        put("campaign_id", 7)
        put("statistics", JSONObject().put("opened", opened))
    }

    private fun answer(vararg messages: JSONObject) =
        InboxAnswer(200, JSONObject().put("status", "success").put("payload", JSONObject().put("messages", JSONArray(messages.toList()))).toString())

    private fun query(url: String): Map<String, String> = URI(url).rawQuery.split("&").associate {
        it.substringBefore("=") to URLDecoder.decode(it.substringAfter("="), "UTF-8")
    }

    // --- The requests ----------------------------------------------------------------------------------

    @Test
    fun `the list is one request of all the channels — 50 messages of the last 14 days by the phone's digits`() = runBlocking {
        val http = FakeHttp(answer())
        source(http).recent("+7 (912) 345-67-89")
        val url = http.gets.single()
        assertTrue(url.startsWith("https://api.rees46.ru/notifications?"))
        assertEquals(
            mapOf(
                "shop_id" to "shop-1",
                "shop_secret" to secret,
                "phone" to phone,
                "type" to "bulk,chain,transactional",
                "channel" to "mobile_push,web_push,email,sms,telegram,whatsapp,max,wallet",
                "page" to "1",
                "limit" to "50",
                "date_from" to "2026-12-06"
            ),
            query(url)
        )
    }

    @Test
    fun `a group is a request of its channels, 20 to a page, a full page has more`() = runBlocking {
        val full = answer(*Array(20) { sent("c$it", "web_push") })
        val http = FakeHttp(full, answer(sent("last", "mobile_push")))
        val source = source(http)
        val first = source.page(phone, "push", 1)
        assertEquals(20, first.items.size)
        assertTrue(first.hasMore)
        val second = source.page(phone, "push", 2)
        assertEquals(listOf("last"), second.items.map { it.id })
        assertFalse(second.hasMore)
        assertEquals(listOf("mobile_push,web_push", "mobile_push,web_push"), http.gets.map { query(it)["channel"] })
        assertEquals(listOf("1" to "20", "2" to "20"), http.gets.map { query(it)["page"] to query(it)["limit"] })
    }

    @Test
    fun `a full page counts the messages that cannot be shown`() = runBlocking {
        val page = answer(*Array(20) { sent("c$it", body = if (it == 0) null else "Text") })
        val slice = source(FakeHttp(page)).page(phone, "sms", 1)
        assertEquals(19, slice.items.size)
        assertTrue(slice.hasMore)
    }

    @Test
    fun `an opened message is sent with its code and type, without the secret`() = runBlocking {
        val http = FakeHttp(answer(sent("c1")))
        val source = source(http)
        source.opened(source.recent(phone).single())
        val (url, body) = http.posts.single()
        assertEquals("https://api.rees46.ru/track/opened", url)
        assertEquals(mapOf("shop_id" to "shop-1", "code" to "c1", "type" to "bulk"), JSONObject(body).toMap())
        source.opened(InboxItem("c2", "sms", "Text", code = "c2", type = "trigger"))
        assertEquals("the server knows a chain by this name only", "chain", JSONObject(http.posts.last().second).getString("type"))
        http.posts.removeAt(1)
        source.opened(InboxItem("x", "sms", "Text", code = null, type = "bulk"))
        assertEquals("nothing to send without a code", 1, http.posts.size)
    }

    @Test
    fun `a full page with nothing to show is not the end, the next one goes instead, three in a row at most`() = runBlocking {
        val nothing = answer(*Array(20) { sent("n$it", body = null) })
        val http = FakeHttp(nothing, nothing, nothing, answer(sent("a")))
        val slice = source(http).page(phone, "sms", 2)
        assertEquals(listOf("a"), slice.items.map { it.id })
        assertFalse("less than a page came", slice.hasMore)
        assertEquals(listOf("2", "3", "4", "5"), http.gets.map { query(it)["page"] })

        val endless = FakeHttp(nothing)
        assertTrue(source(endless).page(phone, "sms", 1).items.isEmpty())
        assertEquals(4, endless.gets.size)
        val short = FakeHttp(answer(sent("n", body = null)))
        assertEquals(InboxSlice(emptyList(), hasMore = false), source(short).page(phone, "sms", 1))
        assertEquals("not a full page: the end", 1, short.gets.size)
    }

    @Test
    fun `after pages passed over the feed goes on from the last one read, the first page starts anew`() = runBlocking {
        val nothing = answer(*Array(20) { sent("n$it", body = null) })
        fun full(name: String) = answer(*Array(20) { sent("$name$it") })
        val http = FakeHttp(full("a"), nothing, nothing, full("b"), full("c"), full("d"), full("a"), full("b"))
        val source = source(http)
        suspend fun first(page: Int, group: String = "sms") = source.page(phone, group, page).items.first().id
        assertEquals(listOf("a0", "b0", "c0"), (1..3).map { first(it) })
        assertEquals("another group has its own pages", "d0", first(2, "email"))
        assertEquals(listOf("a0", "b0"), (1..2).map { first(it) })
        assertEquals(listOf("1", "2", "3", "4", "5", "2", "1", "2"), http.gets.map { query(it)["page"] })
    }

    // --- The answers ------------------------------------------------------------------------------------

    @Test
    fun `a message — the subject is the title, the body the text`() {
        val item = inboxItem(sent("c1", "email", "Sale", "Up to 40%", opened = true, url = "https://shop.test/sale"), utc)!!
        assertEquals("c1", item.id)
        assertEquals("Sale" to "Up to 40%", item.title to item.text)
        assertEquals("email", item.group)
        assertEquals(now - hour, item.sentAt)
        assertTrue(item.opened)
        assertEquals("https://shop.test/sale", item.url)
    }

    @Test
    fun `without a body, or with one in HTML, the subject is the text, with neither the message is skipped`() {
        listOf(null, "", JSONObject.NULL, "<!DOCTYPE html><html><body>Hi</body></html>", "Hi<br/>there", "<a href=\"x\">Go</a>").forEach { body ->
            val item = inboxItem(sent("c1", "email", "Sale", body), utc)!!
            assertEquals("$body", null to "Sale", item.title to item.text)
        }
        assertEquals("not HTML", "2 < 3 and 5 > 4", inboxItem(sent("c1", body = "2 < 3 and 5 > 4"), utc)!!.text)
        assertNull(inboxItem(sent("c1", body = null), utc))
        assertNull(inboxItem(sent("c1", body = "<p>Hi</p>", subject = JSONObject.NULL), utc))
    }

    @Test
    fun `without a code the id is the type, the campaign and the time, and nothing is sent when it is read`() {
        val item = inboxItem(sent(null), utc)!!
        assertEquals("bulk-7-2026-12-20T11:00:00.000Z", item.id)
        assertNull(item.code)
    }

    @Test
    fun `a message with the day only has that day in any time zone and no time in a feed`() {
        val zone = TimeZone.getTimeZone("America/New_York")
        val item = inboxItem(sent("c1", sentAt = null).put("date", "2026-12-18"), zone)!!
        assertTrue(item.dayOnly)
        assertEquals("18 December 2026", inboxDay(item.sentAt!!, now, zone))
        assertNull(inboxTime(item, now, zone, dated = false))
        assertEquals("18 December 2026", inboxTime(item, now, zone, dated = true))
        assertNull(inboxItem(sent("c1", sentAt = null), utc)!!.sentAt)
    }

    @Test
    fun `404 is no messages, another code and an answer without messages are errors of their kind`() = runBlocking {
        val notFound = source(FakeHttp(InboxAnswer(404, """{"status":"error","payload":{"message":"User is not found"}}""")))
        assertTrue(notFound.recent(phone).isEmpty())
        assertEquals(InboxSlice(emptyList(), false), notFound.page(phone, "sms", 1))
        assertEquals("HTTP 400", errorOf { source(FakeHttp(InboxAnswer(400, "Incorrect shop credentials"))).recent(phone) })
        listOf("", "<html>", "[]", "{}", """{"payload":{}}""").forEach { body ->
            assertEquals(body, "an answer without messages", errorOf { source(FakeHttp(InboxAnswer(200, body))).recent(phone) })
        }
    }

    @Test
    fun `a failure of the network and no answer in time carry neither the address, nor the secret, nor the phone`() = runBlocking {
        val broken = object : InboxHttp {
            override suspend fun get(url: String): InboxAnswer = throw IOException("cannot connect to $url")
            override suspend fun post(url: String, json: String): InboxAnswer = throw IOException("cannot connect to $url $json")
        }
        assertEquals("IOException", errorOf { source(broken).recent(phone) })
        val silent = object : InboxHttp {
            override suspend fun get(url: String): InboxAnswer = awaitCancellation()
            override suspend fun post(url: String, json: String): InboxAnswer = awaitCancellation()
        }
        assertEquals("no answer in 30 ms", errorOf { source(silent, timeoutMs = 30).recent(phone) })
    }

    private suspend fun errorOf(call: suspend () -> Unit): String {
        try {
            call()
        } catch (error: InboxError) {
            assertNull("no cause with the address", error.cause)
            return inboxErrorLog(error)
        }
        fail("no error")
        return ""
    }

    // --- The groups ---------------------------------------------------------------------------------------

    @Test
    fun `the groups are the channels, both pushes one, by their newest message`() = runBlocking {
        val http = FakeHttp(
            answer(
                sent("e1", "email", "Sale", "<p>Hi</p>", "2026-12-20T11:59:30.000Z"),
                sent("s1", "sms", sentAt = "2026-12-20T09:05:00.000Z", opened = true),
                sent("p2", "mobile_push", "Shipped", "On its way", "2026-12-20T11:40:00.000Z"),
                sent("p1", "web_push", sentAt = "2026-12-01T09:00:00.000Z"),
                sent("w1", "wallet", sentAt = "2026-12-19T09:00:00.000Z")
            )
        )
        val groups = inbox(source(http)).groups(phone)
        assertEquals(listOf("Email", "Push notifications", "SMS", "Wallet"), groups.map { it.title })
        assertEquals(listOf("Sale", "Shipped", "Text of s1", "Text of w1"), groups.map { it.details })
        assertEquals(listOf("Now", "20 min ago", "09:05", "19 December 2026"), groups.map { it.time })
        assertEquals(listOf(1, 2, 0, 1), groups.map { it.unreadCount })
        assertEquals("one request", 1, http.gets.size)
    }

    @Test
    fun `without the channel in the answer all is one group, its feed asks all the channels`() = runBlocking {
        val http = FakeHttp(answer(sent("a", null), sent("b", null), sent("c", "carrier_pigeon")))
        val inbox = inbox(source(http))
        assertEquals(listOf("messages" to "Messages"), inbox.groups(phone).map { it.id to it.title })
        assertEquals(listOf("a", "b", "c"), inbox.page(phone, "messages", 1).messages.map { it.id })
        assertEquals(query(http.gets[0])["channel"], query(http.gets[1])["channel"])
    }

    @Test
    fun `one message without the channel makes all one group, and its feed shows them all`() = runBlocking {
        val page = Array(20) { sent("c$it", "sms") }
        val http = FakeHttp(answer(*page, sent("a", null)), answer(*page))
        val inbox = inbox(source(http))
        assertEquals(listOf("messages" to 21), inbox.groups(phone).map { it.id to it.unreadCount })
        val feed = inbox.page(phone, "messages", 1)
        assertEquals("none left out for having a channel", 20, feed.messages.size)
        assertTrue(feed.hasMore)
        assertEquals(query(http.gets[0])["channel"], query(http.gets[1])["channel"])
    }

    @Test
    fun `the feed — the day and the time in words, a message with an http link is clickable`() = runBlocking {
        val http = FakeHttp(
            answer(
                sent("a", subject = "Sale", url = "https://shop.test/sale"),
                sent("b", sentAt = "2026-12-19T23:50:00.000Z", url = "myapp://sale", opened = true),
                sent("c", sentAt = "2026-12-10T07:05:00.000Z"),
                sent("d", sentAt = null)
            )
        )
        val inbox = inbox(source(http))
        val page = inbox.page(phone, "sms", 1)
        assertFalse(page.hasMore)
        assertEquals(listOf("Today", "Yesterday", "10 December 2026", ""), page.messages.map { it.date })
        assertEquals(listOf("11:00", "23:50", "07:05", null), page.messages.map { it.time })
        assertEquals(listOf(true, false, false, false), page.messages.map { it.clickable })
        assertEquals(listOf(true, false, true, true), page.messages.map { it.unread })
        assertEquals("https://shop.test/sale", inbox.linkOf(phone, "a"))
        assertNull("not a web link", inbox.linkOf(phone, "b"))
        assertNull("another customer", inbox.linkOf("70000000000", "a"))
    }

    // --- Read -----------------------------------------------------------------------------------------------

    @Test
    fun `what is read is kept on the device, whatever the server says of it later`() = runBlocking {
        val http = FakeHttp(answer(sent("a"), sent("b"), sent("c", opened = true)))
        val inbox = inbox(source(http))
        assertEquals(2, inbox.unread(phone))
        inbox.read(phone, listOf("a", "c", "unknown"))
        assertEquals("only the unread one is sent", listOf("a"), http.posts.map { JSONObject(it.second).getString("code") })
        assertEquals(1, inbox.knownUnread(phone))
        inbox.read(phone, listOf("a"))
        assertEquals("once", 1, http.posts.size)

        val later = inbox(source(FakeHttp(answer(sent("a"), sent("b")))))
        assertEquals("a new process, the server still says not opened", 1, later.unread(phone))
        assertEquals("another customer has not read it", 2, later.unread("70000000000"))
    }

    @Test
    fun `read all marks every unread message, a failure of the server changes nothing`() = runBlocking {
        val http = FakeHttp(answer(sent("a"), sent("b", "email", "Sale"), sent("c", opened = true)))
        http.onPost = { throw IOException("cannot connect to https://api.rees46.ru $phone") }
        val inbox = inbox(source(http))
        inbox.readAll(phone)
        assertEquals(listOf("a", "b"), http.posts.map { JSONObject(it.second).getString("code") })
        assertEquals(0, inbox.knownUnread(phone))
        assertEquals(0, inbox.groups(phone).sumOf { it.unreadCount })
        assertEquals(List(2) { "messages: a read message was not sent: IOException" }, logs)
    }

    @Test
    fun `the read messages go to the server four at a time`() = runBlocking {
        val http = FakeHttp(answer(*Array(10) { sent("c$it") }))
        val gates = mutableListOf<CompletableDeferred<Unit>>()
        http.onPost = {
            CompletableDeferred<Unit>().also { gates += it }.await()
            InboxAnswer(500, "")
        }
        inbox(source(http)).readAll(phone)
        assertEquals(4, http.posts.size)
        gates[0].complete(Unit)
        gates[1].complete(Unit)
        assertEquals("also after an error", 6, http.posts.size)
        while (gates.any { !it.isCompleted }) gates.toList().forEach { it.complete(Unit) }
        assertEquals(10, http.posts.size)
    }

    @Test
    fun `the record keeps the last 500 of a customer, its key has no phone, a broken one is nothing read`() {
        val reads = InboxReads(storage, "shop-1")
        reads.add(phone, (1..510).map { "c$it" })
        assertFalse(InboxReads(storage, "shop-1").has(phone, "c10"))
        assertTrue(InboxReads(storage, "shop-1").has(phone, "c11"))
        assertTrue(InboxReads(storage, "shop-1").has(phone, "c510"))
        assertEquals(500, JSONArray(storage.values.values.single()).length())
        assertFalse(storage.values.keys.single().contains(phone))
        assertFalse(InboxReads(storage, "shop-2").has(phone, "c510"))

        storage.values[InboxReads.keyOf("shop-1", phone)] = "not json $phone"
        assertFalse(InboxReads(storage, "shop-1", log = { logs += it }).has(phone, "c510"))
        assertFalse(logs.single().contains(phone))
    }

    @Test
    fun `a record that cannot be read is not written over, what is read meanwhile joins it later`() {
        InboxReads(storage, "shop-1").add(phone, listOf("old"))
        val stored = storage.values.toMap()
        var failing = true
        val reads = InboxReads(object : ShopStorage by storage {
            override fun read(key: String): String? = if (failing) throw IllegalStateException("$key of $phone") else storage.read(key)
        }, "shop-1", log = { logs += it })
        reads.add(phone, listOf("new"))
        assertEquals("untouched", stored, storage.values)
        assertTrue("of this launch", reads.has(phone, "new"))
        assertFalse(reads.has(phone, "old"))
        assertEquals("told once, without the phone", 1, logs.count { phone !in it })
        assertEquals(1, logs.size)
        // Another customer in between forgets nothing of it.
        assertFalse(reads.has("70000000000", "new"))
        assertTrue(reads.has(phone, "new"))

        failing = false
        assertTrue(reads.has(phone, "old") && reads.has(phone, "new"))
        val next = InboxReads(storage, "shop-1")
        assertTrue("both on the device", next.has(phone, "old") && next.has(phone, "new"))
    }

    // --- The stub -------------------------------------------------------------------------------------------

    @Test
    fun `without the secret the source is the stub, with it the server`() {
        val given = mutableListOf<String>()
        val server = source(FakeHttp(answer()))
        listOf(null, "", " ", shopSecretOrNull(SHOP_SECRET_PLACEHOLDER)).forEach {
            assertTrue(inboxSourceOf(it) { error("no server without a secret") } is DemoInboxSource)
        }
        assertEquals(server, inboxSourceOf("s") { given += it; server })
        assertEquals(listOf("s"), given)
    }

    @Test
    fun `the stub — three groups of the mock-up, all with unread, Orders in three pages over several days`() = runBlocking {
        val inbox = inbox(DemoInboxSource(now, delayMs = 0))
        val groups = inbox.groups(phone)
        assertEquals(listOf("Orders", "Promotions", "Bonuses"), groups.map { it.title })
        assertEquals(listOf(AvatarView.INFO, AvatarView.DANGER, AvatarView.WARNING), groups.map { it.avatarView })
        assertEquals("Order and return status updates", groups[0].details)
        assertEquals(listOf(5, 2, 1), groups.map { it.unreadCount })
        assertEquals("2 min ago", groups[0].time)

        val pages = (1..3).map { inbox.page(phone, "orders", it) }
        assertEquals(listOf(20 to true, 20 to true, 8 to false), pages.map { it.messages.size to it.hasMore })
        val all = pages.flatMap { it.messages }
        assertEquals(48, all.map { it.id }.toSet().size)
        assertTrue(all.map { it.date }.distinct().size >= 5)
        listOf("promotions" to 5, "bonuses" to 4).forEach { (id, size) ->
            assertEquals(size, inbox.page(phone, id, 1).messages.size)
        }
        assertTrue(inbox.page(phone, "promotions", 1).messages.any { it.clickable })
    }

    @Test
    fun `a group before any load has the title of its source`() {
        val group = inbox(DemoInboxSource(now, delayMs = 0)).group(phone, "bonuses")
        assertEquals("Bonuses" to "Bonus accruals and write-offs", group.title to group.details)
        assertEquals("SMS", inbox(source(FakeHttp(answer()))).group(phone, "sms").title)
    }

    // --- The badge and the customer --------------------------------------------------------------------------

    @Test
    fun `the badge — the known number at once, the loaded one after it, none for no one and for zero`() = runBlocking {
        val session = ShopSession(storage)
        val shown = mutableListOf<Int?>()
        val http = FakeHttp(answer(sent("a"), sent("b")))
        val inbox = inbox(source(http))
        val badge = MessagesBadge(session, inbox, CoroutineScope(Dispatchers.Unconfined)) { shown += it }
        badge.refresh()
        assertEquals("signed out: no request", listOf<Int?>(null) to 0, shown.toList() to http.gets.size)

        session.signIn("+7 912 345-67-89")
        shown.clear()
        badge.refresh()
        assertEquals(listOf(null, 2), shown)
        inbox.read(phone, listOf("a"))
        shown.clear()
        badge.refresh()
        assertEquals("without what was read in the feed, before the answer", listOf<Int?>(1, 1), shown)
        inbox.readAll(phone)
        shown.clear()
        badge.refresh()
        assertEquals(listOf<Int?>(null, null), shown)
    }

    @Test
    fun `the number of a customer who has left is not shown, a failure keeps the last one`() = runBlocking {
        val session = ShopSession(storage)
        session.signIn(phone)
        val gate = CompletableDeferred<InboxAnswer>()
        val slow = object : InboxHttp {
            override suspend fun get(url: String): InboxAnswer = gate.await()
            override suspend fun post(url: String, json: String) = InboxAnswer(204, "")
        }
        val shown = mutableListOf<Int?>()
        val inbox = inbox(source(slow))
        MessagesBadge(session, inbox, CoroutineScope(Dispatchers.Unconfined)) { shown += it }.refresh()
        session.logout()
        session.signIn("70000000000")
        gate.complete(answer(sent("a")))
        assertEquals(listOf<Int?>(null), shown)
        assertNull("nor given to the new one", inbox.knownUnread("70000000000"))

        val failing = inbox(source(FakeHttp(InboxAnswer(500, phone))))
        shown.clear()
        MessagesBadge(session, failing, CoroutineScope(Dispatchers.Unconfined), log = { logs += it }) { shown += it }.refresh()
        assertEquals(listOf<Int?>(null), shown)
        assertEquals("messages: the unread number did not come: HTTP 500", logs.last())
    }

    @Test
    fun `a phone changed in Personal info — every request still asks by the one confirmed by the code`() = runBlocking {
        val session = ShopSession(storage)
        session.signIn("8 912 345-67-89")
        val openedFor = session.user?.customer
        val changed = "70000000000"
        session.update(PersonalizationProfileForm("Anna", "Lee", changed, ""))
        assertEquals(changed, session.user?.phone)

        val http = FakeHttp(answer(sent("a")))
        val inbox = inbox(source(http))
        val shown = mutableListOf<Int?>()
        MessagesBadge(session, inbox, CoroutineScope(Dispatchers.Unconfined)) { shown += it }.refresh()
        assertEquals(listOf(null, 1), shown)
        // The screens opened before the change are still this customer's.
        session.loadFor(openedFor, inbox::groups)
        session.loadFor(openedFor) { inbox.page(it, "sms", 1) }
        // And after a restart of the app.
        inbox.groups(checkNotNull(ShopSession(storage).user).customer)
        assertEquals(List(4) { phone }, http.gets.map { query(it)["phone"] })
        assertTrue("the new phone goes nowhere", http.gets.none { changed in it })
    }

    @Test
    fun `a screen of a customer who has left asks nothing, and shows no late answer`() = runBlocking {
        val session = ShopSession(storage)
        session.signIn(phone)
        assertEquals("ok $phone", session.loadFor(phone) { "ok $it" })
        assertEquals("the customer has signed out", errorOf { session.loadFor(phone) { session.logout() } })
        assertEquals("the customer has signed out", errorOf { session.loadFor(phone) { error("asked") } })
        assertEquals("the customer has signed out", errorOf { session.loadFor(null) { error("asked") } })
    }
}
