package com.personalization.ui.widgets

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** `view_time` of stories on API v3 (DEV-4921): the timer on fake clocks, as `ViewTimer` of the web SDK. */
class StoryViewTimerTest {

    private var now = 1_000L
    private val sent = mutableListOf<String>()
    private val timer = StoryViewTimer({ now }) { timing, duration, progress -> sent += "${timing.slideId}:$duration:$progress" }

    private fun slide(id: String, progress: () -> Float = { 0.5f }) = StoryViewTimer.Timing(40, id, progress)

    @Test
    fun `starting the next slide sends the previous one with its time and progress in percent`() {
        timer.start(slide("36") { 1f })
        now += 5_000
        timer.start(slide("37") { 0.333f })
        now += 1_250
        timer.finish()
        timer.finish()

        assertEquals(listOf("36:5000:100", "37:1250:33"), sent)
    }

    @Test
    fun `the time is kept within 0 and an hour, the progress within 0 and 100`() {
        timer.start(slide("36") { 1.7f })
        now += 5_000_000
        timer.start(slide("37") { -0.2f })
        now -= 10
        timer.start(slide("38") { Float.NaN })
        timer.stop()

        assertEquals(listOf("36:3600000:100", "37:0:0", "38:0:0"), sent)
    }

    @Test
    fun `the background sends the slide at once and times it again after the return`() {
        var progress = 0.2f
        timer.start(slide("36") { progress })
        now += 2_000
        timer.suspend()
        assertEquals(listOf("36:2000:20"), sent)

        now += 60_000
        timer.resume()
        now += 1_000
        progress = 0.6f
        timer.finish()
        assertEquals(listOf("36:2000:20", "36:1000:60"), sent)
    }

    @Test
    fun `nothing is timed after the viewer closed, nor resumed after it`() {
        timer.start(slide("36"))
        now += 100
        timer.suspend()
        timer.stop()
        timer.resume()
        now += 100
        timer.finish()
        assertEquals(listOf("36:100:50"), sent)

        sent.clear()
        timer.suspend()
        timer.resume()
        timer.finish()
        assertTrue(sent.isEmpty())
    }
}
