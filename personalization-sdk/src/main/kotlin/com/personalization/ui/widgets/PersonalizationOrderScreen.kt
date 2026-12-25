package com.personalization.ui.widgets

import android.content.Context
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.annotation.DrawableRes
import androidx.core.view.isVisible
import com.personalization.Cancellable
import com.personalization.R
import com.personalization.Rees46
import com.personalization.SDK
import com.personalization.ui.PersonalizationTheme
import com.personalization.ui.components.PersonalizationButton
import com.personalization.ui.components.PersonalizationOrderProduct
import com.personalization.ui.components.PersonalizationOrderTotalsView
import com.personalization.ui.components.PersonalizationPageTitle
import com.personalization.ui.components.kitDimen

/**
 * Детали заказа: шапка со статусом, товары, итоги и действия с заказом.
 *
 * Источник: Figma, страница PersonalAccount — «Orders / Order details» (686:7267 — завершённый, 686:7568 —
 * текущий). Собран из готовых компонентов кита: заголовок страницы [PersonalizationPageTitle] («Order #345»,
 * формат [titleFormat]), лента товаров [PersonalizationOrderProduct], итоги [PersonalizationOrderTotalsView] и
 * кнопки [PersonalizationButton] Secondary MD с иконкой. Поля 16, между блоками 16. Шапка — как у карточки
 * заказа, без рамки: полоса 4 цвета статуса, статус и доставка. Лента начинается от поля и уходит под правый
 * край. Итоги — [PersonalizationOrder.totals]; без них блока нет.
 *
 * Внизу закреплена панель действий (поля 16, кнопки поровну через 16): «Repeat» ([onRepeat]), «Return»
 * ([onReturn]), «Cancel» ([onCancel]). Кнопка есть, только когда задан её обработчик: что можно сделать с этим
 * заказом, решает хост. Нет ни одной — нет и панели. Содержимое прокручивается и не уходит под панель; низ от
 * нижней системной панели отодвигает хост, как у других экранов кабинета.
 *
 * Данные — готовый [order] от хоста (тот, что пришёл в списке [PersonalizationOrdersScreen]); экран ничего не
 * загружает. Нажатие на товар — [onProductClick].
 *
 * [screenName] — код экрана для попапов v3: при каждом показе — `sdk.popups.screenOpened(screenName)`; `null` —
 * не сообщать. Инстанс SDK — только для этого: [shopId] (атрибут `app:shop_id`) или единственный
 * зарегистрированный, через [Rees46.awaitInstance] при показе и только при непустом [screenName]; явный — через
 * [attach]. Без инстанса экран работает и ничего не сообщает.
 */
class PersonalizationOrderScreen @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    /** Заголовок страницы: «назад» (только с [onBack]) и номер заказа по [titleFormat]; прокручивается с экраном. */
    val title = PersonalizationPageTitle(context)

    /** Магазин; `null` — единственный зарегистрированный. Менять до показа. */
    var shopId: String? = null

    /** Код экрана для попапов v3 (`sdk.popups.screenOpened`) при каждом показе; `null` — не сообщать. */
    var screenName: String? = DEFAULT_SCREEN_NAME
        set(value) {
            field = value
            if (sdk == null && isAttachedToWindow) resolve()
        }

    /** Заказ на экране; `null` — пусто. */
    var order: PersonalizationOrder? = null
        set(value) {
            field = value
            render()
        }

    // --- Тексты; локализация за хостом. null и пустая строка — текст по умолчанию -----------------

    /** Заголовок: `%s` — номер заказа ([PersonalizationOrder.number], без него — id). */
    var titleFormat: CharSequence? = DEFAULT_TITLE_FORMAT
        set(value) {
            field = value.orDefault(DEFAULT_TITLE_FORMAT)
            applyTitle()
        }

    var repeatText: CharSequence? = DEFAULT_REPEAT_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_REPEAT_TEXT)
            repeatButton.text = field
        }

    var returnText: CharSequence? = DEFAULT_RETURN_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_RETURN_TEXT)
            returnButton.text = field
        }

    var cancelText: CharSequence? = DEFAULT_CANCEL_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_CANCEL_TEXT)
            cancelButton.text = field
        }

    /** Подпись количества на товаре по числу (больше 0): по умолчанию «1 pc», «2 pcs». 0 и меньше — без подписи. */
    var quantityText: (Int) -> CharSequence = DEFAULT_QUANTITY_TEXT
        set(value) {
            field = value
            renderProducts()
        }

    /** Загрузчик картинок товаров; `null` — Glide из SDK. */
    var imageLoader: ((ImageView, String) -> Unit)? = null
        set(value) {
            field = value
            renderProducts()
        }

    // --- Обработчики ---------------------------------------------------------------------------------

    /** «Назад» заголовка; `null` — без кнопки. */
    var onBack: (() -> Unit)? = null
        set(value) {
            field = value
            title.showBack = value != null
        }

    /** Нажатие на товар; `null` — товары не нажимаются. */
    var onProductClick: ((PersonalizationOrder, PersonalizationOrderItem) -> Unit)? = null
        set(value) {
            field = value
            renderProducts()
        }

    /** «Repeat»; `null` — без кнопки. */
    var onRepeat: ((PersonalizationOrder) -> Unit)? = null
        set(value) {
            field = value
            renderActions()
        }

    /** «Return»; `null` — без кнопки. */
    var onReturn: ((PersonalizationOrder) -> Unit)? = null
        set(value) {
            field = value
            renderActions()
        }

    /** «Cancel»; `null` — без кнопки. */
    var onCancel: ((PersonalizationOrder) -> Unit)? = null
        set(value) {
            field = value
            renderActions()
        }

    // --- Вид ---------------------------------------------------------------------------------------

    private val scroll = ScrollView(context)
    private val content = LinearLayout(context)
    internal val header = OrderHeaderView(context)
    internal val products = OrderProductsStrip(context)
    internal val totals = PersonalizationOrderTotalsView(context)

    /** Закреплённая панель действий внизу. */
    internal val actions = LinearLayout(context)
    internal val repeatButton = actionButton(R.drawable.personalization_ic_arrow_rotate_cw) { onRepeat }
    internal val returnButton = actionButton(R.drawable.personalization_ic_arrow_to_top_bar) { onReturn }
    internal val cancelButton = actionButton(R.drawable.personalization_ic_cross_large) { onCancel }

    private var sdk: SDK? = null
    private var instanceHandle: Cancellable? = null

    // Виден ли экран сейчас: каждый переход в «виден» — один показ.
    private var shown = false

    init {
        val background = PersonalizationTheme.color(context, R.color.personalization_background_generic)
        setBackgroundColor(background)
        val padding = kitDimen(R.dimen.personalization_spacing_xl)

        title.showBack = false
        title.onBack = { onBack?.invoke() }
        title.setPadding(0, 0, 0, 0)

        content.orientation = LinearLayout.VERTICAL
        content.setPadding(0, 0, 0, padding)
        content.addView(title, sides(padding))
        content.addView(header, sides(padding).apply { topMargin = padding })
        // Лента — во всю ширину: поле слева у неё внутри, справа она уходит под край.
        content.addView(products, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = padding })
        content.addView(totals, sides(padding).apply { topMargin = padding })

        scroll.isFillViewport = true
        scroll.clipToPadding = false
        scroll.addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        actions.orientation = LinearLayout.HORIZONTAL
        actions.setPadding(padding, padding, padding, padding)
        actions.setBackgroundColor(background)
        listOf(repeatButton, returnButton, cancelButton).forEach { button ->
            actions.addView(button, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        }
        addView(actions, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        // Панель поверх низа экрана: под ней прокрутка оставляет место, последняя строка итогов выезжает из-под неё.
        actions.addOnLayoutChangeListener { _, _, top, _, bottom, _, _, _, _ ->
            val inset = if (actions.isVisible) bottom - top else 0
            if (scroll.paddingBottom != inset) scroll.post { scroll.setPadding(0, 0, 0, inset) }
        }

        attrs?.let {
            val array = context.obtainStyledAttributes(it, R.styleable.PersonalizationOrderScreen, defStyleAttr, 0)
            try {
                shopId = array.getString(R.styleable.PersonalizationOrderScreen_shop_id)
            } finally {
                array.recycle()
            }
        }
        repeatButton.text = repeatText
        returnButton.text = returnText
        cancelButton.text = cancelText
        render()
    }

    /** Явный инстанс вместо резолва по [shopId] — только для кода экрана. */
    fun attach(sdk: SDK) {
        instanceHandle?.cancel()
        instanceHandle = null
        if (this.sdk === sdk) return
        this.sdk = sdk
        updateShown()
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
                "PersonalizationOrderScreen: cannot resolve an SDK for shopId=$shopId — " +
                    "set app:shop_id to pick a shop when several are registered; the screen reports no screen code.",
                throwable
            )
            null
        }
    }

    /** Экран стал виден — показ: код экрана для попапов v3. Скрылся — следующий показ новый. */
    private fun updateShown() {
        val visible = isAttachedToWindow && isShown && sdk != null
        if (visible == shown) return
        shown = visible
        if (!visible) return
        reportedName?.let { name -> sdk?.popups?.screenOpened(name) }
    }

    private val reportedName: String?
        get() = screenName?.trim()?.takeIf { it.isNotEmpty() }

    // --- Раскладка ------------------------------------------------------------------------------

    private fun render() {
        applyTitle()
        header.set(order)
        header.isVisible = order != null
        renderProducts()
        totals.totals = order?.totals
        totals.isVisible = order?.totals != null
        renderActions()
    }

    private fun applyTitle() {
        val order = order
        title.text = if (order == null) null else {
            val number = order.number?.takeIf { it.isNotBlank() } ?: order.id
            titleFormat.orDefault(DEFAULT_TITLE_FORMAT).toString().replace("%s", number)
        }
    }

    private fun renderProducts() {
        val order = order
        val handler = onProductClick
        products.set(
            items = order?.items.orEmpty(),
            quantityText = quantityText,
            imageLoader = imageLoader,
            onClick = if (order != null && handler != null) { item -> onProductClick?.invoke(order, item) } else null
        )
    }

    /** Кнопка — только с обработчиком, без заказа кнопок нет; между видимыми — 16, ширина поровну. */
    private fun renderActions() {
        val hasOrder = order != null
        repeatButton.isVisible = hasOrder && onRepeat != null
        returnButton.isVisible = hasOrder && onReturn != null
        cancelButton.isVisible = hasOrder && onCancel != null
        val gap = kitDimen(R.dimen.personalization_spacing_xl)
        var first = true
        for (index in 0 until actions.childCount) {
            val button = actions.getChildAt(index)
            if (!button.isVisible) continue
            (button.layoutParams as LinearLayout.LayoutParams).marginStart = if (first) 0 else gap
            first = false
        }
        actions.isVisible = !first
        actions.requestLayout()
        if (first) scroll.setPadding(0, 0, 0, 0)
    }

    private fun actionButton(@DrawableRes icon: Int, handler: () -> ((PersonalizationOrder) -> Unit)?) =
        PersonalizationButton(context).apply {
            size = PersonalizationButton.Size.MD
            buttonView = PersonalizationButton.ButtonView.SECONDARY
            iconStart = icon
            setOnClickListener { order?.let { current -> handler()?.invoke(current) } }
        }

    private fun sides(side: Int) = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
        marginStart = side
        marginEnd = side
    }

    companion object {
        /** Код экрана для попапов v3 по умолчанию. */
        const val DEFAULT_SCREEN_NAME = "order"

        const val DEFAULT_TITLE_FORMAT = "Order #%s"
        const val DEFAULT_REPEAT_TEXT = "Repeat"
        const val DEFAULT_RETURN_TEXT = "Return"
        const val DEFAULT_CANCEL_TEXT = "Cancel"

        /** Подпись количества по умолчанию: «1 pc», «2 pcs». */
        @JvmField
        val DEFAULT_QUANTITY_TEXT: (Int) -> CharSequence = { quantity -> defaultOrderQuantityText(quantity) }
    }
}
