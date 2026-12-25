package com.personalization.ui.widgets

import com.personalization.SDK
import com.personalization.api.managers.LoyaltyApi
import com.personalization.api.managers.LoyaltyManager
import com.personalization.core.BridgeApi
import com.personalization.core.SdkError
import com.personalization.core.SdkException
import com.personalization.ui.widgets.PersonalizationAuthResult.Error
import com.personalization.ui.widgets.PersonalizationAuthResult.Ok
import com.personalization.ui.widgets.PersonalizationAuthResult.WrongCode
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The kit's source of codes on the loyalty program's OTP, on a fake path to the SDK: what it asks (the secret, the
 * phone's digits, the event of the purpose) and what each answer is for the screens; and the two paths — the
 * namespace and the old manager — on fakes of them.
 */
@OptIn(BridgeApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PersonalizationLoyaltyAuthSourceTest {

    /** A path that keeps what it was asked and answers with [outcome]. */
    private class FakeOtp(var outcome: LoyaltyOtp.Outcome = LoyaltyOtp.Outcome.Ok) : LoyaltyOtp {
        val calls = mutableListOf<String>()

        override suspend fun send(secret: String, phone: String, event: String): LoyaltyOtp.Outcome {
            calls += "send $secret $phone $event"
            return outcome
        }

        override suspend fun check(secret: String, phone: String, event: String, code: String): LoyaltyOtp.Outcome {
            calls += "check $secret $phone $event $code"
            return outcome
        }
    }

    private val sdk = mockk<SDK>(relaxed = true)
    private val otp = FakeOtp()
    private val source = PersonalizationLoyaltyAuthSource(sdk, SECRET).apply { otpOf = { otp } }

    /** A call of the test that may wait at most [LIMIT_MS]: a source that never answers fails the test, not hangs it. */
    private fun <T> bounded(block: suspend CoroutineScope.() -> T): T = runBlocking { withTimeout(LIMIT_MS) { block() } }

    private fun send(): PersonalizationAuthResult = bounded { source.sendCode(PHONE, PersonalizationAuthPurpose.LOGIN) }

    private fun check(): PersonalizationAuthResult =
        bounded { source.checkCode(PHONE, "1234", PersonalizationAuthPurpose.REGISTRATION, FORM) }

    private fun PersonalizationAuthResult.sdkError(): SdkError = ((this as Error).cause as SdkException).error

    @Test
    fun `it sends the secret, the phone's digits only and the event of the purpose`() {
        send()
        check()
        bounded { source.sendCode("8 (912) 000-11-22", PersonalizationAuthPurpose.REGISTRATION) }
        bounded { source.checkCode("+7 912 000 11 22", "000000", PersonalizationAuthPurpose.LOGIN, null) }
        assertEquals(
            listOf(
                "send $SECRET 79123456789 login",
                "check $SECRET 79123456789 registration 1234",
                "send $SECRET 89120001122 registration",
                "check $SECRET 79120001122 login 000000",
            ),
            otp.calls
        )
    }

    @Test
    fun `sent and right are ok, the server's wrong code is wrongCode`() {
        assertEquals(Ok, send())
        assertEquals(Ok, check())
        otp.outcome = LoyaltyOtp.Outcome.WrongCode
        assertEquals(WrongCode, check())
    }

    @Test
    fun `403 is the secret not accepted, a text the host may change, and without one the screen's own`() {
        otp.outcome = LoyaltyOtp.Outcome.Failed(SdkError.Http(403), "Shop not found by secret key")
        assertEquals("The shop's secret was not accepted", (send() as Error).message)
        assertEquals(SdkError.Http(403), check().sdkError())

        source.secretRejectedText = "Секрет не принят"
        assertEquals("Секрет не принят", (check() as Error).message)
        source.secretRejectedText = ""
        assertNull((send() as Error).message)
    }

    @Test
    fun `an error with the server's text shows it, and without one, as any other failure, the screen's own text`() {
        otp.outcome = LoyaltyOtp.Outcome.Failed(SdkError.Http(400), "Transactional campaign for SMS notifications is not configured")
        assertEquals("Transactional campaign for SMS notifications is not configured", (send() as Error).message)
        otp.outcome = LoyaltyOtp.Outcome.Failed(SdkError.Http(400), "Parameter `identifier` is missing or empty")
        assertEquals("Parameter `identifier` is missing or empty", (check() as Error).message)

        listOf(SdkError.Http(400), SdkError.Http(500), SdkError.Network, SdkError.Timeout, SdkError.Decoding).forEach { error ->
            otp.outcome = LoyaltyOtp.Outcome.Failed(error)
            val result = send() as Error
            assertNull("$error", result.message)
            assertEquals(error, result.sdkError())
        }
    }

    @Test
    fun `an instance without a core is notInitialized, without a call`() {
        source.otpOf = { null }
        val result = send() as Error
        assertNull(result.message)
        assertEquals(SdkError.NotInitialized, result.sdkError())
        assertTrue(otp.calls.isEmpty())
    }

    @Test
    fun `no answer within the time is a timeout with the screen's own text`() {
        assertEquals(10_000L, PersonalizationLoyaltyAuthSource.TIMEOUT_MILLIS)
        source.timeoutMillis = 50
        source.otpOf = {
            object : LoyaltyOtp {
                override suspend fun send(secret: String, phone: String, event: String): LoyaltyOtp.Outcome = awaitCancellation()
                override suspend fun check(secret: String, phone: String, event: String, code: String): LoyaltyOtp.Outcome =
                    awaitCancellation()
            }
        }
        val result = send() as Error
        assertNull(result.message)
        assertEquals(SdkError.Timeout, result.sdkError())
    }

    // --- The two paths --------------------------------------------------------------------------------

    @Test
    fun `the namespace — false is the wrong code, an SdkException its error without the server's text`() {
        val api = mockk<LoyaltyApi>()
        coEvery { api.sendCode(any(), any(), any()) } throws SdkException(SdkError.Http(400))
        coEvery { api.checkCode(any(), any(), any(), "1111") } returns false
        coEvery { api.checkCode(any(), any(), any(), "2222") } returns true
        val path = LoyaltyOtp.namespace(api)
        bounded {
            val failed = path.send(SECRET, "79123456789", "login") as LoyaltyOtp.Outcome.Failed
            assertEquals(SdkError.Http(400), failed.error)
            assertNull(failed.serverMessage)
            assertEquals(LoyaltyOtp.Outcome.WrongCode, path.check(SECRET, "79123456789", "login", "1111"))
            assertEquals(LoyaltyOtp.Outcome.Ok, path.check(SECRET, "79123456789", "login", "2222"))
        }
    }

    /** An old manager whose every call the test answers through [answer]. */
    private class HandManager : LoyaltyManager by mockk<LoyaltyManager>(relaxed = true) {
        var answer: (onSuccess: (Boolean) -> Unit, onError: (Int, String?) -> Unit) -> Unit = { _, _ -> }

        override fun sendCode(shopSecret: String, phone: String, event: String, onSuccess: () -> Unit, onError: (Int, String?) -> Unit) =
            answer({ onSuccess() }, onError)

        override fun checkCode(
            shopSecret: String,
            phone: String,
            event: String,
            code: String,
            onSuccess: (Boolean) -> Unit,
            onError: (Int, String?) -> Unit
        ) = answer(onSuccess, onError)
    }

    @Test
    fun `the old manager — the top-level message of a 4xx body is the server's text, other failures have none`() {
        val manager = HandManager()
        val path = LoyaltyOtp.legacy(manager)
        fun failed(code: Int, msg: String?): LoyaltyOtp.Outcome.Failed {
            manager.answer = { _, onError -> onError(code, msg) }
            return bounded { path.send(SECRET, "79123456789", "login") } as LoyaltyOtp.Outcome.Failed
        }

        val noCampaign = failed(400, """{"status":"error","message":"Transactional campaign for SMS notifications is not configured"}""")
        assertEquals(SdkError.Http(400), noCampaign.error)
        assertEquals("Transactional campaign for SMS notifications is not configured", noCampaign.serverMessage)
        assertNull(failed(400, """{"status":"error","payload":{"message":"nested"}}""").serverMessage)
        assertNull(failed(400, "not json").serverMessage)
        assertNull(failed(403, "").serverMessage)
        // No connection on the legacy core: 504 with the exception's text, not the server's.
        assertNull(failed(504, "Failed to connect to the host").serverMessage)
        assertEquals(SdkError.Network, failed(-1, "timeout").error)

        manager.answer = { onSuccess, _ -> onSuccess(false) }
        assertEquals(LoyaltyOtp.Outcome.WrongCode, bounded { path.check(SECRET, "79123456789", "login", "1111") })
        manager.answer = { onSuccess, _ -> onSuccess(true) }
        assertEquals(LoyaltyOtp.Outcome.Ok, bounded { path.check(SECRET, "79123456789", "login", "1111") })
        assertEquals(LoyaltyOtp.Outcome.Ok, bounded { path.send(SECRET, "79123456789", "login") })
    }

    @Test
    fun `the old manager's answer after the screen left is dropped, and a second one breaks nothing`() {
        val manager = HandManager()
        val answered = CompletableDeferred<Pair<(Boolean) -> Unit, (Int, String?) -> Unit>>()
        manager.answer = { onSuccess, onError -> answered.complete(onSuccess to onError) }
        val path = LoyaltyOtp.legacy(manager)
        bounded {
            val call = async { path.check(SECRET, "79123456789", "login", "1111") }
            yield()
            val (onSuccess, onError) = answered.await()
            call.cancel()
            onSuccess(true)
            onError(400, "{}")
            assertTrue(call.isCancelled)
        }
    }

    private companion object {
        const val SECRET = "s3cr3t"
        const val PHONE = "+7 (912) 345-67-89"
        const val LIMIT_MS = 5_000L
        val FORM = PersonalizationRegistrationForm("Oleg", PHONE, null, newsletter = false)
    }
}
