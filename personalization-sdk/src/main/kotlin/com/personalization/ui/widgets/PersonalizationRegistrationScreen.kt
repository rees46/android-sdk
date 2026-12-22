package com.personalization.ui.widgets

import android.content.Context
import android.os.Build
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
import com.personalization.ui.components.PersonalizationButton
import com.personalization.ui.components.PersonalizationCheckbox
import com.personalization.ui.components.PersonalizationCheckboxWithLabel
import com.personalization.ui.components.PersonalizationCodeField
import com.personalization.ui.components.PersonalizationInputField
import com.personalization.ui.components.PersonalizationLoader
import com.personalization.ui.components.PersonalizationPageTitle
import com.personalization.ui.components.PersonalizationState
import com.personalization.ui.components.kitDimen
import kotlinx.coroutines.CoroutineDispatcher

/**
 * Регистрация по телефону и коду из SMS: анкета, код, успех.
 *
 * Источник: Figma, страница PersonalAccount — «Registration / Form» (651:8252), «Registration / Form error»
 * (665:15879), шаг кода «Registration» (678:20330), «Submit code» (678:20467), «Code error» (678:20547), «Code fill»
 * (679:23558) и «Registration / Success» (730:12511). Собран из готовых компонентов кита: заголовок страницы
 * [PersonalizationPageTitle], поля [PersonalizationInputField] LG, чекбоксы [PersonalizationCheckboxWithLabel],
 * кнопка [PersonalizationButton] Primary LG, поле кода [PersonalizationCodeField], состояние [PersonalizationState],
 * загрузчик [PersonalizationLoader]. Поля 16, между полями 16, заголовок прокручивается с экраном.
 *
 * Шаги ([step]):
 * 1. **Анкета** ([Step.FORM]): поля [nameLabelText] «Name», [phoneLabelText] «Phone», [emailLabelText] «E-mail»;
 *    чекбоксы [consentText] (обязательный) и [newsletterText] (по желанию); кнопка [signUpText] «Sign up» —
 *    активна, только когда согласие отмечено. По кнопке — проверка: пустое имя — [emptyNameText]; телефон —
 *    [validatePhone] хоста или «пусто / не пусто» ([emptyPhoneText]); e-mail не обязателен, а введённый проверяется
 *    как `x@y.z` ([invalidEmailText]). Ошибки — под полями (Danger и сообщение, «Form error»), снимаются правкой
 *    поля; фокус — в первое поле с ошибкой. Затем `sendCode(phone, REGISTRATION)`. Клавиша «Next» клавиатуры
 *    ведёт Name → Phone → E-mail, «Done» у E-mail только закрывает клавиатуру: согласие ниже полей.
 * 2. **Код** ([Step.CODE]) — как у [PersonalizationLoginScreen]; `checkCode(phone, code, REGISTRATION, form)` получает
 *    анкету ([PersonalizationRegistrationForm]: имя, телефон, e-mail или `null`, согласие на рассылки). Код из SMS,
 *    прочитанный хостом, — [fillCode]: как ввод.
 * 3. **Успех** ([Step.SUCCESS]): иконка `check-rosette` 80 в Semantic/Success, [successText] «You are registered» и кнопка
 *    [continueText] «Continue» → [onRegistered] с той же анкетой, один раз: повторное «Continue» и системное
 *    «назад» после него ничего не делают. В макете на успехе только иконка; текст и кнопка — наши: без кнопки с
 *    экрана не уйти.
 *
 * Тексты чекбоксов заменяемые; ссылкой текст согласия чекбокс кита сделать не умеет, поэтому обработчика ссылки
 * нет. «Назад» заголовка и системное «назад» на шаге кода возвращают к анкете (она остаётся как была); на анкете
 * «назад» заголовка — [onBack] (только с ним), системное — хоста; на успехе «назад» заголовка нет, а системное — то же,
 * что «Continue» ([onRegistered] с анкетой): покупатель уже зарегистрирован, и уход назад не должен его потерять.
 *
 * Коды — только от хоста ([source]), кит не зовёт сервер REES46 и ничего не хранит; что делать с анкетой (вступление
 * в программу, профиль), решает хост. Без источника поля есть, кнопки неактивны, в лог — предупреждение при каждом
 * показе. Ответ `error` — тост с сообщением (без него — [errorText]) и [onError]. Клавиатура и [screenName] — как у
 * [PersonalizationLoginScreen].
 */
class PersonalizationRegistrationScreen @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    /** Шаг экрана. */
    enum class Step { FORM, CODE, SUCCESS }

    /** Заголовок страницы; прокручивается с экраном. */
    val title = PersonalizationPageTitle(context)

    val nameField = PersonalizationInputField(context)
    val phoneField = PersonalizationInputField(context)
    val emailField = PersonalizationInputField(context)

    /**
     * Обязательное согласие на обработку данных. Галочка, поставленная или снятая хостом (`checkState`), сразу
     * включает или выключает «Sign up»; `onCheckedChange` экран не занимает.
     */
    val consentCheckbox = PersonalizationCheckboxWithLabel(context)

    /** Согласие на рассылки, по желанию. */
    val newsletterCheckbox = PersonalizationCheckboxWithLabel(context)

    /**
     * Поле кода шага «код». Код, поставленный в него хостом (`code`), — то же, что ввод; лучше [fillCode]. Его
     * `onChange` / `onComplete` экран не занимает.
     */
    val codeField: PersonalizationCodeField
        get() = codeStep.codeField

    /** Шаг «успех»: иконка, текст и кнопка — для тонкой настройки хостом. */
    val successState = PersonalizationState(context)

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

    /** Источник кодов хоста; `null` — кнопки неактивны. */
    var source: PersonalizationAuthSource? = null
        set(value) {
            field = value
            render()
        }

    /** Проверка телефона хостом: текст ошибки или `null`, если номер годится. Без неё годится любой непустой. */
    var validatePhone: ((String) -> CharSequence?)? = null

    /** Телефон на шаге кода — как его покажет хост; `null` — как ввёл покупатель. */
    var formatPhone: ((String) -> CharSequence)? = null

    /** Текущий шаг. */
    var step: Step = Step.FORM
        private set

    /** Анкета, по которой ушёл код; до «Sign up» — `null`. */
    var form: PersonalizationRegistrationForm? = null
        private set

    // --- Тексты; локализация за хостом. null и пустая строка — текст по умолчанию -----------------

    var titleText: CharSequence? = DEFAULT_TITLE_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_TITLE_TEXT)
            title.text = field
        }

    var nameLabelText: CharSequence? = DEFAULT_NAME_LABEL_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_NAME_LABEL_TEXT)
            nameField.label = field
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

    /** Текст обязательного согласия. */
    var consentText: CharSequence? = DEFAULT_CONSENT_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_CONSENT_TEXT)
            consentCheckbox.text = field
        }

    /** Текст согласия на рассылки. */
    var newsletterText: CharSequence? = DEFAULT_NEWSLETTER_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_NEWSLETTER_TEXT)
            newsletterCheckbox.text = field
        }

    var signUpText: CharSequence? = DEFAULT_SIGN_UP_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_SIGN_UP_TEXT)
            signUpButton.text = field
        }

    var emptyNameText: CharSequence? = DEFAULT_EMPTY_NAME_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_EMPTY_NAME_TEXT)
        }

    /** Ошибка пустого телефона, когда нет [validatePhone]. */
    var emptyPhoneText: CharSequence? = DEFAULT_EMPTY_PHONE_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_EMPTY_PHONE_TEXT)
        }

    var invalidEmailText: CharSequence? = DEFAULT_INVALID_EMAIL_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_INVALID_EMAIL_TEXT)
        }

    /** Текст над полем кода по телефону в виде [formatPhone]. */
    var codeSentText: (CharSequence) -> CharSequence
        get() = codeStep.sentText
        set(value) {
            codeStep.sentText = value
        }

    var confirmText: CharSequence? = DEFAULT_CONFIRM_TEXT
        set(value) {
            val text = value.orDefault(DEFAULT_CONFIRM_TEXT)
            field = text
            codeStep.confirmText = text
        }

    /** Таймер повтора по числу секунд: «Resend code in 29 s». */
    var resendInText: (Int) -> CharSequence
        get() = codeStep.resendInText
        set(value) {
            codeStep.resendInText = value
        }

    var resendText: CharSequence? = DEFAULT_RESEND_TEXT
        set(value) {
            val text = value.orDefault(DEFAULT_RESEND_TEXT)
            field = text
            codeStep.resendText = text
        }

    /** Ошибка поля кода по ответу `wrongCode`. */
    var wrongCodeText: CharSequence? = DEFAULT_WRONG_CODE_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_WRONG_CODE_TEXT)
            codeField.errorText = field
        }

    var successText: CharSequence? = DEFAULT_SUCCESS_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_SUCCESS_TEXT)
            successState.title = field
        }

    var continueText: CharSequence? = DEFAULT_CONTINUE_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_CONTINUE_TEXT)
            successState.actionText = field
        }

    /** Сообщение ответа `error` без своего текста. */
    var errorText: CharSequence? = DEFAULT_ERROR_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_ERROR_TEXT)
        }

    /** Подпись мелким текстом под формой на шагах анкеты и кода (условия, подсказка); `null` — без неё. */
    var noteText: CharSequence? = null
        set(value) {
            field = value
            render()
        }

    // --- Обработчики ---------------------------------------------------------------------------------

    /** «Назад» заголовка на шаге анкеты; `null` — без кнопки. */
    var onBack: (() -> Unit)? = null
        set(value) {
            field = value
            render()
        }

    /**
     * «Continue» на шаге успеха (и системное «назад» там же): анкета, по которой покупатель зарегистрирован. Один раз
     * на регистрацию.
     */
    var onRegistered: ((PersonalizationRegistrationForm) -> Unit)? = null
        set(value) {
            field = value
            core.updateBack()
        }

    /** Ответ `error` источника (или его исключение) на любом шаге. */
    var onError: ((PersonalizationAuthResult.Error) -> Unit)? = null

    // --- Вид, внутри -----------------------------------------------------------------------------------

    private val scroll = ScrollView(context)
    private val content = LinearLayout(context)
    internal val formStep = LinearLayout(context)
    internal val signUpButton = PersonalizationButton(context)
    internal val signUpLoader = PersonalizationLoader(context)
    internal val noteView = noteView(context)

    private val core = AuthScreenCore(
        this,
        LOG_NAME,
        goBack = ::back,
        canGoBack = { step == Step.CODE || (step == Step.SUCCESS && form != null && onRegistered != null) },
        onShowing = ::onShowing
    )
    internal val codeStep = AuthCodeStep(context, core)

    internal var dispatcher: CoroutineDispatcher?
        get() = core.dispatcher
        set(value) {
            core.dispatcher = value
        }

    internal var sending = false
        private set

    // «Continue» уже отдал анкету: второй раз не отдаёт.
    private var handedOver = false

    init {
        setBackgroundColor(PersonalizationTheme.color(context, R.color.personalization_background_generic))
        val padding = kitDimen(R.dimen.personalization_spacing_xl)
        core.screenName = DEFAULT_SCREEN_NAME

        title.text = titleText
        title.onBack = { if (step == Step.CODE) back() else onBack?.invoke() }
        title.setPadding(0, 0, 0, 0)

        content.orientation = LinearLayout.VERTICAL
        content.setPadding(padding, 0, padding, padding)
        content.addView(title, matchWrap())

        formStep.orientation = LinearLayout.VERTICAL
        setUpField(
            nameField, nameLabelText,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PERSON_NAME or InputType.TYPE_TEXT_FLAG_CAP_WORDS, EditorInfo.IME_ACTION_NEXT
        )
        setUpField(phoneField, phoneLabelText, InputType.TYPE_CLASS_PHONE, EditorInfo.IME_ACTION_NEXT)
        setUpField(emailField, emailLabelText, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, EditorInfo.IME_ACTION_DONE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nameField.editText.setAutofillHints(View.AUTOFILL_HINT_NAME)
            phoneField.editText.setAutofillHints(View.AUTOFILL_HINT_PHONE)
            emailField.editText.setAutofillHints(View.AUTOFILL_HINT_EMAIL_ADDRESS)
        }
        // «Next» — в следующее поле анкеты; «Done» у E-mail — только убрать клавиатуру: до «Sign up» ещё согласие.
        nameField.editText.onImeAction(EditorInfo.IME_ACTION_NEXT) { phoneField.editText.requestFocus() }
        phoneField.editText.onImeAction(EditorInfo.IME_ACTION_NEXT) { emailField.editText.requestFocus() }
        emailField.editText.onImeAction(EditorInfo.IME_ACTION_DONE) { hideKeyboard(emailField.editText) }
        formStep.addView(nameField, matchWrap().apply { topMargin = padding })
        formStep.addView(phoneField, matchWrap().apply { topMargin = padding })
        formStep.addView(emailField, matchWrap().apply { topMargin = padding })

        consentCheckbox.text = consentText
        // Галочку ставит и покупатель, и хост кодом: «Sign up» следует за ней всегда; onCheckedChange — хосту.
        consentCheckbox.onStateChanged = { render() }
        formStep.addView(consentCheckbox, matchWrap().apply { topMargin = kitDimen(R.dimen.personalization_spacing_xl3) })
        newsletterCheckbox.text = newsletterText
        formStep.addView(newsletterCheckbox, matchWrap().apply { topMargin = kitDimen(R.dimen.personalization_spacing_lg) })

        val signUpFrame = FrameLayout(context)
        signUpButton.size = PersonalizationButton.Size.LG
        signUpButton.buttonView = PersonalizationButton.ButtonView.PRIMARY
        signUpButton.text = signUpText
        signUpButton.setOnClickListener { signUp() }
        signUpFrame.addView(signUpButton, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        signUpLoader.isVisible = false
        signUpFrame.addView(signUpLoader, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.END or Gravity.CENTER_VERTICAL).apply {
            marginEnd = padding
        })
        formStep.addView(signUpFrame, matchWrap().apply { topMargin = kitDimen(R.dimen.personalization_spacing_xl3) })
        content.addView(formStep, matchWrap())

        codeStep.source = { source }
        codeStep.onOk = ::succeed
        codeStep.onFailure = ::fail
        codeField.errorText = wrongCodeText
        // Иконка шага — в 16 под заголовком.
        content.addView(codeStep, matchWrap().apply { topMargin = padding })

        successState.icon = R.drawable.personalization_ic_check_rosette
        successState.iconColor = AUTH_ICON_COLOR
        successState.title = successText
        successState.actionText = continueText
        successState.onAction = ::continueRegistered
        content.addView(successState, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        content.addView(noteView, matchWrap().apply { topMargin = padding })

        scroll.isFillViewport = true
        scroll.clipToPadding = false
        scroll.addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        core.keepInView(scroll, content) {
            when (step) {
                Step.FORM -> listOf(nameField, phoneField, emailField).firstOrNull { it.findFocus() != null }?.let { it to signUpFrame }
                Step.CODE -> codeField to codeStep.confirmButton
                Step.SUCCESS -> null
            }
        }

        attrs?.let {
            val array = context.obtainStyledAttributes(it, R.styleable.PersonalizationRegistrationScreen, defStyleAttr, 0)
            try {
                shopId = array.getString(R.styleable.PersonalizationRegistrationScreen_shop_id)
            } finally {
                array.recycle()
            }
        }
        render()
    }

    /** Явный инстанс вместо резолва по [shopId] — только для кода экрана. */
    fun attach(sdk: SDK) = core.attach(sdk)

    /**
     * Код из SMS, который прочитал хост (SMS Retriever, SMS User Consent), — как ввод покупателя: цифры по ячейкам,
     * полный код уходит на проверку. Только на шаге кода и пока поле активно; текст SMS годится — берутся цифры.
     */
    fun fillCode(code: CharSequence) {
        if (step == Step.CODE) codeStep.fill(code)
    }

    /**
     * Шаг назад: с кода — к анкете (она как была, ответы в пути отбрасываются); на успехе — «Continue»
     * ([onRegistered] с анкетой; без обработчика — `false`; после «Continue» — `true` без второго вызова).
     * `false` на анкете: уходить с экрана решает хост.
     */
    fun back(): Boolean {
        if (step == Step.SUCCESS) return continueRegistered()
        if (step != Step.CODE) return false
        core.cancelRequests()
        codeStep.stop()
        step = Step.FORM
        render()
        return true
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        core.attached()
    }

    override fun onDetachedFromWindow() {
        core.detached()
        // Ответы в пути отброшены: ни загрузчиков, ни неактивных полей.
        sending = false
        codeStep.requestsDropped()
        render()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        core.updateShown()
    }

    /** «Sign up»: проверка анкеты и `sendCode`. */
    internal fun signUp() {
        if (step != Step.FORM || sending || !consented) return
        val name = nameField.text?.toString()?.trim().orEmpty()
        val phone = phoneField.text?.toString()?.trim().orEmpty()
        val email = emailField.text?.toString()?.trim().orEmpty()
        val errors = listOf(
            nameField to (if (name.isEmpty()) emptyNameText else null),
            phoneField to phoneError(phone),
            emailField to (if (email.isNotEmpty() && !isEmail(email)) invalidEmailText else null)
        )
        errors.forEach { (field, error) -> if (error != null) showError(field, error) }
        errors.firstOrNull { it.second != null }?.let { (field, _) ->
            field.editText.requestFocus()
            return
        }
        val source = source ?: return
        val form = PersonalizationRegistrationForm(name, phone, email.takeIf { it.isNotEmpty() }, newsletterCheckbox.checkState == PersonalizationCheckbox.CheckState.CHECKED)
        sending = true
        render()
        core.request({ source.sendCode(phone, PersonalizationAuthPurpose.REGISTRATION) }) { result ->
            sending = false
            if (result == PersonalizationAuthResult.Ok) {
                this.form = form
                step = Step.CODE
                render()
                codeStep.start(phone, formatPhone?.invoke(phone) ?: phone, PersonalizationAuthPurpose.REGISTRATION, form)
            } else {
                render()
                fail(result as? PersonalizationAuthResult.Error ?: PersonalizationAuthResult.Error())
            }
        }
    }

    private val consented: Boolean
        get() = consentCheckbox.checkState == PersonalizationCheckbox.CheckState.CHECKED

    private fun setUpField(field: PersonalizationInputField, label: CharSequence?, inputType: Int, action: Int) {
        field.type = PersonalizationInputField.Type.INPUT
        field.label = label
        field.editText.inputType = inputType
        field.editText.imeOptions = action
        field.editText.doAfterTextChanged { clearError(field) }
    }

    private fun phoneError(raw: String): CharSequence? {
        val validate = validatePhone ?: return if (raw.isEmpty()) emptyPhoneText else null
        return validate(raw)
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

    /** «Continue»: анкета хосту, один раз. `false` — некому отдать. */
    private fun continueRegistered(): Boolean {
        val form = form ?: return false
        val handler = onRegistered ?: return false
        if (handedOver) return true
        handedOver = true
        handler(form)
        return true
    }

    private fun succeed() {
        handedOver = false
        step = Step.SUCCESS
        // Клавиатура уходит с полем кода: на успехе вводить нечего.
        codeField.editText.clearFocus()
        render()
    }

    private fun onShowing() {
        if (source == null) SDK.warn("$LOG_NAME: no source — the screen sends no codes, its buttons are disabled")
        codeStep.shown()
    }

    private fun fail(error: PersonalizationAuthResult.Error) {
        core.warn("the source failed: ${error.message ?: error.cause?.message}")
        core.toast(error.message?.takeIf { it.isNotEmpty() } ?: errorText.orDefault(DEFAULT_ERROR_TEXT))
        onError?.invoke(error)
    }

    private fun render() {
        formStep.isVisible = step == Step.FORM
        codeStep.isVisible = step == Step.CODE
        successState.isVisible = step == Step.SUCCESS
        title.showBack = when (step) {
            Step.FORM -> onBack != null
            Step.CODE -> true
            Step.SUCCESS -> false
        }
        listOf(nameField, phoneField, emailField).forEach { it.isEnabled = !sending }
        consentCheckbox.isEnabled = !sending
        newsletterCheckbox.isEnabled = !sending
        signUpButton.isEnabled = source != null && consented && !sending
        signUpLoader.isVisible = sending
        noteView.text = noteText
        noteView.isVisible = step != Step.SUCCESS && !noteText.isNullOrEmpty()
        codeStep.render()
        core.updateBack()
    }

    private fun matchWrap() = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)

    companion object {
        private const val LOG_NAME = "PersonalizationRegistrationScreen"

        /** Код экрана для попапов v3 по умолчанию. */
        const val DEFAULT_SCREEN_NAME = "registration"

        const val DEFAULT_TITLE_TEXT = "Sign up"
        const val DEFAULT_NAME_LABEL_TEXT = "Name"
        const val DEFAULT_PHONE_LABEL_TEXT = "Phone"
        const val DEFAULT_EMAIL_LABEL_TEXT = "E-mail"
        const val DEFAULT_CONSENT_TEXT = "I agree to the processing of personal data"
        const val DEFAULT_NEWSLETTER_TEXT = "I want to receive news and offers"
        const val DEFAULT_SIGN_UP_TEXT = "Sign up"
        const val DEFAULT_EMPTY_NAME_TEXT = "Enter your name"
        const val DEFAULT_EMPTY_PHONE_TEXT = "Enter your phone number"
        const val DEFAULT_INVALID_EMAIL_TEXT = "Enter a valid e-mail"
        const val DEFAULT_CONFIRM_TEXT = "Confirm"
        const val DEFAULT_RESEND_TEXT = "Send the code again"
        const val DEFAULT_WRONG_CODE_TEXT = PersonalizationCodeField.DEFAULT_ERROR_TEXT
        const val DEFAULT_SUCCESS_TEXT = "You are registered"
        const val DEFAULT_CONTINUE_TEXT = "Continue"
        const val DEFAULT_ERROR_TEXT = "Something went wrong. Try again."

        /** Простая проверка e-mail: `x@y.z` без пробелов. */
        private val EMAIL = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")

        /** Годится ли [email] — простая проверка `x@y.z`. */
        @JvmStatic
        fun isEmail(email: CharSequence): Boolean = EMAIL.matches(email)
    }
}
