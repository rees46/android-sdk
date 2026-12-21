package com.personalization.api.managers

import com.personalization.api.responses.loyalty.LoyaltyJoinResponse
import com.personalization.api.responses.loyalty.LoyaltyStatusResponse

interface LoyaltyManager {

    /**
     * Join the loyalty program (`loyalty/members/join`).
     *
     * The shop is identified automatically by the SDK's configured `shop_id`; only the member
     * fields are passed here. [phone] is required by the endpoint.
     *
     * @param phone Member phone number (required)
     * @param email Member email (optional)
     * @param firstName Member first name (optional)
     * @param lastName Member last name (optional)
     * @param onSuccess Callback with the parsed join response
     * @param onError Callback for error
     */
    fun join(
        phone: String,
        email: String? = null,
        firstName: String? = null,
        lastName: String? = null,
        onSuccess: (LoyaltyJoinResponse) -> Unit,
        onError: (Int, String?) -> Unit = { _: Int, _: String? -> }
    )

    /**
     * Request the loyalty membership status (`loyalty/members/status`).
     *
     * The shop is identified automatically by the SDK's configured `shop_id`.
     *
     * @param identifier Member identifier (phone)
     * @param onSuccess Callback with the parsed status response
     * @param onError Callback for error
     */
    fun getStatus(
        identifier: String,
        onSuccess: (LoyaltyStatusResponse) -> Unit,
        onError: (Int, String?) -> Unit = { _: Int, _: String? -> }
    )

    /**
     * Send the customer an SMS with a one-time code (`loyalty/otp/send`) for [event] — `login`,
     * `registration` or another event of the shop's own; [checkCode] then checks it with the same [event].
     * The phone goes as it is: the server keeps its digits only. The shop needs a transactional SMS campaign:
     * without one the server answers `400`.
     *
     * NOTE: [shopSecret] is a server-side secret key; shipping it inside a mobile app exposes it. An app with
     * a backend of its own asks it for the codes instead. The SDK hides it from the app's network logger.
     *
     * An empty [shopSecret], [phone] or [event], or an [event] not of `a-z`, `0-9` and `_`, is refused without
     * a request: `onError(-1, message)`.
     *
     * @param shopSecret API secret key (required)
     * @param phone The customer's phone, as typed
     * @param event The event of the code: `login`, `registration`
     * @param onSuccess Callback once the code is sent
     * @param onError Callback for error: the HTTP code and the answer's body (`403` — a wrong secret)
     */
    fun sendCode(
        shopSecret: String,
        phone: String,
        event: String,
        onSuccess: () -> Unit,
        onError: (Int, String?) -> Unit = { _: Int, _: String? -> }
    )

    /**
     * Check the one-time [code] that [sendCode] sent [phone] for [event] (`loyalty/otp/check`): `onSuccess(true)`
     * — the code is right; `onSuccess(false)` — it is not (the server's `400` that says the code is not
     * correct). Any other answer is `onError`.
     *
     * NOTE: [shopSecret] is a server-side secret key, as for [sendCode].
     *
     * An empty [shopSecret], [phone], [event] or [code], or an [event] not of `a-z`, `0-9` and `_`, is refused
     * without a request: `onError(-1, message)`.
     *
     * @param shopSecret API secret key (required)
     * @param phone The customer's phone, as typed
     * @param event The event [sendCode] had: `login`, `registration`
     * @param code The code from the SMS
     * @param onSuccess Callback with whether the code is right
     * @param onError Callback for error: the HTTP code and the answer's body (`403` — a wrong secret)
     */
    fun checkCode(
        shopSecret: String,
        phone: String,
        event: String,
        code: String,
        onSuccess: (Boolean) -> Unit,
        onError: (Int, String?) -> Unit = { _: Int, _: String? -> }
    )
}
