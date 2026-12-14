package com.personalization.ui.widgets

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.MotionEvent
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.appcompat.widget.AppCompatImageView
import androidx.core.graphics.PathParser
import com.personalization.R

/**
 * Значок кнопки плеера (DEV-4937) — те же контуры 24×24, что у веб-SDK: обычная кнопка — контур,
 * нажатая — заливка. Рисуется долей [fraction] меньшей стороны своих границ, по центру.
 */
internal class StoryActionIcon(
    action: StoryAction,
    color: Int,
    filled: Boolean,
    private val fraction: Float = 1f
) : Drawable() {

    var color: Int = color
        set(value) {
            field = value
            invalidateSelf()
        }

    var filled: Boolean = filled
        set(value) {
            field = value
            invalidateSelf()
        }

    private val path: Path = PathParser.createPathFromPathData(PATHS.getValue(action))
    private val scaled = Path()
    private val matrix = Matrix()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }

    override fun draw(canvas: Canvas) {
        val size = minOf(bounds.width(), bounds.height()) * fraction
        if (size <= 0f) return
        val scale = size / VIEWPORT
        matrix.setScale(scale, scale)
        matrix.postTranslate(bounds.exactCenterX() - size / 2f, bounds.exactCenterY() - size / 2f)
        path.transform(matrix, scaled)
        paint.color = color
        paint.style = if (filled) Paint.Style.FILL_AND_STROKE else Paint.Style.STROKE
        paint.strokeWidth = STROKE * scale
        canvas.drawPath(scaled, paint)
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    private companion object {
        const val VIEWPORT = 24f
        const val STROKE = 1.8f

        /** Контуры `stories-actions` веб-SDK. */
        val PATHS = mapOf(
            StoryAction.LIKE to "M12 21s-7.5-4.6-9.6-9.1C.9 8.6 2.9 4.5 6.6 4.5c2.1 0 3.6 1.2 5.4 3.2 1.8-2 3.3-3.2 5.4-3.2 3.7 0 5.7 4.1 4.2 7.4C19.5 16.4 12 21 12 21z",
            StoryAction.DISLIKE to "M15 3H6.3c-.8 0-1.5.5-1.8 1.2L1.6 11c-.1.2-.1.5-.1.7v1.8c0 1.1.9 2 2 2h6.2l-.9 4.4v.3c0 .4.2.8.4 1.1l1.1 1 6.6-6.6c.4-.4.6-.9.6-1.4V5c0-1.1-.9-2-2-2zm4 0v12h3.5V3H19z",
            StoryAction.SAVE to "M6 3h12a1 1 0 0 1 1 1v17l-7-4.5L5 21V4a1 1 0 0 1 1-1z"
        )
    }
}

/**
 * Круглая кнопка плеера 40 dp на тёмной подложке, как в веб-SDK. Цвет — `action_color` темы, у нажатой —
 * `action_active_color` и заливка. Касание забирает себе: удержание не ставит слайд на паузу, а свайп,
 * начатый на кнопке, не листает и не закрывает просмотр.
 */
@SuppressLint("ViewConstructor")
internal class StoryActionButton(
    context: Context,
    val action: StoryAction,
    private val color: Int,
    private val activeColor: Int,
    active: Boolean
) : AppCompatImageView(context) {

    private val icon = StoryActionIcon(action, color, active, ICON_DP / SIZE_DP)

    /** Кнопка нажата: стоит реакция или кампания сохранена. */
    var active: Boolean = active
        set(value) {
            field = value
            applyState()
        }

    init {
        scaleType = ImageView.ScaleType.FIT_XY
        setImageDrawable(icon)
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(BACKDROP)
        }
        isClickable = true
        isFocusable = true
        contentDescription = context.getString(LABELS.getValue(action))
        applyState()
    }

    private fun applyState() {
        icon.color = if (active) activeColor else color
        icon.filled = active
        // TalkBack reads the pressed state of a toggle as "selected".
        isSelected = active
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        // Пейджер и свайп закрытия жест у кнопки не перехватывают.
        if (event.actionMasked == MotionEvent.ACTION_DOWN) parent?.requestDisallowInterceptTouchEvent(true)
        return super.onTouchEvent(event)
    }

    companion object {
        const val SIZE_DP = 40f
        const val ICON_DP = 22f
        const val GAP_DP = 10

        /** Подложка кнопки: `rgba(0,0,0,.25)` веб-SDK. */
        val BACKDROP = Color.argb(64, 0, 0, 0)

        /** Цвета по умолчанию, как у веб-SDK без темы: белый и `#fd7c50`. */
        const val DEFAULT_COLOR = Color.WHITE
        val DEFAULT_ACTIVE_COLOR = Color.rgb(0xFD, 0x7C, 0x50)

        val LABELS = mapOf(
            StoryAction.LIKE to R.string.personalization_stories_like,
            StoryAction.DISLIKE to R.string.personalization_stories_dislike,
            StoryAction.SAVE to R.string.personalization_stories_save
        )

        /** Цвет обычной кнопки из темы (`action_color`); не цвет — белый. */
        fun color(settings: StoriesFeedSettings): Int = StoriesColor.parse(settings.actionColor) ?: DEFAULT_COLOR

        /** Цвет нажатой кнопки (`action_active_color`); не цвет — `#fd7c50`. */
        fun activeColor(settings: StoriesFeedSettings): Int = StoriesColor.parse(settings.actionActiveColor) ?: DEFAULT_ACTIVE_COLOR

        /** Столбик кнопок [buttons] с шагом 10 dp. */
        fun bar(context: Context, buttons: List<StoryActionButton>): LinearLayout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val density = context.resources.displayMetrics.density
            val size = (SIZE_DP * density).toInt()
            buttons.forEachIndexed { index, button ->
                addView(button, LinearLayout.LayoutParams(size, size).apply {
                    if (index > 0) topMargin = (GAP_DP * density).toInt()
                })
            }
        }
    }
}
