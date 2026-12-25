package com.personalization.demo.shop

import com.personalization.ui.components.PersonalizationAvatar.AvatarView
import com.personalization.ui.widgets.PersonalizationInboxGroup
import com.personalization.ui.widgets.PersonalizationInboxMessage
import com.personalization.ui.widgets.PersonalizationInboxPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.text.DateFormatSymbols
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.coroutines.resume

/**
 * A message the shop has sent to the customer through REES46: a push, an SMS, an e-mail. [id] is the server's `code`;
 * [code] and [type] are what the server needs to count it as opened, `null` — it cannot be. [sentAt] — `null` when the
 * answer has no date, and [dayOnly] when it has the day without the time. [opened] is the server's word; what was read
 * on the device is [InboxReads].
 */
internal data class InboxItem(
    val id: String,
    val group: String,
    val text: String,
    val title: String? = null,
    val sentAt: Long? = null,
    val dayOnly: Boolean = false,
    val opened: Boolean = false,
    val url: String? = null,
    val code: String? = null,
    val type: String? = null
)

/** What a group is on the screens; [details] `null` — its last message says it. */
internal data class InboxGroupInfo(val id: String, val title: String, val avatarView: AvatarView, val details: String? = null)

/** A page of a group, newest first. */
internal data class InboxSlice(val items: List<InboxItem>, val hasMore: Boolean)

/** Where the messages come from: the server with the shop's secret, the demo's stub without it. */
internal interface InboxSource {
    fun info(groupId: String): InboxGroupInfo

    /** The newest messages of all the groups: the list of groups and their unread numbers are made of them. */
    suspend fun recent(customer: String): List<InboxItem>

    /** [page] from 1, the newest. */
    suspend fun page(customer: String, groupId: String, page: Int): InboxSlice

    /** Tells the source that the message is read. */
    suspend fun opened(item: InboxItem)
}

/** With the shop's [secret] ([shopSecretOrNull]) — [server] of it, as the codes of the login; without — the stub. */
internal fun inboxSourceOf(secret: String?, server: (secret: String) -> InboxSource): InboxSource =
    if (secret.isNullOrBlank()) DemoInboxSource() else server(secret)

/**
 * The messages read on this device: their ids by customer, the last [LIMIT] of each. The storage is the shop's own; the
 * key has a hash of the customer and never the phone itself. Kept because it is not known whether `track/opened`
 * changes `statistics.opened` of the list. A stored value that does not parse (or is not a string) is nothing read. One
 * that cannot be read is not that but unknown: what is read meanwhile stays in memory and nothing is written over it;
 * every next call tries again and then puts both together.
 */
internal class InboxReads(
    private val storage: ShopStorage,
    private val shopId: String,
    private val log: (String) -> Unit = {}
) {
    private var customer: String? = null
    private var ids = linkedSetOf<String>()

    // What is on the device could not be read: [ids] are only those of this launch.
    private var unknown = false

    // Read while it was so, by customer.
    private val unsaved = mutableMapOf<String, Set<String>>()

    fun has(customer: String, id: String): Boolean = id in of(customer)

    fun add(customer: String, read: Collection<String>) {
        if (of(customer).addAll(read)) keep(customer)
    }

    /** The last [LIMIT] of [ids], on the device too — unless what it has is unknown. */
    private fun keep(customer: String) {
        ids = LinkedHashSet(ids.toList().takeLast(LIMIT))
        if (unknown) {
            unsaved[customer] = LinkedHashSet(ids)
        } else {
            storage.write(keyOf(shopId, customer), JSONArray(ids.toList()).toString())
            unsaved.remove(customer)
        }
    }

    private fun of(customer: String): LinkedHashSet<String> {
        if (this.customer != customer || unknown) {
            val again = this.customer == customer
            val stored = load(customer, quiet = again)
            this.customer = customer
            unknown = stored == null
            ids = LinkedHashSet(stored.orEmpty())
            val merged = ids.addAll(unsaved[customer].orEmpty())
            if (merged && !unknown) keep(customer)
        }
        return ids
    }

    /** `null` — what is on the device cannot be read now; [quiet] — it has been logged. */
    private fun load(customer: String, quiet: Boolean): Set<String>? {
        val text = try {
            storage.read(keyOf(shopId, customer))
        } catch (error: ClassCastException) {
            log("messages: the stored read ones are not a string, none is")
            null
        } catch (error: Exception) {
            if (!quiet) log("messages: the read ones cannot be read (${error.javaClass.simpleName}), nothing is written over them")
            return null
        } ?: return emptySet()
        return try {
            val array = JSONArray(text)
            (0 until array.length()).mapTo(linkedSetOf()) { array.getString(it) }
        } catch (error: Exception) {
            log("messages: the read ones do not parse (${error.javaClass.simpleName}), none is")
            emptySet()
        }
    }

    companion object {
        const val LIMIT = 500

        fun keyOf(shopId: String, customer: String): String =
            "demo_shop_read_" + MessageDigest.getInstance("SHA-256").digest("$shopId:$customer".toByteArray())
                .joinToString("") { "%02x".format(Locale.ROOT, it) }
    }
}

/**
 * The shop's "backend" of messages for the kit's messages screens: what the [source] has as the kit's groups and pages,
 * with the dates and times in words, and what is read. A message is unread when neither the server nor this device
 * ([reads]) says otherwise. The groups go by their newest message.
 *
 * Reading writes the device's record at once and then tells the source, at most [MAX_POSTS] at a time, in the shop's
 * [scope]: nobody waits for it, and its failure changes nothing on the screens.
 *
 * Every call is of a customer ([ShopUser.customer]): what was loaded for one is never given to another.
 */
internal class ShopInbox(
    private val source: InboxSource,
    private val reads: InboxReads,
    private val zone: () -> TimeZone = TimeZone::getDefault,
    private val clock: () -> Long = System::currentTimeMillis,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    private val log: (String) -> Unit = {}
) {
    private class Loaded(val customer: String) {
        /** The messages the groups were made of; `null` — not loaded yet. */
        var recent: List<InboxItem>? = null
        val items = mutableMapOf<String, InboxItem>()
    }

    private var loaded: Loaded? = null
    private val posts = Semaphore(MAX_POSTS)

    private fun of(customer: String): Loaded =
        loaded?.takeIf { it.customer == customer } ?: Loaded(customer).also { loaded = it }

    suspend fun groups(customer: String): List<PersonalizationInboxGroup> {
        load(customer)
        return groupsOf(customer)
    }

    /** The unread messages of all the groups, loaded now. */
    suspend fun unread(customer: String): Int {
        load(customer)
        return knownUnread(customer) ?: 0
    }

    /** The same of the last load, with what was read since; `null` — nothing loaded for this customer. */
    fun knownUnread(customer: String): Int? = of(customer).recent?.count { isUnread(customer, it) }

    /** A group for the title of its feed: of the last load, else (a restored screen) what the source knows of it. */
    fun group(customer: String, groupId: String): PersonalizationInboxGroup =
        groupsOf(customer).firstOrNull { it.id == groupId } ?: groupOf(source.info(groupId), emptyList(), customer)

    suspend fun page(customer: String, groupId: String, page: Int): PersonalizationInboxPage {
        val into = of(customer)
        val slice = source.page(customer, groupId, page)
        slice.items.forEach { into.items[it.id] = it }
        val now = clock()
        return PersonalizationInboxPage(slice.items.map { it.toMessage(customer, now) }, slice.hasMore)
    }

    /** The link of a message to open on a tap: http(s) only; `null` — it has none. */
    fun linkOf(customer: String, id: String): String? = of(customer).items[id]?.link

    fun read(customer: String, ids: List<String>) = read(customer, ids.mapNotNull { of(customer).items[it] }.filter { isUnread(customer, it) })

    /** "Mark all as read": the unread messages the groups were made of. */
    suspend fun readAll(customer: String) {
        if (of(customer).recent == null) load(customer)
        read(customer, of(customer).recent.orEmpty().filter { isUnread(customer, it) })
    }

    @JvmName("readItems")
    private fun read(customer: String, items: List<InboxItem>) {
        if (items.isEmpty()) return
        reads.add(customer, items.map { it.id })
        items.forEach { item ->
            scope.launch {
                posts.withPermit {
                    try {
                        source.opened(item)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        log("messages: a read message was not sent: ${inboxErrorLog(error)}")
                    }
                }
            }
        }
    }

    private suspend fun load(customer: String) {
        // The answer goes where it was asked for: a late one of another customer changes nothing of this one.
        val into = of(customer)
        val recent = source.recent(customer).distinctBy { it.id }
        into.recent = recent
        recent.forEach { into.items[it.id] = it }
    }

    private fun isUnread(customer: String, item: InboxItem): Boolean = !item.opened && !reads.has(customer, item.id)

    private fun groupsOf(customer: String): List<PersonalizationInboxGroup> =
        of(customer).recent.orEmpty()
            .groupBy { it.group }
            .map { (id, items) -> id to items.sortedByDescending { it.sentAt ?: Long.MIN_VALUE } }
            .sortedByDescending { (_, items) -> items.first().sentAt ?: Long.MIN_VALUE }
            .map { (id, items) -> groupOf(source.info(id), items, customer) }

    private fun groupOf(info: InboxGroupInfo, items: List<InboxItem>, customer: String): PersonalizationInboxGroup {
        val last = items.firstOrNull()
        return PersonalizationInboxGroup(
            id = info.id,
            title = info.title,
            details = info.details ?: last?.let { it.title ?: it.text },
            time = last?.let { inboxTime(it, clock(), zone(), dated = true) },
            unreadCount = items.count { isUnread(customer, it) },
            avatarView = info.avatarView
        )
    }

    private fun InboxItem.toMessage(customer: String, now: Long) = PersonalizationInboxMessage(
        id = id,
        text = text,
        date = sentAt?.let { inboxDay(it, now, zone()) }.orEmpty(),
        title = title,
        time = inboxTime(this, now, zone(), dated = false),
        unread = isUnread(customer, this),
        clickable = link != null
    )

    private companion object {
        const val MAX_POSTS = 4
    }
}

private val InboxItem.link: String?
    get() = url?.takeIf { it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true) }

/**
 * When a message came: less than a minute ago — "Now", less than an hour — "N min ago", today — "14:05"; an earlier
 * day — its date in the list of groups ([dated]) and the time in a feed, where the date is over the messages. A message
 * with the day only has the date in the list and nothing in a feed.
 */
internal fun inboxTime(item: InboxItem, now: Long, zone: TimeZone, dated: Boolean): String? {
    val sentAt = item.sentAt ?: return null
    val today = dayNumber(sentAt, zone) == dayNumber(now, zone)
    if (item.dayOnly) return if (dated) inboxDay(sentAt, now, zone) else null
    val ago = now - sentAt
    return when {
        ago in 0 until MINUTE_MS -> "Now"
        ago in MINUTE_MS until HOUR_MS -> "${ago / MINUTE_MS} min ago"
        dated && !today -> dateText(sentAt, zone)
        else -> clockText(sentAt, zone)
    }
}

/** The day over the messages of a feed: "Today", "Yesterday", "20 December 2026". */
internal fun inboxDay(sentAt: Long, now: Long, zone: TimeZone): String = when (dayNumber(now, zone) - dayNumber(sentAt, zone)) {
    0L -> "Today"
    1L -> "Yesterday"
    else -> dateText(sentAt, zone)
}

/** The time of [millis] in [zone]: "14:05". */
internal fun clockText(millis: Long, zone: TimeZone): String =
    calendar(millis, zone).let { "%02d:%02d".format(Locale.US, it.get(Calendar.HOUR_OF_DAY), it.get(Calendar.MINUTE)) }

/** The day of [millis] in [zone]: "20 December 2026". */
internal fun dateText(millis: Long, zone: TimeZone): String = calendar(millis, zone).let {
    "${it.get(Calendar.DAY_OF_MONTH)} ${DateFormatSymbols(Locale.US).months[it.get(Calendar.MONTH)]} ${it.get(Calendar.YEAR)}"
}

/** The calendar day of [millis] in [zone], numbered: days in a row differ by one, whatever the clocks do. */
private fun dayNumber(millis: Long, zone: TimeZone): Long = Math.floorDiv(millis + zone.getOffset(millis), DAY_MS)

private fun calendar(millis: Long, zone: TimeZone): Calendar = Calendar.getInstance(zone, Locale.US).apply { timeInMillis = millis }

private const val MINUTE_MS = 60_000L
private const val HOUR_MS = 60 * MINUTE_MS
private const val DAY_MS = 24 * HOUR_MS

// --- The server -----------------------------------------------------------------------------------------------

/**
 * A failure of the messages' server, and of the reviews'. Only its kind: the message goes to the log, and those of the network may carry
 * the request's URL with the secret and the phone.
 */
internal class InboxError(kind: String) : Exception(kind)

internal fun inboxErrorLog(error: Throwable): String =
    if (error is InboxError) error.message.orEmpty() else error.javaClass.simpleName

internal class InboxAnswer(val code: Int, val body: String)

/** The demo's own HTTP of the messages and the reviews; throws when there is no answer. */
internal interface InboxHttp {
    suspend fun get(url: String): InboxAnswer
    suspend fun post(url: String, json: String): InboxAnswer
}

/** `HttpURLConnection` on a background thread; a cancelled call closes its connection. Nothing of it is logged. */
internal class UrlInboxHttp : InboxHttp {

    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override suspend fun get(url: String) = call(url, null)

    override suspend fun post(url: String, json: String) = call(url, json)

    private suspend fun call(url: String, json: String?): InboxAnswer = suspendCancellableCoroutine<Result<InboxAnswer>> { continuation ->
        val connection = URL(url).openConnection() as HttpURLConnection
        io.launch {
            val answer = runCatching {
                connection.connectTimeout = INBOX_TIMEOUT_MS.toInt()
                connection.readTimeout = INBOX_TIMEOUT_MS.toInt()
                connection.setRequestProperty("Accept", "application/json")
                if (json != null) {
                    connection.requestMethod = "POST"
                    connection.doOutput = true
                    connection.setRequestProperty("Content-Type", "application/json")
                    connection.outputStream.use { it.write(json.toByteArray()) }
                }
                val code = connection.responseCode
                val stream = if (code >= HttpURLConnection.HTTP_BAD_REQUEST) connection.errorStream else connection.inputStream
                InboxAnswer(code, stream?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty())
            }
            connection.disconnect()
            if (continuation.isActive) continuation.resume(answer)
        }
        continuation.invokeOnCancellation { io.launch { connection.disconnect() } }
    }.getOrThrow()
}

/** How long the messages wait for the server. */
internal const val INBOX_TIMEOUT_MS = 10_000L

/** One answer within [timeoutMs]; whatever the network throws becomes its kind only. */
internal suspend fun inboxAnswer(timeoutMs: Long, call: suspend () -> InboxAnswer): InboxAnswer = try {
    withTimeoutOrNull(timeoutMs) { call() } ?: throw InboxError("no answer in $timeoutMs ms")
} catch (error: CancellationException) {
    throw error
} catch (error: InboxError) {
    throw error
} catch (error: Exception) {
    throw InboxError(error.javaClass.simpleName)
}

/** A channel of mailings as a group: the server's names of it and how it looks. */
internal enum class InboxChannel(val id: String, val title: String, val channels: List<String>, val avatarView: AvatarView) {
    PUSH("push", "Push notifications", listOf("mobile_push", "web_push"), AvatarView.INFO),
    EMAIL("email", "Email", listOf("email"), AvatarView.WARNING),
    SMS("sms", "SMS", listOf("sms"), AvatarView.SUCCESS),
    TELEGRAM("telegram", "Telegram", listOf("telegram"), AvatarView.INFO),
    WHATSAPP("whatsapp", "WhatsApp", listOf("whatsapp"), AvatarView.SUCCESS),
    MAX("max", "MAX", listOf("max"), AvatarView.DANGER),
    WALLET("wallet", "Wallet", listOf("wallet"), AvatarView.NEUTRAL),

    /** All the messages together: the answer does not say the channel of some, or it is one the demo does not know. */
    OTHER("messages", "Messages", emptyList(), AvatarView.NEUTRAL);

    companion object {
        val all: List<String> = values().flatMap { it.channels }

        fun of(channel: String?): InboxChannel = values().firstOrNull { channel in it.channels } ?: OTHER

        fun byId(id: String): InboxChannel = values().firstOrNull { it.id == id } ?: OTHER
    }
}

/**
 * The customer's messages on the server: `GET /notifications` with the shop's secret, by the phone, of the last
 * [HISTORY_DAYS] days (the server answers nothing without `date_from`, and its documentation asks for two weeks at
 * most), and `POST /track/opened` for a read one, without the secret. A group is a channel: the list is one request of
 * all of them, laid out by `channel` of the answer; with even one message without it all are one group, whose feed is
 * all the channels: the feed of the rest could not be asked for. 404 is "User is not found": the shop has sent nothing.
 *
 * The secret is the server's: a real app keeps it on its backend, the demo takes it from local.properties to show the
 * server path. It is never logged, and no error of this class carries the URL it is in.
 */
internal class ServerInboxSource(
    private val shopId: String,
    private val secret: String,
    private val http: InboxHttp = UrlInboxHttp(),
    private val clock: () -> Long = System::currentTimeMillis,
    private val zone: () -> TimeZone = TimeZone::getDefault,
    private val timeoutMs: Long = INBOX_TIMEOUT_MS
) : InboxSource {

    /**
     * How far the server's pages are ahead of the kit's, by customer and group: those with nothing to show were passed
     * over. The first page starts it anew.
     */
    private val ahead = mutableMapOf<Pair<String, String>, Int>()

    override fun info(groupId: String): InboxGroupInfo =
        InboxChannel.byId(groupId).let { InboxGroupInfo(it.id, it.title, it.avatarView) }

    override suspend fun recent(customer: String): List<InboxItem> {
        val items = messages(customer, InboxChannel.all, page = 1, RECENT_LIMIT).items
        val other = InboxChannel.OTHER.id
        return if (items.any { it.group == other }) items.map { it.copy(group = other) } else items
    }

    override suspend fun page(customer: String, groupId: String, page: Int): InboxSlice {
        val channel = InboxChannel.byId(groupId)
        val channels = if (channel == InboxChannel.OTHER) InboxChannel.all else channel.channels
        val feed = customer to groupId
        val from = if (page == 1) 1 else page + (ahead[feed] ?: 0)
        var slice = messages(customer, channels, from, PAGE_LIMIT)
        // An empty page is the end of a feed for the kit, and a full one with nothing to show is not: the next one goes
        // instead.
        var skipped = 0
        while (slice.items.isEmpty() && slice.hasMore && skipped < MAX_SKIPPED) {
            skipped++
            slice = messages(customer, channels, from + skipped, PAGE_LIMIT)
        }
        ahead[feed] = from + skipped - page
        return slice
    }

    override suspend fun opened(item: InboxItem) {
        val code = item.code ?: return
        // The history calls a chain "trigger" too; `track/opened` takes only "chain".
        val type = if (item.type == "trigger") "chain" else item.type ?: return
        val body = JSONObject().put("shop_id", shopId).put("code", code).put("type", type)
        val answer = answer { http.post("$HOST/track/opened", body.toString()) }
        if (answer.code !in 200..299) throw InboxError("HTTP ${answer.code}")
    }

    private suspend fun messages(customer: String, channels: List<String>, page: Int, limit: Int): InboxSlice {
        val from = calendar(clock(), zone()).apply { add(Calendar.DAY_OF_MONTH, -HISTORY_DAYS) }
        val query = listOf(
            "shop_id" to shopId,
            "shop_secret" to secret,
            "phone" to customer.filter { it in '0'..'9' },
            "type" to TYPES,
            "channel" to channels.joinToString(","),
            "page" to page.toString(),
            "limit" to limit.toString(),
            "date_from" to "%04d-%02d-%02d".format(Locale.US, from.get(Calendar.YEAR), from.get(Calendar.MONTH) + 1, from.get(Calendar.DAY_OF_MONTH))
        ).joinToString("&") { (name, value) -> "$name=${URLEncoder.encode(value, "UTF-8")}" }
        val answer = answer { http.get("$HOST/notifications?$query") }
        if (answer.code == HttpURLConnection.HTTP_NOT_FOUND) return InboxSlice(emptyList(), hasMore = false)
        if (answer.code !in 200..299) throw InboxError("HTTP ${answer.code}")
        val sent = inboxMessages(answer.body)
        return InboxSlice(sent.mapNotNull { inboxItem(it, zone()) }, hasMore = sent.size >= limit)
    }

    private suspend fun answer(call: suspend () -> InboxAnswer): InboxAnswer = inboxAnswer(timeoutMs, call)

    companion object {
        const val HOST = "https://api.rees46.ru"
        const val TYPES = "bulk,chain,transactional"
        const val HISTORY_DAYS = 14
        const val RECENT_LIMIT = 50
        const val PAGE_LIMIT = 20

        /** Pages in a row with nothing to show that are passed over. */
        const val MAX_SKIPPED = 3
    }
}

/** `payload.messages` of an answer; anything else is an error. */
internal fun inboxMessages(body: String): List<JSONObject> {
    val messages = try {
        JSONObject(body).optJSONObject("payload")?.optJSONArray("messages")
    } catch (_: JSONException) {
        null
    } ?: throw InboxError("an answer without messages")
    return (0 until messages.length()).mapNotNull(messages::optJSONObject)
}

/**
 * A message of `GET /notifications`: the subject is the title and the body the text. Without a body, or with one in
 * HTML (an e-mail), the subject alone is the text; with neither there is nothing to show — `null`.
 */
internal fun inboxItem(json: JSONObject, zone: TimeZone): InboxItem? {
    // `optString` gives "null" for a JSON null on Android.
    fun text(name: String): String? = json.opt(name)?.takeIf { it != JSONObject.NULL }?.toString()?.trim()?.takeIf { it.isNotEmpty() }
    val subject = text("subject")
    val body = text("body")?.takeUnless { HTML_TAG.containsMatchIn(it) }
    val type = text("type")
    val code = text("code")
    val sentAt = text("sent_at")?.let { orderTime(it, zone)?.millis }
    val day = if (sentAt == null) text("date")?.let { dayStart(it, zone) } else null
    return InboxItem(
        id = code ?: listOf(type, text("campaign_id"), text("sent_at") ?: text("date")).joinToString("-") { it.orEmpty() },
        group = InboxChannel.of(text("channel")).id,
        text = body ?: subject ?: return null,
        title = subject?.takeIf { body != null },
        sentAt = sentAt ?: day,
        dayOnly = day != null,
        opened = json.optJSONObject("statistics")?.optBoolean("opened") == true,
        url = text("url"),
        code = code,
        type = type
    )
}

/** A tag or a doctype: `<p>`, `</div>`, `<br/>`, `<a href="…">`; "a < b" is not one. */
private val HTML_TAG = Regex("""<(!doctype|!--|/?[a-z][a-z0-9]*)(\s[^<>]*)?/?>|<!--""", RegexOption.IGNORE_CASE)

private val DAY = Regex("""^(\d{4})-(\d{2})-(\d{2})""")

/** The start of the day `YYYY-MM-DD` in [zone]: the day stays itself wherever the device is. */
private fun dayStart(date: String, zone: TimeZone): Long? {
    val (year, month, day) = (DAY.find(date) ?: return null).destructured.toList().map(String::toInt)
    if (month !in 1..12 || day !in 1..31) return null
    return Calendar.getInstance(zone, Locale.US).apply { clear(); set(year, month - 1, day) }.timeInMillis
}

// --- The stub -------------------------------------------------------------------------------------------------

/**
 * The demo's messages without the shop's secret and any network: three groups of the mock-up. Orders has more than two
 * pages of [PAGE] over several days, so older ones load on the way up; unread are the newest of every group. Their
 * times go from [now], when the source was made; the ids are always the same, so what was read stays read.
 */
internal class DemoInboxSource(now: Long = System.currentTimeMillis(), private val delayMs: Long = DEMO_AUTH_DELAY_MS) : InboxSource {

    private val items = demoInboxItems(now)

    override fun info(groupId: String): InboxGroupInfo =
        GROUPS.firstOrNull { it.id == groupId } ?: InboxGroupInfo(groupId, "Messages", AvatarView.NEUTRAL)

    override suspend fun recent(customer: String): List<InboxItem> {
        delay(delayMs)
        return items
    }

    override suspend fun page(customer: String, groupId: String, page: Int): InboxSlice {
        delay(delayMs)
        val group = items.filter { it.group == groupId }
        return InboxSlice(group.drop((page - 1) * PAGE).take(PAGE), hasMore = group.size > page * PAGE)
    }

    override suspend fun opened(item: InboxItem) = Unit

    companion object {
        const val PAGE = 20
        const val ORDERS = "orders"
        const val PROMOTIONS = "promotions"
        const val BONUSES = "bonuses"

        val GROUPS = listOf(
            InboxGroupInfo(ORDERS, "Orders", AvatarView.INFO, "Order and return status updates"),
            InboxGroupInfo(PROMOTIONS, "Promotions", AvatarView.DANGER, "New deals, arrivals and special offers"),
            InboxGroupInfo(BONUSES, "Bonuses", AvatarView.WARNING, "Bonus accruals and write-offs")
        )
    }
}

/** The stub's messages, the newest of every group first. */
internal fun demoInboxItems(now: Long): List<InboxItem> {
    fun group(id: String, unread: Int, texts: List<Triple<String, String, String?>>, sentAt: (Int) -> Long) =
        texts.mapIndexed { index, (title, text, url) ->
            InboxItem(
                id = "demo-$id-${texts.size - index}",
                group = id,
                text = text,
                title = title,
                sentAt = sentAt(index),
                opened = index >= unread,
                url = url
            )
        }

    val steps = listOf(
        "is ready for pickup" to "Your order is waiting for you at the pickup point. We will keep it for five days, bring the code from the app.",
        "has been shipped" to "The courier service has taken the parcel. You can follow it in the order's details.",
        "is being assembled" to "We are putting your order together.",
        "has been placed" to "Thank you for your order! We will write as soon as its status changes, there is no need to call the shop.",
        "has been delivered" to "Your order has been delivered. We hope you like it: tell us what you think of the products.",
        "return accepted" to "We have received the return and checked it. The money will be back on your card within three business days."
    )
    val orders = List(DEMO_ORDER_MESSAGES) { index ->
        val (what, text) = steps[index % steps.size]
        Triple("Order #${345 - index / 2} $what", text, null)
    }
    val promotions = listOf(
        Triple("Winter sale has begun", "Up to 40% off jackets, boots and everything warm. Only until the end of the week, while the sizes are there.", "https://rees46.ru"),
        Triple("New arrivals for runners", "Light shoes, windbreakers and bottles: the spring collection is already in the shop.", "https://rees46.ru"),
        Triple("Free delivery this weekend", "Any order, any sum. No promo code is needed.", null),
        Triple("Two for one", "Take two pairs of sunglasses and pay for one.", "https://rees46.ru"),
        Triple("Gift ideas under 2 000 ₽", "We have picked the things people buy as presents most often.", null)
    )
    val bonuses = listOf(
        Triple("+250 bonuses", "For order #345. You can pay up to 30% of your next order with them.", null),
        Triple("−500 bonuses", "Written off as a part of the payment for order #341.", null),
        Triple("Bonuses expire soon", "120 bonuses are valid until the end of the month.", null),
        Triple("+100 bonuses", "A welcome gift for joining the loyalty program.", null)
    )
    return group(DemoInboxSource.ORDERS, unread = 5, orders) { now - 2 * MINUTE_MS - it * 173 * MINUTE_MS } +
        group(DemoInboxSource.PROMOTIONS, unread = 2, promotions) { now - 50 * MINUTE_MS - it * 31 * HOUR_MS } +
        group(DemoInboxSource.BONUSES, unread = 1, bonuses) { now - 26 * HOUR_MS - it * 49 * HOUR_MS }
}

/** Two full pages of the stub's Orders and a third. */
internal const val DEMO_ORDER_MESSAGES = 48

// --- The badge ---------------------------------------------------------------------------------------------------

/**
 * A number of the signed-in customer on Account: the last known ([known]) at once and the loaded one ([load]) after it,
 * only of the customer signed in; nobody or zero — `null`, no badge. A failure keeps the last known and goes to the log
 * as [name].
 */
internal open class CustomerBadge(
    private val session: ShopSession,
    private val known: (customer: String) -> Int?,
    private val load: suspend (customer: String) -> Int,
    private val name: String,
    private val scope: CoroutineScope,
    private val log: (String) -> Unit,
    private val show: (Int?) -> Unit
) {
    private var job: Job? = null

    /** Account shows, or another customer does. */
    fun refresh() {
        job?.cancel()
        val customer = session.user?.customer
        show(customer?.let(known)?.takeIf { it > 0 })
        customer ?: return
        job = scope.launch {
            val number = try {
                load(customer)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                log("$name did not come: ${inboxErrorLog(error)}")
                return@launch
            }
            if (session.user?.customer == customer) show(number.takeIf { it > 0 })
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }
}

/** The unread messages. */
internal class MessagesBadge(
    session: ShopSession,
    inbox: ShopInbox,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    log: (String) -> Unit = {},
    show: (Int?) -> Unit
) : CustomerBadge(session, inbox::knownUnread, inbox::unread, "messages: the unread number", scope, log, show)
