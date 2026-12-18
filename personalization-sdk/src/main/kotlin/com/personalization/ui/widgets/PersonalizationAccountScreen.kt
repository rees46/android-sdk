package com.personalization.ui.widgets

import android.content.Context
import android.util.AttributeSet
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
import com.personalization.ui.components.PersonalizationLoyaltyCard
import com.personalization.ui.components.PersonalizationMenuItem
import com.personalization.ui.components.PersonalizationProfileCard

/**
 * Покупатель на главной кабинета ([PersonalizationAccountScreen.profile]): имя, строка под ним (например,
 * телефон) и правка. Пустое имя — карточки нет.
 */
data class PersonalizationAccountProfile(
    val name: CharSequence,
    val details: CharSequence? = null,
    /** Нажатие на карандаш; `null` — без карандаша. */
    val onEdit: (() -> Unit)? = null
)

/**
 * Карта лояльности на главной кабинета ([PersonalizationAccountScreen.loyalty]). Всё — данные хоста: баланс уже
 * отформатирован («50 550»; пусто — шапка без баланса), подписи по умолчанию «bonuses» и «LEVEL» (карта печатает
 * их капсом), уровень — поле под полосой (пусто — поля нет), [code] — номер карты штрихкодом, штампы — на полосе.
 * Картинки грузит хост загрузчиками, как у [PersonalizationLoyaltyCard]: логотип, полоса, эмблема.
 */
data class PersonalizationAccountLoyalty(
    val balance: CharSequence,
    val balanceLabel: CharSequence? = null,
    val level: CharSequence? = null,
    val levelLabel: CharSequence? = null,
    val code: String? = null,
    val stamps: Int = 0,
    val stampsTotal: Int = 0,
    val logoLoader: ((ImageView) -> Unit)? = null,
    val stripeLoader: ((ImageView) -> Unit)? = null,
    val emblemLoader: ((ImageView) -> Unit)? = null
)

/**
 * Главная кабинета: карточка покупателя, карта лояльности и меню кабинета.
 *
 * Источник: Figma, страница PersonalAccount — «PersonalAccount / Main» (651:8253). Собран из готовых компонентов
 * кита: [PersonalizationProfileCard], [PersonalizationLoyaltyCard] и строки меню [PersonalizationMenuItem].
 * Заголовка страницы нет — экран стоит под шапкой хоста. Прокручивается всё содержимое; поля 16 со всех сторон,
 * между блоками и пунктами 24. Низ от нижней системной панели отодвигает хост, как у экрана избранного.
 *
 * Данные — только от хоста: имя, телефон и бонусы покупателя API без секрета не отдаёт.
 * - [profile] — карточка ([PersonalizationAccountProfile]); `null` или пустое имя — карточки нет. Инициалы аватара —
 *   первые буквы двух первых слов имени, заглавные ([initialsOf]); картинку хост может положить сам в
 *   `profileCard.avatar.imageView`. Карандаш — только с `onEdit`.
 * - [loyalty] — карта ([PersonalizationAccountLoyalty]); `null` — карты нет. Сама карта — [loyaltyCard]: её цвета
 *   ([PersonalizationLoyaltyCard.cardColor], [PersonalizationLoyaltyCard.contentColor]) и прочее хост настраивает
 *   там. Баланс, поля, штампы, штрихкод и загрузчики экран пишет в карту при каждой смене [loyalty] — свои поля
 *   хост ставит после.
 *
 * Меню по порядку макета: Orders, Favorites, Messages, Reviews, Subscriptions, Log out. У каждого пункта свой
 * обработчик ([onOrders], [onFavorites], [onMessages], [onReviews], [onSubscriptions], [onLogout]); пункт без
 * обработчика не показывается. Бейджи — [ordersBadge], [favoritesBadge], [messagesBadge], [reviewsBadge],
 * [subscriptionsBadge]: число больше нуля; `null` и 0 — без бейджа. Навигацию кит не делает: экраны (например,
 * избранного и подписок кита) открывает хост.
 *
 * «Log out» — действие, а не переход: без стрелки, и он только зовёт [onLogout]. Кит сам ничего не стирает —
 * сбросить покупателя (например, `deleteUserCredentials()`) и уйти с экрана решает приложение.
 *
 * Ни профиля, ни карты, ни одного пункта — пустой экран.
 *
 * [screenName] — код экрана для попапов v3: при каждом показе экрана (прикреплён к окну и виден — пришёл
 * из-под другого экрана, вкладка снова выбрана) — `sdk.popups.screenOpened(screenName)`. `null` — экран о себе
 * не сообщает. Инстанс SDK экрану нужен только для этого: [shopId] (атрибут `app:shop_id`) или единственный
 * зарегистрированный, через [Rees46.awaitInstance] при показе и только при непустом [screenName]; явный — через
 * [attach]. Без инстанса экран работает и ничего не сообщает.
 */
class PersonalizationAccountScreen @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    /** Карточка покупателя из [profile]; картинку аватара хост может положить в `avatar.imageView`. */
    val profileCard = PersonalizationProfileCard(context)

    /** Карта лояльности из [loyalty] — для тонкой настройки хостом (цвета, свои поля). */
    val loyaltyCard = PersonalizationLoyaltyCard(context)

    /** Магазин; `null` — единственный зарегистрированный. Менять до показа. */
    var shopId: String? = null

    /** Код экрана для попапов v3 (`sdk.popups.screenOpened`) при каждом показе; `null` — не сообщать. */
    var screenName: String? = DEFAULT_SCREEN_NAME
        set(value) {
            field = value
            if (sdk == null && isAttachedToWindow) resolve()
        }

    // --- Данные хоста ------------------------------------------------------------------------------

    /** Карточка покупателя; `null` или пустое имя — её нет. */
    var profile: PersonalizationAccountProfile? = null
        set(value) {
            field = value
            renderProfile()
        }

    /** Карта лояльности; `null` — её нет. */
    var loyalty: PersonalizationAccountLoyalty? = null
        set(value) {
            field = value
            renderLoyalty()
        }

    // --- Пункты меню: без обработчика пункта нет -------------------------------------------------

    var onOrders: (() -> Unit)? = null
        set(value) {
            field = value
            renderMenu()
        }

    var onFavorites: (() -> Unit)? = null
        set(value) {
            field = value
            renderMenu()
        }

    var onMessages: (() -> Unit)? = null
        set(value) {
            field = value
            renderMenu()
        }

    var onReviews: (() -> Unit)? = null
        set(value) {
            field = value
            renderMenu()
        }

    var onSubscriptions: (() -> Unit)? = null
        set(value) {
            field = value
            renderMenu()
        }

    /** «Log out»: только этот вызов — кит ничего не стирает. */
    var onLogout: (() -> Unit)? = null
        set(value) {
            field = value
            renderMenu()
        }

    // --- Бейджи: число больше нуля; null и 0 — без бейджа ------------------------------------------

    var ordersBadge: Int? = null
        set(value) {
            field = value
            renderMenu()
        }

    var favoritesBadge: Int? = null
        set(value) {
            field = value
            renderMenu()
        }

    var messagesBadge: Int? = null
        set(value) {
            field = value
            renderMenu()
        }

    var reviewsBadge: Int? = null
        set(value) {
            field = value
            renderMenu()
        }

    var subscriptionsBadge: Int? = null
        set(value) {
            field = value
            renderMenu()
        }

    // --- Тексты; локализация за хостом. null и пустая строка — текст по умолчанию -----------------

    var ordersText: CharSequence? = DEFAULT_ORDERS_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_ORDERS_TEXT)
            renderMenu()
        }

    var favoritesText: CharSequence? = DEFAULT_FAVORITES_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_FAVORITES_TEXT)
            renderMenu()
        }

    var messagesText: CharSequence? = DEFAULT_MESSAGES_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_MESSAGES_TEXT)
            renderMenu()
        }

    var reviewsText: CharSequence? = DEFAULT_REVIEWS_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_REVIEWS_TEXT)
            renderMenu()
        }

    var subscriptionsText: CharSequence? = DEFAULT_SUBSCRIPTIONS_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_SUBSCRIPTIONS_TEXT)
            renderMenu()
        }

    var logoutText: CharSequence? = DEFAULT_LOGOUT_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_LOGOUT_TEXT)
            renderMenu()
        }

    private val defaultEditLabel: CharSequence = resources.getString(R.string.personalization_ui_edit)

    /** Подпись карандаша карточки для чтеца экрана; по умолчанию «Edit» из строк кита. */
    var editLabel: CharSequence? = defaultEditLabel
        set(value) {
            field = value.orDefault(defaultEditLabel)
            profileCard.editLabel = field
        }

    // --- Вид ---------------------------------------------------------------------------------------

    private val scroll = ScrollView(context)
    private val content = LinearLayout(context)

    /** Строки меню по порядку макета. */
    internal val menuItems: Map<AccountMenuItem, PersonalizationMenuItem> =
        AccountMenuItem.values().associateWith { PersonalizationMenuItem(context) }

    private var sdk: SDK? = null
    private var instanceHandle: Cancellable? = null

    // Виден ли экран сейчас: каждый переход в «виден» — один показ.
    private var shown = false

    init {
        val background = PersonalizationTheme.color(context, R.color.personalization_background_generic)
        setBackgroundColor(background)
        val padding = resources.getDimensionPixelSize(R.dimen.personalization_spacing_xl)

        content.orientation = LinearLayout.VERTICAL
        content.setPadding(padding, padding, padding, padding)
        // Тень карты лояльности уходит в поля.
        content.clipToPadding = false
        content.clipChildren = false
        content.addView(profileCard, matchWrap())
        content.addView(loyaltyCard, matchWrap())
        menuItems.forEach { (item, view) ->
            view.icon = item.icon
            view.showArrow = item.arrow
            view.setOnClickListener { handlerOf(item)?.invoke() }
            content.addView(view, matchWrap())
        }

        scroll.isFillViewport = true
        scroll.clipToPadding = false
        scroll.addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        attrs?.let {
            val array = context.obtainStyledAttributes(it, R.styleable.PersonalizationAccountScreen, defStyleAttr, 0)
            try {
                shopId = array.getString(R.styleable.PersonalizationAccountScreen_shop_id)
            } finally {
                array.recycle()
            }
        }
        profileCard.editLabel = editLabel
        renderProfile()
        renderLoyalty()
        renderMenu()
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
                "PersonalizationAccountScreen: cannot resolve an SDK for shopId=$shopId — " +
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

    private fun renderProfile() {
        val profile = profile
        val name = profile?.name?.toString()?.trim().orEmpty()
        if (profile == null || name.isEmpty()) {
            profileCard.onEdit = null
            profileCard.isVisible = false
            relayout()
            return
        }
        profileCard.name = name
        profileCard.details = profile.details?.takeIf { it.isNotEmpty() }
        profileCard.avatar.initials = initialsOf(name)
        profileCard.onEdit = profile.onEdit
        profileCard.isVisible = true
        relayout()
    }

    private fun renderLoyalty() {
        val loyalty = loyalty
        if (loyalty == null) {
            loyaltyCard.isVisible = false
            relayout()
            return
        }
        val balance = loyalty.balance.takeIf { it.isNotEmpty() }
        loyaltyCard.balance = balance
        loyaltyCard.balanceLabel = if (balance != null) loyalty.balanceLabel.orDefault(DEFAULT_BALANCE_LABEL_TEXT) else null
        val level = loyalty.level?.takeIf { it.isNotEmpty() }
        loyaltyCard.fields = if (level != null) {
            listOf(PersonalizationLoyaltyCard.Field(loyalty.levelLabel.orDefault(DEFAULT_LEVEL_LABEL_TEXT), level))
        } else {
            emptyList()
        }
        loyaltyCard.stampsTotal = loyalty.stampsTotal
        loyaltyCard.stamps = loyalty.stamps
        loyaltyCard.code = loyalty.code?.takeIf { it.isNotEmpty() }
        loyaltyCard.logoLoader = loyalty.logoLoader
        loyaltyCard.stripeLoader = loyalty.stripeLoader
        loyaltyCard.emblemLoader = loyalty.emblemLoader
        loyaltyCard.isVisible = true
        relayout()
    }

    private fun renderMenu() {
        menuItems.forEach { (item, view) ->
            view.text = textOf(item)
            view.badge = badgeOf(item)?.takeIf { it > 0 }?.toString()
            view.isVisible = handlerOf(item) != null
        }
        relayout()
    }

    /** Между видимыми блоками и пунктами — 24; над первым — только поле экрана. */
    private fun relayout() {
        val gap = resources.getDimensionPixelSize(R.dimen.personalization_spacing_xl3)
        var first = true
        for (index in 0 until content.childCount) {
            val child = content.getChildAt(index)
            if (child.visibility == View.GONE) continue
            val params = child.layoutParams as? LinearLayout.LayoutParams ?: continue
            val top = if (first) 0 else gap
            if (params.topMargin != top) {
                params.topMargin = top
                child.layoutParams = params
            }
            first = false
        }
    }

    private fun handlerOf(item: AccountMenuItem): (() -> Unit)? = when (item) {
        AccountMenuItem.ORDERS -> onOrders
        AccountMenuItem.FAVORITES -> onFavorites
        AccountMenuItem.MESSAGES -> onMessages
        AccountMenuItem.REVIEWS -> onReviews
        AccountMenuItem.SUBSCRIPTIONS -> onSubscriptions
        AccountMenuItem.LOGOUT -> onLogout
    }

    private fun badgeOf(item: AccountMenuItem): Int? = when (item) {
        AccountMenuItem.ORDERS -> ordersBadge
        AccountMenuItem.FAVORITES -> favoritesBadge
        AccountMenuItem.MESSAGES -> messagesBadge
        AccountMenuItem.REVIEWS -> reviewsBadge
        AccountMenuItem.SUBSCRIPTIONS -> subscriptionsBadge
        AccountMenuItem.LOGOUT -> null
    }

    private fun textOf(item: AccountMenuItem): CharSequence? = when (item) {
        AccountMenuItem.ORDERS -> ordersText
        AccountMenuItem.FAVORITES -> favoritesText
        AccountMenuItem.MESSAGES -> messagesText
        AccountMenuItem.REVIEWS -> reviewsText
        AccountMenuItem.SUBSCRIPTIONS -> subscriptionsText
        AccountMenuItem.LOGOUT -> logoutText
    }

    private fun matchWrap() = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)

    companion object {
        /** Код экрана для попапов v3 по умолчанию. */
        const val DEFAULT_SCREEN_NAME = "account"

        const val DEFAULT_ORDERS_TEXT = "Orders"
        const val DEFAULT_FAVORITES_TEXT = "Favorites"
        const val DEFAULT_MESSAGES_TEXT = "Messages"
        const val DEFAULT_REVIEWS_TEXT = "Reviews"
        const val DEFAULT_SUBSCRIPTIONS_TEXT = "Subscriptions"
        const val DEFAULT_LOGOUT_TEXT = "Log out"

        /** Подписи карты по умолчанию; карта печатает их капсом. */
        const val DEFAULT_BALANCE_LABEL_TEXT = "bonuses"
        const val DEFAULT_LEVEL_LABEL_TEXT = "LEVEL"

        private val WORDS = Regex("\\s+")

        /**
         * Инициалы аватара: первые буквы двух первых слов, в которых есть буквы, заглавные («User Name» → «UN»,
         * «oleg» → «O»). Слова без букв пропускаются: у покупателя, вошедшего по телефону, имя — телефон, и
         * «+7 (999) 123-45-67» даёт пустой аватар, а не «+(». Буква — целый символ, не половина суррогатной пары.
         * Пусто — пустая строка.
         */
        @JvmStatic
        fun initialsOf(name: CharSequence?): String =
            name?.toString()?.trim().orEmpty()
                .split(WORDS)
                .mapNotNull(::initialOf)
                .take(2)
                .joinToString("") { it.uppercase() }

        /** Первая буква слова целиком; `null` — в слове нет букв. */
        private fun initialOf(word: String): String? {
            var index = 0
            while (index < word.length) {
                val point = word.codePointAt(index)
                if (Character.isLetter(point)) return String(Character.toChars(point))
                index += Character.charCount(point)
            }
            return null
        }

        private fun CharSequence?.orDefault(default: CharSequence): CharSequence =
            this?.takeIf { it.isNotEmpty() } ?: default
    }
}

/** Пункт меню главной кабинета: иконка кита и стрелка; «Log out» — действие, без стрелки. */
internal enum class AccountMenuItem(@DrawableRes val icon: Int, val arrow: Boolean = true) {
    ORDERS(R.drawable.personalization_ic_bags),
    FAVORITES(R.drawable.personalization_ic_heart),
    MESSAGES(R.drawable.personalization_ic_message_center),
    REVIEWS(R.drawable.personalization_ic_star),
    SUBSCRIPTIONS(R.drawable.personalization_ic_envelope),
    LOGOUT(R.drawable.personalization_ic_log_out, arrow = false)
}
