package com.personalization.ui.widgets

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import com.personalization.Cancellable
import com.personalization.R
import com.personalization.Rees46
import com.personalization.SDK
import com.personalization.stories.models.Story
import com.personalization.stories.models.StoryReaction
import com.personalization.ui.PersonalizationTheme
import com.personalization.ui.components.PersonalizationStoriesBar
import com.personalization.ui.components.PersonalizationStoryCover
import com.personalization.ui.components.PersonalizationStoryPreview

/**
 * Сторис (V2) с данными SDK: лента обложек и полноэкранный просмотр на компонентах кита.
 *
 * Паттерн Stories из Figma (страница 1:32): «сторис-бар + фулскрин-вьюер, источник —
 * сторис-блок по code». Блок грузится тем же запросом, что у старого `StoriesView`
 * (`stories/{code}`), — старый виджет остаётся как есть.
 *
 * Инстанс SDK: [shopId] (атрибут `app:shop_id`) выбирает магазин при нескольких
 * зарегистрированных; без него берётся единственный. Резолв — при показе через
 * [Rees46.awaitInstance]; явный инстанс можно передать в [attach].
 *
 * Пока блок грузится — скелетон. Пустой блок, ошибка загрузки, пустой [code],
 * неоднозначный магазин или 15 с без ответа прячут виджет и зовут [onError].
 * Управление из кода — [open], [openStory], [pause], [resume]; без ленты — [show].
 */
class PersonalizationStories @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    /** Лента — доступна для тонкой настройки (размер обложек, отступы). */
    val bar = PersonalizationStoriesBar(context)

    /** Код сторис-блока. Менять до показа или вызвать [reload]. */
    var code: String? = null

    /** Магазин; `null` — единственный зарегистрированный. Менять до показа. */
    var shopId: String? = null

    /** Загрузчик картинок; `null` — Glide из SDK. */
    var imageLoader: ((ImageView, String) -> Unit)? = null

    /** Клики по ссылкам и товарам — контракт старых сторис ([com.personalization.OnClickListener]). */
    var onClickListener: com.personalization.OnClickListener? = null

    /** Блок не загрузился: код ошибки (HTTP или -1) и сообщение. Виджет при этом скрыт. */
    var onError: ((code: Int, message: String?) -> Unit)? = null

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
     * Хост API v3 этого виджета, без схемы (`app.rees46.ru`): блок, события и «Поделиться» —
     * на v3. `null` — глобальный [Companion.apiV3Domain], а без него старое API. Соседние
     * виджеты друг на друга не влияют. Менять до показа или вызвать [reload]. Ссылку
     * «Поделиться» открывает [handleLink]. На v3 рисуются и опросы слайдов: ответы уходят на тот
     * же хост, а [pollsTransport] их подменяет.
     */
    var apiV3Domain: String? = null

    /**
     * Ссылка слайда → то, что уходит в окно «Поделиться» (например, своя схема приложения).
     * `null` — ссылка как есть. Событие `share` не меняется.
     */
    var shareUrlTransform: ((String) -> String)? = null

    /**
     * Куда уходят ответы на опросы слайдов. `null` — HTTP на хост API v3 блока (без него опросов
     * нет). Свой — для тестов и офлайн-демо; на старом API опросов нет и с ним.
     */
    var pollsTransport: StoriesPollsTransport? = null

    /** Кнопка «Поделиться» и заголовок системного окна. */
    var shareLabel: CharSequence

    /** Тексты карточки опроса: «ответить заново», ошибка отправки, кнопка без `submit_label`. */
    var pollReanswerText: CharSequence

    var pollErrorText: CharSequence

    var pollSubmitText: CharSequence

    /**
     * Загруженные сторис — в порядке сервера, без пустых; кампании-ссылки (API v3) — только со ссылкой для Android. При
     * `viewed_order: end` темы просмотренные — в конце (закреплённые первыми), порядок пересобирается при загрузке и
     * после закрытия просмотра.
     */
    var stories: List<Story> = emptyList()
        private set

    /** Настройки темы блока из ленты API v3; у старой ленты — умолчания. */
    internal var feedSettings: StoriesFeedSettings = StoriesFeedSettings.DEFAULT
        private set

    /**
     * Сколько сохранённых кампаний блока (API v3, `saved_count` ленты): больше 0 и кнопка «Сохранить» включена
     * в теме — в конце ленты папка «Сохранённые» ([openSaved]). Кнопка «Сохранить» и [setFavorite] меняют его
     * на ±1 без перезапроса ленты.
     */
    var savedCount: Int = 0
        private set

    /** Папка «Сохранённые» в конце ленты; строится, когда понадобилась. */
    private var savedFolder: PersonalizationStoryPreview? = null
    private var savedSeq = 0

    /** Просмотренные кампании при прошлой перестановке ленты (`viewed_order: end`): позже просмотренные — в самый конец. */
    private var viewedBefore: Set<Int> = emptySet()

    private var sdk: SDK? = null
    private var instanceHandle: Cancellable? = null
    private var viewer: PersonalizationStoriesViewer? = null
        set(value) {
            field = value
            // The player covers the feed: its video previews wait.
            avatarVideos.suspended = value != null
        }

    /** Видео-превью кампаний (`avatar_video`, API v3, DEV-4943). */
    internal val avatarVideos = StoryAvatarVideos(bar) { index ->
        if (storiesDomain == null) "" else stories.getOrNull(index)?.avatarVideo.orEmpty()
    }
    private var requestSeq = 0
    private var pendingOpen: (() -> Unit)? = null

    /** Хост API v3, с которого пришли [stories]; `null` — старая лента. */
    private var storiesDomain: String? = null

    /** Показ кампании по ссылке «Поделиться» ([handleLink]) вместо блока. */
    private var sharedLink: SharedLink? = null
    private val giveUp = Runnable { fail(StoriesLoader.ERROR_CODE, "stories: no response in ${LOAD_TIMEOUT_MS / 1000} s") }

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
        attrs?.let {
            val array = context.obtainStyledAttributes(it, R.styleable.PersonalizationStories)
            code = array.getString(R.styleable.PersonalizationStories_code)
            shopId = array.getString(R.styleable.PersonalizationStories_shop_id)
            array.recycle()
        }
        addView(bar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        bar.onItemClick = { index, _ -> open(index) }
        // Загрузчик ставится один раз: каждая установка перерисовывает ленту.
        bar.imageLoader = { view, url -> imageLoader?.invoke(view, url) ?: SearchImages.load(view, url, firstFrame = true) }
        bar.showSkeleton()
    }

    /** Явный инстанс SDK; блок загружается сразу. */
    fun attach(sdk: SDK) {
        instanceHandle?.cancel()
        instanceHandle = null
        this.sdk = sdk
        reload()
    }

    /** Перезагрузить блок [code]. */
    fun reload() {
        val blockCode = code?.takeIf { it.isNotBlank() } ?: run {
            fail(StoriesLoader.ERROR_CODE, "PersonalizationStories: code is not set")
            return
        }
        val sdk = sdk ?: return
        val seq = ++requestSeq
        if (stories.isEmpty()) {
            visibility = View.VISIBLE
            bar.showSkeleton()
        }
        startGiveUp()
        val shared = sharedLink
        val domain = shared?.domain ?: v3Domain(apiV3Domain)
        val onLoaded = { feed: StoriesFeed ->
            if (seq == requestSeq) {
                removeCallbacks(giveUp)
                // Просмотренные — в конец ленты, если тема просит (DEV-4951); при `keep` порядок сервера.
                stories = StoriesPlayerBehavior.orderViewed(feed.settings, feed.stories)
                viewedBefore = StoriesPlayerBehavior.viewedIds(stories)
                feedSettings = feed.settings
                savedCount = feed.savedCount
                storiesDomain = domain
                avatarVideos.reset()
                render()
                pendingOpen?.also { pendingOpen = null }?.invoke()
            }
        }
        val onFailed = { code: Int, message: String? -> if (seq == requestSeq) fail(code, message) }
        if (shared != null) {
            StoriesApiV3.story(sdk, shared.domain, shared.link, onLoaded, onFailed)
        } else {
            StoriesLoader.load(sdk, blockCode, domain, onLoaded, onFailed)
        }
    }

    /**
     * Открыть просмотр со сторис [index]. До загрузки блока — откроется, когда он придёт.
     * Просмотр уже открыт — листает к ней в нём, не пересоздавая его (F11). Кампания-ссылка (API v3,
     * [Story.isLink]) просмотр не открывает: это тап на её превью — переход по ссылке.
     */
    fun open(index: Int) {
        if (stories.isEmpty()) {
            pendingOpen = { open(index) }
            return
        }
        val story = stories.getOrNull(index) ?: return
        if (story.isLink) {
            followLink(story)
            return
        }
        if (viewer?.showStory(story.id) == true) return
        viewer?.dismiss()
        viewer = newViewer(context, stories, index).also { viewer ->
            viewer.setOnDismissListener { onViewerClosed(viewer, null) }
            viewer.show()
        }
    }

    /**
     * Открыть папку «Сохранённые» (API v3): запросить сохранённые кампании блока и показать их в том же просмотре,
     * последние сохранённые первыми. Закрытие переносит реакции, сохранение и просмотр в кампании ленты. Папка
     * пришла пустой — она пропадает из ленты. Без API v3 — ничего.
     */
    fun openSaved() {
        val sdk = sdk ?: return
        val domain = storiesDomain ?: return
        val blockCode = code?.takeIf { it.isNotBlank() } ?: return
        val seq = ++savedSeq
        StoriesApiV3.saved(sdk, domain, blockCode, { feed ->
            if (seq != savedSeq) return@saved
            if (feed.stories.isEmpty()) {
                savedCount = 0
                render()
                return@saved
            }
            viewer?.dismiss()
            viewer = newViewer(context, feed.stories, 0).also { viewer ->
                viewer.setOnDismissListener { onViewerClosed(viewer, feed.stories) }
                viewer.show()
            }
        }, { code, _ ->
            // The code only: the message of a failed request is the answer's body.
            SDK.error("PersonalizationStories: saved request failed ($code)")
        })
    }

    /**
     * Просмотр закрыт. Из папки «Сохранённые» ([folder]) реакции, сохранение и просмотр переносятся в те же
     * кампании ленты, как `closeSavedFolder` веб-SDK.
     */
    private fun onViewerClosed(closed: PersonalizationStoriesViewer, folder: List<Story>?) {
        if (viewer === closed) viewer = null
        folder?.forEach { saved ->
            val story = stories.firstOrNull { it.id == saved.id } ?: return@forEach
            story.reaction = saved.reaction
            story.isFavorite = saved.isFavorite
            story.isViewed = story.isViewed || saved.isViewed
        }
        reorderFeed()
        render()
    }

    /**
     * `viewed_order: end` (DEV-4951): после закрытия просмотра просмотренные уходят в конец, только что просмотренные —
     * в самый конец. Пока просмотр открыт, порядок не меняется.
     */
    private fun reorderFeed() {
        if (feedSettings.viewedOrder != StoriesFeedSettings.ViewedOrder.END) return
        stories = StoriesPlayerBehavior.orderViewed(feedSettings, stories, viewedBefore)
        viewedBefore = StoriesPlayerBehavior.viewedIds(stories)
    }

    /**
     * Тап на превью кампании-ссылки (DEV-4942): события `preview_click`, `view`, `click` (слушателям — `link_open`),
     * отметка просмотра, затем переход, как по ссылке кнопки слайда: [onClickListener] `onClick(url)`, `true` —
     * открывает SDK. Открытый просмотр закрывается.
     */
    private fun followLink(story: Story) {
        if (story.link.isEmpty()) return
        StoriesActions.followLink(sdk, storiesDomain, code, story)
        viewer?.dismiss()
        render()
        val clicks = onClickListener ?: object : com.personalization.OnClickListener {}
        if (clicks.onClick(story.link) && !context.openStoriesUrl(story.link)) {
            SDK.error("PersonalizationStories: no app can open the link")
        }
    }

    /** Сохранили кампанию или убрали из сохранённых: папка появляется или пропадает без перезапроса ленты. */
    private fun changeSaved(saved: Boolean) {
        savedCount = (savedCount + if (saved) 1 else -1).coerceAtLeast(0)
        render()
    }

    /** Открыть просмотр со сторис с id [storyId]. */
    fun openStory(storyId: Int) {
        if (stories.isEmpty()) {
            pendingOpen = { openStory(storyId) }
            return
        }
        stories.indexOfFirst { it.id == storyId }.takeIf { it >= 0 }?.let(::open)
    }

    /** То же по id строкой — как его отдают другие платформы (F12). Не число — ничего. */
    fun openStory(storyId: String) {
        storyId.trim().toIntOrNull()?.let { openStory(it) }
    }

    /**
     * Реакция посетителя на кампанию [storyId] (API v3): [StoryReaction.LIKE], [StoryReaction.DISLIKE] или
     * `null` — снять. Меняет [Story.reaction] и отправляет `like`, `dislike` или `unlike` со слайдом на экране
     * (просмотр закрыт — со слайда, с которого кампания откроется). На старом API событие слышат только
     * слушатели событий SDK. `false` — такой кампании в ленте нет.
     */
    fun setReaction(storyId: Int, reaction: StoryReaction?): Boolean {
        val story = stories.firstOrNull { it.id == storyId } ?: return false
        if (viewer?.setReaction(storyId, reaction) != true) StoriesActions.react(sdk, storiesDomain, code, story, reaction)
        return true
    }

    /**
     * Кампания [storyId] сохранена посетителем или нет (API v3, кнопка «Сохранить»): меняет [Story.isFavorite],
     * отправляет `favorite` или `unfavorite`, как [setReaction], и пересчитывает [savedCount]. `false` — такой
     * кампании в ленте нет.
     */
    fun setFavorite(storyId: Int, favorite: Boolean): Boolean {
        val story = stories.firstOrNull { it.id == storyId } ?: return false
        if (viewer?.setFavorite(storyId, favorite) == true) return true
        val changed = story.isFavorite != favorite
        StoriesActions.favorite(sdk, storiesDomain, code, story, favorite)
        if (changed) changeSaved(favorite)
        return true
    }

    /** Пауза открытого просмотра (B8); без просмотра — ничего. */
    fun pause() {
        viewer?.pause()
    }

    fun resume() {
        viewer?.resume()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        avatarVideos.attach(viewTreeObserver)
        if (sdk != null || stories.isNotEmpty()) return
        startGiveUp()
        instanceHandle = try {
            Rees46.awaitInstance(shopId) { resolved -> MainThread.run { attach(resolved) } }
        } catch (throwable: Throwable) {
            fail(
                StoriesLoader.ERROR_CODE,
                "PersonalizationStories: cannot resolve an SDK for shopId=$shopId — set app:shop_id " +
                    "to pick a shop when several are registered. ${throwable.message}"
            )
            null
        }
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        // The app goes to the background or comes back: the video previews pause or play.
        avatarVideos.windowVisible = visibility == View.VISIBLE
    }

    override fun onDetachedFromWindow() {
        avatarVideos.detach(viewTreeObserver)
        // A late answer of the "Saved" folder opens nothing.
        savedSeq++
        instanceHandle?.cancel()
        instanceHandle = null
        removeCallbacks(giveUp)
        viewer?.dismiss()
        viewer = null
        super.onDetachedFromWindow()
    }

    private fun startGiveUp() {
        removeCallbacks(giveUp)
        postDelayed(giveUp, LOAD_TIMEOUT_MS)
    }

    /** Ошибка: поздний ответ уже не нужен, пустой блок прячется, хост узнаёт. */
    private fun fail(code: Int, message: String?) {
        removeCallbacks(giveUp)
        requestSeq++
        instanceHandle?.cancel()
        instanceHandle = null
        pendingOpen = null
        // The code only: the message of a failed request is the answer's body.
        SDK.error("PersonalizationStories: request failed ($code)")
        if (stories.isEmpty()) visibility = View.GONE
        onError?.invoke(code, message)
    }

    private fun render() {
        visibility = if (stories.isEmpty()) View.GONE else View.VISIBLE
        // API v3, как веб-SDK: просмотренность — `viewed` ленты и уход вперёд в этой сессии (R8).
        if (storiesDomain != null) {
            bar.footer = if (sharedLink == null && feedSettings.savedFolderShown(savedCount)) savedFolder() else null
            bar.items = stories.map(StoriesMapping::itemV3)
            return
        }
        bar.footer = null
        val seen = StoriesSeenStore.forSdk(context, sdk, shopId)
        bar.items = stories.map { StoriesMapping.item(it, seen.seen(it.id)) }
    }

    /** Папка «Сохранённые»: закладка цвета нажатой кнопки темы на круге, подпись из ресурсов SDK. */
    private fun savedFolder(): PersonalizationStoryPreview {
        val folder = savedFolder ?: PersonalizationStoryPreview(context).also { folder ->
            val label = context.getString(R.string.personalization_stories_saved)
            folder.title = label
            folder.contentDescription = label
            folder.state = PersonalizationStoryCover.State.VIEWED
            folder.cover.imageView.background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL
                setColor(PersonalizationTheme.color(context, R.color.personalization_background_input))
            }
            folder.cover.imageView.setImageDrawable(StoryActionIcon(StoryAction.SAVE, 0, filled = true, fraction = SAVED_ICON_FRACTION))
            folder.setOnClickListener { openSaved() }
            savedFolder = folder
        }
        folder.cover.coverSize = bar.coverSize
        (folder.cover.imageView.drawable as? StoryActionIcon)?.color = StoryActionButton.activeColor(feedSettings)
        return folder
    }

    private fun texts() = StoriesTexts(
        promoCaption, promoCopiedText, productButtonText, showProductsText, hideProductsText,
        retryText, closeLabel, soundOnLabel, soundOffLabel, shareLabel,
        pollReanswerText, pollErrorText, pollSubmitText
    )

    private fun newViewer(context: Context, stories: List<Story>, index: Int) =
        PersonalizationStoriesViewer(context, stories, index).also { viewer ->
            viewer.code = code
            viewer.sdk = sdk
            viewer.shopId = shopId
            viewer.imageLoader = imageLoader
            viewer.shareUrlTransform = shareUrlTransform
            viewer.onClickListener = this@PersonalizationStories.onClickListener
            viewer.apiV3Domain = storiesDomain
            viewer.feedSettings = feedSettings
            viewer.onSavedChange = ::changeSaved
            // Кампания по ссылке «Поделиться» открывается с `shared_open`, без `preview_click`.
            viewer.trackOpen = sharedLink == null
            viewer.pollsTransport = pollsTransport.takeIf { storiesDomain != null }
            viewer.applyTexts(texts())
        }

    companion object {
        /** Сколько ждать блок, прежде чем сдаться и спрятать виджет. */
        internal const val LOAD_TIMEOUT_MS = 15_000L

        /** Закладка папки «Сохранённые» — доля круга обложки, как в веб-SDK. */
        private const val SAVED_ICON_FRACTION = 0.45f

        /** Хост ЛК, на котором живёт API v3 сторис, если у магазина нет своего домена ЛК. */
        const val DEFAULT_API_V3_DOMAIN = "app.rees46.ru"

        /**
         * Лента сторис API v3 для всех виджетов, [show] и [handleLink] без своего `apiV3Domain` —
         * хост ЛК без схемы, как `Rees46Config.apiDomain`, например [DEFAULT_API_V3_DOMAIN]. Задан —
         * их запросы (лента, кампания по ссылке, события) идут на `https://{apiV3Domain}`: работают
         * правила блока, опросы слайдов, «Поделиться» и ссылки на сторис. `null` (по умолчанию) —
         * старые `stories/{code}` и `track/stories`. Задавать до показа сторис; проще — [enableApiV3].
         */
        @Volatile
        var apiV3Domain: String? = null

        /**
         * Включить ленту сторис API v3 (аналог `api_version: 3` веб-SDK): [domain] — хост ЛК без схемы,
         * по умолчанию [DEFAULT_API_V3_DOMAIN]; свой домен ЛК — опцией. То же, что задать [apiV3Domain].
         */
        @JvmStatic
        @JvmOverloads
        fun enableApiV3(domain: String = DEFAULT_API_V3_DOMAIN) {
            apiV3Domain = domain
        }

        /** Хост v3 экземпляра, без него — глобальный; пустой — нет. */
        internal fun v3Domain(own: String? = null): String? =
            own?.trim()?.takeIf { it.isNotEmpty() } ?: apiV3Domain?.trim()?.takeIf { it.isNotEmpty() }

        /**
         * Показать сторис блока [code] без ленты (B8): загрузить блок и открыть просмотр
         * со сторис [startStoryId] (нет такой — с первой). SDK — [sdk], иначе инстанс
         * магазина [shopId]. Тексты `null` — по умолчанию из ресурсов.
         *
         * Пустой блок, ошибка загрузки, магазин не найден или 15 с без ответа — [onError],
         * и показ на этом заканчивается. Просмотр закрыли — [onClose] (F12; на RN и Flutter
         * так завершаются Promise и Future). Возвращает отмену ещё не открытого показа.
         */
        @JvmStatic
        @JvmOverloads
        fun show(
            context: Context,
            code: String,
            sdk: SDK? = null,
            shopId: String? = null,
            startStoryId: Int? = null,
            onClickListener: com.personalization.OnClickListener? = null,
            onError: ((code: Int, message: String?) -> Unit)? = null,
            onClose: (() -> Unit)? = null,
            imageLoader: ((ImageView, String) -> Unit)? = null,
            promoCaption: CharSequence? = null,
            promoCopiedText: CharSequence? = null,
            productButtonText: CharSequence? = null,
            showProductsText: CharSequence? = null,
            hideProductsText: CharSequence? = null,
            retryText: CharSequence? = null,
            closeLabel: CharSequence? = null,
            soundOnLabel: CharSequence? = null,
            soundOffLabel: CharSequence? = null
        ): Cancellable {
            val texts = hostTexts(
                context, promoCaption, promoCopiedText, productButtonText, showProductsText, hideProductsText,
                retryText, closeLabel, soundOnLabel, soundOffLabel
            )
            return detached(context, code, shopId, onClickListener, onError, imageLoader, texts)
                .showDetached(sdk, startStoryId, onClose)
        }

        /**
         * [show] со сторис [startStoryId], заданной строкой, как в контракте и на других платформах:
         * id, который не сторис блока (или не число), — показ с первой сторис.
         */
        @JvmStatic
        fun show(
            context: Context,
            code: String,
            sdk: SDK? = null,
            shopId: String? = null,
            startStoryId: String,
            onClickListener: com.personalization.OnClickListener? = null,
            onError: ((code: Int, message: String?) -> Unit)? = null,
            onClose: (() -> Unit)? = null,
            imageLoader: ((ImageView, String) -> Unit)? = null,
            promoCaption: CharSequence? = null,
            promoCopiedText: CharSequence? = null,
            productButtonText: CharSequence? = null,
            showProductsText: CharSequence? = null,
            hideProductsText: CharSequence? = null,
            retryText: CharSequence? = null,
            closeLabel: CharSequence? = null,
            soundOnLabel: CharSequence? = null,
            soundOffLabel: CharSequence? = null
        ): Cancellable = show(
            context, code, sdk, shopId, startStoryId.trim().toIntOrNull(), onClickListener, onError, onClose, imageLoader,
            promoCaption, promoCopiedText, productButtonText, showProductsText, hideProductsText, retryText, closeLabel,
            soundOnLabel, soundOffLabel
        )

        /**
         * [show] на API v3: [apiV3Domain] — как у виджета, `null` — глобальный;
         * [shareLabel], [shareUrlTransform], тексты опросов и [pollsTransport] — как у виджета.
         */
        @JvmStatic
        fun show(
            context: Context,
            code: String,
            sdk: SDK? = null,
            shopId: String? = null,
            startStoryId: Int? = null,
            onClickListener: com.personalization.OnClickListener? = null,
            onError: ((code: Int, message: String?) -> Unit)? = null,
            onClose: (() -> Unit)? = null,
            imageLoader: ((ImageView, String) -> Unit)? = null,
            promoCaption: CharSequence? = null,
            promoCopiedText: CharSequence? = null,
            productButtonText: CharSequence? = null,
            showProductsText: CharSequence? = null,
            hideProductsText: CharSequence? = null,
            retryText: CharSequence? = null,
            closeLabel: CharSequence? = null,
            soundOnLabel: CharSequence? = null,
            soundOffLabel: CharSequence? = null,
            shareLabel: CharSequence? = null,
            apiV3Domain: String? = null,
            shareUrlTransform: ((String) -> String)? = null,
            pollReanswerText: CharSequence? = null,
            pollErrorText: CharSequence? = null,
            pollSubmitText: CharSequence? = null,
            pollsTransport: StoriesPollsTransport? = null
        ): Cancellable {
            val texts = hostTexts(
                context, promoCaption, promoCopiedText, productButtonText, showProductsText, hideProductsText,
                retryText, closeLabel, soundOnLabel, soundOffLabel, shareLabel,
                pollReanswerText, pollErrorText, pollSubmitText
            )
            val widget = detached(context, code, shopId, onClickListener, onError, imageLoader, texts)
            widget.apiV3Domain = apiV3Domain
            widget.shareUrlTransform = shareUrlTransform
            widget.pollsTransport = pollsTransport
            return widget.showDetached(sdk, startStoryId, onClose)
        }

        /**
         * Открыть кампанию по ссылке «Поделиться»
         * `https://<сайт>/<путь>?r46_stories=<code>&r46_story=<id>[&r46_slide=<id>]` (другие
         * параметры не мешают). Параметры — как у [show], без `code` и `startStoryId`.
         *
         * `false` — это не ссылка сторис или нет хоста v3 ([apiV3Domain], без него глобальный
         * [Companion.apiV3Domain]): ничего не происходит.
         * `true` — дальше асинхронно, как [show]: дождаться SDK, загрузить кампанию, открыть
         * просмотр со слайда ссылки (`r46_slide`, если он есть в первой сторис ответа, иначе
         * `start_position` ответа), закрыв другой открытый просмотр V2, и отправить `shared_open`
         * с этим слайдом. Ошибка, 404, пусто, таймаут — [onError], ничего
         * не показано. Та же ссылка, пока грузится или её просмотр открыт, — игнорируется.
         *
         * Звать из `onCreate` (холодный старт по App Link) и `onNewIntent` активности со ссылкой
         * `intent.dataString`: показ дождётся инициализации SDK.
         */
        @JvmStatic
        @JvmOverloads
        fun handleLink(
            context: Context,
            url: String,
            sdk: SDK? = null,
            shopId: String? = null,
            onClickListener: com.personalization.OnClickListener? = null,
            onError: ((code: Int, message: String?) -> Unit)? = null,
            onClose: (() -> Unit)? = null,
            imageLoader: ((ImageView, String) -> Unit)? = null,
            promoCaption: CharSequence? = null,
            promoCopiedText: CharSequence? = null,
            productButtonText: CharSequence? = null,
            showProductsText: CharSequence? = null,
            hideProductsText: CharSequence? = null,
            retryText: CharSequence? = null,
            closeLabel: CharSequence? = null,
            soundOnLabel: CharSequence? = null,
            soundOffLabel: CharSequence? = null,
            shareLabel: CharSequence? = null,
            apiV3Domain: String? = null,
            shareUrlTransform: ((String) -> String)? = null,
            pollReanswerText: CharSequence? = null,
            pollErrorText: CharSequence? = null,
            pollSubmitText: CharSequence? = null,
            pollsTransport: StoriesPollsTransport? = null
        ): Boolean {
            val domain = v3Domain(apiV3Domain) ?: return false
            val link = StoriesShare.parseLink(url) ?: return false
            if (link == SharedLinks.current) return true
            SharedLinks.pending?.cancel()
            SharedLinks.current = link
            val texts = hostTexts(
                context, promoCaption, promoCopiedText, productButtonText, showProductsText, hideProductsText,
                retryText, closeLabel, soundOnLabel, soundOffLabel, shareLabel,
                pollReanswerText, pollErrorText, pollSubmitText
            )
            val failed: (Int, String?) -> Unit = { code, message ->
                SharedLinks.finish(link)
                onError?.invoke(code, message)
            }
            val widget = detached(context, link.code, shopId, onClickListener, failed, imageLoader, texts)
            widget.sharedLink = SharedLink(link, domain)
            widget.apiV3Domain = domain
            widget.shareUrlTransform = shareUrlTransform
            widget.pollsTransport = pollsTransport
            // Отмена уже открытого показа ничего не делает — её можно держать и после показа.
            val pending = widget.showDetached(sdk, null) {
                SharedLinks.finish(link)
                onClose?.invoke()
            }
            if (SharedLinks.current == link) SharedLinks.pending = pending
            return true
        }

        /** Тексты хоста; `null` — по умолчанию из ресурсов. */
        private fun hostTexts(
            context: Context,
            promoCaption: CharSequence?,
            promoCopiedText: CharSequence?,
            productButtonText: CharSequence?,
            showProductsText: CharSequence?,
            hideProductsText: CharSequence?,
            retryText: CharSequence?,
            closeLabel: CharSequence?,
            soundOnLabel: CharSequence?,
            soundOffLabel: CharSequence?,
            shareLabel: CharSequence? = null,
            pollReanswerText: CharSequence? = null,
            pollErrorText: CharSequence? = null,
            pollSubmitText: CharSequence? = null
        ): StoriesTexts {
            val defaults = StoriesTexts.defaults(context)
            return StoriesTexts(
                promoCaption ?: defaults.promoCaption, promoCopiedText ?: defaults.promoCopiedText,
                productButtonText ?: defaults.productButtonText, showProductsText ?: defaults.showProductsText,
                hideProductsText ?: defaults.hideProductsText, retryText ?: defaults.retryText,
                closeLabel ?: defaults.closeLabel, soundOnLabel ?: defaults.soundOnLabel,
                soundOffLabel ?: defaults.soundOffLabel, shareLabel ?: defaults.shareLabel,
                pollReanswerText ?: defaults.pollReanswerText, pollErrorText ?: defaults.pollErrorText,
                pollSubmitText ?: defaults.pollSubmitText
            )
        }

        private fun detached(
            context: Context,
            code: String,
            shopId: String?,
            onClickListener: com.personalization.OnClickListener?,
            onError: ((code: Int, message: String?) -> Unit)?,
            imageLoader: ((ImageView, String) -> Unit)?,
            texts: StoriesTexts
        ) = PersonalizationStories(context).also { widget ->
            widget.code = code
            widget.shopId = shopId
            widget.onClickListener = onClickListener
            widget.onError = onError
            widget.imageLoader = imageLoader
            widget.applyTexts(texts)
        }
    }

    private fun applyTexts(texts: StoriesTexts) {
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

    /**
     * Показ без ленты: виджет не на экране, поэтому SDK и таймаут ведутся вручную,
     * а просмотр открывается, как только блок пришёл. Кампания по ссылке ([sharedLink])
     * открывается с первой сторис и слайда ссылки в обход A4, закрыв другие просмотры V2, и
     * шлёт `shared_open` один раз.
     */
    private fun showDetached(explicitSdk: SDK?, startStoryId: Int?, onClose: (() -> Unit)?): Cancellable {
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        handler.postDelayed(giveUp, LOAD_TIMEOUT_MS)
        pendingOpen = open@{
            handler.removeCallbacks(giveUp)
            // На API v3 и лента, где ни у одной кампании нет слайда для показа, — пустая: просмотр бы
            // открылся и тут же закрылся. Кампания по ссылке показывается и такой: ей нужен `shared_open`.
            if (stories.isEmpty() || (storiesDomain != null && sharedLink == null && stories.none(StoriesMapping::hasShownV3))) {
                onError?.invoke(StoriesLoader.ERROR_CODE, "PersonalizationStories.show: block $code is empty")
                return@open
            }
            val shared = sharedLink
            val index = if (shared != null) 0 else startStoryId?.let { id -> stories.indexOfFirst { it.id == id } }?.takeIf { it >= 0 } ?: 0
            val viewer = newViewer(context, stories, index)
            viewer.setOnDismissListener { onClose?.invoke() }
            if (shared == null) {
                viewer.show()
                return@open
            }
            val story = stories[0]
            // Слайд ссылки, если он есть в ответе: `start_position` сервер ставит только по своим
            // слайдам, виртуальные слайды товарных кампаний (`39_2`) он не знает.
            val linked = shared.link.slideId?.let { id -> (0 until story.slidesCount).firstOrNull { story.getSlide(it).id == id } }
            val slide = linked ?: story.startPosition.takeIf { it in 0 until story.slidesCount } ?: 0
            viewer.startSlide = slide
            OpenStoriesViewers.dismissAll()
            viewer.show()
            StoriesActions.track(sdk, shared.domain, shared.link.code, "shared_open", story.id, story.getSlide(slide).id)
        }
        val previousError = onError
        onError = { code, message ->
            handler.removeCallbacks(giveUp)
            previousError?.invoke(code, message)
        }
        if (explicitSdk != null) {
            attach(explicitSdk)
        } else {
            instanceHandle = try {
                Rees46.awaitInstance(shopId) { resolved -> MainThread.run { attach(resolved) } }
            } catch (throwable: Throwable) {
                fail(StoriesLoader.ERROR_CODE, "PersonalizationStories.show: cannot resolve an SDK for shopId=$shopId. ${throwable.message}")
                null
            }
        }
        return Cancellable {
            handler.removeCallbacks(giveUp)
            requestSeq++
            pendingOpen = null
            instanceHandle?.cancel()
            instanceHandle = null
        }
    }
}

/** Кампания по ссылке «Поделиться» и хост API v3, на котором её искать. */
private class SharedLink(val link: StoriesShare.Link, val domain: String)

/** Ссылка, которая грузится или чей просмотр открыт: повтор той же — игнор. Главный поток. */
private object SharedLinks {
    var current: StoriesShare.Link? = null
    var pending: Cancellable? = null

    fun finish(link: StoriesShare.Link) {
        if (current != link) return
        current = null
        pending = null
    }
}
