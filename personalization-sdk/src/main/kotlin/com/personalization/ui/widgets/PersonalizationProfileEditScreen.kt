package com.personalization.ui.widgets

import android.content.Context
import android.os.Build
import android.text.InputFilter
import android.text.InputType
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import com.personalization.R
import com.personalization.SDK
import com.personalization.ui.PersonalizationTheme
import com.personalization.ui.components.PersonalizationAvatar
import com.personalization.ui.components.PersonalizationButton
import com.personalization.ui.components.PersonalizationInputField
import com.personalization.ui.components.PersonalizationLoader
import com.personalization.ui.components.PersonalizationPageTitle
import com.personalization.ui.components.kitDimen
import com.personalization.ui.components.kitIcon
import kotlinx.coroutines.CoroutineDispatcher

/**
 * Профиль покупателя на экране [PersonalizationProfileEditScreen]: имя, фамилия, телефон и e-mail; пусто — пустая
 * строка. На экран его даёт хост ([PersonalizationProfileEditScreen.profile]); в сохранение и `onSaved` экран отдаёт
 * введённое без пробелов по краям, а телефон, которого покупатель не менял, — таким, каким его дал хост (не в виде
 * `formatPhone`).
 */
data class PersonalizationProfileForm @JvmOverloads constructor(
    val firstName: String = "",
    val lastName: String = "",
    val phone: String = "",
    val email: String = ""
)

/**
 * Ответ сохранения профиля хостом ([PersonalizationProfileEditScreen.save]).
 *
 * - [Ok] — сохранено: тост `savedText` «Changes saved», введённое становится исходным, `onSaved`.
 * - [Error] — не сохранено: тост с [Error.message] (без него — `errorText` экрана), поля остаются как ввёл
 *   покупатель. [Error.cause] — исключение, если обработчик его бросил.
 */
sealed class PersonalizationProfileSaveResult {
    object Ok : PersonalizationProfileSaveResult()
    data class Error @JvmOverloads constructor(
        val message: CharSequence? = null,
        val cause: Throwable? = null
    ) : PersonalizationProfileSaveResult()
}

/**
 * Персональные данные: правка профиля покупателя.
 *
 * Источник: Figma, страница PersonalAccount — «Profile edit» (670:19919). Собран из готовых компонентов кита: заголовок
 * страницы [PersonalizationPageTitle] со стрелкой «назад», аватар [PersonalizationAvatar] LG 80 по центру, поля
 * [PersonalizationInputField] MD с подписью (68 вместе с ней), кнопка [PersonalizationButton] Secondary MD 40 «Confirm
 * e-mail» во всю ширину и закреплённая внизу панель 80 с кнопкой Primary LG 48 «Save» (поля панели 16). Поля экрана 16,
 * аватар в 16 под заголовком, дальше всё через 16; заголовок прокручивается с экраном, панель остаётся над
 * клавиатурой. Пароля и «Изменить пароль» из макета нет: вход в ките только по коду из SMS.
 *
 * Поля: [firstNameLabelText] «First name» (обязательное — [emptyFirstNameText]), [lastNameLabelText] «Last name»,
 * [phoneLabelText] «Phone», [emailLabelText] «E-mail». Телефон и e-mail не обязательны: пустые годятся. Непустой
 * телефон проверяет [validatePhone] хоста (без неё годится любой), непустой e-mail — как `x@y.z` ([invalidEmailText]).
 * Ошибки — под полями, как у регистрации, снимаются правкой поля; фокус — в первое поле с ошибкой. Клавиша «Next»
 * ведёт First name → Last name → Phone → E-mail, «Done» у e-mail только закрывает клавиатуру.
 *
 * Данные — только от хоста: имя и телефон сервер без секрета не отдаёт, поэтому экран ничего не грузит.
 * - [profile] — исходные данные ([PersonalizationProfileForm]); новое значение всегда заменяет поля и сбрасывает
 *   правки и ошибки покупателя (это явное действие хоста). Телефон в поле — в виде [formatPhone], если она есть.
 * - [phoneVerified], [emailVerified] — подтверждены ли телефон и e-mail. Галочка-розетка `check-rosette-fill`
 *   Semantic/Success справа в поле — только у подтверждённого и не изменённого значения: изменили — галочки нет,
 *   вернули как было — она снова есть.
 * - Инициалы аватара — по правилу карточки профиля ([PersonalizationAccountScreen.initialsOf]) из имени и фамилии
 *   в полях, по мере ввода; картинку хост может положить сам в `avatar.imageView`.
 *
 * «Confirm e-mail» — только с [onConfirmEmail], непустым годным e-mail и пока он не подтверждён (или изменён):
 * подтверждать e-mail — действие хоста, API для этого у REES46 нет.
 *
 * «Save» активна, только когда что-то изменено и есть [save]. По ней — проверка полей; с ошибками ничего не уходит.
 * Пока идёт сохранение, кнопка с загрузчиком, поля и «Confirm e-mail» неактивны и поля правок не принимают (и
 * дописанного клавиатурой после нажатия), второго вызова нет. Ответ
 * [PersonalizationProfileSaveResult.Ok] — тост [savedText], сохранённое становится исходным (кнопка снова неактивна;
 * изменённые телефон и e-mail уже не подтверждены — подтверждённые хост ставит в [onSaved]), затем [onSaved] с
 * формой. [PersonalizationProfileSaveResult.Error] — тост с сообщением или [errorText], поля как ввёл покупатель.
 * Ответ, пришедший после ухода с экрана (экран снят с окна), не читается. Новый [profile], заданный хостом, пока шло
 * сохранение, остаётся: ответ `ok` тогда не меняет поля, а только показывает тост и зовёт [onSaved]. Зовётся тот
 * [onSaved], что задан на момент ответа. В лог SDK уходит только вид ошибки, без сообщения: оно может нести телефон
 * или e-mail.
 *
 * Телефон, который покупатель ввёл заново в другом виде (тот же номер после нормализации хоста), экран считает
 * изменённым и отдаёт в [save] как введён: нормализует и сравнивает его хост.
 *
 * «Назад» заголовка — [onBack] (кнопка только с ним); системное «назад» — хоста. Диалога о несохранённых правках нет.
 *
 * [screenName] — код экрана для попапов v3: при каждом показе `sdk.popups.screenOpened(screenName)`; `null` — не
 * сообщать. Инстанс SDK — [shopId] (атрибут `app:shop_id`) или единственный зарегистрированный, только при непустом
 * [screenName]; явный — [attach]. Без инстанса экран работает.
 */
class PersonalizationProfileEditScreen @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    /** Заголовок страницы; прокручивается с экраном. */
    val title = PersonalizationPageTitle(context)

    /** Аватар LG: инициалы ставит экран, картинку хост может положить в `avatar.imageView`. */
    val avatar = PersonalizationAvatar(context)

    val firstNameField = PersonalizationInputField(context)
    val lastNameField = PersonalizationInputField(context)
    val phoneField = PersonalizationInputField(context)
    val emailField = PersonalizationInputField(context)

    /** Магазин; `null` — единственный зарегистрированный. Менять до показа. */
    var shopId: String?
        get() = core.shopId
        set(value) {
            core.shopId = value
        }

    /** Код экрана для попапов v3 (`sdk.popups.screenOpened`) при каждом показе; `null` — не сообщать. */
    var screenName: String?
        get() = core.screenName
        set(value) {
            core.screenName = value
        }

    // --- Данные хоста ------------------------------------------------------------------------------

    private var data: PersonalizationProfileForm? = null

    // Поколение данных хоста: ответ сохранения, пока хост задал новые, полей не меняет.
    private var dataGeneration = 0

    // Сколько раз хост ставил отметки подтверждения: отметка, заданная во время сохранения, сильнее того, что экран
    // поставил бы после ok (хост подтвердил новый номер или e-mail). То же значение ещё раз — тоже задана.
    private var phoneMarks = 0
    private var emailMarks = 0

    // Текст телефона, который экран сам поставил в поле: пока в поле он, телефон не изменён.
    private var phoneShown = ""

    /**
     * Исходные данные: новое значение заменяет поля и сбрасывает правки и ошибки; `null` — пустые поля. После
     * сохранения — то, что сохранено.
     */
    var profile: PersonalizationProfileForm?
        get() = data
        set(value) {
            data = value
            dataGeneration++
            showData()
        }

    /**
     * Телефон подтверждён: галочка в поле, пока телефон не изменён. Сохранённый новый телефон — уже нет, если хост во
     * время сохранения не задал отметку сам. Только отметка: поля, правки, ошибки и исходные данные остаются.
     */
    var phoneVerified: Boolean = false
        set(value) {
            field = value
            phoneMarks++
            render()
        }

    /** E-mail подтверждён: галочка в поле и нет «Confirm e-mail», пока e-mail не изменён. */
    var emailVerified: Boolean = false
        set(value) {
            field = value
            emailMarks++
            render()
        }

    /**
     * Проверка непустого телефона хостом: текст ошибки или `null`, если номер годится. Без неё годится любой. Получает
     * тот телефон, что уйдёт в [save]: не изменённый покупателем — как его дал хост, не текст [formatPhone].
     */
    var validatePhone: ((String) -> CharSequence?)? = null

    /**
     * Телефон из [profile] в поле — как его покажет хост («+7 (123) 123-45-67»); `null` — как дан. Только для показа:
     * изменён ли телефон, экран решает по тексту, который сам поставил в поле, и по телефону хоста как он дан, а в
     * [save] и [validatePhone] не изменённый телефон уходит как его дал хост. Заданная позже данных, переписывает
     * поле, если покупатель телефон не менял; другие правки остаются.
     */
    var formatPhone: ((String) -> CharSequence)? = null
        set(value) {
            val unchanged = !phoneChanged()
            field = value
            if (unchanged) showPhone(base.phone)
            render()
        }

    // --- Обработчики ---------------------------------------------------------------------------------

    /**
     * Сохранение хостом: введённая форма → [PersonalizationProfileSaveResult]. Зовётся на главном потоке; сеть хост
     * уводит в свой диспетчер. Исключение — то же, что `Error` с ним в `cause`. `null` — «Save» неактивна.
     */
    var save: (suspend (PersonalizationProfileForm) -> PersonalizationProfileSaveResult)? = null
        set(value) {
            field = value
            render()
        }

    /** Профиль сохранён (ответ `ok`): форма, которая теперь исходная. */
    var onSaved: ((PersonalizationProfileForm) -> Unit)? = null

    /** «Confirm e-mail» с e-mail из поля; `null` — кнопки нет. */
    var onConfirmEmail: ((email: String) -> Unit)? = null
        set(value) {
            field = value
            render()
        }

    /** «Назад» заголовка; `null` — без кнопки. */
    var onBack: (() -> Unit)? = null
        set(value) {
            field = value
            render()
        }

    // --- Тексты; локализация за хостом. null и пустая строка — текст по умолчанию -----------------

    var titleText: CharSequence? = DEFAULT_TITLE_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_TITLE_TEXT)
            title.text = field
        }

    var firstNameLabelText: CharSequence? = DEFAULT_FIRST_NAME_LABEL_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_FIRST_NAME_LABEL_TEXT)
            firstNameField.label = field
        }

    var lastNameLabelText: CharSequence? = DEFAULT_LAST_NAME_LABEL_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_LAST_NAME_LABEL_TEXT)
            lastNameField.label = field
        }

    var phoneLabelText: CharSequence? = DEFAULT_PHONE_LABEL_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_PHONE_LABEL_TEXT)
            phoneField.label = field
        }

    var emailLabelText: CharSequence? = DEFAULT_EMAIL_LABEL_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_EMAIL_LABEL_TEXT)
            emailField.label = field
        }

    var confirmEmailText: CharSequence? = DEFAULT_CONFIRM_EMAIL_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_CONFIRM_EMAIL_TEXT)
            confirmEmailButton.text = field
        }

    var saveText: CharSequence? = DEFAULT_SAVE_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_SAVE_TEXT)
            saveButton.text = field
        }

    /** Ошибка пустого имени. */
    var emptyFirstNameText: CharSequence? = DEFAULT_EMPTY_FIRST_NAME_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_EMPTY_FIRST_NAME_TEXT)
        }

    var invalidEmailText: CharSequence? = DEFAULT_INVALID_EMAIL_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_INVALID_EMAIL_TEXT)
        }

    /** Тост ответа `ok`. */
    var savedText: CharSequence? = DEFAULT_SAVED_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_SAVED_TEXT)
        }

    /** Тост ответа `error` без своего сообщения. */
    var errorText: CharSequence? = DEFAULT_ERROR_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_ERROR_TEXT)
        }

    // --- Вид, внутри -----------------------------------------------------------------------------------

    private val scroll = ScrollView(context)
    private val content = LinearLayout(context)
    internal val confirmEmailButton = PersonalizationButton(context)

    /** Закреплённая панель внизу с «Save». */
    internal val panel = FrameLayout(context)
    internal val saveButton = PersonalizationButton(context)
    internal val saveLoader = PersonalizationLoader(context)

    private val fields = listOf(firstNameField, lastNameField, phoneField, emailField)

    private val core = AuthScreenCore(this, LOG_NAME, goBack = { false }, canGoBack = { false }, onShowing = ::onShowing)

    internal var dispatcher: CoroutineDispatcher?
        get() = core.dispatcher
        set(value) {
            core.dispatcher = value
        }

    internal var saving = false
        private set

    // Текст в поля ставит сам экран: правка проходит и во время сохранения.
    private var writing = false

    init {
        val background = PersonalizationTheme.color(context, R.color.personalization_background_generic)
        setBackgroundColor(background)
        val padding = kitDimen(R.dimen.personalization_spacing_xl)
        core.screenName = DEFAULT_SCREEN_NAME

        title.text = titleText
        title.onBack = { onBack?.invoke() }
        title.setPadding(0, 0, 0, 0)

        content.orientation = LinearLayout.VERTICAL
        content.setPadding(padding, 0, padding, padding)
        content.addView(title, matchWrap())

        avatar.size = PersonalizationAvatar.Size.LG
        avatar.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        content.addCentered(avatar, padding)

        // Имя и фамилия — без автозамены: клавиатура не правит их сама, и при уходе фокуса тоже.
        val name = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PERSON_NAME or InputType.TYPE_TEXT_FLAG_CAP_WORDS or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        setUpField(firstNameField, firstNameLabelText, name, EditorInfo.IME_ACTION_NEXT)
        setUpField(lastNameField, lastNameLabelText, name, EditorInfo.IME_ACTION_NEXT)
        setUpField(phoneField, phoneLabelText, InputType.TYPE_CLASS_PHONE, EditorInfo.IME_ACTION_NEXT)
        setUpField(emailField, emailLabelText, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, EditorInfo.IME_ACTION_DONE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            firstNameField.editText.setAutofillHints(AUTOFILL_GIVEN_NAME)
            lastNameField.editText.setAutofillHints(AUTOFILL_FAMILY_NAME)
            phoneField.editText.setAutofillHints(View.AUTOFILL_HINT_PHONE)
            emailField.editText.setAutofillHints(View.AUTOFILL_HINT_EMAIL_ADDRESS)
        }
        // «Next» — в следующее поле; «Done» у e-mail — только убрать клавиатуру: сохраняет кнопка.
        firstNameField.editText.onImeAction(EditorInfo.IME_ACTION_NEXT) { lastNameField.editText.requestFocus() }
        lastNameField.editText.onImeAction(EditorInfo.IME_ACTION_NEXT) { phoneField.editText.requestFocus() }
        phoneField.editText.onImeAction(EditorInfo.IME_ACTION_NEXT) { emailField.editText.requestFocus() }
        emailField.editText.onImeAction(EditorInfo.IME_ACTION_DONE) { hideKeyboard(emailField.editText) }
        listOf(phoneField, emailField).forEach { field ->
            field.statusIcon.kitIcon(R.drawable.personalization_ic_check_rosette_fill, VERIFIED_ICON_COLOR)
            field.statusIcon.contentDescription = resources.getString(R.string.personalization_ui_verified)
            // Галочка — часть поля: нажатие на неё, как на поле, ставит в него фокус и поднимает клавиатуру.
            field.statusIcon.setOnClickListener { if (field.isEnabled) showKeyboard(field.editText) }
        }
        fields.forEach { field -> content.addView(field, matchWrap().apply { topMargin = padding }) }

        confirmEmailButton.size = PersonalizationButton.Size.MD
        confirmEmailButton.buttonView = PersonalizationButton.ButtonView.SECONDARY
        confirmEmailButton.text = confirmEmailText
        confirmEmailButton.setOnClickListener { confirmEmail() }
        content.addView(confirmEmailButton, matchWrap().apply { topMargin = padding })

        scroll.isFillViewport = true
        scroll.clipToPadding = false
        scroll.addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // Панель 80: кнопка 48 с полями 16; загрузчик — в кнопке, у её конца, подпись остаётся видна.
        panel.setPadding(padding, padding, padding, padding)
        panel.setBackgroundColor(background)
        saveButton.size = PersonalizationButton.Size.LG
        saveButton.buttonView = PersonalizationButton.ButtonView.PRIMARY
        saveButton.text = saveText
        saveButton.setOnClickListener { saveChanges() }
        panel.addView(saveButton, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        saveLoader.isVisible = false
        panel.addView(saveLoader, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.END or Gravity.CENTER_VERTICAL).apply {
            marginEnd = padding
        })

        // Прокрутка над панелью, а не под ней: поле в фокусе прокрутка показывает над панелью и клавиатурой.
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(scroll, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
            addView(panel, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        // Панель закреплена, запаса под полем нет: прокрутка идёт и за ростом содержимого — ошибка под полем в фокусе
        // и появившаяся при вводе «Confirm e-mail» видны над панелью и клавиатурой.
        core.keepInView(scroll, content, followContent = true) {
            fields.firstOrNull { it.findFocus() != null }?.let { field ->
                // Под e-mail — «Confirm e-mail»: над клавиатурой видны оба.
                field to (if (field === emailField && confirmEmailButton.isVisible) confirmEmailButton else field)
            }
        }

        attrs?.let {
            val array = context.obtainStyledAttributes(it, R.styleable.PersonalizationProfileEditScreen, defStyleAttr, 0)
            try {
                shopId = array.getString(R.styleable.PersonalizationProfileEditScreen_shop_id)
            } finally {
                array.recycle()
            }
        }
        showData()
    }

    /** Явный инстанс вместо резолва по [shopId] — только для кода экрана. */
    fun attach(sdk: SDK) = core.attach(sdk)

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        core.attached()
    }

    override fun onDetachedFromWindow() {
        core.detached()
        // Ответ в пути отброшен: ни загрузчика, ни неактивных полей.
        saving = false
        render()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        core.updateShown()
    }

    /** Изменено ли что-нибудь относительно исходных данных. */
    internal val hasChanges: Boolean
        get() = changed(firstNameField, base.firstName) || changed(lastNameField, base.lastName) ||
            phoneChanged() || changed(emailField, base.email)

    /** «Save»: проверка полей и сохранение хостом. */
    internal fun saveChanges() {
        if (saving || !hasChanges) return
        val handler = save ?: return
        val form = currentForm()
        val errors = listOf(
            firstNameField to (if (form.firstName.isEmpty()) emptyFirstNameText else null),
            // Проверяется тот телефон, что уйдёт в save: не изменённый — как его дал хост.
            phoneField to (if (form.phone.isEmpty()) null else validatePhone?.invoke(form.phone)),
            emailField to (if (form.email.isNotEmpty() && !PersonalizationRegistrationScreen.isEmail(form.email)) invalidEmailText else null)
        )
        errors.forEach { (field, error) -> if (error != null) showError(field, error) }
        errors.firstOrNull { it.second != null }?.let { (field, _) ->
            field.editText.requestFocus()
            // Поле могло быть в фокусе и с ошибкой, а покупатель его прокрутил: показать его всегда.
            core.revealFocused()
            return
        }
        val generation = dataGeneration
        val marks = phoneMarks to emailMarks
        saving = true
        render()
        core.launch<PersonalizationProfileSaveResult>(
            { handler(form) },
            failed = { error -> PersonalizationProfileSaveResult.Error(cause = error) }
        ) { result ->
            saving = false
            when (result) {
                PersonalizationProfileSaveResult.Ok -> saved(form, generation, marks)
                is PersonalizationProfileSaveResult.Error -> {
                    render()
                    fail(result)
                }
            }
        }
    }

    /** «Confirm e-mail»: e-mail из поля хосту. */
    internal fun confirmEmail() {
        val email = textOf(emailField)
        if (saving || email.isEmpty() || !PersonalizationRegistrationScreen.isEmail(email)) return
        onConfirmEmail?.invoke(email)
    }

    private val base: PersonalizationProfileForm
        get() = data ?: EMPTY

    /** Форма из полей: без пробелов по краям; телефон, которого не меняли, — как его дал хост. */
    private fun currentForm() = PersonalizationProfileForm(
        firstName = textOf(firstNameField),
        lastName = textOf(lastNameField),
        phone = if (phoneChanged()) textOf(phoneField) else base.phone.trim(),
        email = textOf(emailField)
    )

    /** Сохранено: форма — исходная (если хост тем временем не дал новых данных), тост и [onSaved]. */
    private fun saved(form: PersonalizationProfileForm, generation: Int, marks: Pair<Int, Int>) {
        if (generation == dataGeneration) {
            val previous = base
            // Подтверждён был прежний телефон или e-mail, а не новый — если хост за время сохранения не задал отметку сам.
            if (form.phone != previous.phone.trim() && phoneMarks == marks.first) phoneVerified = false
            if (form.email != previous.email.trim() && emailMarks == marks.second) emailVerified = false
            data = form
            setField(firstNameField, form.firstName)
            setField(lastNameField, form.lastName)
            showPhone(form.phone)
            setField(emailField, form.email)
        }
        render()
        core.toast(savedText.orDefault(DEFAULT_SAVED_TEXT))
        onSaved?.invoke(form)
    }

    private fun fail(error: PersonalizationProfileSaveResult.Error) {
        // Только вид ошибки: сообщение хоста или исключения может нести телефон или e-mail покупателя.
        core.warn("the host's save failed: ${error.cause?.javaClass?.simpleName ?: "an error answer"}")
        core.toast(error.message?.takeIf { it.isNotEmpty() } ?: errorText.orDefault(DEFAULT_ERROR_TEXT))
    }

    private fun onShowing() {
        if (save == null) SDK.warn("$LOG_NAME: no save — Save is disabled")
    }

    /** Данные хоста в поля: правки и ошибки покупателя уходят. */
    private fun showData() {
        val form = base
        setField(firstNameField, form.firstName)
        setField(lastNameField, form.lastName)
        showPhone(form.phone)
        setField(emailField, form.email)
        fields.forEach(::clearError)
        render()
    }

    /** Текст в поле, если он другой; курсор поля в фокусе — в конец. */
    private fun setField(field: PersonalizationInputField, value: String) {
        val text = value.trim()
        if (field.text?.toString() == text) return
        writing = true
        try {
            field.text = text
        } finally {
            writing = false
        }
        if (field.editText.hasFocus()) field.editText.setSelection(field.editText.length())
    }

    /** Телефон хоста в поле — в виде [formatPhone]. */
    private fun showPhone(phone: String) {
        setField(phoneField, shownPhone(phone))
        phoneShown = textOf(phoneField)
    }

    private fun shownPhone(phone: String): String {
        val raw = phone.trim()
        if (raw.isEmpty()) return ""
        return formatPhone?.invoke(raw)?.toString()?.trim() ?: raw
    }

    /**
     * Телефон изменён: в поле не то, что поставил экран, и не телефон хоста как дан. [formatPhone] здесь не зовётся:
     * её другой ответ при следующем вызове правкой не считается.
     */
    private fun phoneChanged(): Boolean {
        val typed = textOf(phoneField)
        return typed != phoneShown && typed != base.phone.trim()
    }

    private fun changed(field: PersonalizationInputField, initial: String) = textOf(field) != initial.trim()

    private fun textOf(field: PersonalizationInputField) = field.text?.toString()?.trim().orEmpty()

    private fun setUpField(field: PersonalizationInputField, label: CharSequence?, inputType: Int, action: Int) {
        field.type = PersonalizationInputField.Type.INPUT
        field.size = PersonalizationInputField.Size.MD
        field.label = label
        field.editText.inputType = inputType
        field.editText.imeOptions = action
        field.editText.filters = field.editText.filters + noEditsWhileSaving(field)
        field.editText.doAfterTextChanged {
            clearError(field)
            render()
        }
    }

    /**
     * Пока идёт сохранение, поле правок не принимает — ни набранного, ни того, что клавиатура допишет сама после
     * нажатия (автозамена при уходе фокуса): отключённое поле текст клавиатуры ещё берёт. Правка — замена в тексте
     * самого поля; `setText` кода хоста сюда не относится.
     */
    private fun noEditsWhileSaving(field: PersonalizationInputField) = InputFilter { _, _, _, dest, dstart, dend ->
        if (saving && !writing && dest === field.editText.text) dest.subSequence(dstart, dend) else null
    }

    private fun showError(field: PersonalizationInputField, error: CharSequence) {
        field.danger = true
        field.message = error
    }

    private fun clearError(field: PersonalizationInputField) {
        if (!field.danger && field.message == null) return
        field.danger = false
        field.message = null
    }

    private fun render() {
        title.showBack = onBack != null
        val enabled = !saving
        fields.forEach { it.isEnabled = enabled }
        val phone = textOf(phoneField)
        phoneField.statusIcon.isVisible = phoneVerified && phone.isNotEmpty() && !phoneChanged()
        val email = textOf(emailField)
        val emailKept = !changed(emailField, base.email)
        emailField.statusIcon.isVisible = emailVerified && email.isNotEmpty() && emailKept
        confirmEmailButton.isVisible = onConfirmEmail != null && email.isNotEmpty() &&
            PersonalizationRegistrationScreen.isEmail(email) && !(emailVerified && emailKept)
        confirmEmailButton.isEnabled = enabled
        saveButton.isEnabled = save != null && enabled && hasChanges
        saveLoader.isVisible = saving
        val initials = PersonalizationAccountScreen.initialsOf("${textOf(firstNameField)} ${textOf(lastNameField)}")
        if (avatar.initials?.toString() != initials) avatar.initials = initials
    }

    private fun matchWrap() = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)

    companion object {
        private const val LOG_NAME = "PersonalizationProfileEditScreen"

        /** Код экрана для попапов v3 по умолчанию. */
        const val DEFAULT_SCREEN_NAME = "profile"

        const val DEFAULT_TITLE_TEXT = "Personal info"
        const val DEFAULT_FIRST_NAME_LABEL_TEXT = "First name"
        const val DEFAULT_LAST_NAME_LABEL_TEXT = "Last name"
        const val DEFAULT_PHONE_LABEL_TEXT = "Phone"
        const val DEFAULT_EMAIL_LABEL_TEXT = "E-mail"
        const val DEFAULT_CONFIRM_EMAIL_TEXT = "Confirm e-mail"
        const val DEFAULT_SAVE_TEXT = "Save"
        const val DEFAULT_EMPTY_FIRST_NAME_TEXT = PersonalizationRegistrationScreen.DEFAULT_EMPTY_NAME_TEXT
        const val DEFAULT_INVALID_EMAIL_TEXT = PersonalizationRegistrationScreen.DEFAULT_INVALID_EMAIL_TEXT
        const val DEFAULT_SAVED_TEXT = "Changes saved"
        const val DEFAULT_ERROR_TEXT = "Could not save the changes. Try again."

        private val EMPTY = PersonalizationProfileForm()

        /** Цвет галочки подтверждённого телефона и e-mail: Semantic/Success, как у `check-rosette` шага кода. */
        private val VERIFIED_ICON_COLOR = AUTH_ICON_COLOR

        // Подсказки автозаполнения имени и фамилии (androidx.autofill HintConstants), без зависимости от неё.
        private const val AUTOFILL_GIVEN_NAME = "personGivenName"
        private const val AUTOFILL_FAMILY_NAME = "personFamilyName"
    }
}
