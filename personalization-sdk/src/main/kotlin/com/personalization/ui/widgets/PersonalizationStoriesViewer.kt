package com.personalization.ui.widgets

import android.app.Dialog
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.exoplayer.ExoPlayer
import androidx.viewpager2.widget.ViewPager2
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.engine.GlideException
import com.bumptech.glide.load.resource.gif.GifDrawable
import com.bumptech.glide.request.RequestListener
import com.bumptech.glide.request.target.CustomViewTarget
import com.bumptech.glide.request.target.Target
import com.bumptech.glide.request.transition.Transition
import com.personalization.OnClickListener
import com.personalization.SDK
import com.personalization.LogLevel
import com.personalization.logs.LogCodes
import com.personalization.logs.SdkLogs
import com.personalization.stories.models.Story
import com.personalization.stories.models.StoryReaction
import com.personalization.ui.widgets.StoriesViewerState.Pause
import java.lang.ref.WeakReference

/**
 * Полноэкранный просмотр сторис (V2) — на компонентах кита.
 *
 * Паттерн Stories из Figma (страница 1:32): слайд со скримом, сверху
 * [com.personalization.ui.components.PersonalizationStoryNavigation], дальше по содержимому —
 * карточка товара или текстовые блоки, кнопки и «Используемые товары» (см. [StorySlideView]).
 *
 * Логика — в [StoriesViewerState]: тап по трети ширины, удержание — пауза, свайп вбок —
 * соседняя сторис, вниз — закрыть; сторис открывается с первого невиденного слайда, и
 * увиденное хранится по магазину. Пауза и при уходе в фон, потере фокуса, погасшем экране.
 *
 * Ссылки и товары — через [onClickListener] с контрактом старых сторис: `true` — SDK
 * открывает сам, `false` — хост обработал. Перед переходом просмотр закрывается.
 *
 * Модели — те же, что у старого `StoriesView`: V2 его не трогает.
 */
class PersonalizationStoriesViewer(
    context: Context,
    stories: List<Story>,
    startStory: Int = 0
) : Dialog(context, android.R.style.Theme_Translucent_NoTitleBar) {

    /** Контекст хоста: вьюхи строятся в его теме, чтобы работал брендинг кита. */
    private val hostContext = context

    /** Сторис без слайдов не показываются (C16), кампании-ссылки тоже: по ним только переходят из ленты (DEV-4942). */
    private val stories: List<Story> = stories.filter { it.slidesCount > 0 }
    private var startIndex: Int = stories.getOrNull(startStory)?.let { this.stories.indexOf(it) }?.takeIf { it >= 0 } ?: 0

    /** Код блока — для трекинга. */
    var code: String? = null

    /** Инстанс SDK: трекинг и хранилище увиденного магазина. Без него сторис просто показываются. */
    var sdk: SDK? = null

    /** Магазин для хранилища увиденного, если [sdk] не зарегистрирован в реестре. */
    var shopId: String? = null

    /** Загрузчик картинок; `null` — Glide из SDK. */
    var imageLoader: ((ImageView, String) -> Unit)? = null

    /** Клики по ссылкам и товарам — контракт старых сторис ([OnClickListener]). */
    var onClickListener: OnClickListener? = null

    var promoCaption: CharSequence
    var promoCopiedText: CharSequence
    var productButtonText: CharSequence
    var showProductsText: CharSequence
    var hideProductsText: CharSequence
    var retryText: CharSequence
    var closeLabel: CharSequence
    var soundOnLabel: CharSequence
    var soundOffLabel: CharSequence

    // --- API v3 ------------------------------------------------------------------------------

    /**
     * Хост API v3, с которого пришли сторис: события идут туда же. `null` — старый `track/stories`.
     * Только на нём у слайда со ссылкой есть кнопка «Поделиться»: системное окно с одной ссылкой,
     * слайд стоит, пока окно открыто.
     */
    internal var apiV3Domain: String? = PersonalizationStories.v3Domain()

    /** Ссылка слайда → то, что уходит в окно «Поделиться»; `null` — как есть. Событие `share` то же. */
    var shareUrlTransform: ((String) -> String)? = null

    /** Слайд стартовой сторис в обход «первого непросмотренного» — для ссылки «Поделиться». */
    internal var startSlide: Int? = null

    /** Настройки темы блока из ленты API v3. */
    internal var feedSettings: StoriesFeedSettings = StoriesFeedSettings.DEFAULT

    /**
     * Кампанию сохранили (`true`) или убрали из сохранённых — кнопкой «Сохранить» или [setFavorite]: лента
     * пересчитывает папку «Сохранённые».
     */
    internal var onSavedChange: ((Boolean) -> Unit)? = null

    /**
     * Открытие кампании — `preview_click` с первым показанным слайдом (тап по ленте, `open`, `show`).
     * Кампания по ссылке «Поделиться» его не шлёт: у неё `shared_open`.
     */
    internal var trackOpen: Boolean = true

    /**
     * Куда уходят ответы на опросы слайда (элементы `poll`). `null` — HTTP на хост API v3 сторис;
     * без него опросы не рисуются. Свой — для тестов и офлайн-демо: с ним опросы рисуются и без
     * API v3. Карточка — поверх середины слайда; пока её трогают, пишут в поле или ждут ответа,
     * слайд стоит.
     */
    var pollsTransport: StoriesPollsTransport? = null

    /** Куда уходят ответы виджетов слайда (DEV-4962); `null` — HTTP на хост API v3 ленты. Подменяется в тестах. */
    internal var widgetsTransport: StoriesWidgetsTransport? = null

    /** Кнопка «Поделиться» и заголовок системного окна. */
    var shareLabel: CharSequence

    /** Тексты карточки опроса: «ответить заново», ошибка отправки, кнопка без `submit_label`. */
    var pollReanswerText: CharSequence

    var pollErrorText: CharSequence

    var pollSubmitText: CharSequence

    init {
        val defaults = StoriesTexts.defaults(context)
        promoCaption = defaults.promoCaption
        promoCopiedText = defaults.promoCopiedText
        productButtonText = defaults.productButtonText
        showProductsText = defaults.showProductsText
        hideProductsText = defaults.hideProductsText
        retryText = defaults.retryText
        closeLabel = defaults.closeLabel
        soundOnLabel = defaults.soundOnLabel
        soundOffLabel = defaults.soundOffLabel
        shareLabel = defaults.shareLabel
        pollReanswerText = defaults.pollReanswerText
        pollErrorText = defaults.pollErrorText
        pollSubmitText = defaults.pollSubmitText
    }

    private lateinit var state: StoriesViewerState
    private lateinit var root: StoryDismissLayout
    private lateinit var pager: ViewPager2
    private lateinit var texts: StoriesTexts
    private val pages = HashMap<Int, StoryPage>()
    private val handler = Handler(Looper.getMainLooper())
    private val frameClock = StoryFrameClock(::onFrame)
    private val readyTimer = StoryTimer(handler) { onReadyTimeout() }
    private val videoRetryTimer = StoryTimer(handler) { currentSlideView()?.let(::retry) }
    private val shareTimer = StoryTimer(handler) { endShare() }

    /** Старт видео-слайда, который можно показать постером (DEV-4951). */
    private val videoWatch = StoryVideoWatch(handler) { noData -> giveUpVideo(noData) }

    /** Адрес видео под наблюдением [videoWatch]: байты из сети приходят по нему. */
    @Volatile
    private var watchedVideo: String? = null
    private val videoBytesPending = java.util.concurrent.atomic.AtomicBoolean(false)
    private var videoBytesSubscription: (() -> Unit)? = null

    /**
     * Видео этого открытия плеера не получало данных — следующие видео-слайды сразу постером. Новое открытие —
     * новый просмотр, признак сбрасывается.
     */
    private var slowNetwork = false

    /** Слайды (`сторис:слайд`), чьё видео шло, но не началось за 10 с: только они — постером. */
    private val posterSlides = HashSet<String>()

    /** Медленная сеть, известная заранее (Data Saver, 2G); подменяется в тестах. */
    internal var networkSlow: () -> Boolean = { StoriesNetwork.isSlow(hostContext) }
    private var player: ExoPlayer? = null
    private var playerSlide: StorySlideView? = null
    private var audioFocus: StoriesAudioFocus? = null
    /** Звук: на старой ленте — выбор процесса, на API v3 — своё состояние просмотра ([StoriesSound.v3]). */
    private var sound = StoriesSound()
    private var insets: Insets = Insets.NONE
    private var imeBottom = 0
    private var pollsContext: StoryPollsContext? = null
    private var widgetsContext: StoryWidgetsContext? = null
    private var hostLifecycle: Lifecycle? = null
    private var created = false
    private var dismissed = false
    private var hostStopped = false
    private var windowFocused = true
    private var hostPaused = false
    private var dismissDragging = false
    private var pagerDragging = false

    /** Часы `view_time`; подменяются в тестах. */
    internal var clock: () -> Long = android.os.SystemClock::uptimeMillis

    /** API v3: время на слайде — `view_time`, когда с него ушли или приложение ушло в фон. */
    private val viewTimer = StoryViewTimer({ clock() }) { timing, durationMs, progress ->
        StoriesActions.track(
            sdk, apiV3Domain, code, "view_time", timing.storyId, timing.slideId,
            fields = mapOf("duration" to durationMs, "progress" to progress)
        )
    }

    /** Ждёт `preview_click`: его шлёт первый показанный слайд кампании, открытой хостом или лентой. */
    private var openPending = false

    /** Хоть один слайд был показан: закрытие просмотра — `close`. */
    private var slideShown = false

    /** Окно «Поделиться» запущено; [shareLeft] — фокус уже уходил к нему. */
    private var sharing = false
    private var shareLeft = false

    /**
     * Открыть слайд [slideId] показанной кампании, как `goToSlide` веб-SDK: так переходит вариант виджета (DEV-4962).
     * Перешагнутые слайды остаются пустыми в прогрессе, «назад» возвращает на слайд, с которого перешли. `false` — у
     * кампании нет такого слайда, он уже на экране или просмотр не идёт.
     */
    fun goToSlide(slideId: String): Boolean {
        if (!created || dismissed) return false
        val move = state.goToSlide(slideId)
        if (move == StoriesViewerState.Move.None) return false
        apply(move)
        return true
    }

    /** Поставить просмотр на паузу из кода хоста (B8). */
    fun pause() = setHostPaused(true)

    /** Снять паузу хоста. */
    fun resume() = setHostPaused(false)

    /**
     * Открыть сторис [storyId] в уже открытом просмотре (F11): пейджер листает к ней, просмотр
     * не пересоздаётся. `false` — такой сторис в просмотре нет или он уже закрыт.
     */
    internal fun showStory(storyId: Int): Boolean {
        if (dismissed) return false
        val index = stories.indexOfFirst { it.id == storyId }
        if (index < 0) return false
        if (!created) {
            startIndex = index
            return true
        }
        if (state.sheetOpen) currentSlideView()?.closeSheet()
        val move = state.jumpTo(index)
        if (move != StoriesViewerState.Move.None) openPending = trackOpen
        apply(move)
        return true
    }

    /**
     * Реакция посетителя на кампанию [storyId]: [StoryReaction.LIKE], [StoryReaction.DISLIKE] или `null` —
     * снять. Меняет [Story.reaction] и отправляет `like`, `dislike` или `unlike` (API v3) со слайдом на экране,
     * а у другой кампании — со слайда, с которого она откроется. `false` — её нет в просмотре или он закрыт.
     */
    fun setReaction(storyId: Int, reaction: StoryReaction?): Boolean {
        val index = openIndexOf(storyId) ?: return false
        StoriesActions.react(sdk, apiV3Domain, code, stories[index], reaction, slideIdOf(index))
        updateActions()
        return true
    }

    /**
     * Кампания [storyId] сохранена или нет: [Story.isFavorite] и `favorite` / `unfavorite`, как [setReaction].
     * Лента с папкой «Сохранённые» пересчитывает её.
     */
    fun setFavorite(storyId: Int, favorite: Boolean): Boolean {
        val index = openIndexOf(storyId) ?: return false
        val story = stories[index]
        val changed = story.isFavorite != favorite
        StoriesActions.favorite(sdk, apiV3Domain, code, story, favorite, slideIdOf(index))
        if (changed) onSavedChange?.invoke(favorite)
        updateActions()
        return true
    }

    /** Кнопки плеера на построенных слайдах — по кампаниям. */
    private fun updateActions() {
        pages.values.forEach { it.slideView?.updateActions() }
    }

    private fun openIndexOf(storyId: Int): Int? = if (dismissed) null else stories.indexOfFirst { it.id == storyId }.takeIf { it >= 0 }

    /** Слайд кампании [index]: текущий у текущей, у остальных — стартовый. */
    private fun slideIdOf(index: Int): String {
        val story = stories[index]
        val slide = if (created) slideFor(index) else story.startPosition
        return story.getSlide(slide.coerceIn(0, story.slidesCount - 1)).id
    }

    private fun setHostPaused(paused: Boolean) {
        hostPaused = paused
        if (!created) return
        state.setPaused(Pause.HOST, paused)
        sync()
    }

    internal fun applyTexts(texts: StoriesTexts) {
        promoCaption = texts.promoCaption
        promoCopiedText = texts.promoCopiedText
        productButtonText = texts.productButtonText
        showProductsText = texts.showProductsText
        hideProductsText = texts.hideProductsText
        retryText = texts.retryText
        closeLabel = texts.closeLabel
        soundOnLabel = texts.soundOnLabel
        soundOffLabel = texts.soundOffLabel
        shareLabel = texts.shareLabel
        pollReanswerText = texts.pollReanswerText
        pollErrorText = texts.pollErrorText
        pollSubmitText = texts.pollSubmitText
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        texts = StoriesTexts(
            promoCaption, promoCopiedText, productButtonText, showProductsText, hideProductsText,
            retryText, closeLabel, soundOnLabel, soundOffLabel, shareLabel,
            pollReanswerText, pollErrorText, pollSubmitText
        )
        pollsContext = pollsContext()
        widgetsContext = widgetsContext()
        if (v3) sound = StoriesSound.v3(hostContext, soundShopKey())
        // API v3, как веб-SDK: сторис открывается с `start_position` ленты, своих отметок увиденного нет (R8).
        val seen = if (v3) NoSeenSlides else StoriesSeenStore.forSdk(hostContext, sdk, shopId)
        state = StoriesViewerState(stories.map(::shape), seen, startIndex, startSlide, feedPositions = v3, onComplete = ::onStoryComplete)
        openPending = trackOpen
        state.setPaused(Pause.HOST, hostPaused)
        created = true
        OpenStoriesViewers.add(this)
        // API v3: показывать нечего — окно остаётся прозрачным и закрывается сразу, без чёрного экрана.
        val nothingToShow = state.closedAtStart
        if (!nothingToShow) setupWindow()

        root = StoryDismissLayout(hostContext).apply {
            // Направление свайпа закрытия — из темы (`close_swipe`, DEV-4951): `any` — оба, как было.
            canDrag = { !state.sheetOpen && StoriesPlayerBehavior.closesDown(feedSettings) }
            onDragChange = { dragging ->
                dismissDragging = dragging
                updateDrag()
            }
            onDismiss = { dismiss() }
            // API v3, как веб-SDK: свайп назад на первой сторис закрывает просмотр, как тап назад на её первом слайде;
            // вперёд на последней — она просмотрена, просмотр закрывается, как событие `next`; вверх — закрывает.
            canSwipeBack = { swipeable() && state.storyIndex == 0 && pager.currentItem == 0 }
            onSwipeBack = { dismiss() }
            canSwipeForward = { swipeable() && state.storyIndex == stories.lastIndex && pager.currentItem == stories.lastIndex }
            onSwipeForward = { apply(state.leaveLast()) }
            canSwipeUp = { swipeable() && StoriesPlayerBehavior.closesUp(feedSettings) }
            onSwipeUp = { dismiss() }
            verticalAsWeb = { v3 }
        }
        pager = ViewPager2(hostContext).apply {
            if (!nothingToShow) adapter = StoriesAdapter()
            offscreenPageLimit = 1
            registerOnPageChangeCallback(pageCallback)
        }
        root.addView(pager, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, windowInsets ->
            insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            // Клавиатура опроса слайд не сжимает: её высота уходит только карточке.
            imeBottom = windowInsets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            pages.values.forEach {
                it.slideView?.applyInsets(insets)
                it.slideView?.applyIme(imeBottom)
            }
            WindowInsetsCompat.CONSUMED
        }
        setContentView(root)
        volumeControlStream = AudioManager.STREAM_MUSIC
        audioFocus = StoriesAudioFocus(hostContext) { silence() }
        observeHost()

        if (stories.isEmpty() || nothingToShow) {
            handler.post { dismiss() }
            return
        }
        pager.setCurrentItem(state.storyIndex, false)
        // Для начальной страницы пейджер onPageSelected может не прислать.
        handler.post { enterCurrent() }
    }

    /** Окно во весь экран: медиа уходит под панели и вырез, органы управления — нет. */
    private fun setupWindow() {
        val window = window ?: return
        window.setBackgroundDrawable(ColorDrawable(Color.BLACK))
        window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        // Клавиатура не сдвигает окно: высоту отдают IME-инсеты, карточка опроса поднимается сама.
        @Suppress("DEPRECATION")
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            window.statusBarColor = Color.TRANSPARENT
            window.navigationBarColor = Color.TRANSPARENT
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    /** Значки панелей светлые над медиа и тёмные на светлой теме хоста. */
    private fun applySystemBars(view: StorySlideView) {
        val window = window ?: return
        val night = (hostContext.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val light = !view.isDark && (view.lightScheme || !night)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
    }

    /** Хост ушёл в фон, его закрыло другое окно, погас экран — пауза (B6). */
    private fun observeHost() {
        val lifecycle = hostContext.findLifecycleOwner()?.lifecycle ?: return
        hostLifecycle = lifecycle
        hostStopped = !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        lifecycle.addObserver(hostObserver)
        setBackground()
    }

    private val hostObserver = LifecycleEventObserver { _, event ->
        when (event) {
            Lifecycle.Event.ON_START -> {
                // Вернулись из фона: слайд считается заново.
                if (hostStopped) viewTimer.resume()
                setBackground(stopped = false)
            }
            Lifecycle.Event.ON_STOP -> {
                // Ушли в фон: время слайда уходит сразу, не дожидаясь возврата.
                if (!hostStopped) viewTimer.suspend()
                setBackground(stopped = true)
            }
            Lifecycle.Event.ON_DESTROY -> dismiss()
            else -> Unit
        }
    }

    private fun setBackground(stopped: Boolean = hostStopped) {
        hostStopped = stopped
        if (!created) return
        val background = hostStopped || !windowFocused
        // Свернули приложение — клавиатуры опроса после возврата нет.
        if (hostStopped) currentSlideView()?.hidePollKeyboard()
        state.setPaused(Pause.BACKGROUND, background)
        // Ожидание готовности и автоповтор видео в фоне стоят и потом идут с остатка (F5).
        readyTimer.freeze(background)
        videoRetryTimer.freeze(background)
        videoWatch.freeze(background)
        sync()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        windowFocused = hasFocus
        if (sharing) {
            // Окно «Поделиться» закрыли — фокус вернулся просмотру.
            if (!hasFocus) {
                shareLeft = true
                shareTimer.cancel()
            } else if (shareLeft) {
                endShare()
            }
        }
        setBackground()
    }

    /** «Назад» сначала закрывает шторку товаров (B5). */
    @Deprecated("Dialog still routes back here, also through OnBackInvokedDispatcher on API 33+")
    override fun onBackPressed() {
        if (!created) {
            @Suppress("DEPRECATION")
            super.onBackPressed()
            return
        }
        apply(state.back())
    }

    /**
     * Кнопка громкости вверх включает звук (C7); громкость меняет система, как обычно. На API v3 это не
     * выбор кнопки звука: на устройстве он не сохраняется.
     */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP && sound.muted) setMuted(false, button = false)
        return super.onKeyDown(keyCode, event)
    }

    override fun dismiss() {
        if (created && !dismissed) {
            viewTimer.stop()
            if (slideShown) track("close")
            currentSlideView()?.hidePollKeyboard()
            syncFeed()
            dismissed = true
            OpenStoriesViewers.remove(this)
            frameClock.stop()
            handler.removeCallbacksAndMessages(null)
            state.leave()
            stopMedia()
            player?.release()
            player = null
            videoBytesSubscription?.invoke()
            videoBytesSubscription = null
            audioFocus?.abandon()
            hostLifecycle?.removeObserver(hostObserver)
            pages.clear()
        }
        super.dismiss()
    }

    // --- Навигация -------------------------------------------------------------------------

    private fun shape(story: Story) = StoriesViewerState.StoryShape(
        id = story.id,
        slides = List(story.slidesCount) { index ->
            val slide = story.getSlide(index)
            // API v3, как веб-SDK: слайд без медиа и без товара пропускается.
            StoriesViewerState.SlideShape(slide.id, StoriesMapping.durationMs(slide), skipped = v3 && !StoriesMapping.isShownV3(slide))
        },
        serverViewed = story.isViewed,
        startPosition = story.startPosition
    )

    private fun currentPage(): StoryPage? = pages[state.storyIndex]

    private fun currentSlideView(): StorySlideView? = currentPage()?.slideView

    /** Какой слайд показывает страница: у текущей — текущий, у соседних — стартовый (A4). */
    private fun slideFor(index: Int): Int = if (index == state.storyIndex) state.slideIndex else state.startSlideOf(index)

    private val pageCallback = object : ViewPager2.OnPageChangeCallback() {
        override fun onPageSelected(position: Int) {
            if (!created || dismissed) return
            if (position != state.storyIndex) {
                viewTimer.finish()
                stopMedia()
                state.selectStory(position)
                pages[position]?.showSlide(state.slideIndex)
            }
            if (pager.scrollState == ViewPager2.SCROLL_STATE_IDLE) enterCurrent()
            sync()
        }

        override fun onPageScrollStateChanged(scrollState: Int) {
            if (!created || dismissed) return
            pagerDragging = scrollState == ViewPager2.SCROLL_STATE_DRAGGING
            updateDrag()
            // Страница, на которой пейджер остановился, — показанная (A1), подсмотренная — нет.
            if (scrollState == ViewPager2.SCROLL_STATE_IDLE) enterCurrent()
        }
    }

    private fun updateDrag() {
        if (!created) return
        state.setPaused(Pause.DRAG, dismissDragging || pagerDragging)
        sync()
    }

    private fun enterCurrent() {
        if (!created || dismissed) return
        // Ушедшие сторис откроются по правилу A4 — их страницы показывают стартовый слайд.
        pages.forEach { (index, page) -> if (index != state.storyIndex) page.showSlide(slideFor(index)) }
        // API v3: у сторис нет слайда для показа — просмотр проходит её, как веб-SDK.
        state.passThrough()?.let { move ->
            apply(move)
            return
        }
        if (state.enter()) onSlideStarted()
        sync()
    }

    /** Слайд стал текущим на остановившейся странице: трекинг, медиа, предзагрузка. */
    private fun onSlideStarted() {
        // Время прошлого слайда уходит раньше показа нового, как в веб-SDK.
        viewTimer.finish()
        if (openPending) {
            openPending = false
            track("preview_click")
        }
        track("view")
        slideShown = true
        startViewTime()
        preloadNext()
        // Страницы может ещё не быть: тогда медиа запустит привязка адаптера.
        val page = currentPage() ?: return
        page.showSlide(state.slideIndex)
        page.slideView?.let(::startMedia)
    }

    private fun apply(move: StoriesViewerState.Move) {
        if (dismissed) return
        when (move) {
            StoriesViewerState.Move.None -> Unit
            StoriesViewerState.Move.Slide -> {
                stopMedia()
                onSlideStarted()
            }
            is StoriesViewerState.Move.Story -> {
                viewTimer.finish()
                stopMedia()
                pager.setCurrentItem(move.index, true)
            }
            StoriesViewerState.Move.Restart -> {
                val view = currentSlideView()
                if (view != null && view === playerSlide) player?.seekTo(0)
                view?.restartAnimation()
                view?.setProgress(0f)
            }
            StoriesViewerState.Move.CloseSheet -> currentSlideView()?.closeSheet()
            StoriesViewerState.Move.Close -> {
                dismiss()
                return
            }
        }
        sync()
    }

    /** Привести часы, плеер, пейджер и фокус звука к состоянию. */
    private fun sync() {
        if (!created || dismissed) return
        syncFeed()
        if (state.isRunning) frameClock.start() else frameClock.stop()
        player?.playWhenReady = playerSlide != null && state.playerShouldPlay
        currentSlideView()?.setAnimationRunning(state.isRunning)
        pager.isUserInputEnabled = !state.sheetOpen
        currentSlideView()?.setProgress(state.progress)
        updateAudioFocus()
    }

    /**
     * API v3 (R8), как веб-SDK меняет ленту: `start_position` и просмотренность — в сами сторис, их
     * видят обложки ленты и следующий просмотр этой сессии.
     */
    private fun syncFeed() {
        if (!v3) return
        stories.forEachIndexed { index, story ->
            story.startPosition = state.positionOf(index)
            if (index in state.leftForward) story.isViewed = true
        }
    }

    private fun onFrame(deltaMs: Long) {
        if (!created || dismissed) return
        val view = currentSlideView()
        val exo = player
        if (state.clock == StoriesViewerState.Clock.PLAYER && exo != null && view != null && view === playerSlide) {
            state.videoPosition(exo.currentPosition)
        }
        val move = state.tick(deltaMs)
        // Анимации появления идут с часами слайда: стоят на паузе и до готовности фона (DEV-4948).
        if (state.isRunning) view?.advanceAppearance(deltaMs)
        view?.setProgress(state.progress)
        if (move != StoriesViewerState.Move.None) apply(move)
    }

    // --- Слайд: касания и клики -------------------------------------------------------------

    private val slideHost = object : StorySlideHost {
        override val texts: StoriesTexts get() = this@PersonalizationStoriesViewer.texts
        override val v3: Boolean get() = this@PersonalizationStoriesViewer.v3
        override val muted: Boolean get() = sound.muted
        override val sheetOpen: Boolean get() = created && state.sheetOpen
        override val insets: Insets get() = this@PersonalizationStoriesViewer.insets

        override fun loadImage(view: ImageView, url: String, onReady: (() -> Unit)?, onFailed: (() -> Unit)?) =
            this@PersonalizationStoriesViewer.loadImage(view, url, onReady, onFailed)

        override fun loadSlideImage(
            view: ImageView,
            url: String,
            onAnimation: (Long?, GifDrawable) -> Unit,
            onReady: () -> Unit,
            onFailed: () -> Unit
        ) = this@PersonalizationStoriesViewer.loadSlideImage(view, url, onAnimation, onReady, onFailed)

        override fun onTap(x: Float, width: Int, rtl: Boolean) = apply(state.tap(StoriesViewerState.zone(x, width, rtl)))

        override fun onHold(hold: Boolean) {
            if (!created) return
            state.setPaused(Pause.HOLD, hold)
            sync()
        }

        override fun onOutsideSheetTap() = apply(state.tap(StoriesViewerState.Zone.CENTER))

        override fun onSheet(open: Boolean) {
            if (!created || state.sheetOpen == open) return
            state.setSheet(open)
            sync()
        }

        override fun onButton(button: com.personalization.stories.models.elements.ButtonElement, product: com.personalization.Product?) {
            if (button.isGame && v3 && openGame(button)) return
            val link = button.link
            // Кнопка без ссылки открывает товар слайда (C11); на API v3 — ничего, как в веб-SDK.
            val opened = product?.takeIf { link.isEmpty() && !v3 }
            track("click", clickParams(opened?.let(StoriesMapping::productLink) ?: link, opened))
            when {
                link.isNotEmpty() -> openLink(link)
                opened != null -> openProduct(opened)
            }
        }

        /** Шапка (API v3), как в веб-SDK: `click`, потом ссылка; без ссылки — только `click`. */
        override fun onHeader(header: com.personalization.stories.models.elements.HeaderElement) {
            track("click", clickParams(header.link))
            if (header.link.isNotEmpty()) openLink(header.link)
        }

        override fun onProduct(product: com.personalization.Product) {
            track("click", clickParams(StoriesMapping.productLink(product), product))
            openProduct(product)
        }

        /** Карусель — как у старых сторис: `onCloseDialogClick` решает, закрыть или открыть. */
        override fun onCarouselProduct(product: com.personalization.Product) {
            val url = StoriesMapping.productLink(product)
            track("click", clickParams(url, product))
            when {
                !clicks.onClick(product) -> dismiss()
                clicks.onCloseDialogClick(product, url) -> dismiss()
                else -> openUrl(url)
            }
        }

        /** Копия промокода: на старой ленте — `click`; на API v3 событий нет, как в веб-SDK. */
        override fun onPromoCopied() {
            if (!v3) track("click")
        }

        override fun onSoundToggle() = setMuted(!sound.muted, button = true)

        override fun onRetry(view: StorySlideView) = retry(view)

        override fun onClose() = dismiss()

        override fun onShare(url: String) = share(url)

        override val polls: StoryPollsContext? get() = pollsContext

        override fun onPollHold(view: StorySlideView, hold: Boolean) {
            if (!created || dismissed || view !== currentSlideView()) return
            state.setPaused(Pause.POLL, hold)
            sync()
        }

        override val widgets: StoryWidgetsContext? get() = widgetsContext

        override fun onWidgetAnswer(view: StorySlideView, widget: StoryWidget, reply: StoryWidgetReply, fresh: Boolean) =
            this@PersonalizationStoriesViewer.onWidgetAnswer(view, widget, reply, fresh)

        /** Кнопки плеера — только на API v3, как в веб-SDK: их события знает только он. */
        override val actions: List<StoryAction> get() = if (v3) feedSettings.actions else emptyList()
        override val actionColor: Int get() = StoryActionButton.color(feedSettings)
        override val actionActiveColor: Int get() = StoryActionButton.activeColor(feedSettings)

        override fun isActionActive(view: StorySlideView, action: StoryAction): Boolean =
            storyOf(view)?.let { StoriesActions.isActive(action, it) } ?: false

        /**
         * Лайк и дизлайк: повторное нажатие снимает реакцию, другая — переключает; «Сохранить» — сохраняет или
         * убирает. Событие — со слайдом кнопки, состояние меняется сразу. Слайд при этом идёт дальше.
         */
        override fun onAction(view: StorySlideView, action: StoryAction) {
            if (!created || dismissed) return
            val story = storyOf(view) ?: return
            if (action == StoryAction.SAVE) {
                StoriesActions.favorite(sdk, apiV3Domain, code, story, !story.isFavorite, view.slide.id)
                onSavedChange?.invoke(story.isFavorite)
            } else {
                StoriesActions.react(sdk, apiV3Domain, code, story, StoriesActions.nextReaction(story.reaction, action), view.slide.id)
            }
            updateActions()
        }
    }

    /**
     * Кампания слайда [view] — из показываемого списка: по нему считается [StorySlideView.storyIndex]. В инициализаторах
     * свойств (как [slideHost]) имя `stories` — параметр конструктора, вся лента с кампаниями-ссылками: индекс по ней
     * после ссылки указывает на соседнюю кампанию.
     */
    private fun storyOf(view: StorySlideView): Story? = stories.getOrNull(view.storyIndex)

    /**
     * Опросы: свой транспорт, иначе HTTP на хост API v3 сторис с SDK. Ответы хранятся на устройстве
     * магазина SDK (как увиденные слайды) под did; без SDK — только в ленте. Пустой текст хоста —
     * умолчание SDK.
     */
    private fun pollsContext(): StoryPollsContext? {
        val sdk = sdk
        val transport = pollsTransport ?: apiV3Domain?.let { domain -> sdk?.let { StoriesPollsApi(it, domain) } } ?: return null
        // Ответы, принятые сервером, слышат и слушатели событий SDK (`widget_answer`).
        val events = StoriesSdkEvents.Polls(transport, code)
        val answers = sdk?.let { runCatching { StoryPollAnswers.forSdk(hostContext, it, shopId) }.getOrNull() }
        @Suppress("DEPRECATION")
        val did = sdk?.let { runCatching { it.getDid() }.getOrNull() }
        return StoryPollsContext(events, texts.pollTexts.or(PollTexts.DEFAULTS), answers, did)
    }

    /**
     * Виджеты — только API v3 со свободной раскладкой: свой транспорт (тесты), иначе HTTP на хост ленты с SDK и кодом
     * блока. Тексты — те же, что у опросов.
     */
    private fun widgetsContext(): StoryWidgetsContext? {
        if (!v3) return null
        val transport = widgetsTransport ?: run {
            val sdk = sdk ?: return null
            val domain = apiV3Domain ?: return null
            val code = code?.takeIf { it.isNotEmpty() } ?: return null
            StoriesWidgetsApi(sdk, domain, code)
        }
        return StoryWidgetsContext(transport, texts.pollTexts.or(PollTexts.DEFAULTS))
    }

    /**
     * Ответ виджету принят ([fresh]) или сервер вернул прежний: баллы кампании, событие `widget_answer` слушателям SDK
     * (только новый ответ, как в JS; на сервер его пишет сам `widget_answers`) и переход по `goto_slide_id` через 0,4 с
     * (при долях 1,5 с), если зритель всё ещё на этом слайде.
     */
    private fun onWidgetAnswer(view: StorySlideView, widget: StoryWidget, reply: StoryWidgetReply, fresh: Boolean) {
        val story = storyOf(view) ?: return
        reply.widgetScore?.let { story.widgetScore = it }
        if (fresh) {
            val answer = reply.answer
            StoriesSdkEvents.emit(code, "widget_answer", story.id, view.slide.id, mapOf(
                "widget_type" to widget.widgetType,
                "widget_id" to widget.id,
                "option_ids" to answer?.optionIds,
                "value" to answer?.value,
                "text" to answer?.text,
                "score" to reply.score
            ))
        }
        if (!created || dismissed || view !== currentSlideView()) return
        val target = StoryWidgetNavigation.gotoSlideOf(widget, reply) ?: return
        val seq = state.slideSeq
        handler.postDelayed({
            // The visitor has left the slide meanwhile.
            if (!dismissed && view === currentSlideView() && state.slideSeq == seq) goToSlide(target)
        }, StoryWidgetNavigation.delayOf(widget, reply))
    }

    private val clicks: OnClickListener get() = onClickListener ?: DEFAULT_CLICKS

    /** Свайпы веб-SDK слою просмотра: только API v3 и не при открытой шторке товаров. */
    private fun swipeable(): Boolean = v3 && created && !dismissed && !state.sheetOpen

    /** Сторис пришли с API v3: слайды, события и просмотренность — по правилам веб-SDK. */
    private val v3: Boolean get() = apiV3Domain != null

    /** Ссылка кнопки или шапки: просмотр закрывается, ссылку открывает хост или SDK. */
    private fun openLink(link: String) {
        dismiss()
        if (clicks.onClick(link)) openUrl(link)
    }

    private fun openProduct(product: com.personalization.Product) {
        dismiss()
        if (clicks.onClick(product)) openUrl(StoriesMapping.productLink(product))
    }

    private fun openUrl(url: String) {
        if (!hostContext.openStoriesUrl(url)) logError("PersonalizationStoriesViewer: no app can open the link")
    }

    /**
     * «Поделиться»: слайд встаёт на свою паузу, событие `share` уходит сразу, потом системное
     * окно с одной ссылкой. Пауза снимается, когда фокус вернулся просмотру.
     */
    private fun share(url: String) {
        if (!created || dismissed || sharing) return
        state.setPaused(Pause.SHARE, true)
        sync()
        track("share")
        val shared = shareUrlTransform?.let { transform ->
            runCatching { transform(url) }.getOrElse {
                SdkLogs.log(LogLevel.ERROR, LogCodes.CALLBACK_FAILED, "PersonalizationStoriesViewer: shareUrlTransform threw, the link is shared as it is", sdk?.logShopId, throwable = it)
                url
            }
        } ?: url
        val send = android.content.Intent(android.content.Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(android.content.Intent.EXTRA_TEXT, shared)
        val chooser = android.content.Intent.createChooser(send, texts.shareLabel)
        val activity = hostContext.findActivity()
        if (activity == null) chooser.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            (activity ?: hostContext).startActivity(chooser)
        } catch (throwable: RuntimeException) {
            logError("PersonalizationStoriesViewer: the link could not be shared", throwable)
            endShare()
            return
        }
        sharing = true
        shareLeft = false
        // Окно так и не забрало фокус — слайд не должен стоять вечно.
        shareTimer.start(SHARE_FOCUS_MS)
    }

    private fun endShare() {
        sharing = false
        shareLeft = false
        shareTimer.cancel()
        if (!created || dismissed) return
        state.setPaused(Pause.SHARE, false)
        sync()
    }

    /**
     * Кнопка «Игра» (DEV-4968, как `gameButtonClick` веб-SDK): плеер на паузе, `click` (с запасной
     * ссылкой, если она есть), игра поверх плеера с `source=story` и id кампании; закрыли игру —
     * снимается только её пауза. Игра не открылась — `false`, кнопка работает как ссылка.
     */
    private fun openGame(button: com.personalization.stories.models.elements.ButtonElement): Boolean {
        val code = button.gameCode ?: return false
        if (!created || dismissed) return false
        val story = stories.getOrNull(state.storyIndex) ?: return false
        val instance = sdk ?: return false
        state.setPaused(Pause.GAME, true)
        sync()
        track("click", if (button.link.isNotEmpty()) clickParams(button.link) else emptyMap())
        val opened = games.open(
            hostContext, code, instance, null, com.personalization.games.PersonalizationGameSource.STORY,
            story.id.toString(), apiV3Domain
        ) {
            if (created && !dismissed) {
                state.setPaused(Pause.GAME, false)
                sync()
            }
        }
        if (!opened) {
            state.setPaused(Pause.GAME, false)
            sync()
        }
        return opened
    }

    /** Открытие игры; в тестах — подмена. */
    internal var games: StoryGames = StoryGames { context, code, sdk, shopId, source, sourceId, host, onClose ->
        com.personalization.games.PersonalizationGames.open(context, code, sdk, shopId, source, sourceId, host, onClose)
    }

    internal fun interface StoryGames {
        fun open(
            context: android.content.Context,
            code: String,
            sdk: SDK?,
            shopId: String?,
            source: com.personalization.games.PersonalizationGameSource,
            sourceId: String?,
            sourceHost: String?,
            onClose: (() -> Unit)?
        ): Boolean
    }

    /** API v3: считать время текущего слайда; прогресс — его показа ([StoriesViewerState.progressOf]). */
    private fun startViewTime() {
        if (!v3) return
        val story = stories.getOrNull(state.storyIndex) ?: return
        if (state.slideIndex !in 0 until story.slidesCount) return
        val seq = state.slideSeq
        viewTimer.start(StoryViewTimer.Timing(story.id, story.getSlide(state.slideIndex).id) { state.progressOf(seq) })
    }

    /** Последний слайд сторис [index] закончился — `complete` с ним. */
    private fun onStoryComplete(index: Int) {
        val story = stories.getOrNull(index)?.takeIf { it.slidesCount > 0 } ?: return
        StoriesActions.track(sdk, apiV3Domain, code, "complete", story.id, story.getSlide(story.slidesCount - 1).id)
    }

    /** `click` для слушателей событий SDK: ссылка, по которой идёт переход, и товар. */
    private fun clickParams(url: String, product: com.personalization.Product? = null): Map<String, Any?> =
        mapOf("url" to url, "product_id" to product?.id)

    /**
     * Событие с кодом блока. Старый `track/stories`: id не целые положительные не трекаются
     * (A6). API v3 принимает и виртуальные слайды товарных кампаний (`39_0`), как веб-SDK.
     * Слушатели событий SDK ([StoriesSdkEvents]) слышат его на любом API, с [params].
     */
    private fun track(event: String, params: Map<String, Any?> = emptyMap()) {
        if (!created) return
        val story = stories.getOrNull(state.storyIndex) ?: return
        if (state.slideIndex !in 0 until story.slidesCount) return
        StoriesActions.track(sdk, apiV3Domain, code, event, story.id, story.getSlide(state.slideIndex).id, params)
    }

    /** Картинка компонента: у GIF только первый кадр (G6). */
    private fun loadImage(view: ImageView, url: String, onReady: (() -> Unit)?, onFailed: (() -> Unit)?) {
        val loader = imageLoader
        if (loader != null) {
            // Загрузчик хоста о себе не сообщает: готовность видна по картинке во вьюхе.
            loader(view, url)
            return
        }
        Glide.with(view).asBitmap().load(url)
            .listener(object : RequestListener<Bitmap> {
                override fun onLoadFailed(
                    e: GlideException?,
                    model: Any?,
                    target: Target<Bitmap>,
                    isFirstResource: Boolean
                ): Boolean {
                    onFailed?.invoke()
                    return false
                }

                override fun onResourceReady(
                    resource: Bitmap,
                    model: Any,
                    target: Target<Bitmap>?,
                    dataSource: DataSource,
                    isFirstResource: Boolean
                ): Boolean {
                    onReady?.invoke()
                    return false
                }
            })
            .into(view)
    }

    /**
     * Фон слайда: GIF здесь играет (G1). Своя цель вместо обычной: Glide сам запускает GIF
     * при показе и на `onStart` хоста, а он должен идти только вместе с часами слайда (G5).
     * Проход и сам GIF отдаются до того, как картинка встанет во вьюху: по ней слайд готов.
     */
    private fun loadSlideImage(
        view: ImageView,
        url: String,
        onAnimation: (Long?, GifDrawable) -> Unit,
        onReady: () -> Unit,
        onFailed: () -> Unit
    ) {
        val loader = imageLoader
        if (loader != null) {
            // GIF загрузчика хоста SDK не трогает и не меряет (G8).
            loader(view, url)
            return
        }
        Glide.with(view).load(url).into(object : CustomViewTarget<ImageView, Drawable>(view) {
            override fun onResourceReady(resource: Drawable, transition: Transition<in Drawable>?) {
                if (resource is GifDrawable) {
                    resource.setLoopCount(GifDrawable.LOOP_FOREVER)
                    onAnimation(StoriesGif.loopMs(resource.buffer), resource)
                }
                this.view.setImageDrawable(resource)
                onReady()
            }

            override fun onLoadFailed(errorDrawable: Drawable?) = onFailed()

            override fun onResourceCleared(placeholder: Drawable?) {
                (this.view.drawable as? GifDrawable)?.stop()
                this.view.setImageDrawable(placeholder)
            }
        })
    }

    // --- Медиа -----------------------------------------------------------------------------

    /**
     * Часы слайда пойдут, когда медиа готово (C5): картинка загружена, видео играет.
     * Не готово за 10 с или ошибка — пауза и «Повторить». Время в фоне не считается (F5):
     * Glide на `onStop` хоста ставит загрузки на паузу без ошибки и сам продолжает их на
     * `onStart`, а ожидание готовности тем временем заморожено.
     */
    private fun startMedia(view: StorySlideView) {
        if (view.mediaStarted || dismissed) return
        view.mediaStarted = true
        applySystemBars(view)
        cancelMediaTimers()
        when {
            view.isVideo -> attachVideo(view)
            view.isMedia -> {
                view.onImageState = { onImageState(view) }
                onImageState(view)
            }
            else -> onMediaReady(view, null)
        }
        // Видео, которое может уступить постеру, ждёт [videoWatch]: без данных 3 с, не началось за 10 с.
        if (view.isMedia && !videoWatch.isWatching) readyTimer.start(READY_TIMEOUT_MS)
    }

    private fun onImageState(view: StorySlideView) {
        when (view.imageState) {
            StorySlideView.ImageState.READY -> onMediaReady(view, null)
            StorySlideView.ImageState.FAILED -> onMediaFailed(view)
            StorySlideView.ImageState.LOADING -> Unit
        }
    }

    private fun onMediaReady(view: StorySlideView, videoDurationMs: Long?) {
        if (view !== currentSlideView() || dismissed) return
        view.mediaReadyOnce = true
        cancelMediaTimers()
        view.showRetry(false)
        state.mediaReady(videoDurationMs, view.animationLoopMs)
        sync()
    }

    private fun onMediaFailed(view: StorySlideView) {
        if (view !== currentSlideView() || dismissed) return
        readyTimer.cancel()
        state.mediaFailed()
        view.showRetry(true)
        // Видео пробует ещё раз само; картинка — по кнопке.
        if (view.isVideo) videoRetryTimer.start(VIDEO_RETRY_MS)
        sync()
    }

    private fun onReadyTimeout() {
        val view = currentSlideView() ?: return
        if (!view.mediaReadyOnce && !state.hasError) onMediaFailed(view)
    }

    private fun retry(view: StorySlideView) {
        if (view !== currentSlideView() || dismissed) return
        cancelMediaTimers()
        if (view === playerSlide) detachPlayer()
        view.showRetry(false)
        view.mediaStarted = false
        view.mediaReadyOnce = false
        state.retry()
        if (!view.isVideo) view.loadImage()
        startMedia(view)
        sync()
    }

    private fun cancelMediaTimers() {
        readyTimer.cancel()
        videoRetryTimer.cancel()
        stopVideoWatch()
    }

    private fun stopVideoWatch() {
        videoWatch.stop()
        watchedVideo = null
    }

    /**
     * Видео-слайд уступает постеру (DEV-4951): данных нет 3 с ([noData]) — и следующие видео этого открытия сразу
     * постером; данные шли, но видео не началось за 10 с — только этот слайд. Слайд строится заново картинкой
     * `preview` и идёт по своему времени.
     */
    internal fun giveUpVideo(noData: Boolean) {
        if (!created || dismissed) return
        val view = currentSlideView()?.takeIf { it.isVideo } ?: return
        if (noData) slowNetwork = true else posterSlides += slideKey(view.storyIndex, view.slideIndex)
        SdkLogs.log(LogLevel.DEBUG, LogCodes.STORIES, "PersonalizationStoriesViewer: video ${if (noData) "got no data" else "did not start"}, the poster is shown", sdk?.logShopId ?: shopId)
        cancelMediaTimers()
        detachPlayer()
        view.showRetry(false)
        state.retry()
        currentPage()?.showSlide(state.slideIndex, force = true)
        currentSlideView()?.let(::startMedia)
        sync()
    }

    private fun slideKey(storyIndex: Int, slideIndex: Int) = "$storyIndex:$slideIndex"

    /** Видео-слайд [slideIndex] сторис [storyIndex] — постером: сеть медленная или этот ролик не стартовал. */
    private fun posterFor(storyIndex: Int, slideIndex: Int): Boolean {
        val slide = stories.getOrNull(storyIndex)?.takeIf { slideIndex in 0 until it.slidesCount }?.getSlide(slideIndex) ?: return false
        if (!StoriesPlayerBehavior.canUsePoster(feedSettings, slide, v3)) return false
        return slowNetwork || slideKey(storyIndex, slideIndex) in posterSlides || networkSlow()
    }

    /** Байты видео под наблюдением пришли из сети (поток загрузки): на главном — новое ожидание данных. */
    private fun onVideoBytes(url: String) {
        if (url != watchedVideo || !videoBytesPending.compareAndSet(false, true)) return
        handler.post {
            videoBytesPending.set(false)
            if (!dismissed && watchedVideo == url) videoWatch.data()
        }
    }

    /** Уход со слайда: таймеры и повторы отменяются, плеер отдан, GIF стоит. */
    private fun stopMedia() {
        cancelMediaTimers()
        detachPlayer()
        currentSlideView()?.stopAnimation()
    }

    @androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
    private fun obtainPlayer(): ExoPlayer = player ?: ExoPlayer.Builder(hostContext)
        .setMediaSourceFactory(StoriesMediaCache.mediaSourceFactory(hostContext))
        .build()
        .also { exo ->
            exo.repeatMode = androidx.media3.common.Player.REPEAT_MODE_OFF
            exo.addListener(playerListener)
            player = exo
            applyVolume()
        }

    private fun attachVideo(view: StorySlideView) {
        val exo = obtainPlayer()
        detachPlayer()
        playerSlide = view
        view.playerView?.player = exo
        exo.setMediaItem(androidx.media3.common.MediaItem.fromUri(view.slide.background))
        if (StoriesPlayerBehavior.canUsePoster(feedSettings, view.slide, v3)) {
            if (videoBytesSubscription == null) videoBytesSubscription = StoriesMediaCache.addBytesListener(::onVideoBytes)
            watchedVideo = android.net.Uri.parse(view.slide.background).toString()
            videoWatch.start()
            videoWatch.freeze(hostStopped || !windowFocused)
        }
        exo.prepare()
        exo.playWhenReady = state.playerShouldPlay
    }

    private fun detachPlayer() {
        stopVideoWatch()
        val view = playerSlide ?: return
        playerSlide = null
        player?.let { exo ->
            exo.stop()
            exo.clearMediaItems()
        }
        view.playerView?.player = null
        updateAudioFocus()
    }

    private val playerListener = object : androidx.media3.common.Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            val view = playerSlide ?: return
            val exo = player ?: return
            when (playbackState) {
                androidx.media3.common.Player.STATE_READY ->
                    if (!view.mediaReadyOnce) {
                        val duration = exo.duration.takeIf { it != androidx.media3.common.C.TIME_UNSET && it > 0 }
                        onMediaReady(view, duration)
                    } else {
                        state.buffering(false)
                        sync()
                    }
                // Подгрузка посреди ролика — прогресс стоит (C4).
                androidx.media3.common.Player.STATE_BUFFERING -> if (view.mediaReadyOnce) {
                    state.buffering(true)
                    sync()
                }
                androidx.media3.common.Player.STATE_ENDED -> if (view === currentSlideView()) apply(state.mediaEnded())
                else -> Unit
            }
        }

        override fun onRenderedFirstFrame() {
            playerSlide?.hidePoster()
        }

        /**
         * API v3: кнопка звука прячется, только когда плеер знает дорожки ролика и звуковой среди них нет;
         * пока дорожки неизвестны, она видна (веб-SDK прячет её, пока звук не найден).
         */
        override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
            if (tracks.isEmpty) return
            playerSlide?.setSoundAvailable(tracks.containsType(androidx.media3.common.C.TRACK_TYPE_AUDIO))
        }

        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
            logError("PersonalizationStoriesViewer: video failed", error)
            playerSlide?.let(::onMediaFailed)
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            // Выдернули наушники: ролик идёт дальше без звука, выбор звука не меняется (F6).
            if (reason == androidx.media3.common.Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY) {
                silence()
                sync()
            }
        }
    }

    /**
     * Звук включил или выключил пользователь: на старой ленте выбор запоминается на весь процесс (C7), на
     * API v3 — в этом просмотре, а выбор кнопки ([button]) — ещё и на устройстве для магазина, как в веб-SDK.
     */
    private fun setMuted(value: Boolean, button: Boolean) {
        sound.choose(value)
        if (v3 && button) StoriesSound.save(hostContext, soundShopKey(), value)
        applySound()
    }

    /** Магазин, чей выбор звука помнится на API v3: тот же ключ, что у хранилищ ответов и увиденного. */
    private fun soundShopKey(): String? = sdk?.let { storageKey(it, shopId) } ?: shopId

    /** Звонок, другой плеер, выдернутые наушники: глушится только это воспроизведение (F6). */
    private fun silence() {
        if (sound.silence()) applySound()
    }

    private fun applySound() {
        applyVolume()
        pages.values.forEach { it.slideView?.setMuted(sound.muted) }
        updateAudioFocus()
    }

    private fun applyVolume() {
        val exo = player ?: return
        exo.volume = if (sound.muted) 0f else 1f
        exo.setHandleAudioBecomingNoisy(!sound.muted)
    }

    /** Фокус берётся, только пока звук включён и видео на экране (C7). */
    private fun updateAudioFocus() {
        val focus = audioFocus ?: return
        val wanted = created && !dismissed && !sound.muted && playerSlide != null && !state.isPaused(Pause.BACKGROUND)
        if (wanted) focus.request() else focus.abandon()
    }

    /** Следующий слайд — заранее (C6): картинка или превью и начало видео. Пропущенные — мимо. */
    private fun preloadNext() {
        val (storyIndex, slideIndex) = state.upcoming() ?: return
        val next = stories.getOrNull(storyIndex)?.takeIf { slideIndex in 0 until it.slidesCount }?.getSlide(slideIndex) ?: return
        if (StoriesMapping.isVideo(next, v3)) {
            // Постер на медленной сети: видео не грузится вовсе.
            if (!posterFor(storyIndex, slideIndex)) StoriesMediaCache.preloadVideo(hostContext, next.background)
            preloadImage(next.preview)
        } else if (StoriesMapping.isMedia(next, v3)) {
            preloadImage(next.background)
        }
    }

    private fun preloadImage(url: String) {
        if (url.isEmpty() || imageLoader != null) return
        com.bumptech.glide.Glide.with(hostContext.applicationContext).load(url).preload()
    }

    /** An error of the viewer under its shop, so the shop's log level applies. */
    private fun logError(message: String, throwable: Throwable? = null) =
        SdkLogs.log(LogLevel.ERROR, LogCodes.STORIES, message, sdk?.logShopId ?: shopId, throwable = throwable)

    private inner class StoriesAdapter : androidx.recyclerview.widget.RecyclerView.Adapter<androidx.recyclerview.widget.RecyclerView.ViewHolder>() {
        override fun getItemCount(): Int = stories.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): androidx.recyclerview.widget.RecyclerView.ViewHolder {
            val page = StoryPage(hostContext)
            page.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            return object : androidx.recyclerview.widget.RecyclerView.ViewHolder(page) {}
        }

        override fun onBindViewHolder(holder: androidx.recyclerview.widget.RecyclerView.ViewHolder, position: Int) {
            val page = holder.itemView as StoryPage
            pages.entries.removeAll { it.value === page }
            pages[position] = page
            page.bind(position)
            if (position == state.storyIndex && state.entered) page.slideView?.let(::startMedia)
        }

        override fun onViewRecycled(holder: androidx.recyclerview.widget.RecyclerView.ViewHolder) {
            val page = holder.itemView as StoryPage
            if (page.slideView != null && page.slideView === playerSlide) stopMedia()
            pages.entries.removeAll { it.value === page }
        }
    }

    /** Страница одной сторис: держит вьюху показанного слайда. */
    private inner class StoryPage(context: Context) : FrameLayout(context) {
        var storyIndex = -1
            private set
        var slideView: StorySlideView? = null
            private set

        fun bind(index: Int) {
            storyIndex = index
            showSlide(slideFor(index), force = true)
        }

        /** Слайд строится заново, если он другой или его медиа уже запускали. */
        fun showSlide(index: Int, force: Boolean = false) {
            val story = stories.getOrNull(storyIndex) ?: return
            if (index !in 0 until story.slidesCount) return
            val current = slideView
            val poster = posterFor(storyIndex, index)
            if (!force && current != null && current.slideIndex == index && !current.mediaStarted && current.videoPoster == poster) return
            if (current != null && current === playerSlide) stopMedia()
            removeAllViews()
            val slide = story.getSlide(index)
            // «Поделиться» — только на API v3, как в веб-SDK: событие `share` есть только там.
            val shareUrl = if (apiV3Domain != null) StoriesShare.slideShareUrl(story, slide) else null
            val view = StorySlideView(context, storyIndex, index, slide, story.slidesCount, slideHost, shareUrl, story.id, poster)
            // Slides jumped over by widgets stay empty in the progress (DEV-4962).
            if (created) view.navigation.progress.skipped = state.skippedSlides(storyIndex)
            slideView = view
            addView(view, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            // Текущий слайд построен заново — у новой карточки опроса паузы нет.
            if (created && storyIndex == state.storyIndex && state.setPaused(Pause.POLL, false)) sync()
        }
    }

    private companion object {
        /** Без слушателя хоста — поведение по умолчанию из контракта: SDK открывает сам. */
        val DEFAULT_CLICKS = object : OnClickListener {}

        const val READY_TIMEOUT_MS = 10_000L
        const val VIDEO_RETRY_MS = 15_000L

        /** Сколько ждать, что окно «Поделиться» заберёт фокус. */
        const val SHARE_FOCUS_MS = 3_000L
    }
}

/**
 * Открытые просмотры V2 — из ленты, `show` и ссылки «Поделиться»: просмотр по ссылке закрывает
 * их перед показом своего. Только главный поток.
 */
internal object OpenStoriesViewers {
    private val viewers = ArrayList<WeakReference<PersonalizationStoriesViewer>>()

    fun add(viewer: PersonalizationStoriesViewer) {
        viewers.removeAll { it.get() == null || it.get() === viewer }
        viewers.add(WeakReference(viewer))
    }

    fun remove(viewer: PersonalizationStoriesViewer) {
        viewers.removeAll { it.get() == null || it.get() === viewer }
    }

    fun dismissAll() {
        val open = viewers.mapNotNull { it.get() }
        viewers.clear()
        open.forEach { it.dismiss() }
    }
}
