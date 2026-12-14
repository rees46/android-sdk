package com.personalization.ui.widgets

import android.content.Context
import android.graphics.Outline
import android.graphics.Rect
import android.view.TextureView
import android.view.View
import android.view.ViewOutlineProvider
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import com.personalization.ui.components.PersonalizationStoriesBar
import com.personalization.ui.components.PersonalizationStoryPreview

/** Плеер одного видео-превью ленты (DEV-4943); в тестах подменяется. */
@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
internal interface StoryAvatarPlayer {
    fun play()
    fun pause()
    fun release()

    interface Listener {
        /** Показан первый кадр: постер можно убрать. */
        fun onFirstFrame()

        /** Видео не загрузилось или не декодируется: остаётся постер. */
        fun onError()
    }

    fun interface Factory {
        fun create(context: Context, url: String, surface: TextureView, frame: AspectRatioFrameLayout, listener: Listener): StoryAvatarPlayer
    }
}

/**
 * ExoPlayer видео-превью: без звука (звуковая дорожка выключена, громкость 0, аудиофокус не берётся), по кругу,
 * через дисковый кэш сторис. Видео обрезается по кругу обложки (`object-fit: cover`).
 */
@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
internal class StoryAvatarExoPlayer(
    context: Context,
    url: String,
    surface: TextureView,
    private val frame: AspectRatioFrameLayout,
    private val listener: StoryAvatarPlayer.Listener
) : StoryAvatarPlayer, Player.Listener {

    val exo: ExoPlayer = ExoPlayer.Builder(context.applicationContext)
        .setMediaSourceFactory(StoriesMediaCache.mediaSourceFactory(context))
        .build()

    init {
        // The default ExoPlayer takes no audio focus; no audio track is decoded at all.
        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).build()
        exo.volume = 0f
        exo.repeatMode = Player.REPEAT_MODE_ONE
        exo.addListener(this)
        exo.setVideoTextureView(surface)
        exo.setMediaItem(MediaItem.fromUri(url))
        exo.prepare()
    }

    override fun play() {
        exo.playWhenReady = true
    }

    override fun pause() {
        exo.playWhenReady = false
    }

    override fun release() {
        exo.removeListener(this)
        exo.release()
    }

    override fun onRenderedFirstFrame() = listener.onFirstFrame()

    override fun onPlayerError(error: PlaybackException) = listener.onError()

    override fun onVideoSizeChanged(videoSize: VideoSize) {
        if (videoSize.width > 0 && videoSize.height > 0) {
            frame.setAspectRatio(videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height)
        }
    }
}

/**
 * Видео-превью кампаний ленты (DEV-4943, контракт `avatar_video.md`, модуль `stories-avatar` веб-SDK). Видео играет
 * в обложке без звука и по кругу, картинка `avatar` — постер до первого кадра и при ошибке.
 *
 * - Плеер есть только у видимых на экране превью: ушло за край ленты (или экрана) — плеер отдан, видео не грузится,
 *   пока превью не видно. Плееров не больше, чем видимых превью с видео.
 * - Приложение в фоне (окно не видно), лента отцеплена или открыт плеер сторис ([suspended]) — видео на паузе.
 * - Не играет совсем, только `avatar`: «Удалить анимации» (animator duration scale 0), Data Saver, 2G/3G ([allowed]).
 * - Видео с ошибкой больше не пробуется до новой ленты.
 */
@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
internal class StoryAvatarVideos(
    private val bar: PersonalizationStoriesBar,
    /** Ссылка на видео превью [index]; пусто — нет. */
    private val videoOf: (index: Int) -> String
) {

    /** Создаёт плеер; в тестах подменяется. */
    var factory: StoryAvatarPlayer.Factory = StoryAvatarPlayer.Factory { context, url, surface, frame, listener ->
        StoryAvatarExoPlayer(context, url, surface, frame, listener)
    }

    /** Можно ли сейчас играть превью: нет «Удалить анимации», Data Saver, 2G/3G. */
    var allowed: (Context) -> Boolean = { context -> !StoriesAppearance.reducedMotion(context) && !StoriesNetwork.isSlow(context, threeG = true) }

    /** Видео стоит на паузе: открыт плеер сторис и т. п. */
    var suspended = false
        set(value) {
            if (field == value) return
            field = value
            update()
        }

    /** Окно ленты видно (`onWindowVisibilityChanged`): приложение не в фоне. */
    var windowVisible = true
        set(value) {
            if (field == value) return
            field = value
            update()
        }

    private class Cell(val url: String, val player: StoryAvatarPlayer, val video: View)

    private val cells = HashMap<PersonalizationStoryPreview, Cell>()
    private val failed = HashSet<String>()
    private var attached = false
    private var observer: ViewTreeObserver? = null
    private val rect = Rect()
    private val onScroll = ViewTreeObserver.OnScrollChangedListener { update() }
    private val onLayout = ViewTreeObserver.OnGlobalLayoutListener { update() }

    /** Сколько плееров живо. */
    val playerCount: Int get() = cells.size

    /** Сколько раз плееры приводились к экрану ([update]); для тестов. */
    internal var updates = 0
        private set

    init {
        bar.onRendered = { update() }
        bar.onScrolled = { update() }
    }

    /**
     * Лента в окне: слушатели прокрутки и раскладки — на [observer] окна, который ленте отдаёт её
     * `onAttachedToWindow`. Не на `bar`: тот прицепляется позже ленты и отцепляется раньше, и его наблюдатель в эти
     * моменты — свой, временный; снятые с него слушатели оставались бы в окне и копились с каждым возвратом ленты.
     */
    fun attach(observer: ViewTreeObserver) {
        if (attached) return
        attached = true
        this.observer = observer
        observer.addOnScrollChangedListener(onScroll)
        observer.addOnGlobalLayoutListener(onLayout)
        update()
    }

    /** Лента уходит из окна: [observer] — тот же наблюдатель окна, из её `onDetachedFromWindow`. */
    fun detach(observer: ViewTreeObserver) {
        if (!attached) return
        attached = false
        val added = this.observer
        this.observer = null
        listOfNotNull(added, observer).distinct().filter { it.isAlive }.forEach {
            it.removeOnScrollChangedListener(onScroll)
            it.removeOnGlobalLayoutListener(onLayout)
        }
        releaseAll()
    }

    /** Новая лента: ошибки прошлой забыты. */
    fun reset() {
        failed.clear()
        update()
    }

    /** Привести плееры к тому, что видно. */
    fun update() {
        updates++
        val previews = bar.previews
        // Previews of an old render or of a campaign without the video now.
        cells.keys.filter { preview -> previews.indexOf(preview).let { it < 0 || videoOf(it) != cells.getValue(preview).url } }.forEach(::release)
        if (!attached || !bar.isAttachedToWindow) {
            releaseAll()
            return
        }
        val playing = windowVisible && bar.isShown && !suspended
        val visible = previews.indices.filter { index ->
            val url = videoOf(index)
            url.isNotEmpty() && url !in failed && isOnScreen(previews[index])
        }
        cells.keys.filter { preview -> previews.indexOf(preview) !in visible }.forEach(::release)
        if (!playing) {
            cells.values.forEach { it.player.pause() }
            return
        }
        val wanted = visible.filter { previews[it] !in cells }
        if (wanted.isNotEmpty() && !allowed(bar.context)) {
            releaseAll()
            return
        }
        wanted.forEach { index -> start(previews[index], videoOf(index)) }
        cells.values.forEach { it.player.play() }
    }

    private fun isOnScreen(preview: View): Boolean =
        preview.isShown && preview.width > 0 && preview.getGlobalVisibleRect(rect) && rect.width() > 0 && rect.height() > 0

    private fun start(preview: PersonalizationStoryPreview, url: String) {
        val context = bar.context
        val surface = TextureView(context)
        val frame = AspectRatioFrameLayout(context).apply {
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            addView(surface, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        }
        // The circle of the cover, as the picture is drawn.
        val video = FrameLayout(context).apply {
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) = outline.setOval(0, 0, view.width, view.height)
            }
            clipToOutline = true
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            addView(frame, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT, android.view.Gravity.CENTER))
        }
        preview.cover.setVideoView(video)
        preview.cover.showPoster(true)
        lateinit var cell: Cell
        val player = factory.create(context, url, surface, frame, object : StoryAvatarPlayer.Listener {
            override fun onFirstFrame() {
                if (cells[preview] === cell) preview.cover.showPoster(false)
            }

            override fun onError() {
                if (cells[preview] !== cell) return
                failed += url
                release(preview)
            }
        })
        cell = Cell(url, player, video)
        cells[preview] = cell
    }

    private fun release(preview: PersonalizationStoryPreview) {
        val cell = cells.remove(preview) ?: return
        cell.player.release()
        if (preview.cover.videoView === cell.video) preview.cover.setVideoView(null)
    }

    private fun releaseAll() {
        cells.keys.toList().forEach(::release)
    }
}
