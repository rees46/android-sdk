package com.personalization.features.loyalty.impl

import com.google.gson.Gson
import com.personalization.Params
import com.personalization.api.OnApiCallbackListener
import com.personalization.api.managers.LoyaltyManager
import com.personalization.api.responses.loyalty.LoyaltyJoinResponse
import com.personalization.api.responses.loyalty.LoyaltyStatusResponse
import com.personalization.core.SdkError
import com.personalization.core.SdkException
import com.personalization.core.internal.ArgumentRefusals
import com.personalization.core.internal.LegacyErrors
import com.personalization.core.internal.requireNotBlank
import com.personalization.features.loyalty.LoyaltyApiImpl
import com.personalization.sdk.domain.usecases.network.SendNetworkMethodUseCase
import javax.inject.Inject
import org.json.JSONObject

internal class LoyaltyManagerImpl @Inject constructor(
    private val sendNetworkMethodUseCase: SendNetworkMethodUseCase
) : LoyaltyManager {

    override fun join(
        phone: String,
        email: String?,
        firstName: String?,
        lastName: String?,
        onSuccess: (LoyaltyJoinResponse) -> Unit,
        onError: (Int, String?) -> Unit
    ) {
        val params = Params()
        params.put(PHONE_PARAM, phone)
        email?.let { params.put(EMAIL_PARAM, it) }
        firstName?.let { params.put(FIRST_NAME_PARAM, it) }
        lastName?.let { params.put(LAST_NAME_PARAM, it) }

        sendNetworkMethodUseCase.postAsync(
            JOIN_REQUEST,
            params.build(),
            object : OnApiCallbackListener() {
                override fun onSuccess(response: JSONObject?) {
                    val parsed = Gson().fromJson(
                        response.toString(),
                        LoyaltyJoinResponse::class.java
                    )
                    onSuccess(parsed ?: LoyaltyJoinResponse())
                }

                override fun onError(code: Int, msg: String?) {
                    onError(code, msg)
                }
            }
        )
    }

    override fun getStatus(
        identifier: String,
        onSuccess: (LoyaltyStatusResponse) -> Unit,
        onError: (Int, String?) -> Unit
    ) {
        val params = Params()
        params.put(IDENTIFIER_PARAM, identifier)

        sendNetworkMethodUseCase.getAsync(
            STATUS_REQUEST,
            params.build(),
            object : OnApiCallbackListener() {
                override fun onSuccess(response: JSONObject?) {
                    val parsed = Gson().fromJson(
                        response.toString(),
                        LoyaltyStatusResponse::class.java
                    )
                    onSuccess(parsed ?: LoyaltyStatusResponse())
                }

                override fun onError(code: Int, msg: String?) {
                    onError(code, msg)
                }
            }
        )
    }

    override fun sendCode(
        shopSecret: String,
        phone: String,
        event: String,
        onSuccess: () -> Unit,
        onError: (Int, String?) -> Unit
    ) {
        val listener = object : OnApiCallbackListener() {
            override fun onSuccess(response: JSONObject?) {
                if (isErrorStatus(response)) onError(LegacyErrors.NO_ANSWER, SdkError.Decoding.message) else onSuccess()
            }

            override fun onError(code: Int, msg: String?) {
                onError(code, msg)
            }
        }
        val params = otpParams(listener) { LoyaltyApiImpl.otpRequest(shopSecret, phone, event) } ?: return
        sendNetworkMethodUseCase.postAsync(LoyaltyApiImpl.SEND_CODE_PATH, params, listener)
    }

    override fun checkCode(
        shopSecret: String,
        phone: String,
        event: String,
        code: String,
        onSuccess: (Boolean) -> Unit,
        onError: (Int, String?) -> Unit
    ) {
        val listener = object : OnApiCallbackListener() {
            override fun onSuccess(response: JSONObject?) {
                if (isErrorStatus(response)) onError(LegacyErrors.NO_ANSWER, SdkError.Decoding.message) else onSuccess(true)
            }

            override fun onError(code: Int, msg: String?) {
                // The server's wrong code is an answer, not a failure.
                if (LoyaltyApiImpl.isWrongCode(code, msg)) onSuccess(false) else onError(code, msg)
            }
        }
        val params = otpParams(listener) {
            LoyaltyApiImpl.otpRequest(shopSecret, phone, event).put(CODE_PARAM, requireNotBlank(code, "code"))
        } ?: return
        sendNetworkMethodUseCase.getAsync(LoyaltyApiImpl.CHECK_CODE_PATH, params, listener)
    }

    /**
     * The fields [build] makes of the arguments of a code's request; an argument it refuses — `onError(-1,
     * message)` of [listener] without a request, as the namespace refuses it, and null.
     */
    private fun otpParams(listener: OnApiCallbackListener, build: () -> JSONObject): JSONObject? = try {
        build()
    } catch (e: SdkException) {
        ArgumentRefusals.refuse(listener, LegacyErrors.NO_ANSWER, e.error.message, offThread = sendNetworkMethodUseCase.queuesEvents)
        null
    }

    /** A `2xx` answer that is an error, `{"status": "error"}`: the code did not go. */
    private fun isErrorStatus(response: JSONObject?): Boolean = response?.optString(STATUS) == STATUS_ERROR

    companion object {
        const val JOIN_REQUEST = "loyalty/members/join"
        const val STATUS_REQUEST = "loyalty/members/status"

        private const val PHONE_PARAM = "phone"
        private const val EMAIL_PARAM = "email"
        private const val FIRST_NAME_PARAM = "first_name"
        private const val LAST_NAME_PARAM = "last_name"
        private const val IDENTIFIER_PARAM = "identifier"
        private const val CODE_PARAM = "code"
        private const val STATUS = "status"
        private const val STATUS_ERROR = "error"
    }
}
