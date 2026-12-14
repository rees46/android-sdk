package com.personalization.demo.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The popups of triggers are off from the moment a game is asked for and while a game screen is started, and
 * come back as they were.
 */
class GamePopupsTest {

    private var auto: Boolean? = true
    private val writes = mutableListOf<Boolean>()
    private val popups = GamePopups(read = { auto }, write = { auto = it; writes += it })

    @Test
    fun `a game screen turns the popups off until it stops`() {
        popups.started()
        assertEquals(false, auto)
        popups.stopped()
        assertEquals(true, auto)
    }

    @Test
    fun `a game screen that takes the place of another keeps them off`() {
        popups.started()
        popups.started()
        popups.stopped()
        assertEquals(false, auto)
        popups.stopped()
        assertEquals(true, auto)
        assertEquals(listOf(false, true), writes)
    }

    @Test
    fun `asking for the game turns the popups off before its screen starts, its screen keeps them off`() {
        popups.opening()
        assertEquals("off before the screen starts", false, auto)
        popups.started()
        assertEquals(false, auto)
        popups.stopped()
        assertEquals(true, auto)
        assertEquals(listOf(false, true), writes)
    }

    @Test
    fun `a game asked for while another is on top keeps them off until the last screen stops`() {
        popups.opening()
        popups.started()
        // The link goes to the game screen on top: no screen of its own.
        popups.opening()
        popups.openingEnded()
        assertEquals(false, auto)
        // The demo comes back from the background with the game on top: its screen starts again.
        popups.stopped()
        popups.started()
        assertEquals(false, auto)
        popups.stopped()
        assertEquals(true, auto)
        // An ending with no opening changes nothing.
        popups.openingEnded()
        assertEquals(true, auto)
    }

    @Test
    fun `a new game screen that takes the place of the old one keeps them off`() {
        popups.opening()
        popups.started()
        popups.opening()
        popups.started()
        popups.stopped()
        assertEquals(false, auto)
        popups.stopped()
        assertEquals(true, auto)
        assertEquals(listOf(false, true), writes)
    }

    @Test
    fun `a game screen that could not start puts them back`() {
        popups.opening()
        popups.openingEnded()
        assertEquals(true, auto)
        assertEquals(listOf(false, true), writes)
    }

    @Test
    fun `popups the app turned off stay off`() {
        auto = false
        popups.started()
        popups.stopped()
        assertEquals(false, auto)
    }

    @Test
    fun `without an SDK nothing is written`() {
        auto = null
        popups.started()
        popups.stopped()
        popups.stopped()
        popups.opening()
        popups.openingEnded()
        assertTrue(writes.isEmpty())
    }
}
