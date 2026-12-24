package com.personalization.ui.widgets

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.core.view.isVisible
import com.personalization.Cancellable
import com.personalization.R
import com.personalization.Rees46
import com.personalization.SDK
import com.personalization.ui.PersonalizationTheme
import com.personalization.ui.components.PersonalizationButton
import com.personalization.ui.components.PersonalizationCount
import com.personalization.ui.components.PersonalizationEmptyState
import com.personalization.ui.components.PersonalizationLoader
import com.personalization.ui.components.PersonalizationMenuItem
import com.personalization.ui.components.PersonalizationPageTitle
import com.personalization.ui.components.PersonalizationReviewPhotoViewer
import com.personalization.ui.components.PersonalizationSectionTitle
import com.personalization.ui.components.PersonalizationState
import com.personalization.ui.components.PersonalizationToast
import com.personalization.ui.components.PersonalizationUserReview
import com.personalization.ui.components.kitClip
import com.personalization.ui.components.kitColor
import com.personalization.ui.components.kitDimen
import com.personalization.ui.components.kitDp
import com.personalization.ui.components.kitGaps
import com.personalization.ui.components.kitLoad
import com.personalization.ui.components.kitRole
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Отзывы покупателя: сколько товаров ждут отзыва и оставленные отзывы.
 *
 * Источник: Figma, страница PersonalAccount — «Reviews / My reviews» (708:10818) и «Reviews / No reviews» (651:8255).
 * Собран из готовых компонентов кита: заголовок страницы [PersonalizationPageTitle], строка «Waiting for your
 * reviews» — [PersonalizationMenuItem] с бейджем в рамке 58 Line/Generic с радиусом карточки, подзаголовок
 * [PersonalizationSectionTitle] 20/32, отзывы [PersonalizationUserReview] через линию 1 Line/Generic с зазором 12 по
 * обе стороны, внизу [PersonalizationCount] и кнопка «Load more», как в каталоге. Поля 16; прокручивается весь экран
 * вместе с заголовком. Низ от нижней системной панели отодвигает хост, как у других экранов кабинета.
 *
 * Данные — только от хоста: отзывы покупателя (`GET /reviews/client`) требуют секрет магазина, а кит его не хранит и
 * не шлёт. [loader] — загрузчик страниц хоста, страницы с 1. Страницу 1 экран загружает при **каждом** показе. Пока
 * идёт первая загрузка — загрузчик по центру; её ошибка — [errorText] с кнопкой [retryText] и [onError].
 *
 * Повторный показ списка не прячет. Пришла та же страница 1 — отзывы и загруженные страницы остаются, обновляются
 * только число ждущих и всего; другая — она заменяет список, остальные страницы отбрасываются. Сбой обновления только
 * зовёт [onError].
 *
 * «Load more» ([loadMoreText]) есть, пока у последней страницы [PersonalizationReviewsPage.hasMore]; пустая страница —
 * конец, что бы ни говорил `hasMore`. Отзывы с уже показанными `id` не повторяются. Пока страница грузится, кнопка
 * неактивна; сбой — тост [loadMoreErrorText] и [onError], список остаётся, кнопка снова активна.
 *
 * Строка «Waiting for your reviews» есть при [PersonalizationReviewsPage.waitingCount] больше нуля и заданном
 * [onWaitingClick] (например, открыть [PersonalizationNewReviewScreen]). Отзывов нет — состояние кита: иконка,
 * [emptyText] и кнопка [startShoppingText] (только с [onStartShopping] и без строки ждущих над ним).
 *
 * Нажатие на фото отзыва открывает их просмотр [PersonalizationReviewPhotoViewer] без удаления; на товар —
 * [onProductClick], без обработчика товар не нажимается.
 *
 * [screenName] — код экрана для попапов v3: при каждом показе экрана (прикреплён к окну и виден — пришёл из-под
 * другого экрана, вкладка снова выбрана) — `sdk.popups.screenOpened(screenName)`. `null` — экран о себе не
 * сообщает. Инстанс SDK экрану нужен только для этого: [shopId] (атрибут `app:shop_id`) или единственный
 * зарегистрированный, через [Rees46.awaitInstance] при показе и только при непустом [screenName]; явный — через
 * [attach]. Без инстанса экран работает и ничего не сообщает.
 */
class PersonalizationReviewsScreen @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    /** Заголовок страницы: «назад» (только с [onBack]) и [titleText]; прокручивается с экраном. */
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
     * Загрузчик страниц хоста, страницы с 1. Страница 1 зовётся при каждом показе экрана и по [retryText], следующие —
     * кнопкой [loadMoreText]; исключение — ошибка загрузки. Начинается на главном потоке: сеть и разбор хост уводит в
     * свой диспетчер. Экран, снятый с окна, загрузку отменяет.
     *
     * Заданный на показанном экране, где ничего не загружено и загрузка не идёт, загружает сразу. Иначе новый
     * загрузчик зовёт следующий показ (или [reload]), поэтому хост может задавать его заново при каждой привязке.
     * `null` — загружать нечего: загруженный список остаётся, а пока ничего не загружено — загрузчик кита.
     */
    var loader: (suspend (page: Int) -> PersonalizationReviewsPage)? = null
        set(value) {
            if (field === value) return
            field = value
            if (shown && loaded == null && !loading) reload() else render()
        }

    /** Загруженные отзывы всех страниц, по порядку хоста; до первой удачной загрузки — пусто. */
    val reviews: List<PersonalizationReviewRecord>
        get() = loaded.orEmpty()

    // --- Тексты; локализация за хостом. null и пустая строка — текст по умолчанию -----------------

    var titleText: CharSequence? = DEFAULT_TITLE_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_TITLE_TEXT)
            title.text = field
        }

    /** Строка с числом товаров, которые ждут отзыва. */
    var waitingText: CharSequence? = DEFAULT_WAITING_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_WAITING_TEXT)
            waitingItem.text = field
        }

    /** Подзаголовок над отзывами. */
    var reviewsTitleText: CharSequence? = DEFAULT_REVIEWS_TITLE_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_REVIEWS_TITLE_TEXT)
            reviewsTitle.text = field
        }

    /** Слово перед числом показанных: «Showed 10 from 55». */
    var countPrefix: CharSequence? = DEFAULT_COUNT_PREFIX
        set(value) {
            field = value.orDefault(DEFAULT_COUNT_PREFIX)
            render()
        }

    /** Слово между числами: «Showed 10 from 55». */
    var countSeparator: CharSequence? = DEFAULT_COUNT_SEPARATOR
        set(value) {
            field = value.orDefault(DEFAULT_COUNT_SEPARATOR)
            render()
        }

    var loadMoreText: CharSequence? = DEFAULT_LOAD_MORE_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_LOAD_MORE_TEXT)
            loadMoreButton.text = field
        }

    /** Тост, когда следующая страница не загрузилась. */
    var loadMoreErrorText: CharSequence? = DEFAULT_LOAD_MORE_ERROR_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_LOAD_MORE_ERROR_TEXT)
        }

    /** Текст состояния «отзывов нет». */
    var emptyText: CharSequence? = DEFAULT_EMPTY_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_EMPTY_TEXT)
            render()
        }

    /** Кнопка состояния «отзывов нет»; видна только с [onStartShopping]. */
    var startShoppingText: CharSequence? = DEFAULT_START_SHOPPING_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_START_SHOPPING_TEXT)
            render()
        }

    var errorText: CharSequence? = DEFAULT_ERROR_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_ERROR_TEXT)
            errorState.text = field
        }

    var retryText: CharSequence? = DEFAULT_RETRY_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_RETRY_TEXT)
            retryButton.text = field
        }

    // --- Вид ---------------------------------------------------------------------------------------

    /** Загрузчик картинок товаров и фото; `null` — Glide из SDK. */
    var imageLoader: ((ImageView, String) -> Unit)? = null
        set(value) {
            field = value
            render()
        }

    // --- Обработчики ---------------------------------------------------------------------------------

    /** «Назад» заголовка; `null` — без кнопки. */
    var onBack: (() -> Unit)? = null
        set(value) {
            field = value
            title.showBack = value != null
        }

    /** Нажатие на «Waiting for your reviews»; `null` — без этой строки. */
    var onWaitingClick: (() -> Unit)? = null
        set(value) {
            field = value
            render()
        }

    /** Нажатие на товар отзыва; `null` — товары не нажимаются. */
    var onProductClick: ((PersonalizationReviewRecord) -> Unit)? = null
        set(value) {
            field = value
            render()
        }

    /** Кнопка состояния «отзывов нет» ([startShoppingText]); `null` — без кнопки. */
    var onStartShopping: (() -> Unit)? = null
        set(value) {
            field = value
            render()
        }

    /** Ошибка загрузки любой страницы: исключение [loader]. Показанный список при этом остаётся. */
    var onError: ((Throwable) -> Unit)? = null

    // --- Вид, внутри -----------------------------------------------------------------------------------

    private val scroll = ScrollView(context)
    private val content = LinearLayout(context)

    /** Рамка строки ждущих: нажимается целиком. */
    internal val waitingCard = FrameLayout(context)
    internal val waitingItem = PersonalizationMenuItem(context)
    internal val reviewsTitle = PersonalizationSectionTitle(context)

    /** Отзывы и линии между ними, по очереди. */
    internal val list = LinearLayout(context)
    internal val countView = PersonalizationCount(context)
    internal val loadMoreButton = PersonalizationButton(context)
    private val footer = LinearLayout(context)

    internal val status = FrameLayout(context)
    internal val loaderView = PersonalizationLoader(context)
    internal val errorView = LinearLayout(context)
    private val errorState = PersonalizationEmptyState(context)
    internal val retryButton = PersonalizationButton(context)
    internal val emptyState = PersonalizationState(context)

    /** Открытый просмотр фото. */
    internal var photoViewer: PersonalizationReviewPhotoViewer? = null
        private set

    // --- Состояние ----------------------------------------------------------------------------------

    /** Где продолжается загрузчик хоста; `null` — главный поток. Тесты подменяют. */
    internal var dispatcher: CoroutineDispatcher? = null
        set(value) {
            field = value
            scope = null
        }

    private var scope: CoroutineScope? = null

    // Страница 1: при показе, по Retry и reload.
    private var job: Job? = null
    private var loadSeq = 0
    internal var loading = false
        private set

    // Следующая страница: по «Load more».
    private var pageJob: Job? = null
    private var pageSeq = 0
    internal var loadingMore = false
        private set

    // Отзывы удачных загрузок; null — удачной ещё не было.
    private var loaded: List<PersonalizationReviewRecord>? = null

    // Сколько из них — со страницы 1: по ним видно, изменилась ли она.
    private var firstPageSize = 0
    private var nextPage = 2
    private var hasMore = false
    private var total: Int? = null
    private var waitingCount = 0

    // Последняя загрузка упала, а показать нечего: экран ошибки.
    private var failed = false

    // Что показано в [list] и с чем собрано: новая страница дописывается, а не пересобирает показанное.
    private var rendered: List<PersonalizationReviewRecord> = emptyList()
    private var renderedWith: Any? = null

    private var sdk: SDK? = null
    private var instanceHandle: Cancellable? = null

    // Виден ли экран сейчас: каждый переход в «виден» — один показ.
    private var shown = false
    private var reported = false

    init {
        setBackgroundColor(PersonalizationTheme.color(context, R.color.personalization_background_generic))
        val padding = kitDimen(R.dimen.personalization_spacing_xl)

        title.text = titleText
        title.showBack = false
        title.onBack = { onBack?.invoke() }
        title.setPadding(0, 0, 0, 0)

        content.orientation = LinearLayout.VERTICAL
        content.setPadding(padding, 0, padding, padding)
        content.addView(title, matchWrap())

        // Рамка в макете занимает место, поэтому поля отсчитаны от неё: 58 = 1 + 12 + 32 + 12 + 1.
        val border = kitDp(BORDER_DP)
        val side = padding + border
        val edge = kitDimen(R.dimen.personalization_spacing_lg) + border
        waitingCard.setPadding(side, edge, side, edge)
        waitingCard.kitClip(R.dimen.personalization_radius_card)
        waitingCard.foreground = GradientDrawable().apply {
            cornerRadius = PersonalizationTheme.radius(context, R.dimen.personalization_radius_card)
            setStroke(border, kitColor(R.color.personalization_line_generic))
        }
        waitingCard.kitRole(Button::class.java)
        waitingCard.setOnClickListener { onWaitingClick?.invoke() }
        waitingItem.text = waitingText
        waitingCard.addView(waitingItem, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        content.addView(waitingCard, matchWrap().apply { topMargin = padding })

        reviewsTitle.text = reviewsTitleText
        content.addView(reviewsTitle, matchWrap().apply { topMargin = padding })

        list.orientation = LinearLayout.VERTICAL
        content.addView(list, matchWrap().apply { topMargin = kitDimen(R.dimen.personalization_spacing_lg) })

        // До счётчика — 32, как в каталоге: поле списка 16 и поле нижнего блока 16.
        footer.orientation = LinearLayout.VERTICAL
        footer.addView(countView, matchWrap())
        loadMoreButton.size = PersonalizationButton.Size.MD
        loadMoreButton.buttonView = PersonalizationButton.ButtonView.SECONDARY
        loadMoreButton.iconStart = R.drawable.personalization_ic_arrow_rotate_cw
        loadMoreButton.text = loadMoreText
        loadMoreButton.setOnClickListener { loadMore() }
        footer.addView(loadMoreButton, matchWrap())
        content.addView(footer, matchWrap().apply { topMargin = padding * 2 })

        // Загрузчик, ошибка и «отзывов нет» — по центру места под заголовком (и строкой ждущих).
        status.addView(loaderView, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        errorView.orientation = LinearLayout.VERTICAL
        errorView.gravity = Gravity.CENTER_HORIZONTAL
        errorState.setPadding(errorState.paddingLeft, errorState.paddingTop, errorState.paddingRight, padding)
        errorView.addView(errorState, matchWrap())
        retryButton.size = PersonalizationButton.Size.MD
        retryButton.buttonView = PersonalizationButton.ButtonView.SECONDARY
        retryButton.iconStart = R.drawable.personalization_ic_arrow_rotate_cw
        retryButton.setOnClickListener { reload() }
        errorView.addView(retryButton, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        status.addView(errorView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        emptyState.icon = R.drawable.personalization_ic_star
        emptyState.tone = PersonalizationState.Tone.NEUTRAL
        emptyState.onAction = { onStartShopping?.invoke() }
        status.addView(emptyState, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        content.addView(status, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        scroll.isFillViewport = true
        scroll.clipToPadding = false
        scroll.addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        attrs?.let {
            val array = context.obtainStyledAttributes(it, R.styleable.PersonalizationReviewsScreen, defStyleAttr, 0)
            try {
                shopId = array.getString(R.styleable.PersonalizationReviewsScreen_shop_id)
            } finally {
                array.recycle()
            }
        }
        errorState.text = errorText
        retryButton.text = retryText
        render()
    }

    /** Явный инстанс вместо резолва по [shopId] — только для кода экрана. */
    fun attach(sdk: SDK) {
        instanceHandle?.cancel()
        instanceHandle = null
        if (this.sdk === sdk) return
        this.sdk = sdk
        reported = false
        report()
    }

    /**
     * Загрузить страницу 1 сейчас — то же, что [retryText] на ошибке и новый показ; хосту — например, когда отзыв
     * отправлен. Пока её загрузка в пути, новая не начинается.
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
        reported = false
        photoViewer?.dismiss()
        // Ушёл с окна — ответы в пути больше не нужны: следующий показ загрузит страницу 1 заново.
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
                "$LOG_NAME: cannot resolve an SDK for shopId=$shopId — " +
                    "set app:shop_id to pick a shop when several are registered; the screen reports no screen code.",
                throwable
            )
            null
        }
    }

    /**
     * Экран стал виден — показ: код экрана для попапов v3 и загрузка страницы 1, как [reload]: после ошибки первой
     * загрузки — снова загрузчик, а не ошибка. Скрылся — следующий показ новый.
     */
    private fun updateShown() {
        val visible = isAttachedToWindow && isShown
        if (visible == shown) return
        shown = visible
        if (!visible) {
            reported = false
            // Просмотр — своё окно: сам он остался бы поверх экрана, который закрыл этот.
            photoViewer?.dismiss()
            return
        }
        report()
        reload()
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

    /** Загрузка страницы 1: пока прежняя в пути, новая не начинается. */
    private fun load() {
        val loader = loader
        if (loader == null) {
            if (loaded == null) SDK.warn("$LOG_NAME: no loader — the screen has no reviews to show")
            render()
            return
        }
        if (loading) return
        loading = true
        val seq = ++loadSeq
        render()
        job = scope().launch {
            val result = ask(loader, page = 1)
            // Загрузку остановили: её ответ уже не нужен.
            if (seq != loadSeq) return@launch
            loading = false
            job = null
            result.fold(::onFirstPage) { error ->
                warn(page = 1, error)
                // Показанный список остаётся; экран ошибки — только когда показывать нечего.
                if (loaded == null) failed = true
                render()
                onError?.invoke(error)
            }
        }
    }

    /** «Load more»: один запрос за раз. */
    private fun loadMore() {
        val loader = loader ?: return
        if (loaded == null || !hasMore || loadingMore) return
        loadingMore = true
        val seq = ++pageSeq
        val page = nextPage
        render()
        pageJob = scope().launch {
            val result = ask(loader, page)
            // Страница 1 сменилась или экран ушёл: страницы начинаются заново.
            if (seq != pageSeq) return@launch
            loadingMore = false
            pageJob = null
            result.fold(::onNextPage) { error ->
                warn(page, error)
                render()
                if (isShown) {
                    PersonalizationToast.show(
                        this@PersonalizationReviewsScreen,
                        loadMoreErrorText.orDefault(DEFAULT_LOAD_MORE_ERROR_TEXT),
                        PersonalizationToast.Position.TOP
                    )
                }
                onError?.invoke(error)
            }
        }
    }

    private suspend fun ask(loader: suspend (Int) -> PersonalizationReviewsPage, page: Int): Result<PersonalizationReviewsPage> =
        try {
            Result.success(loader(page))
        } catch (error: Exception) {
            Result.failure(error)
        }

    private fun warn(page: Int, error: Throwable) =
        SDK.warn("$LOG_NAME: page $page of the reviews did not load: ${error.message}")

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
        loadingMore = false
    }

    /** Главный диспетчер ищется при первой загрузке, а не при создании экрана. */
    private fun scope(): CoroutineScope =
        scope ?: CoroutineScope(SupervisorJob() + (dispatcher ?: Dispatchers.Main.immediate)).also { scope = it }

    /**
     * Страница 1: отзывы те же, что в начале списка, — список и страницы за ней остаются, меняются только числа; другие —
     * список начинается с неё заново, страница в пути отбрасывается.
     */
    private fun onFirstPage(page: PersonalizationReviewsPage) {
        val fresh = page.reviews.distinctBy { it.id }
        val known = loaded
        failed = false
        waitingCount = page.waitingCount
        total = page.total
        // Короче прежней — тоже другая: из её конца что-то пропало.
        val same = known != null && fresh.size >= firstPageSize && known.take(fresh.size) == fresh &&
            (fresh.isNotEmpty() || known.isEmpty())
        if (!same) {
            stopPage()
            loaded = fresh
            firstPageSize = fresh.size
            nextPage = 2
            hasMore = page.hasMore && fresh.isNotEmpty()
        }
        render()
        // Страниц стало меньше: место прокрутки было на той, которой больше нет.
        if (!same && known != null && known.size > fresh.size) scroll.scrollTo(0, 0)
    }

    private fun onNextPage(page: PersonalizationReviewsPage) {
        val known = loaded.orEmpty()
        val ids = known.mapTo(HashSet()) { it.id }
        loaded = known + page.reviews.distinctBy { it.id }.filterNot { it.id in ids }
        page.total?.let { total = it }
        hasMore = page.hasMore && page.reviews.isNotEmpty()
        nextPage++
        render()
    }

    // --- Раскладка ------------------------------------------------------------------------------

    private fun render() {
        val reviews = loaded
        val hasReviews = !reviews.isNullOrEmpty()
        val waiting = waitingCount > 0 && onWaitingClick != null && reviews != null
        waitingItem.badge = if (waitingCount > 0) waitingCount.toString() else null
        waitingCard.isVisible = waiting

        reviewsTitle.isVisible = hasReviews
        list.isVisible = hasReviews
        renderReviews(reviews.orEmpty())

        val count = total
        countView.isVisible = count != null
        if (count != null) {
            countView.set(
                countPrefix.orDefault(DEFAULT_COUNT_PREFIX),
                reviews.orEmpty().size,
                countSeparator.orDefault(DEFAULT_COUNT_SEPARATOR),
                count
            )
        }
        loadMoreButton.isVisible = hasMore
        loadMoreButton.isEnabled = !loadingMore
        footer.isVisible = hasReviews && (countView.isVisible || loadMoreButton.isVisible)
        footer.kitGaps(kitDimen(R.dimen.personalization_spacing_xl))

        // Ничего не загружено (и без загрузчика тоже) — загрузчик: «отзывов нет» говорит только ответ загрузчика.
        loaderView.isVisible = reviews == null && !failed
        errorView.isVisible = reviews == null && failed
        retryButton.isEnabled = !loading
        emptyState.isVisible = reviews != null && reviews.isEmpty()
        emptyState.message = emptyText
        emptyState.actionText = if (onStartShopping != null && !waiting) startShoppingText else null
        status.isVisible = !hasReviews
    }

    /** Показанное начало списка остаётся как есть: его картинки не перезапрашиваются. */
    private fun renderReviews(reviews: List<PersonalizationReviewRecord>) {
        val with = listOf(onProductClick != null, imageLoader)
        val grown = with == renderedWith && rendered.size <= reviews.size && reviews.subList(0, rendered.size) == rendered
        if (!grown) {
            list.removeAllViews()
            rendered = emptyList()
        }
        reviews.drop(rendered.size).forEach { review ->
            val gap = kitDimen(R.dimen.personalization_spacing_lg)
            if (list.childCount > 0) {
                list.addView(divider(), LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, kitDp(BORDER_DP)).apply { topMargin = gap })
            }
            list.addView(card(review), matchWrap().apply { topMargin = if (list.childCount > 0) gap else 0 })
        }
        rendered = reviews
        renderedWith = with
    }

    private fun divider() = View(context).apply {
        setBackgroundColor(kitColor(R.color.personalization_line_generic))
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private fun card(review: PersonalizationReviewRecord) = PersonalizationUserReview(context).apply {
        val loader = this@PersonalizationReviewsScreen.imageLoader
        productName = review.name
        productBrand = review.brand
        productImage.imageView.kitLoad(review.imageUrl, loader)
        rating = review.rating
        date = review.date
        time = review.time
        statusText = review.statusText
        status = review.status
        recommendation = review.recommendation
        sections = review.sections
        imageLoader = loader
        photos = review.photos
        onPhotoClick = { index -> showPhotos(review, index) }
        onProductClick = if (this@PersonalizationReviewsScreen.onProductClick != null) {
            { this@PersonalizationReviewsScreen.onProductClick?.invoke(review) }
        } else {
            null
        }
    }

    /** Просмотр фото отзыва: только смотреть, один за раз. */
    private fun showPhotos(review: PersonalizationReviewRecord, index: Int) {
        if (photoViewer != null) return
        photoViewer = PersonalizationReviewPhotoViewer(context).apply {
            imageLoader = this@PersonalizationReviewsScreen.imageLoader
            photos = review.photos
            selectedIndex = index
            onClose = { photoViewer = null }
            show()
        }
    }

    private fun matchWrap() = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)

    companion object {
        private const val LOG_NAME = "PersonalizationReviewsScreen"
        private const val BORDER_DP = 1

        /** Код экрана для попапов v3 по умолчанию. */
        const val DEFAULT_SCREEN_NAME = "reviews"

        const val DEFAULT_TITLE_TEXT = "Reviews"
        const val DEFAULT_WAITING_TEXT = "Waiting for your reviews"
        const val DEFAULT_REVIEWS_TITLE_TEXT = "Your reviews"
        const val DEFAULT_COUNT_PREFIX = "Showed"
        const val DEFAULT_COUNT_SEPARATOR = "from"
        const val DEFAULT_LOAD_MORE_TEXT = "Load more"
        const val DEFAULT_LOAD_MORE_ERROR_TEXT = "Could not load more reviews. Try again."
        const val DEFAULT_EMPTY_TEXT = "You have not left any reviews yet."
        const val DEFAULT_START_SHOPPING_TEXT = "Start shopping"
        const val DEFAULT_ERROR_TEXT = "Could not load the reviews."
        const val DEFAULT_RETRY_TEXT = "Retry"
    }
}
