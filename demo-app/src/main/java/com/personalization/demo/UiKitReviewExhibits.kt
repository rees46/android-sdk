package com.personalization.demo

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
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
 * The form with the photos the shop's one has not: "adding" one takes the next picture of the demo. In a window of its
 * own height, so it scrolls inside as a screen does.
 */
internal fun Context.newReviewScreen(): View = FrameLayout(this).apply {
    val reviews = exhibitReviews()
    var picked = 0
    val screen = PersonalizationNewReviewScreen(context).apply {
        screenName = null
        submit = { item, form -> reviews.submit(EXHIBIT_CUSTOMER, item.id, form) }
        onAddPhotos = { listOf(DemoPhotos.all[picked++ % DemoPhotos.all.size]) }
        onBack = { PersonalizationToast.show(this, "Back") }
    }
    CoroutineScope(Dispatchers.Main.immediate).launch { screen.items = reviews.waiting(EXHIBIT_CUSTOMER) }
    addView(screen, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(700)))
}
