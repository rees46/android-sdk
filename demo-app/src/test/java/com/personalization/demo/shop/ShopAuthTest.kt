package com.personalization.demo.shop

import com.personalization.core.SdkError
import com.personalization.core.SdkException
import com.personalization.ui.widgets.PersonalizationAuthPurpose
import com.personalization.ui.widgets.PersonalizationAuthResult
import com.personalization.ui.widgets.PersonalizationAuthSource
import com.personalization.ui.widgets.PersonalizationProfileForm
import com.personalization.ui.widgets.PersonalizationProfileSaveResult
import com.personalization.ui.widgets.PersonalizationRegistrationForm
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The demo's sign-in: the stub of codes, the customer kept on the device, the profile written with what there is,
 * Personal info's data and save, and Account following who is signed in.
 */
class ShopAuthTest {

    /** One write of the profile: what went, `null` — not sent. */
    private data class ProfileSet(val phone: String?, val email: String?, val firstName: String?, val lastName: String? = null)

    /**
     * The profile on the server: every write in [sets], a set's and a save's alike. A save answers at once with
     * [saves], or, with [deferred], waits for [answer].
     */
    private class FakeProfile : ShopProfile {
        val sets = mutableListOf<ProfileSet>()
        var saves = true
        var deferred = false
        private var pending: CompletableDeferred<Boolean>? = null

        override fun set(phone: String?, email: String?, firstName: String?, lastName: String?) {
            sets += ProfileSet(phone, email, firstName, lastName)
        }

        override suspend fun save(phone: String?, email: String?, firstName: String?, lastName: String?): Boolean {
            sets += ProfileSet(phone, email, firstName, lastName)
            if (!deferred) return saves
            return CompletableDeferred<Boolean>().also { pending = it }.await()
        }

        fun answer(saved: Boolean) {
            checkNotNull(pending).complete(saved)
        }
    }

    private val storage = MemoryStorage()
    private val logs = mutableListOf<String>()
    private val session = ShopSession(storage, log = { logs += it })
    private val profile = FakeProfile()
    private val auth = ShopAuth(session, profile, CoroutineScope(Dispatchers.Unconfined))

    /** The customer of the tests' sign-ins: Personal info opened for them. */
    private val anna = "79123456789"

    // --- The stub --------------------------------------------------------------------------------------------

    @Test
    fun `the stub sends a code for both purposes`() = runBlocking {
        val source = DemoAuthSource(delayMs = 0)
        assertEquals(PersonalizationAuthResult.Ok, source.sendCode("79123456789", PersonalizationAuthPurpose.LOGIN))
        assertEquals(PersonalizationAuthResult.Ok, source.sendCode("79123456789", PersonalizationAuthPurpose.REGISTRATION))
    }

    @Test
    fun `the stub takes 000000 for a wrong code and any other for a right one`() = runBlocking {
        val source = DemoAuthSource(delayMs = 0)
        PersonalizationAuthPurpose.values().forEach { purpose ->
            val form = PersonalizationRegistrationForm("Anna", "79123456789", null, newsletter = false)
                .takeIf { purpose == PersonalizationAuthPurpose.REGISTRATION }
            assertEquals(PersonalizationAuthResult.WrongCode, source.checkCode("79123456789", WRONG_DEMO_CODE, purpose, form))
            assertEquals(PersonalizationAuthResult.Ok, source.checkCode("79123456789", "123456", purpose, form))
            assertEquals(PersonalizationAuthResult.Ok, source.checkCode("79123456789", "000001", purpose, form))
        }
        assertEquals("000000", WRONG_DEMO_CODE)
    }

    @Test
    fun `the stub answers after half a second, so the screens show their loaders`() = runBlocking {
        assertEquals(500L, DEMO_AUTH_DELAY_MS)
        val source = DemoAuthSource()
        assertNull(withTimeoutOrNull(200) { source.sendCode("79123456789", PersonalizationAuthPurpose.LOGIN) })
        assertNull(withTimeoutOrNull(200) { source.checkCode("79123456789", "123456", PersonalizationAuthPurpose.LOGIN, null) })
        assertEquals(PersonalizationAuthResult.Ok, source.sendCode("79123456789", PersonalizationAuthPurpose.LOGIN))
    }

    @Test
    fun `the note under the forms says no SMS goes and 000000 is wrong`() {
        assertTrue(DEMO_CODE_NOTE.contains("no SMS"))
        assertTrue(DEMO_CODE_NOTE.contains(WRONG_DEMO_CODE))
    }

    // --- The codes: the loyalty program's OTP with the shop's secret, the stub without it ---------------------

    /** A source that is not the stub: what the kit's loyalty source stands for here. */
    private object ServerSource : PersonalizationAuthSource {
        override suspend fun sendCode(phone: String, purpose: PersonalizationAuthPurpose) = PersonalizationAuthResult.Ok
        override suspend fun checkCode(
            phone: String,
            code: String,
            purpose: PersonalizationAuthPurpose,
            form: PersonalizationRegistrationForm?
        ) = PersonalizationAuthResult.Ok
    }

    @Test
    fun `with the shop's secret the codes are the loyalty program's — of that secret, 4 digits, no hint`() {
        val given = mutableListOf<String>()
        val codes = shopCodesOf("the-secret") { secret -> given += secret; ServerSource }
        assertEquals(listOf("the-secret"), given)
        assertTrue(codes.source === ServerSource)
        assertEquals(4, codes.length)
        assertEquals(LOYALTY_CODE_LENGTH, codes.length)
        assertNull(codes.note)
    }

    @Test
    fun `without a secret — none, empty or the placeholder of build gradle — the codes are the stub, as before`() {
        listOf(null, "", "   ", shopSecretOrNull(SHOP_SECRET_PLACEHOLDER), shopSecretOrNull("  ")).forEach { secret ->
            val codes = shopCodesOf(secret) { error("no loyalty source without a secret") }
            assertTrue("$secret", codes.source is DemoAuthSource)
            assertEquals(6, codes.length)
            assertEquals(DEMO_CODE_LENGTH, codes.length)
            assertEquals(DEMO_CODE_NOTE, codes.note)
        }
    }

    @Test
    fun `an error of the codes goes to the log as its kind only — no server text, network text, phone, code or secret`() {
        val phone = "79123456789"
        val message = "Parameter `identifier` is missing or empty: $phone 1234 the-secret"
        val url = "https://api.example/loyalty/otp/check?shop_secret=the-secret&identifier=$phone&event=login&code=1234"
        val lines = listOf(
            authErrorLog(PersonalizationAuthResult.Error(message, SdkException(SdkError.Http(400)))),
            authErrorLog(PersonalizationAuthResult.Error("The shop's secret was not accepted", SdkException(SdkError.Http(403)))),
            authErrorLog(PersonalizationAuthResult.Error(null, SdkException(SdkError.Timeout))),
            authErrorLog(PersonalizationAuthResult.Error(null, SdkException(SdkError.Network))),
            authErrorLog(PersonalizationAuthResult.Error(null, java.io.IOException("failed to connect to $url"))),
            authErrorLog(PersonalizationAuthResult.Error(message, IllegalStateException(message))),
            authErrorLog(PersonalizationAuthResult.Error(message)),
        )
        assertEquals(listOf("HTTP 400", "HTTP 403", "Timeout", "Network", "IOException", "IllegalStateException", "error"), lines)
        lines.forEach { line ->
            listOf(phone, "1234", "the-secret", "identifier", "http", "connect").forEach { assertFalse(line, line.contains(it)) }
        }
    }

    @Test
    fun `a Russian number shows as +7 (912) 345-67-89, any other as typed`() {
        assertEquals("+7 (912) 345-67-89", demoPhoneText("79123456789"))
        assertEquals("+7 (912) 345-67-89", demoPhoneText("8 912 345 67 89"))
        assertEquals("+7 (912) 345-67-89", demoPhoneText("+7 (912) 345-67-89"))
        assertEquals("12345", demoPhoneText("12345"))
        assertEquals("+1 212 555 0100", demoPhoneText("+1 212 555 0100"))
    }

    @Test
    fun `the phone — empty asks for it, 10 to 15 digits pass, other lengths are not valid`() {
        assertEquals("Enter your phone number", demoPhoneError(""))
        assertEquals("Enter your phone number", demoPhoneError("   "))
        assertNull(demoPhoneError("9123456789"))
        assertNull(demoPhoneError("+7 (912) 345-67-89"))
        assertNull(demoPhoneError("+123 456 789 012 345"))
        assertEquals("Enter a valid phone number", demoPhoneError("912345678"))
        assertEquals("Enter a valid phone number", demoPhoneError("+1234567890123456"))
        assertEquals("Enter a valid phone number", demoPhoneError("phone"))
    }

    // --- The session -----------------------------------------------------------------------------------------

    @Test
    fun `no one is signed in at first`() {
        assertNull(session.user)
        assertTrue(storage.values.isEmpty())
    }

    @Test
    fun `a sign-in keeps the phone on the device, and the next launch finds it`() {
        auth.signedIn("79123456789")
        assertEquals(ShopUser("79123456789", confirmedPhone = "79123456789"), session.user)
        assertEquals(ShopUser("79123456789", confirmedPhone = "79123456789"), ShopSession(storage).user)
    }

    @Test
    fun `a registration keeps the phone, the name and the e-mail`() {
        auth.registered(PersonalizationRegistrationForm("Anna Lee", "79123456789", "anna@example.org", newsletter = true))
        val user = ShopUser("79123456789", firstName = "Anna Lee", email = "anna@example.org", confirmedPhone = "79123456789")
        assertEquals(user, session.user)
        assertEquals(user, ShopSession(storage).user)
    }

    @Test
    fun `a registration without an e-mail keeps none`() {
        auth.registered(PersonalizationRegistrationForm("Anna", "79123456789", null, newsletter = false))
        assertEquals(ShopUser("79123456789", firstName = "Anna", confirmedPhone = "79123456789"), ShopSession(storage).user)
        auth.registered(PersonalizationRegistrationForm("Anna", "79123456789", "  ", newsletter = false))
        assertEquals(ShopUser("79123456789", firstName = "Anna", confirmedPhone = "79123456789"), ShopSession(storage).user)
    }

    @Test
    fun `Log out forgets the customer on the device and only it`() {
        storage.write("demo_cart", "[]")
        auth.signedIn("79123456789")
        auth.logout()
        assertNull(session.user)
        assertNull(ShopSession(storage).user)
        assertEquals(mapOf("demo_cart" to "[]"), storage.values)
    }

    @Test
    fun `a stored value that does not parse is no one, and the log says so`() {
        storage.write(ShopSession.KEY, "{not json")
        assertNull(ShopSession(storage, log = { logs += it }).user)
        assertEquals(1, logs.size)
        storage.write(ShopSession.KEY, "{\"email\":\"anna@example.org\",\"last_name\":\"Lee\"}")
        assertNull(ShopSession(storage).user)
        storage.write(ShopSession.KEY, "{\"phone\":\"  \",\"name\":\" \"}")
        assertNull(ShopSession(storage).user)
    }

    @Test
    fun `a stored value that cannot be read leaves the log without the customer's data`() {
        val broken = object : ShopStorage {
            override fun read(key: String): String? =
                throw IllegalStateException("{\"phone\":\"79123456789\",\"name\":\"Anna Lee\",\"email\":\"anna@example.org\"}")

            override fun write(key: String, value: String) = Unit
            override fun remove(key: String) = Unit
        }
        assertNull(ShopSession(broken, log = { logs += it }).user)
        val line = logs.single()
        listOf("79123456789", "Anna", "anna@example.org").forEach { data ->
            assertFalse("the log has $data: $line", line.contains(data))
        }
        assertTrue(line.contains("IllegalStateException"))
    }

    @Test
    fun `the listeners hear a sign-in, a registration and Log out, and a removed one hears nothing`() {
        var heard = 0
        val listener: () -> Unit = { heard++ }
        session.addListener(listener)
        auth.signedIn("79123456789")
        auth.registered(PersonalizationRegistrationForm("Anna", "79123456789", null, newsletter = false))
        auth.logout()
        assertEquals(3, heard)
        session.removeListener(listener)
        auth.signedIn("79123456789")
        assertEquals(3, heard)
    }

    // --- The profile -----------------------------------------------------------------------------------------

    @Test
    fun `a sign-in writes the phone to the profile`() {
        auth.signedIn("79123456789")
        assertEquals(listOf(ProfileSet("79123456789", null, null)), profile.sets)
    }

    @Test
    fun `a registration writes the phone, the e-mail and the name`() {
        auth.registered(PersonalizationRegistrationForm("Anna Lee", "79123456789", "anna@example.org", newsletter = true))
        assertEquals(listOf(ProfileSet("79123456789", "anna@example.org", "Anna Lee")), profile.sets)
    }

    @Test
    fun `a registration without an e-mail writes no e-mail`() {
        auth.registered(PersonalizationRegistrationForm("Anna", "79123456789", null, newsletter = false))
        assertEquals(listOf(ProfileSet("79123456789", null, "Anna")), profile.sets)
    }

    @Test
    fun `Log out writes nothing to the profile`() {
        auth.signedIn("79123456789")
        profile.sets.clear()
        auth.logout()
        assertTrue(profile.sets.isEmpty())
    }

    // --- Personal info ---------------------------------------------------------------------------------------

    @Test
    fun `a record of before Personal info, with one name, reads with that name as the first name`() {
        storage.write(ShopSession.KEY, "{\"phone\":\"79123456789\",\"name\":\"Anna Lee\",\"email\":\"anna@example.org\"}")
        val user = ShopSession(storage).user
        assertEquals(ShopUser("79123456789", firstName = "Anna Lee", email = "anna@example.org", confirmedPhone = "79123456789"), user)
        assertEquals(PersonalizationProfileForm("Anna Lee", "", "79123456789", "anna@example.org"), profileFormOf(user))
    }

    @Test
    fun `Personal info starts with the signed-in customer's first and last name, phone and e-mail, empty where none`() {
        assertNull(profileFormOf(null))
        auth.signedIn("79123456789")
        assertEquals(PersonalizationProfileForm("", "", "79123456789", ""), profileFormOf(session.user))
        session.update(PersonalizationProfileForm("Anna", "Lee", "79123456789", "anna@example.org"))
        assertEquals(PersonalizationProfileForm("Anna", "Lee", "79123456789", "anna@example.org"), profileFormOf(session.user))
    }

    @Test
    fun `a save keeps the first and the last name apart on the device and writes all four to the profile`() = runBlocking {
        auth.signedIn("79123456789")
        profile.sets.clear()
        val result = auth.saveProfile(PersonalizationProfileForm("Anna", "Lee", "79123456789", "anna@example.org"), anna)
        assertEquals(PersonalizationProfileSaveResult.Ok, result)
        val user = ShopUser("79123456789", firstName = "Anna", lastName = "Lee", email = "anna@example.org", confirmedPhone = "79123456789")
        assertEquals(user, session.user)
        assertEquals(user, ShopSession(storage).user)
        assertTrue(storage.values.getValue(ShopSession.KEY).contains("\"first_name\":\"Anna\""))
        assertTrue(storage.values.getValue(ShopSession.KEY).contains("\"last_name\":\"Lee\""))
        assertEquals(listOf(ProfileSet("79123456789", "anna@example.org", "Anna", "Lee")), profile.sets)
    }

    @Test
    fun `an emptied field is kept as none — the last name goes to the profile as empty, the e-mail and the phone do not go`() = runBlocking {
        auth.registered(PersonalizationRegistrationForm("Anna", "79123456789", "anna@example.org", newsletter = false))
        session.update(PersonalizationProfileForm("Anna", "Lee", "79123456789", "anna@example.org"))
        profile.sets.clear()
        val result = auth.saveProfile(PersonalizationProfileForm("Anna", " ", "", ""), anna)
        assertEquals(PersonalizationProfileSaveResult.Ok, result)
        assertEquals(ShopUser("", firstName = "Anna", confirmedPhone = "79123456789"), session.user)
        assertEquals(ShopUser("", firstName = "Anna", confirmedPhone = "79123456789"), ShopSession(storage).user)
        assertEquals(listOf(ProfileSet(phone = null, email = null, firstName = "Anna", lastName = "")), profile.sets)
    }

    @Test
    fun `the sign-in and the registration send no last name`() {
        auth.signedIn("79123456789")
        auth.registered(PersonalizationRegistrationForm("Anna", "79123456789", null, newsletter = false))
        assertEquals(listOf<String?>(null, null), profile.sets.map { it.lastName })
    }

    @Test
    fun `a save updates Account — the first and the last name on the card, the phone under them`() = runBlocking {
        val states = mutableListOf<String?>()
        auth.signedIn("79123456789")
        session.addListener { states += accountStateOf(session.user).profile?.name?.toString() }
        auth.saveProfile(PersonalizationProfileForm("Anna", "Lee", "79123456789", ""), anna)
        assertEquals(listOf<String?>("Anna Lee"), states)
        assertEquals("79123456789", accountStateOf(session.user).profile?.details)
    }

    @Test
    fun `no one signed in — a save is an error and keeps and sends nothing`() = runBlocking {
        val result = auth.saveProfile(PersonalizationProfileForm("Anna", "Lee", "79123456789", ""), anna)
        assertEquals(PersonalizationProfileSaveResult.Error(ShopAuth.NOT_SIGNED_IN_TEXT), result)
        assertNull(session.user)
        assertTrue(profile.sets.isEmpty())
        assertTrue(storage.values.isEmpty())
    }

    @Test
    fun `the server's error — the kit's text, the device keeps what it had`() = runBlocking {
        auth.signedIn("79123456789")
        val before = session.user
        profile.saves = false
        val result = auth.saveProfile(PersonalizationProfileForm("Anna", "Lee", "79123456789", ""), anna)
        assertEquals(PersonalizationProfileSaveResult.Error(), result)
        assertEquals(before, session.user)
        assertEquals(before, ShopSession(storage).user)
    }

    @Test
    fun `signed out while the server answers — an error, nothing is written on the device`() = runBlocking {
        auth.signedIn("79123456789")
        profile.deferred = true
        val save = async(start = CoroutineStart.UNDISPATCHED) {
            auth.saveProfile(PersonalizationProfileForm("Anna", "Lee", "79123456789", ""), anna)
        }
        auth.logout()
        profile.answer(true)
        assertEquals(PersonalizationProfileSaveResult.Error(ShopAuth.NOT_SIGNED_IN_TEXT), save.await())
        assertNull(session.user)
        assertNull(ShopSession(storage).user)
    }

    @Test
    fun `another customer signed in while the server answers — an error, the second one's record stays`() = runBlocking {
        auth.signedIn("79123456789")
        profile.deferred = true
        val save = async(start = CoroutineStart.UNDISPATCHED) {
            auth.saveProfile(PersonalizationProfileForm("Anna", "Lee", "79123456789", "anna@example.org"), anna)
        }
        auth.logout()
        auth.signedIn("79000000000")
        profile.answer(true)
        assertEquals(PersonalizationProfileSaveResult.Error(ShopAuth.CUSTOMER_CHANGED_TEXT), save.await())
        val second = ShopUser("79000000000", confirmedPhone = "79000000000")
        assertEquals(second, session.user)
        assertEquals(second, ShopSession(storage).user)
    }

    @Test
    fun `the same customer still signed in when the server answers — the record is written then, not before`() = runBlocking {
        auth.signedIn("79123456789")
        profile.deferred = true
        val save = async(start = CoroutineStart.UNDISPATCHED) {
            auth.saveProfile(PersonalizationProfileForm("Anna", "Lee", "79123456789", ""), anna)
        }
        assertNull("nothing on the device before the answer", session.user?.firstName)
        profile.answer(true)
        assertEquals(PersonalizationProfileSaveResult.Ok, save.await())
        assertEquals("Anna", session.user?.firstName)
    }

    @Test
    fun `the phone is confirmed only as the one of the code — a new one saved is not, the confirmed one typed back is`() = runBlocking {
        auth.signedIn("79123456789")
        assertTrue(session.user?.phoneConfirmed == true)
        auth.saveProfile(PersonalizationProfileForm("Anna", "", "79000000000", ""), anna)
        assertFalse("a new phone, never confirmed by a code", ShopSession(storage).user?.phoneConfirmed == true)
        val opened = profileEditUpdate("79123456789", ShopSession(storage).user)
        assertEquals(false, (opened as ProfileEditUpdate.Show).phoneVerified)

        auth.saveProfile(PersonalizationProfileForm("Anna", "", "+7 (912) 345-67-89", ""), anna)
        assertTrue("the confirmed phone again, in another form", ShopSession(storage).user?.phoneConfirmed == true)
        auth.saveProfile(PersonalizationProfileForm("Anna", "", "", ""), anna)
        assertFalse("no phone is not a confirmed one", session.user?.phoneConfirmed == true)
    }

    @Test
    fun `a Personal info of another customer than the signed-in one sends and keeps nothing`() = runBlocking {
        auth.signedIn("79123456789")
        auth.logout()
        auth.signedIn("79000000000")
        profile.sets.clear()
        val result = auth.saveProfile(PersonalizationProfileForm("Anna", "Lee", "79123456789", "anna@example.org"), anna)
        assertEquals(PersonalizationProfileSaveResult.Error(ShopAuth.CUSTOMER_CHANGED_TEXT), result)
        assertTrue(profile.sets.isEmpty())
        assertEquals(ShopUser("79000000000", confirmedPhone = "79000000000"), ShopSession(storage).user)
        assertEquals(
            PersonalizationProfileSaveResult.Error(ShopAuth.CUSTOMER_CHANGED_TEXT),
            auth.saveProfile(PersonalizationProfileForm("Anna", "", "", ""), customer = null)
        )
    }

    @Test
    fun `the screen gone before the server answers — the record is still written for the same customer`() = runBlocking {
        auth.signedIn("79123456789")
        profile.deferred = true
        val screen = launch(start = CoroutineStart.UNDISPATCHED) {
            auth.saveProfile(PersonalizationProfileForm("Anna", "Lee", "79123456789", ""), anna)
        }
        screen.cancel()
        profile.answer(true)
        assertEquals("Anna", session.user?.firstName)
        assertEquals("Anna", ShopSession(storage).user?.firstName)
    }

    @Test
    fun `a phone signed in with 8 is the same customer and confirmed when typed back as +7`() = runBlocking {
        auth.signedIn("89123456789")
        assertEquals("79123456789", session.user?.customer)
        auth.saveProfile(PersonalizationProfileForm("Anna", "", "79000000000", ""), "79123456789")
        assertFalse(session.user?.phoneConfirmed == true)
        auth.saveProfile(PersonalizationProfileForm("Anna", "", demoPhoneText("89123456789"), ""), "79123456789")
        assertEquals("+7 (912) 345-67-89", session.user?.phone)
        assertTrue(session.user?.phoneConfirmed == true)
    }

    @Test
    fun `a record of before the confirmed phone counts its phone as confirmed`() {
        storage.write(ShopSession.KEY, "{\"phone\":\"79123456789\",\"first_name\":\"Anna\"}")
        val user = ShopSession(storage).user
        assertTrue(user?.phoneConfirmed == true)
        assertEquals("79123456789", user?.customer)
    }

    @Test
    fun `an open Personal info belongs to its customer — signed out or another one closes it, the same one's newer data show`() {
        auth.signedIn("79123456789")
        val openedFor = session.user?.customer
        session.update(PersonalizationProfileForm("Anna", "Lee", "79123456789", ""))
        assertEquals(
            ProfileEditUpdate.Show(PersonalizationProfileForm("Anna", "Lee", "79123456789", ""), phoneVerified = true),
            profileEditUpdate(openedFor, session.user)
        )
        auth.logout()
        assertEquals(ProfileEditUpdate.Close, profileEditUpdate(openedFor, session.user))
        auth.signedIn("79000000000")
        assertEquals(ProfileEditUpdate.Close, profileEditUpdate(openedFor, session.user))
        assertEquals(ProfileEditUpdate.Close, profileEditUpdate(null, session.user))
    }

    // --- Account ---------------------------------------------------------------------------------------------

    @Test
    fun `signed out, Account shows Log in and no profile`() {
        val state = accountStateOf(session.user)
        assertFalse(state.signedIn)
        assertNull(state.profile)
    }

    @Test
    fun `signed in by phone, the card shows the phone only`() {
        auth.signedIn("+7 (912) 345-67-89")
        val state = accountStateOf(session.user)
        assertTrue(state.signedIn)
        assertEquals("+7 (912) 345-67-89", state.profile?.name)
        assertNull(state.profile?.details)
    }

    @Test
    fun `registered, the card shows the name with the phone under it`() {
        auth.registered(PersonalizationRegistrationForm("Anna Lee", "+7 (912) 345-67-89", null, newsletter = false))
        val state = accountStateOf(session.user)
        assertTrue(state.signedIn)
        assertEquals("Anna Lee", state.profile?.name)
        assertEquals("+7 (912) 345-67-89", state.profile?.details)
    }

    @Test
    fun `the card's pencil is the edit given, Personal info`() {
        auth.signedIn("79123456789")
        var opened = 0
        val state = accountStateOf(session.user) { opened++ }
        state.profile?.onEdit?.invoke()
        assertEquals(1, opened)
        assertNull(accountStateOf(session.user).profile?.onEdit)
    }

    @Test
    fun `signing in and out turns Account over`() {
        val states = mutableListOf<Boolean>()
        session.addListener { states += accountStateOf(session.user).signedIn }
        auth.signedIn("79123456789")
        auth.logout()
        assertEquals(listOf(true, false), states)
    }
}
