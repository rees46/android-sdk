package com.personalization.ui.widgets

import android.content.Context
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.view.isVisible
import com.personalization.Cancellable
import com.personalization.R
import com.personalization.Rees46
import com.personalization.SDK
import com.personalization.ui.PersonalizationTheme
import com.personalization.ui.components.PersonalizationButton
import com.personalization.ui.components.PersonalizationEmptyState
import com.personalization.ui.components.PersonalizationLoader
import com.personalization.ui.components.PersonalizationMessage
import com.personalization.ui.components.PersonalizationMessageDate
import com.personalization.ui.components.PersonalizationPageTitle
import com.personalization.ui.components.kitDimen
import com.personalization.ui.components.kitTextColor
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Сообщение группы для [PersonalizationMessageGroupScreen]. Все тексты — готовые строки хоста: даты и время кит не
 * форматирует.
 *
 * - [id] — по нему экран сливает страницы и убирает повторы.
 * - [date] — подпись дня («20 December 2026», «Today»): подряд идущие сообщения с одинаковой — одна секция; пустая —
 *   секция без подписи. Экран её не пересчитывает: если при открытой ленте прошла полночь и подгрузилась старая
 *   страница, один день может стоять под двумя подписями — до следующего показа, который обновит все.
 * - [unread] — ещё не прочитано: такие экран отдаёт в [PersonalizationMessageGroupScreen.onRead].
 * - [clickable] — нажимается ли, когда задан [PersonalizationMessageGroupScreen.onMessageClick]; `false` — сообщение
 *   и не выглядит кнопкой для чтеца экрана.
 */
data class PersonalizationInboxMessage @JvmOverloads constructor(
    val id: String,
    val text: CharSequence,
    val date: CharSequence,
    val title: CharSequence? = null,
    val time: CharSequence? = null,
    val unread: Boolean = false,
    val clickable: Boolean = true
)

/** Страница сообщений: [messages] — новые первыми, как отдаёт API; [hasMore] — есть ли ещё более старые. */
data class PersonalizationInboxPage(
    val messages: List<PersonalizationInboxMessage>,
    val hasMore: Boolean
)

/**
 * Сообщения одной группы лентой по дням: старые сверху, новые снизу. Это история рассылок магазина, а не чат: поля
 * ввода нет.
 *
 * Источник: Figma, страница PersonalAccount — «Messages», лента группы (688:7901). Собран из готовых компонентов кита:
 * заголовок страницы [PersonalizationPageTitle] вида Details — аватар, название и описание одной строкой из [group];
 * под ним даты [PersonalizationMessageDate] и сообщения [PersonalizationMessage]. Поля 16, дата — сообщение 8,
 * сообщение — сообщение 8, сообщение — следующая дата 16. Заголовок закреплён: лента открывается с конца, и «назад»
 * иначе не видно. Мало сообщений — лента начинается сверху. Низ от нижней системной панели отодвигает хост.
 *
 * Данные — только от хоста: [loader] отдаёт страницы, 1 — самые новые. Экран открывается у самого нового сообщения;
 * прокрутка к верху (или место на экране) загружает следующую страницу, пока [PersonalizationInboxPage.hasMore];
 * пустая страница — конец, что бы ни говорил `hasMore`. Страница из одних повторов — не конец: загружается следующая,
 * и только пять таких подряд — конец.
 * Место прокрутки от добавленных сверху сообщений не меняется, повторы по [PersonalizationInboxMessage.id] убираются.
 * Сбой страницы — кнопка [retryText] сверху ленты и [onError]; сама страница не повторяется. Сбой первой загрузки —
 * [errorText] с [retryText] и [onError].
 *
 * Каждый следующий показ загружает страницу 1 и сливает её со списком: в своём отрезке она — правда, со своим порядком
 * и без пропавших из неё, а загруженные сообщения старше последнего общего остаются. Если что-то пропало, страницы хоста
 * сдвинулись, и последняя загруженная запрашивается ещё раз, чтобы ничего не пропустить. Ни одного общего сообщения или у
 * общего другая [PersonalizationInboxMessage.date] (прошла полночь, и подписи старых страниц тоже устарели) — список
 * заменяется страницей 1, и страницы начинаются заново. Список при этом не прячется, сбой только зовёт [onError]. Кто
 * был у самого низа, там и остаётся и видит новое; остальных прокрутка не двигает, а если видимого больше нет — низ.
 *
 * Другая группа ([group] с другим `id`) или другой инстанс ([attach]) — экран начинает заново, поздние ответы
 * прежней отбрасываются.
 *
 * [screenName] — код экрана для попапов v3: при каждом показе экрана — `sdk.popups.screenOpened(screenName)`; `null` —
 * не сообщать. Инстанс SDK экрану нужен только для этого: [shopId] (атрибут `app:shop_id`) или единственный
 * зарегистрированный, через [Rees46.awaitInstance] при показе и только при непустом [screenName]; явный — через
 * [attach]. Без инстанса экран работает и ничего не сообщает.
 */
class PersonalizationMessageGroupScreen @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    /** Закреплённый заголовок: «назад» (только с [onBack]), аватар, название и описание [group]. */
    val title = PersonalizationPageTitle(context)

    /** Магазин; `null` — единственный зарегистрированный. Менять до показа. */
    var shopId: String? = null

    /** Код экрана для попапов v3 (`sdk.popups.screenOpened`) при каждом показе; `null` — не сообщать. */
    var screenName: String? = DEFAULT_SCREEN_NAME
        set(value) {
            field = value
            if (sdk == null && isAttachedToWindow) resolve()
        }

    /**
     * Группа на экране — та, что пришла в списке [PersonalizationMessagesScreen]; без неё загружать нечего. Та же
     * (`id`) с новыми данными только меняет заголовок; другая — экран начинает заново. Загрузка другой группы
     * начинается после текущего кода хоста: [group] и [loader] можно менять в любом порядке.
     */
    var group: PersonalizationInboxGroup? = null
        set(value) {
            if (field == value) return
            val other = field?.id != value?.id
            field = value
            applyTitle()
            if (other) restart()
        }

    /**
     * Загрузчик страниц хоста: номер страницы с 1, 1 — самые новые сообщения. Исключение — ошибка загрузки.
     * Начинается на главном потоке: сеть и разбор хост уводит в свой диспетчер. Экран, снятый с окна, загрузку
     * отменяет.
     *
     * Заданный на показанном экране, где ничего не загружено и загрузка не идёт, загружает сразу. Иначе новый
     * загрузчик зовёт следующая загрузка, поэтому хост может задавать его заново при каждой привязке.
     *
     * Подписи дней в ответе — на момент загрузки: см. [PersonalizationInboxMessage.date] о полуночи.
     */
    var loader: (suspend (page: Int) -> PersonalizationInboxPage)? = null
        set(value) {
            if (field === value) return
            field = value
            if (shown && loaded == null && !loading) reload() else render()
        }

    /** Загруженные сообщения, новые первыми, как их отдаёт [loader]; до первой загрузки — пусто. */
    val messages: List<PersonalizationInboxMessage>
        get() = loaded.orEmpty()

    // --- Тексты; локализация за хостом. null и пустая строка — текст по умолчанию -----------------

    /** Текст, когда сообщений в группе нет. */
    var emptyText: CharSequence? = DEFAULT_EMPTY_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_EMPTY_TEXT)
            emptyView.text = field
        }

    var errorText: CharSequence? = DEFAULT_ERROR_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_ERROR_TEXT)
            errorState.text = field
        }

    /** Кнопка на ошибке первой загрузки и на ошибке страницы. */
    var retryText: CharSequence? = DEFAULT_RETRY_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_RETRY_TEXT)
            retryButton.text = field
            feed.retryText = field
        }

    // --- Вид ---------------------------------------------------------------------------------------

    /** Загрузчик картинки аватара; `null` — Glide из SDK. */
    var imageLoader: ((ImageView, String) -> Unit)? = null
        set(value) {
            field = value
            applyTitle()
        }

    // --- Обработчики ---------------------------------------------------------------------------------

    /** «Назад» заголовка; `null` — без кнопки. */
    var onBack: (() -> Unit)? = null
        set(value) {
            field = value
            title.showBack = value != null
        }

    /** Нажатие на сообщение с [PersonalizationInboxMessage.clickable]; `null` — сообщения не нажимаются. */
    var onMessageClick: ((PersonalizationInboxMessage) -> Unit)? = null
        set(value) {
            field = value
            feed.onMessageClick = value
        }

    /**
     * Показанные непрочитанные сообщения (всех загруженных страниц), старые первыми — хосту, отметить прочитанными.
     * Каждый `id` — один раз за жизнь экрана; другая группа считается заново. Зовётся после раскладки ленты.
     */
    var onRead: ((List<PersonalizationInboxMessage>) -> Unit)? = null
        set(value) {
            field = value
            scheduleRead()
        }

    /** Ошибка загрузки: исключение [loader]. Показанные сообщения при этом остаются. */
    var onError: ((Throwable) -> Unit)? = null

    // --- Вид, внутри -----------------------------------------------------------------------------------

    private val content = LinearLayout(context)

    /** Лента сообщений. */
    internal val feed = MessageFeedView(context)
    internal val status = FrameLayout(context)
    internal val loaderView = PersonalizationLoader(context)
    internal val errorView = LinearLayout(context)
    private val errorState = PersonalizationEmptyState(context)
    internal val retryButton = PersonalizationButton(context)
    internal val emptyView = PersonalizationEmptyState(context)

    // --- Состояние ----------------------------------------------------------------------------------

    /** Где продолжается загрузчик хоста; `null` — главный поток. Тесты подменяют. */
    internal var dispatcher: CoroutineDispatcher? = null
        set(value) {
            field = value
            scope = null
        }

    private var scope: CoroutineScope? = null

    // Первая страница: первая загрузка и обновление на показе.
    private var job: Job? = null
    private var loadSeq = 0
    internal var loading = false
        private set

    // Следующая страница, рядом с обновлением: слияние ей не мешает, замена списка — отменяет.
    private var pageJob: Job? = null
    private var pageSeq = 0
    internal var loadingPage = false
        private set

    // Сообщения всех страниц, новые первыми; null — удачной загрузки ещё не было.
    private var loaded: List<PersonalizationInboxMessage>? = null
    private var nextPage = FIRST_PAGE + 1
    private var hasMore = false

    // Страниц подряд без единого нового сообщения.
    private var barrenPages = 0

    // Последняя страница упала: до Retry не повторяется.
    private var pageFailed = false

    // Последняя загрузка упала, а показать нечего: экран ошибки.
    private var failed = false

    // Отданные в onRead.
    private val read = mutableSetOf<String>()

    private var sdk: SDK? = null
    private var instanceHandle: Cancellable? = null

    // Виден ли экран сейчас: каждый переход в «виден» — один показ.
    private var shown = false
    private var reported = false

    init {
        setBackgroundColor(PersonalizationTheme.color(context, R.color.personalization_background_generic))
        val padding = kitDimen(R.dimen.personalization_spacing_xl)

        title.variant = PersonalizationPageTitle.Variant.DETAILS
        title.showBack = false
        title.onBack = { onBack?.invoke() }
        title.setPadding(padding, 0, padding, 0)

        content.orientation = LinearLayout.VERTICAL
        content.addView(title, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        val body = FrameLayout(context)
        content.addView(body, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        feed.onTop = { loadMore() }
        feed.onRetry = { retryPage() }
        body.addView(feed, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        // Загрузчик, ошибка и «сообщений нет» — по центру места под заголовком.
        status.setPadding(padding, 0, padding, 0)
        status.addView(loaderView, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        errorView.orientation = LinearLayout.VERTICAL
        errorView.gravity = Gravity.CENTER_HORIZONTAL
        errorState.setPadding(errorState.paddingLeft, errorState.paddingTop, errorState.paddingRight, padding)
        errorView.addView(errorState, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        retryButton.size = PersonalizationButton.Size.MD
        retryButton.buttonView = PersonalizationButton.ButtonView.SECONDARY
        retryButton.iconStart = R.drawable.personalization_ic_arrow_rotate_cw
        retryButton.setOnClickListener { reload() }
        errorView.addView(retryButton, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        status.addView(errorView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        emptyView.kitTextColor(R.color.personalization_text_hint)
        status.addView(emptyView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        body.addView(status, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        attrs?.let {
            val array = context.obtainStyledAttributes(it, R.styleable.PersonalizationMessageGroupScreen, defStyleAttr, 0)
            try {
                shopId = array.getString(R.styleable.PersonalizationMessageGroupScreen_shop_id)
            } finally {
                array.recycle()
            }
        }
        errorState.text = errorText
        retryButton.text = retryText
        feed.retryText = retryText
        emptyView.text = emptyText
        applyTitle()
        render()
    }

    /** Явный инстанс вместо резолва по [shopId] — для кода экрана. Другой вместо прежнего — экран начинает заново. */
    fun attach(sdk: SDK) {
        instanceHandle?.cancel()
        instanceHandle = null
        val previous = this.sdk
        if (previous === sdk) return
        this.sdk = sdk
        reported = false
        report()
        if (previous != null) restart()
    }

    /**
     * Загрузить новые сообщения сейчас — то же, что новый показ; хосту — например, когда пришёл пуш. На ошибке первой
     * загрузки — как [retryText]. Пока загрузка в пути, новая не начинается.
     */
    fun reload() {
        if (loading) return
        failed = false
        load()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (sdk == null) resolve()
        updateShown()
    }

    override fun onDetachedFromWindow() {
        instanceHandle?.cancel()
        instanceHandle = null
        shown = false
        // Ушёл с окна — ответы в пути больше не нужны: следующий показ загрузит заново.
        stopLoading()
        stopPage()
        render()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        updateShown()
    }

    /** Инстанс ищется только для кода экрана: без кода его не ищем. */
    private fun resolve() {
        if (reportedName == null || instanceHandle != null) return
        instanceHandle = try {
            Rees46.awaitInstance(shopId) { resolved -> MainThread.run { attach(resolved) } }
        } catch (throwable: Throwable) {
            SDK.error(
                "PersonalizationMessageGroupScreen: cannot resolve an SDK for shopId=$shopId — " +
                    "set app:shop_id to pick a shop when several are registered; the screen reports no screen code.",
                throwable
            )
            null
        }
    }

    /**
     * Экран стал виден — показ: код экрана для попапов v3 и загрузка, как [reload]. Скрылся — следующий показ новый.
     */
    private fun updateShown() {
        val visible = isAttachedToWindow && isShown
        if (visible == shown) return
        shown = visible
        if (!visible) {
            reported = false
            return
        }
        report()
        reload()
        // Пришедшее, пока экран был скрыт, показано только сейчас.
        scheduleRead()
        feed.checkTop()
    }

    /** Код экрана — один раз на показ, как только есть и показ, и инстанс. */
    private fun report() {
        if (!shown || reported) return
        val sdk = sdk ?: return
        val name = reportedName ?: return
        reported = true
        sdk.popups.screenOpened(name)
    }

    private val reportedName: String?
        get() = screenName?.trim()?.takeIf { it.isNotEmpty() }

    // --- Загрузка ----------------------------------------------------------------------------------------

    /** Всё заново: другая группа или другой инстанс. */
    private fun restart() {
        stopLoading()
        stopPage()
        loaded = null
        failed = false
        hasMore = false
        read.clear()
        render()
        // Не сразу: хост меняет группу и загрузчик друг за другом, и прежний загрузчик ответил бы не за ту группу.
        post { if (shown && loaded == null && !loading && !failed) reload() }
    }

    /** Первая страница: пока прежняя в пути, новая не начинается. */
    private fun load() {
        val loader = loader
        if (loader == null || group == null) {
            if (loaded == null) SDK.warn("PersonalizationMessageGroupScreen: no group or no loader — the screen has no messages to show")
            render()
            return
        }
        if (loading) return
        loading = true
        val seq = ++loadSeq
        render()
        job = scope().launch {
            val result = ask(loader, FIRST_PAGE)
            // Загрузку сменили или остановили: её ответ уже не нужен.
            if (seq != loadSeq) return@launch
            loading = false
            job = null
            result.fold(::onFirstPage) { error ->
                warn(FIRST_PAGE, error)
                // Показанное остаётся; экран ошибки — только когда показывать нечего.
                if (loaded == null) failed = true
                render()
                onError?.invoke(error)
            }
        }
    }

    /** Верх ленты на экране: следующая страница, если она есть, не в пути и не упала. */
    private fun loadMore() {
        if (!shown || loaded == null || !hasMore || loadingPage || pageFailed) return
        val loader = loader ?: return
        loadingPage = true
        val seq = ++pageSeq
        val page = nextPage
        pageJob = scope().launch {
            val result = ask(loader, page)
            if (seq != pageSeq) return@launch
            loadingPage = false
            pageJob = null
            result.fold(::onNextPage) { error ->
                warn(page, error)
                pageFailed = true
                render()
                onError?.invoke(error)
            }
        }
    }

    private fun retryPage() {
        if (!pageFailed) return
        pageFailed = false
        render()
        loadMore()
    }

    private suspend fun ask(loader: suspend (Int) -> PersonalizationInboxPage, page: Int): Result<PersonalizationInboxPage> =
        try {
            Result.success(loader(page))
        } catch (error: Exception) {
            Result.failure(error)
        }

    private fun warn(page: Int, error: Throwable) =
        SDK.warn("PersonalizationMessageGroupScreen: page $page of the messages did not load: ${error.message}")

    /** Главный диспетчер ищется при первой загрузке, а не при создании экрана. */
    private fun scope(): CoroutineScope =
        scope ?: CoroutineScope(SupervisorJob() + (dispatcher ?: Dispatchers.Main.immediate)).also { scope = it }

    private fun stopLoading() {
        loadSeq++
        job?.cancel()
        job = null
        loading = false
    }

    private fun stopPage() {
        pageSeq++
        pageJob?.cancel()
        pageJob = null
        loadingPage = false
    }

    /** Страница 1: первая загрузка, слияние со списком или, без общих сообщений или с другими датами, его замена. */
    private fun onFirstPage(page: PersonalizationInboxPage) {
        failed = false
        val fresh = page.messages.distinctBy { it.id }
        val byId = fresh.associateBy { it.id }
        val known = loaded.orEmpty()
        val lastCommon = known.indexOfLast { it.id in byId }
        // Подпись дня у известного стала другой — у старых страниц она тоже устарела, а их страница 1 не обновит.
        val datesChanged = known.any { old -> byId[old.id]?.let { it.date.toString() != old.date.toString() } == true }
        if (lastCommon < 0 || datesChanged) {
            stopPage()
            loaded = fresh
            nextPage = FIRST_PAGE + 1
            hasMore = page.hasMore && fresh.isNotEmpty()
            pageFailed = false
            barrenPages = 0
            render(toEnd = lastCommon < 0)
        } else {
            val older = known.drop(lastCommon + 1)
            loaded = fresh + older
            // Что-то удалено, и страницы хоста сдвинулись к новым. Страница в пути могла прийти и до сдвига, и после:
            // её ответ не нужен, она запрашивается заново.
            val shifted = known.take(lastCommon + 1).any { it.id !in byId }
            if (shifted) stopPage()
            if (older.isEmpty()) {
                // Весь список — страница 1: дальше вторая, что бы ни было загружено раньше.
                if (nextPage > FIRST_PAGE + 1) stopPage()
                nextPage = FIRST_PAGE + 1
                hasMore = page.hasMore
                barrenPages = 0
            } else if (shifted) {
                // Следующая началась бы с пропуском, поэтому последняя загруженная — ещё раз; первая только что пришла.
                nextPage = maxOf(nextPage - 1, FIRST_PAGE + 1)
                barrenPages = 0
            }
            render()
        }
        scheduleRead()
        feed.checkTop()
    }

    /** Страница старых: новые сообщения сдвигают страницы, поэтому известные в ней — не ошибка. */
    private fun onNextPage(page: PersonalizationInboxPage) {
        val known = loaded.orEmpty()
        val ids = known.mapTo(mutableSetOf()) { it.id }
        val older = page.messages.distinctBy { it.id }.filterNot { it.id in ids }
        loaded = known + older
        nextPage++
        barrenPages = if (older.isEmpty()) barrenPages + 1 else 0
        hasMore = page.hasMore && page.messages.isNotEmpty() && barrenPages < MAX_BARREN_PAGES
        render()
        scheduleRead()
        feed.checkTop()
    }

    // --- Прочитанные ----------------------------------------------------------------------------------

    /** После раскладки, а не посреди неё: хост в ответ может менять экран. */
    private fun scheduleRead() {
        if (onRead == null || !shown) return
        post {
            val handler = onRead
            if (handler == null || !shown) return@post
            val unread = loaded.orEmpty().filter { it.unread && it.id !in read }.asReversed()
            if (unread.isEmpty()) return@post
            unread.forEach { read += it.id }
            handler(unread.toList())
        }
    }

    // --- Раскладка ------------------------------------------------------------------------------

    private fun applyTitle() {
        title.avatar.set(group, imageLoader)
        title.text = group?.title
        title.description = group?.details
    }

    /** [toEnd] — показать самое новое; иначе место прокрутки остаётся, а у самого низа — низ. */
    private fun render(toEnd: Boolean = false) {
        val messages = loaded
        val top = when {
            !hasMore -> MessageFeedView.Top.NONE
            pageFailed -> MessageFeedView.Top.RETRY
            else -> MessageFeedView.Top.LOADER
        }
        feed.show(messages.orEmpty(), if (messages.isNullOrEmpty()) MessageFeedView.Top.NONE else top, toEnd)

        // Ничего не загружено (и без загрузчика тоже) — загрузчик: «сообщений нет» говорит только ответ загрузчика.
        loaderView.isVisible = messages == null && !failed
        errorView.isVisible = messages == null && failed
        retryButton.isEnabled = !loading
        emptyView.isVisible = messages != null && messages.isEmpty()
        status.isVisible = messages.isNullOrEmpty()
    }

    companion object {
        /** Код экрана для попапов v3 по умолчанию. */
        const val DEFAULT_SCREEN_NAME = "message_group"

        const val DEFAULT_EMPTY_TEXT = "No messages here yet."
        const val DEFAULT_ERROR_TEXT = "Could not load the messages."
        const val DEFAULT_RETRY_TEXT = "Retry"

        private const val FIRST_PAGE = 1

        /** Столько страниц подряд из одних повторов — конец: источник не листает. */
        private const val MAX_BARREN_PAGES = 5
    }
}
