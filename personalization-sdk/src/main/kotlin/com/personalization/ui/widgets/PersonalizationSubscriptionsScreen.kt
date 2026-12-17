package com.personalization.ui.widgets

import android.content.Context
import android.content.res.ColorStateList
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.view.isVisible
import androidx.core.widget.TextViewCompat
import com.personalization.Cancellable
import com.personalization.R
import com.personalization.Rees46
import com.personalization.SDK
import com.personalization.api.models.subscriptions.SubscriptionStatus
import com.personalization.core.SdkError
import com.personalization.core.SdkResult
import com.personalization.ui.PersonalizationTheme
import com.personalization.ui.components.PersonalizationAlertBar
import com.personalization.ui.components.PersonalizationButton
import com.personalization.ui.components.PersonalizationEmptyState
import com.personalization.ui.components.PersonalizationFieldLabel
import com.personalization.ui.components.PersonalizationLink
import com.personalization.ui.components.PersonalizationLoader
import com.personalization.ui.components.PersonalizationPageTitle
import com.personalization.ui.components.PersonalizationSectionTitle
import com.personalization.ui.components.PersonalizationTextView
import com.personalization.ui.components.PersonalizationToast
import com.personalization.ui.components.PersonalizationToggle
import com.personalization.ui.components.kitColor
import com.personalization.ui.components.kitDimen
import com.personalization.ui.components.kitDp
import com.personalization.ui.components.kitRole
import com.personalization.ui.components.kitText
import com.personalization.ui.components.kitTextColor

/** Секция экрана подписок, куда хост кладёт свою строку ([PersonalizationSubscriptionRow]). */
enum class PersonalizationSubscriptionSection { SERVICE, PROMO, OTHER }

/** Строка-ссылка под секциями экрана подписок: [title] с иконкой внешней ссылки, нажатие — [url]. */
data class PersonalizationSubscriptionLink(val title: CharSequence, val url: String)

/**
 * Своя строка хоста на экране подписок — канал, которого нет в API (например, звонки): заголовок, необязательная
 * подпись и переключатель. Стоит в своей секции после строк кита. [value] — как сохранено у хоста, кит его не
 * хранит; изменения хост получает в [PersonalizationSubscriptionsScreen.onSaveCustom] по [id]. Сервисные строки
 * участвуют в предупреждении о последнем сервисном канале, строки Promo и Other выключает «Unsubscribe from all».
 */
data class PersonalizationSubscriptionRow(
    val id: String,
    val section: PersonalizationSubscriptionSection,
    val title: CharSequence,
    val description: CharSequence? = null,
    val value: Boolean = false
)

/**
 * Экран подписок покупателя: какие сообщения он получает, по каналам и видам рассылок.
 *
 * Источник: Figma, страница PersonalAccount — «PersonalAccount / Subscriptions» (651:8257) и
 * «PersonalAccount / Subscriptions / Alert» (730:17598). Собран из готовых компонентов кита: заголовок
 * страницы [PersonalizationPageTitle], заголовки секций [PersonalizationSectionTitle] с описанием 14/20
 * Text/Hint, переключатели [PersonalizationToggle], ссылки [PersonalizationLink],
 * кнопка [PersonalizationButton], предупреждение [PersonalizationAlertBar], тост [PersonalizationToast],
 * загрузчик [PersonalizationLoader]. Заголовок прокручивается вместе с экраном.
 *
 * Данные — API без секрета и без входа, по did устройства: `subscriptions/check` и `subscriptions/manage`
 * (на новом ядре — неймспейс `sdk.subscriptions`, на старом, где живёт приложение, — те же запросы старым
 * путём инстанса, как `manageSubscription`). `check` — при первом показе (пока идёт — загрузчик; ошибка —
 * текст [errorText] с кнопкой [retryText], как у экранов выдачи, и [onError]; повтор — новый `check`).
 * Инстанс, ещё не инициализированный, — та же ошибка загрузки с [SdkError.NotInitialized], следующий показ
 * или повтор пробуют снова.
 * Возврат на экран из-под другого `check` не повторяет: несохранённые изменения не теряются. Кроме смены
 * покупателя: did устройства уже не тот, для которого подписки загружены (или его нет —
 * `deleteUserCredentials()`), — тогда показ загружает заново, несохранённые изменения сбрасываются.
 * Устройство, которого сервер не знает (новый покупатель: `400` с `message` «Client not found»), — не ошибка:
 * все переключатели выключены, экран рабочий, Save как обычно. Так на старом ядре; неймспейс нового ядра
 * тела ответа не отдаёт, там это ошибка загрузки.
 * Переключатели меняют только экран; [saveText] активна, когда есть отличия от загруженного, и отправляет
 * `manage` только с изменёнными флагами. Пока запрос идёт, кнопка
 * неактивна с загрузчиком, второго запроса нет. Успех — изменения сохранены, тост [savedText]; ошибка —
 * изменения остаются на экране, [onError] и тост [saveErrorText]. Тосты — сверху, чтобы не закрывать Save и
 * предупреждение. Ушёл с экрана — несохранённое теряется.
 *
 * Переключатели и флаги API:
 * - Service · Email — `emailTransactional`, SMS — `smsTransactional`, Push — `mobilePushTransactional`;
 * - Promo · Receive mailings — `emailBulk`, `smsBulk`, `mobilePushBulk`;
 *   Messengers — `telegramBulk`, `whatsappBulk`, `maxBulk`;
 * - Other · Triggered messages — `*Chain` email, SMS, mobile push, Telegram, WhatsApp, MAX.
 *
 * Переключатель нескольких флагов включён, если включён хоть один; выключение ставит все false,
 * включение — все true. «Unsubscribe from all» — действие, а не переключатель: выключает на экране все
 * `*Bulk` и `*Chain` всех каналов, включая web push и wallet, и строки хоста в Promo и Other, сервисные не
 * трогает; уходит по Save.
 *
 * Выключил последний включённый сервисный канал (Email, SMS, Push и сервисные строки хоста) — внизу
 * предупреждение [alertText] с крестиком. Только предупреждение: ничего не блокирует и не откатывает.
 *
 * Канал без контакта: `check()` отдаёт false и когда контакта нет, и когда покупатель отписан, — экран их
 * не различает. Email и SMS работают, только если приложение заранее записало контакт покупателя в
 * профиль (`sdk.profile.set`). Экран ничего не блокирует.
 *
 * Свои строки хоста — [customRows]: показываются в своей секции после строк кита, участвуют в Save
 * ([onSaveCustom] вместе с `manage`), в правиле предупреждения (сервисные) и в «Unsubscribe from all» (Promo
 * и Other). Ссылки [links] и контакт [contacts] — блоки под секциями; без них блоков нет.
 *
 * [screenName] — код экрана для попапов v3: при каждом показе `sdk.popups.screenOpened(screenName)`;
 * `null` — экран о себе не сообщает.
 *
 * Инстанс SDK: [shopId] (атрибут `app:shop_id`) или единственный зарегистрированный; резолвится при
 * показе через [Rees46.awaitInstance], явный — через [attach].
 */
class PersonalizationSubscriptionsScreen @JvmOverloads constructor(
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

    // --- Тексты; локализация за хостом ------------------------------------------------------------

    var titleText: CharSequence? = "Subscriptions"
        set(value) {
            field = value
            title.text = value
        }

    var subtitleText: CharSequence? = "Choose which messages to receive:"
        set(value) {
            field = value
            applyTexts()
        }

    var serviceTitleText: CharSequence? = "Service notifications"
        set(value) {
            field = value
            applyTexts()
        }

    var serviceDescriptionText: CharSequence? = "About orders, delivery, payment and returns."
        set(value) {
            field = value
            applyTexts()
        }

    var emailText: CharSequence? = "Email"
        set(value) {
            field = value
            applyTexts()
        }

    var smsText: CharSequence? = "SMS"
        set(value) {
            field = value
            applyTexts()
        }

    var pushText: CharSequence? = "Push notifications"
        set(value) {
            field = value
            applyTexts()
        }

    var promoTitleText: CharSequence? = "Promotional mailings"
        set(value) {
            field = value
            applyTexts()
        }

    var promoDescriptionText: CharSequence? =
        "Sales, discounts, new arrivals. Turning them off does not affect orders and bonuses"
        set(value) {
            field = value
            applyTexts()
        }

    var mailingsText: CharSequence? = "Receive mailings"
        set(value) {
            field = value
            applyTexts()
        }

    var messengersText: CharSequence? = "Messengers (WhatsApp/Telegram)"
        set(value) {
            field = value
            applyTexts()
        }

    var otherTitleText: CharSequence? = "Other messages"
        set(value) {
            field = value
            applyTexts()
        }

    var triggeredText: CharSequence? = "Triggered messages"
        set(value) {
            field = value
            applyTexts()
        }

    var triggeredDescriptionText: CharSequence? = "Abandoned cart, bonus reminders"
        set(value) {
            field = value
            applyTexts()
        }

    var unsubscribeTitleText: CharSequence? = "Unsubscribe"
        set(value) {
            field = value
            applyTexts()
        }

    var unsubscribeAllText: CharSequence? = "Unsubscribe from all mailings"
        set(value) {
            field = value
            applyTexts()
        }

    var contactsTitleText: CharSequence? = "Contacts:"
        set(value) {
            field = value
            applyTexts()
        }

    var saveText: CharSequence? = "Save changes"
        set(value) {
            field = value
            applyTexts()
        }

    var alertText: CharSequence? = "Keep at least one channel, or we will not be able to tell you about your delivery"
        set(value) {
            field = value
            applyTexts()
        }

    /** Тост после сохранения. */
    var savedText: CharSequence? = "Saved"

    /** Тост, когда сохранить не вышло. */
    var saveErrorText: CharSequence? = "Could not save the changes. Try again."

    /**
     * Текст ошибки загрузки и подпись кнопки повтора. Без них из ошибки не выйти, поэтому `null` и пустая
     * строка заменяются текстами по умолчанию.
     */
    var errorText: CharSequence? = DEFAULT_ERROR_TEXT
        set(value) {
            field = value?.takeIf { it.isNotEmpty() } ?: DEFAULT_ERROR_TEXT
            applyTexts()
        }

    var retryText: CharSequence? = DEFAULT_RETRY_TEXT
        set(value) {
            field = value?.takeIf { it.isNotEmpty() } ?: DEFAULT_RETRY_TEXT
            applyTexts()
        }

    // --- Данные хоста ------------------------------------------------------------------------------

    /** Ссылки под секциями (правила рассылок, политика); пустой список — блока нет. */
    var links: List<PersonalizationSubscriptionLink> = emptyList()
        set(value) {
            field = value
            renderLinks()
        }

    /** Контакт поддержки под заголовком [contactsTitleText]; `null` или пусто — блока нет. */
    var contacts: String? = null
        set(value) {
            field = value
            renderContacts()
        }

    /**
     * Свои строки хоста с переключателями, в своих секциях после строк кита; пустой список — их нет. Новый
     * список сбрасывает их несохранённые изменения.
     */
    var customRows: List<PersonalizationSubscriptionRow>
        get() = form.customRows
        set(value) {
            form.setCustomRows(value)
            renderCustomRows()
            render()
        }

    // --- Обработчики ---------------------------------------------------------------------------------

    /** «Назад» заголовка; `null` — без кнопки. Несохранённые изменения теряются без вопроса. */
    var onBack: (() -> Unit)? = null
        set(value) {
            field = value
            title.showBack = value != null
        }

    /** Ошибка `check` или `manage`. */
    var onError: ((SdkError) -> Unit)? = null

    /** Нажатие на ссылку; `null` — ссылка открывается системой. */
    var onLinkClick: ((url: String) -> Unit)? = null

    /** Нажатие на контакт; `null` — контакт просто текст. */
    var onContactClick: ((contact: String) -> Unit)? = null
        set(value) {
            field = value
            renderContacts()
        }

    /**
     * Изменённые строки хоста при сохранении: id → новое значение. Зовётся по Save вместе с `manage` (или
     * один, когда флаги API не менялись); с этого момента эти значения у хоста и считаются сохранёнными, что бы
     * ни ответил `manage`.
     */
    var onSaveCustom: ((changes: Map<String, Boolean>) -> Unit)? = null

    // --- Вид ---------------------------------------------------------------------------------------

    private val scroll = ScrollView(context)
    private val content = LinearLayout(context)
    private val body = LinearLayout(context)
    private val subtitle = PersonalizationTextView(context)
    private val service = SectionView(context)
    private val promo = SectionView(context)
    private val other = SectionView(context)
    private val unsubscribeLabel = PersonalizationSectionTitle(context)

    /** «Unsubscribe from all»: действие ссылкой кита. */
    internal val unsubscribeAll = PersonalizationLink(context)
    private val linksBlock = LinearLayout(context)
    private val contactsBlock = LinearLayout(context)
    private val contactsLabel = PersonalizationFieldLabel(context)
    private val contactView = PersonalizationLink(context)

    internal val saveButton = PersonalizationButton(context)
    private val saveLoader = PersonalizationLoader(context)

    private val status = FrameLayout(context)
    private val loader = PersonalizationLoader(context)
    private val errorView = LinearLayout(context)
    private val errorState = PersonalizationEmptyState(context)
    private val retryButton = PersonalizationButton(context)

    /** Предупреждение о последнем сервисном канале. */
    internal val alert = PersonalizationAlertBar(context)

    internal val rows: Map<SubscriptionToggle, SubscriptionRowView> =
        SubscriptionToggle.values().associateWith { SubscriptionRowView(context) }
    internal val customRowViews = LinkedHashMap<String, SubscriptionRowView>()

    // --- Состояние -----------------------------------------------------------------------------------

    internal val form = SubscriptionsForm()

    /** Откуда читать и куда писать подписки инстанса; тесты подменяют. */
    internal var sourceOf: (SDK) -> SubscriptionsSource = SubscriptionsSource::of

    private var sdk: SDK? = null
    private var instanceHandle: Cancellable? = null

    // Виден ли экран сейчас: каждый переход в «виден» — один показ.
    private var shown = false

    // Инстанс не нашёлся: ждать нечего, вместо загрузчика — ошибка.
    private var unresolved = false
    private var checking = false
    private var failed = false
    private var checkSeq = 0

    // did, для которого загружены подписки: другой при показе — другой покупатель.
    private var loadedFor: String? = null
    private var saveSeq = 0

    internal var saving = false
        private set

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

        buildBody()
        content.addView(body, matchWrap())

        // Загрузчик и ошибка — по центру места под заголовком.
        status.addView(loader, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        errorView.orientation = LinearLayout.VERTICAL
        errorView.gravity = Gravity.CENTER_HORIZONTAL
        errorState.setPadding(errorState.paddingLeft, errorState.paddingTop, errorState.paddingRight, padding)
        errorView.addView(errorState, matchWrap())
        retryButton.size = PersonalizationButton.Size.MD
        retryButton.buttonView = PersonalizationButton.ButtonView.SECONDARY
        retryButton.iconStart = R.drawable.personalization_ic_arrow_rotate_cw
        retryButton.setOnClickListener { retry() }
        errorView.addView(retryButton, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        status.addView(errorView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        content.addView(status, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        scroll.isFillViewport = true
        scroll.clipToPadding = false
        scroll.addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        alert.isVisible = false
        alert.onClose = { hideAlert() }
        addView(alert, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        // Плашка поверх низа экрана: под ней прокрутка оставляет место, кнопка Save выезжает из-под неё.
        alert.addOnLayoutChangeListener { _, _, top, _, bottom, _, _, _, _ ->
            val inset = if (alert.isVisible) bottom - top else 0
            if (scroll.paddingBottom != inset) scroll.post { scroll.setPadding(0, 0, 0, inset) }
        }

        attrs?.let {
            val array = context.obtainStyledAttributes(it, R.styleable.PersonalizationSubscriptionsScreen, defStyleAttr, 0)
            try {
                shopId = array.getString(R.styleable.PersonalizationSubscriptionsScreen_shop_id)
            } finally {
                array.recycle()
            }
        }
        applyTexts()
        renderLinks()
        renderContacts()
        render()
    }

    private fun buildBody() {
        body.orientation = LinearLayout.VERTICAL
        val sectionGap = kitDimen(R.dimen.personalization_spacing_xl3)

        subtitle.kitText(16, 24)
        subtitle.kitTextColor(R.color.personalization_text_secondary)
        body.addView(subtitle, matchWrap().apply { topMargin = kitDimen(R.dimen.personalization_spacing_md) })

        for ((section, view) in listOf(PersonalizationSubscriptionSection.SERVICE to service, PersonalizationSubscriptionSection.PROMO to promo, PersonalizationSubscriptionSection.OTHER to other)) {
            SubscriptionToggle.values().filter { it.section == section }.forEach { toggle ->
                val row = rows.getValue(toggle)
                row.onChange = { on -> onToggle(toggle, on) }
                view.rows.addView(row, matchWrap())
            }
            body.addView(view, matchWrap().apply { topMargin = sectionGap })
        }

        val unsubscribe = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        unsubscribe.addView(unsubscribeLabel, matchWrap())
        unsubscribeAll.minHeight = kitDp(ROW_HEIGHT_DP)
        unsubscribeAll.gravity = Gravity.CENTER_VERTICAL
        unsubscribeAll.kitRole(android.widget.Button::class.java)
        unsubscribeAll.setOnClickListener { onUnsubscribeAll() }
        unsubscribe.addView(unsubscribeAll, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        body.addView(unsubscribe, matchWrap().apply { topMargin = sectionGap })

        linksBlock.orientation = LinearLayout.VERTICAL
        body.addView(linksBlock, matchWrap().apply { topMargin = sectionGap })

        contactsBlock.orientation = LinearLayout.VERTICAL
        contactsLabel.size = PersonalizationFieldLabel.Size.MD
        contactsLabel.setPadding(0, 0, 0, kitDimen(R.dimen.personalization_spacing_sm))
        contactsBlock.addView(contactsLabel, matchWrap())
        contactView.setOnClickListener { contacts?.let { contact -> onContactClick?.invoke(contact) } }
        contactsBlock.addView(contactView, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        body.addView(contactsBlock, matchWrap().apply { topMargin = sectionGap })

        val saveFrame = FrameLayout(context)
        saveButton.size = PersonalizationButton.Size.LG
        saveButton.buttonView = PersonalizationButton.ButtonView.PRIMARY
        saveButton.setOnClickListener { save() }
        saveFrame.addView(saveButton, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        // Загрузчик сохранения — в кнопке, у её конца: подпись остаётся видна.
        saveLoader.isVisible = false
        saveFrame.addView(saveLoader, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.END or Gravity.CENTER_VERTICAL).apply {
            marginEnd = kitDimen(R.dimen.personalization_spacing_xl)
        })
        body.addView(saveFrame, matchWrap().apply { topMargin = kitDimen(R.dimen.personalization_spacing_xl4) })
    }

    /** Явный инстанс вместо резолва по [shopId]. */
    fun attach(sdk: SDK) {
        instanceHandle?.cancel()
        instanceHandle = null
        if (this.sdk === sdk) return
        this.sdk = sdk
        unresolved = false
        checkSeq++
        checking = false
        failed = false
        render()
        updateShown()
    }

    /** Новый `check()`: повтор после ошибки загрузки. Пока идёт сохранение или прежний запрос, не идёт. */
    fun retry() {
        if (sdk == null) {
            if (isAttachedToWindow) resolve()
            return
        }
        check()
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

    private fun resolve() {
        instanceHandle?.cancel()
        instanceHandle = try {
            unresolved = false
            Rees46.awaitInstance(shopId) { resolved -> MainThread.run { attach(resolved) } }
        } catch (throwable: Throwable) {
            SDK.error(
                "PersonalizationSubscriptionsScreen: cannot resolve an SDK for shopId=$shopId — " +
                    "set app:shop_id to pick a shop when several are registered.",
                throwable
            )
            unresolved = true
            null
        }
        render()
    }

    /**
     * Экран стал виден — показ: код экрана для попапов v3, а пока подписки не загружены, и `check()`. Скрылся —
     * следующий показ новый.
     */
    private fun updateShown() {
        val visible = isAttachedToWindow && isShown && sdk != null
        if (visible == shown) return
        shown = visible
        if (!visible) return
        screenName?.trim()?.takeIf { it.isNotEmpty() }?.let { name -> sdk?.popups?.screenOpened(name) }
        // Покупатель сменился (deleteUserCredentials, новый did): на экране — подписки прежнего.
        if (form.isLoaded && sdk?.deviceId != loadedFor) forgetLoaded()
        // Загруженное не перечитывается: несохранённые изменения на экране не теряются.
        if (!form.isLoaded) check()
    }

    /**
     * Загруженное — прежнего покупателя: сбросить его вместе с несохранёнными изменениями; ответы `check` и
     * `manage`, которые ещё в пути, — тоже его, они не применяются.
     */
    private fun forgetLoaded() {
        form.unload()
        loadedFor = null
        checkSeq++
        checking = false
        saveSeq++
        saving = false
        failed = false
        hideAlert()
        render()
    }

    private fun check() {
        val sdk = sdk ?: return
        if (checking || saving) return
        checking = true
        failed = false
        val seq = ++checkSeq
        // Устройство, для которого ответ; запрос, ждущий первого did, — для того, что будет при ответе.
        val did = sdk.deviceId
        render()
        sourceOf(sdk).check { result ->
            MainThread.run {
                if (seq != checkSeq) return@run
                checking = false
                when (result) {
                    is SdkResult.Success -> onChecked(result.value, did ?: this.sdk?.deviceId)
                    is SdkResult.Failure -> {
                        SDK.warn("PersonalizationSubscriptionsScreen: subscriptions/check failed: ${result.error.message}")
                        // Уже показанные подписки остаются; ошибка на весь экран — только когда показывать нечего.
                        failed = true
                        render()
                        onError?.invoke(result.error)
                    }
                }
            }
        }
    }

    private fun onChecked(status: SubscriptionStatus, did: String?) {
        // Повтор при загруженном (retry хоста) не затирает изменения покупателя.
        if (!form.hasChanges) {
            form.load(status)
            loadedFor = did
            hideAlert()
        }
        failed = false
        render()
    }

    private fun onToggle(toggle: SubscriptionToggle, on: Boolean) {
        val last = form.set(toggle, on)
        afterChange(last, toggle.section == PersonalizationSubscriptionSection.SERVICE && on)
    }

    private fun onCustomToggle(row: PersonalizationSubscriptionRow, on: Boolean) {
        val last = form.setCustom(row.id, on)
        afterChange(last, row.section == PersonalizationSubscriptionSection.SERVICE && on)
    }

    private fun afterChange(lastServiceOff: Boolean, serviceOn: Boolean) {
        if (lastServiceOff) showAlert() else if (serviceOn) hideAlert()
        render()
    }

    private fun onUnsubscribeAll() {
        if (!form.isLoaded) return
        form.unsubscribeAll()
        render()
    }

    /**
     * Save: только изменённые флаги в `manage` и вместе с ним изменённые строки хоста в [onSaveCustom]. Строки
     * хоста с этого момента — у хоста и считаются сохранёнными; флаги — когда `manage` прошёл.
     */
    internal fun save() {
        if (saving || !form.hasChanges) return
        val flags = form.flagChanges()
        val source = if (flags.isEmpty()) null else sdk?.let(sourceOf) ?: return
        val snapshot = form.snapshot()
        val custom = form.customChanges()
        if (source != null) {
            saving = true
            val seq = ++saveSeq
            source.manage(flags) { result -> MainThread.run { if (seq == saveSeq) onManaged(snapshot, result) } }
        }
        if (custom.isNotEmpty()) {
            form.commitCustom(snapshot)
            onSaveCustom?.invoke(custom)
        }
        render()
        if (flags.isEmpty()) toast(savedText)
    }

    private fun onManaged(snapshot: SubscriptionsForm.Snapshot, result: SdkResult<Unit>) {
        saving = false
        when (result) {
            is SdkResult.Success -> {
                form.commitFlags(snapshot)
                render()
                toast(savedText)
            }
            is SdkResult.Failure -> {
                SDK.warn("PersonalizationSubscriptionsScreen: subscriptions/manage failed: ${result.error.message}")
                render()
                onError?.invoke(result.error)
                toast(saveErrorText)
            }
        }
    }

    /** Тост кита сверху: снизу он закрыл бы Save и предупреждение. */
    private fun toast(text: CharSequence?) {
        if (!text.isNullOrEmpty() && isShown) PersonalizationToast.show(this, text, PersonalizationToast.Position.TOP)
    }

    private fun showAlert() {
        if (alert.isVisible) return
        alert.isVisible = true
    }

    private fun hideAlert() {
        if (!alert.isVisible) return
        alert.isVisible = false
        scroll.setPadding(0, 0, 0, 0)
    }

    // --- Раскладка ------------------------------------------------------------------------------

    private fun render() {
        val loaded = form.isLoaded
        val loading = !loaded && when {
            sdk == null -> !unresolved
            else -> !failed
        }
        val error = !loaded && !loading
        body.isVisible = loaded
        status.isVisible = !loaded
        loader.isVisible = loading
        errorView.isVisible = error
        retryButton.isEnabled = !checking

        rows.forEach { (toggle, row) -> row.isChecked = form.isOn(toggle) }
        form.customRows.forEach { row -> customRowViews[row.id]?.isChecked = form.isOn(row) }

        saveButton.isEnabled = form.hasChanges && !saving
        saveLoader.isVisible = saving
    }

    private fun applyTexts() {
        subtitle.text = subtitleText
        subtitle.isVisible = !subtitleText.isNullOrEmpty()
        service.set(serviceTitleText, serviceDescriptionText)
        promo.set(promoTitleText, promoDescriptionText)
        other.set(otherTitleText, null)
        rows.getValue(SubscriptionToggle.EMAIL).set(emailText, null)
        rows.getValue(SubscriptionToggle.SMS).set(smsText, null)
        rows.getValue(SubscriptionToggle.PUSH).set(pushText, null)
        rows.getValue(SubscriptionToggle.MAILINGS).set(mailingsText, null)
        rows.getValue(SubscriptionToggle.MESSENGERS).set(messengersText, null)
        rows.getValue(SubscriptionToggle.TRIGGERED).set(triggeredText, triggeredDescriptionText)
        unsubscribeLabel.text = unsubscribeTitleText
        unsubscribeLabel.isVisible = !unsubscribeTitleText.isNullOrEmpty()
        unsubscribeAll.text = unsubscribeAllText
        contactsLabel.text = contactsTitleText
        contactsLabel.isVisible = !contactsTitleText.isNullOrEmpty()
        saveButton.text = saveText
        alert.text = alertText
        errorState.text = errorText
        retryButton.text = retryText
    }

    private fun renderLinks() {
        linksBlock.removeAllViews()
        val gap = kitDimen(R.dimen.personalization_spacing_sm)
        links.filter { it.title.isNotEmpty() }.forEachIndexed { index, link ->
            val view = PersonalizationLink(context).apply {
                text = link.title
                gravity = Gravity.CENTER_VERTICAL
                minHeight = kitDp(ROW_HEIGHT_DP)
                val icon = AppCompatResources.getDrawable(context, R.drawable.personalization_ic_arrow_out_up_right)?.mutate()
                setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, icon, null)
                compoundDrawablePadding = kitDimen(R.dimen.personalization_spacing_md)
                TextViewCompat.setCompoundDrawableTintList(this, ColorStateList.valueOf(kitColor(R.color.personalization_text_link)))
                kitRole(android.widget.Button::class.java)
                setOnClickListener { openLink(link.url) }
            }
            linksBlock.addView(view, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                if (index > 0) topMargin = gap
            })
        }
        linksBlock.isVisible = linksBlock.childCount > 0
    }

    private fun renderContacts() {
        val contact = contacts?.takeIf { it.isNotBlank() }
        contactsBlock.isVisible = contact != null
        contactView.text = contact
        val clickable = onContactClick != null
        contactView.isClickable = clickable
        contactView.isFocusable = clickable
        contactView.kitTextColor(if (clickable) R.color.personalization_text_link else R.color.personalization_text_primary)
    }

    private fun renderCustomRows() {
        customRowViews.clear()
        listOf(service, promo, other).forEach { it.custom.removeAllViews() }
        form.customRows.forEach { row ->
            val view = SubscriptionRowView(context).apply {
                set(row.title, row.description)
                onChange = { on -> onCustomToggle(row, on) }
            }
            customRowViews[row.id] = view
            val section = when (row.section) {
                PersonalizationSubscriptionSection.SERVICE -> service
                PersonalizationSubscriptionSection.PROMO -> promo
                PersonalizationSubscriptionSection.OTHER -> other
            }
            section.custom.addView(view, matchWrap())
        }
    }

    private fun openLink(url: String) {
        val handler = onLinkClick
        if (handler != null) {
            handler(url)
            return
        }
        if (!context.openStoriesUrl(url)) SDK.warn("PersonalizationSubscriptionsScreen: nothing opens the link $url")
    }

    private fun matchWrap() = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)

    /**
     * Секция: заголовок с описанием («Label: заголовок + описание» макета — такого компонента в ките нет:
     * заголовок раздела кита и описание 14/20 Text/Hint), строки кита, строки хоста.
     */
    private class SectionView(context: Context) : LinearLayout(context) {
        val label = PersonalizationSectionTitle(context)
        val message = PersonalizationTextView(context)
        val rows = LinearLayout(context)
        val custom = LinearLayout(context)

        init {
            orientation = VERTICAL
            addView(label, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            message.kitText(14, 20)
            message.kitTextColor(R.color.personalization_text_hint)
            addView(message, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = resources.getDimensionPixelSize(R.dimen.personalization_spacing_sm)
            })
            rows.orientation = VERTICAL
            custom.orientation = VERTICAL
            val gap = resources.getDimensionPixelSize(R.dimen.personalization_spacing_md)
            addView(rows, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = gap })
            addView(custom, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }

        fun set(title: CharSequence?, description: CharSequence?) {
            label.text = title
            label.isVisible = !title.isNullOrEmpty()
            message.text = description
            message.isVisible = !description.isNullOrEmpty()
        }
    }

    companion object {
        /** Код экрана для попапов v3 по умолчанию. */
        const val DEFAULT_SCREEN_NAME = "subscriptions"

        const val DEFAULT_ERROR_TEXT = "Something went wrong. Check your connection and try again."
        const val DEFAULT_RETRY_TEXT = "Retry"

        private const val ROW_HEIGHT_DP = 40
    }
}

/**
 * Строка экрана подписок: заголовок, необязательная подпись и переключатель в конце. Нажатие по строке —
 * то же, что по переключателю; для чтеца строка — один переключатель с текстом.
 */
internal class SubscriptionRowView(context: Context) : LinearLayout(context) {

    private val titleView = PersonalizationTextView(context)
    private val captionView = PersonalizationTextView(context)
    internal val toggle = PersonalizationToggle(context)

    var onChange: ((Boolean) -> Unit)? = null

    var isChecked: Boolean
        get() = toggle.isChecked
        set(value) {
            toggle.isChecked = value
        }

    val title: CharSequence? get() = titleView.text

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = kitDp(ROW_HEIGHT_DP)
        val vertical = kitDimen(R.dimen.personalization_spacing_md)
        setPadding(0, vertical / 2, 0, vertical / 2)

        val texts = LinearLayout(context).apply { orientation = VERTICAL }
        titleView.kitText(16, 24)
        titleView.kitTextColor(R.color.personalization_text_primary)
        texts.addView(titleView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        captionView.kitText(14, 20)
        captionView.kitTextColor(R.color.personalization_text_hint)
        captionView.isVisible = false
        texts.addView(captionView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(texts, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))

        toggle.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        toggle.onCheckedChange = { onChange?.invoke(it) }
        addView(toggle, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginStart = kitDimen(R.dimen.personalization_spacing_xl)
        })

        setOnClickListener { toggle.performClick() }
        kitRole(Switch::class.java) { info ->
            info.isCheckable = true
            info.isChecked = toggle.isChecked
        }
    }

    fun set(title: CharSequence?, caption: CharSequence?) {
        titleView.text = title
        captionView.text = caption
        captionView.isVisible = !caption.isNullOrEmpty()
    }

    private companion object {
        const val ROW_HEIGHT_DP = 40
    }
}
