package com.personalization.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.appcompat.widget.AppCompatImageView
import com.personalization.R
import com.personalization.ui.PersonalizationTheme

/**
 * Фото отзыва.
 *
 * Источник: Figma Mobile SDK UI Kit, фреймы Card/Review/Uploaded photos (730:11446) и Image/Uploaded
 * photo preview (730:11226). Плитки 60 с радиусом Button SM и рамкой 1 Line/Generic Subtle внутрь,
 * зазор 8; не влезают — прокручиваются вбок.
 *
 * С [onRemove] у плитки в углу корзина Semantic/Danger на плашке 18 Brand/Background: сама плитка
 * открывает фото, угол 28x28 удаляет. С [onAdd], пока фото меньше [maxPhotos], последняя плитка —
 * пустая с плюсом.
 */
class PersonalizationReviewPhotos @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : HorizontalScrollView(context, attrs, defStyleAttr) {

    private val row = LinearLayout(context)

    /** Адреса фото: всё, что умеет загрузчик, — `https://`, `content://`, `file://`. */
    var photos: List<String> = emptyList()
        set(value) {
            field = value.toList()
            rebuild()
        }

    /** Сколько фото можно добавить. */
    var maxPhotos: Int = DEFAULT_MAX
        set(value) {
            field = value
            rebuild()
        }

    /** Загрузчик картинок; `null` — Glide из SDK. */
    var imageLoader: ((ImageView, String) -> Unit)? = null
        set(value) {
            field = value
            if (photos.isNotEmpty()) rebuild()
        }

    /** Нажатие на фото: его место. */
    var onPhotoClick: ((Int) -> Unit)? = null
        set(value) {
            field = value
            tiles().forEach { it.isOpenable = value != null }
        }

    /** Удаление фото: его место; новый список даёт хост. `null` — без корзины. */
    var onRemove: ((Int) -> Unit)? = null
        set(value) {
            val toggled = (field == null) != (value == null)
            field = value
            if (toggled) rebuild()
        }

    /** Нажатие на плюс. `null` — без него. */
    var onAdd: (() -> Unit)? = null
        set(value) {
            val toggled = (field == null) != (value == null)
            field = value
            if (toggled) rebuild()
        }

    /** Подпись фото для экранного чтеца: его место и сколько всего. */
    var photoDescription: ((index: Int, count: Int) -> CharSequence)? = null
        set(value) {
            field = value
            rebuild()
        }

    init {
        isHorizontalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        row.orientation = LinearLayout.HORIZONTAL
        addView(row)
        rebuild()
    }

    /** Неактивный: плитки, корзины и плюс не нажимаются, ряд приглушён; вбок он прокручивается. */
    override fun setEnabled(enabled: Boolean) {
        super.setEnabled(enabled)
        row.alpha = if (enabled) 1f else kitDisabledOpacity()
        applyEnabled()
    }

    private fun applyEnabled() {
        for (index in 0 until row.childCount) {
            val tile = row.getChildAt(index)
            tile.isEnabled = isEnabled
            if (tile is PhotoTile) (0 until tile.childCount).forEach { tile.getChildAt(it).isEnabled = isEnabled }
        }
    }

    private fun rebuild() {
        row.removeAllViews()
        photos.forEachIndexed { index, photo ->
            val tile = PhotoTile(context).apply {
                val description = photoDescription?.invoke(index, photos.size)
                    ?: resources.getString(R.string.personalization_ui_photo, index + 1, photos.size)
                image.imageView.kitLoad(photo, imageLoader)
                onOpen = { onPhotoClick?.invoke(index) }
                isOpenable = onPhotoClick != null
                contentDescription = description
                if (onRemove != null) addRemove(description) { onRemove?.invoke(index) }
            }
            add(tile)
        }
        if (onAdd != null && photos.size < maxPhotos) add(addTile())
        applyEnabled()
    }

    private fun add(view: View) {
        val side = kitDp(TILE_DP)
        row.addView(view, LinearLayout.LayoutParams(side, side).apply {
            if (row.childCount > 0) marginStart = kitDimen(R.dimen.personalization_spacing_md)
        })
    }

    private fun addTile(): View = AppCompatImageView(context).apply {
        val padding = (kitDp(TILE_DP) - kitDp(PLUS_DP)) / 2
        setPadding(padding, padding, padding, padding)
        scaleType = ImageView.ScaleType.FIT_CENTER
        kitIcon(R.drawable.personalization_ic_plus_large, R.color.personalization_text_hint)
        foreground = border()
        contentDescription = resources.getString(R.string.personalization_ui_add_photo)
        kitRole(Button::class.java)
        setOnClickListener { onAdd?.invoke() }
    }

    private fun tiles(): List<PhotoTile> = (0 until row.childCount).mapNotNull { row.getChildAt(it) as? PhotoTile }

    /** Плитка с фото: нажимается сама, а её угол — отдельно. */
    @SuppressLint("ViewConstructor")
    internal class PhotoTile(context: Context) : FrameLayout(context) {
        val image = PersonalizationProductImage(context)
        var onOpen: (() -> Unit)? = null

        var isOpenable: Boolean = false
            set(value) {
                field = value
                if (value) setOnClickListener { onOpen?.invoke() } else setOnClickListener(null)
                isClickable = value
            }

        init {
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
            kitClip(R.dimen.personalization_radius_button_sm)
            foreground = border()
            image.kitClip(R.dimen.personalization_radius_button_sm)
            addView(image, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        }

        override fun getAccessibilityClassName(): CharSequence =
            if (isClickable) Button::class.java.name else ImageView::class.java.name

        fun addRemove(photo: CharSequence, onClick: () -> Unit) {
            val radius = kitDimen(R.dimen.personalization_radius_md).toFloat()
            val inner = kitDimen(R.dimen.personalization_spacing_xs)
            val rtl = context.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
            val icon = AppCompatImageView(context).apply {
                // Иконка 16 прижата к углу плитки: поле 2 — снизу и со стороны фото.
                setPaddingRelative(inner, 0, 0, inner)
                kitIcon(R.drawable.personalization_ic_trash_can_alt_fill, R.color.personalization_semantic_danger)
                background = GradientDrawable().apply {
                    cornerRadii = if (rtl) {
                        floatArrayOf(0f, 0f, 0f, 0f, radius, radius, 0f, 0f)
                    } else {
                        floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, radius, radius)
                    }
                    setColor(kitColor(R.color.personalization_brand_background))
                }
                importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            val corner = FrameLayout(context).apply {
                addView(icon, LayoutParams(kitDp(PLATE_DP), kitDp(PLATE_DP), Gravity.TOP or Gravity.END))
                contentDescription = "${resources.getString(R.string.personalization_ui_remove)}, $photo"
                kitRole(Button::class.java)
                setOnClickListener { onClick() }
            }
            addView(corner, LayoutParams(kitDp(CORNER_DP), kitDp(CORNER_DP), Gravity.TOP or Gravity.END))
        }
    }

    private companion object {
        const val TILE_DP = 60
        const val PLUS_DP = 24
        const val PLATE_DP = 18

        /** Меньше половины плитки: нажатие в её середину открывает фото, а не удаляет. */
        const val CORNER_DP = 28
        const val DEFAULT_MAX = 5

        fun View.border() = GradientDrawable().apply {
            cornerRadius = PersonalizationTheme.radius(context, R.dimen.personalization_radius_button_sm)
            setStroke(kitDp(1), kitColor(R.color.personalization_line_generic_subtle))
        }
    }
}
