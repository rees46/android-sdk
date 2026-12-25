package com.personalization.api.managers

import com.personalization.api.models.loyalty.LoyaltyMember
import com.personalization.api.models.loyalty.LoyaltyPromotion
import com.personalization.api.models.loyalty.LoyaltyStatus
import com.personalization.api.models.profile.Gender
import com.personalization.core.BridgeApi
import com.personalization.core.CompletionListener
import com.personalization.core.SdkError
import com.personalization.core.SdkException

/**
 * The loyalty program on the customer's side — the `loyalty` namespace: `sdk.loyalty.join(phone)`,
 * `getStatus(phone)`, `getPromotions()`, and the one-time codes of a sign-in by SMS, [sendCode] and
 * [checkCode]. [join] and [getStatus] send no shop's secret: they answer only for a shop that allows the
 * loyalty methods from the front end (otherwise `403`), and [getPromotions] finds the customer by the
 * device's `did`. [sendCode] and [checkCode] are server methods: they take the shop's secret.
 *
 * For the Flutter and React Native bridges: it runs on the new core only (`Rees46.initializeBridge`). On
 * an instance of the legacy core every call fails with [SdkError.NotInitialized] without a request.
 *
 * Every method fails with [SdkException] — [SdkError.NotInitialized] (the legacy core, an instance not
 * initialized or released), [SdkError.ShopBlocked], [SdkError.Network], [SdkError.Timeout], [SdkError.Http]
 * (`404` without a loyalty program, `402` when it is off or not paid, `403` when it needs the secret, `400`
 * for a wrong argument or an unknown customer), [SdkError.Decoding] or [SdkError.Cancelled] (`release()`) —
 * and with [SdkError.InvalidArgument], before any request, for the arguments it names.
 */
@BridgeApi
interface LoyaltyApi {

    /**
     * Makes [phone] a member of the loyalty program (`POST /loyalty/members/join`); the server finds or
     * creates the customer by it. A phone already registered is a success with the same member, and the
     * server updates the name, gender and birthday.
     *
     * [SdkError.InvalidArgument] for an empty [phone], or a [birthday] that is not an existing date as
     * `YYYY-MM-DD`: a birthday the server cannot read erases the one it has.
     * [gender] goes as `m` or `f`, the only values the server takes.
     */
    suspend fun join(
        phone: String,
        firstName: String? = null,
        lastName: String? = null,
        gender: Gender? = null,
        birthday: String? = null,
    ): LoyaltyMember

    /**
     * Whether [phone] is a member, and on which level (`GET /loyalty/members/status`). The server keeps the
     * digits only. Someone who is not a member is a success with `isMember = false`.
     *
     * [SdkError.InvalidArgument] for an empty [phone].
     */
    suspend fun getStatus(phone: String): LoyaltyStatus

    /**
     * The active promotions that suit the customer and their cart (`GET /loyalty/promos/for-client`); none
     * is an empty list. [locationId] is the point of sale or city, [promoCodes] the customer's promo codes,
     * [chargeBonuses] whether bonuses are spent (the server takes `false` without it), [currentTime] the
     * local time at the point of sale as `HH:MM`, for promotions by the hour.
     *
     * [SdkError.InvalidArgument] for a [currentTime] that is not `HH:MM`, or an empty promo code.
     */
    suspend fun getPromotions(
        locationId: String? = null,
        promoCodes: List<String>? = null,
        chargeBonuses: Boolean? = null,
        currentTime: String? = null,
    ): List<LoyaltyPromotion>

    /**
     * Sends [phone] an SMS with a one-time code (`POST /loyalty/otp/send`) for [event] — `login`,
     * `registration` or another event of the shop's own; [checkCode] then checks the code with the same
     * [event]. The phone goes as it is: the server keeps its digits only. Success has no value. The shop needs
     * a transactional SMS campaign: without one the server answers `400`.
     *
     * A server method: it takes the shop's secret key, [shopSecret], which the caller passes and the SDK
     * neither keeps nor writes to the log or hands to the app's network logger. The request carries `shop_id`
     * and none of the device's fields. A secret in an app's binary gives whoever unpacks it the shop's server
     * access: an app with a backend of its own asks it for the codes instead.
     *
     * @throws SdkException with [SdkError.InvalidArgument] for an empty [shopSecret], [phone] or [event], or an
     * [event] not of `a-z`, `0-9` and `_`, before any request; [SdkError.Http] `403` for a wrong secret, `400`
     * for a phone without digits or a shop without the SMS campaign; otherwise as [LoyaltyApi] says.
     */
    suspend fun sendCode(shopSecret: String, phone: String, event: String)

    /**
     * Checks the one-time [code] that [sendCode] sent [phone] for [event] (`GET /loyalty/otp/check`): `true` —
     * the code is right; `false` — it is not (the server's `400` that says the code is not correct). Any other
     * answer is the call's failure. The phone goes as it is.
     *
     * A server method, as [sendCode]: [shopSecret] goes nowhere but the request.
     *
     * @throws SdkException with [SdkError.InvalidArgument] for an empty [shopSecret], [phone], [event] or [code],
     * or an [event] not of `a-z`, `0-9` and `_`, before any request; [SdkError.Http] `403` for a wrong secret,
     * `400` for a phone without digits; otherwise as [LoyaltyApi] says.
     */
    suspend fun checkCode(shopSecret: String, phone: String, event: String, code: String): Boolean

    /** [join] for Java and for code outside coroutines: [listener] gets its result once, on the main thread. */
    fun join(
        phone: String,
        firstName: String?,
        lastName: String?,
        gender: Gender?,
        birthday: String?,
        listener: CompletionListener<LoyaltyMember>,
    )

    /** [getStatus] for Java and for code outside coroutines: [listener] gets its result once, on the main thread. */
    fun getStatus(phone: String, listener: CompletionListener<LoyaltyStatus>)

    /** [getPromotions] for Java and for code outside coroutines: [listener] gets its result once, on the main thread. */
    fun getPromotions(
        locationId: String?,
        promoCodes: List<String>?,
        chargeBonuses: Boolean?,
        currentTime: String?,
        listener: CompletionListener<List<LoyaltyPromotion>>,
    )

    /** [sendCode] for Java and for code outside coroutines: [listener] gets its result once, on the main thread. */
    fun sendCode(shopSecret: String, phone: String, event: String, listener: CompletionListener<Unit>)

    /** [checkCode] for Java and for code outside coroutines: [listener] gets its result once, on the main thread. */
    fun checkCode(shopSecret: String, phone: String, event: String, code: String, listener: CompletionListener<Boolean>)
}
