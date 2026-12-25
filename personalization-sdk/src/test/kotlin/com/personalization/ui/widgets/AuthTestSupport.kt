package com.personalization.ui.widgets

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import com.personalization.SDK
import com.personalization.popups.PopupsV3
import com.personalization.ui.components.PersonalizationToast
import com.personalization.ui.components.descendants
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import java.time.Duration

/** What the login and registration tests share: a source the test answers by hand, the window, time and toasts. */

/** A source of codes whose every answer the test gives by hand; it keeps what it was asked, in order. */
internal class HandSource : PersonalizationAuthSource {
    val calls = mutableListOf<String>()

    /** The form of every checkCode, in order: null for the login. */
    val checkedForms = mutableListOf<PersonalizationRegistrationForm?>()
    private val answers = mutableListOf<CompletableDeferred<PersonalizationAuthResult>>()

    /** Calls whose answer is still on its way. */
    val waiting: Int get() = answers.count { !it.isCompleted }

    override suspend fun sendCode(phone: String, purpose: PersonalizationAuthPurpose): PersonalizationAuthResult {
        calls += "send $phone $purpose"
        return CompletableDeferred<PersonalizationAuthResult>().also { answers += it }.await()
    }

    override suspend fun checkCode(
        phone: String,
        code: String,
        purpose: PersonalizationAuthPurpose,
        form: PersonalizationRegistrationForm?
    ): PersonalizationAuthResult {
        calls += "check $phone $code $purpose"
        checkedForms += form
        return CompletableDeferred<PersonalizationAuthResult>().also { answers += it }.await()
    }

    /** Answers the last call. */
    fun answer(result: PersonalizationAuthResult) {
        answers.last().complete(result)
        idle()
    }

    /** The last call throws. */
    fun fail(error: Exception) {
        answers.last().completeExceptionally(error)
        idle()
    }
}

/** A source that answers at once: codes go, and [code] is the right one. */
internal class InstantSource(private val code: String = "123456") : PersonalizationAuthSource {
    val calls = mutableListOf<String>()

    override suspend fun sendCode(phone: String, purpose: PersonalizationAuthPurpose): PersonalizationAuthResult {
        calls += "send $phone $purpose"
        return PersonalizationAuthResult.Ok
    }

    override suspend fun checkCode(
        phone: String,
        code: String,
        purpose: PersonalizationAuthPurpose,
        form: PersonalizationRegistrationForm?
    ): PersonalizationAuthResult {
        calls += "check $phone $code $purpose"
        return if (code == this.code) PersonalizationAuthResult.Ok else PersonalizationAuthResult.WrongCode
    }
}

/** An activity with the back dispatcher, [view] filling it. */
internal fun <T : View> inWindow(view: (ComponentActivity) -> T): Pair<ComponentActivity, T> {
    val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    val made = view(activity)
    activity.setContentView(FrameLayout(activity).apply {
        addView(made, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    })
    idle()
    return activity to made
}

internal fun idle() = shadowOf(Looper.getMainLooper()).idle()

/** Time goes on by [seconds] on the main looper, with what is due on it. */
internal fun passSeconds(seconds: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(seconds))

internal fun passMillis(millis: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))

internal fun toasts(view: View): List<String> = view.rootView.descendants<PersonalizationToast>().map { it.text.toString() }

/** Hidden and shown again: a new showing. */
internal fun showAgain(view: View) {
    val parent = view.parent as View
    parent.visibility = View.GONE
    parent.visibility = View.VISIBLE
    idle()
}

internal fun View.isVisibleOnScreen(): Boolean {
    var current: View? = this
    while (current != null) {
        if (current.visibility != View.VISIBLE) return false
        current = current.parent as? View
    }
    return true
}

/** An instance whose popups v3 write every screen code into [screens]. */
internal fun screensSdk(screens: MutableList<String>): SDK {
    val popups = mockk<PopupsV3>(relaxed = true)
    every { popups.screenOpened(any()) } answers { screens += firstArg<String>() }
    val sdk = mockk<SDK>(relaxed = true)
    every { sdk.popups } returns popups
    every { sdk.handedToApp() } returns sdk
    return sdk
}
