package com.personalization.ui.widgets

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Outline
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.appcompat.widget.AppCompatImageView
import com.personalization.R
import java.io.Serializable
import kotlin.math.roundToInt
import org.json.JSONObject

/**
 * Свободная раскладка слайда (DEV-4949, контракт `free_layout.md`, модуль `stories-layout` веб-SDK): элементы стоят на
 * холсте 9:16 по своей рамке `frame`, порядок `elements` — порядок слоёв (первый снизу), элементы `image` лежат над
 * фоном. Только API v3 и слайды с `layout: 2`; без ключа слайд рисуется как раньше.
 *
 * Холст верстается в эталонном размере 400×711 «px холста» и масштабируется в окно целиком ([StoryCanvasView]), как
 * `transform: scale` веб-SDK. Один px холста — один dp внутри холста: все размеры элементов (кегль, отступы,
 * скругления, рамки, сдвиг анимаций) заданы в dp и поэтому масштабируются вместе с холстом.
 */
internal object StoriesLayout {

    /** `layout` слайда свободной раскладки. */
    const val FREE_LAYOUT = 2

    /** Эталонный размер холста, px холста. */
    const val CANVAS_WIDTH = 400
    const val CANVAS_HEIGHT = 711

    /** Наименьшие ширина и высота рамки, % холста. */
    const val FRAME_MIN_SIZE = 2.0

    const val IMAGE_BORDER_RADIUS_MAX = 200

    /** Элементы, у рамки которых нет высоты: высота по содержимому. */
    private val AUTO_HEIGHT = setOf("text_block", StoryPoll.ELEMENT_TYPE, "widget")

    /** Слайд в свободной раскладке: `layout` — число 2, как `slide.layout === 2` в JS (строка "2" — нет). */
    fun isFreeLayout(json: JSONObject): Boolean = (json.opt("layout") as? Number)?.toDouble() == FREE_LAYOUT.toDouble()

    /** У элемента типа [type] высота рамки — по содержимому. */
    fun autoHeight(type: String): Boolean = type in AUTO_HEIGHT

    /**
     * Рамка элемента в процентах холста, как `frameOf` в JS: только числа JSON; ширина и высота зажаты в 2…100, угол —
     * так, чтобы рамка не выходила за холст. [auto] — высоты нет (текст, опрос, виджет). Нет рамки или она битая — `null`.
     */
    fun frameOf(element: JSONObject, auto: Boolean): StoryFrame? {
        val frame = element.opt("frame") as? JSONObject ?: return null
        fun number(key: String): Double? = (frame.opt(key) as? Number)?.toDouble()?.takeIf { !it.isNaN() && !it.isInfinite() }
        val rawX = number("x") ?: return null
        val rawY = number("y") ?: return null
        val rawW = number("w") ?: return null
        val w = rawW.coerceIn(FRAME_MIN_SIZE, 100.0)
        val x = rawX.coerceIn(0.0, 100.0 - w)
        if (auto) return StoryFrame(x, rawY.coerceIn(0.0, 100.0 - FRAME_MIN_SIZE), w, null)
        val h = (number("h") ?: return null).coerceIn(FRAME_MIN_SIZE, 100.0)
        return StoryFrame(x, rawY.coerceIn(0.0, 100.0 - h), w, h)
    }

    /** Место холста в окне: прямоугольник 9:16, вписанный и выровненный по центру, и масштаб эталона. */
    data class CanvasRect(val left: Float, val top: Float, val width: Float, val height: Float, val scale: Float)

    /**
     * Место холста в окне [width]×[height] px, как `canvasRect` в JS. [unit] — сколько px окна занимает px холста в
     * эталоне (плотность экрана): [CanvasRect.scale] — масштаб эталона `400·unit × 711·unit`.
     */
    fun canvasRect(width: Int, height: Int, unit: Float): CanvasRect {
        if (width <= 0 || height <= 0 || unit <= 0f) return CanvasRect(0f, 0f, 0f, 0f, 0f)
        val scale = minOf(width / (CANVAS_WIDTH * unit), height / (CANVAS_HEIGHT * unit))
        val fittedWidth = CANVAS_WIDTH * unit * scale
        val fittedHeight = CANVAS_HEIGHT * unit * scale
        return CanvasRect((width - fittedWidth) / 2f, (height - fittedHeight) / 2f, fittedWidth, fittedHeight, scale)
    }
}

/** Рамка элемента, % холста: угол [x], [y], ширина [w] и высота [h] (`null` — по содержимому). */
internal data class StoryFrame(val x: Double, val y: Double, val w: Double, val h: Double?) : Serializable {
    private companion object {
        private const val serialVersionUID = 1L
    }
}

/**
 * Элемент `image` свободной раскладки: картинка [src] (только `http(s)://`) по рамке, [fit] `contain` или `cover`,
 * скругление [borderRadius] в px холста (0–200), анимация появления DEV-4948. Касания проходят сквозь неё к слайду.
 */
internal data class StoryImageElement(
    val src: String,
    val fit: Fit,
    val borderRadius: Int,
    val animation: StoryAnimation?
) : Serializable {

    enum class Fit { CONTAIN, COVER }

    companion object {
        private const val serialVersionUID = 1L
        const val ELEMENT_TYPE = "image"
        private val HTTP = Regex("^https?://", RegexOption.IGNORE_CASE)

        /** Элемент ленты, как `createImage` в JS; без ссылки `http(s)` — `null`. Незнакомый `fit` — `contain`. */
        fun parse(json: JSONObject): StoryImageElement? {
            val src = (json.opt("src") as? String)?.trim()?.takeIf { HTTP.containsMatchIn(it) } ?: return null
            val fit = if (json.opt("fit") == "cover") Fit.COVER else Fit.CONTAIN
            val radius = (json.opt("border_radius") as? Number)?.toDouble()?.takeIf { !it.isNaN() && !it.isInfinite() } ?: 0.0
            return StoryImageElement(src, fit, radius.roundToInt().coerceIn(0, StoriesLayout.IMAGE_BORDER_RADIUS_MAX), StoryAnimation.of(json))
        }
    }
}

/**
 * Слой свободной раскладки: элемент слайда ([com.personalization.stories.models.elements.TextBlockElement],
 * [com.personalization.stories.models.elements.ButtonElement], [com.personalization.stories.models.elements.ProductsElement],
 * [StoryPoll], [StoryImageElement], [StoryWidget]) и его рамка. Порядок слоёв слайда — порядок `elements`.
 */
internal class StoryLayer(val element: Any, val frame: StoryFrame) : Serializable {
    private companion object {
        private const val serialVersionUID = 1L
    }
}

/**
 * Холст слайда во всё окно: эталон 400×711 ([layer]) вписан по центру и масштабирован целиком, как в JS. Фон, затемнение
 * и скрим слайда лежат под ним на всё окно. Пустые места холста касаний не берут: они достаются слою касаний слайда.
 */
internal class StoryCanvasView(context: Context) : FrameLayout(context) {

    val layer = StoryCanvasLayer(context)

    private val unit = resources.displayMetrics.density

    /** Место холста в окне последней раскладки. */
    var rect = StoriesLayout.CanvasRect(0f, 0f, 0f, 0f, 0f)
        private set

    init {
        clipChildren = true
        layer.pivotX = 0f
        layer.pivotY = 0f
        addView(layer, LayoutParams(designWidth(), designHeight()))
    }

    private fun designWidth(): Int = (StoriesLayout.CANVAS_WIDTH * unit).roundToInt()

    private fun designHeight(): Int = (StoriesLayout.CANVAS_HEIGHT * unit).roundToInt()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.getSize(heightMeasureSpec))
        layer.measure(MeasureSpec.makeMeasureSpec(designWidth(), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(designHeight(), MeasureSpec.EXACTLY))
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        layer.layout(0, 0, layer.measuredWidth, layer.measuredHeight)
        val fitted = StoriesLayout.canvasRect(right - left, bottom - top, unit)
        // Scale of the laid out design size: it is rounded to whole px.
        val scale = if (layer.measuredWidth > 0) fitted.width / layer.measuredWidth else 0f
        rect = fitted.copy(scale = scale)
        layer.translationX = fitted.left
        layer.translationY = fitted.top
        layer.scaleX = scale
        layer.scaleY = scale
        layer.updateLift()
    }

    /** Карточка опроса холста с полем в фокусе. */
    val focusedCard: StoryPollView? get() = layer.cards.firstOrNull { it.inputFocused }

    fun setIme(bottom: Int) = layer.setIme(bottom)

    fun hideKeyboard() = layer.cards.forEach { it.hideKeyboard() }
}

/**
 * Эталон холста 400×711 px холста (в dp): дети стоят по рамкам в порядке добавления — порядке слоёв. Ширина — `w`,
 * высота — `h` или по содержимому. Карточка ([card]) — опрос, виджет: верх по `frame.y`, а если она не помещается —
 * поднимается, чтобы низ был в 16 над низом холста, но не выше верха (координаты холста, как в JS); выше —
 * прокрутка внутри карточки. При открытой клавиатуре карточка с полем в фокусе поднимается над ней.
 */
internal class StoryCanvasLayer(context: Context) : ViewGroup(context) {

    class LayoutParams(val frame: StoryFrame, val card: Boolean) : ViewGroup.LayoutParams(WRAP_CONTENT, WRAP_CONTENT)

    private val margin = resources.getDimensionPixelSize(R.dimen.personalization_spacing_xl)
    private var imeBottom = 0

    /** Карточки опросов холста. */
    val cards: List<StoryPollView> get() = (0 until childCount).mapNotNull { getChildAt(it) as? StoryPollView }

    /** Положить [view] следующим слоем по [frame]; [card] — карточка с подъёмом. */
    fun add(view: View, frame: StoryFrame, card: Boolean = false) {
        addView(view, LayoutParams(frame, card))
    }

    fun frameOf(view: View): StoryFrame? = (view.layoutParams as? LayoutParams)?.frame

    fun setIme(bottom: Int) {
        if (imeBottom == bottom) return
        val hidden = imeBottom > 0 && bottom == 0
        imeBottom = bottom
        if (hidden) cards.filter { it.inputFocused }.forEach { it.hideKeyboard() }
        updateLift()
    }

    override fun checkLayoutParams(p: ViewGroup.LayoutParams?): Boolean = p is LayoutParams

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        for (index in 0 until childCount) {
            val child = getChildAt(index)
            if (child.visibility == GONE) continue
            val params = child.layoutParams as LayoutParams
            val frame = params.frame
            val childWidth = MeasureSpec.makeMeasureSpec((width * frame.w / 100).roundToInt(), MeasureSpec.EXACTLY)
            val childHeight = when {
                frame.h != null -> MeasureSpec.makeMeasureSpec((height * frame.h / 100).roundToInt(), MeasureSpec.EXACTLY)
                params.card -> MeasureSpec.makeMeasureSpec((height - margin).coerceAtLeast(0), MeasureSpec.AT_MOST)
                else -> MeasureSpec.makeMeasureSpec(height, MeasureSpec.AT_MOST)
            }
            child.measure(childWidth, childHeight)
        }
        setMeasuredDimension(width, height)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val width = right - left
        val height = bottom - top
        for (index in 0 until childCount) {
            val child = getChildAt(index)
            if (child.visibility == GONE) continue
            val params = child.layoutParams as LayoutParams
            val x = (width * params.frame.x / 100).roundToInt()
            var y = (height * params.frame.y / 100).roundToInt()
            if (params.card) y = cardTop(y, height, child.measuredHeight, margin)
            child.layout(x, y, x + child.measuredWidth, y + child.measuredHeight)
        }
        updateLift()
    }

    /** Подъём карточки с полем в фокусе над клавиатурой, в px холста: окно масштабирует холст. */
    fun updateLift() {
        val windowHeight = rootView?.height ?: 0
        val scale = scaleX.takeIf { it > 0f } ?: 1f
        cards.forEach { card ->
            var lift = 0f
            if (imeBottom > 0 && windowHeight > 0 && card.inputFocused) {
                val location = IntArray(2)
                card.getLocationInWindow(location)
                val cardBottom = location[1] - card.translationY * scale + card.height * scale
                val keyboardTop = windowHeight - imeBottom
                lift = ((cardBottom + margin * scale - keyboardTop) / scale).coerceAtLeast(0f).coerceAtMost(card.top.toFloat().coerceAtLeast(0f))
            }
            card.translationY = if (lift > 0f) -lift else 0f
        }
    }

    companion object {
        /** Верх карточки высотой [height] на холсте высотой [canvasHeight]: [wanted], а не помещается — выше, но не выше 0. */
        fun cardTop(wanted: Int, canvasHeight: Int, height: Int, margin: Int): Int =
            minOf(wanted, canvasHeight - height - margin).coerceAtLeast(0)
    }
}

/** Картинка `image` на холсте: не берёт касаний и не видна TalkBack, как фон; скругление — по outline. */
@SuppressLint("ViewConstructor")
internal class StoryLayerImageView(context: Context, val element: StoryImageElement) : AppCompatImageView(context) {
    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        scaleType = if (element.fit == StoryImageElement.Fit.COVER) ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.FIT_CENTER
        val radius = element.borderRadius * resources.displayMetrics.density
        if (radius > 0f) {
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, radius)
            }
            clipToOutline = true
        }
    }

    /** Скругление в px эталона холста. */
    val cornerRadiusPx: Float get() = element.borderRadius * resources.displayMetrics.density
}
