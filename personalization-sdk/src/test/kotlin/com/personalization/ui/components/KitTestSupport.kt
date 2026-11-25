package com.personalization.ui.components

import android.app.Activity
import android.content.Context
import android.content.pm.ApplicationInfo
import android.graphics.drawable.GradientDrawable
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.widget.ImageViewCompat
import org.junit.Assert.assertEquals
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf

/** What the kit's component tests share: measuring, colours and what a screen reader gets. */

internal fun Context.token(id: Int): Int = ContextCompat.getColor(this, id)

internal fun Context.px(dp: Int): Int = (dp * resources.displayMetrics.density).toInt()

/** Right-to-left layout needs the flag of the app, which a library has none of its own. */
internal fun Context.supportRtl() {
    applicationInfo.flags = applicationInfo.flags or ApplicationInfo.FLAG_SUPPORTS_RTL
}

/** Lays the view out; a null side wraps the content. */
internal fun <T : View> T.measured(widthDp: Int? = null, heightDp: Int? = null): T {
    fun spec(dp: Int?) =
        if (dp == null) View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        else View.MeasureSpec.makeMeasureSpec(context.px(dp), View.MeasureSpec.EXACTLY)
    measure(spec(widthDp), spec(heightDp))
    layout(0, 0, measuredWidth, measuredHeight)
    return this
}

internal fun View.assertSize(widthDp: Int?, heightDp: Int?) {
    if (widthDp != null) assertEquals("width", context.px(widthDp), measuredWidth)
    if (heightDp != null) assertEquals("height", context.px(heightDp), measuredHeight)
}

internal fun View.assertPadding(left: Int, top: Int, right: Int, bottom: Int) {
    assertEquals(
        listOf(left, top, right, bottom).map(context::px),
        listOf(paddingLeft, paddingTop, paddingRight, paddingBottom)
    )
}

internal fun View.all(): List<View> =
    listOf(this) + ((this as? ViewGroup)?.let { group -> (0 until group.childCount).flatMap { group.getChildAt(it).all() } } ?: emptyList())

internal inline fun <reified T : View> View.descendants(): List<T> = all().filterIsInstance<T>()

/** Texts the view shows, top to bottom. */
internal fun View.shownTexts(): List<String> =
    descendants<TextView>().filter { it.isVisibleUpTo(this) && it.text.isNotEmpty() }.map { it.text.toString() }

internal fun View.isVisibleUpTo(root: View): Boolean {
    var current: View? = this
    while (current != null) {
        if (current.visibility != View.VISIBLE) return false
        if (current === root) return true
        current = current.parent as? View
    }
    return true
}

internal fun View.fill(): Int? = (background as? GradientDrawable)?.color?.defaultColor

internal fun View.radius(): Float? = (background as? GradientDrawable)?.cornerRadius

internal val ImageView.tint: Int? get() = ImageViewCompat.getImageTintList(this)?.defaultColor

internal fun TextView.assertText(sizeSp: Int, lineHeightSp: Int, color: Int) {
    val scale = resources.displayMetrics.scaledDensity
    assertEquals("text size", sizeSp * scale, textSize, 0.01f)
    assertEquals("line height", (lineHeightSp * scale).toInt(), lineHeight)
    assertEquals("text colour", "%08X".format(context.token(color)), "%08X".format(currentTextColor))
}

/** Puts the view on screen: a view gives its node to a reader only when attached. */
internal fun <T : View> T.onScreen(widthDp: Int? = null): T {
    if (isAttachedToWindow) return this
    val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    val frame = FrameLayout(activity)
    frame.addView(
        this,
        FrameLayout.LayoutParams(
            widthDp?.let(context::px) ?: ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    )
    activity.setContentView(frame)
    shadowOf(Looper.getMainLooper()).idle()
    return this
}

/** What a screen reader gets of the view; puts the topmost view on screen if it is not there yet. */
internal fun View.node(): AccessibilityNodeInfo {
    var root: View = this
    while (root.parent is View) root = root.parent as View
    if (!root.isAttachedToWindow) root.onScreen()
    return AccessibilityNodeInfo.obtain().also { onInitializeAccessibilityNodeInfo(it) }
}

/** Height of a one-line text box. Robolectric has no real font metrics, so it is not measured. */
internal fun TextView.assertBoxHeight(heightDp: Int) =
    assertEquals("height", context.px(heightDp), paddingTop + lineHeight + paddingBottom)

internal fun View.touch(action: Int, x: Float, y: Float): Boolean {
    val now = SystemClock.uptimeMillis()
    val event = MotionEvent.obtain(now, now, action, x, y, 0)
    return dispatchTouchEvent(event).also { event.recycle() }
}
