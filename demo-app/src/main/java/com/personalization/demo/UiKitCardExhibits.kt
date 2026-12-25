package com.personalization.demo

import android.content.Context
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.compose.foundation.layout.padding
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.personalization.R as SdkR
import com.personalization.ui.PersonalizationTheme
import com.personalization.ui.components.PersonalizationAvatar
import com.personalization.ui.components.PersonalizationBadge
import com.personalization.ui.components.PersonalizationButton
import com.personalization.ui.components.PersonalizationCartBar
import com.personalization.ui.components.PersonalizationCartItem
import com.personalization.ui.components.PersonalizationCategoryCard
import com.personalization.ui.components.PersonalizationDots
import com.personalization.ui.components.PersonalizationHeartBadge
import com.personalization.ui.components.PersonalizationInputField
import com.personalization.ui.components.PersonalizationMessage
import com.personalization.ui.components.PersonalizationMessageDate
import com.personalization.ui.components.PersonalizationMessageGroup
import com.personalization.ui.components.PersonalizationOrderCard
import com.personalization.ui.components.PersonalizationOrderProduct
import com.personalization.ui.components.PersonalizationProductGallery
import com.personalization.ui.components.PersonalizationProductReview
import com.personalization.ui.components.PersonalizationProfileCard
import com.personalization.ui.components.PersonalizationRatingBars
import com.personalization.ui.components.PersonalizationRatingSummary
import com.personalization.ui.components.PersonalizationReviewPhotoViewer
import com.personalization.ui.components.PersonalizationReviewPhotos
import com.personalization.ui.components.PersonalizationReviewSection
import com.personalization.ui.components.PersonalizationReviewedProduct
import com.personalization.ui.components.PersonalizationSearchResultsTitle
import com.personalization.ui.components.PersonalizationUserReview

/** Exhibits of the cards, the product gallery and the reviews, and of the states the older components got with them. */

@Composable
private fun Group(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.h6,
        color = MaterialTheme.colors.onBackground,
        modifier = Modifier.padding(top = 8.dp)
    )
}

@Composable
internal fun CartAndOrdersExhibits() {
    Group("Cart and orders")
    Exhibit("Cart Item — favorite and selected, plain, quantity not available") { ctx ->
        ctx.onScreen(ctx.column(
            ctx.cartItem("sneakers", "Court sneakers", "\$95", "\$120") { isFavorite = true; quantity = 2 },
            ctx.cartItem("headphones", "Wireless over-ear headphones with active noise cancelling", "\$299", null) { isSelected = true },
            ctx.cartItem("jacket", "Trail running jacket", "\$175", "\$210") { quantityEnabled = false }
        ))
    }
    Exhibit("Cart Item — 288 wide: the quantity and the button on the second line") { ctx ->
        ctx.onScreen(FrameLayout(ctx).apply {
            addView(
                ctx.cartItem("bottle", "Insulated bottle 750 ml", "\$35", "\$40") { actionText = "Buy right now" },
                FrameLayout.LayoutParams(ctx.dp(288), ViewGroup.LayoutParams.WRAP_CONTENT)
            )
        })
    }
    Exhibit("Cart Item — without callbacks nothing but the product") { ctx ->
        ctx.onScreen(PersonalizationCartItem(ctx).apply {
            price = "\$89"
            name = "Everyday backpack 20 L"
            image.imageView.setImageBitmap(ctx.assetBitmap("uikit/backpack.jpg"))
        })
    }
    Exhibit("Cart Bar — dark in both themes; narrow") { ctx ->
        ctx.onScreen(ctx.column(
            ctx.cartBar("Check out"),
            FrameLayout(ctx).apply {
                addView(ctx.cartBar("Proceed to the order"), FrameLayout.LayoutParams(ctx.dp(300), ViewGroup.LayoutParams.WRAP_CONTENT))
            }
        ))
    }
    Exhibit("Order Product") { ctx ->
        ctx.onScreen(ctx.row(
            PersonalizationOrderProduct(ctx).apply {
                price = "\$95"
                quantityText = "2 pcs"
                image.imageView.setImageBitmap(ctx.assetBitmap("uikit/sneakers.jpg"))
            },
            PersonalizationOrderProduct(ctx).apply { price = "\$35" }
        ))
    }
    Exhibit("Order Card — statuses: neutral, info, success, warning, danger") { ctx ->
        val titles = listOf("Being packed", "Expected on 7 October", "Received on 30 September", "Cancelled on 3 September", "Lost")
        ctx.onScreen(ctx.column(
            *PersonalizationOrderCard.Status.values().mapIndexed { index, status ->
                ctx.orderCard(titles[index], status, if (index == 1) 1 else 4, withAction = index < 3)
            }.toTypedArray()
        ))
    }
    Exhibit("Category Card") { ctx ->
        val row = LinearLayout(ctx)
        listOf("sneakers" to "Shoes", "jacket" to "Outerwear and everything warm").forEachIndexed { index, (asset, title) ->
            row.addView(
                PersonalizationCategoryCard(ctx).apply {
                    this.title = title
                    image.imageView.setImageBitmap(ctx.assetBitmap("uikit/$asset.jpg"))
                    onClick = {}
                },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (index > 0) marginStart = ctx.dp(16) }
            )
        }
        row
    }
}

@Composable
internal fun MessageExhibits() {
    Group("Messages")
    Exhibit("Message Group — avatar views, unread numbers") { ctx ->
        ctx.onScreen(ctx.column(
            ctx.messageGroup("O", "Orders", "Changes of the statuses of orders and returns", 5, PersonalizationAvatar.AvatarView.INFO),
            ctx.messageGroup("S", "Sales", "New sales and discounts, new products and special offers for you", 120, PersonalizationAvatar.AvatarView.DANGER),
            ctx.messageGroup("B", "Bonuses", "Earned and spent", 0, PersonalizationAvatar.AvatarView.WARNING),
            ctx.messageGroup("N", "News", null, 1, PersonalizationAvatar.AvatarView.NEUTRAL)
        ))
    }
    Exhibit("Message") { ctx ->
        ctx.onScreen(ctx.column(
            PersonalizationMessageDate(ctx).apply { text = "20 December 2026" },
            PersonalizationMessage(ctx).apply { title = "Title"; text = "Message"; time = "Now" },
            PersonalizationMessage(ctx).apply {
                title = "Order No. 120 is delivered"
                text = "The courier left it at the door. Tell us if something is wrong: we will sort it out the same day, " +
                    "and the money comes back in a week."
                time = "11:25"
            },
            PersonalizationMessage(ctx).apply { text = "Without a title and a time" }
        ))
    }
}

@Composable
internal fun ProfileExhibits() {
    Group("Profile")
    Exhibit("Profile Card — initials with a pencil, an image without one") { ctx ->
        ctx.column(
            PersonalizationProfileCard(ctx).apply {
                avatar.initials = "UN"
                name = "User Name"
                details = "+1 (212) 123-45-67"
                onEdit = {}
            },
            PersonalizationProfileCard(ctx).apply {
                avatar.imageView.setImageBitmap(ctx.assetBitmap("uikit/watch.jpg"))
                name = "A customer with a rather long name"
            }
        )
    }
    Exhibit("Avatar — neutral, info, success, warning, danger") { ctx ->
        ctx.row(*PersonalizationAvatar.AvatarView.values().map { view ->
            PersonalizationAvatar(ctx).apply { initials = "AV"; avatarView = view }
        }.toTypedArray())
    }
}

@Composable
internal fun ProductGalleryExhibits() {
    Group("Product gallery")
    Exhibit("Product Gallery — badge, heart, bars") { ctx ->
        PersonalizationProductGallery(ctx).apply {
            images = listOf("headphones", "sneakers", "jacket", "backpack", "watch").map { "file:///android_asset/uikit/$it.jpg" }
            badgeText = "Sale 2+1"
            onFavoriteChange = {}
        }
    }
    Exhibit("Product Gallery — one image, success badge; no images") { ctx ->
        val row = LinearLayout(ctx)
        listOf(listOf("file:///android_asset/uikit/bottle.jpg"), emptyList()).forEachIndexed { index, list ->
            row.addView(
                PersonalizationProductGallery(ctx).apply {
                    images = list
                    if (index == 0) {
                        badgeText = "In stock"
                        badgeView = PersonalizationBadge.BadgeView.SUCCESS
                    }
                    isFavorite = index == 1
                    onFavoriteChange = {}
                },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (index > 0) marginStart = ctx.dp(16) }
            )
        }
        row
    }
    Exhibit("Heart Badge — MD and LG") { ctx ->
        ctx.row(*PersonalizationHeartBadge.Size.values().flatMap { size ->
            listOf(false, true).map { checked ->
                PersonalizationHeartBadge(ctx).apply { this.size = size; isChecked = checked; onChange = {} }
            }
        }.toTypedArray())
    }
    Exhibit("Dots — on a dark background") { ctx ->
        ctx.column(*PersonalizationDots.DotsView.values().map { view ->
            PersonalizationDots(ctx).apply { dotsView = view; count = 5; selectedIndex = 1; onDark = true }
        }.toTypedArray()).apply { setBackgroundColor(Color.BLACK) }
    }
}

@Composable
internal fun ReviewExhibits() {
    Group("Reviews")
    Exhibit("Rating Summary and Rating Bars") { ctx ->
        ctx.onScreen(ctx.column(
            PersonalizationRatingSummary(ctx).apply { value = "4.9"; rating = 4.9f; countText = "12 reviews" },
            PersonalizationRatingBars(ctx).apply { counts = listOf(11, 0, 1, 0, 0); onRowClick = {} }
        ))
    }
    Exhibit("Reviewed Product") { ctx ->
        PersonalizationReviewedProduct(ctx).apply {
            brand = "Sony"
            name = "Wireless over-ear headphones with active noise cancelling, 30 hours of work, black"
            image.imageView.setImageBitmap(ctx.assetBitmap("uikit/headphones.jpg"))
        }
    }
    Exhibit("Review Photos — empty, up to five, full, only to look at; tap one") { ctx ->
        ctx.onScreen(ctx.column(
            ctx.editablePhotos(emptyList()), ctx.editablePhotos(DemoPhotos.all.take(4)), ctx.editablePhotos(DemoPhotos.all.take(5)),
            PersonalizationReviewPhotos(ctx).apply {
                photos = DemoPhotos.all.take(3)
                onPhotoClick = { ctx.photoViewer(photos, it) {} }
            }
        ))
    }
    Exhibit("Input Field — many lines: empty, filled, danger, disabled") { ctx ->
        ctx.onScreen(ctx.column(
            ctx.multiline { label = "Pros"; placeholder = "What did you like?" },
            ctx.multiline { label = "Comment"; text = "A great product.\nReliable and good.\nI took it everywhere.\nAnd it still works." },
            ctx.multiline { label = "Cons"; text = "Too short"; danger = true; message = "At least ten letters" },
            ctx.multiline { label = "Cons"; text = "Cannot be changed"; isEnabled = false }
        ))
    }
    Exhibit("User Review — my own") { ctx ->
        ctx.onScreen(PersonalizationUserReview(ctx).apply {
            productBrand = "Sony"
            productName = "Wireless over-ear headphones with active noise cancelling, 30 hours of work, black"
            productImage.imageView.setImageBitmap(ctx.assetBitmap("uikit/headphones.jpg"))
            rating = 5f
            date = "19 September 2026"
            time = "10:35"
            recommendation = "I recommend this product"
            sections = DemoReviews.sections
            photos = DemoPhotos.all.take(3)
            onPhotoClick = { ctx.photoViewer(photos, it) {} }
        })
    }
    Exhibit("Product Review — of another customer") { ctx ->
        ctx.onScreen(PersonalizationProductReview(ctx).apply {
            avatar.initials = "UN"
            author = "Username"
            date = "25.09.2026 | 10:35"
            rating = 4f
            recommendation = "I recommend this product"
            sections = DemoReviews.sections
            photos = DemoPhotos.all.take(2)
            onPhotoClick = { ctx.photoViewer(photos, it) {} }
        }, padding = 0)
    }
}

/** States of the older components. */
@Composable
internal fun ButtonSizeExhibits() {
    Exhibit("Button — icon only: LG 48, MD 40, SM 32") { ctx ->
        ctx.column(*PersonalizationButton.ButtonView.values().map { view ->
            ctx.row(*PersonalizationButton.Size.values().flatMap { size ->
                listOf(false, true).map { round ->
                    ctx.button(null, size, view).apply { iconStart = SdkR.drawable.personalization_ic_pen_paper; rounded = round }
                }
            }.toTypedArray())
        }.toTypedArray())
    }
}

@Composable
internal fun CategoryTitleExhibit() {
    Exhibit("Title — a category: the arrow to subcategories; showed N products; tags") { ctx ->
        ctx.column(
            PersonalizationSearchResultsTitle(ctx).apply {
                text = "Subcategory"
                onSubcategories = {}
            },
            PersonalizationSearchResultsTitle(ctx).apply {
                text = "Subcategory"
                onSubcategories = {}
                setResults("showed", 0, "products")
            },
            PersonalizationSearchResultsTitle(ctx).apply {
                text = "Subcategory"
                onSubcategories = {}
                setResults("showed", 0, "products")
                setFilters(listOf("42-43", "Black", "50-500 USD").map { PersonalizationSearchResultsTitle.Filter(it) {} })
            }
        )
    }
}

// --- View factories -----------------------------------------------------------------------------

/** On the background of a screen: the cards are white or have none of their own. */
private fun Context.onScreen(view: View, padding: Int = 16): View = FrameLayout(this).apply {
    setBackgroundColor(PersonalizationTheme.color(context, SdkR.color.personalization_background_generic))
    setPadding(dp(padding), dp(padding), dp(padding), dp(padding))
    // The shadow of the last card goes into the padding.
    clipToPadding = false
    clipChildren = false
    addView(
        view,
        view.layoutParams ?: FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    )
}

private fun Context.cartItem(
    asset: String,
    title: String,
    cost: String,
    oldCost: String?,
    configure: PersonalizationCartItem.() -> Unit
) = PersonalizationCartItem(this).apply {
    name = title
    price = cost
    oldPrice = oldCost
    actionText = "Buy"
    image.imageView.setImageBitmap(context.assetBitmap("uikit/$asset.jpg"))
    onSelectedChange = {}
    onFavoriteChange = {}
    onRemove = {}
    onQuantityChange = {}
    onAction = {}
    onClick = {}
    configure()
}

private fun Context.cartBar(action: String) = PersonalizationCartBar(this).apply {
    caption = "5 items for"
    total = "8 450 ₽"
    oldTotal = "12 450 ₽"
    actionText = action
    onAction = {}
}

private fun Context.orderCard(text: String, status: PersonalizationOrderCard.Status, count: Int, withAction: Boolean) =
    PersonalizationOrderCard(this).apply {
        title = text
        delivery = if (count == 1) "Pickup point" else "Courier"
        this.status = status
        products = listOf("sneakers" to "\$95", "bottle" to "\$35", "watch" to "\$449", "sunglasses" to "\$120")
            .take(count)
            .mapIndexed { index, (asset, price) ->
                PersonalizationOrderCard.Product(price, "file:///android_asset/uikit/$asset.jpg", "${index + 1} pcs")
            }
        actionText = "Rate the products"
        if (withAction) onAction = {}
    }

private fun Context.messageGroup(letter: String, title: String, text: String?, unread: Int, view: PersonalizationAvatar.AvatarView) =
    PersonalizationMessageGroup(this).apply {
        avatar.initials = letter
        avatarView = view
        this.title = title
        details = text
        time = "Now"
        unreadCount = unread
        onClick = {}
    }

private fun Context.multiline(configure: PersonalizationInputField.() -> Unit) = PersonalizationInputField(this).apply {
    size = PersonalizationInputField.Size.MD
    type = PersonalizationInputField.Type.INPUT
    multiline = true
    configure()
}

/** The plus adds a photo of the demo, the corner removes one, a tap opens the viewer. */
private fun Context.editablePhotos(initial: List<String>): PersonalizationReviewPhotos =
    PersonalizationReviewPhotos(this).apply {
        photos = initial
        onAdd = { photos = photos + DemoPhotos.all[photos.size % DemoPhotos.all.size] }
        onRemove = { index -> photos = photos.filterIndexed { i, _ -> i != index } }
        onPhotoClick = { index -> photoViewer(photos, index) { photos = it } }
    }

private fun Context.photoViewer(photos: List<String>, index: Int, onPhotos: (List<String>) -> Unit) {
    PersonalizationReviewPhotoViewer(this).apply {
        this.photos = photos
        selectedIndex = index
        onRemove = { removed ->
            val rest = this.photos.filterIndexed { i, _ -> i != removed }
            this.photos = rest
            onPhotos(rest)
        }
        show()
    }
}

/** The demo's own pictures; the stub of the reviews shows them too. */
internal object DemoPhotos {
    val all = listOf("headphones", "sneakers", "jacket", "backpack", "watch", "bottle")
        .map { "file:///android_asset/uikit/$it.jpg" }
}

private object DemoReviews {
    val sections = listOf(
        PersonalizationReviewSection("Pros", "Light, loud and the battery lasts for a week of everyday use."),
        PersonalizationReviewSection("Cons", "None"),
        PersonalizationReviewSection("Comment", "I bought them for the office and now wear them everywhere. Worth every cent.")
    )
}
