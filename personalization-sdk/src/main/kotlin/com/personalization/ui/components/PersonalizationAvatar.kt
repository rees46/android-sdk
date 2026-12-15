package com.personalization.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Outline
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.appcompat.widget.AppCompatImageView
import androidx.core.view.isInvisible
import com.personalization.R
import com.personalization.ui.PersonalizationTheme

/**
 * Аватар: картинка или инициалы.
 *
 * Источник: Figma Mobile SDK UI Kit, фрейм Avatar (688:8058). 80, 60 или 40 с радиусом 12, 10
 * или 8; инициалы 30/40, 24/36 или 18/28 Emphasized Text/Secondary на Semantic/Neutral Subtle
 * или другом Semantic/… Subtle ([avatarView]).
 *
 * Картинку компонент не грузит: её кладёт хост в [imageView] своим загрузчиком. Она заполняет
 * аватар с обрезкой; пока её нет или загрузка не удалась, видны инициалы.
 */
class PersonalizationAvatar @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    enum class Size(
        internal val sideDp: Int,
        internal val radiusRes: Int,
        internal val textSizeSp: Int,
        internal val lineHeightSp: Int
    ) {
        LG(80, R.dimen.personalization_radius_button_lg, 30, 40),
        MD(60, R.dimen.personalization_radius_button_md, 24, 36),
        SM(40, R.dimen.personalization_radius_button_sm, 18, 28)
    }

    /** Подложка под инициалами. */
    enum class AvatarView(internal val colorRes: Int) {
        NEUTRAL(R.color.personalization_semantic_neutral_subtle),
        INFO(R.color.personalization_semantic_info_subtle),
        SUCCESS(R.color.personalization_semantic_success_subtle),
        WARNING(R.color.personalization_semantic_warning_subtle),
        DANGER(R.color.personalization_semantic_danger_subtle)
    }

    private val initialsView = PersonalizationTextView(context)

    /** Сюда хост загружает изображение. */
    val imageView: ImageView = AvatarImage(context)

    var size: Size = Size.MD
        set(value) {
            field = value
            applySize()
        }

    var avatarView: AvatarView = AvatarView.NEUTRAL
        set(value) {
            field = value
            applySize()
        }

    /** Буквы вместо картинки, например «AV». */
    var initials: CharSequence?
        get() = initialsView.text
        set(value) {
            initialsView.text = value
        }

    init {
        initialsView.gravity = Gravity.CENTER
        initialsView.maxLines = 1
        initialsView.kitTextColor(R.color.personalization_text_secondary)
        addView(initialsView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        imageView.scaleType = ImageView.ScaleType.CENTER_CROP
        imageView.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        addView(imageView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        clipToOutline = true
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                val radius = PersonalizationTheme.radius(context, size.radiusRes)
                outline.setRoundRect(0, 0, view.width, view.height, radius)
            }
        }
        applySize()
    }

    private fun applySize() {
        background = kitRounded(context, avatarView.colorRes, size.radiusRes)
        initialsView.kitText(size.textSizeSp, size.lineHeightSp, emphasized = true)
        invalidateOutline()
        requestLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val side = kitDp(size.sideDp)
        super.onMeasure(
            MeasureSpec.makeMeasureSpec(resolveSize(side, widthMeasureSpec), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(resolveSize(side, heightMeasureSpec), MeasureSpec.EXACTLY)
        )
    }

    /** Картинка, которая прячет инициалы, когда есть что показать: в прозрачных местах они бы просвечивали. */
    @SuppressLint("ViewConstructor")
    private inner class AvatarImage(context: Context) : AppCompatImageView(context) {

        override fun setImageDrawable(drawable: Drawable?) {
            super.setImageDrawable(drawable)
            hideInitials()
        }

        override fun setImageURI(uri: Uri?) {
            super.setImageURI(uri)
            hideInitials()
        }

        private fun hideInitials() {
            val image = drawable
            initialsView.isInvisible = image != null && (image as? BitmapDrawable)?.let { it.bitmap != null } != false
        }
    }
}
