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
import com.personalization.ui.components.PersonalizationAvatar
import com.personalization.ui.components.PersonalizationButton
import com.personalization.ui.components.PersonalizationEmptyState
import com.personalization.ui.components.PersonalizationLoader
import com.personalization.ui.components.PersonalizationMessageGroup
import com.personalization.ui.components.PersonalizationPageTitle
import com.personalization.ui.components.PersonalizationState
import com.personalization.ui.components.PersonalizationToast
import com.personalization.ui.components.kitDimen
import com.personalization.ui.components.kitGaps
import com.personalization.ui.components.kitLoad
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Группа сообщений для экранов сообщений кита ([PersonalizationMessagesScreen], [PersonalizationMessageGroupScreen]).
 * Все тексты — готовые строки хоста: время кит не форматирует.
 *
 * - [id] — для колбэков; по нему экран ленты понимает, что группа другая.
 * - [details] — о чём группа, [time] — когда последнее сообщение; [unreadCount] — бейдж, 0 — без него.
 * - Аватар: [imageUrl] — картинка, пока её нет — [initials] (`null` — первая буква [title]) на подложке [avatarView].
 */
data class PersonalizationInboxGroup @JvmOverloads constructor(
    val id: String,
    val title: CharSequence,
    val details: CharSequence? = null,
    val time: CharSequence? = null,
    val unreadCount: Int = 0,
    val initials: CharSequence? = null,
    val imageUrl: String? = null,
    val avatarView: PersonalizationAvatar.AvatarView = PersonalizationAvatar.AvatarView.NEUTRAL
)

/** Аватар группы: картинка, а до неё — буквы на подложке; без картинки прежняя убирается. */
internal fun PersonalizationAvatar.set(group: PersonalizationInboxGroup?, imageLoader: ((ImageView, String) -> Unit)?) {
    avatarView = group?.avatarView ?: PersonalizationAvatar.AvatarView.NEUTRAL
    initials = group?.let { it.initials?.takeIf(CharSequence::isNotEmpty) ?: firstLetter(it.title) }
    val url = group?.imageUrl?.takeIf { it.isNotEmpty() }
    // Прежнюю картинку Glide убирает сам и отменяет её загрузку; его метка на view — адрес. Без неё убирать нечего.
    if (url == null && imageView.tag != null) SearchImages.load(imageView, null)
    imageView.setImageDrawable(null)
    if (url != null) imageView.kitLoad(url, imageLoader)
}

/** Первая буква названия, заглавная: целый символ, а не половина суррогатной пары. */
private fun firstLetter(title: CharSequence): String {
    val text = title.toString().trim()
    return if (text.isEmpty()) "" else text.substring(0, text.offsetByCodePoints(0, 1)).uppercase()
}

/**
 * Сообщения магазина покупателю: список групп — «Заказы», «Акции» — с последним временем и числом непрочитанных.
 *
 * Источник: Figma, страница PersonalAccount — «Messages» (651:8258). Собран из готовых компонентов кита: заголовок
 * страницы [PersonalizationPageTitle] с кнопкой [readAllText] (Ghost MD, иконка), карточки
 * [PersonalizationMessageGroup], состояние [PersonalizationState], загрузчик [PersonalizationLoader], тост
 * [PersonalizationToast]. Поля 16, под заголовком 16, между карточками 8. Заголовок прокручивается вместе с экраном.
 * Низ от нижней системной панели отодвигает хост, как у других экранов кабинета.
 *
 * Данные — только от хоста: история рассылок (`GET /notifications`) требует секрет магазина, а кит его не хранит и
 * не шлёт. [loader] — загрузчик хоста; экран зовёт его при **каждом** показе (приходят новые сообщения). Пока идёт
 * первая загрузка — загрузчик по центру; её ошибка — текст [errorText] с кнопкой [retryText] и [onError]; показ после
 * такой ошибки, как и [retryText], — снова загрузчик, пока идёт загрузка. Повторная загрузка списка не прячет, её сбой
 * только зовёт [onError]. Пока загрузка в пути, новая не начинается. Без [loader] — загрузчик, а не «сообщений нет».
 * Порядок групп — как отдал хост. Групп нет — состояние кита: иконка и [emptyText].
 *
 * Нажатие на группу — [onGroupClick] (например, открыть [PersonalizationMessageGroupScreen]). Кнопка «прочитать всё»
 * есть, только когда задан [onReadAll] и есть непрочитанные; что было после нажатия — там же.
 *
 * [screenName] — код экрана для попапов v3: при каждом показе экрана (прикреплён к окну и виден — пришёл из-под
 * другого экрана, вкладка снова выбрана) — `sdk.popups.screenOpened(screenName)`. `null` — экран о себе не
 * сообщает. Инстанс SDK экрану нужен только для этого: [shopId] (атрибут `app:shop_id`) или единственный
 * зарегистрированный, через [Rees46.awaitInstance] при показе и только при непустом [screenName]; явный — через
 * [attach]. Без инстанса экран работает и ничего не сообщает.
 */
class PersonalizationMessagesScreen @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    /** Заголовок страницы: «назад» (только с [onBack]), [titleText] и «прочитать всё»; прокручивается с экраном. */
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
     * Загрузчик групп хоста — например, его бэкенд. Зовётся при каждом показе экрана, по [retryText] и после удачного
     * [onReadAll]; исключение — ошибка загрузки. Начинается на главном потоке: сеть и разбор хост уводит в свой
     * диспетчер. Экран, снятый с окна, загрузку отменяет.
     *
     * Заданный на показанном экране, где ничего не загружено и загрузка не идёт, загружает сразу. Иначе новый
     * загрузчик зовёт следующий показ (или [reload]), поэтому хост может задавать его заново при каждой привязке.
     * `null` — загружать нечего: загруженный список остаётся, а пока ничего не загружено — загрузчик кита.
     */
    var loader: (suspend () -> List<PersonalizationInboxGroup>)? = null
        set(value) {
            if (field === value) return
            field = value
            if (shown && loaded == null && !loading) reload() else render()
        }

    /** Группы последней удачной загрузки, по порядку хоста; до неё — пусто. */
    val groups: List<PersonalizationInboxGroup>
        get() = loaded.orEmpty()

    // --- Тексты; локализация за хостом. null и пустая строка — текст по умолчанию -----------------

    var titleText: CharSequence? = DEFAULT_TITLE_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_TITLE_TEXT)
            title.text = field
        }

    /** Подпись кнопки «прочитать всё» для чтеца экрана. */
    var readAllText: CharSequence? = DEFAULT_READ_ALL_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_READ_ALL_TEXT)
            readAllButton.contentDescription = field
        }

    /** Тост, когда [onReadAll] не удался. */
    var readAllErrorText: CharSequence? = DEFAULT_READ_ALL_ERROR_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_READ_ALL_ERROR_TEXT)
        }

    /** Текст состояния «сообщений нет». */
    var emptyText: CharSequence? = DEFAULT_EMPTY_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_EMPTY_TEXT)
            emptyState.message = field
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

    /** Загрузчик картинок аватаров; `null` — Glide из SDK. */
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

    /** Нажатие на группу; `null` — карточки не нажимаются. */
    var onGroupClick: ((PersonalizationInboxGroup) -> Unit)? = null
        set(value) {
            field = value
            rebuildCards()
        }

    /**
     * «Прочитать всё»: хост отмечает все сообщения прочитанными; исключение — не удалось. `null` — без кнопки, и пока
     * непрочитанных нет — тоже. Пока идёт, кнопка неактивна и второй раз не зовётся. Удалось — бейджи сразу гаснут и
     * группы загружаются заново (загрузка, начатая раньше, отбрасывается: в ней прежние числа); нет — тост
     * [readAllErrorText] и [onError], бейджи остаются. Экран, который ушёл, ответа не показывает, а сам вызов не
     * отменяет.
     */
    var onReadAll: (suspend () -> Unit)? = null
        set(value) {
            field = value
            render()
        }

    /** Ошибка: исключение [loader] (показанный список остаётся) или [onReadAll]. */
    var onError: ((Throwable) -> Unit)? = null

    // --- Вид, внутри -----------------------------------------------------------------------------------

    private val scroll = ScrollView(context)
    private val content = LinearLayout(context)

    internal val readAllButton = PersonalizationButton(context)
    internal val cards = LinearLayout(context)
    internal val status = FrameLayout(context)
    internal val loaderView = PersonalizationLoader(context)
    internal val errorView = LinearLayout(context)
    private val errorState = PersonalizationEmptyState(context)
    internal val retryButton = PersonalizationButton(context)
    internal val emptyState = PersonalizationState(context)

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

    // Группы последней удачной загрузки; null — удачной ещё не было.
    private var loaded: List<PersonalizationInboxGroup>? = null
    internal var loading = false
        private set

    // Идёт onReadAll: до его конца второй не начинается, и когда экран ушёл и вернулся.
    private var readingAll = false

    // Последняя загрузка упала, а показать нечего: экран ошибки.
    private var failed = false

    // Ключ собранных карточек: тот же — карточки не пересобираются и не перезапрашивают картинки.
    private var cardsKey: Any? = null

    private var sdk: SDK? = null
    private var instanceHandle: Cancellable? = null

    // Виден ли экран сейчас: каждый переход в «виден» — один показ.
    private var shown = false
    private var showing = 0
    private var reported = false

    init {
        setBackgroundColor(PersonalizationTheme.color(context, R.color.personalization_background_generic))
        val padding = kitDimen(R.dimen.personalization_spacing_xl)

        readAllButton.size = PersonalizationButton.Size.MD
        readAllButton.buttonView = PersonalizationButton.ButtonView.GHOST
        readAllButton.iconStart = R.drawable.personalization_ic_message_left_check
        readAllButton.contentDescription = readAllText
        readAllButton.setOnClickListener { readAll() }

        title.text = titleText
        title.showBack = false
        title.onBack = { onBack?.invoke() }
        title.setPadding(0, 0, 0, 0)

        content.orientation = LinearLayout.VERTICAL
        content.setPadding(padding, 0, padding, padding)
        // Тени карточек уходят в поля.
        content.clipToPadding = false
        content.clipChildren = false
        content.addView(title, matchWrap())

        cards.orientation = LinearLayout.VERTICAL
        cards.clipChildren = false
        content.addView(cards, matchWrap().apply { topMargin = padding })

        // Загрузчик, ошибка и «сообщений нет» — по центру места под заголовком.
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
        emptyState.icon = R.drawable.personalization_ic_message_center
        emptyState.tone = PersonalizationState.Tone.NEUTRAL
        status.addView(emptyState, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        content.addView(status, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        scroll.isFillViewport = true
        scroll.clipToPadding = false
        scroll.addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        attrs?.let {
            val array = context.obtainStyledAttributes(it, R.styleable.PersonalizationMessagesScreen, defStyleAttr, 0)
            try {
                shopId = array.getString(R.styleable.PersonalizationMessagesScreen_shop_id)
            } finally {
                array.recycle()
            }
        }
        errorState.text = errorText
        retryButton.text = retryText
        emptyState.message = emptyText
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
     * Загрузить группы сейчас — то же, что [retryText] на ошибке; хосту — например, когда пришёл пуш. Пока загрузка в
     * пути, новая не начинается.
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
                "PersonalizationMessagesScreen: cannot resolve an SDK for shopId=$shopId — " +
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
        showing++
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
            if (loaded == null) SDK.warn("PersonalizationMessagesScreen: no loader — the screen has no messages to show")
            render()
            return
        }
        if (loading) return
        loading = true
        val seq = ++loadSeq
        render()
        job = scope().launch {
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

    /** Главный диспетчер ищется при первой загрузке, а не при создании экрана. */
    private fun scope(): CoroutineScope =
        scope ?: CoroutineScope(SupervisorJob() + (dispatcher ?: Dispatchers.Main.immediate)).also { scope = it }

    private fun onLoaded(groups: List<PersonalizationInboxGroup>) {
        loaded = groups.toList()
        failed = false
        render()
    }

    private fun onFailed(error: Throwable) {
        SDK.warn("PersonalizationMessagesScreen: the messages did not load: ${error.message}")
        // Показанный список остаётся; экран ошибки — только когда показывать нечего.
        if (loaded == null) failed = true
        render()
        onError?.invoke(error)
    }

    /** «Прочитать всё»: один вызов за раз; его ответ показывает только тот показ экрана, в котором нажали. */
    private fun readAll() {
        val handler = onReadAll ?: return
        if (readingAll) return
        readingAll = true
        val pressedIn = showing
        render()
        scope().launch {
            val error = try {
                handler()
                null
            } catch (error: Exception) {
                error
            }
            readingAll = false
            when {
                // Экран уходил: его числа — дело загрузки показа. Если она началась до ответа, её числа прежние.
                !shown || showing != pressedIn -> if (shown && error == null) refresh() else render()
                error == null -> {
                    loaded = loaded?.map { it.copy(unreadCount = 0) }
                    refresh()
                }
                else -> {
                    SDK.warn("PersonalizationMessagesScreen: the messages were not marked as read: ${error.message}")
                    render()
                    readAllErrorText?.let { PersonalizationToast.show(this@PersonalizationMessagesScreen, it, PersonalizationToast.Position.TOP) }
                    onError?.invoke(error)
                }
            }
        }
    }

    /** Загрузить заново, даже если загрузка в пути: она начата до прочтения, и числа в ней прежние. */
    private fun refresh() {
        stopLoading()
        load()
    }

    // --- Раскладка ------------------------------------------------------------------------------

    private fun render() {
        val groups = loaded
        cards.isVisible = !groups.isNullOrEmpty()
        renderCards(groups.orEmpty())

        val readAll = onReadAll != null && groups.orEmpty().any { it.unreadCount > 0 }
        if (readAll != (readAllButton.parent != null)) {
            if (readAll) title.setActions(readAllButton) else title.setActions()
        }
        readAllButton.isEnabled = !readingAll

        // Ничего не загружено (и без загрузчика тоже) — загрузчик: «сообщений нет» говорит только ответ загрузчика.
        loaderView.isVisible = groups == null && !failed
        errorView.isVisible = groups == null && failed
        retryButton.isEnabled = !loading
        emptyState.isVisible = groups != null && groups.isEmpty()
        status.isVisible = !cards.isVisible
    }

    private fun renderCards(groups: List<PersonalizationInboxGroup>) {
        val key = listOf(groups, onGroupClick != null, imageLoader)
        if (key == cardsKey) return
        cardsKey = key
        cards.removeAllViews()
        groups.forEach { group -> cards.addView(card(group), matchWrap()) }
        cards.kitGaps(kitDimen(R.dimen.personalization_spacing_md))
    }

    private fun rebuildCards() {
        cardsKey = null
        render()
    }

    private fun card(group: PersonalizationInboxGroup) = PersonalizationMessageGroup(context).apply {
        avatar.set(group, imageLoader)
        title = group.title
        details = group.details
        time = group.time
        unreadCount = group.unreadCount
        onClick = if (onGroupClick != null) { { onGroupClick?.invoke(group) } } else null
    }

    private fun matchWrap() = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)

    companion object {
        /** Код экрана для попапов v3 по умолчанию. */
        const val DEFAULT_SCREEN_NAME = "messages"

        const val DEFAULT_TITLE_TEXT = "Messages"
        const val DEFAULT_READ_ALL_TEXT = "Mark all as read"
        const val DEFAULT_READ_ALL_ERROR_TEXT = "Could not mark the messages as read. Try again."
        const val DEFAULT_EMPTY_TEXT = "You have no messages yet."
        const val DEFAULT_ERROR_TEXT = "Could not load the messages."
        const val DEFAULT_RETRY_TEXT = "Retry"
    }
}
