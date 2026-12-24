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
    suspend fun products(customer: String): List<OrderedProduct>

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
 * What was sent in this session is on top of the list, on moderation, until the source's list has it, and does not wait.
 * The first page after a sending — one on its way at that moment too — is answered at once from what is known, the next
 * showings ask the source; when it fails, what is known stays.
 *
 * The name and the picture of a reviewed product are its order's; of one in no order — of [products] (the SDK's
 * `getProductInfo`), at most [MAX_PRODUCTS] at a time and for the shown page only. The page waits for them
 * [namesTimeoutMs] at most: a product not found by then goes by its id, and what comes later is kept for the next showing.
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
        var ordered: List<OrderedProduct>? = null

        // Loads by their start: a slower earlier one does not replace a later one.
        var started = 0
        var kept = 0

        /** The reviews sent in this session, newest first, by their purchases. */
        val sent = mutableListOf<ShopReview>()

        /** A review was sent since the last load: the next first page is what is known. */
        var fresh = false

        /** Completes with the next review sent, and gives way to another one. */
        var sending = CompletableDeferred<Unit>()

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
        if (into.reviews == null) {
            load(into)
        } else if (page == 1 && !into.fresh) {
            try {
                loadUntilSent(into)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                log("reviews: they did not come, the known ones are shown: ${inboxErrorLog(error)}")
            }
        }
        if (page == 1) into.fresh = false
        val reviews = into.all.orEmpty()
        val slice = reviews.drop((page - 1) * PAGE).take(PAGE)
        val names = namesOf(into, slice.map { it.product })
        return PersonalizationReviewsPage(
            reviews = slice.map { review -> review.toRecord(names.getValue(review.product)) },
            hasMore = reviews.size > page * PAGE,
            total = reviews.size,
            waitingCount = waitingOf(into)?.size ?: 0
        )
    }

    /** The products waiting for a review, loaded now. Throws when the reviews or the orders do not come. */
    suspend fun waiting(customer: String): List<PersonalizationReviewItem> {
        val into = of(customer)
        load(into, ordersNeeded = true)
        val waiting = waitingOf(into).orEmpty()
        val names = namesOf(into, waiting.map { it.product })
        return waiting.map { it.toItem(names.getValue(it.product)) }
    }

    /** How many products wait, loaded now. */
    suspend fun waitingCount(customer: String): Int {
        val into = of(customer)
        load(into, ordersNeeded = true)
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

    /** Sends the review of the waiting product [itemId]. Throws when it was not taken. */
    suspend fun submit(customer: String, itemId: String, form: PersonalizationReviewForm): PersonalizationReviewSubmitResult {
        val into = of(customer)
        val product = into.ordered?.firstOrNull { it.purchase == itemId } ?: throw InboxError("the purchase is not known")
        val text = reviewText(form)
        source.create(customer, product, form.rating, text)
        into.sent.removeAll { it.purchase == itemId }
        into.sent.add(0, sentReview(product, form.rating, text, clock()))
        into.fresh = into.reviews != null
        into.sending.also { into.sending = CompletableDeferred() }.complete(Unit)
        listeners.toList().forEach { it() }
        return PersonalizationReviewSubmitResult.Ok
    }

    /** [itemId] waits by what is known; nothing known — `true`. */
    fun isWaiting(customer: String, itemId: String): Boolean = waitingOf(of(customer))?.any { it.purchase == itemId } ?: true

    /** Called after every review that was sent: the screen it was sent from may have gone by then. */
    fun addListener(listener: () -> Unit) {
        listeners += listener
    }

    fun removeListener(listener: () -> Unit) {
        listeners -= listener
    }

    /**
     * The reviews and the orders together. The orders not coming is no failure of the reviews: the last known ones stay —
     * unless they are what was asked for ([ordersNeeded]).
     */
    private suspend fun load(into: Loaded, ordersNeeded: Boolean = false) {
        val load = ++into.started
        val (reviews, ordered) = coroutineScope {
            val reviews = async { source.reviews(into.customer) }
            val ordered = async {
                try {
                    source.products(into.customer)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    if (ordersNeeded) throw error
                    log("reviews: the orders did not come: ${inboxErrorLog(error)}")
                    null
                }
            }
            reviews.await() to ordered.await()
        }
        if (load <= into.kept) return
        into.kept = load
        into.reviews = reviews.distinctBy { it.id }
        ordered?.let { into.ordered = it }
    }

    /** [load] of a list that is known: a review sent meanwhile ends the wait, the known one is right again. */
    private suspend fun loadUntilSent(into: Loaded) = coroutineScope {
        val load = async { load(into) }
        select<Unit> {
            load.onAwait {}
            into.sending.onAwait { load.cancel() }
        }
    }

    private fun waitingOf(into: Loaded): List<OrderedProduct>? {
        val ordered = into.ordered ?: return null
        val reviewed = (into.all ?: return null).mapTo(HashSet()) { it.purchase }
        return ordered.filter { !it.cancelled && it.purchase !in reviewed }.distinctBy { it.purchase }
    }

    private class Named(val name: String, val imageUrl: String?)

    private fun named(product: OrderedProduct): Named? = product.name.takeIf { it.isNotBlank() }?.let { Named(it, product.imageUrl) }

    /** What the products are called, by id: every one of [ids] has an answer in [namesTimeoutMs]. */
    private suspend fun namesOf(into: Loaded, ids: List<String>): Map<String, Named> {
        val ordered = into.ordered.orEmpty().groupBy { it.product }
        val names = ids.distinct().associateWith { id -> ordered[id]?.firstNotNullOfOrNull(::named) }
        val asked = names.filterValues { it == null }.keys.filter { it !in found }.map(::lookup)
        if (asked.isNotEmpty()) withTimeoutOrNull(namesTimeoutMs) { asked.awaitAll() }
        return names.mapValues { (id, name) ->
            name ?: found[id]?.let { Named(it.name, it.imageUrl) } ?: Named(id, ordered[id]?.firstNotNullOfOrNull { it.imageUrl })
        }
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
    private val orders: suspend () -> List<OrderedProduct>,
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

    override suspend fun products(customer: String): List<OrderedProduct> = orders()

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

    override suspend fun products(customer: String): List<OrderedProduct> = DEMO_ORDERED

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

    /** A review whose answer came after its form had gone; under the form the next showing loads it. */
    private val sentListener: () -> Unit = { if (screen.isShown) screen.reload() }

    override val view: View = FrameLayout(shop.context).apply {
        setBackgroundColor(context.pageBackground())
        addView(screen, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        // The Header above takes the status bar; the screen keeps clear of the navigation bar.
        onSystemBars { _, bottom -> setPadding(0, 0, 0, bottom) }
        closeWithCustomer(session, openedFor) { shop.remove(this@ShopReviewsList) }
        addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = shop.reviews.addListener(sentListener)
            override fun onViewDetachedFromWindow(v: View) = shop.reviews.removeListener(sentListener)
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

    /** A review was sent, from here or from an earlier form: it waits no more. */
    private val sentListener: () -> Unit = {
        // Not before the products have come: an empty list would say that everything is reviewed.
        if (given) openedFor?.let { customer -> screen.items = screen.items.filter { shop.reviews.isWaiting(customer, it.id) } }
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
                shop.reviews.addListener(sentListener)
                load()
            }

            override fun onViewDetachedFromWindow(v: View) {
                shop.reviews.removeListener(sentListener)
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
