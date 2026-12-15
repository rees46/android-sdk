package com.personalization.demo.shop

import com.personalization.api.responses.product.Product
import com.personalization.ui.components.PersonalizationProduct

/**
 * API product → kit card. The kit's own mapper is internal to the SDK, so the demo keeps a small one
 * by the same rules:
 * - price — `price_formatted`, otherwise the number with the currency ([formatSum]);
 * - old price — whenever `oldprice` is greater than the price: `oldprice_formatted`, otherwise the
 *   number with the currency ([oldPriceText]);
 * - discount badge — only next to an old price and only for a positive number (`discount`, otherwise
 *   `discount_percent`): `discount_formatted` for `discount`, otherwise "N%", with exactly one "-";
 * - image — `picture` (resized copy), otherwise `image_url`; links — `deeplink_android` and `url`.
 */
internal fun Product.toCard(actionText: CharSequence? = ADD_TO_CART_TEXT): PersonalizationProduct {
    // Gson leaves null in fields the answer lacks, the non-null types notwithstanding.
    val productId: String? = id
    val title: String? = name
    val priceText: String? = priceFormatted
    val currencyText: String? = currency
    val brandName: String? = brand
    val pictureUrl: String? = picture
    val originalUrl: String? = imageUrl
    val pageUrl: String? = url
    val oldPriceText = oldPriceText(price, oldPrice, oldPriceFormatted, currencyText)
    val hasOldPrice = oldPriceText != null
    val ownDiscount = discount?.takeIf { it > 0 }
    val discountNumber = (ownDiscount ?: discountPercent?.takeIf { it > 0 })?.takeIf { hasOldPrice }
    val discountText = discountNumber?.let { number ->
        val formatted = discountFormatted?.takeIf { ownDiscount != null }
            ?.trimStart { it == '-' || it.isWhitespace() }
            ?.takeIf { it.isNotEmpty() }
        "-" + (formatted ?: "$number%")
    }
    return PersonalizationProduct(
        id = productId.orEmpty(),
        name = title.orEmpty(),
        price = priceText?.takeIf { it.isNotEmpty() }
            ?: formatSum(price, currencyText),
        imageUrl = pictureUrl?.takeIf { it.isNotEmpty() } ?: originalUrl?.takeIf { it.isNotEmpty() },
        brand = brandName?.takeIf { it.isNotEmpty() },
        oldPrice = oldPriceText,
        discount = discountText,
        actionText = actionText,
        url = pageUrl?.takeIf { it.isNotEmpty() },
        deeplink = deeplinkAndroid?.takeIf { it.isNotEmpty() }
    )
}
