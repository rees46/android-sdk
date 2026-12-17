package com.personalization.demo.shop

import com.personalization.demo.DemoScreens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The shop's routes survive the saved state; the kit's account screens report their own code. */
class ShopRouteTest {

    private val routes = listOf(
        ShopRoute.Home,
        ShopRoute.Category("12", "Shoes"),
        ShopRoute.Product("p1"),
        ShopRoute.Search("samsung"),
        ShopRoute.Cart,
        ShopRoute.OrderPlaced,
        ShopRoute.Favorites,
        ShopRoute.Account,
        ShopRoute.Subscriptions
    )

    @Test
    fun `every route comes back from its saved fields`() {
        routes.forEach { route -> assertEquals(route, ShopRoute.of(route.fields())) }
    }

    @Test
    fun `account is the demo's screen, favorites and subscriptions report their own code`() {
        assertEquals(DemoScreens.ACCOUNT, ShopRoute.Account.screen)
        assertNull(ShopRoute.Favorites.screen)
        assertNull(ShopRoute.Subscriptions.screen)
    }

    @Test
    fun `the subscriptions screen gets the three links of the layout and the support address`() {
        assertEquals(listOf("Mailing rules", "Privacy policy", "Advertising consent"), SUBSCRIPTION_LINKS.map { it.first })
        assertEquals(setOf("https://rees46.ru"), SUBSCRIPTION_LINKS.map { it.second }.toSet())
        assertEquals("support@demostore.ru", SUPPORT_EMAIL)
    }
}
