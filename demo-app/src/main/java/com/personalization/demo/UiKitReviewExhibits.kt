package com.personalization.demo

import android.content.Context
import android.view.View
import com.personalization.demo.shop.DemoReviewsSource
import com.personalization.demo.shop.ShopReviews
import com.personalization.ui.components.PersonalizationToast
import com.personalization.ui.widgets.PersonalizationNewReviewScreen
import com.personalization.ui.widgets.PersonalizationReviewsScreen
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/*
 * The kit's reviews screens with the demo shop's stub, as its messages screens: the gallery asks no server, and what is
 * sent here goes with the exhibit. No screen code (`screenName` null), so they look for no instance and send nothing.
 */

private const val EXHIBIT_CUSTOMER = "exhibit"

private fun exhibitReviews() = ShopReviews(DemoReviewsSource(ExhibitStorage(), EXHIBIT_CUSTOMER), products = { null })

/** The waiting row, the reviews by pages. As tall as its content: the gallery scrolls it. */
internal fun Context.reviewsScreen(): View = PersonalizationReviewsScreen(this).apply {
    screenName = null
    val reviews = exhibitReviews()
    loader = { page -> reviews.page(EXHIBIT_CUSTOMER, page) }
    onWaitingClick = { PersonalizationToast.show(this, "Waiting for your reviews") }
    onProductClick = { review -> PersonalizationToast.show(this, review.name) }
    onBack = { PersonalizationToast.show(this, "Back") }
}

/**
 * The form with the photos the shop's one has not: "adding" one takes the next picture of the demo. As tall as its
 * content too: the gallery takes every drag for itself, and in a window of its own the form would not scroll to Send.
 */
internal fun Context.newReviewScreen(): View = PersonalizationNewReviewScreen(this).apply {
    screenName = null
    val reviews = exhibitReviews()
    var picked = 0
    submit = { item, form -> reviews.submit(EXHIBIT_CUSTOMER, item.id, form) }
    onAddPhotos = { listOf(DemoPhotos.all[picked++ % DemoPhotos.all.size]) }
    onBack = { PersonalizationToast.show(this, "Back") }
    CoroutineScope(Dispatchers.Main.immediate).launch { items = reviews.waiting(EXHIBIT_CUSTOMER) }
}
