package com.personalization.ui.widgets

import android.content.Context
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.core.view.isVisible
import com.personalization.Cancellable
import com.personalization.Params
import com.personalization.R
import com.personalization.Rees46
import com.personalization.SDK
import com.personalization.ui.PersonalizationTheme
import com.personalization.ui.components.PersonalizationCatalog
import com.personalization.ui.components.PersonalizationLoader
import com.personalization.ui.components.PersonalizationPageTitle
import com.personalization.ui.components.PersonalizationProduct
import com.personalization.ui.components.PersonalizationProductImage
import com.personalization.ui.components.PersonalizationState

/**
 * Экран избранного: товары [PersonalizationFavorites] магазина плиткой в две колонки.
 *
 * Источник: Figma, страница PersonalAccount — «PersonalAccount / Favorites» (651:8256) и
 * «PersonalAccount / Favorites / No favorites» (730:12669). Собран из готовых компонентов кита:
 * заголовок страницы [PersonalizationPageTitle], лента [PersonalizationCatalog] с плиткой и сердцами,
 * состояние [PersonalizationState] с кнопкой «к покупкам» и [PersonalizationLoader]. Заголовок —
 * первая строка ленты и уходит вверх вместе с плиткой, как у экранов выдачи
 * ([PersonalizationCategoryScreen], [PersonalizationSearchResultsScreen]).
 *
 * Источник правды — хранилище на устройстве: при показе экран сразу рисует его товары и подписан
 * на него, так что сердце, нажатое в другом месте (корзина, каталог), видно сразу. Сердце на этом
 * экране всегда залито; нажатие убирает товар ([PersonalizationFavorites.remove]), карточка уходит.
 *
 * [blockCode] — необязательный код блока рекомендаций с алгоритмом «Избранное»: он отдаёт товары
 * из избранного посетителя по did. Тогда на каждый показ экрана — один запрос
 * `getExtendedRecommendation` (тем же методом, что [PersonalizationRecommenderBlock]), и ответ
 * сливается с хранилищем ([PersonalizationFavorites.merge]): дополняет его, но никогда не урезает
 * (блок отдаёт только товары в наличии, без корзины и купленных, не больше 100). Ответ на запрос, ушедший
 * до `deleteUserCredentials()`, не сливается: это избранное забытого покупателя. Ошибка запроса
 * уходит хосту в [onError]; ошибка или пустой ответ — список как был, строка в лог, без экрана
 * ошибки. Без [blockCode] сервер не трогается. Пока идёт первый запрос, а на устройстве пусто, —
 * загрузчик, а не пустое состояние.
 *
 * [screenName] — код экрана для попапов v3: при каждом показе экрана (прикреплён к окну и виден —
 * пришёл из-под другого экрана, вкладка снова выбрана) — `sdk.popups.screenOpened(screenName)`.
 * `null` — экран о себе не сообщает, это делает хост.
 *
 * Нажатие на товар отдаёт его снимок хосту ([onProductClick]); источник перехода не ставится.
 * Кнопка карточки ([productActionText], «Add to cart») — [onProductAction], «в корзину»; без
 * обработчика кнопки нет.
 *
 * Инстанс SDK: [shopId] (атрибут `app:shop_id`) или единственный зарегистрированный;
 * резолвится при показе через [Rees46.awaitInstance], явный — через [attach].
 */
class PersonalizationFavoritesScreen @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    /** Заголовок страницы: «назад» (только с [onBack]) и [titleText]; прокручивается с плиткой. */
    val title = PersonalizationPageTitle(context)

    /** Лента: заголовок и плитка товаров. */
    val catalog = PersonalizationCatalog(context)

    /** Пустое избранное: иконка, [emptyText] и кнопка [continueShoppingText]. */
    val emptyState = PersonalizationState(context)

    private val loader = PersonalizationLoader(context)

    // Пустое состояние и загрузчик — под заголовком ленты, поверх неё.
    private val overlay = FrameLayout(context)

    /** Магазин; `null` — единственный зарегистрированный. Менять до показа. */
    var shopId: String? = null

    /**
     * Код блока рекомендаций с алгоритмом «Избранное»; `null` — только хранилище на устройстве.
     * Смена на показанном экране сразу запрашивает новый блок.
     */
    var blockCode: String? = null
        set(value) {
            if (field == value) return
            field = value
            requestSeq++
            requesting = false
            answered = false
            if (shown) request()
            render()
        }

    /** Код экрана для попапов v3 (`sdk.popups.screenOpened`) при каждом показе; `null` — не сообщать. */
    var screenName: String? = DEFAULT_SCREEN_NAME

    // --- Тексты; локализация за хостом ------------------------------------------------------------

    var titleText: CharSequence? = "Favorites"
        set(value) {
            field = value
            title.text = value
        }

    var emptyText: CharSequence? = "You have not added any products to favorites yet."
        set(value) {
            field = value
            applyEmptyState()
        }

    /** Подпись кнопки пустого избранного; кнопка есть, только когда задан и [onContinueShopping]. */
    var continueShoppingText: CharSequence? = "Continue shopping"
        set(value) {
            field = value
            applyEmptyState()
        }

    /** Подпись кнопки на карточке («в корзину»); кнопка есть, только когда задан и [onProductAction]. */
    var productActionText: CharSequence? = "Add to cart"
        set(value) {
            field = value
            render()
        }

    // --- Вид ---------------------------------------------------------------------------------------

    /** Рейтинг на карточках, когда он есть в снимке товара. */
    var showRating: Boolean
        get() = catalog.showRating
        set(value) {
            catalog.showRating = value
        }

    var imageAspect: PersonalizationProductImage.Aspect
        get() = catalog.imageAspect
        set(value) {
            catalog.imageAspect = value
        }

    /** Загрузчик картинок; `null` — Glide из SDK. */
    var imageLoader: ((ImageView, String) -> Unit)? = null

    // --- Обработчики ---------------------------------------------------------------------------------

    /** «Назад» заголовка; `null` — без кнопки. */
    var onBack: (() -> Unit)? = null
        set(value) {
            field = value
            title.showBack = value != null
        }

    /** Нажатие на карточку: снимок товара из хранилища. */
    var onProductClick: ((PersonalizationProduct) -> Unit)? = null

    /** Кнопка карточки ([productActionText]); `null` — карточки без кнопки. */
    var onProductAction: ((PersonalizationProduct) -> Unit)? = null
        set(value) {
            field = value
            render()
        }

    /** «К покупкам» пустого избранного; `null` — без кнопки. */
    var onContinueShopping: (() -> Unit)? = null
        set(value) {
            field = value
            applyEmptyState()
        }

    /**
     * Ошибка запроса блока «Избранное» ([blockCode]): код и сообщение, как у экранов выдачи. Список
     * при этом не трогается, экрана ошибки нет.
     */
    var onError: ((code: Int, message: String?) -> Unit)? = null

    /** Хранилище магазина, когда инстанс SDK известен. */
    var favorites: PersonalizationFavorites? = null
        private set

    /** Показанные товары, по порядку хранилища. */
    val products: List<PersonalizationProduct>
        get() = favorites?.items.orEmpty().map { it.product }

    /** Хранилище инстанса; тесты подменяют. */
    internal var favoritesOf: (SDK) -> PersonalizationFavorites = PersonalizationFavorites::of

    private var sdk: SDK? = null
    private var instanceHandle: Cancellable? = null
    private var subscription: Cancellable? = null
    private val listener = PersonalizationFavorites.Listener { render() }

    // Виден ли экран сейчас: каждый переход в «виден» — один показ.
    private var shown = false

    // Инстанс не нашёлся: ждать нечего, вместо загрузчика — пустое состояние.
    private var unresolved = false

    // Первый ответ блока (или его ошибка) уже пришёл: дальше пустое — это пустое состояние.
    private var answered = false
    private var requesting = false
    private var requestSeq = 0

    init {
        val background = PersonalizationTheme.color(context, R.color.personalization_background_generic)
        setBackgroundColor(background)
        val padding = resources.getDimensionPixelSize(R.dimen.personalization_spacing_xl)

        title.text = titleText
        title.showBack = false
        title.onBack = { onBack?.invoke() }
        // Поля по бокам — поля ленты; сверху без поля: заголовок стоит вплотную под шапкой хоста.
        title.setPadding(0, 0, 0, 0)

        // Лента прокручивается сама, вместе с заголовком, как у экранов выдачи: карточки создаются
        // только под видимую часть. Поля — поля ленты, карточки уходят под них.
        catalog.setHeader(title)
        catalog.setPadding(padding, 0, padding, padding)
        catalog.setBackgroundColor(background)
        catalog.imageLoader = { imageView, product -> loadImage(imageView, product.imageUrl) }
        catalog.onProductClick = { card -> stored(card.id)?.let { onProductClick?.invoke(it) } }
        catalog.onProductAction = { card -> stored(card.id)?.let { onProductAction?.invoke(it) } }
        // Сердце здесь всегда залито: нажатие убирает товар, карточка уходит с изменением хранилища.
        catalog.onFavoriteChange = { card, favorite -> favorites?.set(stored(card.id) ?: card, favorite) }
        addView(catalog, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        emptyState.icon = R.drawable.personalization_ic_heart
        emptyState.tone = PersonalizationState.Tone.NEUTRAL
        emptyState.onAction = { onContinueShopping?.invoke() }
        overlay.addView(emptyState, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        overlay.addView(loader, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        // Без товаров лента — один заголовок: пустое состояние и загрузчик — по центру места под ним.
        // Касания вне них слой не берёт, «назад» заголовка нажимается.
        addView(overlay, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        title.addOnLayoutChangeListener { _, _, top, _, bottom, _, _, _, _ ->
            val height = bottom - top
            if (overlay.paddingTop != height) overlay.post { overlay.setPadding(0, height, 0, 0) }
        }

        attrs?.let {
            val array = context.obtainStyledAttributes(it, R.styleable.PersonalizationFavoritesScreen, defStyleAttr, 0)
            try {
                shopId = array.getString(R.styleable.PersonalizationFavoritesScreen_shop_id)
                blockCode = array.getString(R.styleable.PersonalizationFavoritesScreen_code)
            } finally {
                array.recycle()
            }
        }
        applyEmptyState()
        render()
    }

    /** Явный инстанс вместо резолва по [shopId]. */
    fun attach(sdk: SDK) {
        instanceHandle?.cancel()
        instanceHandle = null
        if (this.sdk === sdk) return
        this.sdk = sdk
        unresolved = false
        useStore(sdk)
        render()
        updateShown()
    }

    /** Хранилище инстанса; у неинициализированного оно пустое и меняется на настоящее при показе. */
    private fun useStore(sdk: SDK) {
        val store = favoritesOf(sdk)
        if (store === favorites) return
        subscription?.cancel()
        subscription = null
        favorites = store
        if (isAttachedToWindow) subscribe()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (sdk == null) {
            instanceHandle = try {
                Rees46.awaitInstance(shopId) { resolved -> MainThread.run { attach(resolved) } }
            } catch (throwable: Throwable) {
                SDK.error(
                    "PersonalizationFavoritesScreen: cannot resolve an SDK for shopId=$shopId — " +
                        "set app:shop_id to pick a shop when several are registered.",
                    throwable
                )
                unresolved = true
                render()
                null
            }
        } else {
            subscribe()
            // Пока экран был снят, хранилище могло измениться.
            render()
        }
        updateShown()
    }

    override fun onDetachedFromWindow() {
        instanceHandle?.cancel()
        instanceHandle = null
        subscription?.cancel()
        subscription = null
        shown = false
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        updateShown()
    }

    private fun subscribe() {
        val store = favorites ?: return
        if (subscription == null) subscription = store.addListener(listener)
    }

    /** Экран стал виден — показ: код экрана для попапов v3 и запрос блока. Скрылся — следующий показ новый. */
    private fun updateShown() {
        val visible = isAttachedToWindow && isShown && sdk != null
        if (visible == shown) return
        shown = visible
        if (!visible) return
        // Инстанс могли инициализировать после attach: его настоящее избранное.
        if (favorites?.inert == true) sdk?.let { useStore(it) }
        render()
        screenName?.trim()?.takeIf { it.isNotEmpty() }?.let { name -> sdk?.popups?.screenOpened(name) }
        request()
    }

    /** Один запрос блока «Избранное» на показ; пока прежний в полёте, новый не идёт. */
    private fun request() {
        val sdk = sdk ?: return
        val store = favorites ?: return
        val code = blockCode?.trim()?.takeIf { it.isNotEmpty() } ?: return
        if (requesting) return
        requesting = true
        val seq = ++requestSeq
        // Покупателя могут забыть, пока запрос идёт: ответ тогда — избранное прежнего, в хранилище его нет.
        val generation = store.generation
        render()
        sdk.recommendationManager.getExtendedRecommendation(
            recommenderCode = code,
            params = Params(),
            onGetExtendedRecommendation = { response ->
                // Разбор ответа — до главного потока; Gson кладёт null и в non-null поля.
                val products = try {
                    response.toAnswer().products.map { it.toPersonalizationProduct() }.filter { it.id.isNotEmpty() }
                } catch (error: Exception) {
                    SDK.error("PersonalizationFavoritesScreen: the favorites block $code answer could not be read", error)
                    emptyList()
                }
                MainThread.run {
                    if (seq != requestSeq) return@run
                    finish()
                    if (products.isEmpty()) {
                        SDK.warn("PersonalizationFavoritesScreen: the favorites block $code returned no products")
                    } else {
                        store.mergeUnlessWiped(products, generation)
                    }
                    render()
                }
            },
            onError = { errorCode, message ->
                MainThread.run {
                    if (seq != requestSeq) return@run
                    finish()
                    // The code only: the message of a failed request is the answer's body.
                    SDK.warn("PersonalizationFavoritesScreen: the favorites block $code failed ($errorCode)")
                    render()
                    onError?.invoke(errorCode, message)
                }
            }
        )
    }

    private fun finish() {
        requesting = false
        answered = true
    }

    private fun render() {
        val items = favorites?.items.orEmpty()
        val actionText = productActionText.takeIf { onProductAction != null }
        val cards = items.map { it.product.copy(actionText = actionText) }
        // Тот же список — карточки не перепривязываются и не перезапрашивают картинки.
        if (catalog.products != cards) catalog.products = cards
        catalog.favoriteIds = items.mapTo(LinkedHashSet()) { it.id }
        val hasBlock = !blockCode.isNullOrBlank()
        val loading = items.isEmpty() && when {
            sdk == null -> !unresolved
            favorites == null -> false
            else -> hasBlock && !answered
        }
        loader.isVisible = loading
        emptyState.isVisible = items.isEmpty() && !loading
        overlay.isVisible = items.isEmpty()
    }

    private fun applyEmptyState() {
        emptyState.message = emptyText
        emptyState.actionText = if (onContinueShopping != null) continueShoppingText else null
    }

    private fun stored(id: String): PersonalizationProduct? = favorites?.items?.firstOrNull { it.id == id }?.product

    private fun loadImage(imageView: ImageView, url: String?) {
        val loader = imageLoader
        if (loader != null && url != null) loader(imageView, url) else SearchImages.load(imageView, url)
    }

    companion object {
        /** Код экрана для попапов v3 по умолчанию. */
        const val DEFAULT_SCREEN_NAME = "favorites"
    }
}
