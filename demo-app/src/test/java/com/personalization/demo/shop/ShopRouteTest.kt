package com.personalization.demo.shop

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
        ShopRoute.Subscriptions,
        ShopRoute.Orders,
        ShopRoute.Order("demo-1"),
        ShopRoute.Login,
        ShopRoute.Registration,
        ShopRoute.Profile,
        ShopRoute.Messages,
        ShopRoute.MessageGroup("orders"),
        ShopRoute.Reviews,
        ShopRoute.NewReview
    )

    @Test
    fun `every route comes back from its saved fields`() {
        routes.forEach { route -> assertEquals(route, ShopRoute.of(route.fields())) }
    }

    @Test
    fun `the kit's account, favorites, subscriptions, orders, login, registration, profile, messages and reviews screens report their own code`() {
        assertNull(ShopRoute.Account.screen)
        assertNull(ShopRoute.Favorites.screen)
        assertNull(ShopRoute.Subscriptions.screen)
        assertNull(ShopRoute.Orders.screen)
        assertNull(ShopRoute.Order("demo-1").screen)
        assertNull(ShopRoute.Login.screen)
        assertNull(ShopRoute.Registration.screen)
        assertNull(ShopRoute.Profile.screen)
        assertNull(ShopRoute.Messages.screen)
        assertNull(ShopRoute.MessageGroup("orders").screen)
        assertNull(ShopRoute.Reviews.screen)
        assertNull(ShopRoute.NewReview.screen)
    }

    @Test
    fun `the subscriptions screen gets the three links of the layout and the support address`() {
        assertEquals(listOf("Mailing rules", "Privacy policy", "Advertising consent"), SUBSCRIPTION_LINKS.map { it.first })
        assertEquals(setOf("https://rees46.ru"), SUBSCRIPTION_LINKS.map { it.second }.toSet())
        assertEquals("support@demostore.ru", SUPPORT_EMAIL)
    }
}
