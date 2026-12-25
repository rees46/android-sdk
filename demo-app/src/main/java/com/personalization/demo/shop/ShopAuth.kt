package com.personalization.demo.shop

import android.util.Log
import android.view.View
import android.widget.FrameLayout
import com.personalization.SDK
import com.personalization.api.OnApiCallbackListener
import com.personalization.api.params.ProfileParams
import com.personalization.core.SdkError
import com.personalization.core.SdkException
import com.personalization.ui.widgets.PersonalizationAccountProfile
import com.personalization.ui.widgets.PersonalizationAuthPurpose
import com.personalization.ui.widgets.PersonalizationAuthResult
import com.personalization.ui.widgets.PersonalizationAuthSource
import com.personalization.ui.widgets.PersonalizationLoginScreen
import com.personalization.ui.widgets.PersonalizationLoyaltyAuthSource
import com.personalization.ui.widgets.PersonalizationProfileForm
import com.personalization.ui.widgets.PersonalizationProfileSaveResult
import com.personalization.ui.widgets.PersonalizationRegistrationForm
import com.personalization.ui.widgets.PersonalizationRegistrationScreen
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import kotlin.coroutines.resume

/** The code the demo's stub takes for a wrong one; any other whole code is right. */
internal const val WRONG_DEMO_CODE = "000000"

/** How long the stub "sends" and "checks" a code, so the screens show their loaders. */
internal const val DEMO_AUTH_DELAY_MS = 500L

/** The hint under the demo's login and registration forms on the stub: no SMS goes anywhere. */
internal const val DEMO_CODE_NOTE = "Demo: no SMS is sent. Any 6 digits sign you in; 000000 is a wrong code."

/**
 * The demo's source of codes, without any network: a code "goes" in [delayMs], and [WRONG_DEMO_CODE] is wrong while
 * any other is right. The shop's screens take it when local.properties has no `shop.secret`; with it they are on the
 * loyalty program's OTP, the kit's [PersonalizationLoyaltyAuthSource] ([shopCodesOf]).
 */
internal class DemoAuthSource(private val delayMs: Long = DEMO_AUTH_DELAY_MS) : PersonalizationAuthSource {

    override suspend fun sendCode(phone: String, purpose: PersonalizationAuthPurpose): PersonalizationAuthResult {
        delay(delayMs)
        return PersonalizationAuthResult.Ok
    }

    override suspend fun checkCode(
        phone: String,
        code: String,
        purpose: PersonalizationAuthPurpose,
        form: PersonalizationRegistrationForm?
    ): PersonalizationAuthResult {
        delay(delayMs)
        return if (code == WRONG_DEMO_CODE) PersonalizationAuthResult.WrongCode else PersonalizationAuthResult.Ok
    }
}

/**
 * How many digits a code of the loyalty program's OTP has: the loyalty app waits for 4 (the documentation's example
 * shows 5). The one place to change it.
 */
internal const val LOYALTY_CODE_LENGTH = 4

/** How many digits a code of the demo's stub has: the kit's default. */
internal const val DEMO_CODE_LENGTH = 6

/**
 * The codes of the shop's login and registration: who sends and checks them, how many digits they have, and the
 * hint under the forms (`null` — none).
 */
internal class ShopCodes(val source: PersonalizationAuthSource, val length: Int, val note: String?)

/**
 * With the shop's [secret] (`shop.secret` of local.properties, see [shopSecretOrNull]) — the loyalty program's OTP
 * through the SDK, [loyalty] of the secret (the kit's [PersonalizationLoyaltyAuthSource]): a real SMS, a code of
 * [LOYALTY_CODE_LENGTH] digits, no hint. Without it — the demo's stub, as before: no SMS, [DEMO_CODE_LENGTH] digits,
 * the hint [DEMO_CODE_NOTE]. A clean clone has no secret: the stub. The secret is the server's: a real app keeps it
 * on its backend, the demo takes it from local.properties to show the server path. It is never logged.
 */
internal fun shopCodesOf(secret: String?, loyalty: (secret: String) -> PersonalizationAuthSource): ShopCodes =
    if (secret.isNullOrBlank()) {
        ShopCodes(DemoAuthSource(), DEMO_CODE_LENGTH, DEMO_CODE_NOTE)
    } else {
        ShopCodes(loyalty(secret), LOYALTY_CODE_LENGTH, note = null)
    }

/**
 * An error of the codes for the log: the kind of the SDK's failure ([SdkException]: `HTTP <code>` or the error's kind)
 * or the class of the exception — never a message: the error's may be the server's text, an exception's of the
 * network may carry the request's URL with the secret, the phone and the code.
 */
internal fun authErrorLog(error: PersonalizationAuthResult.Error): String =
    (error.cause as? SdkException)?.error?.let(::sdkErrorKind) ?: error.cause?.javaClass?.simpleName ?: "error"

private fun sdkErrorKind(error: SdkError): String =
    if (error is SdkError.Http) "HTTP ${error.code}" else error.javaClass.simpleName

/**
 * The demo's check of a phone, the same on the four platforms: empty — "Enter your phone number", 10 to 15 digits —
 * good, any other — "Enter a valid phone number".
 */
internal fun demoPhoneError(raw: String): String? {
    if (raw.isBlank()) return DEMO_EMPTY_PHONE_TEXT
    val digits = raw.count(Char::isDigit)
    return if (digits in DEMO_PHONE_DIGITS) null else DEMO_INVALID_PHONE_TEXT
}

internal const val DEMO_EMPTY_PHONE_TEXT = "Enter your phone number"
internal const val DEMO_INVALID_PHONE_TEXT = "Enter a valid phone number"

/** How many digits a phone has, with the country code: E.164 allows 15 at most, a national number has 10. */
internal val DEMO_PHONE_DIGITS = 10..15

/** The phone on the code step: a Russian number of 11 digits as "+7 (912) 345-67-89", any other as typed. */
internal fun demoPhoneText(raw: String): String {
    val digits = raw.filter(Char::isDigit)
    if (digits.length != 11 || (digits[0] != '7' && digits[0] != '8')) return raw
    return "+7 (${digits.substring(1, 4)}) ${digits.substring(4, 7)}-${digits.substring(7, 9)}-${digits.substring(9, 11)}"
}

/**
 * The customer signed in on this device: the phone, and after a registration or Personal info the first name, the last
 * name and the e-mail. The phone may be empty only after Personal info, which never lets the first name go.
 * [confirmedPhone] is the phone confirmed by the code of the sign-in or the registration; Personal info changes
 * [phone] and never it. `null` — the phone is the confirmed one (a record of before Personal info kept no other).
 */
internal data class ShopUser(
    val phone: String,
    val firstName: String? = null,
    val lastName: String? = null,
    val email: String? = null,
    val confirmedPhone: String? = null
) {
    /** The first and the last name together; `null` — neither. */
    val name: String?
        get() = listOfNotNull(firstName, lastName).joinToString(" ").trim().takeIf { it.isNotEmpty() }

    /**
     * Who this is: the digits of the phone confirmed by a code, a Russian 8 of 11 digits as 7 (the code step shows
     * 8 912… as +7 912…). Personal info does not make another customer.
     */
    val customer: String
        get() = digitsOf(confirmedPhone ?: phone)

    /** The phone is the confirmed one, in any of its forms (the same digits); an empty phone is not confirmed. */
    val phoneConfirmed: Boolean
        get() = digitsOf(phone).isNotEmpty() && digitsOf(phone) == customer

    private fun digitsOf(phone: String): String {
        val digits = phone.filter(Char::isDigit)
        return if (digits.length == RUSSIAN_LENGTH && digits[0] == '8') "7" + digits.substring(1) else digits
    }

    private companion object {
        const val RUSSIAN_LENGTH = 11
    }
}

/**
 * Who is signed in to the demo shop, kept on the device as JSON under [KEY] next to the cart. "Log out" forgets it
 * and only it: the device's favorites, cart and orders stay, `deleteUserCredentials` is not called. A stored value
 * that does not parse is no one; the log gets the kind of the failure only, never the value.
 */
internal class ShopSession(private val storage: ShopStorage, private val log: (String) -> Unit = {}) {

    private val listeners = mutableListOf<() -> Unit>()

    var user: ShopUser? = read()
        private set

    /** Signed in by a code: the phone only, confirmed by it. */
    fun signIn(phone: String) = save(ShopUser(phone, confirmedPhone = phone))

    /** Registered: the phone (confirmed by the code), the name (as the first name: the form has one) and the e-mail. */
    fun register(form: PersonalizationRegistrationForm) = save(
        ShopUser(
            form.phone,
            firstName = form.name.takeIf { it.isNotBlank() },
            email = form.email?.takeIf { it.isNotBlank() },
            confirmedPhone = form.phone
        )
    )

    /**
     * Personal info saved: the customer is what the form says now; an empty field keeps nothing. The confirmed phone
     * stays the one of the code: a new phone is not confirmed, the confirmed one typed again is.
     */
    fun update(form: PersonalizationProfileForm) = save(
        ShopUser(
            phone = form.phone.trim(),
            firstName = form.firstName.trim().takeIf { it.isNotEmpty() },
            lastName = form.lastName.trim().takeIf { it.isNotEmpty() },
            email = form.email.trim().takeIf { it.isNotEmpty() },
            confirmedPhone = user?.let { it.confirmedPhone ?: it.phone }
        )
    )

    fun logout() {
        user = null
        storage.remove(KEY)
        listeners.toList().forEach { it() }
    }

    fun addListener(listener: () -> Unit) {
        listeners += listener
    }

    fun removeListener(listener: () -> Unit) {
        listeners -= listener
    }

    private fun save(next: ShopUser) {
        user = next
        storage.write(KEY, toJson(next))
        listeners.toList().forEach { it() }
    }

    private fun read(): ShopUser? {
        val text = try {
            storage.read(KEY)
        } catch (error: Exception) {
            // Only the kind of the error: its message may carry the stored phone, name or e-mail.
            log("session: the stored value cannot be read (${error.javaClass.simpleName}), no one is signed in")
            null
        } ?: return null
        return try {
            fromJson(text)
        } catch (error: Exception) {
            log("session: the stored value does not parse, no one is signed in")
            null
        }
    }

    companion object {
        const val KEY = "demo_shop_user"

        fun toJson(user: ShopUser): String = JSONObject().apply {
            put("phone", user.phone)
            user.firstName?.let { put(FIRST_NAME, it) }
            user.lastName?.let { put(LAST_NAME, it) }
            user.email?.let { put("email", it) }
            user.confirmedPhone?.let { put(CONFIRMED_PHONE, it) }
        }.toString()

        /**
         * The stored customer. A record of before Personal info has one `name`, the registration's: it is the first
         * name, and no confirmed phone: its phone is the confirmed one. No phone and no first name — no one.
         */
        fun fromJson(text: String): ShopUser? {
            val json = JSONObject(text)
            fun text(key: String) = json.optString(key).trim().takeIf { it.isNotEmpty() }
            val phone = text("phone")
            val firstName = text(FIRST_NAME) ?: text(OLD_NAME)
            if (phone == null && firstName == null) return null
            return ShopUser(
                phone = phone.orEmpty(),
                firstName = firstName,
                lastName = text(LAST_NAME),
                email = text("email"),
                confirmedPhone = text(CONFIRMED_PHONE) ?: phone
            )
        }

        private const val FIRST_NAME = "first_name"
        private const val LAST_NAME = "last_name"
        private const val CONFIRMED_PHONE = "confirmed_phone"

        /** The one name of a record of before Personal info. */
        private const val OLD_NAME = "name"
    }
}

/**
 * Where the demo writes the customer's profile on a sign-in and on Personal info: an interface, so the flow is tested
 * with a fake.
 */
internal interface ShopProfile {
    /** Writes what there is; `null` — not sent. Not waited for: the sign-in goes on whatever the server says. */
    fun set(phone: String?, email: String?, firstName: String?, lastName: String? = null)

    /** Writes what there is, as [set], and waits for the server: `true` — saved, `false` — an error or no answer. */
    suspend fun save(phone: String?, email: String?, firstName: String?, lastName: String?): Boolean
}

/**
 * The profile through the SDK: `profile/set` with the phone, the e-mail, the first and the last name, as the loyalty
 * app's profile has them. The demo runs on the SDK's legacy core, where the `sdk.profile.set` namespace is not served
 * (`NotInitialized`), so it is the legacy core's call of the same request, `sdk.profile(ProfileParams)`. A failure
 * is only logged, without the customer's data.
 */
internal class SdkShopProfile(private val sdk: SDK) : ShopProfile {

    override fun set(phone: String?, email: String?, firstName: String?, lastName: String?) =
        send(phone, email, firstName, lastName) {}

    override suspend fun save(phone: String?, email: String?, firstName: String?, lastName: String?): Boolean =
        withTimeoutOrNull(SAVE_TIMEOUT_MS) {
            suspendCancellableCoroutine { answer ->
                send(phone, email, firstName, lastName) { saved -> if (answer.isActive) answer.resume(saved) }
            }
        } ?: false.also { Log.w(TAG, "profile set: no answer in ${SAVE_TIMEOUT_MS / 1000} s") }

    private fun send(phone: String?, email: String?, firstName: String?, lastName: String?, done: (saved: Boolean) -> Unit) {
        val params = ProfileParams.Builder().apply {
            phone?.let { put(PHONE, it) }
            email?.let { put(EMAIL, it) }
            firstName?.let { put(FIRST_NAME, it) }
            lastName?.let { put(LAST_NAME, it) }
        }.build()
        val fields = listOfNotNull(phone?.let { PHONE }, email?.let { EMAIL }, firstName?.let { FIRST_NAME }, lastName?.let { LAST_NAME })
        sdk.profile(params, object : OnApiCallbackListener() {
            override fun onSuccess(response: JSONObject?) {
                Log.d(TAG, "profile set: $fields")
                done(true)
            }

            override fun onError(code: Int, msg: String?) {
                Log.w(TAG, "profile set failed: $code, fields $fields")
                done(false)
            }
        })
    }

    private companion object {
        const val TAG = "ShopProfile"
        const val SAVE_TIMEOUT_MS = 30_000L
        const val PHONE = "phone"
        const val EMAIL = "email"
        const val FIRST_NAME = "first_name"
        const val LAST_NAME = "last_name"
    }
}

/**
 * The demo's sign-in: the session on the device and the profile through the SDK. A signed-in customer writes the
 * phone; a registered one the phone, the e-mail (when given) and the name. "Log out" forgets the session only.
 */
internal class ShopAuth(
    val session: ShopSession,
    private val profile: ShopProfile,
    /**
     * Where Personal info's save runs: the shop's, not the screen's, so leaving the screen or a rotation before the
     * server's answer does not lose the device's record.
     */
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
) {

    fun signedIn(phone: String) {
        session.signIn(phone)
        profile.set(phone = phone, email = null, firstName = null)
    }

    fun registered(form: PersonalizationRegistrationForm) {
        session.register(form)
        val user = session.user ?: return
        profile.set(phone = user.phone, email = user.email, firstName = user.firstName)
    }

    /**
     * Personal info's save: the SDK's profile gets the first name, the last name, the e-mail and the phone. The last
     * name always goes, an emptied one as "": the server writes the empty string. An emptied e-mail or phone is not
     * sent: without the shop's secret the server does not erase them, and the SDK's new core answers an empty one with
     * `invalidArgument`, which would fail the whole save; the record on the device drops them. The save waits for the
     * server; after its answer the customer on the device becomes what the form says, but only if the same customer
     * is still signed in: signed out meanwhile — [NOT_SIGNED_IN_TEXT], another customer signed in —
     * [CUSTOMER_CHANGED_TEXT], and the device keeps what it has. The server's error — the kit's own text, nothing kept.
     *
     * [customer] — the one Personal info was opened for ([ShopUser.customer]): a screen of another customer than the
     * signed-in one sends and keeps nothing, whatever the stack shows. The save runs in the shop's [scope]: the
     * screen gone before the answer, the record is still written (with the same check), only the answer is not read.
     */
    suspend fun saveProfile(form: PersonalizationProfileForm, customer: String?): PersonalizationProfileSaveResult =
        scope.async { save(form, customer) }.await()

    private suspend fun save(form: PersonalizationProfileForm, customer: String?): PersonalizationProfileSaveResult {
        val signedIn = session.user?.customer ?: return PersonalizationProfileSaveResult.Error(NOT_SIGNED_IN_TEXT)
        if (customer == null || signedIn != customer) return PersonalizationProfileSaveResult.Error(CUSTOMER_CHANGED_TEXT)
        fun value(text: String) = text.trim().takeIf { it.isNotEmpty() }
        val saved = profile.save(
            phone = value(form.phone),
            email = value(form.email),
            firstName = value(form.firstName),
            // Always sent: "" erases it on the server. The e-mail and the phone above are not (see the KDoc).
            lastName = form.lastName.trim()
        )
        val now = session.user ?: return PersonalizationProfileSaveResult.Error(NOT_SIGNED_IN_TEXT)
        if (now.customer != customer) return PersonalizationProfileSaveResult.Error(CUSTOMER_CHANGED_TEXT)
        if (!saved) return PersonalizationProfileSaveResult.Error()
        session.update(form)
        return PersonalizationProfileSaveResult.Ok
    }

    fun logout() = session.logout()

    companion object {
        const val NOT_SIGNED_IN_TEXT = "Log in to save the profile"
        const val CUSTOMER_CHANGED_TEXT = "Another customer has signed in, the profile was not saved"
    }
}

/**
 * Personal info's data of the signed-in customer: the first and the last name, the phone and the e-mail as kept on the
 * device. Whether the phone is confirmed — [ShopUser.phoneConfirmed]; the demo has no confirmation of an e-mail.
 */
internal fun profileFormOf(user: ShopUser?): PersonalizationProfileForm? = user?.let {
    PersonalizationProfileForm(
        firstName = it.firstName.orEmpty(),
        lastName = it.lastName.orEmpty(),
        phone = it.phone,
        email = it.email.orEmpty()
    )
}

/** What an open Personal info does as the session changes. */
internal sealed class ProfileEditUpdate {
    /** Signed out, or another customer signed in: the screen goes, it never shows or saves one customer for another. */
    object Close : ProfileEditUpdate()

    /** The same customer: these data in the fields, the phone confirmed while it is the one of the code. */
    data class Show(val form: PersonalizationProfileForm, val phoneVerified: Boolean) : ProfileEditUpdate()
}

/** Personal info opened for [openedFor] ([ShopUser.customer]) and the session's [user] now. */
internal fun profileEditUpdate(openedFor: String?, user: ShopUser?): ProfileEditUpdate =
    if (user == null || user.customer != openedFor) {
        ProfileEditUpdate.Close
    } else {
        ProfileEditUpdate.Show(
            PersonalizationProfileForm(user.firstName.orEmpty(), user.lastName.orEmpty(), user.phone, user.email.orEmpty()),
            phoneVerified = user.phoneConfirmed
        )
    }

/** What Account shows: the profile card of the signed-in customer, or "Log in" in its place. */
internal data class AccountState(val profile: PersonalizationAccountProfile?, val signedIn: Boolean)

/**
 * A customer with a name: the first and the last name and the phone under it; with the phone only: the phone. No one:
 * "Log in". The card's pencil is [onEdit] — Personal info.
 */
internal fun accountStateOf(user: ShopUser?, onEdit: (() -> Unit)? = null): AccountState {
    user ?: return AccountState(profile = null, signedIn = false)
    val name = user.name
    return AccountState(
        profile = PersonalizationAccountProfile(
            name = name ?: user.phone,
            details = user.phone.takeIf { name != null && it.isNotBlank() },
            onEdit = onEdit
        ),
        signedIn = true
    )
}

/**
 * Log in (Figma, page PersonalAccount: Login / Form and the code): the kit's login screen on the shop's codes
 * ([DemoShop.codes]: the loyalty program's OTP with the shop's secret, else the demo's stub), the code as long as
 * theirs. A signed-in customer goes back to Account; "Create an account" opens the registration. It reports its own
 * code `login`. The system back on the code step is the phone step again (the kit's screen does that itself).
 */
internal class ShopLogin(private val shop: DemoShop) : ShopScreen {

    private val screen = PersonalizationLoginScreen(shop.context).apply {
        shopId = shop.shopId
        source = shop.codes.source
        codeField.length = shop.codes.length
        validatePhone = ::demoPhoneError
        formatPhone = ::demoPhoneText
        noteText = shop.codes.note
        onBack = { shop.close() }
        onRegister = { shop.open(ShopRoute.Registration) }
        onSignedIn = { phone -> shop.signedIn(phone) }
        onError = { error -> Log.w(TAG, "login: ${authErrorLog(error)}") }
    }

    override val view: View = FrameLayout(shop.context).apply {
        setBackgroundColor(context.pageBackground())
        addView(screen, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        // The Header above takes the status bar; the screen keeps clear of the navigation bar and the keyboard.
        onSystemBars { _, bottom -> setPadding(0, 0, 0, bottom) }
    }

    override fun onBack(): Boolean = screen.back()

    private companion object {
        const val TAG = "ShopLogin"
    }
}

/**
 * Sign up (Figma, page PersonalAccount: Registration / Form, the code and Success): the kit's registration screen on
 * the shop's codes, as Log in. Continue of the success keeps the customer's phone, name and e-mail and goes back to
 * Account. It reports its own code `registration`.
 */
internal class ShopRegistration(private val shop: DemoShop) : ShopScreen {

    private val screen = PersonalizationRegistrationScreen(shop.context).apply {
        shopId = shop.shopId
        source = shop.codes.source
        codeField.length = shop.codes.length
        validatePhone = ::demoPhoneError
        formatPhone = ::demoPhoneText
        noteText = shop.codes.note
        onBack = { shop.close() }
        onRegistered = { form -> shop.registered(form) }
        onError = { error -> Log.w(TAG, "registration: ${authErrorLog(error)}") }
    }

    override val view: View = FrameLayout(shop.context).apply {
        setBackgroundColor(context.pageBackground())
        addView(screen, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        onSystemBars { _, bottom -> setPadding(0, 0, 0, bottom) }
    }

    override fun onBack(): Boolean = screen.back()

    private companion object {
        const val TAG = "ShopRegistration"
    }
}
