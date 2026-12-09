package com.personalization.ui.widgets

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.os.Build
import android.os.Handler
import android.telephony.TelephonyManager
import com.personalization.stories.models.Slide
import com.personalization.stories.models.Story
import com.personalization.ui.widgets.StoriesFeedSettings.CloseSwipe
import com.personalization.ui.widgets.StoriesFeedSettings.SlowNetworkVideo
import com.personalization.ui.widgets.StoriesFeedSettings.ViewedOrder

/**
 * Поведение плеера из темы блока (DEV-4870, контракт `player_behavior.md`, модуль `stories-player` веб-SDK):
 * направление свайпа закрытия, постер видео на медленной сети, просмотренные кампании в конец ленты.
 * Умолчания сохраняют прежнее поведение, кроме медленной сети: там видео раньше просто зависало.
 */
internal object StoriesPlayerBehavior {

    /** Видео без данных столько — постер, и следующие видео этого открытия плеера тоже, мс. */
    const val VIDEO_WAIT_MS = 3_000L

    /** Видео с данными, но не начавшееся за столько, — постер только у этого слайда, мс. */
    const val VIDEO_MAX_WAIT_MS = 10_000L

    /** Свайп вниз закрывает плеер: `any` или `down`. */
    fun closesDown(settings: StoriesFeedSettings): Boolean = settings.closeSwipe != CloseSwipe.UP

    /** Свайп вверх закрывает плеер: `any` или `up`. */
    fun closesUp(settings: StoriesFeedSettings): Boolean = settings.closeSwipe != CloseSwipe.DOWN

    /**
     * Видео-слайд можно показать постером: API v3, тема разрешает (`slow_network_video: poster`) и постер
     * (`preview`) задан. На старой ленте настроек нет — видео играет, как раньше.
     */
    fun canUsePoster(settings: StoriesFeedSettings, slide: Slide, v3: Boolean): Boolean =
        v3 && slide.type == StoriesMapping.TYPE_VIDEO && slide.preview.isNotEmpty() && settings.slowNetworkVideo == SlowNetworkVideo.POSTER

    /** Показать видео-слайд постером сразу: сеть известна как медленная ([slow]) и постер можно. */
    fun usePoster(settings: StoriesFeedSettings, slide: Slide, v3: Boolean, slow: Boolean): Boolean =
        slow && canUsePoster(settings, slide, v3)

    /**
     * Порядок ленты при `viewed_order: end`, как `orderViewed` веб-SDK: закреплённые первыми в своём порядке, затем
     * непросмотренные, затем просмотренные. Просмотренные после прошлой перестановки (их нет в [viewedBefore])
     * уходят в самый конец; `null` — все просмотренные старые. Внутри групп порядок сохраняется. `keep` — тот же
     * список.
     */
    fun orderViewed(settings: StoriesFeedSettings, stories: List<Story>, viewedBefore: Set<Int>? = null): List<Story> {
        if (settings.viewedOrder != ViewedOrder.END) return stories
        fun rank(story: Story): Int = when {
            story.isPinned -> 0
            !story.isViewed -> 1
            viewedBefore == null || story.id in viewedBefore -> 2
            else -> 3
        }
        // sortedBy is stable: the order inside a group is kept.
        return stories.sortedBy(::rank)
    }

    /** Id просмотренных кампаний ленты. */
    fun viewedIds(stories: List<Story>): Set<Int> = stories.filter { it.isViewed }.mapTo(HashSet()) { it.id }
}

/**
 * Медленная сеть, известная заранее (DEV-4951): режим экономии трафика (Data Saver) на тарифицируемой сети или
 * сотовая 2G — GPRS, EDGE, CDMA, 1xRTT, iDEN, GSM. 3G не считается: на нём видео обычно играет. Видео тогда не
 * грузится вовсе. Ошибка системы — не медленная: ложное срабатывание отключило бы видео у всех.
 */
internal object StoriesNetwork {

    @SuppressLint("InlinedApi")
    private val SLOW_TYPES = setOf(
        TelephonyManager.NETWORK_TYPE_GPRS,
        TelephonyManager.NETWORK_TYPE_EDGE,
        TelephonyManager.NETWORK_TYPE_CDMA,
        TelephonyManager.NETWORK_TYPE_1xRTT,
        TelephonyManager.NETWORK_TYPE_IDEN,
        TelephonyManager.NETWORK_TYPE_GSM
    )

    fun isSlow(context: Context): Boolean = runCatching {
        val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && connectivity.isActiveNetworkMetered &&
            connectivity.restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED
        ) return true
        // The type of the cellular network without READ_PHONE_STATE, which TelephonyManager.dataNetworkType needs.
        @Suppress("DEPRECATION")
        val network = connectivity.activeNetworkInfo
        @Suppress("DEPRECATION")
        network != null && network.isConnected && network.type == ConnectivityManager.TYPE_MOBILE && network.subtype in SLOW_TYPES
    }.getOrDefault(false)
}

/**
 * Наблюдение за стартом видео-слайда (`watchVideoStart` веб-SDK) на любой сети, если она не известна как медленная:
 * данные не приходят [StoriesPlayerBehavior.VIDEO_WAIT_MS] — [onGiveUp] `true` (сеть не тянет, следующие видео — сразу
 * постером); данные идут, но видео не началось за [StoriesPlayerBehavior.VIDEO_MAX_WAIT_MS] — [onGiveUp] `false`
 * (тяжёлый ролик, только этот слайд). Видео пошло ([stop]) — наблюдение кончается. В фоне отсчёт заморожен ([freeze]).
 */
internal class StoryVideoWatch(handler: Handler, private val onGiveUp: (noData: Boolean) -> Unit) {

    private val noData = StoryTimer(handler) { giveUp(true) }
    private val tooLong = StoryTimer(handler) { giveUp(false) }

    val isWatching: Boolean get() = noData.isScheduled || tooLong.isScheduled

    fun start() {
        noData.start(StoriesPlayerBehavior.VIDEO_WAIT_MS)
        tooLong.start(StoriesPlayerBehavior.VIDEO_MAX_WAIT_MS)
    }

    /** Пришли данные видео: ждать следующих — заново. */
    fun data() {
        if (isWatching) noData.start(StoriesPlayerBehavior.VIDEO_WAIT_MS)
    }

    fun stop() {
        noData.cancel()
        tooLong.cancel()
    }

    fun freeze(value: Boolean) {
        noData.freeze(value)
        tooLong.freeze(value)
    }

    private fun giveUp(noData: Boolean) {
        stop()
        onGiveUp(noData)
    }
}
