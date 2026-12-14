package com.personalization.ui.widgets

import android.content.Context
import android.graphics.Color
import android.provider.Settings
import android.view.View
import androidx.core.view.animation.PathInterpolatorCompat
import java.io.Serializable
import kotlin.math.roundToInt
import org.json.JSONObject

/**
 * Вид слайда (DEV-4948, контракт `appearance.md`, модуль `stories-appearance` веб-SDK): затемнение фона, анимация
 * появления элементов, скругление и рамка кнопки. Границы значений — как в контракте и в JS.
 */
internal object StoriesAppearance {

    const val ANIMATION_DELAY_MAX = 10_000L
    const val ANIMATION_DURATION_MIN = 100L
    const val ANIMATION_DURATION_MAX = 3_000L
    const val ANIMATION_DURATION_DEFAULT = 500L
    const val BUTTON_BORDER_RADIUS_MAX = 28
    const val BUTTON_BORDER_WIDTH_MAX = 4

    /** Сдвиг `slide_*`, dp. */
    const val SHIFT_DP = 32f

    /** Начальный масштаб `zoom`. */
    const val ZOOM_FROM = 0.8f

    private val COLOR = Regex("^#([0-9a-fA-F]{3}|[0-9a-fA-F]{6})$")

    /** Число ленты (число или строка с числом), округлённое и зажатое в [min]…[max]; не число — `null`. */
    fun clamp(value: Any?, min: Long, max: Long): Long? = when (value) {
        is Number -> value.toDouble()
        is String -> value.trim().toDoubleOrNull()
        else -> null
    }?.takeIf { !it.isNaN() && !it.isInfinite() }?.roundToInt()?.toLong()?.coerceIn(min, max)

    /** `#rgb` или `#rrggbb` → цвет без прозрачности; другое — `null`. */
    fun hex(value: Any?): Int? {
        val text = (value as? String)?.trim()?.takeIf { COLOR.matches(it) } ?: return null
        val digits = text.substring(1).let { if (it.length == 3) it.map { char -> "$char$char" }.joinToString("") else it }
        return Color.rgb(digits.substring(0, 2).toInt(16), digits.substring(2, 4).toInt(16), digits.substring(4, 6).toInt(16))
    }

    /**
     * Цвет слоя затемнения `overlay` слайда с прозрачностью `opacity / 100`; без слоя (нет ключа, `opacity` 0 или не
     * число) — `null`. Цвет не hex — чёрный, как `overlayColor` в JS.
     */
    fun overlayColor(overlay: Any?): Int? {
        val json = overlay as? JSONObject ?: return null
        val opacity = clamp(json.opt("opacity"), 0, 100) ?: return null
        if (opacity == 0L) return null
        val color = hex(json.opt("color")) ?: Color.BLACK
        return Color.argb((opacity * 255 / 100.0).roundToInt(), Color.red(color), Color.green(color), Color.blue(color))
    }

    /**
     * В системе выключены анимации («Удалить анимации», animator duration scale 0): элементы появляются сразу,
     * видео-превью ленты не играют.
     */
    fun reducedMotion(context: Context): Boolean = runCatching {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }.getOrDefault(false)
}

/**
 * Анимация появления элемента `text_block`, `button`, `poll`: [type], задержка от старта слайда и длительность, мс.
 * Без `animation` или с незнакомым значением — `null`, элемент виден сразу.
 */
internal data class StoryAnimation(val type: Type, val delayMs: Long, val durationMs: Long) : Serializable {

    enum class Type(val value: String) { FADE("fade"), SLIDE_UP("slide_up"), SLIDE_DOWN("slide_down"), SLIDE_LEFT("slide_left"), SLIDE_RIGHT("slide_right"), ZOOM("zoom") }

    companion object {
        private const val serialVersionUID = 1L

        fun of(json: JSONObject?): StoryAnimation? {
            val value = json?.opt("animation") as? String ?: return null
            val type = Type.values().firstOrNull { it.value == value } ?: return null
            return StoryAnimation(
                type,
                StoriesAppearance.clamp(json.opt("animation_delay"), 0, StoriesAppearance.ANIMATION_DELAY_MAX) ?: 0L,
                StoriesAppearance.clamp(json.opt("animation_duration"), StoriesAppearance.ANIMATION_DURATION_MIN, StoriesAppearance.ANIMATION_DURATION_MAX)
                    ?: StoriesAppearance.ANIMATION_DURATION_DEFAULT
            )
        }
    }
}

/**
 * Анимации появления элементов одного слайда. Время идёт вместе с часами слайда ([advance] из кадров просмотра): после
 * загрузки фона, на паузе слайда (удержание, шторка товаров, опрос, фон) стоит. До своей задержки элемент невидим,
 * затем из начального состояния в обычное по ease-out ([StoryAnimation.Type]: прозрачность 0 → 1 и сдвиг 32 dp или
 * масштаб 0.8). Показ слайда заново ([reset]) — снова с начала. [reduced] — системные анимации выключены: элементы
 * сразу в обычном виде.
 */
internal class StoryAppearanceAnimator(private val reduced: Boolean) {

    private class Item(val view: View, val animation: StoryAnimation) {
        /** Последняя выставленная доля, -1 — ещё ни одной: пока доля та же, свойства вьюхи не трогаются. */
        var applied = -1f
    }

    private val items = ArrayList<Item>()

    /** Время слайда с его старта, мс. */
    var elapsedMs = 0L
        private set

    val isEmpty: Boolean get() = items.isEmpty()

    /** Анимировать [view] по [animation]; `null` — элемент виден сразу. */
    fun add(view: View, animation: StoryAnimation?) {
        if (animation == null) return
        items += Item(view, animation).also(::apply)
    }

    fun advance(deltaMs: Long) {
        if (items.isEmpty() || deltaMs <= 0) return
        elapsedMs += deltaMs
        items.forEach(::apply)
    }

    fun reset() {
        elapsedMs = 0L
        items.forEach(::apply)
    }

    /** Доля анимации [animation] через [elapsedMs] от старта слайда, с кривой ease-out; 0 — до задержки. */
    fun progress(animation: StoryAnimation, elapsedMs: Long): Float {
        if (reduced) return 1f
        val linear = ((elapsedMs - animation.delayMs).toFloat() / animation.durationMs).coerceIn(0f, 1f)
        return EASE_OUT.getInterpolation(linear)
    }

    private fun apply(item: Item) {
        val fraction = progress(item.animation, elapsedMs)
        if (fraction == item.applied) return
        item.applied = fraction
        val view = item.view
        // Not started yet: invisible and not tappable.
        view.visibility = if (fraction == 0f) View.INVISIBLE else View.VISIBLE
        val shift = StoriesAppearance.SHIFT_DP * view.resources.displayMetrics.density * (1f - fraction)
        view.alpha = fraction
        view.translationX = when (item.animation.type) {
            StoryAnimation.Type.SLIDE_LEFT -> shift
            StoryAnimation.Type.SLIDE_RIGHT -> -shift
            else -> 0f
        }
        view.translationY = when (item.animation.type) {
            StoryAnimation.Type.SLIDE_UP -> shift
            StoryAnimation.Type.SLIDE_DOWN -> -shift
            else -> 0f
        }
        val scale = if (item.animation.type == StoryAnimation.Type.ZOOM) {
            StoriesAppearance.ZOOM_FROM + (1f - StoriesAppearance.ZOOM_FROM) * fraction
        } else {
            1f
        }
        view.scaleX = scale
        view.scaleY = scale
    }

    private companion object {
        /** CSS `ease-out`. */
        val EASE_OUT = PathInterpolatorCompat.create(0f, 0f, 0.58f, 1f)
    }
}
