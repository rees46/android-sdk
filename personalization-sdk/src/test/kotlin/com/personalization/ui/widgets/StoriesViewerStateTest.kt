package com.personalization.ui.widgets

import com.personalization.ui.widgets.StoriesViewerState.Move
import com.personalization.ui.widgets.StoriesViewerState.Pause
import com.personalization.ui.widgets.StoriesViewerState.SlideShape
import com.personalization.ui.widgets.StoriesViewerState.StoryShape
import com.personalization.ui.widgets.StoriesViewerState.Zone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The viewer's navigation, pause and seen logic, without any view. */
class StoriesViewerStateTest {

    private val seen = MemorySeen()

    @Test
    fun `a fresh story opens at the server start position and is not seen until it settles`() {
        val state = state(story(1, slides = 3, startPosition = 1))
        assertEquals(1, state.slideIndex)
        assertTrue(seen.seen(1).isEmpty())

        assertTrue(state.enter())
        assertEquals(setOf("1_1"), seen.seen(1))
        // Entering twice (adapter bind + page settle) starts the slide once.
        assertFalse(state.enter())
    }

    @Test
    fun `a partly seen story opens at its first unseen slide, a viewed one at the start`() {
        seen.markSeen(1, "1_0")
        seen.markSeen(1, "1_2")
        assertEquals(1, state(story(1, slides = 4, startPosition = 3)).slideIndex)

        listOf("1_1", "1_3").forEach { seen.markSeen(1, it) }
        assertEquals(0, state(story(1, slides = 4, startPosition = 3)).slideIndex)
        assertEquals(0, state(story(2, slides = 4, startPosition = 3, viewed = true)).slideIndex)
    }

    // --- API v3: start_position and viewed as the web SDK (R8) ----------------------------------------

    @Test
    fun `on api v3 a story opens at its start_position whatever was seen, and the position follows the slides`() {
        seen.markSeen(1, "1_0")
        val state = StoriesViewerState(listOf(story(1, slides = 4, startPosition = 2, viewed = true), story(2, slides = 2, startPosition = 1)), seen, 0, feedPositions = true)
        assertEquals(2, state.slideIndex)
        assertEquals(1, state.startSlideOf(1))
        state.enter()
        assertEquals(setOf("1_0"), seen.seen(1))
        state.next()
        assertEquals(3, state.positionOf(0))
        state.previous()
        state.previous()
        assertEquals(1, state.positionOf(0))
        assertTrue("going back views nothing", state.leftForward.isEmpty())
    }

    @Test
    fun `on api v3 a story is viewed when it is left forward, played to its end it opens from the start`() {
        val state = StoriesViewerState(listOf(story(1, slides = 2), story(2, slides = 2), story(3, slides = 1)), seen, 0, feedPositions = true)
        state.enter()
        state.next()
        assertEquals(Move.Story(1), state.next())
        assertEquals(setOf(0), state.leftForward)
        assertEquals(0, state.positionOf(0))

        // A swipe to the next story: viewed, its position stays where it was.
        state.selectStory(1)
        state.enter()
        state.next()
        state.selectStory(2)
        assertEquals(setOf(0, 1), state.leftForward)
        assertEquals(1, state.positionOf(1))

        // Back to a story or to the one the host opens — not viewed.
        state.enter()
        state.selectStory(1)
        assertEquals(setOf(0, 1), state.leftForward)
        state.enter()
        assertEquals(Move.Story(2), state.jumpTo(2))
        state.selectStory(2)
        assertEquals(setOf(0, 1), state.leftForward)
        // The last story played to its end closes the viewer, viewed.
        state.enter()
        assertEquals(Move.Close, state.next())
        assertEquals(setOf(0, 1, 2), state.leftForward)
    }

    // --- API v3: slides the web SDK skips (no image, no video, no product element) ---------------------

    @Test
    fun `on api v3 a skipped slide is passed forward and stepped over backward, its segment stays`() {
        // Slides 0 and 3 are shown, 1 and 2 are skipped.
        val state = v3(skipping(1, "SKKS"), skipping(2, "S"))
        state.enter()
        assertEquals(0, state.slideIndex)
        assertEquals(Move.Slide, state.next())
        assertEquals("the progress keeps all four segments, the skipped ones filled", 3, state.slideIndex)
        assertEquals(4, state.story!!.slides.size)
        assertEquals(3, state.positionOf(0))

        assertEquals(Move.Slide, state.previous())
        assertEquals("back steps over the skipped slides", 0, state.slideIndex)
        assertEquals(Move.Close, state.previous())
        assertTrue(state.leftForward.isEmpty())
    }

    @Test
    fun `on api v3 start_position on a skipped slide opens the next shown one`() {
        val state = v3(skipping(1, "SKS", startPosition = 1))
        assertEquals(2, state.slideIndex)
        assertEquals(2, state.startSlideOf(0))
        assertFalse(state.closedAtStart)
    }

    @Test
    fun `on api v3 no shown slide after start_position finishes the story, viewed, and the next one opens`() {
        val state = v3(skipping(1, "SK", startPosition = 1), skipping(2, "KS"), skipping(3, "S"))
        assertEquals(1, state.storyIndex)
        assertEquals(1, state.slideIndex)
        assertEquals(setOf(0), state.leftForward)
        assertEquals("played through, it opens from the start next time", 0, state.positionOf(0))

        // The last story played through, the next shown slide is in no story: the viewer closes.
        val last = v3(skipping(1, "S"), skipping(2, "SK", startPosition = 1), start = 1)
        assertTrue(last.closedAtStart)
        assertEquals(setOf(1), last.leftForward)
    }

    @Test
    fun `on api v3 a story with only skipped slides is passed forward and viewed, the last one closes`() {
        val state = v3(skipping(1, "S"), skipping(2, "KK"), skipping(3, "K"), skipping(4, "KS"))
        state.enter()
        assertEquals(Move.Story(3), state.next())
        assertEquals(setOf(0, 1, 2), state.leftForward)
        state.selectStory(3)
        state.enter()
        assertEquals(1, state.slideIndex)
        assertEquals(Move.Close, state.next())

        // Opened on such a story: it is viewed, the viewer starts on the next one.
        val opened = v3(skipping(1, "K"), skipping(2, "S"))
        assertEquals(1, opened.storyIndex)
        assertEquals(setOf(0), opened.leftForward)
        // Nothing to show at all: the viewer closes without showing anything.
        val nothing = v3(skipping(1, "KK"), skipping(2, "K"))
        assertTrue(nothing.closedAtStart)
        assertEquals(setOf(0, 1), nothing.leftForward)
    }

    @Test
    fun `on api v3 back from a story steps over the stories with nothing to show, viewed, none before closes`() {
        val state = v3(skipping(1, "SS"), skipping(2, "K"), skipping(3, "S"), start = 2)
        state.enter()
        assertEquals(Move.Story(0), state.previous())
        assertEquals("stepped over backward, viewed as when passed forward", setOf(1), state.leftForward)
        assertEquals(0, state.positionOf(1))

        val first = v3(skipping(1, "K"), skipping(2, "S"), start = 1)
        first.enter()
        assertEquals(Move.Close, first.previous())
        assertEquals(setOf(0), first.leftForward)
    }

    @Test
    fun `on api v3 the pager settling on a story with nothing to show passes it on`() {
        val state = v3(skipping(1, "S"), skipping(2, "K"), skipping(3, "S"), skipping(4, "K"))
        state.enter()
        assertEquals(null, state.passThrough())
        // A swipe forward onto it: viewed, on to the next story.
        state.selectStory(1)
        assertEquals(Move.Story(2), state.passThrough())
        assertEquals(setOf(0, 1), state.leftForward)
        state.selectStory(2)
        state.enter()
        // A swipe back onto it: stepped over backward, viewed as when passed forward.
        val back = v3(skipping(1, "S"), skipping(2, "K"), skipping(3, "S"), start = 2)
        back.enter()
        back.selectStory(1)
        assertEquals(Move.Story(0), back.passThrough())
        assertEquals(setOf(1), back.leftForward)
        // Nothing to open before it: the viewer closes.
        val none = v3(skipping(1, "K"), skipping(2, "K"), skipping(3, "S"), start = 2)
        none.enter()
        none.selectStory(1)
        assertEquals(Move.Close, none.passThrough())
        assertEquals(setOf(0, 1), none.leftForward)
        // The host opens it: as the web SDK, viewed and on to the next one, here none — close.
        state.selectStory(2)
        assertEquals(Move.Story(3), state.jumpTo(3))
        state.selectStory(3)
        assertEquals(Move.Close, state.passThrough())
        assertTrue(3 in state.leftForward)
    }

    @Test
    fun `on api v3 the link's slide sets only the first open, a skipped one hands over to the next shown`() {
        val state = StoriesViewerState(listOf(skipping(1, "SKSS")), seen, 0, startSlide = 1, feedPositions = true)
        assertEquals(2, state.slideIndex)
        state.enter()
        state.next()
        assertEquals("the position follows the session from there", 3, state.positionOf(0))

        val none = StoriesViewerState(listOf(skipping(1, "SK")), seen, 0, startSlide = 1, feedPositions = true)
        assertTrue(none.closedAtStart)
        assertEquals(setOf(0), none.leftForward)
    }

    @Test
    fun `on api v3 the preload looks past the skipped slides and stories`() {
        val state = v3(skipping(1, "SKS"), skipping(2, "K"), skipping(3, "KS"))
        state.enter()
        assertEquals(0 to 2, state.upcoming())
        state.next()
        assertEquals(2 to 1, state.upcoming())
    }

    @Test
    fun `on api v3 leaving the last story by a forward swipe views it and closes, its position stays`() {
        val state = v3(skipping(1, "SS"), skipping(2, "SSS"), start = 1)
        state.enter()
        state.next()
        assertEquals(Move.Close, state.leaveLast())
        assertEquals(setOf(1), state.leftForward)
        assertEquals(1, state.positionOf(1))
        assertFalse(state.isRunning)
    }

    @Test
    fun `the start position is clamped to the slides`() {
        assertEquals(2, state(story(1, slides = 3, startPosition = 9)).slideIndex)
    }

    @Test
    fun `tap zones are thirds, the centre does nothing and RTL mirrors the edges`() {
        assertEquals(Zone.PREVIOUS, StoriesViewerState.zone(10f, 300, rtl = false))
        assertEquals(Zone.CENTER, StoriesViewerState.zone(150f, 300, rtl = false))
        assertEquals(Zone.NEXT, StoriesViewerState.zone(290f, 300, rtl = false))
        assertEquals(Zone.NEXT, StoriesViewerState.zone(10f, 300, rtl = true))
        assertEquals(Zone.PREVIOUS, StoriesViewerState.zone(290f, 300, rtl = true))

        val state = entered(story(1, slides = 3))
        assertEquals(Move.None, state.tap(Zone.CENTER))
        assertEquals(0, state.slideIndex)
    }

    @Test
    fun `next walks the slides, then the stories, then closes`() {
        val state = entered(story(1, slides = 2), story(2, slides = 1))
        assertEquals(Move.Slide, state.tap(Zone.NEXT))
        assertEquals(1, state.slideIndex)
        assertEquals(Move.Story(1), state.tap(Zone.NEXT))
        // Leaving the story stops its clock until the pager settles on the next one.
        assertFalse(state.isRunning)

        state.selectStory(1)
        state.enter()
        assertEquals(Move.Close, state.next())
    }

    @Test
    fun `previous on the first slide of the first story restarts it`() {
        val state = entered(story(1, slides = 2))
        state.mediaReady()
        state.tick(1500)
        assertEquals(Move.Restart, state.previous())
        assertEquals(0, state.slideIndex)
        assertEquals(0L, state.elapsedMs)
        assertTrue(state.isRunning)
    }

    @Test
    fun `on api v3 previous on the first slide of the first story closes the viewer, as the web SDK`() {
        val state = StoriesViewerState(listOf(story(1, slides = 2), story(2, slides = 2)), seen, 0, feedPositions = true)
        state.enter()
        assertEquals(Move.Close, state.previous())
        assertFalse(state.isRunning)
        assertTrue("going back views nothing", state.leftForward.isEmpty())

        // From a later story it goes back a story, as before.
        val later = StoriesViewerState(listOf(story(1, slides = 2), story(2, slides = 2)), seen, 1, feedPositions = true)
        later.enter()
        assertEquals(Move.Story(0), later.previous())
    }

    @Test
    fun `previous on the first slide of a later story goes back a story`() {
        val state = entered(story(1, slides = 2), story(2, slides = 2), start = 1)
        assertEquals(Move.Story(0), state.previous())
    }

    @Test
    fun `swiping back into a story applies the start rule`() {
        val state = entered(story(1, slides = 3), story(2, slides = 2))
        state.next()
        state.selectStory(1)
        state.enter()
        state.selectStory(0)
        // Slides 0 and 1 of the first story were seen: it reopens at slide 2.
        assertEquals(2, state.slideIndex)
        assertFalse(state.entered)
    }

    @Test
    fun `the clock runs only when the media is ready and nothing pauses it`() {
        val state = entered(story(1, slides = 2, durationMs = 5000))
        assertTrue(state.isPaused(Pause.LOADING))
        assertEquals(Move.None, state.tick(6000))
        assertEquals(0L, state.elapsedMs)

        state.mediaReady()
        state.tick(2000)
        assertEquals(0.4f, state.progress, 0.001f)

        for (reason in listOf(Pause.HOLD, Pause.DRAG, Pause.SHEET, Pause.BACKGROUND, Pause.HOST)) {
            assertTrue(state.setPaused(reason, true))
            assertEquals(Move.None, state.tick(10_000))
            assertTrue(state.setPaused(reason, false))
        }
        assertEquals(2000L, state.elapsedMs)

        assertEquals(Move.Slide, state.tick(3000))
        assertEquals(1, state.slideIndex)
    }

    @Test
    fun `a background pause survives a slide change`() {
        val state = entered(story(1, slides = 3))
        state.mediaReady()
        state.setPaused(Pause.BACKGROUND, true)
        state.next()
        state.mediaReady()
        assertFalse(state.isRunning)
        state.setPaused(Pause.BACKGROUND, false)
        assertTrue(state.isRunning)
    }

    @Test
    fun `the player keeps playing while loading but stops for a hold`() {
        val state = entered(story(1, slides = 1))
        assertTrue(state.playerShouldPlay)
        state.buffering(true)
        assertTrue(state.playerShouldPlay)
        assertFalse(state.isRunning)
        state.setPaused(Pause.HOLD, true)
        assertFalse(state.playerShouldPlay)
    }

    @Test
    fun `a video slide follows the player and ends with the video`() {
        val state = entered(story(1, slides = 2, durationMs = 10_000))
        state.mediaReady(videoDurationMs = 30_000)
        assertEquals(StoriesViewerState.Clock.PLAYER, state.clock)
        // Timer ticks do not move a video slide: only the playback position does.
        assertEquals(Move.None, state.tick(20_000))
        state.videoPosition(15_000)
        assertEquals(0.5f, state.progress, 0.001f)
        assertEquals(Move.Slide, state.mediaEnded())
    }

    @Test
    fun `a video of unknown length falls back to the admin duration`() {
        val state = entered(story(1, slides = 2, durationMs = 4000))
        state.mediaReady(videoDurationMs = null)
        assertEquals(StoriesViewerState.Clock.TIMER, state.clock)
        assertEquals(Move.Slide, state.tick(4000))
    }

    @Test
    fun `a gif slide lasts the longer of its loop and the admin duration`() {
        val longer = entered(story(1, slides = 2, durationMs = 5000))
        longer.mediaReady(animationLoopMs = 8000)
        assertEquals(StoriesViewerState.Clock.TIMER, longer.clock)
        assertEquals(Move.None, longer.tick(5000))
        assertEquals(Move.Slide, longer.tick(3000))

        val shorter = entered(story(2, slides = 2, durationMs = 5000))
        shorter.mediaReady(animationLoopMs = 700)
        assertEquals(Move.Slide, shorter.tick(5000))
    }

    @Test
    fun `a gif slide keeps its length on restart and measures it again after a retry`() {
        val state = entered(story(1, slides = 2, durationMs = 5000))
        state.mediaReady(animationLoopMs = 8000)
        state.tick(6000)
        assertEquals(Move.Restart, state.previous())
        assertEquals(8000L, state.durationMs)

        state.mediaFailed()
        state.retry()
        assertEquals(5000L, state.durationMs)
        state.mediaReady(animationLoopMs = 8000)
        assertEquals(8000L, state.durationMs)
    }

    @Test
    fun `a failed media pauses the slide until retried`() {
        val state = entered(story(1, slides = 2))
        state.mediaFailed()
        assertTrue(state.hasError)
        assertFalse(state.isRunning)
        assertEquals(Move.None, state.tick(60_000))

        state.retry()
        assertFalse(state.hasError)
        assertTrue(state.isPaused(Pause.LOADING))
        state.mediaReady()
        assertTrue(state.isRunning)
    }

    @Test
    fun `an open sheet blocks taps, closes on a tap or back, and resets on a slide change`() {
        val state = entered(story(1, slides = 3))
        state.mediaReady()
        state.setSheet(true)
        assertFalse(state.isRunning)

        assertEquals(Move.CloseSheet, state.tap(Zone.NEXT))
        assertEquals(0, state.slideIndex)
        assertFalse(state.sheetOpen)
        assertTrue(state.isRunning)

        state.setSheet(true)
        assertEquals(Move.CloseSheet, state.back())
        assertEquals(Move.Close, state.back())

        state.setSheet(true)
        state.next()
        assertFalse(state.sheetOpen)
        assertFalse(state.isPaused(Pause.SHEET))
    }

    @Test
    fun `opening another story from the host pages there inside the open viewer`() {
        seen.markSeen(3, "3_0")
        val state = entered(story(1, slides = 2), story(2, slides = 2), story(3, slides = 3))
        state.mediaReady()
        state.setSheet(true)

        assertEquals(Move.Story(2), state.jumpTo(2))
        assertFalse(state.sheetOpen)
        // The clock stands until the pager settles on the new story.
        assertFalse(state.isRunning)
        assertEquals(Move.None, state.tick(StoriesMapping.DEFAULT_DURATION_MS))

        state.selectStory(2)
        assertTrue(state.enter())
        assertEquals(1, state.slideIndex)
    }

    @Test
    fun `opening the current or a missing story from the host changes nothing`() {
        val state = entered(story(1, slides = 2), story(2, slides = 2))
        assertEquals(Move.None, state.jumpTo(0))
        assertEquals(Move.None, state.jumpTo(5))
        assertTrue(state.entered)
    }

    @Test
    fun `the time is up only once per slide`() {
        val state = entered(story(1, slides = 1), story(2, slides = 1))
        state.mediaReady()
        assertEquals(Move.Story(1), state.tick(StoriesMapping.DEFAULT_DURATION_MS))
        assertEquals(Move.None, state.tick(16))
    }

    @Test
    fun `a story without slides does not crash the state`() {
        val state = StoriesViewerState(listOf(StoryShape(1, emptyList())), seen)
        assertFalse(state.enter())
        assertEquals(Move.Close, state.next())
        assertEquals(Move.None, state.tick(1000))
    }

    @Test
    fun `a shared link opens its slide past the first unseen rule, a missing slide opens the first`() {
        seen.markSeen(1, "1_0")
        assertEquals(1, state(story(1, slides = 4, startPosition = 2)).slideIndex)

        assertEquals(2, StoriesViewerState(listOf(story(1, slides = 4, startPosition = 2)), seen, 0, startSlide = 2).slideIndex)
        assertEquals(0, StoriesViewerState(listOf(story(1, slides = 4)), seen, 0, startSlide = 9).slideIndex)
        // Other stories still open by the rule.
        val state = StoriesViewerState(listOf(story(2, slides = 3), story(1, slides = 4)), seen, 0, startSlide = 2)
        assertEquals(2, state.slideIndex)
        assertEquals(1, state.startSlideOf(1))
    }

    @Test
    fun `the share sheet pauses the clock and the video, closing it lets the slide go on`() {
        val state = entered(story(1, slides = 2))
        state.mediaReady()
        state.tick(1000)

        state.setPaused(Pause.SHARE, true)
        assertFalse(state.isRunning)
        assertFalse(state.playerShouldPlay)
        assertEquals(Move.None, state.tick(StoriesMapping.DEFAULT_DURATION_MS))

        state.setPaused(Pause.SHARE, false)
        assertTrue(state.isRunning)
        state.tick(1000)
        assertEquals(2000, state.elapsedMs)
    }

    // --- DEV-4921: complete and the progress of the slide left -------------------------------------------

    @Test
    fun `the last slide played to its end or tapped forward completes the story, on both feeds`() {
        for (v3 in listOf(false, true)) {
            val completed = mutableListOf<Int>()
            val state = StoriesViewerState(listOf(story(1, slides = 2), story(2, slides = 1)), seen, 0, feedPositions = v3, onComplete = { completed += it })
            state.enter()
            state.setPaused(Pause.LOADING, false)
            assertEquals(Move.Slide, state.tick(StoriesMapping.DEFAULT_DURATION_MS))
            assertTrue("a slide that is not the last completes nothing", completed.isEmpty())
            state.setPaused(Pause.LOADING, false)
            assertEquals(Move.Story(1), state.tick(StoriesMapping.DEFAULT_DURATION_MS))
            assertEquals(listOf(0), completed)
            state.selectStory(1)
            state.enter()
            assertEquals(Move.Close, state.tap(Zone.NEXT))
            assertEquals(listOf(0, 1), completed)
        }
    }

    @Test
    fun `a swipe to the next story or off the last one, back and a jump complete nothing`() {
        val completed = mutableListOf<Int>()
        val state = StoriesViewerState(listOf(story(1, slides = 1), story(2, slides = 1), story(3, slides = 1)), seen, 0, feedPositions = true, onComplete = { completed += it })
        state.enter()
        state.selectStory(1)
        state.enter()
        state.previous()
        state.jumpTo(2)
        state.selectStory(2)
        state.enter()
        state.leaveLast()
        assertTrue(completed.isEmpty())
    }

    @Test
    fun `the progress of the slide left stays for its view_time, a newer slide does not change it`() {
        val state = entered(story(1, slides = 3, durationMs = 4000))
        state.setPaused(Pause.LOADING, false)
        val first = state.slideSeq
        state.tick(1000)
        assertEquals(0.25f, state.progressOf(first), 0.001f)

        state.next()
        val second = state.slideSeq
        assertEquals(0.25f, state.progressOf(first), 0.001f)
        assertEquals(0f, state.progressOf(second), 0.001f)
        state.setPaused(Pause.LOADING, false)
        state.tick(4000)
        assertEquals(1f, state.progressOf(second), 0.001f)
        assertEquals(0f, state.progressOf(first), 0.001f)
    }

    private fun state(vararg stories: StoryShape, start: Int = 0) = StoriesViewerState(stories.toList(), seen, start)

    private fun entered(vararg stories: StoryShape, start: Int = 0) =
        state(*stories, start = start).also { it.enter() }

    private fun story(
        id: Int,
        slides: Int,
        startPosition: Int = 0,
        viewed: Boolean = false,
        durationMs: Long = StoriesMapping.DEFAULT_DURATION_MS
    ) = StoryShape(id, List(slides) { SlideShape("${id}_$it", durationMs) }, viewed, startPosition)

    private fun v3(vararg stories: StoryShape, start: Int = 0) = StoriesViewerState(stories.toList(), seen, start, feedPositions = true)

    /** A story whose slides are shown (`S`) or skipped (`K`), as [pattern] says. */
    private fun skipping(id: Int, pattern: String, startPosition: Int = 0) =
        StoryShape(id, pattern.mapIndexed { index, kind -> SlideShape("${id}_$index", StoriesMapping.DEFAULT_DURATION_MS, skipped = kind == 'K') }, false, startPosition)

    private class MemorySeen : SeenSlides {
        private val map = HashMap<Int, MutableSet<String>>()
        override fun seen(storyId: Int): Set<String> = map[storyId].orEmpty()
        override fun markSeen(storyId: Int, slideId: String) {
            map.getOrPut(storyId) { HashSet() }.add(slideId)
        }
    }
}
