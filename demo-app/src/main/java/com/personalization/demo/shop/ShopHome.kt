package com.personalization.demo.shop

import android.content.Context
import android.view.Gravity
import android.view.Menu
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.appcompat.widget.PopupMenu
import androidx.core.view.isVisible
import com.personalization.R as SdkR
import com.personalization.api.responses.search.Category
import com.personalization.demo.DEMO_POPUPS
import com.personalization.demo.STORIES_API_V3_DOMAIN
import com.personalization.demo.demoShareUrl
import com.personalization.demo.showPopupById
import com.personalization.ui.PersonalizationTheme
import com.personalization.ui.components.PersonalizationSuggestionRow
import com.personalization.ui.components.PersonalizationTitle
import com.personalization.ui.popups.PersonalizationBannerGroupView
import com.personalization.ui.widgets.PersonalizationRecommenderBlock
import com.personalization.ui.widgets.PersonalizationStories

/**
 * Shop home, under the Header: the search row — the shop's search field across the width and the round
 * popup button at its end, 8 apart — then the shop's banners ([banners]), the stories bar, the recommender
 * block and the shop's top-level categories, a group of rows on the card surface under the same kit title
 * the recommender block has.
 *
 * A tap on the field puts the page in the search mode ([ShopSearchBar]): the field focuses in place, its
 * panel opens under it, the popup button and the rest of the page are out of the way until "Cancel" or
 * back. The Header stays.
 *
 * Rhythm: page edges 16; search row → the first section 12, then 24 between the sections, 32 at the bottom.
 * Without banners the first section is the stories: the group takes its gap along when it hides. The
 * stories bar runs edge to edge and keeps its own 16 at the sides, so the covers line up with the rest
 * of the page.
 */
internal class ShopHome(private val shop: DemoShop) : ShopScreen {

    private val context: Context = shop.context
    private val sections = LinearLayout(context)
    private val categoriesSection = LinearLayout(context)
    private val categories = LinearLayout(context)
    private val categoriesStatus = ShopStatus(context)
    private val page = LinearLayout(context)
    private val searchRow = LinearLayout(context)
    private lateinit var popupButton: View
    private val search = ShopSearchBar(shop, page) { searching ->
        popupButton.isVisible = !searching
        sections.isVisible = !searching
    }
    private var request = 0

    override val view: View = ScrollView(context).apply {
        isFillViewport = true
        setBackgroundColor(context.pageBackground())
    }

    init {
        val edge = context.spacing(SdkR.dimen.personalization_spacing_padding_x)
        val sectionGap = context.spacing(SdkR.dimen.personalization_spacing_xl3)
        page.orientation = LinearLayout.VERTICAL
        sections.orientation = LinearLayout.VERTICAL

        page.addView(searchRow(), block(edge))
        val firstGap = context.spacing(SdkR.dimen.personalization_spacing_lg)
        // An empty group is GONE, and LinearLayout skips the margins of a GONE child: the gap to the stories,
        // 24 with their own 12, is there only with the banners.
        sections.addView(banners(), block(edge, top = firstGap).apply { bottomMargin = sectionGap - firstGap })
        sections.addView(stories(), block(0, top = firstGap))
        // The block has padding 16 of its own: no side margins, and 16 less of the gaps around it.
        val blockPadding = context.spacing(SdkR.dimen.personalization_spacing_xl)
        sections.addView(recommenderBlock(), block(0, top = sectionGap - blockPadding))
        sections.addView(categoriesSection(), block(edge, top = sectionGap - blockPadding))
        page.addView(sections, block(0))
        (view as ScrollView).addView(page, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // The Header above takes the status bar and the gap of 8 under it.
        val bottom = context.spacing(SdkR.dimen.personalization_spacing_xl4)
        view.onSystemBars { _, barBottom -> page.setPadding(0, 0, 0, barBottom + bottom) }
        // The field shows at rest without the focus: a focused field is an open panel.
        page.requestFocus()
        loadCategories()
    }

    override fun onBack(): Boolean = search.onBack()

    /** The Header's cart over the search mode: the search closes (keyboard down) before the cart opens. */
    override fun onCovered() {
        search.onBack()
    }

    /**
     * The search field across the width, unfocused, and the round button of a popup of the shop shown by
     * hand ([showPopup]) at its end, 8 apart, centred on the field's line.
     */
    private fun searchRow(): View {
        searchRow.orientation = LinearLayout.HORIZONTAL
        searchRow.gravity = Gravity.CENTER_VERTICAL
        searchRow.addView(search.field, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        popupButton = context.circleButton(
            SdkR.drawable.personalization_ic_rosette, SdkR.color.personalization_background_card, "Show popup"
        ) { showPopup(popupButton) }
        searchRow.addView(popupButton, LinearLayout.LayoutParams(popupButton.layoutParams).apply {
            marginStart = context.spacing(SdkR.dimen.personalization_spacing_md)
        })
        return searchRow
    }

    /** The menu of the demo's popups at [anchor]; the picked one is shown by hand, whatever its trigger. */
    private fun showPopup(anchor: View) {
        PopupMenu(context, anchor).apply {
            DEMO_POPUPS.entries.forEachIndexed { index, (id, title) -> menu.add(Menu.NONE, id, index, title) }
            val byId = menu.add(Menu.NONE, Menu.NONE, DEMO_POPUPS.size, "Show by ID…")
            setOnMenuItemClickListener { item ->
                if (item == byId) showPopupById(context, shop.sdk.popups::show) else shop.sdk.popups.show(item.itemId)
                true
            }
        }.show()
    }

    /**
     * The shop's banner group [SHOP_BANNER_GROUP_CODE]: popups v3 as a part of the page, a card of the page's
     * width by their own design. The kit picks, draws and tracks them and handles the taps; with nothing to
     * show the group is not on the page.
     */
    private fun banners(): View = PersonalizationBannerGroupView(context).apply {
        shopId = shop.shopId
        code = SHOP_BANNER_GROUP_CODE
    }

    /**
     * The stories block the demo uses everywhere, on API v3 with "Share": the shared link carries the
     * demo scheme, so it opens the demo (see the stories links of the manifest). A product tapped in a
     * story opens its page here. The bar keeps its side padding only: the page sets the gaps above and
     * below it.
     */
    private fun stories(): View = PersonalizationStories(context).apply {
        shopId = shop.shopId
        code = shop.storiesCode
        apiV3Domain = STORIES_API_V3_DOMAIN
        shareUrlTransform = ::demoShareUrl
        onClickListener = shop.storiesClicks
        promoCopiedText = "Code copied"
        val edge = context.spacing(SdkR.dimen.personalization_spacing_padding_x)
        bar.setPadding(edge, 0, edge, 0)
    }

    private fun recommenderBlock(): View = PersonalizationRecommenderBlock(context).apply {
        shopId = shop.shopId
        code = SHOP_BLOCK_CODE
        actionText = ADD_TO_CART_TEXT
        onProductClick = { product -> shop.open(ShopRoute.Product(product.id)) }
        onProductAction = { product -> shop.addToCart(this, product, code) }
        followFavorites(shop.favorites)
    }

    /**
     * "Categories": the kit title, under it the group — the card surface with the card radius, rows
     * split by subtle lines — or, while it loads or after a failure, the loader or the error with Retry.
     * With no categories the section is not shown at all.
     */
    private fun categoriesSection(): View {
        categoriesSection.orientation = LinearLayout.VERTICAL
        categoriesSection.addView(PersonalizationTitle(context).apply { text = "Categories" }, block(0))
        val radius = PersonalizationTheme.radius(context, SdkR.dimen.personalization_radius_card)
        categories.orientation = LinearLayout.VERTICAL
        categories.background = context.surface(SdkR.color.personalization_background_card, radius, radius, radius, radius)
        // The rows' ripples stay inside the rounded corners.
        categories.clipToOutline = true
        categories.isVisible = false
        categoriesSection.addView(categories, block(0, top = context.spacing(SdkR.dimen.personalization_spacing_lg)))
        categoriesSection.addView(categoriesStatus, block(0))
        return categoriesSection
    }

    /** Top-level categories (no parent) out of the `categories` facet of the products listing. */
    private fun loadCategories() {
        val seq = ++request
        categoriesSection.isVisible = true
        categories.isVisible = false
        categoriesStatus.loading()
        shop.sdk.productsManager.getProductsList(
            limit = 1,
            onSuccess = { response -> onMain { if (seq == request) showCategories(response.categories) } },
            onError = { _, _ -> onMain { if (seq == request) categoriesStatus.failed(::loadCategories) } }
        )
    }

    private fun showCategories(all: List<Category>?) {
        categoriesStatus.hide()
        categories.removeAllViews()
        val edge = context.spacing(SdkR.dimen.personalization_spacing_padding_x)
        val vertical = context.spacing(SdkR.dimen.personalization_spacing_lg)
        all.orEmpty().forEach { category ->
            // Gson leaves null in missing fields, the non-null types notwithstanding.
            val id: String? = category.id
            val name: String? = category.name
            val parent: String? = category.parent
            if (id.isNullOrEmpty() || !parent.isNullOrEmpty()) return@forEach
            if (categories.childCount > 0) categories.addView(divider(), dividerParams())
            categories.addView(PersonalizationSuggestionRow(context).apply {
                kind = PersonalizationSuggestionRow.Kind.CATEGORY
                title = name ?: id
                minimumHeight = context.dp(ROW_MIN_HEIGHT_DP)
                setPadding(edge, vertical, vertical, vertical)
                setSelectableBackground()
                setOnClickListener { shop.open(ShopRoute.Category(id, name ?: id)) }
            }, block(0))
        }
        categories.isVisible = categories.childCount > 0
        categoriesSection.isVisible = categories.isVisible
    }

    private fun divider(): View = View(context).apply {
        setBackgroundColor(PersonalizationTheme.color(context, SdkR.color.personalization_line_generic_subtle))
    }

    private fun dividerParams(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, context.dp(1))

    /** Full width less [sides] on both sides, [top] above. */
    private fun block(sides: Int, top: Int = 0): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginStart = sides
            marginEnd = sides
            topMargin = top
        }
}
