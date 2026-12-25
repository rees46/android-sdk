package com.personalization.ui.widgets

import com.personalization.SDK
import com.personalization.api.managers.LoyaltyApi
import com.personalization.api.managers.LoyaltyManager
import com.personalization.core.BridgeApi
import com.personalization.core.BridgeErrors
import com.personalization.core.SdkError
import com.personalization.core.SdkException
import com.personalization.features.loyalty.LoyaltyApiImpl
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Готовый источник кодов для [PersonalizationLoginScreen] и [PersonalizationRegistrationScreen] — OTP программы
 * лояльности методами SDK: `loyalty/otp/send` и `loyalty/otp/check` ([LoyaltyApi.sendCode] и
 * [LoyaltyApi.checkCode] на новом ядре, [LoyaltyManager.sendCode] и [LoyaltyManager.checkCode] на старом, где
 * живёт приложение). Работает у магазина, где настроена транзакционная SMS-рассылка.
 *
 * - `event`: вход — `login`, регистрация — `registration`.
 * - Телефон уходит только цифрами — как его ввёл покупатель, без `+`, пробелов и скобок.
 * - Ответы: код отправлен или верный — [PersonalizationAuthResult.Ok]; сервер сказал, что код неверный, —
 *   [PersonalizationAuthResult.WrongCode]; `403` (сервер не принял секрет) — `Error` с [secretRejectedText];
 *   ошибка с сообщением сервера («Transactional campaign for SMS notifications is not configured», «Parameter
 *   `identifier` is missing or empty») — `Error` с этим сообщением; сеть, таймаут (10 с) и прочее —
 *   `Error` без сообщения: экран показывает свой текст ошибки. В [PersonalizationAuthResult.Error.cause] —
 *   [SdkException] с [SdkError] вызова. Сообщение сервера есть на старом ядре: неймспейс нового ядра тела
 *   ответа не отдаёт, там ошибка без сообщения.
 * - Инстанс, ещё не инициализированный, — `Error` с [SdkError.NotInitialized] без запроса.
 *
 * Длина кода — как у сервера магазина: задайте её экранам через `codeField.length` (у кита по умолчанию 6).
 *
 * **Секрет магазина в приложении можно извлечь из сборки:** кто распакует приложение, получит серверный доступ
 * магазина. Приложению с собственным бэкендом лучше реализовать [PersonalizationAuthSource] через бэкенд, а этот
 * источник оставить магазину без бэкенда и демо. SDK секрет не хранит, в лог и сетевому логгеру приложения не
 * отдаёт.
 *
 * @param sdk инстанс SDK магазина.
 * @param shopSecret секретный ключ магазина.
 */
class PersonalizationLoyaltyAuthSource(
    private val sdk: SDK,
    private val shopSecret: String
) : PersonalizationAuthSource {

    /** Текст ошибки, когда сервер не принял секрет магазина (`403`); `null` и пустая строка — текст экрана. */
    var secretRejectedText: CharSequence? = DEFAULT_SECRET_REJECTED_TEXT

    /** Сколько ждать ответа: потом — ошибка с текстом экрана. Тесты укорачивают. */
    internal var timeoutMillis: Long = TIMEOUT_MILLIS

    /** Путь к SDK по ядру инстанса; тесты подменяют. */
    internal var otpOf: (SDK) -> LoyaltyOtp? = LoyaltyOtp::of

    override suspend fun sendCode(phone: String, purpose: PersonalizationAuthPurpose): PersonalizationAuthResult =
        answer { otp -> otp.send(shopSecret, digitsOf(phone), eventOf(purpose)) }

    override suspend fun checkCode(
        phone: String,
        code: String,
        purpose: PersonalizationAuthPurpose,
        form: PersonalizationRegistrationForm?
    ): PersonalizationAuthResult = answer { otp -> otp.check(shopSecret, digitsOf(phone), eventOf(purpose), code) }

    private suspend fun answer(call: suspend (LoyaltyOtp) -> LoyaltyOtp.Outcome): PersonalizationAuthResult {
        val otp = otpOf(sdk) ?: return failure(LoyaltyOtp.Outcome.Failed(SdkError.NotInitialized))
        val outcome = withTimeoutOrNull(timeoutMillis) { call(otp) } ?: LoyaltyOtp.Outcome.Failed(SdkError.Timeout)
        return when (outcome) {
            LoyaltyOtp.Outcome.Ok -> PersonalizationAuthResult.Ok
            LoyaltyOtp.Outcome.WrongCode -> PersonalizationAuthResult.WrongCode
            is LoyaltyOtp.Outcome.Failed -> failure(outcome)
        }
    }

    private fun failure(outcome: LoyaltyOtp.Outcome.Failed): PersonalizationAuthResult.Error {
        val error = outcome.error
        val message = when {
            error is SdkError.Http && error.code == HTTP_FORBIDDEN -> secretRejectedText?.takeIf { it.isNotEmpty() }
            error is SdkError.Http -> outcome.serverMessage
            else -> null
        }
        return PersonalizationAuthResult.Error(message, SdkException(error))
    }

    internal companion object {
        /** Текст ошибки `403` по умолчанию. */
        const val DEFAULT_SECRET_REJECTED_TEXT = "The shop's secret was not accepted"

        /** Сколько источник ждёт ответа сервера: 10 с. */
        const val TIMEOUT_MILLIS = 10_000L

        /** `event` OTP входа. */
        const val EVENT_LOGIN = "login"

        /** `event` OTP регистрации. */
        const val EVENT_REGISTRATION = "registration"

        private const val HTTP_FORBIDDEN = 403

        fun eventOf(purpose: PersonalizationAuthPurpose): String = when (purpose) {
            PersonalizationAuthPurpose.LOGIN -> EVENT_LOGIN
            PersonalizationAuthPurpose.REGISTRATION -> EVENT_REGISTRATION
        }

        /** Телефон, как его берёт OTP: только цифры `0`–`9`. */
        fun digitsOf(phone: String): String = phone.filter { it in '0'..'9' }
    }
}

/**
 * The codes of the loyalty program through the SDK, by the core of the instance: the namespace on the new one,
 * [LoyaltyManager] on the legacy one, where an app lives — as the subscriptions screen reaches its API
 * ([SubscriptionsSource]).
 */
internal interface LoyaltyOtp {

    suspend fun send(secret: String, phone: String, event: String): Outcome

    suspend fun check(secret: String, phone: String, event: String, code: String): Outcome

    /** What a call ended with: sent or right, a wrong code, or why it failed with the server's `message`, when known. */
    sealed class Outcome {
        object Ok : Outcome()
        object WrongCode : Outcome()
        class Failed(val error: SdkError, val serverMessage: String? = null) : Outcome()
    }

    companion object {

        /** The path of [sdk]'s core; null before the instance has one (not initialized). */
        @OptIn(BridgeApi::class)
        fun of(sdk: SDK): LoyaltyOtp? {
            val core = sdk.core ?: return null
            return if (core.isV2) namespace(sdk.loyalty) else legacy(sdk.loyaltyManager)
        }

        /** `sdk.loyalty` of the new core: an answer outside `2xx` comes without its body, so without the server's text. */
        @OptIn(BridgeApi::class)
        fun namespace(api: LoyaltyApi): LoyaltyOtp = object : LoyaltyOtp {
            override suspend fun send(secret: String, phone: String, event: String): Outcome = try {
                api.sendCode(secret, phone, event)
                Outcome.Ok
            } catch (e: SdkException) {
                Outcome.Failed(e.error)
            }

            override suspend fun check(secret: String, phone: String, event: String, code: String): Outcome = try {
                if (api.checkCode(secret, phone, event, code)) Outcome.Ok else Outcome.WrongCode
            } catch (e: SdkException) {
                Outcome.Failed(e.error)
            }
        }

        /**
         * [LoyaltyManager] of the legacy core: `onError(code, msg)` has the answer's body as `msg`, and its top-level
         * `message` is the server's text of an answer outside `2xx`. A late answer, after the screen left, is dropped.
         */
        @OptIn(BridgeApi::class)
        fun legacy(manager: LoyaltyManager): LoyaltyOtp = object : LoyaltyOtp {
            override suspend fun send(secret: String, phone: String, event: String): Outcome =
                suspendCancellableCoroutine { continuation ->
                    manager.sendCode(
                        secret, phone, event,
                        onSuccess = { continuation.answer(Outcome.Ok) },
                        onError = { code, msg -> continuation.answer(failed(code, msg)) }
                    )
                }

            override suspend fun check(secret: String, phone: String, event: String, code: String): Outcome =
                suspendCancellableCoroutine { continuation ->
                    manager.checkCode(
                        secret, phone, event, code,
                        onSuccess = { right -> continuation.answer(if (right) Outcome.Ok else Outcome.WrongCode) },
                        onError = { status, msg -> continuation.answer(failed(status, msg)) }
                    )
                }
        }

        /** The error of an old `onError` ([BridgeErrors.errorOf]), with the server's `message` of an answer `4xx`, `5xx`. */
        @OptIn(BridgeApi::class)
        private fun failed(code: Int, msg: String?): Outcome.Failed {
            val error = BridgeErrors.errorOf(code, msg)
            val message = if (error is SdkError.Http) LoyaltyApiImpl.serverMessage(msg) else null
            return Outcome.Failed(error, message)
        }

        private fun kotlinx.coroutines.CancellableContinuation<Outcome>.answer(outcome: Outcome) {
            if (isActive) resume(outcome)
        }
    }
}
