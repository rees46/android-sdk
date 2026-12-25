package com.personalization.demo.shop

import com.personalization.ui.components.PersonalizationReviewSection
import com.personalization.ui.components.PersonalizationStatus.Status
import com.personalization.ui.widgets.PersonalizationReviewForm
import com.personalization.ui.widgets.PersonalizationReviewSubmitResult
import com.personalization.ui.widgets.PersonalizationReviewsPage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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
 * The shop's reviews on fakes, no server: the requests of the source with the secret and its answers (404, "already
 * exists", errors, broken JSON), the one text put together and taken apart, the products waiting by order and product,
 * the pages with names, the states, the stub and what it keeps on the device, the badge, and nothing secret in the logs.
 */
class ShopReviewsTest {

    private val utc = TimeZone.getTimeZone("UTC")

    /** 2026-12-20 12:00 UTC. */
    private val now = 1_797_768_000_000L
    private val phone = "79123456789"
    private val secret = "the+secret&"
    private val storage = MemoryStorage()
    private val logs = mutableListOf<String>()

    /** What the source asked, and its answers. */
    private class FakeHttp(var list: InboxAnswer = InboxAnswer(500, "")) : InboxHttp {
        val gets = mutableListOf<String>()
        val posts = mutableListOf<Pair<String, String>>()
        var onGet: suspend () -> InboxAnswer = { list }
        var onPost: suspend () -> InboxAnswer = { InboxAnswer(200, "{}") }
        override suspend fun get(url: String): InboxAnswer {
            gets += url
            return onGet()
        }

        override suspend fun post(url: String, json: String): InboxAnswer {
            posts += url to json
            return onPost()
        }
    }

    private var orders: suspend () -> List<OrderedProduct> = { emptyList() }

    /** [orders] have the server's too. */
    private var allOrders = true

    private fun source(http: InboxHttp, timeoutMs: Long = 10_000) =
        ServerReviewsSource("shop-1", secret, { OrderedProducts(orders(), allOrders) }, http, zone = { utc }, timeoutMs = timeoutMs)

    private fun shop(source: ReviewsSource, products: suspend (String) -> CartProduct? = { null }, namesTimeoutMs: Long = 5_000) =
        ShopReviews(
            source, products, zone = { utc }, clock = { now }, namesTimeoutMs = namesTimeoutMs,
            scope = CoroutineScope(Dispatchers.Unconfined), log = { logs += it }
        )

    private fun left(id: Int, product: String, order: String = "o1", rating: Int = 5, comment: Any? = "Good", state: String = "published") =
        JSONObject().put("id", id).put("product", product).put("order", order).put("rating", rating)
            .put("comment", comment ?: JSONObject.NULL).put("state", state).put("created_at", "2026-10-07T02:35:06.374Z")

    private fun answer(vararg reviews: JSONObject) =
        InboxAnswer(200, JSONObject().put("status", "success").put("payload", JSONObject().put("reviews", JSONArray(reviews.toList()))).toString())

    private fun refusal(code: Int, message: String) =
        InboxAnswer(code, JSONObject().put("status", "error").put("payload", JSONObject().put("message", message)).toString())

    private fun bought(order: String, product: String, name: String = "Name $product", cancelled: Boolean = false) =
        OrderedProduct(order, product, name, "https://example.test/$product.jpg", cancelled)

    private fun form(rating: Int = 5, comment: String = "") = PersonalizationReviewForm(rating, comment = comment)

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

    // --- The requests -------------------------------------------------------------------------------

    @Test
    fun `the list is one request by the phone's digits with the secret`() = runBlocking {
        val http = FakeHttp(answer(left(128, "a", rating = 4, state = "moderation"), left(127, "b", comment = null)))
        val reviews = source(http).reviews("+7 912 345-67-89")
        val url = http.gets.single()
        assertTrue(url.startsWith("https://api.rees46.ru/reviews/client?"))
        assertEquals(
            mapOf("shop_id" to "shop-1", "shop_secret" to secret, "phone" to phone),
            URI(url).rawQuery.split("&").associate { it.substringBefore("=") to URLDecoder.decode(it.substringAfter("="), "UTF-8") }
        )
        assertEquals(
            listOf(
                ShopReview("128", "o1", "a", 4, "Good", "moderation", 1_791_340_506_000),
                ShopReview("127", "o1", "b", 5, null, "published", 1_791_340_506_000)
            ),
            reviews
        )
    }

    @Test
    fun `a new review is a JSON of its fields, without a text there is no comment`() = runBlocking {
        val http = FakeHttp()
        source(http).create("+7 912 345-67-89", bought("o1", "a"), 4, "Good")
        source(http).create(phone, bought("o1", "a"), 3, null)
        assertEquals(setOf("https://api.rees46.ru/reviews/create"), http.posts.map { it.first }.toSet())
        val (full, bare) = http.posts.map { JSONObject(it.second) }
        assertEquals(setOf("shop_id", "shop_secret", "phone", "product", "order", "rating", "comment"), full.keys().asSequence().toSet())
        assertEquals(
            listOf("shop-1", secret, phone, "a", "o1", 4, "Good"),
            listOf("shop_id", "shop_secret", "phone", "product", "order", "rating", "comment").map(full::get)
        )
        assertFalse(bare.has("comment"))
    }

    @Test
    fun `404 of no customer is no reviews, any other refusal and broken JSON are errors of their kind`() = runBlocking {
        assertTrue(source(FakeHttp(refusal(404, "User not found"))).reviews(phone).isEmpty())
        assertEquals("HTTP 404", errorOf { source(FakeHttp(refusal(404, "Order not found"))).reviews(phone) })
        assertEquals("HTTP 404", errorOf { source(FakeHttp(InboxAnswer(404, "<html>"))).reviews(phone) })
        assertEquals("HTTP 403", errorOf { source(FakeHttp(refusal(403, "Invalid $secret"))).reviews(phone) })
        listOf("", "<html>", "{}", """{"payload":{}}""", """{"payload":[]}""").forEach { body ->
            assertEquals(body, "an answer without reviews", errorOf { source(FakeHttp(InboxAnswer(200, body))).reviews(phone) })
        }
        assertTrue("a review without a product is left out", source(FakeHttp(answer(JSONObject().put("id", 1)))).reviews(phone).isEmpty())
    }

    @Test
    fun `a review that already exists is left, any other refusal of it is an error`() = runBlocking {
        val http = FakeHttp()
        http.onPost = { refusal(400, "Review already exists") }
        source(http).create(phone, bought("o1", "a"), 5, null)
        http.onPost = { refusal(400, "Rating is wrong for $phone") }
        assertEquals("HTTP 400", errorOf { source(http).create(phone, bought("o1", "a"), 5, null) })
        http.onPost = { refusal(404, "Order not found") }
        assertEquals("HTTP 404", errorOf { source(http).create(phone, bought("o1", "a"), 5, null) })
    }

    @Test
    fun `a failure of the network and no answer in time carry neither the address, nor the secret, nor the phone`() = runBlocking {
        val broken = object : InboxHttp {
            override suspend fun get(url: String): InboxAnswer = throw IOException("cannot connect to $url")
            override suspend fun post(url: String, json: String): InboxAnswer = throw IOException("cannot send $json")
        }
        assertEquals("IOException", errorOf { source(broken).reviews(phone) })
        assertEquals("IOException", errorOf { source(broken).create(phone, bought("o1", "a"), 5, null) })
        val silent = object : InboxHttp {
            override suspend fun get(url: String): InboxAnswer = awaitCancellation()
            override suspend fun post(url: String, json: String): InboxAnswer = awaitCancellation()
        }
        assertEquals("no answer in 30 ms", errorOf { source(silent, timeoutMs = 30).reviews(phone) })
        assertEquals("no answer in 30 ms", errorOf { source(silent, timeoutMs = 30).create(phone, bought("o1", "a"), 5, null) })
    }

    // --- The text -----------------------------------------------------------------------------------

    @Test
    fun `the text — labelled parts with a blank line between, empty ones left out, the comment alone as it is`() {
        assertEquals(
            "Recommendation: Yes\n\nAdvantages: Light\n\nDisadvantages: Dear\n\nComment: Good",
            reviewText(PersonalizationReviewForm(5, true, "Light", "Dear", "Good"))
        )
        assertEquals("Recommendation: No", reviewText(PersonalizationReviewForm(1, false)))
        assertEquals("Advantages: Light\n\nComment: Good", reviewText(PersonalizationReviewForm(5, null, "Light", "", "Good")))
        assertEquals("Good", reviewText(PersonalizationReviewForm(5, comment = "Good")))
        assertEquals("Comment: Advantages: light", reviewText(PersonalizationReviewForm(5, comment = "Advantages: light")))
        assertEquals("a label inside is no start", "My Advantages: light", reviewText(PersonalizationReviewForm(5, comment = "My Advantages: light")))
        assertNull(reviewText(PersonalizationReviewForm(5)))
    }

    @Test
    fun `what was put together is taken apart into the same`() {
        listOf(
            PersonalizationReviewForm(5, true, "Light", "Dear", "Good"),
            PersonalizationReviewForm(5, false),
            PersonalizationReviewForm(5, null, "Light\n\nand loud", "", "Good\nindeed"),
            PersonalizationReviewForm(5, true, "", "Dear: very", ""),
            PersonalizationReviewForm(5, comment = "Two\n\nparagraphs"),
            PersonalizationReviewForm(5, comment = "Recommendation: Yes"),
            PersonalizationReviewForm(5, comment = "Advantages: light"),
            PersonalizationReviewForm(5, comment = "Disadvantages: none"),
            PersonalizationReviewForm(5, comment = "Comment: none"),
            PersonalizationReviewForm(5, comment = "Comment:"),
            PersonalizationReviewForm(5)
        ).forEach { form ->
            val sections = listOf("Advantages" to form.advantages, "Disadvantages" to form.disadvantages, "Comment" to form.comment)
                .filter { it.second.isNotEmpty() }
            assertEquals(ReviewParts(form.recommended, sections), reviewParts(reviewText(form)))
        }
        assertEquals(ReviewParts(true, listOf("Comment" to "Good")), reviewParts("Recommendation: Yes\r\n\r\nComment: Good"))
    }

    @Test
    fun `any other text is one comment`() {
        listOf(
            "Отличная кофемолка",
            "Comment:Good",
            "Recommendation: Maybe\n\nComment: Good",
            "Good. Advantages: light",
            "Advantages: \n\nComment: Good",
            "advantages: light"
        ).forEach { text -> assertEquals(ReviewParts(null, listOf("Comment" to text)), reviewParts(text)) }
        assertEquals(ReviewParts(null, listOf("Comment" to "Good")), reviewParts("Comment: Good"))
        assertEquals(ReviewParts(), reviewParts(null))
        assertEquals(ReviewParts(), reviewParts("  "))
        assertEquals(
            "a label out of its order is a part of the text",
            ReviewParts(null, listOf("Disadvantages" to "dear\n\nAdvantages: none")),
            reviewParts("Disadvantages: dear\n\nAdvantages: none")
        )
    }

    // --- The pages ----------------------------------------------------------------------------------

    @Test
    fun `a review of the list — the day, the time, the parts of its text and its state`() = runBlocking {
        orders = { listOf(bought("o1", "a")) }
        val http = FakeHttp(
            answer(
                left(4, "a", rating = 4, comment = "Recommendation: No\n\nAdvantages: Light", state = "moderation"),
                left(3, "a", "o2", state = "published"),
                left(2, "a", "o3", comment = null, state = "rejected"),
                left(1, "a", "o4", state = "archived")
            )
        )
        val page = shop(source(http)).page(phone, 1)
        val first = page.reviews.first()
        assertEquals(listOf("4", "Name a", "https://example.test/a.jpg", "7 October 2026", "02:35"), listOf(first.id, first.name, first.imageUrl, first.date, first.time))
        assertEquals(4f, first.rating, 0f)
        assertEquals("I do not recommend this product", first.recommendation)
        assertEquals(listOf(PersonalizationReviewSection("Advantages", "Light")), first.sections)
        assertEquals(
            listOf("On moderation" to Status.WARNING, "Published" to Status.SUCCESS, "Rejected" to Status.DANGER, null to Status.INFO),
            page.reviews.map { it.statusText to it.status }
        )
        assertEquals(listOf(PersonalizationReviewSection("Comment", "Good")), page.reviews[1].sections)
        assertTrue("the rating only", page.reviews[2].sections.isEmpty() && page.reviews[2].recommendation == null)
        assertTrue(page.reviews.all { it.photos.isEmpty() })
    }

    @Test
    fun `the pages are cut by 10 from one answer`() = runBlocking {
        orders = { listOf(bought("o1", "a")) }
        val http = FakeHttp(answer(*Array(23) { left(100 - it, "a", "order $it") }))
        val shop = shop(source(http))
        val pages = (1..3).map { shop.page(phone, it) }
        assertEquals(listOf(10, 10, 3), pages.map { it.reviews.size })
        assertEquals((0 until 23).map { "${100 - it}" }, pages.flatMap { it.reviews }.map { it.id })
        assertEquals(listOf(true, true, false), pages.map { it.hasMore })
        assertEquals(setOf(23), pages.map { it.total }.toSet())
        assertEquals("one request for the three", 1, http.gets.size)
        shop.page(phone, 1)
        assertEquals("the first page asks again", 2, http.gets.size)
    }

    @Test
    fun `a product in no order is asked for, four at a time and once, one not found is its id`() = runBlocking {
        orders = { listOf(bought("o1", "p0"), bought("o1", "p1", name = "")) }
        val http = FakeHttp(answer(*Array(9) { left(it, "p$it", "x$it") }))
        val gate = CompletableDeferred<Unit>()
        val asked = mutableListOf<String>()
        var running = 0
        var most = 0
        val shop = shop(source(http), products = { id ->
            asked += id
            most = maxOf(most, ++running)
            gate.await()
            running--
            if (id == "p8") null else product(id, 1.0)
        })
        val names = mutableListOf<String>()
        val job = CoroutineScope(Dispatchers.Unconfined).launch { names += shop.page(phone, 1).reviews.map { it.name.toString() } }
        assertEquals(4, most)
        gate.complete(Unit)
        job.join()
        assertEquals(4, most)
        assertEquals(listOf("Name p0") + (1..7).map { "Product p$it" } + "p8", names)
        asked.clear()
        shop.page(phone, 1)
        assertEquals("the found ones are kept", listOf("p8"), asked)
    }

    @Test
    fun `the page does not wait long for the names, what comes later is kept for the next showing`() = runBlocking {
        assertEquals(5_000L, ShopReviews.NAMES_TIMEOUT_MS)
        val slow = CompletableDeferred<CartProduct?>()
        val asked = mutableListOf<String>()
        val shop = shop(source(FakeHttp(answer(left(3, "quick"), left(2, "slow"), left(1, "never")))), products = { id ->
            asked += id
            when (id) {
                "quick" -> product(id, 1.0)
                "slow" -> slow.await()
                else -> awaitCancellation()
            }
        }, namesTimeoutMs = 50)
        assertEquals(listOf("Product quick", "slow", "never"), shop.page(phone, 1).reviews.map { it.name })
        slow.complete(product("slow", 1.0))
        assertEquals(listOf("Product quick", "Product slow", "never"), shop.page(phone, 1).reviews.map { it.name })
        assertEquals("one request of a product, the one on its way too", listOf("quick", "slow", "never"), asked)
    }

    @Test
    fun `a failed search of a name is no failure of the page`() = runBlocking {
        val http = FakeHttp(answer(left(2, "a"), left(1, "b")))
        val shop = shop(source(http), products = { id ->
            if (id == "a") throw IOException("no $phone") else withTimeout(1) { awaitCancellation() }
        })
        assertEquals(listOf("a", "b"), shop.page(phone, 1).reviews.map { it.name })
        assertEquals("reviews: a product did not come: IOException", logs.single())
    }

    // --- The waiting --------------------------------------------------------------------------------

    @Test
    fun `waiting are the bought products without a review of the same order, none of a cancelled one`() = runBlocking {
        orders = { listOf(bought("o3", "a"), bought("o2", "a"), bought("o2", "b"), bought("o1", "c", cancelled = true)) }
        val shop = shop(source(FakeHttp(answer(left(1, "a", "o2", state = "rejected"), left(2, "b", "o9")))))
        assertNull("nothing loaded", shop.knownWaitingCount(phone))
        val waiting = shop.waiting(phone)
        assertEquals(listOf(purchaseId("o3", "a"), purchaseId("o2", "b")), waiting.map { it.id })
        assertEquals(listOf("Name a", "Name b"), waiting.map { it.name })
        assertEquals(2, shop.page(phone, 1).waitingCount)
        assertEquals(2, shop.knownWaitingCount(phone))
        assertEquals(waiting, shop.knownWaiting(phone))
        assertNull("not of another customer", shop.knownWaiting("70000000000"))
    }

    @Test
    fun `the orders do not come — the reviews are shown with the last known number, the waiting alone is an error`() = runBlocking {
        orders = { listOf(bought("o1", "a")) }
        val shop = shop(source(FakeHttp(answer(left(1, "b", "o2")))))
        assertEquals(1, shop.page(phone, 1).waitingCount)
        orders = { throw IOException("orders of $phone") }
        val page = shop.page(phone, 1)
        assertEquals(listOf("1") to 1, page.reviews.map { it.id } to page.waitingCount)
        assertEquals("reviews: the orders did not come: IOException", logs.single())
        try {
            shop.waiting(phone)
            fail("no error")
        } catch (_: IOException) {
        }
        val empty = shop(source(FakeHttp(answer())))
        assertEquals(0, empty.page(phone, 1).waitingCount)
        assertNull(empty.knownWaitingCount(phone))
    }

    @Test
    fun `a sent product does not wait though the server's list has no such review yet`() = runBlocking {
        orders = { listOf(bought("o1", "a"), bought("o1", "b")) }
        val http = FakeHttp(answer())
        val shop = shop(source(http))
        shop.waiting(phone)
        var told = 0
        shop.addListener { told++ }
        val form = PersonalizationReviewForm(4, true, comment = "Good")
        assertEquals(PersonalizationReviewSubmitResult.Ok, shop.submit(phone, purchaseId("o1", "a"), form))
        val body = JSONObject(http.posts.single().second)
        assertEquals(listOf("a", "o1", 4, "Recommendation: Yes\n\nComment: Good"), listOf("product", "order", "rating", "comment").map(body::get))
        assertEquals(1, told)
        assertEquals("at once", 1, shop.knownWaitingCount(phone))
        assertEquals("and after a load", listOf(purchaseId("o1", "b")), shop.waiting(phone).map { it.id })
        // Another customer in between changes nothing of it.
        shop.waiting("70000000000")
        assertEquals(1, shop.waitingCount(phone))
        http.onPost = { InboxAnswer(500, "") }
        assertEquals("HTTP 500", errorOf { shop.submit(phone, purchaseId("o1", "b"), form) })
        assertEquals("not sent, still waiting", 1, shop.knownWaitingCount(phone))
        assertEquals("a failure is told of too", 2, told)
        assertEquals("the purchase is not known", errorOf { shop.submit(phone, "x", form) })
        assertEquals(2, told)
    }

    @Test
    fun `after a sending the first page comes at once from what is known, the next showing asks the server`() = runBlocking {
        orders = { listOf(bought("o1", "a"), bought("o1", "b"), bought("o1", "c")) }
        val http = FakeHttp(answer(left(1, "z", "o0")))
        val shop = shop(source(http))
        shop.page(phone, 1)
        shop.submit(phone, purchaseId("o1", "a"), form(4, "Good"))
        shop.submit(phone, purchaseId("o1", "b"), form())
        val asked = http.gets.size
        http.onGet = { awaitCancellation() }
        val page = shop.page(phone, 1)
        assertEquals("no request", asked, http.gets.size)
        assertEquals(listOf("Name b", "Name a", "z"), page.reviews.map { it.name })
        assertEquals(listOf("On moderation", "On moderation", "Published"), page.reviews.map { it.statusText })
        assertEquals("20 December 2026", page.reviews[1].date)
        assertEquals(1 to 3, page.waitingCount to page.total)
        // The server has got one of the two by now, under its own id.
        http.onGet = { answer(left(2, "a", rating = 4), left(1, "z", "o0")) }
        val next = shop.page(phone, 1)
        assertEquals(asked + 1, http.gets.size)
        assertEquals(listOf("sent-${purchaseId("o1", "b")}", "2", "1"), next.reviews.map { it.id })
        assertEquals(1 to 3, next.waitingCount to next.total)
    }

    @Test
    fun `nothing known — the usual request and its error, a failure with a known list shows that`() = runBlocking {
        orders = { listOf(bought("o1", "a")) }
        val http = FakeHttp(InboxAnswer(500, ""))
        val shop = shop(source(http))
        assertEquals("HTTP 500", runCatching { shop.page(phone, 1) }.exceptionOrNull()?.message)
        http.list = answer(left(1, "a", "o0"))
        assertEquals(1, shop.page(phone, 1).reviews.size)
        shop.submit(phone, purchaseId("o1", "a"), form())
        http.list = InboxAnswer(500, "")
        repeat(2) {
            val page = shop.page(phone, 1)
            assertEquals(listOf("sent-${purchaseId("o1", "a")}", "1"), page.reviews.map { it.id })
            assertEquals(0, page.waitingCount)
        }
        assertEquals("reviews: they did not come, the known ones are shown: HTTP 500", logs.single())
    }

    @Test
    fun `a review sent while the list is on its way ends the wait for it`() = runBlocking {
        orders = { listOf(bought("o1", "a")) }
        val http = FakeHttp(answer(left(1, "z", "o0")))
        val shop = shop(source(http))
        shop.waiting(phone)
        http.onGet = { awaitCancellation() }
        val pages = mutableListOf<PersonalizationReviewsPage>()
        val job = CoroutineScope(Dispatchers.Unconfined).launch { pages += shop.page(phone, 1) }
        assertTrue(pages.isEmpty())
        shop.submit(phone, purchaseId("o1", "a"), form())
        withTimeout(1_000) { job.join() }
        assertEquals(listOf("sent-${purchaseId("o1", "a")}", "1"), pages.single().reviews.map { it.id })
        assertEquals(0, pages.single().waitingCount)
    }

    @Test
    fun `a review sent while the names are looked for is on the page at once`() = runBlocking {
        orders = { listOf(bought("o1", "a")) }
        val shop = shop(source(FakeHttp(answer(left(1, "slow", "o0")))), products = { awaitCancellation() }, namesTimeoutMs = 60_000)
        shop.waitingCount(phone)
        val pages = mutableListOf<PersonalizationReviewsPage>()
        val job = CoroutineScope(Dispatchers.Unconfined).launch { pages += shop.page(phone, 1) }
        assertTrue(pages.isEmpty())
        shop.submit(phone, purchaseId("o1", "a"), form())
        withTimeout(1_000) { job.join() }
        assertEquals(listOf("Name a", "slow"), pages.single().reviews.map { it.name })
        assertEquals(0 to 2, pages.single().waitingCount to pages.single().total)
        // And the next page after a sending does not wait for the names either.
        shop.waiting(phone)
        orders = { listOf(bought("o1", "a"), bought("o1", "b")) }
        shop.waitingCount(phone)
        shop.submit(phone, purchaseId("o1", "b"), form())
        assertEquals(3, withTimeout(1_000) { shop.page(phone, 1) }.total)
    }

    @Test
    fun `the device's orders alone never replace the known ones, what is shown can be sent`() = runBlocking {
        val device = bought("demo", "d")
        val all = listOf(device, bought("o1", "a"), bought("o1", "b"))
        orders = { all }
        val http = FakeHttp(answer())
        val shop = shop(source(http))
        assertEquals(3, shop.page(phone, 1).waitingCount)
        orders = { listOf(device) }
        allOrders = false
        assertEquals(3, shop.waitingCount(phone))
        assertEquals(3, shop.page(phone, 1).waitingCount)
        assertEquals(all.map { it.purchase }, shop.knownWaiting(phone)?.map { it.id })
        assertEquals(PersonalizationReviewSubmitResult.Ok, shop.submit(phone, purchaseId("o1", "a"), form()))
        assertEquals(listOf(device.purchase, purchaseId("o1", "b")), shop.waiting(phone).map { it.id })
        // Gone from the server's orders for good: not waiting, and still taken from a form that shows it.
        allOrders = true
        assertEquals(1, shop.waitingCount(phone))
        assertEquals(PersonalizationReviewSubmitResult.Ok, shop.submit(phone, purchaseId("o1", "b"), form()))
    }

    @Test
    fun `with no orders known the device's are taken until the server's come`() = runBlocking {
        allOrders = false
        orders = { listOf(bought("demo", "d")) }
        val shop = shop(source(FakeHttp(answer())))
        assertEquals(1, shop.page(phone, 1).waitingCount)
        orders = { listOf(bought("demo", "d"), bought("demo-2", "d")) }
        assertEquals(2, shop.page(phone, 1).waitingCount)
        allOrders = true
        orders = { listOf(bought("o1", "a")) }
        assertEquals(listOf(purchaseId("o1", "a")), shop.waiting(phone).map { it.id })
    }

    @Test
    fun `hanging orders do not hold the reviews, late ones are kept and told of once`() = runBlocking {
        var gate = CompletableDeferred<List<OrderedProduct>>()
        orders = { gate.await() }
        val http = FakeHttp(answer(left(1, "a", "o1"), left(2, "x", "o0")))
        val shop = shop(source(http), products = { awaitCancellation() }, namesTimeoutMs = 1_000)
        var told = 0
        shop.addListener { told++ }
        val start = System.nanoTime()
        val page = withTimeout(5_000) { shop.page(phone, 1) }
        val took = (System.nanoTime() - start) / 1_000_000
        assertTrue("both together, took $took ms", took in 900..1_800)
        assertEquals(listOf("a", "x") to 0, page.reviews.map { it.name } to page.waitingCount)
        assertEquals(0, told)

        gate.complete(listOf(bought("o1", "a"), bought("o1", "b")))
        assertEquals(1, told)
        val asked = http.gets.size
        val late = withTimeout(200) { shop.page(phone, 1) }
        assertEquals("from what is known", asked, http.gets.size)
        assertEquals(listOf("Name a", "x") to 1, late.reviews.map { it.name } to late.waitingCount)

        // The last known number stays while they hang again; the same orders, late, are no news.
        gate = CompletableDeferred()
        assertEquals(1, withTimeout(5_000) { shop.page(phone, 1) }.waitingCount)
        gate.complete(listOf(bought("o1", "a"), bought("o1", "b")))
        assertEquals(1, told)
    }

    @Test
    fun `a review on its way is not sent twice and does not wait, a failure brings it back`() = runBlocking {
        orders = { listOf(bought("o1", "a"), bought("o1", "b")) }
        val http = FakeHttp(answer())
        val gate = CompletableDeferred<InboxAnswer>()
        http.onPost = { gate.await() }
        val shop = shop(source(http))
        shop.waiting(phone)
        val results = mutableListOf<Any>()
        fun send(text: String) = CoroutineScope(Dispatchers.Unconfined).launch {
            results += try {
                shop.submit(phone, purchaseId("o1", "a"), form(comment = text))
            } catch (error: InboxError) {
                inboxErrorLog(error)
            }
        }
        val both = listOf(send("first"), send("second"))
        assertEquals(1, http.posts.size)
        assertEquals(listOf(purchaseId("o1", "b")), shop.knownWaiting(phone)?.map { it.id })
        assertEquals("no request of the list either", 1 to 1, shop.page(phone, 1).waitingCount to http.gets.size)
        assertEquals(1, shop.waitingCount(phone))
        assertFalse("not reviewed yet", shop.isReviewed(phone, purchaseId("o1", "a")))
        gate.complete(InboxAnswer(500, ""))
        both.forEach { it.join() }
        assertEquals(listOf<Any>("HTTP 500", "HTTP 500"), results.toList())
        assertEquals(2, shop.knownWaitingCount(phone))

        results.clear()
        val taken = CompletableDeferred<InboxAnswer>()
        http.onPost = { taken.await() }
        val again = listOf(send("first"), send("second"))
        taken.complete(InboxAnswer(200, "{}"))
        again.forEach { it.join() }
        assertEquals(2, http.posts.size)
        assertEquals(listOf<Any>(PersonalizationReviewSubmitResult.Ok, PersonalizationReviewSubmitResult.Ok), results.toList())
        val listed = shop.page(phone, 1).reviews
        assertEquals("the text that was sent", listOf(PersonalizationReviewSection("Comment", "first")), listed.single().sections)
    }

    @Test
    fun `a slower earlier load does not replace a later one`() = runBlocking {
        val http = FakeHttp()
        val shop = shop(source(http))
        orders = { listOf(bought("o1", "a"), bought("o1", "b")) }
        val gate = CompletableDeferred<InboxAnswer>()
        http.onGet = { gate.await() }
        val slow = CoroutineScope(Dispatchers.Unconfined).launch { shop.waitingCount(phone) }
        http.onGet = { answer(left(1, "a")) }
        assertEquals(1, shop.waitingCount(phone))
        gate.complete(answer())
        slow.join()
        assertEquals(1, shop.knownWaitingCount(phone))
    }

    @Test
    fun `nothing secret in the logs`() = runBlocking {
        orders = { throw IOException("orders of $phone with $secret") }
        val session = ShopSession(storage)
        session.signIn(phone)
        val shop = shop(source(FakeHttp(refusal(500, "$phone $secret"))))
        ReviewsBadge(session, shop, CoroutineScope(Dispatchers.Unconfined), log = { logs += it }) {}.refresh()
        val listed = shop(source(FakeHttp(answer())))
        listed.page(phone, 1)
        assertEquals(logs.toString(), 3, logs.size)
        assertTrue(logs.toString(), logs.none { phone in it || secret in it || "shop-1" in it })
    }

    // --- The stub -----------------------------------------------------------------------------------

    private fun stub(shopId: String = "shop-1") = DemoReviewsSource(storage, shopId, clock = { now }, delayMs = 0, log = { logs += it })

    @Test
    fun `without the secret the source is the stub, with it the server`() {
        val made = mutableListOf<String>()
        fun of(secret: String?) = reviewsSourceOf(secret, server = { made += it; source(FakeHttp()) }, stub = ::stub)
        assertFalse(of(null).realProducts)
        assertFalse(of("").realProducts)
        assertTrue(made.isEmpty())
        assertTrue(of("s").realProducts)
        assertEquals(listOf("s"), made)
    }

    @Test
    fun `the stub — three waiting, twelve left in two pages, of every kind`() = runBlocking {
        val shop = shop(stub())
        val first = shop.page(phone, 1)
        val second = shop.page(phone, 2)
        assertEquals(3, first.waitingCount)
        assertEquals(3, shop.waiting(phone).size)
        assertTrue(shop.waiting(phone).all { it.imageUrl.orEmpty().startsWith("file:///android_asset/") })
        assertEquals(listOf(10, 2), listOf(first, second).map { it.reviews.size })
        assertEquals(listOf(true, false), listOf(first, second).map { it.hasMore })
        val all = first.reviews + second.reviews
        assertEquals(12, all.map { it.id }.toSet().size)
        assertEquals(setOf(1f, 2f, 3f, 4f, 5f), all.map { it.rating }.toSet())
        assertEquals(setOf("On moderation", "Published", "Rejected"), all.map { it.statusText }.toSet())
        assertEquals(setOf("I recommend this product", "I do not recommend this product", null), all.map { it.recommendation }.toSet())
        assertTrue(all.any { it.photos.isEmpty() } && all.any { it.photos.isNotEmpty() })
        assertTrue(all.any { it.sections.isEmpty() })
        assertEquals("the newest first", all.map { it.id }, demoReviews(now).sortedByDescending { it.createdAt }.map { it.id })
    }

    @Test
    fun `a review sent to the stub is first, on moderation, and kept on the device for its customer`() = runBlocking {
        val shop = shop(stub())
        val item = shop.waiting(phone).first()
        shop.submit(phone, item.id, PersonalizationReviewForm(4, false, "Roomy", comment = "Good"))
        // After a restart of the app.
        val again = shop(stub())
        val page = again.page(phone, 1)
        val review = page.reviews.first()
        assertEquals(listOf(item.name, "On moderation", "20 December 2026", "12:00", "I do not recommend this product"),
            listOf(review.name, review.statusText, review.date, review.time, review.recommendation))
        assertEquals(4f, review.rating, 0f)
        assertEquals(listOf(PersonalizationReviewSection("Advantages", "Roomy"), PersonalizationReviewSection("Comment", "Good")), review.sections)
        assertEquals(2 to 13, page.waitingCount to page.total)
        assertEquals(3, again.page("70000000000", 1).waitingCount)
        assertEquals(3, shop(stub("shop-2")).page(phone, 1).waitingCount)
        assertTrue("no phone on the device", storage.values.none { (key, value) -> phone in key || phone in value })
    }

    @Test
    fun `the stub keeps the last 100, a broken record is none`() = runBlocking {
        val source = stub()
        repeat(103) { source.create(phone, bought("o$it", "p"), 5, null) }
        source.create(phone, bought("o102", "p"), 1, "again")
        val sent = source.reviews(phone).filter { it.id.startsWith("sent-") }
        assertEquals(100, sent.size)
        assertEquals("o102" to 5, sent.first().order to sent.first().rating)
        assertEquals("o3", sent.last().order)
        storage.write(DemoReviewsSource.keyOf("shop-1", phone), "broken $phone")
        assertEquals(12, source.reviews(phone).size)
        assertTrue(logs.single(), logs.single().startsWith("reviews: the stored value does not parse"))
        assertFalse(phone in logs.single())
    }

    @Test
    fun `a stored value that cannot be read is not written over, what is sent meanwhile is kept with it`() = runBlocking {
        val real = stub()
        real.create(phone, bought("o1", "p"), 5, null)
        val stored = storage.values.toMap()
        var failing = true
        val source = DemoReviewsSource(object : ShopStorage by storage {
            override fun read(key: String): String? = if (failing) throw IllegalStateException("$key of $phone") else storage.read(key)
        }, "shop-1", clock = { now }, delayMs = 0, log = { logs += it })
        source.create(phone, bought("o2", "p"), 4, null)
        assertEquals("untouched", stored, storage.values)
        assertEquals("this session's is shown", listOf("o2"), source.reviews(phone).filter { it.id.startsWith("sent-") }.map { it.order })
        assertTrue(logs.isNotEmpty() && logs.none { phone in it })
        failing = false
        source.create(phone, bought("o3", "p"), 3, null)
        assertEquals(listOf("o3", "o2", "o1"), stub().reviews(phone).filter { it.id.startsWith("sent-") }.map { it.order })
    }

    // --- The badge ----------------------------------------------------------------------------------

    @Test
    fun `the badge — the known number at once, then the loaded one, none for no one and for zero`() = runBlocking {
        val session = ShopSession(storage)
        val shop = shop(stub())
        val shown = mutableListOf<Int?>()
        val badge = ReviewsBadge(session, shop, CoroutineScope(Dispatchers.Unconfined)) { shown += it }
        badge.refresh()
        assertEquals(listOf<Int?>(null), shown)
        session.signIn(phone)
        shown.clear()
        badge.refresh()
        assertEquals(listOf(null, 3), shown)
        shop.waiting(phone).forEach { item ->
            shop.submit(phone, item.id, form())
            shown.clear()
            badge.refresh()
        }
        assertEquals("all reviewed", listOf<Int?>(null, null), shown)
    }

    @Test
    fun `the number of a customer who has left is not shown`() = runBlocking {
        val session = ShopSession(storage)
        session.signIn(phone)
        val http = FakeHttp()
        val gate = CompletableDeferred<InboxAnswer>()
        http.onGet = { gate.await() }
        orders = { listOf(bought("o1", "a")) }
        val shop = shop(source(http))
        val shown = mutableListOf<Int?>()
        ReviewsBadge(session, shop, CoroutineScope(Dispatchers.Unconfined)) { shown += it }.refresh()
        session.logout()
        session.signIn("70000000000")
        gate.complete(answer())
        assertEquals(listOf<Int?>(null), shown)
        assertNull(shop.knownWaitingCount("70000000000"))
    }
}
