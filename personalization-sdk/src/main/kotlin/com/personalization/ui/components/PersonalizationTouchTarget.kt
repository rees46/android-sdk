package com.personalization.ui.components

import android.graphics.Rect
import android.graphics.Region
import android.os.Build
import android.util.ArrayMap
import android.view.MotionEvent
import android.view.TouchDelegate
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import androidx.annotation.RequiresApi

/**
 * Область нажатия не меньше 44x44 у контролов, которые нарисованы мельче: переключатель,
 * радиокнопка, сердце, звёзды. Вёрстка при этом не меняется — касания рядом с контролом
 * ловит родитель и отдаёт ему.
 *
 * Делегат ставится на двух ближайших предков: сам родитель часто ужат по контролу, и касание
 * мимо него до родителя не доходит. Свой делегат хоста остаётся и получает всё остальное.
 */
internal object PersonalizationTouchTarget {

    private const val MIN_DP = 44
    private const val LEVELS = 2

    fun install(view: View) {
        view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            private val delegates = mutableListOf<Delegate>()

            override fun onViewAttachedToWindow(v: View) {
                var host = v.parent as? ViewGroup
                repeat(LEVELS) {
                    val current = host ?: return
                    delegates += Delegate.on(current).also { it.add(v) }
                    host = current.parent as? ViewGroup
                }
            }

            override fun onViewDetachedFromWindow(v: View) {
                delegates.forEach { it.remove(v) }
                delegates.clear()
            }
        })
    }

    /** Один делегат на родителя: у Android он единственный, а мелких контролов рядом много. */
    internal class Delegate private constructor(
        private val host: ViewGroup,
        private val previous: TouchDelegate?
    ) : TouchDelegate(Rect(), host) {

        private val targets = LinkedHashSet<View>()
        private var active: View? = null

        fun add(view: View) {
            targets += view
        }

        fun remove(view: View) {
            targets -= view
            if (active === view) active = null
            if (targets.isEmpty() && host.touchDelegate === this) host.touchDelegate = previous
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                active = find(event.x.toInt(), event.y.toInt())
            }
            val target = active ?: return previous?.onTouchEvent(event) ?: false
            val bounds = boundsOf(target) ?: return false
            val forwarded = MotionEvent.obtain(event)
            // Внутрь контрола: за его границей View снимает нажатие, а звёздам нужна своя координата.
            forwarded.setLocation(
                (event.x - bounds.left).coerceIn(0f, (target.width - 1).coerceAtLeast(0).toFloat()),
                (event.y - bounds.top).coerceIn(0f, (target.height - 1).coerceAtLeast(0).toFloat())
            )
            val handled = target.dispatchTouchEvent(forwarded)
            forwarded.recycle()
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                active = null
            }
            return handled
        }

        @RequiresApi(Build.VERSION_CODES.Q)
        override fun getTouchDelegateInfo(): AccessibilityNodeInfo.TouchDelegateInfo {
            val areas = ArrayMap<Region, View>()
            targets.filter(::accepts).forEach { view ->
                boundsOf(view)?.let { areas[Region(expanded(it))] = view }
            }
            return if (areas.isEmpty()) super.getTouchDelegateInfo() else AccessibilityNodeInfo.TouchDelegateInfo(areas)
        }

        /** Ближайший контрол, в расширенную область которого попали: у соседей области перекрываются. */
        private fun find(x: Int, y: Int): View? =
            targets.filter(::accepts)
                .mapNotNull { view -> boundsOf(view)?.let { view to it } }
                .filter { (_, bounds) -> expanded(bounds).contains(x, y) }
                .minByOrNull { (_, bounds) -> distance(bounds, x, y) }
                ?.first

        private fun accepts(view: View): Boolean = view.isShown && view.isEnabled && view.isClickable

        private fun boundsOf(view: View): Rect? {
            if (view.width == 0 || view.height == 0) return null
            val bounds = Rect(0, 0, view.width, view.height)
            return try {
                host.offsetDescendantRectToMyCoords(view, bounds)
                bounds
            } catch (_: IllegalArgumentException) {
                // Контрол уже не в этом поддереве.
                null
            }
        }

        private fun expanded(bounds: Rect): Rect {
            val side = (MIN_DP * host.resources.displayMetrics.density).toInt()
            val dx = ((side - bounds.width() + 1) / 2).coerceAtLeast(0)
            val dy = ((side - bounds.height() + 1) / 2).coerceAtLeast(0)
            return Rect(bounds.left - dx, bounds.top - dy, bounds.right + dx, bounds.bottom + dy)
        }

        private fun distance(bounds: Rect, x: Int, y: Int): Int {
            val dx = maxOf(bounds.left - x, 0, x - bounds.right)
            val dy = maxOf(bounds.top - y, 0, y - bounds.bottom)
            return dx * dx + dy * dy
        }

        companion object {
            fun on(host: ViewGroup): Delegate {
                val current = host.touchDelegate
                if (current is Delegate) return current
                return Delegate(host, current).also { host.touchDelegate = it }
            }
        }
    }
}
