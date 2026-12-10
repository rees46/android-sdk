package com.personalization.ui.popups

import android.annotation.SuppressLint
import android.content.Context
import android.view.View
import com.personalization.popups.PopupV3Specs

/**
 * Обратный отсчёт попапа (`countdown`, DEV-4954): текст обновляется на границе каждой секунды
 * остатка. Пока окно не видно (приложение в фоне) и после закрытия попапа таймер стоит, на
 * возврате значение пересчитывается. В момент окончания с `countdownCloseOnEnd` попап закрывается
 * с `close` — один раз; без флага остаются нули.
 */
@SuppressLint("ViewConstructor")
internal class PopupV3CountdownView(
    context: Context,
    private val spec: PopupV3Specs.Countdown,
    private val ctx: PopupV3RenderContext
) : PopupV3TextView(context) {

    private var closed = false
    private var running = false
    private var windowShown = true

    private val tick = Runnable { paint() }

    init {
        paint(schedule = false)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        resume()
    }

    override fun onDetachedFromWindow() {
        pause()
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        windowShown = visibility == View.VISIBLE
        if (windowShown) resume() else pause()
    }

    private fun resume() {
        if (!isAttachedToWindow || !windowShown) return
        running = true
        paint()
    }

    private fun pause() {
        running = false
        removeCallbacks(tick)
    }

    /** Новое значение и следующий тик — на границе целой секунды остатка. */
    private fun paint(schedule: Boolean = true) {
        removeCallbacks(tick)
        val now = ctx.clock()
        if (spec.closeOnEnd && spec.ended(now)) {
            text = ctx.spans(spec.text(now))
            if (!closed && schedule) {
                closed = true
                running = false
                ctx.actions.close()
            }
            return
        }
        text = ctx.spans(spec.text(now))
        val end = spec.endsAt ?: return
        if (!schedule || !running || now >= end) return
        // Остаток берётся вниз до секунды: следующее значение — сразу за границей целой секунды.
        postDelayed(tick, (end - now) % 1000 + 1)
    }
}
