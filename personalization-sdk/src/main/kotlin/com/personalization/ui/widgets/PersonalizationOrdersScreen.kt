package com.personalization.ui.widgets

import android.content.Context
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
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
import com.personalization.ui.components.PersonalizationButtonGroup
import com.personalization.ui.components.PersonalizationEmptyState
import com.personalization.ui.components.PersonalizationLoader
import com.personalization.ui.components.PersonalizationOrderCard
import com.personalization.ui.components.PersonalizationOrderTotals
import com.personalization.ui.components.PersonalizationPageTitle
import com.personalization.ui.components.PersonalizationState
import com.personalization.ui.components.kitDimen
import com.personalization.ui.components.kitGaps
import com.personalization.ui.components.kitTextColor
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Товар заказа: [price] — готовая строка хоста («1 000 ₽»), [quantity] — число, его подпись («2 pcs») делает экран
 * по своему формату. [id] — для колбэков, [name] — для чтеца экрана.
 */
data class PersonalizationOrderItem @JvmOverloads constructor(
    val id: String,
    val price: CharSequence,
    val name: CharSequence? = null,
    val imageUrl: String? = null,
    val quantity: Int = 1
)

/**
 * Заказ покупателя для экранов заказов кита ([PersonalizationOrdersScreen], [PersonalizationOrderScreen]). Все тексты —
 * готовые строки хоста: даты, статусы словами («Received on September 30»), доставку («Courier») кит не форматирует
 * и не локализует, статусы API не разбирает.
 *
 * - [id] — для колбэков; [number] — номер в заголовке деталей («Order #345»), без него — [id].
 * - [statusText] — статус словами, [delivery] — способ получения; [status] — цвет полосы у статуса.
 * - [finished] — заказ на вкладке «Finished», иначе «Current».
 * - [items] — товары; [totals] — блок итогов на экране деталей, `null` — без него.
 * - [actionText] — кнопка на карточке списка («Rate products»); она есть, только когда задан и
 *   [PersonalizationOrdersScreen.onOrderAction].
 */
data class PersonalizationOrder @JvmOverloads constructor(
    val id: String,
    val statusText: CharSequence,
    val number: String? = null,
    val delivery: CharSequence? = null,
    val status: PersonalizationOrderCard.Status = PersonalizationOrderCard.Status.NEUTRAL,
    val finished: Boolean = false,
    val items: List<PersonalizationOrderItem> = emptyList(),
    val totals: PersonalizationOrderTotals? = null,
    val actionText: CharSequence? = null
)

/**
 * Список заказов покупателя: вкладки «Current» и «Finished» и карточки заказов.
 *
 * Источник: Figma, страница PersonalAccount — «Orders / Current» (672:20183), «Orders / Finished» (667:16275) и
 * «Orders / No orders» (651:8254). Собран из готовых компонентов кита: заголовок страницы
 * [PersonalizationPageTitle], вкладки — группа кнопок [PersonalizationButtonGroup] (Secondary MD, текстовые
 * сегменты, на всю ширину), карточки [PersonalizationOrderCard], состояние [PersonalizationState], загрузчик
 * [PersonalizationLoader]. Поля 16, между вкладками и карточками 16. Заголовок прокручивается вместе с экраном.
 * Низ от нижней системной панели отодвигает хост, как у других экранов кабинета.
 *
 * Данные — только от хоста: история заказов (`orders/by_user`) требует секрет магазина, а кит его не хранит и не
 * шлёт. [loader] — загрузчик хоста; экран зовёт его при **каждом** показе (статусы меняются). Пока идёт первая
 * загрузка — загрузчик по центру; её ошибка — текст [errorText] с кнопкой [retryText] и [onError]; показ после
 * такой ошибки, как и [retryText], — снова загрузчик, пока идёт загрузка. Повторная загрузка списка не прячет:
 * показанный список остаётся, пока идёт обновление, а сбой обновления только зовёт [onError]; обновление бывает
 * только после ответа [loader]. Без [loader] загружать нечего: пока ничего не загружено, на экране загрузчик, а не
 * «заказов нет». Пока загрузка в пути, новая не начинается. Новый [loader] на показанном экране грузит сразу,
 * только если ничего не загружено и загрузка не идёт; иначе его зовёт следующий показ.
 *
 * Порядок карточек — как отдал хост. [PersonalizationOrder.finished] раскладывает их по вкладкам. Вкладка по
 * умолчанию — «Current»; если текущих нет, а завершённые есть — «Finished»; выбранную покупателем вкладку новый
 * список не меняет. Пустая вкладка — короткий текст 18/28 Text/Hint по центру места под вкладками, без иконки и
 * кнопки ([noCurrentText], [noFinishedText]). Заказов нет
 * вообще — без вкладок, состояние кита: иконка, [emptyText] и кнопка [startShoppingText] (только с
 * [onStartShopping]).
 *
 * Нажатие на карточку — [onOrderClick] (например, открыть [PersonalizationOrderScreen]), на товар —
 * [onProductClick], кнопка карточки ([PersonalizationOrder.actionText]) — [onOrderAction], без обработчика
 * кнопки нет. Подпись количества на товаре — [quantityText].
 *
 * [screenName] — код экрана для попапов v3: при каждом показе экрана (прикреплён к окну и виден — пришёл из-под
 * другого экрана, вкладка снова выбрана) — `sdk.popups.screenOpened(screenName)`. `null` — экран о себе не
 * сообщает. Инстанс SDK экрану нужен только для этого: [shopId] (атрибут `app:shop_id`) или единственный
 * зарегистрированный, через [Rees46.awaitInstance] при показе и только при непустом [screenName]; явный — через
 * [attach]. Без инстанса экран работает и ничего не сообщает.
 */
class PersonalizationOrdersScreen @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    /** Вкладка списка. */
    enum class Tab { CURRENT, FINISHED }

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
     * Загрузчик заказов хоста — например, его бэкенд или `profile.getOrders` с секретом на доверенной стороне.
     * Зовётся при каждом показе экрана и по [retryText]; исключение — ошибка загрузки. Начинается на главном
     * потоке: сеть и разбор хост уводит в свой диспетчер. Экран, снятый с окна, загрузку отменяет.
     *
     * Заданный на показанном экране, где ничего не загружено и загрузка не идёт, загружает сразу (хост часто
     * задаёт его, когда экран уже в окне). Иначе новый загрузчик зовёт следующий показ (или [reload]): загрузка
     * в пути доходит до конца, показанный список остаётся до ответа нового. Поэтому хост может задавать его
     * заново при каждой привязке (новая лямбда на каждой рекомпозиции) — петли запросов нет. `null` — загружать
     * нечего: экран ничего не грузит, загруженный список остаётся, а пока ничего не загружено — загрузчик кита.
     */
    var loader: (suspend () -> List<PersonalizationOrder>)? = null
        set(value) {
            if (field === value) return
            field = value
            if (shown && loaded == null && !loading) reload() else render()
        }

    /** Заказы последней удачной загрузки, по порядку хоста; до неё — пусто. */
    val orders: List<PersonalizationOrder>
        get() = loaded.orEmpty()

    /** Выбранная вкладка. Выбор хостом или покупателем не меняется с новым списком. */
    var tab: Tab = Tab.CURRENT
        set(value) {
            tabChosen = true
            field = value
            render()
        }

    // --- Тексты; локализация за хостом. null и пустая строка — текст по умолчанию -----------------

    var titleText: CharSequence? = DEFAULT_TITLE_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_TITLE_TEXT)
            title.text = field
        }

    var currentTabText: CharSequence? = DEFAULT_CURRENT_TAB_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_CURRENT_TAB_TEXT)
            applyTabs()
        }

    var finishedTabText: CharSequence? = DEFAULT_FINISHED_TAB_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_FINISHED_TAB_TEXT)
            applyTabs()
        }

    /** Пустая вкладка «Current», когда в «Finished» заказы есть. */
    var noCurrentText: CharSequence? = DEFAULT_NO_CURRENT_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_NO_CURRENT_TEXT)
            render()
        }

    /** Пустая вкладка «Finished», когда в «Current» заказы есть. */
    var noFinishedText: CharSequence? = DEFAULT_NO_FINISHED_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_NO_FINISHED_TEXT)
            render()
        }

    /** Текст состояния «заказов нет». */
    var emptyText: CharSequence? = DEFAULT_EMPTY_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_EMPTY_TEXT)
            applyEmptyState()
        }

    /** Кнопка состояния «заказов нет»; видна только с [onStartShopping]. */
    var startShoppingText: CharSequence? = DEFAULT_START_SHOPPING_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_START_SHOPPING_TEXT)
            applyEmptyState()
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

    /** Подпись количества на товаре по числу (больше 0): по умолчанию «1 pc», «2 pcs». 0 и меньше — без подписи. */
    var quantityText: (Int) -> CharSequence = DEFAULT_QUANTITY_TEXT
        set(value) {
            field = value
            rebuildCards()
        }

    // --- Вид ---------------------------------------------------------------------------------------

    /** Загрузчик картинок товаров; `null` — Glide из SDK. */
    var imageLoader: ((ImageView, String) -> Unit)? = null
        set(value) {
            field = value
            rebuildCards()
        }

    // --- Обработчики ---------------------------------------------------------------------------------

    /** «Назад» заголовка; `null` — без кнопки. */
    var onBack: (() -> Unit)? = null
        set(value) {
            field = value
            title.showBack = value != null
        }

    /** Нажатие на карточку заказа; `null` — карточки не нажимаются. */
    var onOrderClick: ((PersonalizationOrder) -> Unit)? = null
        set(value) {
            field = value
            rebuildCards()
        }

    /** Нажатие на товар в карточке; `null` — товары не нажимаются. */
    var onProductClick: ((PersonalizationOrder, PersonalizationOrderItem) -> Unit)? = null
        set(value) {
            field = value
            rebuildCards()
        }

    /** Кнопка карточки ([PersonalizationOrder.actionText]); `null` — карточки без кнопки. */
    var onOrderAction: ((PersonalizationOrder) -> Unit)? = null
        set(value) {
            field = value
            rebuildCards()
        }

    /** Кнопка состояния «заказов нет» ([startShoppingText]); `null` — без кнопки. */
    var onStartShopping: (() -> Unit)? = null
        set(value) {
            field = value
            applyEmptyState()
        }

    /** Ошибка загрузки: исключение [loader]. Показанный список при этом остаётся. */
    var onError: ((Throwable) -> Unit)? = null

    // --- Вид, внутри -----------------------------------------------------------------------------------

    private val scroll = ScrollView(context)
    private val content = LinearLayout(context)

    internal val tabs = PersonalizationButtonGroup(context)
    internal val cards = LinearLayout(context)
    internal val status = FrameLayout(context)
    internal val loaderView = PersonalizationLoader(context)
    internal val errorView = LinearLayout(context)
    private val errorState = PersonalizationEmptyState(context)
    internal val retryButton = PersonalizationButton(context)

    /** Заказов нет вообще: иконка, текст и кнопка. */
    internal val emptyState = PersonalizationState(context)

    /** Пустая вкладка, когда в другой заказы есть. */
    internal val tabEmpty = PersonalizationEmptyState(context)

    // --- Состояние ----------------------------------------------------------------------------------

    /** Где продолжается загрузчик хоста; `null` — главный поток. Тесты подменяют. */
    internal var dispatcher: CoroutineDispatcher? = null
        set(value) {
            field = value
            scope = null
        }

    private var scope: CoroutineScope? = null
    private var job: Job? = null
    private var loadSeq = 0

    // Заказы последней удачной загрузки; null — удачной ещё не было.
    private var loaded: List<PersonalizationOrder>? = null
    internal var loading = false
        private set

    // Последняя загрузка упала, а показать нечего: экран ошибки.
    private var failed = false
    private var tabChosen = false

    // Ключ собранных карточек: тот же — карточки не пересобираются и не перезапрашивают картинки.
    private var cardsKey: Any? = null

    private var sdk: SDK? = null
    private var instanceHandle: Cancellable? = null

    // Виден ли экран сейчас: каждый переход в «виден» — один показ.
    private var shown = false
    private var reported = false

    init {
        val background = PersonalizationTheme.color(context, R.color.personalization_background_generic)
        setBackgroundColor(background)
        val padding = kitDimen(R.dimen.personalization_spacing_xl)

        title.text = titleText
        title.showBack = false
        title.onBack = { onBack?.invoke() }
        title.setPadding(0, 0, 0, 0)

        content.orientation = LinearLayout.VERTICAL
        content.setPadding(padding, 0, padding, padding)
        content.addView(title, matchWrap())

        tabs.size = PersonalizationButtonGroup.Size.MD
        tabs.groupView = PersonalizationButtonGroup.GroupView.SECONDARY
        tabs.onSelected = { index -> tab = Tab.values()[index] }
        content.addView(tabs, matchWrap().apply { topMargin = padding })

        cards.orientation = LinearLayout.VERTICAL
        content.addView(cards, matchWrap().apply { topMargin = padding })

        // Загрузчик, ошибка, «заказов нет» и пустая вкладка — по центру места под заголовком или вкладками.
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
        emptyState.icon = R.drawable.personalization_ic_bags
        emptyState.tone = PersonalizationState.Tone.NEUTRAL
        emptyState.onAction = { onStartShopping?.invoke() }
        status.addView(emptyState, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        tabEmpty.kitTextColor(R.color.personalization_text_hint)
        status.addView(tabEmpty, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        content.addView(status, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        scroll.isFillViewport = true
        scroll.clipToPadding = false
        scroll.addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        attrs?.let {
            val array = context.obtainStyledAttributes(it, R.styleable.PersonalizationOrdersScreen, defStyleAttr, 0)
            try {
                shopId = array.getString(R.styleable.PersonalizationOrdersScreen_shop_id)
            } finally {
                array.recycle()
            }
        }
        errorState.text = errorText
        retryButton.text = retryText
        applyTabs()
        applyEmptyState()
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
     * Загрузить заказы сейчас — то же, что [retryText] на ошибке; хосту — например, после нового заказа. Пока
     * загрузка в пути, новая не начинается.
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
        // Ушёл с окна — ответ в пути больше не нужен: следующий показ загрузит заново.
        stopLoading()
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
                "PersonalizationOrdersScreen: cannot resolve an SDK for shopId=$shopId — " +
                    "set app:shop_id to pick a shop when several are registered; the screen reports no screen code.",
                throwable
            )
            null
        }
    }

    /**
     * Экран стал виден — показ: код экрана для попапов v3 и загрузка, как [reload]: после ошибки первой загрузки —
     * снова загрузчик, а не ошибка. Скрылся — следующий показ новый.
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

    /** Одна загрузка: пока прежняя в пути, новая не начинается. */
    private fun load() {
        val loader = loader
        if (loader == null) {
            if (loaded == null) SDK.warn("PersonalizationOrdersScreen: no loader — the screen has no orders to show")
            render()
            return
        }
        if (loading) return
        loading = true
        val seq = ++loadSeq
        render()
        // Главный диспетчер ищется при первой загрузке, а не при создании экрана.
        val scope = scope ?: CoroutineScope(SupervisorJob() + (dispatcher ?: Dispatchers.Main.immediate)).also { scope = it }
        job = scope.launch {
            val result = try {
                Result.success(loader())
            } catch (error: Exception) {
                Result.failure(error)
            }
            // Загрузку сменили или остановили: её ответ уже не нужен.
            if (seq != loadSeq) return@launch
            loading = false
            job = null
            result.fold(::onLoaded, ::onFailed)
        }
    }

    private fun stopLoading() {
        loadSeq++
        job?.cancel()
        job = null
        loading = false
    }

    private fun onLoaded(orders: List<PersonalizationOrder>) {
        loaded = orders.toList()
        failed = false
        if (!tabChosen) {
            // Вкладка по умолчанию — «Current»; нет текущих, а завершённые есть — «Finished».
            val current = orders.any { !it.finished }
            val finished = orders.any { it.finished }
            selectByDefault(if (!current && finished) Tab.FINISHED else Tab.CURRENT)
        }
        render()
    }

    private fun onFailed(error: Throwable) {
        SDK.warn("PersonalizationOrdersScreen: the orders did not load: ${error.message}")
        // Показанный список остаётся; экран ошибки — только когда показывать нечего.
        if (loaded == null) failed = true
        render()
        onError?.invoke(error)
    }

    /** Вкладка по правилу по умолчанию: не выбор покупателя. */
    private fun selectByDefault(value: Tab) {
        val chosen = tabChosen
        tab = value
        tabChosen = chosen
    }

    // --- Раскладка ------------------------------------------------------------------------------

    private fun render() {
        val orders = loaded
        val hasOrders = !orders.isNullOrEmpty()
        tabs.isVisible = hasOrders
        if (tabs.selectedIndex != tab.ordinal) tabs.selectedIndex = tab.ordinal
        val visible = orders.orEmpty().filter { it.finished == (tab == Tab.FINISHED) }
        cards.isVisible = visible.isNotEmpty()
        renderCards(visible)

        // Ничего не загружено (и без загрузчика тоже) — загрузчик: «заказов нет» говорит только ответ загрузчика.
        loaderView.isVisible = orders == null && !failed
        errorView.isVisible = orders == null && failed
        retryButton.isEnabled = !loading
        emptyState.isVisible = orders != null && orders.isEmpty()
        tabEmpty.isVisible = hasOrders && visible.isEmpty()
        tabEmpty.text = if (tab == Tab.FINISHED) noFinishedText else noCurrentText
        status.isVisible = !cards.isVisible
    }

    private fun renderCards(visible: List<PersonalizationOrder>) {
        val key = listOf(visible, onOrderClick != null, onProductClick != null, onOrderAction != null, quantityText, imageLoader)
        if (key == cardsKey) return
        cardsKey = key
        cards.removeAllViews()
        visible.forEach { order -> cards.addView(card(order), matchWrap()) }
        cards.kitGaps(kitDimen(R.dimen.personalization_spacing_xl))
    }

    private fun rebuildCards() {
        cardsKey = null
        render()
    }

    private fun card(order: PersonalizationOrder) = PersonalizationOrderCard(context).apply {
        title = order.statusText
        delivery = order.delivery
        status = order.status
        imageLoader = this@PersonalizationOrdersScreen.imageLoader
        val quantity = quantityText
        products = order.items.map { item ->
            PersonalizationOrderCard.Product(item.price, item.imageUrl, orderQuantityText(quantity, item.quantity))
        }
        actionText = order.actionText
        onAction = if (onOrderAction != null && !order.actionText.isNullOrEmpty()) {
            { onOrderAction?.invoke(order) }
        } else {
            null
        }
        onClick = if (onOrderClick != null) { { onOrderClick?.invoke(order) } } else null
        onProductClick = if (this@PersonalizationOrdersScreen.onProductClick != null) {
            { index -> order.items.getOrNull(index)?.let { item -> this@PersonalizationOrdersScreen.onProductClick?.invoke(order, item) } }
        } else {
            null
        }
    }

    private fun applyTabs() {
        tabs.texts = listOf(currentTabText.orDefault(DEFAULT_CURRENT_TAB_TEXT), finishedTabText.orDefault(DEFAULT_FINISHED_TAB_TEXT))
        tabs.selectedIndex = tab.ordinal
    }

    private fun applyEmptyState() {
        emptyState.message = emptyText
        emptyState.actionText = if (onStartShopping != null) startShoppingText else null
    }

    private fun matchWrap() = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)

    companion object {
        /** Код экрана для попапов v3 по умолчанию. */
        const val DEFAULT_SCREEN_NAME = "orders"

        const val DEFAULT_TITLE_TEXT = "Orders"
        const val DEFAULT_CURRENT_TAB_TEXT = "Current"
        const val DEFAULT_FINISHED_TAB_TEXT = "Finished"
        const val DEFAULT_NO_CURRENT_TEXT = "No current orders"
        const val DEFAULT_NO_FINISHED_TEXT = "No finished orders"
        const val DEFAULT_EMPTY_TEXT = "You haven't ordered anything yet."
        const val DEFAULT_START_SHOPPING_TEXT = "Place an order"
        const val DEFAULT_ERROR_TEXT = "Could not load the orders."
        const val DEFAULT_RETRY_TEXT = "Retry"

        /** Подпись количества по умолчанию: «1 pc», «2 pcs». */
        @JvmField
        val DEFAULT_QUANTITY_TEXT: (Int) -> CharSequence = { quantity -> defaultOrderQuantityText(quantity) }
    }
}
