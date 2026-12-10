package com.personalization.popups

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.personalization.SDK
import com.personalization.ui.components.PersonalizationProduct
import com.personalization.ui.popups.PopupV3ActionHandler
import com.personalization.ui.widgets.StoriesApiV3
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** DEV-4970: `stream` в событиях попапов и атрибуция заказов попапу. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PopupsV3AttributionTest {

    private val sdk = mockk<SDK>(relaxed = true)
    private val bodies = mutableListOf<String?>()
    private val originalHttp = StoriesApiV3.http
    private val app: Context = ApplicationProvider.getApplicationContext<Application>()
    private val links = mutableListOf<String>()

    @Before
    fun setUp() {
        every { sdk.getDid() } returns "did-1"
        every { sdk.getSid() } returns "sid-1"
        every { sdk.getUserSettingsValueUseCase.getShopId() } returns "shop"
        every { sdk.requestStream } returns "android"
        StoriesApiV3.runner = { it.run() }
        StoriesApiV3.http = StoriesApiV3.Http { _, _, body ->
            bodies += body
            StoriesApiV3.Response(200, """{"status":"success"}""")
        }
        PopupsV3Api.retryDelayMs = 0
    }

    @After
    fun tearDown() {
        StoriesApiV3.http = originalHttp
        StoriesApiV3.runner = { Thread(it).start() }
        PopupsV3Api.retryDelayMs = 1_000
    }

    private fun handler(linkHandler: ((String) -> Boolean)? = { url -> links += url; true }) = PopupV3ActionHandler(
        sdk = sdk,
        popupId = 77,
        transport = PopupsV3Api(sdk) { "app.rees46.ru" },
        appHost = { "app.rees46.ru" },
        linkHandler = { linkHandler },
        productHandler = { null },
        texts = { PopupV3Texts() },
        context = { app },
        onClose = {}
    )

    @Test
    fun `the event body carries stream, an empty or too long one is left out`() {
        val body = PopupsV3Api.eventBody("shop", "d", "s", "show", null, "android")
        assertEquals("android", body.getString("stream"))
        assertFalse(PopupsV3Api.eventBody("shop", "d", "s", "show", null, "").has("stream"))
        assertFalse(PopupsV3Api.eventBody("shop", "d", "s", "show", null, null).has("stream"))
        assertFalse(PopupsV3Api.eventBody("shop", "d", "s", "show", null, "x".repeat(65)).has("stream"))
        assertEquals("x".repeat(64), PopupsV3Api.eventBody("shop", "d", "s", "show", null, "x".repeat(64)).getString("stream"))
    }

    @Test
    fun `every popup event goes with the stream of the sdk`() {
        val api = PopupsV3Api(sdk) { "app.rees46.ru" }
        listOf("show", "click", "close", "submit", "prize").forEach { api.event(5, it) }
        api.event(5, "subscribe", "email")
        assertEquals(6, bodies.size)
        bodies.forEach { assertEquals("android", JSONObject(it!!).getString("stream")) }
        assertEquals("email", JSONObject(bodies.last()!!).getString("channel"))
    }

    @Test
    fun `links get the marks of the popup, the query and the fragment are kept`() {
        val m = "recommended_by=popup&recommended_code=77"
        assertEquals("https://shop.ru/p/1?$m", PopupV3Attribution.mark("https://shop.ru/p/1", 77))
        assertEquals("https://shop.ru/p/1?a=1&$m#top", PopupV3Attribution.mark("https://shop.ru/p/1?a=1#top", 77))
        assertEquals("https://shop.ru/p/1?$m", PopupV3Attribution.mark("https://shop.ru/p/1?", 77))
        assertEquals("myapp://product/5?$m", PopupV3Attribution.mark("myapp://product/5", 77))
        assertEquals("myapp://p?q=a%26b&$m", PopupV3Attribution.mark("myapp://p?q=a%26b", 77))
    }

    @Test
    fun `a link with its own recommended_by, a variable, no scheme or a non page scheme is not marked`() {
        listOf(
            "https://shop.ru/p/1?recommended_by=dynamic&recommended_code=x",
            "https://shop.ru/p/1?a=1&recommended_by=",
            "https://shop.ru/{{code}}",
            "/relative/path",
            "mailto:a@b.ru",
            "tel:+79990000000",
            "sms:+79990000000"
        ).forEach { assertEquals(it, PopupV3Attribution.mark(it, 77)) }
        // Похожий параметр — не свой recommended_by.
        assertEquals(
            "https://shop.ru/?my_recommended_by=1&recommended_by=popup&recommended_code=77",
            PopupV3Attribution.mark("https://shop.ru/?my_recommended_by=1", 77)
        )
    }

    @Test
    fun `a link tap gives the host the marked link and remembers the popup source`() {
        handler().openLink("https://shop.ru/sale")
        assertEquals(listOf("https://shop.ru/sale?recommended_by=popup&recommended_code=77"), links)
        verify(exactly = 1) { sdk.storiesManager.setTrackingSourceUseCase("popup", "77") }
    }

    @Test
    fun `the system gets the marked link too`() {
        handler(linkHandler = null).openLink("myapp://cart")
        assertEquals("myapp://cart?recommended_by=popup&recommended_code=77", shadowOf(app as Application).nextStartedActivity.dataString)
        verify { sdk.storiesManager.setTrackingSourceUseCase("popup", "77") }
    }

    @Test
    fun `a product tap remembers the source, a blocked link does not`() {
        handler().openLink("javascript:alert(1)")
        verify(exactly = 0) { sdk.storiesManager.setTrackingSourceUseCase(any(), any()) }
        handler().product(PersonalizationProduct(id = "1", name = "A", price = "1", url = "https://shop.ru/p/1"))
        verify(atLeast = 1) { sdk.storiesManager.setTrackingSourceUseCase("popup", "77") }
        assertEquals("https://shop.ru/p/1?recommended_by=popup&recommended_code=77", links.last())
    }
}
