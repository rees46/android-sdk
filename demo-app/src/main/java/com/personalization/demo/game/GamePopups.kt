package com.personalization.demo.game

/**
 * Keeps the popups of triggers off while the game is on screen: the SDK shows a popup over the activity in
 * front, and the game would go under it — an app that a game link starts gets its `app_start` popups right
 * over the game. The automatic presentation goes off ([write] `false`) as soon as the game is asked for
 * ([opening]), before its screen starts: a popup's game button closes the popup at once, and the next popup
 * of the SDK's queue would come up over the screen the game is opened from, under the game. The last game
 * screen stopped puts back what it was before; a game screen that takes the place of another starts before
 * the old one stops. A popup that comes while they are off is not shown: it is lost, not held back. Popups
 * shown by hand are not affected.
 *
 * An [opening] ends in [started] of its game screen or in [openingEnded]: the link went to the game screen
 * already on top, or no screen could start.
 *
 * [read] — the automatic presentation now, `null` — no SDK: nothing is turned off.
 */
internal class GamePopups(
    private val read: () -> Boolean?,
    private val write: (Boolean) -> Unit
) {
    /** Game screens started and openings on the way to one. */
    private var held = 0

    /** Openings whose game screen has not started yet. */
    private var openings = 0

    /** What the automatic presentation was before the first game screen. */
    private var before: Boolean? = null

    /** A game screen is about to be started: the popups go off now. */
    fun opening() {
        openings++
        hold()
    }

    /** A game screen started: the one an opening asked for, or one back from the background. */
    fun started() {
        if (openings > 0) openings-- else hold()
    }

    /** An opening started no game screen: the one on top took its link, or none could start. */
    fun openingEnded() {
        if (openings == 0) return
        openings--
        release()
    }

    fun stopped() = release()

    private fun hold() {
        if (held++ > 0) return
        before = read()
        if (before != null) write(false)
    }

    private fun release() {
        if (held == 0 || --held > 0) return
        before?.let(write)
        before = null
    }
}
