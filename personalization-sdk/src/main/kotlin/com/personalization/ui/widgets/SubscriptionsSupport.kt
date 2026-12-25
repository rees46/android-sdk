package com.personalization.ui.widgets

import com.personalization.SDK
import com.personalization.api.OnApiCallbackListener
import com.personalization.api.managers.SubscriptionsApi
import com.personalization.api.models.subscriptions.SubscriptionStatus
import com.personalization.api.models.subscriptions.SubscriptionsUpdateRequest
import com.personalization.core.BridgeApi
import com.personalization.core.BridgeErrors
import com.personalization.core.CompletionListener
import com.personalization.core.SdkError
import com.personalization.core.SdkResult
import com.personalization.features.subscriptions.SubscriptionsApiImpl
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** One flag of `subscriptions/check` and `subscriptions/manage`: a channel and a kind of mailings. */
internal enum class SubscriptionFlag(val kind: Kind, val read: (SubscriptionStatus) -> Boolean) {
    EMAIL_BULK(Kind.BULK, { it.emailBulk }),
    EMAIL_CHAIN(Kind.CHAIN, { it.emailChain }),
    EMAIL_TRANSACTIONAL(Kind.TRANSACTIONAL, { it.emailTransactional }),
    SMS_BULK(Kind.BULK, { it.smsBulk }),
    SMS_CHAIN(Kind.CHAIN, { it.smsChain }),
    SMS_TRANSACTIONAL(Kind.TRANSACTIONAL, { it.smsTransactional }),
    WEB_PUSH_BULK(Kind.BULK, { it.webPushBulk }),
    WEB_PUSH_CHAIN(Kind.CHAIN, { it.webPushChain }),
    WEB_PUSH_TRANSACTIONAL(Kind.TRANSACTIONAL, { it.webPushTransactional }),
    MOBILE_PUSH_BULK(Kind.BULK, { it.mobilePushBulk }),
    MOBILE_PUSH_CHAIN(Kind.CHAIN, { it.mobilePushChain }),
    MOBILE_PUSH_TRANSACTIONAL(Kind.TRANSACTIONAL, { it.mobilePushTransactional }),
    TELEGRAM_BULK(Kind.BULK, { it.telegramBulk }),
    TELEGRAM_CHAIN(Kind.CHAIN, { it.telegramChain }),
    TELEGRAM_TRANSACTIONAL(Kind.TRANSACTIONAL, { it.telegramTransactional }),
    WHATSAPP_BULK(Kind.BULK, { it.whatsappBulk }),
    WHATSAPP_CHAIN(Kind.CHAIN, { it.whatsappChain }),
    WHATSAPP_TRANSACTIONAL(Kind.TRANSACTIONAL, { it.whatsappTransactional }),
    MAX_BULK(Kind.BULK, { it.maxBulk }),
    MAX_CHAIN(Kind.CHAIN, { it.maxChain }),
    MAX_TRANSACTIONAL(Kind.TRANSACTIONAL, { it.maxTransactional }),
    WALLET_BULK(Kind.BULK, { it.walletBulk }),
    WALLET_CHAIN(Kind.CHAIN, { it.walletChain }),
    WALLET_TRANSACTIONAL(Kind.TRANSACTIONAL, { it.walletTransactional });

    /** `bulk` — mass mailings, `chain` — triggered ones, `transactional` — service ones. */
    enum class Kind { BULK, CHAIN, TRANSACTIONAL }

    /** The flag's name in the answer of `subscriptions/check` and in the body of `subscriptions/manage`. */
    val key: String get() = name.lowercase()

    companion object {
        /** What «Unsubscribe from all» turns off: every mass and triggered flag of every channel; service ones stay. */
        val MAILINGS: List<SubscriptionFlag> = values().filter { it.kind != Kind.TRANSACTIONAL }

        /** The flags of [status], every one of them. */
        fun of(status: SubscriptionStatus): Map<SubscriptionFlag, Boolean> = values().associateWith { it.read(status) }

        /** The request with [changes] only: a flag left out stays as it is on the server and is not sent. */
        fun request(changes: Map<SubscriptionFlag, Boolean>): SubscriptionsUpdateRequest = SubscriptionsUpdateRequest(
            emailBulk = changes[EMAIL_BULK],
            emailChain = changes[EMAIL_CHAIN],
            emailTransactional = changes[EMAIL_TRANSACTIONAL],
            smsBulk = changes[SMS_BULK],
            smsChain = changes[SMS_CHAIN],
            smsTransactional = changes[SMS_TRANSACTIONAL],
            webPushBulk = changes[WEB_PUSH_BULK],
            webPushChain = changes[WEB_PUSH_CHAIN],
            webPushTransactional = changes[WEB_PUSH_TRANSACTIONAL],
            mobilePushBulk = changes[MOBILE_PUSH_BULK],
            mobilePushChain = changes[MOBILE_PUSH_CHAIN],
            mobilePushTransactional = changes[MOBILE_PUSH_TRANSACTIONAL],
            telegramBulk = changes[TELEGRAM_BULK],
            telegramChain = changes[TELEGRAM_CHAIN],
            telegramTransactional = changes[TELEGRAM_TRANSACTIONAL],
            whatsappBulk = changes[WHATSAPP_BULK],
            whatsappChain = changes[WHATSAPP_CHAIN],
            whatsappTransactional = changes[WHATSAPP_TRANSACTIONAL],
            maxBulk = changes[MAX_BULK],
            maxChain = changes[MAX_CHAIN],
            maxTransactional = changes[MAX_TRANSACTIONAL],
            walletBulk = changes[WALLET_BULK],
            walletChain = changes[WALLET_CHAIN],
            walletTransactional = changes[WALLET_TRANSACTIONAL],
        )
    }
}

/**
 * A switch of the kit's subscriptions screen and the flags behind it. A switch of several flags is on when
 * any of them is; turning it off sets them all false, on — all true.
 */
internal enum class SubscriptionToggle(val section: PersonalizationSubscriptionSection, val flags: List<SubscriptionFlag>) {
    EMAIL(PersonalizationSubscriptionSection.SERVICE, listOf(SubscriptionFlag.EMAIL_TRANSACTIONAL)),
    SMS(PersonalizationSubscriptionSection.SERVICE, listOf(SubscriptionFlag.SMS_TRANSACTIONAL)),
    PUSH(PersonalizationSubscriptionSection.SERVICE, listOf(SubscriptionFlag.MOBILE_PUSH_TRANSACTIONAL)),
    MAILINGS(
        PersonalizationSubscriptionSection.PROMO,
        listOf(SubscriptionFlag.EMAIL_BULK, SubscriptionFlag.SMS_BULK, SubscriptionFlag.MOBILE_PUSH_BULK)
    ),
    MESSENGERS(
        PersonalizationSubscriptionSection.PROMO,
        listOf(SubscriptionFlag.TELEGRAM_BULK, SubscriptionFlag.WHATSAPP_BULK, SubscriptionFlag.MAX_BULK)
    ),
    TRIGGERED(
        PersonalizationSubscriptionSection.OTHER,
        listOf(
            SubscriptionFlag.EMAIL_CHAIN, SubscriptionFlag.SMS_CHAIN, SubscriptionFlag.MOBILE_PUSH_CHAIN,
            SubscriptionFlag.TELEGRAM_CHAIN, SubscriptionFlag.WHATSAPP_CHAIN, SubscriptionFlag.MAX_CHAIN
        )
    )
}

/**
 * The state of the subscriptions screen without views: the flags as the server gave them ([loaded]) and as
 * the customer set them on the screen, the same for the host's own rows. A change stays on the device until
 * [commit]; what goes to the server is the difference ([flagChanges]), so a switch nobody touched is not sent.
 */
internal class SubscriptionsForm {

    /** The server's flags; empty before the first answer. */
    var loaded: Map<SubscriptionFlag, Boolean> = emptyMap()
        private set

    private var local: Map<SubscriptionFlag, Boolean> = emptyMap()

    private var rows: List<PersonalizationSubscriptionRow> = emptyList()
    private var customLoaded: Map<String, Boolean> = emptyMap()
    private var customLocal: Map<String, Boolean> = emptyMap()

    val isLoaded: Boolean get() = loaded.isNotEmpty()

    /** The server's answer: it is what is saved now, and what the screen shows. */
    fun load(status: SubscriptionStatus) {
        loaded = SubscriptionFlag.of(status)
        local = loaded
    }

    /**
     * Back to nothing loaded: the loaded flags were another customer's. The changes not saved go, the
     * host's rows too — they show the values the host gave.
     */
    fun unload() {
        loaded = emptyMap()
        local = emptyMap()
        customLocal = customLoaded
    }

    /** The host's rows, with their values as saved. An id given twice counts once, the first. */
    fun setCustomRows(value: List<PersonalizationSubscriptionRow>) {
        rows = value.distinctBy { it.id }
        customLoaded = rows.associate { it.id to it.value }
        customLocal = customLoaded
    }

    val customRows: List<PersonalizationSubscriptionRow> get() = rows

    fun isOn(toggle: SubscriptionToggle): Boolean = toggle.flags.any { local[it] == true }

    fun isOn(row: PersonalizationSubscriptionRow): Boolean = customLocal[row.id] == true

    /**
     * The customer turned [toggle] on or off. `true` — it was the last service channel that was on, and now
     * none is: the screen warns.
     */
    fun set(toggle: SubscriptionToggle, on: Boolean): Boolean {
        local = local + toggle.flags.associateWith { on }
        return !on && toggle.section == PersonalizationSubscriptionSection.SERVICE && !anyServiceOn()
    }

    /** The host's row [id] turned on or off; `true` as in [set]. */
    fun setCustom(id: String, on: Boolean): Boolean {
        val row = rows.firstOrNull { it.id == id } ?: return false
        customLocal = customLocal + (id to on)
        return !on && row.section == PersonalizationSubscriptionSection.SERVICE && !anyServiceOn()
    }

    /**
     * «Unsubscribe from all»: every mass and triggered flag of every channel off, and the host's rows of
     * Promo and Other; service ones stay.
     */
    fun unsubscribeAll() {
        local = local + SubscriptionFlag.MAILINGS.associateWith { false }
        customLocal = customLocal + rows.filter { it.section != PersonalizationSubscriptionSection.SERVICE }.associate { it.id to false }
    }

    /** Is any service channel on: the kit's and the host's service rows. */
    fun anyServiceOn(): Boolean =
        SubscriptionToggle.values().any { it.section == PersonalizationSubscriptionSection.SERVICE && isOn(it) } ||
            rows.any { it.section == PersonalizationSubscriptionSection.SERVICE && isOn(it) }

    /** The flags that differ from the server's, with their new values. */
    fun flagChanges(): Map<SubscriptionFlag, Boolean> = local.filter { (flag, value) -> loaded[flag] != value }

    /** The host's rows that differ from their saved values, by id, in the rows' order. */
    fun customChanges(): Map<String, Boolean> =
        rows.mapNotNull { row -> customLocal[row.id]?.takeIf { it != customLoaded[row.id] }?.let { row.id to it } }.toMap()

    val hasChanges: Boolean get() = flagChanges().isNotEmpty() || customChanges().isNotEmpty()

    /** What Save sends: taken when it is pressed, so a switch moved while the request is out stays a change. */
    class Snapshot(val flags: Map<SubscriptionFlag, Boolean>, val custom: Map<String, Boolean>)

    fun snapshot(): Snapshot = Snapshot(local, customLocal)

    /** `manage` went through: the flags sent are what is saved now. */
    fun commitFlags(snapshot: Snapshot) {
        loaded = snapshot.flags
    }

    /** The host's rows went to the host: their values sent are what is saved now. */
    fun commitCustom(snapshot: Snapshot) {
        customLoaded = snapshot.custom
    }
}

/**
 * Where the subscriptions screen reads and writes the subscriptions; [check] and [manage] answer on any thread.
 *
 * The namespace `sdk.subscriptions` runs on the new core only (the bridges), and an app lives on the legacy
 * one. There the screen sends the same `GET subscriptions/check` and `POST subscriptions/manage` as the
 * instance's legacy requests — with the shop, the device and the session, after `/init`, as
 * `manageSubscription` does — and gets the same errors as the namespace ([BridgeErrors]), but one: the
 * server's «Client not found» ([isClientNotFound]) is a new customer with every flag off.
 */
internal interface SubscriptionsSource {

    fun check(done: (SdkResult<SubscriptionStatus>) -> Unit)

    /** [changes] only: a flag left out is not sent. */
    fun manage(changes: Map<SubscriptionFlag, Boolean>, done: (SdkResult<Unit>) -> Unit)

    companion object {
        const val CHECK_PATH = "subscriptions/check"

        /**
         * The `message` of the server's answer to `subscriptions/check` for a device it does not know:
         * `400 {"status": "error", "message": "Client not found"}`.
         */
        const val CLIENT_NOT_FOUND = "Client not found"

        /**
         * Is the answer outside `2xx` with the status [code] and the body [body] the server's «Client not
         * found»: `400` and an object whose `message` is [CLIENT_NOT_FOUND], exactly. Anything else — another
         * status, another message, a body that is not an object — is not.
         */
        fun isClientNotFound(code: Int, body: String?): Boolean {
            if (code != HTTP_BAD_REQUEST || body.isNullOrEmpty()) return false
            val answer = try {
                JSONObject(body)
            } catch (e: JSONException) {
                return false
            }
            return answer.opt("message") == CLIENT_NOT_FOUND
        }

        private const val HTTP_BAD_REQUEST = 400

        /**
         * The source of [sdk]'s core: the namespace on the new one, the legacy requests on the legacy one. An
         * instance not initialized yet has no core: both calls fail with [SdkError.NotInitialized] at once,
         * without a request — the legacy requests would throw there, and the namespace refuses the same way.
         */
        @OptIn(BridgeApi::class)
        fun of(sdk: SDK): SubscriptionsSource {
            val core = sdk.core ?: return NOT_INITIALIZED
            return if (core.isV2) namespace(sdk.subscriptions) else legacy(sdk)
        }

        /** The source of an instance not initialized yet: every call fails with [SdkError.NotInitialized]. */
        private val NOT_INITIALIZED = object : SubscriptionsSource {
            override fun check(done: (SdkResult<SubscriptionStatus>) -> Unit) = done(SdkResult.Failure(SdkError.NotInitialized))

            override fun manage(changes: Map<SubscriptionFlag, Boolean>, done: (SdkResult<Unit>) -> Unit) =
                done(SdkResult.Failure(SdkError.NotInitialized))
        }

        /**
         * `sdk.subscriptions` of the new core. It hands an answer outside `2xx` without its body
         * ([SdkError.Http]), so «Client not found» stays an error here.
         */
        @OptIn(BridgeApi::class)
        fun namespace(api: SubscriptionsApi): SubscriptionsSource = object : SubscriptionsSource {
            override fun check(done: (SdkResult<SubscriptionStatus>) -> Unit) =
                api.check(CompletionListener<SubscriptionStatus> { done(it) })

            override fun manage(changes: Map<SubscriptionFlag, Boolean>, done: (SdkResult<Unit>) -> Unit) =
                api.manage(SubscriptionFlag.request(changes), CompletionListener<Unit> { done(it) })
        }

        /**
         * The same requests through the legacy core of [sdk]; an answer that is not an object is
         * [SdkError.Decoding]. The old listener gets the status and the body of an answer outside `2xx`
         * (`onError(code, msg)`): «Client not found» ([isClientNotFound]) succeeds with [SubscriptionStatus]
         * as it is by default — `exists = false`, every flag off; any other failure is [BridgeErrors.errorOf] it.
         */
        @OptIn(BridgeApi::class)
        @Suppress("DEPRECATION")
        fun legacy(sdk: SDK): SubscriptionsSource = object : SubscriptionsSource {
            override fun check(done: (SdkResult<SubscriptionStatus>) -> Unit) =
                sdk.getAsync(CHECK_PATH, JSONObject(), object : OnApiCallbackListener() {
                    override fun onSuccess(response: JSONObject?) = done(read(response))

                    override fun onSuccess(response: JSONArray) = done(read(response))

                    override fun onError(code: Int, msg: String?) = done(
                        if (isClientNotFound(code, msg)) {
                            SdkResult.Success(SubscriptionStatus())
                        } else {
                            SdkResult.Failure(BridgeErrors.errorOf(code, msg))
                        }
                    )
                })

            private fun read(body: Any?): SdkResult<SubscriptionStatus> =
                SubscriptionsApiImpl.readStatus(body)?.let { SdkResult.Success(it) } ?: SdkResult.Failure(SdkError.Decoding)

            override fun manage(changes: Map<SubscriptionFlag, Boolean>, done: (SdkResult<Unit>) -> Unit) =
                sdk.manageSubscription(
                    email = null,
                    phone = null,
                    subscriptions = HashMap(changes.mapKeys { it.key.key }),
                    listener = BridgeErrors.listener { result ->
                        done(
                            when (result) {
                                is SdkResult.Success -> SdkResult.Success(Unit)
                                is SdkResult.Failure -> result
                            }
                        )
                    }
                )
        }
    }
}
