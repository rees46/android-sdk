package com.personalization.popups

import kotlin.math.max
import kotlin.math.min

/**
 * Автоскрытие тоста (DEV-4952): через [seconds] секунд — [onHide]. Пока тост держат ([hold]: палец
 * на тосте, фокус в его поле) таймер стоит, потом идёт оставшееся время, как `runtime.rb` web
 * (`mouseenter` / `focusin`). 0 секунд — не скрывать. Всё — на главном потоке.
 */
internal class PopupV3AutoHide(
    private val seconds: Int,
    private val scheduler: PopupsV3Scheduler,
    private val clock: () -> Long,
    private val onHide: () -> Unit
) {
    private var left = seconds * 1000L
    private var startedAt = 0L
    private var cancel: (() -> Unit)? = null
    private val holds = HashSet<String>()
    private var running = false
    private var finished = false

    /** Сколько ещё ждать, мс. */
    val remainingMs: Long get() = if (cancel != null) max(0L, left - (clock() - startedAt)) else left

    /** Таймер идёт: тост на экране, его никто не держит. */
    val isTicking: Boolean get() = cancel != null

    /** Тост на экране: отсчёт пошёл. */
    fun start() {
        if (seconds <= 0 || running || finished) return
        running = true
        resume()
    }

    /** Держат ли тост по причине [reason] (`touch`, `focus`). */
    fun hold(reason: String, held: Boolean) {
        if (held) {
            if (holds.add(reason)) pause()
        } else if (holds.remove(reason)) {
            resume()
        }
    }

    /** Тост закрыт иначе: таймер больше не нужен. */
    fun stop() {
        finished = true
        cancel?.invoke()
        cancel = null
    }

    private fun resume() {
        if (!running || finished || cancel != null || holds.isNotEmpty()) return
        startedAt = clock()
        cancel = scheduler.schedule(left) {
            cancel = null
            finished = true
            onHide()
        }
    }

    private fun pause() {
        val running = cancel ?: return
        running()
        cancel = null
        left = max(0L, left - (clock() - startedAt))
    }
}

/**
 * Свайп-закрытие боттомшита и тоста (DEV-4952), пороги как у `runtime.rb` web: закрывает сдвиг больше
 * min(80, ¼ высоты рамки) или быстрый свайп — больше 30 со средней скоростью больше 0,5 за мс от
 * начала жеста. Иначе рамка возвращается на место. Единицы — логические px (dp).
 */
internal object PopupV3Swipe {
    const val MAX_SHIFT = 80.0
    const val HEIGHT_SHARE = 0.25
    const val FAST_SHIFT = 30.0
    const val FAST_SPEED = 0.5

    /** Порог сдвига для рамки высотой [frameHeight]. */
    fun limit(frameHeight: Double): Double = if (frameHeight > 0) min(MAX_SHIFT, frameHeight * HEIGHT_SHARE) else MAX_SHIFT

    /** [shift] — сдвиг к краю закрытия, [durationMs] — время с начала жеста. */
    fun closes(shift: Double, frameHeight: Double, durationMs: Long): Boolean {
        val fast = shift > FAST_SHIFT && shift / max(1L, durationMs) > FAST_SPEED
        return shift > limit(frameHeight) || fast
    }
}
