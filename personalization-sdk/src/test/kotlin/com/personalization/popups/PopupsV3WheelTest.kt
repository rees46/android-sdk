package com.personalization.popups

import android.app.Activity
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.os.Looper
import android.text.Spanned
import android.text.style.StyleSpan
import android.view.View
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
import org.robolectric.annotation.GraphicsMode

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
        assertEquals(View.GONE, result.visibility)
        assertEquals(1f, button.alpha, 0.001f)
        button.performClick()
        assertEquals(View.VISIBLE, result.visibility)
        assertTrue(actions.requests.isEmpty())
        actions.formSubmitted = true
        button.performClick()
        assertFalse(button.isEnabled)
        assertEquals(0.6f, button.alpha, 0.001f)
        assertEquals(View.GONE, result.visibility)
        actions.requests[0](PopupV3WheelReply.Error("form_required"))
        assertTrue(button.isEnabled)
        assertEquals(1f, button.alpha, 0.001f)
        assertEquals(View.VISIBLE, result.visibility)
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
        assertEquals(0.6f, button.alpha, 0.001f)
        assertEquals(View.VISIBLE, result.visibility)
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

    @Test fun `replacement already on screen receives the pending answer exactly once`() {
        val wheel = Wheel()
        val old = wheel.view()
        wheel.root.addView(old)
        old.button.performClick()
        wheel.root.removeView(old)
        val active = wheel.view()
        wheel.root.addView(active)
        assertFalse(active.button.isEnabled)
        active.button.performClick()
        val callback = wheel.actions.requests.single()
        callback(PopupV3WheelReply.Success(null, "promo", "ONE", true))
        callback(PopupV3WheelReply.Success(null, "promo", "TWO", true))
        idle(12_000)
        assertEquals("", old.result)
        assertEquals("ONE", active.result)
        assertEquals("ONE", wheel.ctx.variables["promo_code"])
        assertFalse(active.button.isEnabled)
        assertEquals("ONE", wheel.view().result)
        assertEquals(1, wheel.actions.prizes)
    }

    @Test fun `recreating a wheel keeps the deadline and only the new request may finish after retry`() {
        val wheel = Wheel()
        val old = wheel.view()
        wheel.root.addView(old)
        old.button.performClick()
        idle(8_000)
        wheel.root.removeView(old)
        val active = wheel.view()
        wheel.root.addView(active)
        // Leave room for Robolectric's animation frame ticks around view attachment.
        idle(1_500)
        assertFalse(active.button.isEnabled)
        idle(500)
        assertEquals(wheel.ctx.texts.wheelError, active.result)
        assertTrue(active.button.isEnabled)
        active.button.performClick()
        wheel.actions.requests.first()(PopupV3WheelReply.Success(0, "promo", "STALE", true))
        assertEquals("", active.result)
        assertEquals(0, wheel.actions.prizes)
        wheel.actions.requests.last()(PopupV3WheelReply.Success(1, "promo", "NEW", false))
        idle(5_000)
        assertEquals("NEW", active.result)
        assertEquals(1, wheel.actions.prizes)
    }

    @Test fun `error after rotation re-enables the active button and an animation can be recreated`() {
        val wheel = Wheel()
        val old = wheel.view()
        wheel.root.addView(old)
        old.button.performClick()
        wheel.root.removeView(old)
        val active = wheel.view()
        wheel.root.addView(active)
        wheel.actions.requests.single()(PopupV3WheelReply.Error("no_prizes"))
        assertEquals(wheel.ctx.texts.wheelNoPrizes, active.result)
        assertTrue(active.button.isEnabled)
        active.button.performClick()
        wheel.actions.requests.last()(PopupV3WheelReply.Success(0, "promo", "GIFT", false))
        wheel.root.removeView(active)
        val replacement = wheel.view()
        wheel.root.addView(replacement)
        idle(12_000)
        assertEquals("GIFT", replacement.result)
        assertEquals(2, wheel.actions.requests.size)
        assertEquals(1, wheel.actions.prizes)
    }

    @Test fun `a promo adds one literal line only when the selected result has no prize token`() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        fun render(template: String, type: String = "promo", prize: String = "SALE"): CharSequence {
            val actions = Actions()
            val ctx = PopupV3RenderContext(activity, PopupV3Texts(), mapOf("coupon_code" to "SAVE"), PopupV3State(), actions, null, 360, 780)
            val element = element(JSONObject().put("wheelResultTemplate", template).put("wheelLoseTemplate", "No code"))
            val view = PopupV3WheelView(element, ctx)
            view.button.performClick()
            actions.requests.single()(PopupV3WheelReply.Success(null, type, prize, true))
            val rebuilt = PopupV3WheelView(element, ctx)
            assertEquals(view.result, rebuilt.result)
            assertEquals(1, actions.prizes)
            return (rebuilt.getChildAt(2) as TextView).text
        }
        val rich = render("**Your gift**\n", prize = "S<A>&\"'**LE**") as Spanned
        assertEquals("Your gift\nSA**LE**", rich.toString())
        assertEquals(9, rich.getSpanEnd(rich.getSpans(0, rich.length, StyleSpan::class.java).single()))
        assertEquals("SALE", render("").toString())
        assertEquals("SALE", render("   ").toString())
        assertEquals("Won SALE", render("Won **{{  wheel_prize }}**").toString())
        assertEquals("Won SALE", render("Won {{\tpromo_code   }}").toString())
        assertEquals("SALE / SALE", render("{{wheel_prize}} / {{promo_code}}").toString())
        assertEquals("Your code SALE", render("Your code SALE").toString())
        val marked = render("Your code **SALE**") as Spanned
        assertEquals("Your code SALE", marked.toString())
        assertEquals(1, marked.getSpans(0, marked.length, StyleSpan::class.java).size)
        assertEquals("(SAVE)", render("(SA**VE**)", prize = "SAVE").toString())
        assertEquals("SAVE.", render("**SAVE**.", prize = "SAVE").toString())
        assertEquals("(SAVE)", render("({{coupon_code}})", prize = "SAVE").toString())
        for (separator in listOf("", "-", "_", "+", ".")) {
            val longer = "SAVE" + separator + "20"
            assertEquals("($longer)", render("(**$longer**)", prize = longer).toString())
            for (other in listOf(longer, "20" + separator + "SAVE")) {
                assertEquals("Use $other\nSAVE", render("Use **$other**", prize = "SAVE").toString())
            }
        }
        assertEquals("SAVE+20", render("{{ promo_code }}+20", prize = "SAVE").toString())
        assertEquals("20.SAVE", render("20.{{ wheel_prize }}", prize = "SAVE").toString())
        assertEquals("Code: SAVE!", render("Code: SAVE!", prize = "SAVE").toString())
        assertEquals("(A+B.2)", render("(A+B.2)", prize = "A+B.2").toString())
        assertEquals("AAABx2\nA+B.2", render("AAABx2", prize = "A+B.2").toString())
        for (other in listOf("SAVE-20-SAVE", "RESAVE", "PRE-SAVE", "ЯSAVE", "SAVEé")) {
            assertEquals("$other\nSAVE", render(other, prize = "SAVE").toString())
        }
        assertEquals("No code", render("Won", prize = "").toString())
        assertEquals("No code", render("Won", prize = "  ").toString())
        assertEquals("Won", render("Won", "text", "Gift").toString())
        assertEquals("No code", render("Won", "none", "").toString())
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test fun `wheel styles use editor defaults and the configured button dimensions and colors`() {
        val defaults = PopupV3WheelSpec(element(), PopupV3Texts())
        assertEquals(0xff111827.toInt(), defaults.labelColor)
        assertEquals(listOf(14.0, 10.0, 18.0, 10.0),
            listOf(defaults.buttonFontSize, defaults.buttonRadius, defaults.buttonPaddingX, defaults.buttonPaddingY))
        val style = JSONObject("""{"wheelBorderColor":"#112233","wheelPointerColor":"#334455","textColor":"#445566",
            "buttonFontSize":19,"buttonPaddingX":23,"buttonPaddingY":7,"buttonRadius":4,
            "buttonBgColor":"#556677","buttonTextColor":"#778899"}""")
        val wheel = Wheel()
        val spec = PopupV3WheelSpec(element(style), PopupV3Texts())
        assertEquals(0xff112233.toInt(), spec.border)
        assertEquals(0xff334455.toInt(), spec.pointer)
        assertEquals(0xff111827.toInt(), spec.labelColor)
        val view = PopupV3WheelView(element(style), wheel.ctx)
        val button = view.button
        val result = view.getChildAt(2) as TextView
        assertEquals(0xff445566.toInt(), result.currentTextColor)
        assertEquals(600, result.typeface.weight)
        assertEquals(600, button.typeface.weight)
        val background = button.background as GradientDrawable
        assertEquals(0xff556677.toInt(), background.color!!.defaultColor)
        assertEquals(0xff778899.toInt(), button.currentTextColor)
        assertEquals(wheel.ctx.dpF(19.0), button.textSize, 0.01f)
        assertEquals(wheel.ctx.dpF(4.0), background.cornerRadius, 0.01f)
        assertEquals(wheel.ctx.dp(23.0), button.paddingLeft)
        assertEquals(wheel.ctx.dp(7.0), button.paddingBottom)
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test fun `sector labels are dark by default and the hub takes the border color`() {
        val style = JSONObject("""{"textColor":"#ffffff","wheelBorderColor":"#123456","wheelSectors":[{"label":"A"},{"label":"B"}]}""")
        val wheel = Wheel()
        val disk = PopupV3WheelView(element(style), wheel.ctx).getChildAt(0)
        val r = 140f - wheel.ctx.dpF(4.0)
        val labels = mutableListOf<Int>()
        val hubs = mutableListOf<Int>()
        val rotations = mutableListOf<Float>()
        disk.layout(0, 0, 280, 280)
        disk.draw(object : Canvas() {
            override fun rotate(degrees: Float) {
                rotations += degrees
            }

            override fun drawText(text: String, x: Float, y: Float, paint: Paint) {
                labels += paint.color
                assertTrue(paint.typeface.isBold)
                assertEquals(Paint.Align.CENTER, paint.textAlign)
                assertEquals(0.09f * r, paint.textSize, 0.01f)
                assertEquals(140f, x, 0.01f)
                assertEquals(140f - 0.62f * r, y + (paint.ascent() + paint.descent()) / 2, 0.01f)
            }

            override fun drawCircle(cx: Float, cy: Float, radius: Float, paint: Paint) {
                assertEquals(140f, cx, 0f)
                assertEquals(140f, cy, 0f)
                assertEquals(0.12f * r, radius, 0.01f)
                hubs += paint.color
            }
        })
        assertEquals(List(2) { 0xff111827.toInt() }, labels)
        assertEquals(listOf(90f, 270f), rotations.filter { it != 0f })
        assertEquals(listOf(0xff123456.toInt()), hubs)
    }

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
