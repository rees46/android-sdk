package com.personalization.ui.widgets

import android.content.Context
import android.text.InputFilter
import android.text.InputType
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import com.personalization.R
import com.personalization.SDK
import com.personalization.ui.PersonalizationTheme
import com.personalization.ui.components.PersonalizationButton
import com.personalization.ui.components.PersonalizationDropdown
import com.personalization.ui.components.PersonalizationInputField
import com.personalization.ui.components.PersonalizationLoader
import com.personalization.ui.components.PersonalizationPageTitle
import com.personalization.ui.components.PersonalizationReviewPhotoViewer
import com.personalization.ui.components.PersonalizationReviewPhotos
import com.personalization.ui.components.PersonalizationReviewStars
import com.personalization.ui.components.PersonalizationReviewedProduct
import com.personalization.ui.components.PersonalizationState
import com.personalization.ui.components.PersonalizationTextView
import com.personalization.ui.components.kitDimen
import com.personalization.ui.components.kitDp
import com.personalization.ui.components.kitLoad
import com.personalization.ui.components.kitText
import com.personalization.ui.components.kitTextColor
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Новый отзыв: форма отзыва на один из товаров, которые его ждут, с переходом между ними.
 *
 * Источник: Figma, страница PersonalAccount — «Reviews / New review» (727:9727, 730:12754). Собран из готовых
 * компонентов кита: заголовок страницы [PersonalizationPageTitle], товар [PersonalizationReviewedProduct], звёзды
 * [PersonalizationReviewStars] MD, выбор «рекомендую / не рекомендую» — поле Select MD с [PersonalizationDropdown], три
 * многострочных поля [PersonalizationInputField] MD, фото [PersonalizationReviewPhotos], кнопка Primary MD «Send
 * review» и «Previous» / «Next» Secondary MD пополам. Поля 16, между частями 16, над «Send review» 32; всё, и кнопки
 * тоже, прокручивается вместе с заголовком.
 *
 * Данные — только от хоста: [items] — товары, которые ждут отзыва; первым открывается [startItemId] или первый из них.
 * Новый список хоста: показанный товар остаётся, если он в нём есть, иначе показывается ближайший к нему. Введённое по
 * каждому товару хранится по его `id`, пока экран жив, — и при переходах «Previous» / «Next»; товар ушёл из списка —
 * его черновик тоже. Пока хост [items] не задал — загрузчик. Список, заданный во время отправки, применяется после
 * ответа.
 *
 * Обязательна только оценка: без неё «Send review» неактивна. По ней — [submit] хоста с формой
 * [PersonalizationReviewForm]. Пока идёт отправка, кнопка с загрузчиком, форма и «Previous» / «Next» неактивны, второго
 * вызова нет.
 * - [PersonalizationReviewSubmitResult.Ok] — товар уходит из формы, показывается следующий (последнего нет —
 *   предыдущий) с начала экрана, тост [sentText] и [onSubmitted]; товаров не осталось — [onFinished], а до закрытия
 *   экрана хостом состояние кита с [doneText].
 * - [PersonalizationReviewSubmitResult.Error] или исключение — тост с сообщением или [errorText], введённое остаётся.
 *
 * Уход с экрана отправку не отменяет. Ответ, пришедший, когда экран снят с окна, ничего не показывает и обработчиков не
 * зовёт, но отправленный товар из формы уходит. В лог SDK попадает только вид ошибки. Другой магазин или инстанс
 * ([shopId], [attach]) начинает форму заново.
 *
 * Фото: блок есть только с [onAddPhotos] — выбор снимков и доступ к ним дело хоста, кит разрешений не просит. Плюс
 * зовёт его с числом свободных мест (из [maxPhotos]), пока он не ответил, второй раз не зовёт, а «Send review» неактивна. Нажатие на фото
 * открывает просмотр [PersonalizationReviewPhotoViewer] с удалением, корзина на плитке удаляет сразу.
 *
 * Поле в фокусе и, если помещается, «Send review» остаются над клавиатурой; её убирают прокрутка пальцем и касание мимо
 * поля. Место под клавиатуру освобождает хост, как на правке профиля.
 *
 * «Назад» заголовка — [onBack] (кнопка только с ним); системное «назад» — хоста. Диалога о неотправленном отзыве нет.
 *
 * [screenName] — код экрана для попапов v3: при каждом показе `sdk.popups.screenOpened(screenName)`; `null` — не
 * сообщать. Инстанс SDK — [shopId] (атрибут `app:shop_id`) или единственный зарегистрированный, только при непустом
 * [screenName]; явный — [attach]. Без инстанса экран работает.
 */
class PersonalizationNewReviewScreen @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    /** Заголовок страницы; прокручивается с экраном. */
    val title = PersonalizationPageTitle(context)

    val advantagesField = PersonalizationInputField(context)
    val disadvantagesField = PersonalizationInputField(context)
    val commentField = PersonalizationInputField(context)

    /** Магазин; `null` — единственный зарегистрированный. Другой магазин начинает форму заново, как другой [attach]. */
    var shopId: String?
        get() = core.shopId
        set(value) {
            if (value == core.shopId) return
            val again = core.shopId != null || core.sdk != null
            core.changeShop(value)
            if (again) startOver()
        }

    /** Код экрана для попапов v3 (`sdk.popups.screenOpened`) при каждом показе; `null` — не сообщать. */
    var screenName: String?
        get() = core.screenName
        set(value) {
            core.screenName = value
        }

    // --- Данные хоста ------------------------------------------------------------------------------

    // Товары формы сейчас: список хоста без отправленных.
    private var shownItems: List<PersonalizationReviewItem> = emptyList()

    // Последний список хоста, как он его дал; null — ещё не давал.
    private var hostItems: List<PersonalizationReviewItem>? = null

    // Список, который пришёл во время отправки: ждёт её ответа.
    private var pendingItems: List<PersonalizationReviewItem>? = null

    // Товар уже показан покупателю: startItemId больше не выбирает.
    private var started = false

    /**
     * Товары, которые ждут отзыва, по порядку показа; повторы `id` убираются. Читается то, что в форме сейчас: без
     * отправленных. Тот же список, заданный ещё раз (хост на Compose задаёт его на каждой рекомпозиции), ничего не
     * меняет. Отправленный товар не возвращает и изменённый список: хост мог собрать его до отправки. Снова он покажется
     * только в форме, начатой заново другим инстансом или [shopId].
     */
    var items: List<PersonalizationReviewItem>
        get() = shownItems
        set(value) {
            if (value == hostItems) return
            hostItems = value.toList()
            if (submitting) pendingItems = hostItems else applyItems(value)
        }

    /** `id` товара, с которого начать; `null` или нет такого — с первого. После первого показа не действует. */
    var startItemId: String? = null
        set(value) {
            field = value
            if (!started && !submitting) applyItems(shownItems)
        }

    /** Сколько фото можно приложить. */
    var maxPhotos: Int = DEFAULT_MAX_PHOTOS
        set(value) {
            field = value
            photosView.maxPhotos = value
            photosHint.text = photosHintText(value)
        }

    // --- Обработчики ---------------------------------------------------------------------------------

    /**
     * Отправка хостом: товар и введённое → [PersonalizationReviewSubmitResult]. Зовётся на главном потоке; сеть хост
     * уводит в свой диспетчер. Исключение — то же, что `Error` с ним в `cause`. `null` — «Send review» неактивна.
     */
    var submit: (suspend (PersonalizationReviewItem, PersonalizationReviewForm) -> PersonalizationReviewSubmitResult)? = null
        set(value) {
            field = value
            render()
        }

    /** Отзыв отправлен (ответ `ok`): товар, которого в форме уже нет, и что отправлено. */
    var onSubmitted: ((PersonalizationReviewItem, PersonalizationReviewForm) -> Unit)? = null

    /** Отправлен отзыв на последний товар: хост закрывает экран. */
    var onFinished: (() -> Unit)? = null

    /**
     * Добавить фото: сколько ещё можно → адреса выбранных (всё, что умеет загрузчик картинок: `https://`, `content://`,
     * `file://`). Пусто — покупатель передумал; лишние отбрасываются; исключение — как пусто. `null` — блока фото нет, и
     * `photos` формы всегда пусты.
     */
    var onAddPhotos: (suspend (remaining: Int) -> List<String>)? = null
        set(value) {
            field = value
            photosView.onAdd = if (value != null) ::addPhotos else null
            render()
        }

    /** «Назад» заголовка; `null` — без кнопки. */
    var onBack: (() -> Unit)? = null
        set(value) {
            field = value
            title.showBack = value != null
        }

    // --- Тексты; локализация за хостом. null и пустая строка — текст по умолчанию -----------------

    var titleText: CharSequence? = DEFAULT_TITLE_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_TITLE_TEXT)
            title.text = field
        }

    /** Подсказка поля выбора, пока ничего не выбрано. */
    var recommendText: CharSequence? = DEFAULT_RECOMMEND_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_RECOMMEND_TEXT)
            recommendField.placeholder = field
        }

    var recommendYesText: CharSequence? = DEFAULT_RECOMMEND_YES_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_RECOMMEND_YES_TEXT)
            renderRecommended()
        }

    var recommendNoText: CharSequence? = DEFAULT_RECOMMEND_NO_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_RECOMMEND_NO_TEXT)
            renderRecommended()
        }

    var advantagesLabelText: CharSequence? = DEFAULT_ADVANTAGES_LABEL_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_ADVANTAGES_LABEL_TEXT)
            advantagesField.label = field
        }

    var disadvantagesLabelText: CharSequence? = DEFAULT_DISADVANTAGES_LABEL_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_DISADVANTAGES_LABEL_TEXT)
            disadvantagesField.label = field
        }

    var commentLabelText: CharSequence? = DEFAULT_COMMENT_LABEL_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_COMMENT_LABEL_TEXT)
            commentField.label = field
        }

    var photosTitleText: CharSequence? = DEFAULT_PHOTOS_TITLE_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_PHOTOS_TITLE_TEXT)
            photosTitle.text = field
        }

    /** Подсказка под [photosTitleText] по числу [maxPhotos]: «Up to 5 photos». */
    var photosHintText: (Int) -> CharSequence = DEFAULT_PHOTOS_HINT_TEXT
        set(value) {
            field = value
            photosHint.text = value(maxPhotos)
        }

    var sendText: CharSequence? = DEFAULT_SEND_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_SEND_TEXT)
            sendButton.text = field
        }

    var previousText: CharSequence? = DEFAULT_PREVIOUS_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_PREVIOUS_TEXT)
            previousButton.text = field
        }

    var nextText: CharSequence? = DEFAULT_NEXT_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_NEXT_TEXT)
            nextButton.text = field
        }

    /** Тост ответа `ok`. */
    var sentText: CharSequence? = DEFAULT_SENT_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_SENT_TEXT)
        }

    /** Тост ответа `error` без своего сообщения. */
    var errorText: CharSequence? = DEFAULT_ERROR_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_ERROR_TEXT)
        }

    /** Состояние «товаров не осталось». */
    var doneText: CharSequence? = DEFAULT_DONE_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_DONE_TEXT)
            doneState.message = field
        }

    // --- Вид ---------------------------------------------------------------------------------------

    /** Загрузчик картинок товара и фото; `null` — Glide из SDK. */
    var imageLoader: ((ImageView, String) -> Unit)? = null
        set(value) {
            field = value
            photosView.imageLoader = value
            renderedItem = null
            renderProduct()
        }

    // --- Вид, внутри -----------------------------------------------------------------------------------

    internal val scroll = DragScrollView(context)
    private val content = LinearLayout(context)
    internal val formView = LinearLayout(context)
    internal val product = PersonalizationReviewedProduct(context)
    internal val stars = PersonalizationReviewStars(context)
    internal val recommendField = PersonalizationInputField(context)
    internal val recommendMenu = PersonalizationDropdown(context)
    internal val photosBlock = LinearLayout(context)
    internal val photosTitle = PersonalizationTextView(context)
    internal val photosHint = PersonalizationTextView(context)
    internal val photosView = PersonalizationReviewPhotos(context)
    internal val sendButton = PersonalizationButton(context)
    internal val sendLoader = PersonalizationLoader(context)

    /** Кнопка отправки с загрузчиком поверх неё. */
    private val sendRow = FrameLayout(context)
    internal val navigation = LinearLayout(context)
    internal val previousButton = PersonalizationButton(context)
    internal val nextButton = PersonalizationButton(context)

    private val status = FrameLayout(context)
    internal val loaderView = PersonalizationLoader(context)
    internal val doneState = PersonalizationState(context)

    /** Открытый просмотр фото. */
    internal var photoViewer: PersonalizationReviewPhotoViewer? = null
        private set

    private val fields = listOf(advantagesField, disadvantagesField, commentField)

    private val core = AuthScreenCore(this, LOG_NAME, goBack = { false }, canGoBack = { false }, onShowing = ::onShowing)

    // --- Состояние ----------------------------------------------------------------------------------

    /** Введённое по товару: поля экрана показывают черновик показанного. */
    private class Draft {
        var rating = 0
        var recommended: Boolean? = null
        var advantages = ""
        var disadvantages = ""
        var comment = ""
        var photos: List<String> = emptyList()
    }

    private val drafts = mutableMapOf<String, Draft>()

    // Отправленные из этой формы: в списках хоста их больше не видно, до [startOver].
    private val sentIds = mutableSetOf<String>()

    /** Показанный товар; `null` — товаров нет. */
    internal var current: PersonalizationReviewItem? = null
        private set

    // Товар, картинка которого уже запрошена.
    private var renderedItem: PersonalizationReviewItem? = null

    internal var submitting = false
        private set

    // Хост выбирает фото: до его ответа второй раз не зовётся, и отзыв не отправляется — фото ещё в пути.
    private var adding = false

    // Поколение формы: ответ хоста, начатый до [startOver], не читается.
    private var epoch = 0

    // Текст в поля ставит сам экран: это не правка покупателя.
    private var writing = false

    /** Где продолжаются обработчики хоста; `null` — главный поток. Тесты подменяют. */
    internal var dispatcher: CoroutineDispatcher? = null
        set(value) {
            field = value
            scope = null
        }

    // Своя, а не общая у экранов входа: уход с экрана отправку не отменяет.
    private var scope: CoroutineScope? = null

    init {
        setBackgroundColor(PersonalizationTheme.color(context, R.color.personalization_background_generic))
        val padding = kitDimen(R.dimen.personalization_spacing_xl)
        core.screenName = DEFAULT_SCREEN_NAME

        title.text = titleText
        title.showBack = false
        title.onBack = { onBack?.invoke() }
        title.setPadding(0, 0, 0, 0)

        content.orientation = LinearLayout.VERTICAL
        content.setPadding(padding, 0, padding, padding)
        content.addView(title, matchWrap())

        formView.orientation = LinearLayout.VERTICAL
        content.addView(formView, matchWrap().apply { topMargin = padding })
        formView.addView(product, matchWrap())

        stars.size = PersonalizationReviewStars.Size.MD
        stars.onChange = { rating -> edit { it.rating = rating } }
        formView.addView(stars, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = padding })

        recommendField.type = PersonalizationInputField.Type.SELECT
        recommendField.size = PersonalizationInputField.Size.MD
        recommendField.placeholder = recommendText
        recommendField.onSelectClick = { pickRecommended() }
        recommendMenu.onSelect = { choice ->
            edit { it.recommended = choice.id == YES }
            renderRecommended()
        }
        formView.addView(recommendField, matchWrap().apply { topMargin = padding })

        setUpField(advantagesField, advantagesLabelText) { draft, text -> draft.advantages = text }
        setUpField(disadvantagesField, disadvantagesLabelText) { draft, text -> draft.disadvantages = text }
        setUpField(commentField, commentLabelText) { draft, text -> draft.comment = text }
        fields.forEach { field -> formView.addView(field, matchWrap().apply { topMargin = padding }) }

        photosBlock.orientation = LinearLayout.VERTICAL
        photosTitle.kitText(16, 20, emphasized = true)
        photosTitle.kitTextColor(R.color.personalization_text_secondary)
        photosTitle.text = photosTitleText
        photosBlock.addView(photosTitle, matchWrap())
        photosHint.kitText(14, 20)
        photosHint.kitTextColor(R.color.personalization_text_hint)
        photosHint.text = photosHintText(maxPhotos)
        photosBlock.addView(photosHint, matchWrap().apply { topMargin = kitDimen(R.dimen.personalization_spacing_sm) })
        photosView.maxPhotos = maxPhotos
        photosView.onPhotoClick = ::showPhotos
        photosView.onRemove = ::removePhoto
        photosBlock.addView(photosView, matchWrap().apply { topMargin = kitDimen(R.dimen.personalization_spacing_md) })
        formView.addView(photosBlock, matchWrap().apply { topMargin = padding })

        // Загрузчик — в кнопке, у её конца, подпись остаётся видна, как у «Save» правки профиля.
        sendButton.size = PersonalizationButton.Size.MD
        sendButton.buttonView = PersonalizationButton.ButtonView.PRIMARY
        sendButton.text = sendText
        sendButton.setOnClickListener { send() }
        sendRow.addView(sendButton, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        val loaderSide = kitDp(SEND_LOADER_DP)
        sendRow.addView(sendLoader, LayoutParams(loaderSide, loaderSide, Gravity.END or Gravity.CENTER_VERTICAL).apply {
            marginEnd = kitDimen(R.dimen.personalization_spacing_lg)
        })
        formView.addView(sendRow, matchWrap().apply { topMargin = padding * 2 })

        navigation.orientation = LinearLayout.HORIZONTAL
        listOf(previousButton, nextButton).forEach { button ->
            button.size = PersonalizationButton.Size.MD
            button.buttonView = PersonalizationButton.ButtonView.SECONDARY
            navigation.addView(button, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        }
        previousButton.text = previousText
        previousButton.iconStart = R.drawable.personalization_ic_arrow_left
        previousButton.setOnClickListener { move(-1) }
        nextButton.text = nextText
        nextButton.iconEnd = R.drawable.personalization_ic_arrow_right
        nextButton.setOnClickListener { move(1) }
        formView.addView(navigation, matchWrap().apply { topMargin = padding })

        // Загрузчик, пока хост не дал товаров, и «всё оценено» — по центру места под заголовком.
        status.addView(loaderView, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        doneState.icon = R.drawable.personalization_ic_star
        doneState.tone = PersonalizationState.Tone.NEUTRAL
        doneState.message = doneText
        status.addView(doneState, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        content.addView(status, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        // Касание мимо полей и прокрутка пальцем убирают клавиатуру; фокус уходит сюда, а не в первое поле.
        content.isFocusable = true
        content.isFocusableInTouchMode = true
        content.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        // Первое касание у фокусируемого только забирает фокус, onClick не зовётся: клавиатуру убирает сам фокус.
        content.isClickable = true
        content.setOnFocusChangeListener { _, focused -> if (focused) hideKeyboard(content) }
        scroll.onDrag = ::dismissKeyboard

        scroll.isFillViewport = true
        scroll.clipToPadding = false
        scroll.addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        // Поле растёт с текстом: за ним прокрутка тоже идёт.
        core.keepInView(scroll, content, followContent = true) {
            fields.firstOrNull { it.findFocus() != null }?.let { it to sendRow }
        }

        attrs?.let {
            val array = context.obtainStyledAttributes(it, R.styleable.PersonalizationNewReviewScreen, defStyleAttr, 0)
            try {
                shopId = array.getString(R.styleable.PersonalizationNewReviewScreen_shop_id)
            } finally {
                array.recycle()
            }
        }
        showCurrent()
    }

    /**
     * Явный инстанс вместо резолва по [shopId] — для кода экрана. Другой инстанс вместо прежнего начинает форму заново:
     * список — последний заданный [items], черновиков нет, ответы, которых ждали от прежнего, ничего не меняют.
     */
    fun attach(sdk: SDK) {
        val again = core.sdk != null && core.sdk !== sdk
        core.attach(sdk)
        if (again) startOver()
    }

    private fun startOver() {
        epoch++
        submitting = false
        adding = false
        pendingItems = null
        drafts.clear()
        sentIds.clear()
        started = false
        current = null
        dismissKeyboard()
        closePopups()
        applyItems(hostItems.orEmpty())
        scroll.scrollTo(0, 0)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        core.attached()
    }

    override fun onDetachedFromWindow() {
        core.detached()
        closePopups()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        core.updateShown()
        // Скрыли, в том числе под другим экраном: меню и просмотр — свои окна, сами они бы остались поверх.
        if (!core.shown) closePopups()
    }

    /** Меню рекомендации и просмотр фото: только над своим товаром и своим экраном, сами потом не открываются. */
    private fun closePopups() {
        recommendMenu.dismiss()
        photoViewer?.dismiss()
    }

    private fun onShowing() {
        if (current != null) started = true
        if (submit == null) SDK.warn("$LOG_NAME: no submit — Send is disabled")
    }

    // --- Товары ---------------------------------------------------------------------------------------

    /** Новый список: показанный товар остаётся или уступает ближайшему, черновики ушедших выбрасываются. */
    private fun applyItems(value: List<PersonalizationReviewItem>) {
        val before = shownItems
        val shown = current
        shownItems = value.distinctBy { it.id }.filterNot { it.id in sentIds }
        val next = if (started && shown != null) {
            val near = before.indexOfFirst { it.id == shown.id }
            // Ближайший по прежнему порядку, из равных — следующий.
            before.withIndex()
                .sortedWith(compareBy({ kotlin.math.abs(it.index - near) }, { -it.index }))
                .firstNotNullOfOrNull { (_, item) -> shownItems.firstOrNull { it.id == item.id } }
                ?: shownItems.getOrNull(near.coerceAtMost(shownItems.lastIndex))
        } else {
            shownItems.firstOrNull { it.id == startItemId } ?: shownItems.firstOrNull()
        }
        drafts.keys.retainAll(shownItems.mapTo(HashSet()) { it.id })
        if (next != null && core.shown) started = true
        show(next)
    }

    private fun move(step: Int) {
        if (submitting) return
        val index = shownItems.indexOfFirst { it.id == current?.id }
        val next = shownItems.getOrNull(index + step) ?: return
        started = true
        dismissKeyboard()
        show(next)
        scroll.scrollTo(0, 0)
    }

    /** Другой товар — его черновик в поля; тот же — только товар и кнопки: набор в полях не прерывается. */
    private fun show(item: PersonalizationReviewItem?) {
        val other = item?.id != current?.id
        current = item
        if (other) {
            closePopups()
            showCurrent()
        } else {
            renderProduct()
            render()
        }
    }

    private fun draftOf(id: String): Draft = drafts.getOrPut(id) { Draft() }

    private val draft: Draft?
        get() = current?.let { draftOf(it.id) }

    /** Правка покупателя в черновик показанного товара. */
    private fun edit(change: (Draft) -> Unit) {
        if (submitting) return
        draft?.let(change)
        render()
    }

    // --- Отправка -------------------------------------------------------------------------------------

    /** «Send review»: один вызов за раз. */
    internal fun send() {
        if (submitting || adding) return
        val handler = submit ?: return
        val item = current ?: return
        val draft = draftOf(item.id)
        if (draft.rating == 0) return
        val form = PersonalizationReviewForm(
            rating = draft.rating,
            recommended = draft.recommended,
            advantages = draft.advantages.trim(),
            disadvantages = draft.disadvantages.trim(),
            comment = draft.comment.trim(),
            photos = if (onAddPhotos != null) draft.photos else emptyList()
        )
        submitting = true
        val epoch = epoch
        dismissKeyboard()
        closePopups()
        render()
        scope().launch {
            val result = try {
                handler(item, form)
            } catch (error: Exception) {
                PersonalizationReviewSubmitResult.Error(cause = error)
            }
            if (epoch != this@PersonalizationNewReviewScreen.epoch) return@launch
            submitting = false
            val pending = pendingItems
            pendingItems = null
            when (result) {
                PersonalizationReviewSubmitResult.Ok -> sent(item, form, pending)
                is PersonalizationReviewSubmitResult.Error -> {
                    if (pending != null) applyItems(pending) else render()
                    if (isAttachedToWindow) fail(result)
                }
            }
        }
    }

    private fun sent(item: PersonalizationReviewItem, form: PersonalizationReviewForm, pending: List<PersonalizationReviewItem>?) {
        val index = shownItems.indexOfFirst { it.id == item.id }
        val left = shownItems.filterNot { it.id == item.id }
        // Следующий встал на место отправленного; последнего не осталось — предыдущий.
        val next = left.getOrNull(index) ?: left.lastOrNull()
        shownItems = left
        sentIds += item.id
        drafts.remove(item.id)
        show(next)
        pending?.let(::applyItems)
        scroll.scrollTo(0, 0)
        // С экрана ушли: показывать и звать уже некого.
        if (!isAttachedToWindow) return
        core.toast(sentText.orDefault(DEFAULT_SENT_TEXT))
        onSubmitted?.invoke(item, form)
        if (shownItems.isEmpty() && isAttachedToWindow) onFinished?.invoke()
    }

    private fun fail(error: PersonalizationReviewSubmitResult.Error) {
        // Только вид ошибки: сообщение хоста или исключения может нести данные покупателя.
        core.warn("the host's submit failed: ${error.cause?.javaClass?.simpleName ?: "an error answer"}")
        core.toast(error.message?.takeIf { it.isNotEmpty() } ?: errorText.orDefault(DEFAULT_ERROR_TEXT))
    }

    /** Главный диспетчер ищется при первом вызове, а не при создании экрана. */
    private fun scope(): CoroutineScope =
        scope ?: CoroutineScope(SupervisorJob() + (dispatcher ?: Dispatchers.Main.immediate)).also { scope = it }

    // --- Рекомендация ---------------------------------------------------------------------------------

    private fun pickRecommended() {
        if (submitting || current == null) return
        dismissKeyboard()
        recommendMenu.show(recommendField)
    }

    private fun renderRecommended() {
        val recommended = draft?.recommended
        val yes = recommendYesText.orDefault(DEFAULT_RECOMMEND_YES_TEXT)
        val no = recommendNoText.orDefault(DEFAULT_RECOMMEND_NO_TEXT)
        recommendMenu.items = listOf(PersonalizationDropdown.Item(YES, yes), PersonalizationDropdown.Item(NO, no))
        recommendMenu.selectedId = recommended?.let { if (it) YES else NO }
        recommendField.text = recommended?.let { if (it) yes else no }
    }

    // --- Фото -----------------------------------------------------------------------------------------

    /** Плюс: выбор хоста; фото идут товару, для которого его начали, хотя бы показан был уже другой. */
    private fun addPhotos() {
        val handler = onAddPhotos ?: return
        val id = current?.id ?: return
        val remaining = maxPhotos - draftOf(id).photos.size
        if (adding || submitting || remaining <= 0) return
        adding = true
        val epoch = epoch
        render()
        scope().launch {
            val picked = try {
                handler(remaining)
            } catch (error: Exception) {
                core.warn("the host's choice of photos failed: ${error.javaClass.simpleName}")
                emptyList()
            }
            if (epoch != this@PersonalizationNewReviewScreen.epoch) return@launch
            adding = false
            render()
            // Товар тем временем ушёл — и его черновик.
            if (shownItems.none { it.id == id }) return@launch
            val draft = draftOf(id)
            draft.photos = draft.photos + picked.take(minOf(remaining, maxPhotos - draft.photos.size).coerceAtLeast(0))
            if (current?.id == id) renderPhotos()
        }
    }

    private fun removePhoto(index: Int) {
        val draft = draft ?: return
        if (submitting || index !in draft.photos.indices) return
        draft.photos = draft.photos.filterIndexed { place, _ -> place != index }
        renderPhotos()
    }

    private fun renderPhotos() {
        val photos = draft?.photos.orEmpty()
        photosView.photos = photos
        // Пустой список закрывает просмотр.
        photoViewer?.photos = photos
    }

    private fun showPhotos(index: Int) {
        if (submitting || photoViewer != null) return
        dismissKeyboard()
        photoViewer = PersonalizationReviewPhotoViewer(context).apply {
            imageLoader = this@PersonalizationNewReviewScreen.imageLoader
            photos = draft?.photos.orEmpty()
            selectedIndex = index
            onRemove = ::removePhoto
            onClose = { photoViewer = null }
            show()
        }
    }

    // --- Поля и раскладка -------------------------------------------------------------------------------

    private fun setUpField(field: PersonalizationInputField, label: CharSequence?, write: (Draft, String) -> Unit) {
        field.type = PersonalizationInputField.Type.INPUT
        field.size = PersonalizationInputField.Size.MD
        field.multiline = true
        field.label = label
        field.editText.setRawInputType(field.editText.inputType or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
        field.editText.filters = field.editText.filters + noEditsWhileSending(field)
        field.editText.doAfterTextChanged { text ->
            if (!writing) draft?.let { write(it, text?.toString().orEmpty()) }
        }
    }

    /**
     * Пока идёт отправка, поле правок не принимает — и того, что клавиатура допишет сама после нажатия: отключённое
     * поле текст клавиатуры ещё берёт. Правка — замена в тексте самого поля.
     */
    private fun noEditsWhileSending(field: PersonalizationInputField) = InputFilter { _, _, _, dest, dstart, dend ->
        if (submitting && !writing && dest === field.editText.text) dest.subSequence(dstart, dend) else null
    }

    /** Фокус поля уходит, а с ним и клавиатура (слушатель фокуса [content]): без фокуса прокрутка к нему не возвращается. */
    private fun dismissKeyboard() {
        if (fields.any { it.findFocus() != null }) content.requestFocus()
    }

    private fun showCurrent() {
        val draft = draft
        writing = true
        try {
            advantagesField.text = draft?.advantages.orEmpty()
            disadvantagesField.text = draft?.disadvantages.orEmpty()
            commentField.text = draft?.comment.orEmpty()
        } finally {
            writing = false
        }
        stars.rating = (draft?.rating ?: 0).toFloat()
        renderRecommended()
        renderPhotos()
        renderProduct()
        render()
    }

    private fun renderProduct() {
        val item = current ?: return
        if (item == renderedItem) return
        // Картинка прежнего товара не остаётся под новым, пока грузится его.
        if (item.id != renderedItem?.id) product.image.imageView.setImageDrawable(null)
        renderedItem = item
        product.name = item.name
        product.brand = item.brand
        product.image.imageView.kitLoad(item.imageUrl, imageLoader)
    }

    private fun render() {
        val item = current
        formView.isVisible = item != null
        status.isVisible = item == null
        loaderView.isVisible = item == null && hostItems == null
        doneState.isVisible = item == null && hostItems != null

        val enabled = !submitting
        stars.isEnabled = enabled
        recommendField.isEnabled = enabled
        fields.forEach { it.isEnabled = enabled }
        photosBlock.isVisible = onAddPhotos != null
        photosView.isEnabled = enabled
        sendButton.isEnabled = enabled && !adding && submit != null && (draft?.rating ?: 0) > 0
        sendLoader.isVisible = submitting

        val index = shownItems.indexOfFirst { it.id == item?.id }
        previousButton.isVisible = index > 0
        nextButton.isVisible = index in 0 until shownItems.lastIndex
        previousButton.isEnabled = enabled
        nextButton.isEnabled = enabled
        navigation.isVisible = previousButton.isVisible || nextButton.isVisible
        val gap = if (previousButton.isVisible) kitDimen(R.dimen.personalization_spacing_lg) else 0
        val params = nextButton.layoutParams as LinearLayout.LayoutParams
        if (params.marginStart != gap) {
            params.marginStart = gap
            nextButton.layoutParams = params
        }
    }

    private fun matchWrap() = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)

    companion object {
        private const val LOG_NAME = "PersonalizationNewReviewScreen"
        private const val YES = "yes"
        private const val NO = "no"

        /** Загрузчик в кнопке MD — в размер её иконки. */
        private const val SEND_LOADER_DP = 24

        /** Код экрана для попапов v3 по умолчанию. */
        const val DEFAULT_SCREEN_NAME = "new_review"

        const val DEFAULT_MAX_PHOTOS = 5

        const val DEFAULT_TITLE_TEXT = "New review"
        const val DEFAULT_RECOMMEND_TEXT = "Would you recommend this product?"
        const val DEFAULT_RECOMMEND_YES_TEXT = "I recommend this product"
        const val DEFAULT_RECOMMEND_NO_TEXT = "I do not recommend this product"
        const val DEFAULT_ADVANTAGES_LABEL_TEXT = "Advantages"
        const val DEFAULT_DISADVANTAGES_LABEL_TEXT = "Disadvantages"
        const val DEFAULT_COMMENT_LABEL_TEXT = "Comment"
        const val DEFAULT_PHOTOS_TITLE_TEXT = "Product photos"
        const val DEFAULT_SEND_TEXT = "Send review"
        const val DEFAULT_PREVIOUS_TEXT = "Previous"
        const val DEFAULT_NEXT_TEXT = "Next"
        const val DEFAULT_SENT_TEXT = "Thank you! Your review has been sent."
        const val DEFAULT_ERROR_TEXT = "Could not send the review. Try again."
        const val DEFAULT_DONE_TEXT = "You have reviewed everything."

        /** Подсказка о фото по умолчанию: «Up to 5 photos». */
        @JvmField
        val DEFAULT_PHOTOS_HINT_TEXT: (Int) -> CharSequence = { count -> if (count == 1) "Up to 1 photo" else "Up to $count photos" }
    }
}
