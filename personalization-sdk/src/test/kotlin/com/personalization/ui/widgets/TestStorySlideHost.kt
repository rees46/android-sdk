package com.personalization.ui.widgets

import android.widget.ImageView
import androidx.core.graphics.Insets
import com.bumptech.glide.load.resource.gif.GifDrawable
import com.personalization.Product
import com.personalization.stories.models.elements.ButtonElement

/** A slide host for the tests of one slide: records images, does nothing else. */
internal open class TestStorySlideHost(override var v3: Boolean = true) : StorySlideHost {
    override val texts = StoriesTexts("Promo code", "Copied", "More info", "Used products", "Hide products", "Retry", "Close", "Sound on", "Sound off", "Share")
    override val muted = true
    override var sheetOpen = false
    override val insets: Insets = Insets.NONE
    val images = mutableListOf<String>()
    val buttons = mutableListOf<String>()

    override fun loadImage(view: ImageView, url: String, onReady: (() -> Unit)?, onFailed: (() -> Unit)?) {
        images += url
    }

    override fun loadSlideImage(view: ImageView, url: String, onAnimation: (Long?, GifDrawable) -> Unit, onReady: () -> Unit, onFailed: () -> Unit) {
        images += url
    }

    override fun onTap(x: Float, width: Int, rtl: Boolean) = Unit
    override fun onHold(hold: Boolean) = Unit
    override fun onOutsideSheetTap() = Unit
    override fun onSheet(open: Boolean) = Unit
    override fun onButton(button: ButtonElement, product: Product?) {
        buttons += button.title
    }
    override fun onProduct(product: Product) = Unit
    override fun onCarouselProduct(product: Product) = Unit
    override fun onPromoCopied() = Unit
    override fun onSoundToggle() = Unit
    override fun onRetry(view: StorySlideView) = Unit
    override fun onClose() = Unit
    override fun onShare(url: String) = Unit
}
