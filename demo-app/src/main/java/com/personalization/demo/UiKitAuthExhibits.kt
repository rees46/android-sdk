package com.personalization.demo

import android.content.Context
import android.view.View
import com.personalization.demo.shop.DEMO_CODE_NOTE
import com.personalization.demo.shop.DemoAuthSource
import com.personalization.demo.shop.demoPhoneError
import com.personalization.demo.shop.demoPhoneText
import com.personalization.ui.components.PersonalizationCodeField
import com.personalization.ui.components.PersonalizationToast
import com.personalization.ui.widgets.PersonalizationLoginScreen
import com.personalization.ui.widgets.PersonalizationRegistrationScreen

/*
 * The kit's code field and its login and registration screens (PersonalAccount / Login and Registration) on the
 * demo's stub of codes: a code "goes" in half a second, 000000 is wrong and any other whole code is right. Always the
 * stub, with the shop's secret too: the loyalty program's codes (a real SMS) are the shop's only. No screen code
 * (`screenName` null), so the exhibits look for no instance and send nothing anywhere; what a host would do next is
 * a toast.
 */

/** The code field: empty, a whole code, and four digits in one group. */
internal fun Context.codeFields(): View = column(
    PersonalizationCodeField(this),
    PersonalizationCodeField(this).apply { code = "123456" },
    PersonalizationCodeField(this).apply { length = 4; code = "12" }
)

/** The code field with the error: Danger cells and "Wrong code" under them; the next digit clears it. */
internal fun Context.codeFieldWithError(): View = PersonalizationCodeField(this).apply {
    code = "000000"
    danger = true
}

/** The login screen on the stub: the phone, then the code; "Create an account" is a toast. */
internal fun Context.loginScreen(): View = PersonalizationLoginScreen(this).apply {
    screenName = null
    source = DemoAuthSource()
    validatePhone = ::demoPhoneError
    formatPhone = ::demoPhoneText
    noteText = DEMO_CODE_NOTE
    onBack = { PersonalizationToast.show(this, "Back") }
    onRegister = { PersonalizationToast.show(this, "Create an account") }
    onSignedIn = { phone -> PersonalizationToast.show(this, "Signed in: ${demoPhoneText(phone)}") }
}

/** The registration screen on the stub: the form, the code and "You are registered". */
internal fun Context.registrationScreen(): View = PersonalizationRegistrationScreen(this).apply {
    screenName = null
    source = DemoAuthSource()
    validatePhone = ::demoPhoneError
    formatPhone = ::demoPhoneText
    noteText = DEMO_CODE_NOTE
    onBack = { PersonalizationToast.show(this, "Back") }
    onRegistered = { form -> PersonalizationToast.show(this, "Registered: ${form.name}") }
}
