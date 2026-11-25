package com.personalization.ui.components

import android.content.Context
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.personalization.R

/**
 * Галерея товара: картинки листаются, под ними точки.
 *
 * Источник: Figma Mobile SDK UI Kit, фрейм Product/Details (817:19561). Квадратные картинки во всю
 * ширину с радиусом Button LG, бейдж SM в 12 от левого и нижнего края, сердце LG в 12 от верхнего и
 * правого — они стоят на месте, пока картинки листаются; через 4 под картинкой [PersonalizationDots]
 * полосками. Одна картинка не листается и полосок не имеет, без картинок — плейсхолдер.
 */
class PersonalizationProductGallery @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    private val frame = SquareFrame(context)
    internal val pager = ViewPager2(context)
    private val placeholder = PersonalizationProductImage(context)
    private val badge = PersonalizationBadge(context)
    private val heart = PersonalizationHeartBadge(context)
    private val heartArea = FrameLayout(context)
    internal val dots = PersonalizationDots(context)
    private val pages = PagesAdapter()

    /** Адреса картинок: всё, что умеет загрузчик, — `https://`, `content://`, `file://`. */
    var images: List<String> = emptyList()
        set(value) {
            field = value.toList()
            pages.notifyDataSetChanged()
            applyImages()
        }

    /** Какая картинка показана. */
    var selectedIndex: Int = 0
        set(value) {
            field = value.coerceIn(0, (images.size - 1).coerceAtLeast(0))
            applyIndex()
        }

    /** Пользователь пролистнул до картинки. */
    var onIndexChange: ((Int) -> Unit)? = null

    /** Нажатие на картинку. */
    var onImageClick: ((Int) -> Unit)? = null
        set(value) {
            val toggled = (field == null) != (value == null)
            field = value
            if (toggled) pages.notifyDataSetChanged()
        }

    /** Загрузчик картинок; `null` — Glide из SDK. */
    var imageLoader: ((ImageView, String) -> Unit)? = null
        set(value) {
            field = value
            pages.notifyDataSetChanged()
        }

    /** Текст бейджа. `null` — без него. */
    var badgeText: CharSequence? = null
        set(value) {
            field = value
            badge.text = value
            badge.isVisible = !value.isNullOrEmpty()
        }

    var badgeView: PersonalizationBadge.BadgeView
        get() = badge.badgeView
        set(value) {
            badge.badgeView = value
        }

    /** В избранном ли товар; видно только с [onFavoriteChange]. */
    var isFavorite: Boolean
        get() = heart.isChecked
        set(value) {
            heart.isChecked = value
        }

    /** Нажатие на сердце: новое состояние, уже показанное. `null` — без сердца. */
    var onFavoriteChange: ((Boolean) -> Unit)? = null
        set(value) {
            field = value
            heart.onChange = value
            heartArea.isVisible = value != null
        }

    /** Подпись картинки для экранного чтеца: её место и сколько всего. */
    var photoDescription: ((index: Int, count: Int) -> CharSequence)? = null
        set(value) {
            field = value
            pages.notifyDataSetChanged()
        }

    init {
        orientation = VERTICAL
        frame.kitClip(R.dimen.personalization_radius_button_lg)
        val match = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        frame.addView(placeholder, match)
        pager.adapter = pages
        pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                // Своё перелистывание приходит сюда же — о нём хост знает.
                if (position == selectedIndex || position !in images.indices) return
                selectedIndex = position
                onIndexChange?.invoke(position)
            }
        })
        frame.addView(pager, FrameLayout.LayoutParams(match))

        val inset = kitDimen(R.dimen.personalization_spacing_lg)
        badge.size = PersonalizationBadge.Size.SM
        badge.badgeView = PersonalizationBadge.BadgeView.WARNING
        badge.isVisible = false
        frame.addView(badge, wrap(Gravity.BOTTOM or Gravity.START).apply {
            marginStart = inset
            marginEnd = inset
            bottomMargin = inset
        })
        // Область сердца 44 — своей рамкой: касание мимо него забрали бы листаемые картинки.
        heart.size = PersonalizationHeartBadge.Size.LG
        val touch = kitDp(HEART_TOUCH_DP)
        heartArea.isVisible = false
        heartArea.addView(heart, wrap(Gravity.CENTER))
        frame.addView(heartArea, FrameLayout.LayoutParams(touch, touch, Gravity.TOP or Gravity.END).apply {
            topMargin = inset - kitDp((HEART_TOUCH_DP - HEART_DP) / 2)
            marginEnd = topMargin
        })
        addView(frame, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        dots.dotsView = PersonalizationDots.DotsView.BAR
        dots.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        addView(dots, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = kitDimen(R.dimen.personalization_spacing_sm)
        })
        applyImages()
    }

    private fun wrap(gravity: Int) =
        FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, gravity)

    private fun applyImages() {
        placeholder.isVisible = images.isEmpty()
        pager.isVisible = images.isNotEmpty()
        pager.isUserInputEnabled = images.size > 1
        dots.isVisible = images.size > 1
        dots.count = images.size
        selectedIndex = selectedIndex
    }

    private fun applyIndex() {
        dots.selectedIndex = selectedIndex
        if (images.isNotEmpty() && pager.currentItem != selectedIndex) pager.setCurrentItem(selectedIndex, false)
    }

    private inner class PagesAdapter : RecyclerView.Adapter<PageHolder>() {

        override fun getItemCount(): Int = images.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageHolder =
            PageHolder(Page(parent.context).apply {
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            })

        override fun onBindViewHolder(holder: PageHolder, position: Int) {
            val page = holder.page
            page.contentDescription = photoDescription?.invoke(position, images.size)
                ?: resources.getString(R.string.personalization_ui_photo, position + 1, images.size)
            if (onImageClick == null) page.setOnClickListener(null) else page.setOnClickListener { onImageClick?.invoke(position) }
            page.isClickable = onImageClick != null
            page.image.imageView.setImageDrawable(null)
            page.image.imageView.kitLoad(images[position], imageLoader)
        }
    }

    private class PageHolder(val page: Page) : RecyclerView.ViewHolder(page)

    /** Страница: картинка кита, для чтеца — один элемент. */
    internal class Page(context: Context) : FrameLayout(context) {
        val image = PersonalizationProductImage(context)

        init {
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
            addView(image, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        }

        override fun getAccessibilityClassName(): CharSequence =
            if (isClickable) Button::class.java.name else ImageView::class.java.name
    }

    private companion object {
        const val HEART_DP = 32
        const val HEART_TOUCH_DP = 44
    }

    /** Высота равна ширине. */
    private class SquareFrame(context: Context) : FrameLayout(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val side = View.MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.EXACTLY)
            super.onMeasure(side, side)
        }
    }
}
