package com.personalization.demo.shop

import android.util.Log
import android.view.View
import android.widget.FrameLayout
import com.personalization.demo.DemoPhotos
import com.personalization.ui.components.PersonalizationReviewSection
import com.personalization.ui.components.PersonalizationStatus
import com.personalization.ui.components.PersonalizationToast
import com.personalization.ui.widgets.PersonalizationNewReviewScreen
import com.personalization.ui.widgets.PersonalizationReviewForm
import com.personalization.ui.widgets.PersonalizationReviewItem
import com.personalization.ui.widgets.PersonalizationReviewRecord
import com.personalization.ui.widgets.PersonalizationReviewSubmitResult
import com.personalization.ui.widgets.PersonalizationReviewsPage
import com.personalization.ui.widgets.PersonalizationReviewsScreen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale
import java.util.TimeZone

/**
 * A review the customer has left: on [product] of [order], [comment] its only text and [state] the server's word of
 * moderation. [photos] are the stub's only: the API has none.
 */
internal data class ShopReview(
    val id: String,
    val order: String,
    val product: String,
    val rating: Int,
    val comment: String? = null,
    val state: String? = null,
    val createdAt: Long? = null,
    val photos: List<String> = emptyList()
)

/** A purchase as an id of the kit's waiting product: the order and the product, whatever characters they have. */
internal fun purchaseId(order: String, product: String): String = JSONArray(listOf(order, product)).toString()

internal val OrderedProduct.purchase: String get() = purchaseId(order, product)
internal val ShopReview.purchase: String get() = purchaseId(order, product)

/** Where the reviews come from and go to: the server with the shop's secret, the demo's stub without it. */
internal interface ReviewsSource {
    /** The products are the shop's own: a tap can open their pages. */
    val realProducts: Boolean

    /** All the reviews of the customer, newest first. */
    suspend fun reviews(customer: String): List<ShopReview>

    /** The products of the customer's orders, newest first. */
    suspend fun products(customer: String): OrderedProducts

    /** Leaves a review; one already left on the purchase is fine too. Throws when it is not. */
    suspend fun create(customer: String, product: OrderedProduct, rating: Int, comment: String?)
}

/** With the shop's [secret] ([shopSecretOrNull]) — [server] of it, as the messages; without — [stub]. */
internal fun reviewsSourceOf(secret: String?, server: (secret: String) -> ReviewsSource, stub: () -> ReviewsSource): ReviewsSource =
    if (secret.isNullOrBlank()) stub() else server(secret)

/**
 * The shop's "backend" of reviews for the kit's reviews screens: the reviews of the [source] by pages of [PAGE], and the
 * products waiting for one — those of the orders that are not cancelled without a review of the same order.
 *
 * What was sent in this session is on top of the list, on moderation, until the source's list has it, and does not wait;
 * neither does what is being sent now, until it fails. The first page after a sending — one on its way at that moment
 * too — is answered at once from what is known, the next showings ask the source; when it fails, what is known stays.
 *
 * The name and the picture of a reviewed product are its order's; of one in no order — of [products] (the SDK's
 * `getProductInfo`), at most [MAX_PRODUCTS] at a time and for the shown page only. The page waits for them and for the
 * orders [namesTimeoutMs] at most, both together: a product not found by then goes by its id, and what comes later is kept
 * for the next showing; of late orders the screens are told ([addListener]). Orders without the server's never replace
 * those known with them.
 *
 * Every call is of a customer ([ShopUser.customer]): what was loaded for one is never given to another.
 */
internal class ShopReviews(
    private val source: ReviewsSource,
    private val products: suspend (id: String) -> CartProduct?,
    private val zone: () -> TimeZone = TimeZone::getDefault,
    private val clock: () -> Long = System::currentTimeMillis,
    private val namesTimeoutMs: Long = NAMES_TIMEOUT_MS,
    private val productTimeoutMs: Long = INBOX_TIMEOUT_MS,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    private val log: (String) -> Unit = {}
) {
    private class Loaded(val customer: String) {
        var reviews: List<ShopReview>? = null
        var ordered: OrderedProducts? = null

        /** Every product given so far, by purchase: what is on a screen can be sent whatever the later orders say. */
        val bought = mutableMapOf<String, OrderedProduct>()

        // Loads by their start: a slower earlier one does not replace a later one.
        var started = 0
        var kept = 0
        var ordersStarted = 0
        var ordersKept = 0

        /** The reviews sent in this session, newest first, by their purchases. */
        val sent = mutableListOf<ShopReview>()

        /** The purchases whose reviews are on their way, with what will come of each: `null` — taken, or why it is not. */
        val sending = mutableMapOf<String, CompletableDeferred<Exception?>>()

        /** What is known is newer than the last load: the next first page is that. */
        var fresh = false

        /** Completes when what is known changes other than by a load, and gives way to another one. */
        var change = CompletableDeferred<Unit>()

        /** The source's reviews under those sent it has not got yet. */
        val all: List<ShopReview>?
            get() = reviews?.let { known ->
                val there = known.mapTo(HashSet()) { it.purchase }
                sent.filterNot { it.purchase in there } + known
            }
    }

    // Reviews sent in this session are remembered when another customer signs in and the first one comes back.
    private val customers = mutableMapOf<String, Loaded>()
    private val found = mutableMapOf<String, CartProduct>()
    private val lookups = mutableMapOf<String, Deferred<CartProduct?>>()
    private val permits = Semaphore(MAX_PRODUCTS)
    private val listeners = mutableListOf<() -> Unit>()

    private fun of(customer: String): Loaded = customers.getOrPut(customer) { Loaded(customer) }

    /** Taps on products can open their pages. */
    val realProducts: Boolean get() = source.realProducts

    /** [page] from 1; the first loads everything anew, the next ones go on with what it has loaded. */
    suspend fun page(customer: String, page: Int): PersonalizationReviewsPage {
        val into = of(customer)
        if (page == 1 && into.fresh) {
            // At once: the names still unknown are looked for, not waited for.
            searchesOf(into, sliceOf(into, page).map { it.product })
        } else {
            untilChange(into) {
                val orders = if (page == 1 || into.reviews == null) ask(into) else null
                try {
                    if (orders != null) loadForPage(into)
                    waitForNames(into, page, orders)
                } finally {
                    orders?.left = true
                }
            }
        }
        if (page == 1) into.fresh = false
        // Of what is known now: a review may have been sent while the names were looked for.
        val slice = sliceOf(into, page)
        val names = namesOf(into, slice.map { it.product })
        val total = into.all.orEmpty().size
        return PersonalizationReviewsPage(
            reviews = slice.map { review -> review.toRecord(names.getValue(review.product)) },
            hasMore = total > page * PAGE,
            total = total,
            waitingCount = waitingOf(into)?.size ?: 0
        )
    }

    private fun sliceOf(into: Loaded, page: Int): List<ShopReview> = into.all.orEmpty().drop((page - 1) * PAGE).take(PAGE)

    /** [work] on a page; what is known changing meanwhile ends it: the page is right without it. */
    private suspend fun untilChange(into: Loaded, work: suspend () -> Unit) = coroutineScope {
        val job = async { work() }
        select<Unit> {
            job.onAwait {}
            into.change.onAwait { job.cancel() }
        }
    }

    /** The reviews failing is the page's failure only when none are known. */
    private suspend fun loadForPage(into: Loaded) {
        try {
            loadReviews(into)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            if (into.reviews == null) throw error
            log("reviews: they did not come, the known ones are shown: ${inboxErrorLog(error)}")
        }
    }

    /**
     * The orders and the names they do not have, [namesTimeoutMs] for both. The orders name most of the products, so the
     * others are looked for after them — but from the half of the time without them.
     */
    private suspend fun waitForNames(into: Loaded, page: Int, orders: OrdersRequest?) {
        withTimeoutOrNull(namesTimeoutMs) {
            orders?.let { withTimeoutOrNull(namesTimeoutMs / 2) { it.failure.await() } }
            searchesOf(into, sliceOf(into, page).map { it.product }).awaitAll()
            orders?.failure?.await()?.let(::logNoOrders)
        }
    }

    private fun logNoOrders(error: Exception) = log("reviews: the orders did not come: ${inboxErrorLog(error)}")

    /** The products waiting for a review, loaded now. Throws when the reviews or the orders do not come. */
    suspend fun waiting(customer: String): List<PersonalizationReviewItem> {
        val into = of(customer)
        load(into)
        withTimeoutOrNull(namesTimeoutMs) { searchesOf(into, waitingOf(into).orEmpty().map { it.product }).awaitAll() }
        val waiting = waitingOf(into).orEmpty()
        val names = namesOf(into, waiting.map { it.product })
        return waiting.map { it.toItem(names.getValue(it.product)) }
    }

    /** How many products wait, loaded now. */
    suspend fun waitingCount(customer: String): Int {
        val into = of(customer)
        load(into)
        return waitingOf(into).orEmpty().size
    }

    /** The same of the last load, without those reviewed since; `null` — nothing loaded for this customer. */
    fun knownWaitingCount(customer: String): Int? = waitingOf(of(customer))?.size

    /** The waiting products of the last load; `null` — not loaded, or a name of theirs is still to be asked for. */
    fun knownWaiting(customer: String): List<PersonalizationReviewItem>? {
        val waiting = waitingOf(of(customer)) ?: return null
        return waiting.map { product -> product.toItem(named(product) ?: return null) }
    }

    /** The product of a shown review; `null` — it is not known any more. */
    fun productOf(customer: String, reviewId: String): String? = of(customer).all?.firstOrNull { it.id == reviewId }?.product

    /**
     * Sends the review of the waiting product [itemId]. Throws when it was not taken. While one of the same purchase is on
     * its way there is no second request: its answer is the answer.
     */
    suspend fun submit(customer: String, itemId: String, form: PersonalizationReviewForm): PersonalizationReviewSubmitResult {
        val into = of(customer)
        into.sending[itemId]?.let { first ->
            first.await()?.let { throw it }
            return PersonalizationReviewSubmitResult.Ok
        }
        val product = into.bought[itemId] ?: throw InboxError("the purchase is not known")
        val text = reviewText(form)
        val answer = CompletableDeferred<Exception?>()
        into.sending[itemId] = answer
        into.fresh = into.reviews != null
        var failure: Exception? = InboxError("the sending was cancelled")
        try {
            source.create(customer, product, form.rating, text)
            failure = null
            into.sent.removeAll { it.purchase == itemId }
            into.sent.add(0, sentReview(product, form.rating, text, clock()))
        } catch (error: Exception) {
            if (error !is CancellationException) failure = error
            throw error
        } finally {
            into.sending.remove(itemId)
            answer.complete(failure)
            changed(into)
        }
        return PersonalizationReviewSubmitResult.Ok
    }

    /** What is known has changed on its own: the page on its way and the screens take it. Nothing known — nothing to take. */
    private fun changed(into: Loaded) {
        if (into.reviews == null) return
        into.fresh = true
        into.change.also { into.change = CompletableDeferred() }.complete(Unit)
        listeners.toList().forEach { it() }
    }

    /** The purchase [itemId] has a review by what is known; one still on its way is none. */
    fun isReviewed(customer: String, itemId: String): Boolean = of(customer).all.orEmpty().any { it.purchase == itemId }

    /**
     * Called when what is known has changed on its own: a review was sent or was not taken — the screen it was sent from
     * may have gone by then — or orders came that no one waits for any more.
     */
    fun addListener(listener: () -> Unit) {
        listeners += listener
    }

    fun removeListener(listener: () -> Unit) {
        listeners -= listener
    }

    /** The reviews and the orders together, both needed. */
    private suspend fun load(into: Loaded) {
        val orders = ask(into)
        try {
            loadReviews(into)
            orders.failure.await()?.let { throw it }
        } finally {
            orders.left = true
        }
    }

    private suspend fun loadReviews(into: Loaded) {
        val load = ++into.started
        val reviews = source.reviews(into.customer)
        if (load <= into.kept) return
        into.kept = load
        into.reviews = reviews.distinctBy { it.id }
    }

    /** A request of the orders: [failure] — `null` when they have come and are kept; [left] — no one waits for it. */
    private class OrdersRequest {
        val failure = CompletableDeferred<Exception?>()
        var left = false
    }

    /** Asks for the orders in the shop's own scope: the page may not wait for their end. */
    private fun ask(into: Loaded): OrdersRequest {
        val load = ++into.ordersStarted
        val request = OrdersRequest()
        scope.launch {
            val failure = try {
                val new = keep(into, load, source.products(into.customer))
                if (request.left && new) changed(into)
                null
            } catch (error: Exception) {
                currentCoroutineContext().ensureActive()
                if (request.left) logNoOrders(error)
                error
            }
            request.failure.complete(failure)
        }
        return request
    }

    /** `true` — the known orders are others now. */
    private fun keep(into: Loaded, load: Int, ordered: OrderedProducts): Boolean {
        ordered.products.forEach { into.bought[it.purchase] = it }
        if (load <= into.ordersKept || (!ordered.complete && into.ordered?.complete == true)) return false
        into.ordersKept = load
        return (into.ordered != ordered).also { into.ordered = ordered }
    }

    private fun waitingOf(into: Loaded): List<OrderedProduct>? {
        val ordered = into.ordered?.products ?: return null
        val reviewed = (into.all ?: return null).mapTo(HashSet(into.sending.keys)) { it.purchase }
        return ordered.filter { !it.cancelled && it.purchase !in reviewed }.distinctBy { it.purchase }
    }

    private class Named(val name: String, val imageUrl: String?)

    private fun named(product: OrderedProduct): Named? = product.name.takeIf { it.isNotBlank() }?.let { Named(it, product.imageUrl) }

    /** What the products are called by now, by id: those of an order as it has them, the others as found, or their ids. */
    private fun namesOf(into: Loaded, ids: List<String>): Map<String, Named> {
        val ordered = into.ordered?.products.orEmpty().groupBy { it.product }
        return ids.distinct().associateWith { id ->
            ordered[id]?.firstNotNullOfOrNull(::named)
                ?: found[id]?.let { Named(it.name, it.imageUrl) }
                ?: Named(id, ordered[id]?.firstNotNullOfOrNull { it.imageUrl })
        }
    }

    /** Looks for the products of [ids] without a name yet. */
    private fun searchesOf(into: Loaded, ids: List<String>): List<Deferred<CartProduct?>> {
        val named = into.ordered?.products.orEmpty().filter { named(it) != null }.mapTo(HashSet()) { it.product }
        return ids.distinct().filter { it !in named && it !in found }.map(::lookup)
    }

    /** One request of a product at a time, in the shop's own scope: the page may not wait for its end. */
    private fun lookup(id: String): Deferred<CartProduct?> = lookups[id] ?: scope.async(start = CoroutineStart.LAZY) {
        try {
            permits.withPermit { withTimeoutOrNull(productTimeoutMs) { products(id) } }
                ?.takeIf { it.name.isNotBlank() }
                ?.also { found[id] = it }
        } catch (error: CancellationException) {
            // A timeout of the request's own is a failure as any other.
            currentCoroutineContext().ensureActive()
            null
        } catch (error: Exception) {
            log("reviews: a product did not come: ${inboxErrorLog(error)}")
            null
        } finally {
            lookups.remove(id)
        }
    }.also {
        lookups[id] = it
        it.start()
    }

    private fun OrderedProduct.toItem(named: Named) = PersonalizationReviewItem(purchase, named.name, imageUrl = imageUrl ?: named.imageUrl)

    private fun ShopReview.toRecord(named: Named): PersonalizationReviewRecord {
        val text = reviewParts(comment)
        val state = ReviewState.of(state)
        return PersonalizationReviewRecord(
            id = id,
            name = named.name,
            imageUrl = named.imageUrl,
            rating = rating.toFloat(),
            date = createdAt?.let { dateText(it, zone()) },
            time = createdAt?.let { clockText(it, zone()) },
            recommendation = text.recommended?.let { yes ->
                if (yes) PersonalizationNewReviewScreen.DEFAULT_RECOMMEND_YES_TEXT else PersonalizationNewReviewScreen.DEFAULT_RECOMMEND_NO_TEXT
            },
            sections = text.sections.map { (title, body) -> PersonalizationReviewSection(title, body) },
            photos = photos,
            statusText = state?.text,
            status = state?.status ?: PersonalizationStatus.Status.INFO
        )
    }

    companion object {
        const val PAGE = 10
        const val MAX_PRODUCTS = 4

        /** How long a page waits for the names of all its products. */
        const val NAMES_TIMEOUT_MS = 5_000L
    }
}

/** A review just sent: on moderation, as every new one. */
internal fun sentReview(product: OrderedProduct, rating: Int, comment: String?, at: Long) = ShopReview(
    id = "sent-${product.purchase}",
    order = product.order,
    product = product.product,
    rating = rating,
    comment = comment,
    state = ReviewState.MODERATION.state,
    createdAt = at
)

/** The server's word of moderation as the screens show it; any other is no status. */
internal enum class ReviewState(val state: String, val text: String, val status: PersonalizationStatus.Status) {
    MODERATION("moderation", "On moderation", PersonalizationStatus.Status.WARNING),
    PUBLISHED("published", "Published", PersonalizationStatus.Status.SUCCESS),
    REJECTED("rejected", "Rejected", PersonalizationStatus.Status.DANGER);

    companion object {
        fun of(state: String?): ReviewState? = values().firstOrNull { it.state == state }
    }
}

// --- The text ---------------------------------------------------------------------------------------------------

private const val RECOMMENDATION = "Recommendation"
private const val ADVANTAGES = "Advantages"
private const val DISADVANTAGES = "Disadvantages"
private const val COMMENT = "Comment"
private const val PART_GAP = "\n\n"
private val REVIEW_LABELS = listOf(RECOMMENDATION, ADVANTAGES, DISADVANTAGES, COMMENT)

/**
 * The form as the API's one text: a labelled part for everything entered, a blank line between them. The comment alone
 * goes without its label, unless it starts with one itself and would be read back as another part; nothing entered —
 * `null`, the review is the rating only.
 */
internal fun reviewText(form: PersonalizationReviewForm): String? {
    val parts = listOf(
        RECOMMENDATION to form.recommended?.let { if (it) "Yes" else "No" }.orEmpty(),
        ADVANTAGES to form.advantages.trim(),
        DISADVANTAGES to form.disadvantages.trim(),
        COMMENT to form.comment.trim()
    ).filter { (_, text) -> text.isNotEmpty() }
    if (parts.isEmpty()) return null
    parts.singleOrNull()?.let { (label, text) -> if (label == COMMENT && !startsWithLabel(text)) return text }
    return parts.joinToString(PART_GAP) { (label, text) -> "$label: $text" }
}

private fun startsWithLabel(text: String) = REVIEW_LABELS.any { text.startsWith("$it:") }

/** A text taken apart: what [reviewText] has put together, title by title. */
internal data class ReviewParts(val recommended: Boolean? = null, val sections: List<Pair<String, String>> = emptyList())

/** The parts of a [reviewText]; any other text is one "Comment", no text — nothing. */
internal fun reviewParts(text: String?): ReviewParts {
    val whole = text?.replace("\r\n", "\n")?.trim()?.takeIf { it.isNotEmpty() } ?: return ReviewParts()
    return ownParts(whole) ?: ReviewParts(sections = listOf(COMMENT to whole))
}

/** `null` — the text is not the demo's own: no label at its start, an empty part, an unknown recommendation. */
private fun ownParts(text: String): ReviewParts? {
    var label = REVIEW_LABELS.firstOrNull { text.startsWith("$it: ") } ?: return null
    var rest = text.removePrefix("$label: ")
    val parts = mutableListOf<Pair<String, String>>()
    while (true) {
        // The labels go in their order: one that is over is a part of the text.
        val next = REVIEW_LABELS.drop(REVIEW_LABELS.indexOf(label) + 1)
            .map { it to rest.indexOf("$PART_GAP$it: ") }
            .filter { (_, at) -> at >= 0 }
            .minByOrNull { (_, at) -> at }
        val body = (if (next == null) rest else rest.substring(0, next.second)).trim()
        if (body.isEmpty()) return null
        parts += label to body
        if (next == null) break
        label = next.first
        rest = rest.substring(next.second + "$PART_GAP$label: ".length)
    }
    val recommended = parts.firstOrNull { it.first == RECOMMENDATION }?.second?.let {
        when (it) {
            "Yes" -> true
            "No" -> false
            else -> return null
        }
    }
    return ReviewParts(recommended, parts.filterNot { it.first == RECOMMENDATION })
}

// --- The server -------------------------------------------------------------------------------------------------

/**
 * The customer's reviews on the server, by the phone with the shop's secret: `GET /reviews/client` — all at once, newest
 * first — and `POST /reviews/create`; the products are those of the orders the demo's Orders shows ([orders]). 404
 * "User not found" is no reviews; "Review already exists" of a new one is one left.
 *
 * The secret is the server's: a real app keeps it on its backend, the demo takes it from local.properties to show the
 * server path. It is never logged, and no error of this class carries the address, the request or the answer.
 */
internal class ServerReviewsSource(
    private val shopId: String,
    private val secret: String,
    private val orders: suspend () -> OrderedProducts,
    private val http: InboxHttp = UrlInboxHttp(),
    private val zone: () -> TimeZone = TimeZone::getDefault,
    private val timeoutMs: Long = INBOX_TIMEOUT_MS
) : ReviewsSource {

    override val realProducts get() = true

    override suspend fun reviews(customer: String): List<ShopReview> {
        val query = listOf("shop_id" to shopId, "shop_secret" to secret, "phone" to digitsOf(customer))
            .joinToString("&") { (name, value) -> "$name=${URLEncoder.encode(value, "UTF-8")}" }
        val answer = inboxAnswer(timeoutMs) { http.get("$HOST/reviews/client?$query") }
        if (answer.code == HttpURLConnection.HTTP_NOT_FOUND && messageOf(answer) == NO_CUSTOMER) return emptyList()
        if (answer.code !in 200..299) throw InboxError("HTTP ${answer.code}")
        return shopReviews(answer.body, zone())
    }

    override suspend fun products(customer: String): OrderedProducts = orders()

    override suspend fun create(customer: String, product: OrderedProduct, rating: Int, comment: String?) {
        val body = JSONObject()
            .put("shop_id", shopId)
            .put("shop_secret", secret)
            .put("phone", digitsOf(customer))
            .put("product", product.product)
            .put("order", product.order)
            .put("rating", rating)
        comment?.let { body.put("comment", it) }
        val answer = inboxAnswer(timeoutMs) { http.post("$HOST/reviews/create", body.toString()) }
        if (answer.code !in 200..299 && messageOf(answer) != ALREADY_LEFT) throw InboxError("HTTP ${answer.code}")
    }

    private fun digitsOf(customer: String) = customer.filter { it in '0'..'9' }

    private fun messageOf(answer: InboxAnswer): String? = try {
        JSONObject(answer.body).optJSONObject("payload")?.optString("message")?.trim()
    } catch (_: JSONException) {
        null
    }

    companion object {
        const val HOST = "https://api.rees46.ru"
        const val NO_CUSTOMER = "User not found"
        const val ALREADY_LEFT = "Review already exists"
    }
}

/** `payload.reviews` of an answer; anything else is an error. A review without an id or a product is left out. */
internal fun shopReviews(body: String, zone: TimeZone): List<ShopReview> {
    val reviews = try {
        JSONObject(body).optJSONObject("payload")?.optJSONArray("reviews")
    } catch (_: JSONException) {
        null
    } ?: throw InboxError("an answer without reviews")
    return (0 until reviews.length()).mapNotNull(reviews::optJSONObject).mapNotNull { shopReview(it, zone) }
}

private fun shopReview(json: JSONObject, zone: TimeZone): ShopReview? {
    // `optString` gives "null" for a JSON null on Android.
    fun text(name: String): String? = json.opt(name)?.takeIf { it != JSONObject.NULL }?.toString()?.trim()?.takeIf { it.isNotEmpty() }
    return ShopReview(
        id = text("id") ?: return null,
        order = text("order").orEmpty(),
        product = text("product") ?: return null,
        rating = json.optInt("rating").coerceIn(0, MAX_RATING),
        comment = text("comment"),
        state = text("state"),
        createdAt = text("created_at")?.let { orderTime(it, zone)?.millis }
    )
}

private const val MAX_RATING = 5

// --- The stub ---------------------------------------------------------------------------------------------------

/**
 * The demo's reviews without the shop's secret and any network: three products waiting and twelve reviews left, so there
 * is a second page. A review sent here is kept on the device by shop and customer, the last [LIMIT], under a hash of
 * them — never the phone itself; it is on moderation for good. A stored value that does not parse (or is not a string)
 * is no reviews sent. One that cannot be read is not that but unknown: what is sent meanwhile stays in memory, nothing is
 * written over it, and the first sending after it reads again puts both together.
 */
internal class DemoReviewsSource(
    private val storage: ShopStorage,
    private val shopId: String,
    private val clock: () -> Long = System::currentTimeMillis,
    private val delayMs: Long = DEMO_AUTH_DELAY_MS,
    private val log: (String) -> Unit = {}
) : ReviewsSource {

    private val left = demoReviews(clock())

    // Sent while the stored ones could not be read, by customer, newest first.
    private val unsaved = mutableMapOf<String, List<ShopReview>>()

    override val realProducts get() = false

    override suspend fun reviews(customer: String): List<ShopReview> {
        delay(delayMs)
        return (unsaved[customer].orEmpty() + stored(customer).orEmpty()).distinctBy { it.purchase } + left
    }

    override suspend fun products(customer: String): OrderedProducts = OrderedProducts(DEMO_ORDERED)

    override suspend fun create(customer: String, product: OrderedProduct, rating: Int, comment: String?) {
        delay(delayMs)
        val stored = stored(customer)
        val sent = (unsaved[customer].orEmpty() + stored.orEmpty()).distinctBy { it.purchase }
        if (sent.any { it.purchase == product.purchase }) return
        val review = sentReview(product, rating, comment, clock())
        if (stored == null) {
            unsaved[customer] = listOf(review) + unsaved[customer].orEmpty()
        } else {
            storage.write(keyOf(shopId, customer), toJson((listOf(review) + sent).take(LIMIT)))
            unsaved.remove(customer)
        }
    }

    /** `null` — what is on the device cannot be read now. */
    private fun stored(customer: String): List<ShopReview>? {
        val text = try {
            storage.read(keyOf(shopId, customer))
        } catch (error: ClassCastException) {
            log("reviews: the stored value is not a string, dropped")
            null
        } catch (error: Exception) {
            log("reviews: the stored ones cannot be read (${error.javaClass.simpleName}), nothing is written over them")
            return null
        } ?: return emptyList()
        return try {
            fromJson(text)
        } catch (error: Exception) {
            log("reviews: the stored value does not parse (${error.javaClass.simpleName}), dropped")
            emptyList()
        }
    }

    companion object {
        const val LIMIT = 100

        fun keyOf(shopId: String, customer: String): String =
            "demo_shop_reviews_" + MessageDigest.getInstance("SHA-256").digest("$shopId:$customer".toByteArray())
                .joinToString("") { "%02x".format(Locale.ROOT, it) }

        /** As the API's reviews, so they are read back by the same code; the time in milliseconds. */
        private fun toJson(reviews: List<ShopReview>): String = JSONArray(
            reviews.map { review ->
                JSONObject()
                    .put("id", review.id)
                    .put("order", review.order)
                    .put("product", review.product)
                    .put("rating", review.rating)
                    .put("comment", review.comment ?: JSONObject.NULL)
                    .put("state", review.state)
                    .put("created_at", review.createdAt)
            }
        ).toString()

        private fun fromJson(text: String): List<ShopReview> {
            val array = JSONArray(text)
            return (0 until array.length()).mapNotNull { shopReview(array.getJSONObject(it), TimeZone.getTimeZone("UTC")) }
        }
    }
}

private class DemoProduct(val id: String, val name: String, val picture: Int)

/** The demo's pictures and what is on them. */
private val DEMO_PRODUCTS = listOf(
    DemoProduct("headphones", "Wireless headphones with noise cancelling", 0),
    DemoProduct("sneakers", "Running sneakers, breathable mesh", 1),
    DemoProduct("jacket", "Light quilted jacket", 2),
    DemoProduct("backpack", "City backpack for a 15-inch laptop, water-repellent", 3),
    DemoProduct("watch", "Classic wrist watch with a leather strap", 4),
    DemoProduct("bottle", "Steel thermo bottle, 750 ml", 5)
)

private const val DEMO_WAITING_ORDER = "demo-review-900"
private fun demoOrder(index: Int) = "demo-review-${800 - index}"

/** What the stub's customer has bought: three products without a review, then those of [demoReviews]. */
internal val DEMO_ORDERED: List<OrderedProduct> =
    (listOf(3, 4, 5).map { DEMO_WAITING_ORDER to DEMO_PRODUCTS[it] } +
        List(DEMO_REVIEWS_LEFT) { demoOrder(it) to DEMO_PRODUCTS[it % DEMO_PRODUCTS.size] })
        .map { (order, product) -> OrderedProduct(order, product.id, product.name, DemoPhotos.all[product.picture]) }

/** How many reviews the stub's customer has left before: a page of [ShopReviews.PAGE] and two more. */
internal const val DEMO_REVIEWS_LEFT = 12

/** The stub's reviews, newest first: every rating, recommendation and state, some with photos, some the rating only. */
internal fun demoReviews(now: Long): List<ShopReview> {
    fun text(recommended: Boolean?, advantages: String = "", disadvantages: String = "", comment: String = "") =
        reviewText(PersonalizationReviewForm(1, recommended, advantages, disadvantages, comment))

    val texts = listOf(
        5 to text(true, "Light, loud, the battery lasts for a week.", "None so far.", "I bought them for the office and now wear them everywhere."),
        4 to text(true, "Soft sole, the feet do not get hot.", "They run half a size small.", "Good for the gym and short runs."),
        2 to text(false, disadvantages = "The zip broke in a month.", comment = "I expected more for this price."),
        5 to text(null, comment = "Holds a laptop, an umbrella and lunch. The best backpack I have had."),
        3 to null,
        5 to text(true, "Keeps tea hot until the evening."),
        1 to text(false, comment = "One ear went silent after two weeks, I had to return them."),
        4 to text(null, "Look great with jeans.", "The laces are too long."),
        5 to text(true),
        3 to text(null, comment = "Fine for the city, the straps could be softer."),
        4 to text(true, "The strap is real leather.", comment = "A present for my father, he likes it."),
        5 to null
    )
    val photos = mapOf(0 to DemoPhotos.all.take(3), 3 to DemoPhotos.all.subList(3, 5), 7 to DemoPhotos.all.subList(1, 2))
    return List(DEMO_REVIEWS_LEFT) { index ->
        val (rating, text) = texts[index]
        ShopReview(
            id = "demo-${DEMO_REVIEWS_LEFT - index}",
            order = demoOrder(index),
            product = DEMO_PRODUCTS[index % DEMO_PRODUCTS.size].id,
            rating = rating,
            comment = text,
            state = when (index) {
                0 -> ReviewState.MODERATION
                2, 6 -> ReviewState.REJECTED
                else -> ReviewState.PUBLISHED
            }.state,
            createdAt = now - DAY_MS - index * 5 * DAY_MS - index * 97 * 60_000L,
            photos = photos[index].orEmpty()
        )
    }
}

private const val DAY_MS = 86_400_000L

// --- The badge and the screens ------------------------------------------------------------------------------------

/** The products waiting for a review. */
internal class ReviewsBadge(
    session: ShopSession,
    reviews: ShopReviews,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    log: (String) -> Unit = {},
    show: (Int?) -> Unit
) : CustomerBadge(session, reviews::knownWaitingCount, reviews::waitingCount, "reviews: the waiting number", scope, log, show)

/** What the reviews screens need of the shop ([DemoShop]). */
internal interface ReviewsHost : CustomerHost {
    val reviews: ShopReviews

    /** Back to Home. */
    fun home()
}

/**
 * Reviews (Figma, page PersonalAccount: Reviews): the kit's reviews screen with the pages of the shop's "backend"
 * ([ShopReviews]). "Waiting for your reviews" opens the form, "Start shopping" of no reviews goes back to Home; with the
 * server's reviews a product opens its page (the stub's are not in the shop). It is the signed-in customer's, as
 * Messages, and reports its own code `reviews`.
 */
internal class ShopReviewsList(private val shop: ReviewsHost) : ShopScreen {

    private val session = shop.session
    private val openedFor = session.user?.customer

    internal val screen = PersonalizationReviewsScreen(shop.context).apply {
        shopId = shop.shopId
        loader = { page -> session.loadFor(openedFor) { customer -> shop.reviews.page(customer, page) } }
        onBack = { shop.close() }
        // None is left by now: the row goes with the new load instead.
        onWaitingClick = { if (openedFor?.let(shop.reviews::knownWaitingCount) == 0) reload() else shop.open(ShopRoute.NewReview) }
        onStartShopping = { shop.home() }
        if (shop.reviews.realProducts) {
            onProductClick = { review ->
                openedFor?.let { shop.reviews.productOf(it, review.id) }?.let { shop.open(ShopRoute.Product(it)) }
            }
        }
        onError = { error -> Log.w(TAG, "reviews: ${inboxErrorLog(error)}") }
    }

    /** An answer that came after its form had gone, or late orders; under the form the next showing takes them. */
    private val changeListener: () -> Unit = { if (screen.isShown) screen.reload() }

    override val view: View = FrameLayout(shop.context).apply {
        setBackgroundColor(context.pageBackground())
        addView(screen, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        // The Header above takes the status bar; the screen keeps clear of the navigation bar.
        onSystemBars { _, bottom -> setPadding(0, 0, 0, bottom) }
        closeWithCustomer(session, openedFor) { shop.remove(this@ShopReviewsList) }
        addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = shop.reviews.addListener(changeListener)
            override fun onViewDetachedFromWindow(v: View) = shop.reviews.removeListener(changeListener)
        })
    }

    private companion object {
        const val TAG = "ShopReviews"
    }
}

/**
 * New review (Figma, page PersonalAccount: Reviews / New review): the kit's form for the products waiting for a review —
 * those Reviews has just loaded, or loaded here (a restored screen); when they do not come, a toast and back. No photos:
 * the API takes none. With none left waiting it closes, also when the last one was sent from an earlier form. The
 * customer's as [ShopReviewsList]; it reports `new_review`.
 */
internal class ShopNewReview(private val shop: ReviewsHost) : ShopScreen {

    private val session = shop.session
    private val openedFor = session.user?.customer
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null
    private var given = false

    internal val screen = PersonalizationNewReviewScreen(shop.context).apply {
        shopId = shop.shopId
        submit = { item, form -> session.loadFor(openedFor) { customer -> shop.reviews.submit(customer, item.id, form) } }
        onBack = { shop.close() }
        onFinished = { shop.remove(this@ShopNewReview) }
    }

    /**
     * A review was sent, from here or from an earlier form: it waits no more. One not taken from an earlier form waits
     * again. A product already here stays whatever the orders say: something may be entered for it.
     */
    private val changeListener: () -> Unit = {
        // Not before the products have come: an empty list would say that everything is reviewed.
        if (given) openedFor?.let { customer ->
            val here = screen.items.filterNot { shop.reviews.isReviewed(customer, it.id) }
            val ids = here.mapTo(HashSet()) { it.id }
            screen.items = here + shop.reviews.knownWaiting(customer).orEmpty().filterNot { it.id in ids }
        }
        // After the form has taken its own answer.
        view.post { closeIfDone() }
    }

    override val view: View = FrameLayout(shop.context).apply {
        setBackgroundColor(context.pageBackground())
        addView(screen, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        // The Header above takes the status bar; the form keeps clear of the navigation bar and the keyboard.
        onSystemBars { _, bottom -> setPadding(0, 0, 0, bottom) }
        closeWithCustomer(session, openedFor) { shop.remove(this@ShopNewReview) }
        addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                shop.reviews.addListener(changeListener)
                load()
            }

            override fun onViewDetachedFromWindow(v: View) {
                shop.reviews.removeListener(changeListener)
                job?.cancel()
            }
        })
    }

    init {
        openedFor?.let(shop.reviews::knownWaiting)?.takeIf { it.isNotEmpty() }?.let(::give)
    }

    private fun give(items: List<PersonalizationReviewItem>) {
        given = true
        screen.items = items
    }

    private fun load() {
        // No customer: the screen is on its way out.
        if (given || openedFor == null) return
        job = scope.launch {
            val items = try {
                session.loadFor(openedFor, shop.reviews::waiting)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.w(TAG, "new review: ${inboxErrorLog(error)}")
                if (session.user?.customer == openedFor) PersonalizationToast.show(view, NOT_LOADED_TEXT)
                // After the dispatch it came from, as closeWithCustomer.
                view.post { shop.remove(this@ShopNewReview) }
                return@launch
            }
            give(items)
            view.post { closeIfDone() }
        }
    }

    private fun closeIfDone() {
        if (given && screen.items.isEmpty()) shop.remove(this)
    }

    private companion object {
        const val TAG = "ShopReviews"
        const val NOT_LOADED_TEXT = "Could not load the products."
    }
}
