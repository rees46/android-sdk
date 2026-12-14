package com.personalization.ui.widgets

/**
 * Время на слайде для события `view_time` (API v3), как `ViewTimer` веб-SDK: сколько слайд был на экране
 * (`duration`, мс, 0…[MAX_MS]) и какая доля его показана (`progress`, %, 0…100). Идёт один слайд: начало
 * следующего отправляет предыдущий. Ушли в фон ([suspend]) — слайд отправляется сразу и после возврата
 * ([resume]) считается заново. [now] — часы, подменяются в тестах.
 */
internal class StoryViewTimer(
    private val now: () -> Long,
    private val send: (timing: Timing, durationMs: Long, progress: Int) -> Unit
) {

    /** Слайд, который считается; [progress] — его прогресс сейчас, 0…1. */
    class Timing(val storyId: Int, val slideId: String, val progress: () -> Float)

    private var current: Timing? = null
    private var startedAt = 0L
    private var suspended: Timing? = null

    /** Начать считать слайд; предыдущий отправляется. */
    fun start(timing: Timing) {
        finish()
        suspended = null
        current = timing
        startedAt = now()
    }

    /** Отправить слайд, который считается, и больше его не считать. */
    fun finish() {
        val timing = current ?: return
        current = null
        val duration = (now() - startedAt).coerceIn(0, MAX_MS)
        val progress = Math.round((timing.progress().takeIf { !it.isNaN() } ?: 0f) * 100).coerceIn(0, 100)
        send(timing, duration, progress)
    }

    /** Просмотр закрыт: до следующего слайда ничего не считается. */
    fun stop() {
        finish()
        suspended = null
    }

    /** Приложение ушло в фон: слайд отправляется сразу и считается заново после [resume]. */
    fun suspend() {
        val timing = current ?: return
        finish()
        suspended = timing
    }

    /** Приложение вернулось. */
    fun resume() {
        val timing = suspended ?: return
        suspended = null
        current = timing
        startedAt = now()
    }

    companion object {
        /** Дольше API не принимает: вкладку оставили открытой. */
        const val MAX_MS = 3_600_000L
    }
}
