package com.personalization.popups

import android.app.Activity
import android.os.Looper
import android.widget.TextView
import com.personalization.ui.components.PersonalizationProduct
import com.personalization.ui.popups.PopupV3Actions
import com.personalization.ui.popups.PopupV3FormEvents
import com.personalization.ui.popups.PopupV3RenderContext
import com.personalization.ui.popups.PopupV3State
import com.personalization.ui.popups.PopupV3WheelView
import java.time.Duration
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PopupsV3WheelTest {
    private fun element(style: JSONObject = JSONObject()) = PopupV3Element("wheel1", "wheel", null, 0, PopupV3Style("wheel", style, emptyMap()), JSONObject())
    private fun idle(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    @Test fun `spec clamps size duration and preserves sector order`() {
        val sectors = JSONArray()
        repeat(15) { sectors.put(JSONObject().put("id", "$it").put("label", "Label $it")) }
        val spec = PopupV3WheelSpec(element(JSONObject().put("wheelSectors", sectors).put("wheelSize", 999).put("wheelSpinDurationMs", 20)), PopupV3Texts())
        assertEquals(12, spec.sectors.size)
        assertEquals("11", spec.sectors.last().id)
        assertEquals(560.0, spec.size, 0.0)
        assertEquals(1000L, spec.duration)
        assertEquals(345f, spec.angle(0), 0f)
        assertEquals(2, PopupV3WheelSpec(element(), PopupV3Texts()).sectors.size)
    }

    @Test fun `wire response keeps prize text and null index`() {
        val reply = PopupV3WheelReply.parse(200, """{"status":"success","payload":{"sector_index":null,"prize_type":"text","prize":"Kid's & gift","repeat":true}}""")
        assertEquals(PopupV3WheelReply.Success(null, "text", "Kid's & gift", true), reply)
        assertEquals(PopupV3WheelReply.Error("no_prizes"), PopupV3WheelReply.parse(409, """{"message":"no_prizes"}"""))
        assertEquals(PopupV3WheelReply.Error("form_required"), PopupV3WheelReply.parse(409, """{"message":"form_required"}"""))
        assertEquals(PopupV3WheelReply.Error("error"), PopupV3WheelReply.parse(429, "{}"))
        assertTrue(PopupsV3Api.wheelBody("shop", "did", "sid", "wheel1", true).getBoolean("testmode"))
        assertFalse(PopupsV3Api.wheelBody("shop", "did", "sid", "wheel1", false).has("testmode"))
    }

    @Test fun `form events settle or time out once`() {
        val events = PopupV3FormEvents()
        val done = mutableListOf<() -> Unit>()
        var spins = 0
        events.send { done.add(it) }
        events.send { done.add(it) }
        assertTrue(events.submitted)
        events.await { spins++ }
        done[0]()
        idle(2999)
        assertEquals(0, spins)
        done[1]()
        assertEquals(1, spins)
        idle(1)
        assertEquals(1, spins)
        events.send { done.add(it) }
        events.await { spins++ }
        idle(3000)
        assertEquals(2, spins)
        done[2]()
        assertEquals(2, spins)
        assertTrue(events.submitted)
    }

    private class Actions : PopupV3Actions {
        override var formSubmitted = false
        val requests = mutableListOf<(PopupV3WheelReply) -> Unit>()
        var prizes = 0
        override fun wheelSpin(elementId: String, requireForm: Boolean, callback: (PopupV3WheelReply) -> Unit) { requests.add(callback) }
        override fun prize() { prizes++ }
        override fun close() {}
        override fun click() {}
        override fun openLink(url: String?) {}
        override fun copy(text: String) {}
        override fun subscribe(spec: PopupV3Specs.Email, email: String, callback: (String?) -> Unit) {}
        override fun saveProfile(spec: PopupV3Specs.Form, values: Map<String, String>, consent: Boolean, callback: (String?) -> Unit) {}
        override fun review(spec: PopupV3Specs.Survey, rate: Int, comment: String?, callback: (String?) -> Unit) {}
        override fun product(product: PersonalizationProduct) {}
    }

    @Test fun `form required then timeout retry discards stale result and preserves form`() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val actions = Actions()
        val state = PopupV3State()
        val ctx = PopupV3RenderContext(activity, PopupV3Texts(), emptyMap(), state, actions, null, 360, 780)
        val view = PopupV3WheelView(element(JSONObject().put("wheelRequireForm", true)), ctx)
        activity.setContentView(view)
        val button = view.getChildAt(1) as TextView
        val result = view.getChildAt(2) as TextView
        button.performClick()
        assertTrue(actions.requests.isEmpty())
        actions.formSubmitted = true
        button.performClick()
        assertFalse(button.isEnabled)
        actions.requests[0](PopupV3WheelReply.Error("form_required"))
        assertTrue(button.isEnabled)
        button.performClick()
        idle(10000)
        assertTrue(button.isEnabled)
        button.performClick()
        actions.requests[1](PopupV3WheelReply.Success(0, "text", "stale", true))
        assertEquals(0, actions.prizes)
        idle(10000)
        actions.requests[2](PopupV3WheelReply.Success(null, "promo", "SAVE-10", false))
        assertEquals("SAVE-10", result.text.toString())
        assertEquals("SAVE-10", ctx.variables["promo_code"])
        assertFalse(button.isEnabled)
        assertEquals(1, actions.prizes)
    }

    @Test fun `prize text and personal promo code update the entire shown popup`() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val actions = Actions()
        val state = PopupV3State()
        val ctx = PopupV3RenderContext(activity, PopupV3Texts(), emptyMap(), state, actions, null, 360, 780)
        val design = PopupV3Design.parse(JSONObject("""{"elements":[{"id":"text","type":"text","style":{"message":"Win: {{wheel_prize}} / {{promo_code}}"}},{"id":"code","type":"promoCode"},{"id":"wheel1","type":"wheel","style":{"wheelResultTemplate":"**{{wheel_prize}}**"}}]}"""))
        val root = com.personalization.ui.popups.PopupV3Renderer.content(design, ctx)
        activity.setContentView(root)
        fun views(v: android.view.View): List<android.view.View> = listOf(v) + if (v is android.view.ViewGroup) (0 until v.childCount).flatMap { views(v.getChildAt(it)) } else emptyList()
        val wheel = views(root).filterIsInstance<PopupV3WheelView>().single()
        val button = wheel.getChildAt(1) as TextView
        val result = wheel.getChildAt(2) as TextView
        button.performClick()
        actions.requests[0](PopupV3WheelReply.Error("no_prizes"))
        assertEquals(ctx.texts.wheelNoPrizes, result.text.toString())
        assertTrue(button.isEnabled)
        button.performClick()
        actions.requests[1](PopupV3WheelReply.Success(1, "promo", "SALE-7", true))
        assertEquals("SALE-7", result.text.toString())
        val texts = views(root).filterIsInstance<TextView>().map { it.text.toString() }
        assertTrue(texts.contains("Win: SALE-7 / SALE-7"))
        assertTrue(texts.count { it == "SALE-7" } >= 2)
        assertEquals(1, actions.prizes)
        val rebuilt = com.personalization.ui.popups.PopupV3Renderer.content(design, ctx)
        assertEquals(1, actions.prizes)
        assertFalse((views(rebuilt).filterIsInstance<PopupV3WheelView>().single().getChildAt(1) as TextView).isEnabled)
    }

    private class Wheel(val activity: Activity = Robolectric.buildActivity(Activity::class.java).setup().get()) {
        val actions = Actions()
        val ctx = PopupV3RenderContext(activity, PopupV3Texts(), emptyMap(), PopupV3State(), actions, null, 360, 780)
        val root = android.widget.FrameLayout(activity).also { activity.setContentView(it) }
        fun view() = PopupV3WheelView(element(), ctx)
        private fun element() = PopupV3Element("wheel1", "wheel", null, 0, PopupV3Style("wheel", JSONObject(), emptyMap()), JSONObject())
    }

    private val PopupV3WheelView.button get() = getChildAt(1) as TextView
    private val PopupV3WheelView.result get() = (getChildAt(2) as TextView).text.toString()

    @Test fun `a prize that comes while the wheel is off the screen is shown when it is back, prize once`() {
        val wheel = Wheel()
        val view = wheel.view()
        wheel.root.addView(view)
        view.button.performClick()
        wheel.root.removeView(view)
        wheel.actions.requests.single()(PopupV3WheelReply.Success(1, "promo", "SPIN-5", false))
        wheel.root.addView(view)
        assertEquals("SPIN-5", view.result)
        assertFalse(view.button.isEnabled)
        assertEquals(1, wheel.actions.prizes)

        // A rotation: a new view of the same popup.
        wheel.root.removeView(view)
        val rotated = wheel.view()
        wheel.root.addView(rotated)
        assertEquals("SPIN-5", rotated.result)
        assertFalse(rotated.button.isEnabled)
        assertEquals(1, wheel.actions.prizes)
    }

    @Test fun `a prize that comes after a rotation took the wheel away is shown by the new view, prize once`() {
        val wheel = Wheel()
        val view = wheel.view()
        wheel.root.addView(view)
        view.button.performClick()
        wheel.root.removeView(view)
        wheel.actions.requests.single()(PopupV3WheelReply.Success(null, "text", "A gift", false))
        assertEquals(0, wheel.actions.prizes)
        val rotated = wheel.view()
        wheel.root.addView(rotated)
        assertEquals("A gift", rotated.result)
        assertFalse(rotated.button.isEnabled)
        assertEquals(1, wheel.actions.prizes)
    }

    @Test fun `text prize is not interpreted as formatting`() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val actions = Actions()
        val ctx = PopupV3RenderContext(activity, PopupV3Texts(), emptyMap(), PopupV3State(), actions, null, 360, 780)
        val view = PopupV3WheelView(element(), ctx)
        activity.setContentView(view)
        (view.getChildAt(1) as TextView).performClick()
        actions.requests.single()(PopupV3WheelReply.Success(null, "text", "Kid's & **gift**", false))
        assertEquals("Kid's & **gift**", (view.getChildAt(2) as TextView).text.toString())
    }

}
