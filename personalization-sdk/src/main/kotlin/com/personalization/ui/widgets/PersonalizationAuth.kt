package com.personalization.ui.widgets

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.widget.AppCompatImageView
import androidx.core.view.isVisible
import androidx.lifecycle.findViewTreeLifecycleOwner
import com.personalization.Cancellable
import com.personalization.R
import com.personalization.Rees46
import com.personalization.SDK
import com.personalization.ui.components.PersonalizationButton
import com.personalization.ui.components.PersonalizationCodeField
import com.personalization.ui.components.PersonalizationLink
import com.personalization.ui.components.PersonalizationLoader
import com.personalization.ui.components.PersonalizationTextView
import com.personalization.ui.components.PersonalizationToast
import com.personalization.ui.components.kitDimen
import com.personalization.ui.components.kitDp
import com.personalization.ui.components.kitIcon
import com.personalization.ui.components.kitRole
import com.personalization.ui.components.kitText
import com.personalization.ui.components.kitTextColor
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** Зачем покупателю код: вход ([PersonalizationLoginScreen]) или регистрация ([PersonalizationRegistrationScreen]). */
enum class PersonalizationAuthPurpose { LOGIN, REGISTRATION }

/**
 * Ответ источника кодов хоста ([PersonalizationAuthSource]).
 *
 * - [Ok] — код отправлен / код верный.
 * - [WrongCode] — код неверный: ошибка поля кода. Только у `checkCode`; от `sendCode` он считается [Error].
 * - [Error] — запрос не удался: экран показывает [Error.message] (без него — свой `errorText`) и отдаёт ответ
 *   в `onError`. [Error.cause] — исключение, если источник его бросил.
 */
sealed class PersonalizationAuthResult {
    object Ok : PersonalizationAuthResult()
    object WrongCode : PersonalizationAuthResult()
    data class Error @JvmOverloads constructor(
        val message: CharSequence? = null,
        val cause: Throwable? = null
    ) : PersonalizationAuthResult()
}

/**
 * Источник кодов подтверждения — хост: его бэкенд или OTP программы лояльности на доверенной стороне (`otp/send`,
 * `otp/check` требуют секрет магазина, а экраны кита его не держат и сервер REES46 сами не зовут). Общий у экранов
 * входа и регистрации. Готовый источник на OTP лояльности методами SDK, с секретом, который передаёт хост, —
 * [PersonalizationLoyaltyAuthSource].
 *
 * Обе функции зовутся на главном потоке; сеть хост уводит в свой диспетчер. Брошенное исключение — то же, что
 * [PersonalizationAuthResult.Error] с ним в `cause`, и отмена, которую бросил сам источник (`withTimeout` —
 * `TimeoutCancellationException`), тоже. Ответ, пришедший после ухода с экрана (экран снят с окна, покупатель
 * вернулся с шага кода), экран не читает: его корутина отменяется.
 */
interface PersonalizationAuthSource {

    /** Отправить SMS с кодом на [phone] — номер как его ввёл покупатель. Ответ — [PersonalizationAuthResult.Ok] или `Error`. */
    suspend fun sendCode(phone: String, purpose: PersonalizationAuthPurpose): PersonalizationAuthResult

    /**
     * Проверить [code] для [phone]: `Ok`, `WrongCode` или `Error`. [form] — анкета регистрации
     * ([PersonalizationAuthPurpose.REGISTRATION]): хост может завести покупателя, когда код верный, не дожидаясь
     * «Continue»; у входа — `null`. После успеха та же анкета приходит в [PersonalizationRegistrationScreen.onRegistered].
     */
    suspend fun checkCode(
        phone: String,
        code: String,
        purpose: PersonalizationAuthPurpose,
        form: PersonalizationRegistrationForm?
    ): PersonalizationAuthResult
}

/** Анкета регистрации: как её заполнил покупатель, без пробелов по краям; e-mail не обязателен. */
data class PersonalizationRegistrationForm(
    val name: String,
    val phone: String,
    val email: String?,
    val newsletter: Boolean
)

/**
 * Общее у экранов входа и регистрации (и правки профиля [PersonalizationProfileEditScreen]): инстанс для кода экрана
 * и показы, системное «назад» на шаге кода, запросы к источнику хоста (ответ старого поколения — после ухода с экрана
 * или с шага — не доходит), тост ошибки и прокрутка к полю и кнопке над клавиатурой.
 */
internal class AuthScreenCore(
    private val screen: FrameLayout,
    private val logName: String,
    /** Шаг назад; `false` — назад некуда. */
    private val goBack: () -> Boolean,
    /** Есть ли куда назад сейчас. */
    private val canGoBack: () -> Boolean,
    /** Новый показ экрана. */
    private val onShowing: () -> Unit
) {
    var shopId: String? = null

    var screenName: String? = null
        set(value) {
            field = value
            if (sdk == null && screen.isAttachedToWindow) resolve()
        }

    /** Где продолжаются запросы к источнику; `null` — главный поток. Тесты подменяют. */
    var dispatcher: CoroutineDispatcher? = null
        set(value) {
            field = value
            scope?.coroutineContext?.cancelChildren()
            scope = null
        }

    /** Инстанс экрана; `null` — ещё не найден или не нужен. */
    var sdk: SDK? = null
        private set
    private var instanceHandle: Cancellable? = null
    private var scope: CoroutineScope? = null

    // Поколение запросов: ответ прежнего не читается.
    private var generation = 0

    var shown = false
        private set
    private var reported = false

    private val backCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            goBack()
        }
    }

    fun attach(sdk: SDK) {
        instanceHandle?.cancel()
        instanceHandle = null
        if (this.sdk === sdk) return
        this.sdk = sdk
        reported = false
        report()
    }

    /** Другой магазин: инстанс прежнего забыт, новый ищется, как при первом показе. */
    fun changeShop(value: String?) {
        shopId = value
        instanceHandle?.cancel()
        instanceHandle = null
        sdk = null
        reported = false
        if (screen.isAttachedToWindow) resolve()
    }

    fun attached() {
        if (sdk == null) resolve()
        // Позже колбэков активити — раньше них: шаг назад на экране важнее закрытия. С жизненным циклом окна, как
        // колбэки хоста (FragmentManager, NavController, BackHandler): они снимаются на ON_STOP и встают заново на
        // ON_START, и без него колбэк кита после первого ухода в фон оказался бы под ними.
        (screen.context.findActivity() as? ComponentActivity)?.let { activity ->
            activity.onBackPressedDispatcher.addCallback(screen.findViewTreeLifecycleOwner() ?: activity, backCallback)
        }
        focusWatcher?.let(screen.viewTreeObserver::addOnGlobalFocusChangeListener)
        updateShown()
    }

    fun detached() {
        instanceHandle?.cancel()
        instanceHandle = null
        shown = false
        reported = false
        backCallback.remove()
        backCallback.isEnabled = false
        focusWatcher?.let(screen.viewTreeObserver::removeOnGlobalFocusChangeListener)
        cancelRequests()
    }

    /** Показ — переход в «прикреплён и виден»: код экрана и [onShowing]. */
    fun updateShown() {
        val visible = screen.isAttachedToWindow && screen.isShown
        if (visible != shown) {
            shown = visible
            if (visible) {
                report()
                onShowing()
            } else {
                reported = false
            }
        }
        updateBack()
    }

    /** Системное «назад» экран забирает, только пока виден и есть куда назад. */
    fun updateBack() {
        backCallback.isEnabled = shown && canGoBack()
    }

    private fun report() {
        if (!shown || reported) return
        val sdk = sdk ?: return
        val name = reportedName ?: return
        reported = true
        sdk.popups.screenOpened(name)
    }

    private val reportedName: String?
        get() = screenName?.trim()?.takeIf { it.isNotEmpty() }

    private fun resolve() {
        if (reportedName == null || instanceHandle != null) return
        instanceHandle = try {
            Rees46.awaitInstance(shopId) { resolved -> MainThread.run { attach(resolved) } }
        } catch (throwable: Throwable) {
            SDK.error(
                "$logName: cannot resolve an SDK for shopId=$shopId — " +
                    "set app:shop_id to pick a shop when several are registered; the screen reports no screen code.",
                throwable
            )
            null
        }
    }

    /**
     * Запрос к источнику: исключение — `Error` с ним, и чужая отмена тоже (`withTimeout` источника); дальше уходит
     * только отмена своей корутины. Ответ после [cancelRequests] не доходит до [done].
     */
    fun request(call: suspend () -> PersonalizationAuthResult, done: (PersonalizationAuthResult) -> Unit) =
        launch(call, failed = { error -> PersonalizationAuthResult.Error(cause = error) }, done = done)

    /**
     * Запрос хоста с ответом любого типа: исключение — [failed] с ним, и чужая отмена тоже; дальше уходит только
     * отмена своей корутины. Ответ после [cancelRequests] не доходит до [done].
     */
    fun <T> launch(call: suspend () -> T, failed: (Exception) -> T, done: (T) -> Unit) {
        val requestGeneration = generation
        // Главный диспетчер ищется при первом запросе, а не при создании экрана.
        val scope = scope ?: CoroutineScope(SupervisorJob() + (dispatcher ?: Dispatchers.Main.immediate)).also { scope = it }
        scope.launch {
            val result = try {
                call()
            } catch (error: Exception) {
                // Отменена своя корутина (ушли с экрана или с шага) — ответа нет; иначе это сбой источника.
                ensureActive()
                failed(error)
            }
            if (requestGeneration != generation) return@launch
            done(result)
        }
    }

    /** Запросы в пути больше не нужны: ушли с экрана или с шага. */
    fun cancelRequests() {
        generation++
        scope?.coroutineContext?.cancelChildren()
    }

    fun warn(message: String) = SDK.warn("$logName: $message")

    /** Сообщение ошибки — тостом сверху, чтобы его не закрыла клавиатура. */
    fun toast(text: CharSequence) {
        if (text.isNotEmpty() && screen.isShown) PersonalizationToast.show(screen, text, PersonalizationToast.Position.TOP)
    }

    /**
     * Над клавиатурой видны и поле в фокусе, и кнопка шага: когда фокус переходит и когда меняется высота
     * прокрутки (клавиатура поднялась), прокрутка сдвигается так, чтобы от верха поля до низа кнопки всё было
     * на экране; не помещается — только поле, как прокрутка делает сама.
     *
     * [followContent] — ещё и когда меняется высота содержимого: под полем в фокусе появилась ошибка или кнопка, а
     * фокус не сдвинулся. Нужно экрану с закреплённой внизу панелью (правка профиля): там под полем нет запаса до
     * кнопки шага. Вход и регистрация — без него, как были.
     */
    fun keepInView(
        scroll: ScrollView,
        content: ViewGroup,
        followContent: Boolean = false,
        target: () -> Pair<View, View>?
    ) {
        val keep = Runnable { scrollTo(scroll, content, target()) }
        keeper = { scroll.post(keep) }
        focusWatcher = ViewTreeObserver.OnGlobalFocusChangeListener { _, _ -> scroll.post(keep) }
        val resized = View.OnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top != oldBottom - oldTop) scroll.post(keep)
        }
        scroll.addOnLayoutChangeListener(resized)
        if (followContent) content.addOnLayoutChangeListener(resized)
    }

    // Прокрутка к полю в фокусе из keepInView; null — экран её не ставил.
    private var keeper: (() -> Unit)? = null

    /**
     * Прокрутить к полю в фокусе сейчас, хотя ни фокус, ни высоты не менялись: «Save» с ошибкой у поля, которое
     * уже в фокусе, а покупатель его прокрутил. Без [keepInView] — ничего.
     */
    fun revealFocused() {
        keeper?.invoke()
    }

    // Слушатель фокуса окна: ставится при показе в окне и снимается при уходе из него.
    private var focusWatcher: ViewTreeObserver.OnGlobalFocusChangeListener? = null

    private fun scrollTo(scroll: ScrollView, content: ViewGroup, target: Pair<View, View>?) {
        val (field, button) = target ?: return
        if (!field.isShown || !button.isShown || field.findFocus() == null) return
        val fieldRect = Rect(0, 0, field.width, field.height).also { content.offsetDescendantRectToMyCoords(field, it) }
        val buttonRect = Rect(0, 0, button.width, button.height).also { content.offsetDescendantRectToMyCoords(button, it) }
        val viewport = scroll.height - scroll.paddingTop - scroll.paddingBottom
        if (viewport <= 0) return
        val top = minOf(fieldRect.top, buttonRect.top)
        val bottom = maxOf(fieldRect.bottom, buttonRect.bottom)
        val y = scroll.scrollY
        val next = when {
            bottom - top > viewport -> if (fieldRect.top < y || fieldRect.bottom > y + viewport) fieldRect.top else y
            bottom > y + viewport -> bottom - viewport
            top < y -> top
            else -> y
        }
        if (next != y) scroll.smoothScrollTo(0, next)
    }
}

/** Показать клавиатуру у [view], когда она в окне и в фокусе. */
internal fun showKeyboard(view: View) {
    if (!view.requestFocus()) return
    val manager = view.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return
    view.post { if (view.hasFocus()) manager.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT) }
}

/** Убрать клавиатуру окна [view]. */
internal fun hideKeyboard(view: View) {
    val manager = view.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return
    manager.hideSoftInputFromWindow(view.windowToken, 0)
}

/** Клавиша [action] клавиатуры поля — [run]; остальные — как обычно. */
internal fun TextView.onImeAction(action: Int, run: () -> Unit) {
    setOnEditorActionListener { _, actionId, _ ->
        if (actionId == action) {
            run()
            true
        } else {
            false
        }
    }
}

/**
 * Цвет иконки `check-rosette` на шаге кода и на успехе регистрации: Semantic/Success, общий у четырёх платформ и
 * тот же, что у галочки подтверждённого телефона в правке профиля (в макете цвет иконки не задан токеном). От цвета
 * бренда хоста не зависит; ссылка повтора остаётся в Brand/Primary.
 */
internal val AUTH_ICON_COLOR = R.color.personalization_semantic_success

/**
 * Шаг «код» экранов входа и регистрации. Источник: Figma, PersonalAccount — «Registration» (678:20330), «Submit
 * code» (678:20467), «Code error» (678:20547), «Code fill» (679:23558). Сверху вниз, всё через 16: иконка
 * `check-rosette` 80 по центру ([AUTH_ICON_COLOR]); текст LG 18/28 Text/Secondary по центру о том, куда ушёл код;
 * ячейки [PersonalizationCodeField] (при ошибке под ними «Wrong code» 18/28 Danger); кнопка Primary LG 48 на всю
 * ширину; строка повтора 28 по центру — таймер 18/28 Text/Hint или ссылка 18/28 Brand/Primary, обе обычного
 * начертания: на смене таймера ссылкой строка не меняется.
 *
 * Таймер: «Resend code in 30 s» и вниз по секунде, по часам реального времени (`elapsedRealtime`: сон устройства
 * тоже идёт в счёт); тикает, только пока шаг показан, и при новом показе сразу пересчитывается. На нуле — ссылка
 * «Send the code again», она снова зовёт `sendCode` и, когда код ушёл, запускает таймер заново с пустым полем.
 * Кнопка активна, когда код набран; набор последней цифры отправляет код сразу — и код, который хост поставил в
 * поле сам (`code`, [fill]). Пока идёт проверка, кнопка с загрузчиком, поле неактивно, ссылка повтора тоже; пока
 * идёт повтор, код не отправляется. Код верный — шаг остановлен до нового [start]: поле, кнопка и ссылка неактивны,
 * таймер стоит, фокуса и клавиатуры нет; поздний ответ повтора ничего не меняет.
 *
 * Поле слушается не через его `onChange` / `onComplete`: они остаются хосту. Фокус и клавиатура — только у
 * показанного экрана; ответ, пришедший к скрытому, ставит фокус при следующем показе ([shown]).
 */
@SuppressLint("ViewConstructor")
internal class AuthCodeStep(context: Context, private val core: AuthScreenCore) : LinearLayout(context) {

    internal val iconView = AppCompatImageView(context)
    internal val sentView = PersonalizationTextView(context)
    val codeField = PersonalizationCodeField(context)
    internal val confirmButton = PersonalizationButton(context)
    internal val confirmLoader = PersonalizationLoader(context)
    internal val resendInfo = PersonalizationTextView(context)
    internal val resendLink = PersonalizationLink(context)

    /** Источник кодов: тот, что у экрана сейчас. */
    var source: () -> PersonalizationAuthSource? = { null }

    /** Код верный. */
    var onOk: () -> Unit = {}

    /** Запрос не удался: экран показывает сообщение и зовёт `onError`. */
    var onFailure: (PersonalizationAuthResult.Error) -> Unit = {}

    var sentText: (CharSequence) -> CharSequence = DEFAULT_SENT_TEXT
        set(value) {
            field = value
            render()
        }

    var confirmText: CharSequence = DEFAULT_CONFIRM_TEXT
        set(value) {
            field = value
            confirmButton.text = value
        }

    var resendInText: (Int) -> CharSequence = DEFAULT_RESEND_IN_TEXT
        set(value) {
            field = value
            render()
        }

    var resendText: CharSequence = DEFAULT_RESEND_TEXT
        set(value) {
            field = value
            resendLink.text = value
        }

    var purpose: PersonalizationAuthPurpose = PersonalizationAuthPurpose.LOGIN
        private set

    /** Анкета регистрации для `checkCode`; у входа `null`. */
    var form: PersonalizationRegistrationForm? = null
        private set

    var phone: String = ""
        private set
    private var shownPhone: CharSequence = ""

    internal var checking = false
        private set
    internal var resending = false
        private set

    /** Код верный: шаг заперт до нового [start], ответ `ok` отдаётся один раз. */
    internal var confirmed = false
        private set

    // Фокус в поле нужен, но экран скрыт: поставить при следующем показе.
    private var focusOnShow = false

    /** Часы таймера: реального времени, сон устройства идёт в счёт. Тесты подменяют. */
    internal var clock: () -> Long = { SystemClock.elapsedRealtime() }

    // Когда можно просить код снова (по [clock]); 0 — таймер не идёт.
    private var resendAt = 0L
    private val handler = Handler(Looper.getMainLooper())
    private val tick = Runnable { render() }

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL

        val gap = kitDimen(R.dimen.personalization_spacing_xl)
        iconView.kitIcon(R.drawable.personalization_ic_check_rosette, AUTH_ICON_COLOR)
        iconView.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        addView(iconView, LayoutParams(kitDp(ICON_DP), kitDp(ICON_DP)))

        sentView.kitText(18, 28)
        sentView.kitTextColor(R.color.personalization_text_secondary)
        sentView.gravity = Gravity.CENTER
        addView(sentView, matchWrap().apply { topMargin = gap })

        // Любая смена кода — набор, вставка, автозаполнение или код хоста — то же, что ввод.
        codeField.onCodeChanged = {
            render()
            if (codeField.isComplete) check()
        }
        addView(codeField, matchWrap().apply { topMargin = gap })

        val confirmFrame = FrameLayout(context)
        confirmButton.size = PersonalizationButton.Size.LG
        confirmButton.buttonView = PersonalizationButton.ButtonView.PRIMARY
        confirmButton.text = confirmText
        confirmButton.setOnClickListener { check() }
        confirmFrame.addView(confirmButton, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        // Загрузчик проверки — в кнопке, у её конца: подпись остаётся видна.
        confirmLoader.isVisible = false
        confirmFrame.addView(
            confirmLoader,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.END or Gravity.CENTER_VERTICAL)
                .apply { marginEnd = kitDimen(R.dimen.personalization_spacing_xl) }
        )
        addView(confirmFrame, matchWrap().apply { topMargin = gap })

        resendInfo.kitText(18, 28)
        resendInfo.kitTextColor(R.color.personalization_text_hint)
        resendInfo.gravity = Gravity.CENTER
        addView(resendInfo, matchWrap().apply { topMargin = gap })

        // Ссылка той же строки 28 и того же начертания, что и таймер, в цвете бренда.
        resendLink.text = resendText
        resendLink.kitText(18, 28)
        resendLink.kitTextColor(R.color.personalization_brand_primary)
        resendLink.gravity = Gravity.CENTER
        resendLink.kitRole(android.widget.Button::class.java)
        resendLink.setOnClickListener { resend() }
        addView(resendLink, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = gap
        })
        render()
    }

    /** Код ушёл на [phone]: пустое поле, таймер с начала, фокус в поле. [form] — анкета регистрации, у входа `null`. */
    fun start(phone: String, shownPhone: CharSequence, purpose: PersonalizationAuthPurpose, form: PersonalizationRegistrationForm?) {
        this.phone = phone
        this.shownPhone = shownPhone
        this.purpose = purpose
        this.form = form
        checking = false
        resending = false
        confirmed = false
        codeField.clear()
        restartTimer()
        render()
        focusField()
    }

    /** Ушли с шага: таймер стоит, ответы в пути не нужны (их отбрасывает экран). */
    fun stop() {
        handler.removeCallbacks(tick)
        resendAt = 0L
        checking = false
        resending = false
        confirmed = false
        focusOnShow = false
        codeField.clear()
        render()
    }

    /** Экран снова показан: таймер пересчитан сразу, фокус, отложенный, пока экран был скрыт, — в поле. */
    fun shown() {
        render()
        if (focusOnShow && isShown) focusField()
    }

    /** Код от хоста (SMS Retriever, User Consent) — как ввод: полный уходит на проверку. Пока поле неактивно — нет. */
    fun fill(code: CharSequence) {
        if (codeField.isEnabled) codeField.editText.setText(code)
    }

    /** Фокус и клавиатура — у показанного экрана; у скрытого — при следующем показе. */
    private fun focusField() {
        if (core.shown && isShown) {
            focusOnShow = false
            showKeyboard(codeField.editText)
        } else {
            focusOnShow = true
        }
    }

    /** Запросы в пути отменены (экран снят с окна): ни загрузчика, ни неактивного поля. */
    fun requestsDropped() {
        checking = false
        resending = false
        render()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        render()
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(tick)
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        // Шаг или экран скрыт — тик снят; показан — таймер пересчитан сразу.
        render()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        // Вернулись в приложение (в том числе после сна): таймер — сразу по часам, а не со следующим тиком.
        if (visibility == VISIBLE) render()
    }

    /** Отправить набранный код: по кнопке и по последней цифре. Не во время проверки, повтора и после `ok`. */
    fun check() {
        val source = source()
        if (source == null || checking || resending || confirmed || !codeField.isComplete) return
        val phone = phone
        val code = codeField.code
        val purpose = purpose
        val form = form
        checking = true
        render()
        core.request({ source.checkCode(phone, code, purpose, form) }) { result ->
            checking = false
            when (result) {
                PersonalizationAuthResult.Ok -> {
                    // Шаг остановлен: таймер стоит, клавиатуры и фокуса нет.
                    confirmed = true
                    focusOnShow = false
                    hideKeyboard(codeField.editText)
                    codeField.editText.clearFocus()
                    render()
                    onOk()
                }
                PersonalizationAuthResult.WrongCode -> {
                    codeField.danger = true
                    render()
                    focusField()
                }
                is PersonalizationAuthResult.Error -> {
                    codeField.clear()
                    render()
                    onFailure(result)
                    focusField()
                }
            }
        }
    }

    /**
     * «Send the code again»: новый `sendCode`; ушёл — таймер с начала и пустое поле: старые цифры ни к чему. Не во
     * время проверки: новый код стёр бы проверяемый.
     */
    fun resend() {
        val source = source()
        if (source == null || resending || checking || confirmed || remainingSeconds() > 0) return
        val phone = phone
        val purpose = purpose
        resending = true
        render()
        core.request({ source.sendCode(phone, purpose) }) { result ->
            resending = false
            // Поздний ответ к проверке или к верному коду ничего не трогает: ни поле, ни ошибку, ни таймер, ни фокус.
            if (checking || confirmed) {
                render()
                return@request
            }
            if (result == PersonalizationAuthResult.Ok) {
                codeField.clear()
                restartTimer()
                render()
                focusField()
            } else {
                render()
                onFailure(result as? PersonalizationAuthResult.Error ?: PersonalizationAuthResult.Error())
            }
        }
    }

    private fun restartTimer() {
        resendAt = clock() + RESEND_SECONDS * 1000L
    }

    /** Секунд до повтора, с округлением вверх: 30, 29 … 1, потом 0. */
    internal fun remainingSeconds(): Int {
        if (resendAt == 0L) return 0
        val left = resendAt - clock()
        return if (left <= 0) 0 else ((left + 999) / 1000).toInt()
    }

    fun render() {
        sentView.text = sentText(shownPhone)
        val hasSource = source() != null
        codeField.isEnabled = !checking && !confirmed
        confirmButton.isEnabled = hasSource && codeField.isComplete && !checking && !resending && !confirmed
        confirmLoader.isVisible = checking
        val remaining = remainingSeconds()
        resendInfo.isVisible = remaining > 0
        resendInfo.text = if (remaining > 0) resendInText(remaining) else null
        resendLink.isVisible = remaining == 0
        resendLink.isEnabled = hasSource && !resending && !checking && !confirmed
        resendLink.alpha = if (resendLink.isEnabled) 1f else DISABLED_ALPHA
        handler.removeCallbacks(tick)
        if (remaining > 0 && isAttachedToWindow && isShown && !confirmed) {
            // Следующая смена числа — на границе секунды; у скрытого шага тиков нет, показ пересчитает сам.
            val delay = (resendAt - clock()) % 1000L
            handler.postDelayed(tick, if (delay <= 0) 1000L else delay)
        }
    }

    private fun matchWrap() = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)

    companion object {
        const val RESEND_SECONDS = 30
        private const val ICON_DP = 80
        internal const val DISABLED_ALPHA = 0.5f

        const val DEFAULT_CONFIRM_TEXT = "Confirm"
        const val DEFAULT_RESEND_TEXT = "Send the code again"

        val DEFAULT_SENT_TEXT: (CharSequence) -> CharSequence = { phone -> "We sent an SMS with a confirmation code to $phone" }
        val DEFAULT_RESEND_IN_TEXT: (Int) -> CharSequence = { seconds -> "Resend code in $seconds s" }
    }
}

/** Вью по центру строки колонки, с отступом сверху. */
internal fun ViewGroup.addCentered(view: View, topMargin: Int) {
    addView(view, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
        gravity = Gravity.CENTER_HORIZONTAL
        this.topMargin = topMargin
    })
}

/** Подпись под формой: 14/20 Text/Hint по центру. */
internal fun noteView(context: Context): PersonalizationTextView = PersonalizationTextView(context).apply {
    kitText(14, 20)
    kitTextColor(R.color.personalization_text_hint)
    gravity = Gravity.CENTER
}
