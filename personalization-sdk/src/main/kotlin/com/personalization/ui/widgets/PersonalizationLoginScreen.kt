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
import com.personalization.ui.components.PersonalizationCodeField
import com.personalization.ui.components.PersonalizationInputField
import com.personalization.ui.components.PersonalizationLink
import com.personalization.ui.components.PersonalizationLoader
import com.personalization.ui.components.PersonalizationPageTitle
import com.personalization.ui.components.kitDimen
import com.personalization.ui.components.kitRole
import kotlinx.coroutines.CoroutineDispatcher

/**
 * Вход по телефону и коду из SMS — как в приложении лояльности: паролей нет.
 *
 * Источник: Figma, страница PersonalAccount — «Login / Form» (651:8250), «Form fill» (679:23466) и шаг кода
 * «Registration» (678:20330), «Submit code» (678:20467), «Code error» (678:20547), «Code fill» (679:23558). Собран
 * из готовых компонентов кита: заголовок страницы [PersonalizationPageTitle], поле [PersonalizationInputField] LG,
 * кнопка [PersonalizationButton] Primary LG, ссылка [PersonalizationLink], поле кода [PersonalizationCodeField],
 * загрузчик [PersonalizationLoader]. Поля 16, заголовок прокручивается с экраном. Пароля и «Забыли пароль?» из
 * макета нет: вход только по коду.
 *
 * Шаги ([step]):
 * 1. **Телефон** ([Step.PHONE]): [titleText] «Log in», поле [phoneLabelText] «Phone» с телефонной клавиатурой,
 *    кнопка [getCodeText] «Get code», под ней ссылка [registerText] «Create an account» — только с [onRegister].
 *    Проверка — [validatePhone] хоста (текст ошибки или `null`); без неё пустой телефон — Danger [emptyPhoneText]
 *    «Enter your phone number». Ошибка снимается при правке поля. Затем `sendCode(phone, LOGIN)`: пока он идёт,
 *    кнопка с загрузчиком, поле и ссылка на регистрацию неактивны.
 * 2. **Код** ([Step.CODE]): иконка `check-rosette`, текст [codeSentText] с телефоном в виде [formatPhone], поле кода,
 *    кнопка [confirmText] «Confirm» и таймер повтора [resendInText] / ссылка [resendText]; `checkCode(phone, code,
 *    LOGIN, null)`. Ответ `ok` — [onSignedIn] с телефоном, как его ввёл покупатель, один раз: шаг кода дальше
 *    заперт, экрана успеха нет. `wrongCode` — ошибка поля [wrongCodeText]; `error` — тост с сообщением (без
 *    него — [errorText]), поле очищается, [onError]. Код из SMS, прочитанный хостом (SMS Retriever, User
 *    Consent), — [fillCode]: как ввод.
 *
 * «Назад» заголовка и системное «назад» на шаге кода возвращают к телефону (номер остаётся, ответы в пути
 * отбрасываются). Системное «назад» экран забирает сам, когда он в окне `ComponentActivity`; хост с другой
 * навигацией зовёт [back]. На шаге телефона «назад» заголовка — [onBack] (только с ним), системное — хоста.
 *
 * Коды — только от хоста ([source]): кит не зовёт сервер REES46 и ничего не хранит о входе; профиль сохраняет хост.
 * Без источника поля есть, кнопки неактивны, в лог — предупреждение при каждом показе.
 *
 * Клавиатура: низ экрана над ней держит хост (adjustResize или отступ по insets, как у других экранов кабинета);
 * экран сам прокручивает так, чтобы поле в фокусе и кнопка шага были видны. Фокус в поле кода (и клавиатура) —
 * только у показанного экрана: код, ушедший, пока экран был скрыт, ставит фокус при следующем показе.
 *
 * [screenName] — код экрана для попапов v3: при каждом показе `sdk.popups.screenOpened(screenName)`; `null` — не
 * сообщать. Инстанс SDK — [shopId] (атрибут `app:shop_id`) или единственный зарегистрированный, только при непустом
 * [screenName]; явный — [attach]. Без инстанса экран работает.
 */
class PersonalizationLoginScreen @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    /** Шаг экрана. */
    enum class Step { PHONE, CODE }

    /** Заголовок страницы; прокручивается с экраном. */
    val title = PersonalizationPageTitle(context)

    /** Поле телефона — для тонкой настройки хостом (подсказка, автозаполнение). */
    val phoneField = PersonalizationInputField(context)

    /**
     * Поле кода шага «код» — например, [PersonalizationCodeField.length] другой длины. Код, поставленный в него хостом
     * (`code`), — то же, что ввод; лучше [fillCode]. Его `onChange` / `onComplete` экран не занимает.
     */
    val codeField: PersonalizationCodeField
        get() = codeStep.codeField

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

    /** Телефон на шаге кода — как его покажет хост («+7 (123) 123-45-67»); `null` — как ввёл покупатель. */
    var formatPhone: ((String) -> CharSequence)? = null

    /** Текущий шаг. */
    var step: Step = Step.PHONE
        private set

    /** Телефон, на который ушёл код; до этого — пусто. */
    val phone: String
        get() = codeStep.phone

    // --- Тексты; локализация за хостом. null и пустая строка — текст по умолчанию -----------------

    var titleText: CharSequence? = DEFAULT_TITLE_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_TITLE_TEXT)
            title.text = field
        }

    var phoneLabelText: CharSequence? = DEFAULT_PHONE_LABEL_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_PHONE_LABEL_TEXT)
            phoneField.label = field
        }

    var getCodeText: CharSequence? = DEFAULT_GET_CODE_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_GET_CODE_TEXT)
            getCodeButton.text = field
        }

    /** Ссылка на регистрацию; видна только с [onRegister]. */
    var registerText: CharSequence? = DEFAULT_REGISTER_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_REGISTER_TEXT)
            registerLink.text = field
        }

    /** Ошибка пустого телефона, когда нет [validatePhone]. */
    var emptyPhoneText: CharSequence? = DEFAULT_EMPTY_PHONE_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_EMPTY_PHONE_TEXT)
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

    /** Сообщение ответа `error` без своего текста. */
    var errorText: CharSequence? = DEFAULT_ERROR_TEXT
        set(value) {
            field = value.orDefault(DEFAULT_ERROR_TEXT)
        }

    /** Подпись мелким текстом под формой на шагах телефона и кода (условия, подсказка); `null` — без неё. */
    var noteText: CharSequence? = null
        set(value) {
            field = value
            render()
        }

    // --- Обработчики ---------------------------------------------------------------------------------

    /** «Назад» заголовка на шаге телефона; `null` — без кнопки. */
    var onBack: (() -> Unit)? = null
        set(value) {
            field = value
            render()
        }

    /** «Create an account»; `null` — ссылки нет. */
    var onRegister: (() -> Unit)? = null
        set(value) {
            field = value
            render()
        }

    /** Код верный: покупатель вошёл с этим телефоном (как он его ввёл). */
    var onSignedIn: ((phone: String) -> Unit)? = null

    /** Ответ `error` источника (или его исключение) на любом шаге. */
    var onError: ((PersonalizationAuthResult.Error) -> Unit)? = null

    // --- Вид, внутри -----------------------------------------------------------------------------------

    private val scroll = ScrollView(context)
    private val content = LinearLayout(context)
    internal val phoneStep = LinearLayout(context)
    internal val getCodeButton = PersonalizationButton(context)
    internal val getCodeLoader = PersonalizationLoader(context)
    internal val registerLink = PersonalizationLink(context)
    internal val noteView = noteView(context)

    private val core = AuthScreenCore(this, LOG_NAME, goBack = ::back, canGoBack = { step == Step.CODE }, onShowing = ::onShowing)
    internal val codeStep = AuthCodeStep(context, core)

    internal var dispatcher: CoroutineDispatcher?
        get() = core.dispatcher
        set(value) {
            core.dispatcher = value
        }

    internal var sending = false
        private set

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

        phoneStep.orientation = LinearLayout.VERTICAL
        phoneField.type = PersonalizationInputField.Type.INPUT
        phoneField.label = phoneLabelText
        phoneField.editText.inputType = InputType.TYPE_CLASS_PHONE
        phoneField.editText.imeOptions = EditorInfo.IME_ACTION_DONE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) phoneField.editText.setAutofillHints(View.AUTOFILL_HINT_PHONE)
        phoneField.editText.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_DONE) {
                getCode()
                true
            } else {
                false
            }
        }
        phoneField.editText.doAfterTextChanged { clearPhoneError() }
        phoneStep.addView(phoneField, matchWrap().apply { topMargin = padding })

        val getCodeFrame = FrameLayout(context)
        getCodeButton.size = PersonalizationButton.Size.LG
        getCodeButton.buttonView = PersonalizationButton.ButtonView.PRIMARY
        getCodeButton.text = getCodeText
        getCodeButton.setOnClickListener { getCode() }
        getCodeFrame.addView(getCodeButton, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        getCodeLoader.isVisible = false
        getCodeFrame.addView(getCodeLoader, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.END or Gravity.CENTER_VERTICAL).apply {
            marginEnd = padding
        })
        phoneStep.addView(getCodeFrame, matchWrap().apply { topMargin = kitDimen(R.dimen.personalization_spacing_xl3) })

        registerLink.text = registerText
        registerLink.kitRole(android.widget.Button::class.java)
        registerLink.setOnClickListener { if (!sending) onRegister?.invoke() }
        phoneStep.addCentered(registerLink, padding)
        content.addView(phoneStep, matchWrap())

        codeStep.source = { source }
        codeStep.onOk = { onSignedIn?.invoke(codeStep.phone) }
        codeStep.onFailure = ::fail
        codeField.errorText = wrongCodeText
        // Иконка шага — в 16 под заголовком.
        content.addView(codeStep, matchWrap().apply { topMargin = padding })

        content.addView(noteView, matchWrap().apply { topMargin = padding })

        scroll.isFillViewport = true
        scroll.clipToPadding = false
        scroll.addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        core.keepInView(scroll, content) {
            when (step) {
                Step.PHONE -> phoneField to getCodeFrame
                Step.CODE -> codeField to codeStep.confirmButton
            }
        }

        attrs?.let {
            val array = context.obtainStyledAttributes(it, R.styleable.PersonalizationLoginScreen, defStyleAttr, 0)
            try {
                shopId = array.getString(R.styleable.PersonalizationLoginScreen_shop_id)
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
     * Шаг назад: с кода — к телефону (номер остаётся, ответы в пути отбрасываются). `false` — экран на шаге
     * телефона, уходить с экрана решает хост.
     */
    fun back(): Boolean {
        if (step != Step.CODE) return false
        core.cancelRequests()
        codeStep.stop()
        step = Step.PHONE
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

    /** «Get code»: проверка телефона и `sendCode`. */
    internal fun getCode() {
        if (step != Step.PHONE || sending) return
        val raw = phoneField.text?.toString()?.trim().orEmpty()
        val error = phoneError(raw)
        if (error != null) {
            phoneField.danger = true
            phoneField.message = error
            return
        }
        val source = source ?: return
        sending = true
        render()
        core.request({ source.sendCode(raw, PersonalizationAuthPurpose.LOGIN) }) { result ->
            sending = false
            if (result == PersonalizationAuthResult.Ok) {
                step = Step.CODE
                render()
                codeStep.start(raw, formatPhone?.invoke(raw) ?: raw, PersonalizationAuthPurpose.LOGIN, form = null)
            } else {
                render()
                fail(result as? PersonalizationAuthResult.Error ?: PersonalizationAuthResult.Error())
            }
        }
    }

    private fun onShowing() {
        if (source == null) SDK.warn("$LOG_NAME: no source — the screen sends no codes, its buttons are disabled")
        codeStep.shown()
    }

    private fun phoneError(raw: String): CharSequence? {
        val validate = validatePhone ?: return if (raw.isEmpty()) emptyPhoneText else null
        return validate(raw)
    }

    private fun clearPhoneError() {
        if (!phoneField.danger && phoneField.message == null) return
        phoneField.danger = false
        phoneField.message = null
    }

    private fun fail(error: PersonalizationAuthResult.Error) {
        core.warn("the source failed: ${error.message ?: error.cause?.message}")
        core.toast(error.message?.takeIf { it.isNotEmpty() } ?: errorText.orDefault(DEFAULT_ERROR_TEXT))
        onError?.invoke(error)
    }

    private fun render() {
        val onPhone = step == Step.PHONE
        phoneStep.isVisible = onPhone
        codeStep.isVisible = !onPhone
        title.showBack = !onPhone || onBack != null
        phoneField.isEnabled = !sending
        getCodeButton.isEnabled = source != null && !sending
        getCodeLoader.isVisible = sending
        registerLink.isVisible = onRegister != null
        // Пока код уходит, на регистрацию не уйти: ответ перевёл бы на шаг кода скрытый вход.
        registerLink.isEnabled = !sending
        registerLink.alpha = if (sending) AuthCodeStep.DISABLED_ALPHA else 1f
        noteView.text = noteText
        noteView.isVisible = !noteText.isNullOrEmpty()
        codeStep.render()
        core.updateBack()
    }

    private fun matchWrap() = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)

    companion object {
        private const val LOG_NAME = "PersonalizationLoginScreen"

        /** Код экрана для попапов v3 по умолчанию. */
        const val DEFAULT_SCREEN_NAME = "login"

        const val DEFAULT_TITLE_TEXT = "Log in"
        const val DEFAULT_PHONE_LABEL_TEXT = "Phone"
        const val DEFAULT_GET_CODE_TEXT = "Get code"
        const val DEFAULT_REGISTER_TEXT = "Create an account"
        const val DEFAULT_EMPTY_PHONE_TEXT = "Enter your phone number"
        const val DEFAULT_CONFIRM_TEXT = "Confirm"
        const val DEFAULT_RESEND_TEXT = "Send the code again"
        const val DEFAULT_WRONG_CODE_TEXT = PersonalizationCodeField.DEFAULT_ERROR_TEXT
        const val DEFAULT_ERROR_TEXT = "Something went wrong. Try again."

        /** Текст над полем кода по умолчанию: «We sent an SMS with a confirmation code to {phone}». */
        @JvmField
        val DEFAULT_CODE_SENT_TEXT: (CharSequence) -> CharSequence = AuthCodeStep.DEFAULT_SENT_TEXT

        /** Таймер повтора по умолчанию: «Resend code in 29 s». */
        @JvmField
        val DEFAULT_RESEND_IN_TEXT: (Int) -> CharSequence = AuthCodeStep.DEFAULT_RESEND_IN_TEXT
    }
}
