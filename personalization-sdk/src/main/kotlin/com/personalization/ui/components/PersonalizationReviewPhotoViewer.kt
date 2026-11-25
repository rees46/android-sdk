package com.personalization.ui.components

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.appcompat.widget.AppCompatImageView
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.personalization.R
import com.personalization.ui.widgets.findLifecycleOwner

/**
 * Просмотр фото отзыва на весь экран.
 *
 * Источник: Figma Mobile SDK UI Kit, фрейм Card/Review/Preview uploaded photo (730:11980). Фон
 * Brand/Black в обеих темах, значки статус-бара светлые. Фото листаются и вписаны по ширине в место
 * между верхним отступом безопасной зоны и нижним блоком; «назад» — в 16 от левого края и в 16 под
 * безопасной зоной. Нижний блок 144 над полем 64 (или безопасной зоной, если она больше): полоски и
 * через 32 кнопка удаления — только с [onRemove]. Одно фото — без полосок.
 *
 * Удалённое фото из списка убирает хост: он ставит новый [photos], пустой список закрывает просмотр.
 * Показ — [show]; системное «назад» закрывает.
 */
class PersonalizationReviewPhotoViewer(
    context: Context
) : Dialog(StorySupport.darkContext(context), android.R.style.Theme_Translucent_NoTitleBar) {

    private val hostContext = context
    private val root = FrameLayout(getContext())
    internal val pager = ViewPager2(getContext())
    private val backButton = PersonalizationButton(getContext())
    internal val bottom = LinearLayout(getContext())
    internal val dots = PersonalizationDots(getContext())
    private val removeButton = PersonalizationButton(getContext())
    private val pages = PagesAdapter()
    private var insets: Insets = Insets.NONE

    /** Адреса фото: всё, что умеет загрузчик, — `https://`, `content://`, `file://`. */
    var photos: List<String> = emptyList()
        set(value) {
            field = value.toList()
            pages.notifyDataSetChanged()
            applyPhotos()
            if (field.isEmpty() && isShowing) dismiss()
        }

    /** Какое фото показано. */
    var selectedIndex: Int = 0
        set(value) {
            field = value.coerceIn(0, (photos.size - 1).coerceAtLeast(0))
            applyIndex()
        }

    /** Пользователь пролистнул до фото. */
    var onIndexChange: ((Int) -> Unit)? = null

    /** Удаление показанного фото: его место. `null` — без кнопки. */
    var onRemove: ((Int) -> Unit)? = null
        set(value) {
            field = value
            removeButton.isVisible = value != null
        }

    /** Просмотр закрыт — кнопкой, системным «назад» или пустым списком. */
    var onClose: (() -> Unit)? = null

    /** Загрузчик картинок; `null` — Glide из SDK. */
    var imageLoader: ((ImageView, String) -> Unit)? = null
        set(value) {
            field = value
            pages.notifyDataSetChanged()
        }

    /** Подпись фото для экранного чтеца: его место и сколько всего. */
    var photoDescription: ((index: Int, count: Int) -> CharSequence)? = null
        set(value) {
            field = value
            pages.notifyDataSetChanged()
        }

    /** Экран хоста закрыли — просмотр над ним больше не нужен. */
    private val hostObserver = LifecycleEventObserver { _, event ->
        if (event == Lifecycle.Event.ON_DESTROY) dismiss()
    }

    init {
        root.setBackgroundColor(root.kitColor(R.color.personalization_brand_black))
        val match = ViewGroup.LayoutParams.MATCH_PARENT
        pager.adapter = pages
        pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                if (position == selectedIndex || position !in photos.indices) return
                selectedIndex = position
                onIndexChange?.invoke(position)
            }
        })
        root.addView(pager, FrameLayout.LayoutParams(match, match))

        backButton.size = PersonalizationButton.Size.MD
        backButton.buttonView = PersonalizationButton.ButtonView.SECONDARY
        backButton.onDark = true
        backButton.iconStart = R.drawable.personalization_ic_angle_large_left
        backButton.contentDescription = root.resources.getString(R.string.personalization_ui_back)
        backButton.setOnClickListener { dismiss() }
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        root.addView(backButton, FrameLayout.LayoutParams(wrap, wrap, Gravity.TOP or Gravity.START))

        bottom.orientation = LinearLayout.VERTICAL
        bottom.gravity = Gravity.CENTER
        dots.onDark = true
        dots.dotsView = PersonalizationDots.DotsView.BAR
        dots.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        bottom.addView(dots, LinearLayout.LayoutParams(wrap, wrap))
        removeButton.size = PersonalizationButton.Size.MD
        removeButton.danger = true
        removeButton.iconStart = R.drawable.personalization_ic_trash_can_alt
        removeButton.contentDescription = root.resources.getString(R.string.personalization_ui_remove)
        removeButton.isVisible = false
        removeButton.setOnClickListener { if (photos.isNotEmpty()) onRemove?.invoke(selectedIndex) }
        bottom.addView(removeButton, LinearLayout.LayoutParams(wrap, wrap))
        // Нажатия мимо кнопок блока не листают фото под ним.
        bottom.isClickable = true
        root.addView(bottom, FrameLayout.LayoutParams(match, root.kitDp(BOTTOM_DP), Gravity.BOTTOM))

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, windowInsets ->
            insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            applyInsets()
            WindowInsetsCompat.CONSUMED
        }
        applyInsets()
        applyPhotos()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window?.let { window ->
            window.setBackgroundDrawable(ColorDrawable(Color.BLACK))
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            WindowCompat.setDecorFitsSystemWindows(window, false)
            window.statusBarColor = Color.TRANSPARENT
            window.navigationBarColor = Color.TRANSPARENT
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                window.attributes = window.attributes.apply {
                    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = false
                isAppearanceLightNavigationBars = false
            }
        }
        setContentView(root)
    }

    override fun onStart() {
        super.onStart()
        hostContext.findLifecycleOwner()?.lifecycle?.addObserver(hostObserver)
        if (photos.isEmpty()) root.post { if (photos.isEmpty()) dismiss() }
    }

    override fun dismiss() {
        val shown = isShowing
        hostContext.findLifecycleOwner()?.lifecycle?.removeObserver(hostObserver)
        super.dismiss()
        if (shown) onClose?.invoke()
    }

    /** Фото — между безопасной зоной сверху и нижним блоком; блок — над полем 64 или над безопасной зоной. */
    private fun applyInsets() {
        val edge = root.kitDimen(R.dimen.personalization_spacing_xl)
        val below = maxOf(root.kitDp(BOTTOM_SPACE_DP), insets.bottom)
        (backButton.layoutParams as FrameLayout.LayoutParams).apply {
            topMargin = insets.top + edge
            leftMargin = insets.left + edge
            rightMargin = insets.right + edge
        }
        (bottom.layoutParams as FrameLayout.LayoutParams).bottomMargin = below
        (pager.layoutParams as FrameLayout.LayoutParams).apply {
            topMargin = insets.top
            bottomMargin = below + root.kitDp(BOTTOM_DP)
            leftMargin = insets.left
            rightMargin = insets.right
        }
        root.requestLayout()
    }

    private fun applyPhotos() {
        pager.isUserInputEnabled = photos.size > 1
        dots.isVisible = photos.size > 1
        dots.count = photos.size
        selectedIndex = selectedIndex
        (removeButton.layoutParams as LinearLayout.LayoutParams).topMargin =
            if (photos.size > 1) root.kitDimen(R.dimen.personalization_spacing_xl4) else 0
        removeButton.requestLayout()
    }

    private fun applyIndex() {
        dots.selectedIndex = selectedIndex
        if (photos.isNotEmpty() && pager.currentItem != selectedIndex) pager.setCurrentItem(selectedIndex, false)
    }

    private inner class PagesAdapter : RecyclerView.Adapter<PageHolder>() {

        override fun getItemCount(): Int = photos.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageHolder =
            PageHolder(AppCompatImageView(parent.context).apply {
                // Вписано целиком: горизонтальное и квадратное фото — по ширине, высокое — по высоте места.
                scaleType = ImageView.ScaleType.FIT_CENTER
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            })

        override fun onBindViewHolder(holder: PageHolder, position: Int) {
            holder.image.contentDescription = photoDescription?.invoke(position, photos.size)
                ?: root.resources.getString(R.string.personalization_ui_photo, position + 1, photos.size)
            holder.image.setImageDrawable(null)
            holder.image.kitLoad(photos[position], imageLoader)
        }
    }

    private class PageHolder(val image: AppCompatImageView) : RecyclerView.ViewHolder(image)

    private companion object {
        const val BOTTOM_DP = 144
        const val BOTTOM_SPACE_DP = 64
    }
}
