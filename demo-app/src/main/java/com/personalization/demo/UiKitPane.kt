package com.personalization.demo

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import androidx.appcompat.app.AppCompatDelegate
import androidx.appcompat.widget.AppCompatImageView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Tab
import androidx.compose.material.ScrollableTabRow
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.widget.ImageViewCompat
import com.bumptech.glide.Glide
import com.personalization.R as SdkR
import com.personalization.ui.PersonalizationTheme
import com.personalization.ui.components.PersonalizationAccordion
import com.personalization.ui.components.PersonalizationBadge
import com.personalization.ui.components.PersonalizationBarcode
import com.personalization.ui.components.PersonalizationButton
import com.personalization.ui.components.PersonalizationButtonGroup
import com.personalization.ui.components.PersonalizationCatalog
import com.personalization.ui.components.PersonalizationCheckbox
import com.personalization.ui.components.PersonalizationCheckboxWithLabel
import com.personalization.ui.components.PersonalizationCount
import com.personalization.ui.components.PersonalizationDots
import com.personalization.ui.components.PersonalizationEmptyState
import com.personalization.ui.components.PersonalizationFavoritesBadge
import com.personalization.ui.components.PersonalizationFilters
import com.personalization.ui.components.PersonalizationInAppPopup
import com.personalization.ui.components.PersonalizationInputField
import com.personalization.ui.components.PersonalizationInstantSearch
import com.personalization.ui.components.PersonalizationLink
import com.personalization.ui.components.PersonalizationListLabel
import com.personalization.ui.components.PersonalizationLoader
import com.personalization.ui.components.PersonalizationLoyaltyCard
import com.personalization.ui.components.PersonalizationProduct
import com.personalization.ui.components.PersonalizationProductCard
import com.personalization.ui.components.PersonalizationProductImage
import com.personalization.ui.components.PersonalizationProductsBlock
import com.personalization.ui.components.PersonalizationProductsGrid
import com.personalization.ui.components.PersonalizationSearchResultsTitle
import com.personalization.ui.components.PersonalizationTag
import com.personalization.ui.components.PersonalizationTitle
import com.personalization.ui.components.PersonalizationToast
import com.personalization.ui.widgets.PersonalizationAccountLoyalty
import com.personalization.ui.widgets.PersonalizationAccountProfile
import com.personalization.ui.widgets.PersonalizationAccountScreen
import com.personalization.ui.widgets.PersonalizationInstantSearchField
import com.personalization.ui.widgets.PersonalizationSearchResultsScreen

/**
 * "UI Kit" tab — the design system, one exhibit per component.
 *
 * "Components" walks through the primitives in every size, view and state the design file defines;
 * "Blocks" shows the compositions built from them (product cards, the products block in its three
 * layouts, instant search, the catalogue, the filters screen, the account main screen with the data of
 * its mock-up) and the recommender block loading a real block of the demo shop (see
 * [LiveRecommenderExhibit]). "Search" runs the two data-bound search widgets against the demo shop:
 * the instant search field, and the results screen it opens on submit. "Stories" keeps the stories
 * block through the SDK's Compose wrapper, the counterpart of the "Legacy UI" tab. "Stories V2" is the
 * same block drawn by the kit (see [StoriesV2Showcase]).
 *
 * The kit is classic Views, so each exhibit is an [AndroidView] built from a small factory. Product
 * data of the static exhibits is fixed: the presentational components do not fetch or format
 * anything themselves, and images are loaded by the host — Glide here, through the components'
 * `imageLoader` slot.
 */
@Composable
fun UiKitPane(storiesCode: String, shopId: String) {
    var tab by rememberSaveable { mutableStateOf(0) }
    val tabs = listOf("Components", "Blocks", "Search", "Stories", "Stories V2")

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            AppearanceSwitch()
        }
        // Five tabs do not fit a fixed row on a phone: the labels would break mid-word.
        ScrollableTabRow(
            selectedTabIndex = tab,
            backgroundColor = MaterialTheme.colors.surface,
            contentColor = MaterialTheme.colors.primary
        ) {
            tabs.forEachIndexed { index, title ->
                Tab(selected = tab == index, onClick = { tab = index }, text = { Text(title) })
            }
        }
        when (tab) {
            0 -> ComponentsShowcase()
            1 -> BlocksShowcase(shopId = shopId)
            2 -> SearchShowcase(shopId = shopId)
            3 -> ComposeStoriesPane(code = storiesCode, shopId = shopId)
            else -> StoriesV2Showcase(storiesCode = storiesCode, shopId = shopId)
        }
    }
}

/**
 * Appearance switch: cycles the app between following the system, light and dark, so the kit's dark
 * set can be checked without leaving for the system settings.
 *
 * [AppCompatDelegate.setDefaultNightMode] recreates the activity, and that is the point — it is what
 * makes the kit's views re-resolve their colours out of `values/` or `values-night/`. The bottom tab
 * survives that because [MainActivity] restores the selected one.
 *
 * The mode is held in state seeded from the delegate, not read from it on every composition: picking
 * the mode the device is already in (Light under a light system) changes no configuration and so
 * recreates nothing, and the label would have stayed on the previous value. `remember` rather than
 * `rememberSaveable` — after a recreate the fresh composition seeds itself from the delegate, which
 * is by then the one holding the truth.
 */
@Composable
private fun AppearanceSwitch() {
    var mode by remember { mutableStateOf(AppCompatDelegate.getDefaultNightMode()) }
    TextButton(
        onClick = {
            mode = nextNightMode(mode)
            AppCompatDelegate.setDefaultNightMode(mode)
        }
    ) {
        Text(nightModeLabel(mode))
    }
}

private fun nextNightMode(mode: Int): Int = when (mode) {
    AppCompatDelegate.MODE_NIGHT_NO -> AppCompatDelegate.MODE_NIGHT_YES
    AppCompatDelegate.MODE_NIGHT_YES -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
    else -> AppCompatDelegate.MODE_NIGHT_NO
}

/** Label of the switch: the mode it is in now, not the one it would go to. */
private fun nightModeLabel(mode: Int): String = when (mode) {
    AppCompatDelegate.MODE_NIGHT_NO -> "Light"
    AppCompatDelegate.MODE_NIGHT_YES -> "Dark"
    else -> "Auto"
}

@Composable
private fun ComponentsShowcase() {
    Showcase {
        Exhibit("Button — LG / MD / SM, primary · secondary · ghost") { ctx ->
            ctx.column(
                *PersonalizationButton.Size.values().map { size ->
                    ctx.hscroll(ctx.row(
                        ctx.button("Primary", size, PersonalizationButton.ButtonView.PRIMARY),
                        ctx.button("Secondary", size, PersonalizationButton.ButtonView.SECONDARY),
                        ctx.button("Ghost", size, PersonalizationButton.ButtonView.GHOST)
                    ))
                }.toTypedArray()
            )
        }
        Exhibit("Button — icons and disabled") { ctx ->
            ctx.hscroll(ctx.row(
                ctx.button("Filters", PersonalizationButton.Size.MD).apply { iconStart = SdkR.drawable.personalization_ic_equalizer_horizontal },
                ctx.button("Sort", PersonalizationButton.Size.MD, PersonalizationButton.ButtonView.SECONDARY).apply { iconEnd = SdkR.drawable.personalization_ic_arrows_up_down },
                ctx.button(null, PersonalizationButton.Size.MD, PersonalizationButton.ButtonView.GHOST).apply { iconStart = SdkR.drawable.personalization_ic_copy },
                ctx.button("Disabled", PersonalizationButton.Size.MD).apply { isEnabled = false }
            ))
        }
        ButtonSizeExhibits()
        Exhibit("Button Group — MD and SM") { ctx ->
            ctx.row(ctx.buttonGroup(PersonalizationButtonGroup.Size.MD), ctx.buttonGroup(PersonalizationButtonGroup.Size.SM))
        }
        Exhibit("Input Field — search LG, input MD, select SM, disabled") { ctx ->
            ctx.column(
                PersonalizationInputField(ctx).apply { size = PersonalizationInputField.Size.LG; type = PersonalizationInputField.Type.SEARCH; placeholder = "Search" },
                PersonalizationInputField(ctx).apply { size = PersonalizationInputField.Size.MD; type = PersonalizationInputField.Type.INPUT; text = "Running shoes" },
                PersonalizationInputField(ctx).apply { size = PersonalizationInputField.Size.SM; type = PersonalizationInputField.Type.SELECT; text = "Size 42" },
                PersonalizationInputField(ctx).apply { size = PersonalizationInputField.Size.MD; type = PersonalizationInputField.Type.INPUT; placeholder = "Disabled"; isEnabled = false }
            )
        }
        FieldExhibits()
        Exhibit("Title — plain, with trailing action, with leading back") { ctx ->
            ctx.column(
                PersonalizationTitle(ctx).apply { text = "Recommended for you" },
                PersonalizationTitle(ctx).apply {
                    text = "Recently viewed"
                    setTrailing(ctx.button("Show all", PersonalizationButton.Size.SM, PersonalizationButton.ButtonView.GHOST).apply { iconEnd = SdkR.drawable.personalization_ic_angle_large_right })
                },
                PersonalizationTitle(ctx).apply {
                    text = "Sneakers"
                    setLeading(ctx.button(null, PersonalizationButton.Size.MD, PersonalizationButton.ButtonView.GHOST).apply { iconStart = SdkR.drawable.personalization_ic_angle_large_left })
                }
            )
        }
        CategoryTitleExhibit()
        Exhibit("Link — text action next to a field or a label") { ctx ->
            ctx.row(
                PersonalizationLink(ctx).apply { text = "Cancel" },
                PersonalizationLink(ctx).apply { text = "Clear" }
            )
        }
        Exhibit("Search Results Title — found N products, tags") { ctx -> ctx.searchResultsTitle() }
        Exhibit("Accordion — collapsed with count, expanded") { ctx ->
            ctx.column(
                PersonalizationAccordion(ctx).apply { text = "Brand"; count = 12 },
                PersonalizationAccordion(ctx).apply { text = "Size"; expanded = true }
            )
        }
        Exhibit("List Label") { ctx -> PersonalizationListLabel(ctx).apply { text = "Popular categories" } }
        Exhibit("Badge — with a word and a discount") { ctx ->
            ctx.row(
                ctx.badge("New", PersonalizationBadge.Size.LG),
                ctx.badge("New", PersonalizationBadge.Size.MD),
                ctx.badge("New", PersonalizationBadge.Size.SM),
                ctx.badge("-15%", PersonalizationBadge.Size.MD, PersonalizationBadge.BadgeView.DANGER)
            )
        }
        Exhibit("Tag — primary with remove, secondary") { ctx ->
            ctx.row(
                PersonalizationTag(ctx).apply { text = "Nike"; onRemove = {} },
                PersonalizationTag(ctx).apply { text = "Size 42"; tagView = PersonalizationTag.TagView.SECONDARY; onRemove = {} },
                PersonalizationTag(ctx).apply { text = "Running"; tagView = PersonalizationTag.TagView.SECONDARY }
            )
        }
        Exhibit("Checkbox — unchecked, checked, indeterminate, disabled; with label") { ctx ->
            ctx.column(
                ctx.row(
                    ctx.checkbox(PersonalizationCheckbox.CheckState.UNCHECKED),
                    ctx.checkbox(PersonalizationCheckbox.CheckState.CHECKED),
                    ctx.checkbox(PersonalizationCheckbox.CheckState.INDETERMINATE),
                    ctx.checkbox(PersonalizationCheckbox.CheckState.CHECKED).apply { isEnabled = false },
                    ctx.checkbox(PersonalizationCheckbox.CheckState.INDETERMINATE).apply { isEnabled = false },
                    ctx.checkbox(PersonalizationCheckbox.CheckState.UNCHECKED).apply { isEnabled = false }
                ),
                PersonalizationCheckboxWithLabel(ctx).apply { text = "In stock only"; checkState = PersonalizationCheckbox.CheckState.CHECKED }
            )
        }
        ControlExhibits()
        Exhibit("Dots — bars (default) and round, Count") { ctx ->
            ctx.column(
                PersonalizationDots(ctx).apply { count = 5; selectedIndex = 1 },
                PersonalizationDots(ctx).apply { dotsView = PersonalizationDots.DotsView.ROUND; count = 5; selectedIndex = 1 },
                PersonalizationCount(ctx).apply { set("Showing", 12, "of", 128) }
            )
        }
        IndicatorExhibits()
        Exhibit("Loader, Favorites Badge") { ctx -> ctx.row(PersonalizationLoader(ctx), PersonalizationFavoritesBadge(ctx)) }
        Exhibit("Product Image — 1:1, 4:3, 3:4") { ctx ->
            ctx.row(
                ctx.productImage(PersonalizationProductImage.Aspect.SQUARE, DemoProducts.all[0]),
                ctx.productImage(PersonalizationProductImage.Aspect.LANDSCAPE, DemoProducts.all[1]),
                ctx.productImage(PersonalizationProductImage.Aspect.PORTRAIT, DemoProducts.all[2])
            )
        }
        Exhibit("Empty State") { ctx -> PersonalizationEmptyState(ctx).apply { text = "No results for your request." } }
        NavigationExhibits()
        CartAndOrdersExhibits()
        MessageExhibits()
        ProfileExhibits()
        ProductGalleryExhibits()
        ReviewExhibits()
        Exhibit("Barcode — Code 128 on a white plate") { ctx -> ctx.barcode("2000012345678") }
        Exhibit("Icons — the full set, 24 dp") { ctx ->
            ctx.column(
                *DemoIcons.all.chunked(10)
                    .map { line -> ctx.row(*line.map { ctx.icon(it) }.toTypedArray()) }
                    .toTypedArray()
            )
        }
    }
}

@Composable
private fun BlocksShowcase(shopId: String) {
    Showcase {
        Exhibit("Product Card — carousel, grid, list") { ctx ->
            ctx.column(
                ctx.productCard(PersonalizationProductCard.Type.CAROUSEL, DemoProducts.all[0]).apply {
                    layoutParams = LinearLayout.LayoutParams(ctx.dp(220), ViewGroup.LayoutParams.WRAP_CONTENT)
                },
                ctx.productCard(PersonalizationProductCard.Type.GRID, DemoProducts.all[1]).apply {
                    layoutParams = LinearLayout.LayoutParams(ctx.dp(161), ViewGroup.LayoutParams.WRAP_CONTENT)
                },
                ctx.productCard(PersonalizationProductCard.Type.LIST, DemoProducts.all[2])
            )
        }
        Exhibit("Product Card — with a heart") { ctx ->
            ctx.column(
                ctx.hscroll(ctx.row(
                    ctx.productCard(PersonalizationProductCard.Type.CAROUSEL, DemoProducts.all[0]).apply {
                        onFavoriteChange = {}
                        layoutParams = LinearLayout.LayoutParams(ctx.dp(220), ViewGroup.LayoutParams.WRAP_CONTENT)
                    },
                    ctx.productCard(PersonalizationProductCard.Type.GRID, DemoProducts.all[2]).apply {
                        isFavorite = true
                        onFavoriteChange = {}
                        layoutParams = LinearLayout.LayoutParams(ctx.dp(161), ViewGroup.LayoutParams.WRAP_CONTENT)
                    }
                )),
                ctx.productCard(PersonalizationProductCard.Type.LIST, DemoProducts.all[4]).apply { onFavoriteChange = {} }
            )
        }
        Exhibit("Product Card — image 4:3, 1:1, 3:4 (carousel and list)") { ctx ->
            val aspects = listOf(
                PersonalizationProductImage.Aspect.LANDSCAPE,
                PersonalizationProductImage.Aspect.SQUARE,
                PersonalizationProductImage.Aspect.PORTRAIT
            )
            ctx.column(
                ctx.hscroll(ctx.row(*aspects.mapIndexed { index, aspect ->
                    ctx.productCard(PersonalizationProductCard.Type.CAROUSEL, DemoProducts.all[index + 3]).apply {
                        imageAspect = aspect
                        layoutParams = LinearLayout.LayoutParams(ctx.dp(220), ViewGroup.LayoutParams.WRAP_CONTENT)
                    }
                }.toTypedArray())),
                *aspects.mapIndexed { index, aspect ->
                    ctx.productCard(PersonalizationProductCard.Type.LIST, DemoProducts.all[index + 3]).apply { imageAspect = aspect }
                }.toTypedArray()
            )
        }
        Exhibit("Products Block — carousel, with favorites and dots", edgeToEdge = true) { ctx ->
            ctx.productsBlock(PersonalizationProductsBlock.Layout.CAROUSEL, "Recommended for you", DemoProducts.all).apply {
                showDots = true
                favoriteIds = setOf("2")
                onFavoriteChange = { _, _ -> }
            }
        }
        Exhibit("Products Block — grid", edgeToEdge = true) { ctx ->
            ctx.productsBlock(PersonalizationProductsBlock.Layout.GRID, "Similar products", DemoProducts.all.take(4))
        }
        Exhibit("Products Block — list", edgeToEdge = true) { ctx ->
            ctx.productsBlock(PersonalizationProductsBlock.Layout.LIST, "Recently viewed", DemoProducts.all.take(3))
        }
        LiveRecommenderExhibit(
            title = "Recommender Block — live from the demo shop, carousel, title from the answer",
            shopId = shopId,
            layout = PersonalizationProductsBlock.Layout.CAROUSEL
        )
        LiveRecommenderExhibit(
            title = "Recommender Block — the same code as a grid, at most 4 products",
            shopId = shopId,
            layout = PersonalizationProductsBlock.Layout.GRID,
            limit = 4
        )
        LiveRecommenderComposeExhibit(shopId = shopId)
        Exhibit("Instant Search — recent searches") { ctx -> ctx.instantSearch(typing = false, images = false) }
        Exhibit("Instant Search — typing, matches in bold") { ctx -> ctx.instantSearch(typing = true, images = false) }
        Exhibit("Instant Search — with images") { ctx -> ctx.instantSearch(typing = false, images = true) }
        Exhibit("Catalog — header, grid ⇄ list, count, load more") { ctx -> ctx.catalog() }
        Exhibit("Catalog — empty state") { ctx -> ctx.catalogEmpty() }
        Exhibit("Filters — range, checkbox lists with show more, reset / apply") { ctx -> ctx.filters() }
        Exhibit("In App Popup — image, one button") { ctx ->
            ctx.inAppPopup(PersonalizationInAppPopup.ContentView.IMAGE, closeText = null)
        }
        Exhibit("In App Popup — image background, both buttons") { ctx ->
            ctx.inAppPopup(PersonalizationInAppPopup.ContentView.IMAGE_BACKGROUND, closeText = "Not now")
        }
        Exhibit("In App Popup — text only, close button with text") { ctx ->
            ctx.inAppPopup(PersonalizationInAppPopup.ContentView.TEXT, closeText = "Maybe later")
        }
        Exhibit("In App Popup — icon, no buttons (cross only)") { ctx ->
            ctx.inAppPopup(PersonalizationInAppPopup.ContentView.ICON, actionText = null, closeText = null)
        }
        Exhibit("In App Popup, fullscreen — image") { ctx ->
            ctx.inAppPopup(PersonalizationInAppPopup.ContentView.IMAGE, fullscreen = true)
        }
        Exhibit("In App Popup, fullscreen — image background, both buttons") { ctx ->
            ctx.inAppPopup(
                PersonalizationInAppPopup.ContentView.IMAGE_BACKGROUND,
                closeText = "Not now",
                fullscreen = true
            )
        }
        Exhibit("In App Popup, fullscreen — text only") { ctx ->
            ctx.inAppPopup(PersonalizationInAppPopup.ContentView.TEXT, fullscreen = true)
        }
        Exhibit("In App Popup, fullscreen — icon") { ctx ->
            ctx.inAppPopup(PersonalizationInAppPopup.ContentView.ICON, fullscreen = true)
        }
        Exhibit("Toast — as a view, and shown over the screen at the bottom and at the top") { ctx ->
            ctx.toasts()
        }
        Exhibit("Loyalty Card — light, stamps 0 of 5") { ctx -> ctx.loyaltyCard(stamps = 0) }
        Exhibit("Loyalty Card — brand colour, stamps 4 of 5") { ctx ->
            ctx.loyaltyCard(stamps = 4, brand = Color.parseColor("#0087E8"))
        }
        Exhibit("Account screen — profile, loyalty card, every item with badges 2 and 33", edgeToEdge = true) { ctx ->
            ctx.accountScreen()
        }
        Exhibit("Orders screens — the list: two current orders, three finished, Rate products", edgeToEdge = true) { ctx ->
            ctx.ordersScreen()
        }
        Exhibit("Orders screens — a finished order: totals, Repeat and Return", edgeToEdge = true) { ctx ->
            ctx.orderScreen(finished = true)
        }
        Exhibit("Orders screens — a current order: totals, Repeat and Cancel", edgeToEdge = true) { ctx ->
            ctx.orderScreen(finished = false)
        }
        Exhibit("Messages — the groups, Mark all as read", edgeToEdge = true) { ctx -> ctx.messagesScreen() }
        Exhibit("Message group — the feed of Orders, older messages on the way up", edgeToEdge = true) { ctx ->
            ctx.messageGroupScreen()
        }
        Exhibit("Reviews — the waiting row, the reviews with their status, Load more", edgeToEdge = true) { ctx ->
            ctx.reviewsScreen()
        }
        Exhibit("New review — a form per product, with photos, Send on a stub", edgeToEdge = true) { ctx ->
            ctx.newReviewScreen()
        }
        Exhibit("Login screen — the phone, then the code (000000 is wrong)", edgeToEdge = true) { ctx ->
            ctx.loginScreen()
        }
        Exhibit("Registration screen — the form, the code, You are registered", edgeToEdge = true) { ctx ->
            ctx.registrationScreen()
        }
        Exhibit("Personal info — the phone confirmed, Confirm e-mail, Save on a stub", edgeToEdge = true) { ctx ->
            ctx.profileEditScreen()
        }
    }
}

/**
 * The toast pill as a plain view, and the presenter the way a host calls it — from any view of the
 * window, which the toast then covers. Stories will show "Copied" this way under a promo code.
 */
private fun Context.toasts(): View {
    val pill = FrameLayout(this).apply {
        // Room for the Elevation 2 shadow, which the exhibit's bounds would otherwise cut square.
        setPadding(dp(24), dp(16), dp(24), dp(24))
        addView(PersonalizationToast(context).apply { text = "Copied" })
    }
    val bottom = button("Show at the bottom", PersonalizationButton.Size.SM, PersonalizationButton.ButtonView.SECONDARY)
    bottom.setOnClickListener { PersonalizationToast.show(it, "Copied") }
    val top = button("Show at the top", PersonalizationButton.Size.SM, PersonalizationButton.ButtonView.SECONDARY)
    top.setOnClickListener {
        PersonalizationToast.show(it, "Code copied to clipboard", PersonalizationToast.Position.TOP)
    }
    return column(row(pill), row(bottom, top))
}

/**
 * A loyalty card filled the way a host would: the SDK's loyalty status only knows the level, so the
 * balance, stamps and card number come from the shop's own backend. The art ships with the app.
 */
private fun Context.loyaltyCard(stamps: Int, brand: Int? = null): View {
    val card = PersonalizationLoyaltyCard(this).apply {
        if (brand != null) {
            cardColor = brand
            contentColor = Color.WHITE
        }
        // The logo is the host's picture: the kit does not tint it, the demo matches it to the text.
        val logoTint = contentColor
            ?: PersonalizationTheme.color(context, SdkR.color.personalization_text_primary)
        logoLoader = { view ->
            view.setImageResource(R.drawable.demo_loyalty_logo)
            ImageViewCompat.setImageTintList(view, ColorStateList.valueOf(logoTint))
        }
        stripeLoader = { view -> view.setImageBitmap(assetBitmap("uikit/loyalty_stripe.jpg")) }
        emblemLoader = { view -> view.setImageBitmap(assetBitmap("uikit/loyalty_emblem.png")) }
        balanceLabel = "Бонусы"
        balance = "50 550"
        fields = listOf(
            PersonalizationLoyaltyCard.Field("Владелец", "Олег"),
            PersonalizationLoyaltyCard.Field("Уровень", "Базовый")
        )
        stampsTotal = 5
        this.stamps = stamps
        code = "2000012345678"
    }
    // Room for the Elevation 3 shadow, which the exhibit's bounds would otherwise cut square.
    return FrameLayout(this).apply {
        setPadding(dp(12), dp(8), dp(12), dp(32))
        addView(card)
    }
}

/**
 * The kit's account main screen with the data of the mock-up (PersonalAccount / Main) — what a host with a
 * sign-in and its own loyalty backend would give it. Every tap is a toast; no screen code (`screenName` null),
 * so the exhibit looks for no instance and sends nothing anywhere. In the gallery the screen is as tall as its
 * content: the gallery scrolls it.
 */
private fun Context.accountScreen(): View = PersonalizationAccountScreen(this).apply {
    screenName = null
    fun tapped(text: CharSequence?): () -> Unit = { PersonalizationToast.show(this, text ?: "") }
    profile = PersonalizationAccountProfile(
        name = "User Name",
        details = "+7 (123) 123-45-67",
        onEdit = tapped("Edit the profile")
    )
    val logoTint = PersonalizationTheme.color(context, SdkR.color.personalization_text_primary)
    loyalty = PersonalizationAccountLoyalty(
        balance = "50 550",
        level = "Basic",
        code = "2000012345678",
        stamps = 2,
        stampsTotal = 5,
        logoLoader = { view ->
            view.setImageResource(R.drawable.demo_loyalty_logo)
            ImageViewCompat.setImageTintList(view, ColorStateList.valueOf(logoTint))
        },
        stripeLoader = { view -> view.setImageBitmap(assetBitmap("uikit/loyalty_stripe.jpg")) },
        emblemLoader = { view -> view.setImageBitmap(assetBitmap("uikit/loyalty_emblem.png")) }
    )
    onOrders = tapped(ordersText)
    onFavorites = tapped(favoritesText)
    onMessages = tapped(messagesText)
    onReviews = tapped(reviewsText)
    onSubscriptions = tapped(subscriptionsText)
    onLogout = tapped(logoutText)
    ordersBadge = 2
    reviewsBadge = 33
}

/** Decoded straight from the APK: Glide waits for a pre-draw that Compose-hosted views may never get. */
internal fun Context.assetBitmap(path: String): Bitmap = assets.open(path).use(BitmapFactory::decodeStream)

/**
 * The popup as the SDK will hand it over: the host loads the image and wires the two callbacks.
 * Fixed height here only because the showcase is a scrolling list — on screen the popup is sized
 * by whoever presents it.
 */
private fun Context.inAppPopup(
    view: PersonalizationInAppPopup.ContentView,
    actionText: String? = "Action",
    closeText: String? = null,
    fullscreen: Boolean = false
): PersonalizationInAppPopup = PersonalizationInAppPopup(this).apply {
    // Полноэкранному нужно больше места: отступы и кегли там на ступень крупнее.
    layoutParams = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        dp(if (fullscreen) 620 else 460)
    )
    presentation = if (fullscreen) {
        PersonalizationInAppPopup.Presentation.FULLSCREEN
    } else {
        PersonalizationInAppPopup.Presentation.MODAL
    }
    contentView = view
    title = "Pizza ipsum dolor meat lovers"
    text = "Cheese ranch Philly roll pepperoni hand thin garlic bacon."
    this.actionText = actionText
    this.closeText = closeText
    imageLoader = { image -> Glide.with(image).load(DemoProducts.popupImage).into(image) }
    onAction = { toast("Popup action") }
    onClose = { toast("Popup closed") }
}

/**
 * The search flow as a host would wire it: the instant search field resolves the SDK by shopId and
 * searches on its own; submitting a phrase swaps it for the results screen, whose back button
 * returns. Taps on products and categories only toast here — navigation is the host's.
 */
@Composable
private fun SearchShowcase(shopId: String) {
    var query by rememberSaveable { mutableStateOf<String?>(null) }
    val submitted = query
    if (submitted == null) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx -> ctx.instantSearchField(shopId) { query = it } }
        )
    } else {
        key(submitted) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx -> ctx.searchResultsScreen(shopId, submitted) { query = null } }
            )
        }
    }
}

private fun Context.instantSearchField(shopId: String, onSubmit: (String) -> Unit): View {
    val field = PersonalizationInstantSearchField(this).apply {
        this.shopId = shopId
        placeholder = "Search"
        cancelText = "Cancel"
        recentLabel = "Recent searches"
        clearText = "Clear"
        moreText = "more"
        categoriesLabel = "Categories"
        productsLabel = "Products"
        showImages = true
        this.onSubmit = onSubmit
        onCancel = { query = null }
        onProductClick = { product -> toast("Product: ${product.name}") }
        onCategoryClick = { category -> toast("Category: ${category.name}") }
        onError = { code, message -> toast("Search error $code: $message") }
    }
    return ScrollView(this).apply {
        isFillViewport = true
        addView(field, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setPadding(dp(16), dp(16), dp(16), dp(16))
        clipToPadding = false
    }
}

private fun Context.searchResultsScreen(shopId: String, query: String, onBack: () -> Unit): View =
    PersonalizationSearchResultsScreen(this).apply {
        this.shopId = shopId
        productActionText = "Add to cart"
        this.onBack = onBack
        onProductClick = { product -> toast("Product: ${product.name}") }
        onProductAction = { product -> toast("Add to cart: ${product.name}") }
        // No sort picker in the design file: cycle relevance → price ↑ → price ↓ on tap.
        onSortClick = {
            when (sortBy) {
                null -> { sortBy = "price"; sortDir = "asc" }
                "price" -> if (sortDir == "asc") sortDir = "desc" else { sortBy = null; sortDir = null }
                else -> { sortBy = null; sortDir = null }
            }
            toast("Sort: ${sortBy ?: "relevance"} ${sortDir.orEmpty()}")
        }
        onError = { code, message -> toast("Search error $code: $message") }
        this.query = query
    }

private fun Context.toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

// --- Compose scaffolding ------------------------------------------------------------------------

@Composable
internal fun Showcase(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(GALLERY_PADDING),
        verticalArrangement = Arrangement.spacedBy(24.dp),
        content = { content() }
    )
}

/**
 * One exhibit: a caption and the view. [edgeToEdge] takes the view out of the gallery's side
 * padding — for the products blocks, which have padding 16 of their own.
 */
@Composable
internal fun Exhibit(title: String, edgeToEdge: Boolean = false, build: (Context) -> View) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.caption,
            color = MaterialTheme.colors.onBackground.copy(alpha = 0.6f)
        )
        AndroidView(factory = build, modifier = Modifier.fillMaxWidth().let { if (edgeToEdge) it.edgeToEdge() else it })
    }
}

/** Widens the content by the gallery's side padding on both sides. */
internal fun Modifier.edgeToEdge(): Modifier = layout { measurable, constraints ->
    val extra = GALLERY_PADDING.roundToPx() * 2
    val width = constraints.maxWidth + extra
    val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
    layout(constraints.maxWidth, placeable.height) { placeable.place(-extra / 2, 0) }
}

private val GALLERY_PADDING = 16.dp

// --- View factories -----------------------------------------------------------------------------

internal fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

internal fun Context.row(vararg children: View): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
    children.forEachIndexed { index, child ->
        val params = (child.layoutParams as? LinearLayout.LayoutParams)
            ?: LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        if (index > 0) params.marginStart = dp(8)
        addView(child, params)
    }
}

internal fun Context.column(vararg children: View): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    children.forEachIndexed { index, child ->
        val params = (child.layoutParams as? LinearLayout.LayoutParams)
            ?: LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        if (index > 0) params.topMargin = dp(12)
        addView(child, params)
    }
}

internal fun Context.hscroll(child: View): HorizontalScrollView = HorizontalScrollView(this).apply {
    isHorizontalScrollBarEnabled = false
    addView(child, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
}

internal fun Context.button(
    label: String?,
    size: PersonalizationButton.Size,
    view: PersonalizationButton.ButtonView = PersonalizationButton.ButtonView.PRIMARY
): PersonalizationButton = PersonalizationButton(this).apply {
    text = label
    this.size = size
    buttonView = view
}

internal fun Context.buttonGroup(size: PersonalizationButtonGroup.Size): PersonalizationButtonGroup =
    PersonalizationButtonGroup(this).apply {
        this.size = size
        items = listOf(
            PersonalizationButtonGroup.Item(SdkR.drawable.personalization_ic_grid_2x2),
            PersonalizationButtonGroup.Item(SdkR.drawable.personalization_ic_list)
        )
    }

internal fun Context.badge(
    label: String,
    size: PersonalizationBadge.Size,
    view: PersonalizationBadge.BadgeView = PersonalizationBadge.BadgeView.WARNING
): PersonalizationBadge = PersonalizationBadge(this).apply {
    text = label
    this.size = size
    badgeView = view
}

private fun Context.checkbox(state: PersonalizationCheckbox.CheckState): PersonalizationCheckbox =
    PersonalizationCheckbox(this).apply { checkState = state }

/** The kit draws bars only; the white plate under them is the host's, as on the loyalty card. */
private fun Context.barcode(code: String): View = FrameLayout(this).apply {
    setBackgroundColor(Color.WHITE)
    setPadding(dp(20), dp(20), dp(20), dp(20))
    addView(
        PersonalizationBarcode(context).apply { this.code = code },
        FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
    )
}

private fun Context.icon(res: Int): ImageView = AppCompatImageView(this).apply {
    setImageResource(res)
    ImageViewCompat.setImageTintList(this, PersonalizationTheme.colorStateList(context, SdkR.color.personalization_text_primary))
    layoutParams = LinearLayout.LayoutParams(dp(24), dp(24))
}

private fun Context.searchResultsTitle(count: Int = 128): PersonalizationSearchResultsTitle =
    PersonalizationSearchResultsTitle(this).apply {
        text = "Sneakers"
        setResults("found", count, "products")
        setFilters(listOf(
            PersonalizationSearchResultsTitle.Filter("Nike") {},
            PersonalizationSearchResultsTitle.Filter("Size 42") {}
        ))
    }

private fun Context.productImage(aspect: PersonalizationProductImage.Aspect, product: PersonalizationProduct): PersonalizationProductImage =
    PersonalizationProductImage(this).apply {
        this.aspect = aspect
        layoutParams = LinearLayout.LayoutParams(dp(104), ViewGroup.LayoutParams.WRAP_CONTENT)
        Glide.with(imageView).load(product.imageUrl).into(imageView)
    }

private fun Context.productCard(type: PersonalizationProductCard.Type, product: PersonalizationProduct): PersonalizationProductCard =
    PersonalizationProductCard(this).apply {
        this.type = type
        brand = product.brand
        name = product.name
        price = product.price
        oldPrice = product.oldPrice
        discount = product.discount
        actionText = product.actionText
        product.ratingValue?.let { setRating(it, product.reviews) }
        Glide.with(image.imageView).load(product.imageUrl).into(image.imageView)
    }

private fun Context.productsBlock(
    layout: PersonalizationProductsBlock.Layout,
    title: String,
    items: List<PersonalizationProduct>
): PersonalizationProductsBlock = PersonalizationProductsBlock(this).apply {
    this.layout = layout
    text = title
    showAllText = "Show all"
    onShowAll = {}
    imageLoader = DemoProducts.glideLoader
    products = items
}

/**
 * Instant search in its three states: recent searches before typing, suggestions with the
 * query highlighted while typing, and rows with images. The host owns the data; the kit only
 * renders what it is given and reports the taps.
 */
private fun Context.instantSearch(typing: Boolean, images: Boolean): PersonalizationInstantSearch =
    PersonalizationInstantSearch(this).apply {
        placeholder = "want to buy..."
        cancelText = "Cancel"
        showImages = images
        imageLoader = { view, suggestion -> Glide.with(view).load(suggestion.imageUrl).into(view) }
        categoriesLabel = if (typing) "Category" else "Popular category"
        productsLabel = if (typing) "Products" else "Frequently searched"
        if (typing) {
            query = "boots"
            setSuggestions(listOf("winter", "mens", "kids", "for outdoor", "womens", "low", "black", "orange"))
            setCategories(listOf(
                PersonalizationInstantSearch.Suggestion("c1", "Womens boots"),
                PersonalizationInstantSearch.Suggestion("c2", "Mens boots"),
                PersonalizationInstantSearch.Suggestion("c3", "Kids boots")
            ))
            setProducts(listOf(
                PersonalizationInstantSearch.Suggestion("p1", "winter womens boots"),
                PersonalizationInstantSearch.Suggestion("p2", "boots for mens"),
                PersonalizationInstantSearch.Suggestion("p3", "winter boots for mens"),
                PersonalizationInstantSearch.Suggestion("p4", "kids winter boots")
            ))
        } else {
            recentLabel = "Recent searches"
            clearText = "Clear"
            moreText = "more"
            setRecentSearches(listOf("mens winter boots", "kids shoes", "bag", "accessories", "black boots"))
            // The design gives categories pictures too. Photos other than the three products
            // below, so the two sections do not repeat each other.
            setCategories(listOf(
                PersonalizationInstantSearch.Suggestion("c1", "Running shoes", "Shoes", DemoProducts.image("sneakers")),
                PersonalizationInstantSearch.Suggestion("c2", "Running apparel", "Clothing", DemoProducts.image("jacket")),
                PersonalizationInstantSearch.Suggestion("c3", "Trail gear", "Outdoor", DemoProducts.image("watch"))
            ))
            setProducts(DemoProducts.all.take(if (images) 3 else 5).map {
                PersonalizationInstantSearch.Suggestion(it.id, it.name.toString(), it.price, it.imageUrl)
            })
        }
    }

/** The filters screen with the sections from the design file; toggles and ranges update its own state. */
private fun Context.filters(): PersonalizationFilters =
    PersonalizationFilters(this).apply {
        text = "Filters"
        resetText = "Reset"
        applyText = "Apply"
        setSections(listOf(
            PersonalizationFilters.Section.Range("size", "Size", "From", "to", "42", "43", select = true),
            PersonalizationFilters.Section.Options(
                "colors", "Colors",
                listOf("All", "Black", "White", "Red", "Light blue", "Green", "Yellow", "Brown", "Grey", "Pink")
                    .mapIndexed { index, label -> PersonalizationFilters.Option(label.lowercase(), label, checked = index == 1) },
                showMoreText = "Show more", showLessText = "Show less"
            ),
            PersonalizationFilters.Section.Range("price", "Price (USD)", "From", "to", "50", "500"),
            PersonalizationFilters.Section.Options(
                "rating", "Rating",
                listOf("All", "5 stars", "4+ stars", "3+ stars")
                    .mapIndexed { index, label -> PersonalizationFilters.Option(label, label, checked = index == 1) }
            )
        ))
    }

/**
 * The catalogue as a host would wire it: the category title (title + view switch, as on the
 * CatalogGrid page) sits in the header slot and drives the grid/list switch, "load more"
 * appends a page after a short simulated delay. The search results title with back, filters
 * and sort belongs to the search flow — see the Search tab.
 */
private fun Context.catalog(): PersonalizationCatalog {
    val catalog = PersonalizationCatalog(this)
    val header = PersonalizationSearchResultsTitle(this).apply {
        text = "Sneakers"
        onSubcategories = {}
        setResults("showed", DemoProducts.total, "products")
        onViewChanged = { index ->
            catalog.view = if (index == 0) PersonalizationProductsGrid.View.GRID else PersonalizationProductsGrid.View.LIST
        }
    }
    var shown = DemoProducts.all.take(4)
    fun render() {
        catalog.products = shown
        catalog.setCount("Showing", shown.size, "of", DemoProducts.total)
    }
    catalog.setHeader(header)
    catalog.imageLoader = DemoProducts.glideLoader
    catalog.loadMoreText = "Load more"
    catalog.onLoadMore = {
        catalog.isLoading = true
        catalog.postDelayed({
            shown = shown + DemoProducts.all.drop(shown.size % DemoProducts.all.size).take(4)
                .map { it.copy(id = "${it.id}-${shown.size}") }
            catalog.isLoading = false
            render()
        }, 800)
    }
    render()
    return catalog
}

/** Empty results: the same header, the empty state in place of the grid, nothing below. */
private fun Context.catalogEmpty(): PersonalizationCatalog =
    PersonalizationCatalog(this).apply {
        setHeader(searchResultsTitle(count = 0))
        emptyText = "No results for your request."
        products = emptyList()
    }

// --- Fixtures -----------------------------------------------------------------------------------

private object DemoIcons {
    val all = listOf(
        SdkR.drawable.personalization_ic_angle_down,
        SdkR.drawable.personalization_ic_angle_large_right,
        SdkR.drawable.personalization_ic_angle_up,
        SdkR.drawable.personalization_ic_arrow_left,
        SdkR.drawable.personalization_ic_arrow_rotate_cw,
        SdkR.drawable.personalization_ic_arrows_up_down,
        SdkR.drawable.personalization_ic_check_rosette_fill,
        SdkR.drawable.personalization_ic_copy,
        SdkR.drawable.personalization_ic_cross_large,
        SdkR.drawable.personalization_ic_cross,
        SdkR.drawable.personalization_ic_equalizer_horizontal,
        SdkR.drawable.personalization_ic_grid_2x2_fill,
        SdkR.drawable.personalization_ic_grid_2x2,
        SdkR.drawable.personalization_ic_list_fill,
        SdkR.drawable.personalization_ic_list,
        SdkR.drawable.personalization_ic_magnifier,
        SdkR.drawable.personalization_ic_rosette,
        SdkR.drawable.personalization_ic_spacing_md,
        SdkR.drawable.personalization_ic_star_fill,
        SdkR.drawable.personalization_ic_angle_large_down,
        SdkR.drawable.personalization_ic_angle_large_left,
        SdkR.drawable.personalization_ic_angle_large_up,
        SdkR.drawable.personalization_ic_angle_right,
        SdkR.drawable.personalization_ic_arrow_out_up_right,
        SdkR.drawable.personalization_ic_arrow_right,
        SdkR.drawable.personalization_ic_arrow_to_top_bar,
        SdkR.drawable.personalization_ic_bags,
        SdkR.drawable.personalization_ic_check_circle,
        SdkR.drawable.personalization_ic_check_large,
        SdkR.drawable.personalization_ic_check_rosette,
        SdkR.drawable.personalization_ic_envelope,
        SdkR.drawable.personalization_ic_exclamation_circle,
        SdkR.drawable.personalization_ic_eye_slash,
        SdkR.drawable.personalization_ic_heart,
        SdkR.drawable.personalization_ic_heart_fill,
        SdkR.drawable.personalization_ic_log_out,
        SdkR.drawable.personalization_ic_message_center,
        SdkR.drawable.personalization_ic_message_left_check,
        SdkR.drawable.personalization_ic_minus_large,
        SdkR.drawable.personalization_ic_pen_paper,
        SdkR.drawable.personalization_ic_plus_large,
        SdkR.drawable.personalization_ic_shopping_cart,
        SdkR.drawable.personalization_ic_star,
        SdkR.drawable.personalization_ic_trash_can_alt,
        SdkR.drawable.personalization_ic_trash_can_alt_fill,
        SdkR.drawable.personalization_ic_user_hexagon
    )
}

/** Static products for the exhibits. Strings arrive formatted — that is the kit's contract. */
private object DemoProducts {
    const val total = 128

    val glideLoader: (ImageView, PersonalizationProduct) -> Unit = { view, product ->
        Glide.with(view).load(product.imageUrl).into(view)
    }

    /** Photos ship with the app: the showcase must not depend on the network. */
    fun image(seed: String) = "file:///android_asset/uikit/$seed.jpg"

    /** Stand-in artwork for the in-app popup exhibits. */
    val popupImage = image("jacket")

    val all = listOf(
        PersonalizationProduct("1", "Air Zoom Pegasus 41 running shoes", "\$140", image("pegasus"), "Nike", "4.7", 128, "\$165", "-15%", "Add to cart"),
        PersonalizationProduct("2", "Wireless over-ear headphones", "\$299", image("headphones"), "Sony", "4.8", 2140, actionText = "Add to cart"),
        PersonalizationProduct("3", "Everyday backpack 20 L", "\$89", image("backpack"), "Peak Design", "4.6", 412, "\$110", "-19%", "Add to cart"),
        PersonalizationProduct("4", "Trail running jacket", "\$175", image("jacket"), "Salomon", "4.5", 77, actionText = "Add to cart"),
        PersonalizationProduct("5", "Polarized sunglasses", "\$120", image("sunglasses"), "Oakley", "4.4", 305, "\$150", "-20%", "Add to cart"),
        PersonalizationProduct("6", "Insulated bottle 750 ml", "\$35", image("bottle"), "Hydro Flask", "4.9", 980, actionText = "Add to cart"),
        PersonalizationProduct("7", "GPS running watch", "\$449", image("watch"), "Garmin", "4.7", 1532, actionText = "Add to cart"),
        PersonalizationProduct("8", "Court sneakers", "\$95", image("sneakers"), "Adidas", "4.3", 64, "\$120", "-21%", "Add to cart")
    )
}
