package com.personalization.ui.popups

import android.annotation.SuppressLint
import com.personalization.core.CompletionListener
import com.personalization.core.BridgeApi
import android.app.Activity
import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.EditText
import android.widget.ScrollView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.FragmentActivity
import com.personalization.R
import com.personalization.LogLevel
import com.personalization.logs.LogCodes
import com.personalization.logs.SdkLogs
import com.personalization.popups.popupsV3Log
import com.personalization.SDK
import com.personalization.api.OnApiCallbackListener
import com.personalization.api.params.ProfileParams
import com.personalization.features.inAppNotification.impl.ForegroundActivity
import com.personalization.inAppNotification.view.component.dialog.alert.ALERT_DIALOG_TAG
import com.personalization.inAppNotification.view.component.dialog.bottom.BOTTOM_DIALOG_TAG
import com.personalization.inAppNotification.view.component.dialog.fullScreen.FULL_SCREEN_DIALOG_TAG
import com.personalization.inAppNotification.view.component.dialog.top.TOP_DIALOG_TAG
import com.personalization.popups.PopupV3
import com.personalization.popups.PopupV3Attribution
import com.personalization.popups.PopupV3AutoHide
import com.personalization.popups.PopupV3Swipe
import com.personalization.popups.PopupV3Design
import com.personalization.popups.PopupV3Frame
import com.personalization.popups.PopupV3Links
import com.personalization.popups.PopupV3Specs
import com.personalization.popups.PopupV3Texts
import com.personalization.popups.PopupsV3
import com.personalization.popups.PopupsV3Presenter
import com.personalization.popups.PopupsV3Transport
import com.personalization.ui.components.PersonalizationProduct
import com.personalization.ui.widgets.MainThread
import com.personalization.ui.widgets.StoriesPollsApi
import com.personalization.ui.widgets.StoriesPollsResult
import java.lang.ref.WeakReference
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import org.json.JSONObject

/** Тексты по умолчанию из ресурсов SDK — по локали устройства. */
internal fun popupTexts(context: Context): PopupV3Texts = with(context) {
    PopupV3Texts(
        close = getString(R.string.personalization_popups_close),
        detail = getString(R.string.personalization_popups_detail),
        image = getString(R.string.personalization_popups_image),
        email = getString(R.string.personalization_popups_email),
        subscribe = getString(R.string.personalization_popups_subscribe),
        emailConsent = getString(R.string.personalization_popups_email_consent),
        emailError = getString(R.string.personalization_popups_email_error),
        formError = getString(R.string.personalization_popups_form_error),
        send = getString(R.string.personalization_popups_send),
        copy = getString(R.string.personalization_popups_copy),
        copied = getString(R.string.personalization_popups_copied),
        thanks = getString(R.string.personalization_popups_thanks),
        genderMale = getString(R.string.personalization_popups_gender_male),
        genderFemale = getString(R.string.personalization_popups_gender_female),
        sendFailed = getString(R.string.personalization_popups_send_failed),
        previous = getString(R.string.personalization_popups_previous),
        next = getString(R.string.personalization_popups_next),
        slide = { number -> getString(R.string.personalization_popups_slide, number) },
        spin = getString(R.string.personalization_popups_spin),
        wheelError = getString(R.string.personalization_popups_wheel_error),
        wheelNoPrizes = getString(R.string.personalization_popups_wheel_no_prizes),
        wheelFormFirst = getString(R.string.personalization_popups_wheel_form_first)
    )
}

/**
 * Слоты попапов на процесс (все инстансы SDK): модалка одна — общая со старыми попапами
 * (боттомшит тоже занимает её), баннер — по одному сверху и снизу, тост — один, рядом с модалкой.
 *
 * Слои: окна попапов на экране снизу вверх. Тост всегда лежит в верхнем ([toastContainer]) — поверх
 * модалки, боттомшита и баннеров, в каком бы порядке они ни открылись.
 */
internal object PopupV3Slots {

    /** Показ, который умеет встать поверх остальных (тост). */
    interface Layered {
        /** Слои изменились: встать наверх, в [toastContainer]. */
        fun raise()

        /** «Назад» в окне [window] попапа под тостом: закрыть тост, если он в этом окне. */
        fun backIn(window: ViewGroup): Boolean
    }

    private class Layer(val owner: Any, val activity: Activity, val dialog: Dialog?)

    private var modal: Any? = null
    private var toast: Any? = null
    private val banners = HashMap<PopupV3.Placement, Any>()
    private val modalWaiters = ArrayList<() -> Unit>()
    private val layers = ArrayList<Layer>()

    /** Открыта модалка v3: старый попап ждёт её закрытия. */
    val isModalOpen: Boolean get() = modal != null

    fun reason(popup: PopupV3): String? = when {
        popup.isToast -> if (toast != null) "another toast is open" else null
        popup.isModal && modal != null -> "another modal is open"
        popup.isModal && oldPopupOpen() -> "an old popup is open"
        !popup.isModal && banners.containsKey(popup.placement) -> "a banner is already shown at ${popup.placement.name.lowercase()}"
        else -> null
    }

    fun take(popup: PopupV3, owner: Any) {
        when {
            popup.isToast -> toast = owner
            popup.isModal -> modal = owner
            else -> banners[popup.placement] = owner
        }
    }

    fun release(owner: Any) {
        if (toast === owner) toast = null
        if (modal === owner) {
            modal = null
            val waiting = modalWaiters.toList()
            modalWaiters.clear()
            waiting.forEach { it() }
        }
        banners.entries.removeAll { it.value === owner }
    }

    /** Попап [owner] встал на [activity] — своим окном [dialog] или вью в окне активити. */
    fun attached(owner: Any, activity: Activity, dialog: Dialog?) {
        layers.removeAll { it.owner === owner }
        layers += Layer(owner, activity, dialog)
        if (owner !== toast) (toast as? Layered)?.raise()
    }

    /** Попап [owner] снимается с экрана; тост из его окна переезжает до того, как окно уйдёт. */
    fun detached(owner: Any) {
        if (layers.removeAll { it.owner === owner } && owner !== toast) (toast as? Layered)?.raise()
    }

    /** Где лежит тост на [activity]: окно верхнего попапа со своим окном, иначе окно активити. */
    fun toastContainer(activity: Activity): ViewGroup? {
        val dialog = layers.lastOrNull { it.activity === activity && it.dialog?.isShowing == true }?.dialog
        return dialog?.window?.decorView as? ViewGroup ?: activity.window?.decorView as? ViewGroup
    }

    /** «Назад» в окне [window] попапа: сначала закрывается тост, который лежит в этом окне. */
    fun backToToast(window: ViewGroup?): Boolean = window != null && (toast as? Layered)?.backIn(window) == true

    /** Старый попап покажется после закрытия модалки v3. */
    fun whenModalClosed(task: () -> Unit) {
        if (modal == null) task() else modalWaiters += task
    }

    private fun oldPopupOpen(): Boolean {
        val activity = ForegroundActivity.get() as? FragmentActivity ?: return false
        val manager = activity.supportFragmentManager
        return listOf(ALERT_DIALOG_TAG, BOTTOM_DIALOG_TAG, TOP_DIALOG_TAG, FULL_SCREEN_DIALOG_TAG)
            .any { tag -> manager.findFragmentByTag(tag)?.isAdded == true }
    }

    /** Для тестов. */
    fun reset() {
        modal = null
        toast = null
        banners.clear()
        modalWaiters.clear()
        layers.clear()
    }
}

/**
 * Показ попапов v3 на устройстве: в активити на экране. Модалка, фуллскрин и баннер или
 * боттомшит с затемнением или блокировкой фона — своим окном ([PopupV3Dialog]); баннер и
 * боттомшит без них — вью поверх окна активити, касания вне него уходят в приложение. Тост —
 * вью в верхнем окне ([PopupV3Slots.toastContainer]): поверх модалок, касания мимо него проходят.
 */
internal class PopupV3Presenter(private val sdk: SDK, private val popups: PopupsV3) : PopupsV3Presenter {

    override fun canOpen(popup: PopupV3): String? = PopupV3Slots.reason(popup)

    override fun present(popup: PopupV3, variables: Map<String, String>, listener: PopupsV3Presenter.Listener) {
        PopupV3Session(sdk, popups.transport, { popups }, popup, variables, listener).start()
    }
}

/** Таймер на главном потоке — для автоскрытия тоста. */
internal val popupMainScheduler = com.personalization.popups.PopupsV3Scheduler { delayMs, task ->
    val handler = android.os.Handler(android.os.Looper.getMainLooper())
    val runnable = Runnable(task)
    handler.postDelayed(runnable, delayMs)
    ({ handler.removeCallbacks(runnable) })
}

/**
 * Один показ попапа: окно на текущей активити. Если активити пересоздаётся (поворот) или
 * закрывается, попап снимается без события и встаёт на следующую активити с тем же
 * состоянием элементов.
 */
internal class PopupV3Session(
    private val sdk: SDK,
    private val transport: PopupsV3Transport,
    private val popups: () -> PopupsV3?,
    private val popup: PopupV3,
    private val variables: Map<String, String>,
    private val listener: PopupsV3Presenter.Listener,
    scheduler: com.personalization.popups.PopupsV3Scheduler = popupMainScheduler,
    clock: () -> Long = android.os.SystemClock::uptimeMillis
) : ForegroundActivity.Listener, PopupV3Slots.Layered {

    private val design: PopupV3Design = popup.design
    private val state = PopupV3State()
    private var activity: WeakReference<Activity>? = null
    private var dialog: PopupV3Dialog? = null
    private var root: PopupV3RootView? = null
    private var shown = false
    private var closing = false
    private var backCallback: OnBackPressedCallback? = null

    /** Автоскрытие тоста (`autoHideSeconds`, 0 — нет); живёт дольше окна — поворот его не сбрасывает. */
    internal val autoHide: PopupV3AutoHide? = if (popup.isToast) {
        design.frame.resolve(0.0).autoHideSeconds.takeIf { it > 0 }?.let { seconds ->
            PopupV3AutoHide(seconds, scheduler, clock) { close(sendEvent = true) }
        }
    } else {
        null
    }

    private val actions by lazy {
        PopupV3ActionHandler(
            sdk = sdk,
            popupId = popup.id,
            transport = transport,
            appHost = { popups()?.appHost ?: PopupsV3.DEFAULT_APP_HOST },
            linkHandler = { popups()?.linkHandler },
            productHandler = { popups()?.productHandler },
            texts = { activity?.get()?.let(::popupTexts) ?: PopupV3Texts() },
            context = { activity?.get() ?: sdk.context },
            onClose = { close(sendEvent = true) },
            onNavigate = { close(sendEvent = false) }
        )
    }

    /** Затемнение или блокировка фона: попап держит экран. */
    private val blocking: Boolean get() = popupBlocking(popup)

    /** Своё окно: всё, что держит экран, кроме тоста — он вью в верхнем окне. */
    private val ownWindow: Boolean get() = blocking && !popup.isToast

    /** Окно попапа на экране — для тестов. */
    internal val view: PopupV3RootView? get() = root

    fun start() {
        PopupV3Slots.take(popup, this)
        ForegroundActivity.addListener(this)
        val current = ForegroundActivity.get()
        if (current == null) {
            popupsV3Log(sdk, LogLevel.DEBUG, "popups v3: popup ${popup.id} waits for an activity")
            return
        }
        attach(current)
    }

    override fun onActivityResumed(activity: Activity) {
        if (closing || this.activity?.get() != null) return
        attach(activity)
    }

    override fun onActivityDestroyed(activity: Activity) {
        if (this.activity?.get() !== activity) return
        detach()
    }

    private fun attach(host: Activity) {
        if (host.isFinishing) return
        val view = try {
            PopupV3RootView(host, popup, design, variables, state, actions, sdk, blocking, onOutside = { close(sendEvent = true) })
        } catch (throwable: Throwable) {
            fail("render failed: ${throwable.javaClass.simpleName}")
            return
        }
        autoHide?.let { timer ->
            view.onHeld = { reason, held -> timer.hold(reason, held) }
        }
        try {
            if (ownWindow) {
                lateinit var window: PopupV3Dialog
                window = PopupV3Dialog(host, view, lightBars(host) && view.overlayAlpha == 0f) {
                    // «Назад» сначала закрывает тост, который лежит в этом окне.
                    if (!PopupV3Slots.backToToast(window.window?.decorView as? ViewGroup)) close(sendEvent = true)
                }
                dialog = window.also { it.show() }
            } else {
                val container = (if (popup.isToast) PopupV3Slots.toastContainer(host) else host.window?.decorView as? ViewGroup)
                    ?: throw IllegalStateException("no window")
                container.addView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            }
        } catch (throwable: Throwable) {
            dialog = null
            (view.parent as? ViewGroup)?.removeView(view)
            if (!shown) fail("no window: ${throwable.javaClass.simpleName}") else popupsV3Log(sdk, LogLevel.DEBUG, "popups v3: popup ${popup.id} could not come back", throwable = throwable)
            return
        }
        activity = WeakReference(host)
        root = view
        PopupV3Slots.attached(this, host, dialog)
        if (popup.isToast) updateBack(host)
        if (!shown) {
            shown = true
            view.animateIn()
            listener.onShown()
            autoHide?.start()
        }
    }

    /** Тост: встать наверх — в окно верхнего попапа или окно активити. */
    override fun raise() {
        val view = root ?: return
        val host = activity?.get() ?: return
        if (!popup.isToast || closing) return
        val target = PopupV3Slots.toastContainer(host) ?: return
        if (view.parent === target && target.indexOfChild(view) == target.childCount - 1) return
        (view.parent as? ViewGroup)?.removeView(view)
        target.addView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        updateBack(host)
    }

    override fun backIn(window: ViewGroup): Boolean {
        if (closing || root?.parent !== window) return false
        close(sendEvent = true)
        return true
    }

    /** «Назад» активити закрывает тост, пока он лежит в её окне (в окне попапа его ловит окно). */
    private fun updateBack(host: Activity) {
        val inActivity = root?.parent === host.window?.decorView
        if (inActivity && backCallback == null && host is ComponentActivity) {
            backCallback = object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() = close(sendEvent = true)
            }.also { host.onBackPressedDispatcher.addCallback(it) }
        } else if (!inActivity) {
            backCallback?.remove()
            backCallback = null
        }
    }

    /** Снять окно без события и без закрытия показа. */
    private fun detach() {
        PopupV3Slots.detached(this)
        backCallback?.remove()
        backCallback = null
        dialog?.let { runCatching { it.dismiss() } }
        dialog = null
        root?.let { (it.parent as? ViewGroup)?.removeView(it) }
        root = null
        activity = null
    }

    fun close(sendEvent: Boolean) {
        if (closing) return
        closing = true
        autoHide?.stop()
        if (sendEvent) transport.event(popup.id, EVENT_CLOSE)
        val view = root
        val finish = {
            detach()
            ForegroundActivity.removeListener(this)
            PopupV3Slots.release(this)
            listener.onClosed()
        }
        if (view == null) finish() else view.animateOut(finish)
    }

    private fun fail(reason: String) {
        closing = true
        autoHide?.stop()
        ForegroundActivity.removeListener(this)
        PopupV3Slots.release(this)
        listener.onFailed(reason)
    }

    private fun lightBars(host: Activity): Boolean {
        val window = host.window ?: return false
        return WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars
    }

    companion object {
        const val EVENT_CLOSE = "close"
    }
}

/**
 * Попап держит экран (затемнение или блокировка фона): модалка и фуллскрин всегда; боттомшит — по
 * умолчанию да, тост и баннер — нет; явные `overlayEnabled` / `lockBackgroundScroll` главнее, без
 * `lockBackgroundScroll` блокировка следует затемнению (как `lock_scroll?` компилятора).
 */
internal fun popupBlocking(popup: PopupV3): Boolean {
    if (popup.layout == PopupV3.Layout.MODAL || popup.layout == PopupV3.Layout.FULLSCREEN) return true
    val frame = popup.design.frame.resolve(0.0)
    val overlay = frame.overlayEnabled ?: (popup.layout == PopupV3.Layout.BOTTOM_SHEET)
    val lock = frame.lockBackgroundScrollOwn ?: (popup.layout == PopupV3.Layout.BOTTOM_SHEET && overlay)
    return overlay || lock
}

/**
 * Окно модалки: во весь экран, прозрачное, edge-to-edge, клавиатура сжимает доступную высоту
 * (IME-инсеты); «назад» закрывает попап с событием.
 */
internal class PopupV3Dialog(
    context: Context,
    private val root: View,
    private val lightBars: Boolean,
    private val onBack: () -> Unit
) : Dialog(context, android.R.style.Theme_Translucent_NoTitleBar) {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setCanceledOnTouchOutside(false)
        val window = window
        if (window != null) {
            window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            WindowCompat.setDecorFitsSystemWindows(window, false)
            @Suppress("DEPRECATION")
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                window.statusBarColor = Color.TRANSPARENT
                window.navigationBarColor = Color.TRANSPARENT
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                window.attributes = window.attributes.apply {
                    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = lightBars
                isAppearanceLightNavigationBars = lightBars
            }
        }
        setContentView(root)
    }

    @Deprecated("Dialog still routes back here, also through OnBackInvokedDispatcher on API 33+")
    override fun onBackPressed() = onBack()
}

/**
 * Корень попапа: затемнение (если есть) и рамка на своём месте. Рамка считает размер по
 * `frameStyle` и breakpoints на текущей ширине экрана; её высота не больше доступной
 * (экран без безопасных зон, клавиатуры и полей макета), лишнее прокручивается внутри.
 *
 * Боттомшит прижат к низу (над клавиатурой) с `offsetY`, не выше 90 % экрана, скруглены только
 * верхние углы, нижняя безопасная зона — отступом содержимого. Тост — по центру у края
 * `placement` с `offsetY` от безопасной зоны, без своего `maxWidth` не шире экрана − 32;
 * скринридер объявляет его (live region).
 */
@SuppressLint("ViewConstructor")
internal class PopupV3RootView(
    context: Context,
    private val popup: PopupV3,
    private val design: PopupV3Design,
    variables: Map<String, String>,
    state: PopupV3State,
    actions: PopupV3Actions,
    sdk: SDK?,
    private val blocking: Boolean,
    private val onOutside: () -> Unit
) : FrameLayout(context) {

    private val overlay: View?
    val frame: PopupV3FrameView
    val overlayAlpha: Float
    private var lastInsets: List<Int> = emptyList()
    private var frameX = 0
    private var frameY = 0
    private var anchoredBottom = false
    private var resolvedFor = -1.0
    private lateinit var resolved: PopupV3Frame.Resolved

    /** Тост держат: палец на рамке (`touch`) или фокус в её поле (`focus`) — для паузы автоскрытия. */
    var onHeld: ((reason: String, held: Boolean) -> Unit)? = null

    private val layoutWatcher = ViewTreeObserver.OnGlobalLayoutListener {
        if (insets() != lastInsets) requestLayout()
    }

    private val focusWatcher = ViewTreeObserver.OnGlobalFocusChangeListener { _, _ -> onHeld?.invoke(HOLD_FOCUS, frame.findFocus() != null) }

    init {
        val metrics = resources.displayMetrics
        val probe = design.frame.resolve(metrics.widthPixels / metrics.density.toDouble())
        val overlayOn = when (popup.layout) {
            PopupV3.Layout.FULLSCREEN -> false
            PopupV3.Layout.MODAL, PopupV3.Layout.BOTTOM_SHEET -> probe.overlayEnabled ?: true
            PopupV3.Layout.BANNER, PopupV3.Layout.INLINE, PopupV3.Layout.TOAST -> probe.overlayEnabled ?: false
        }
        overlayAlpha = if (overlayOn) probe.overlayOpacity.toFloat() else 0f
        overlay = if (blocking) View(context).apply {
            setBackgroundColor(if (overlayOn) (probe.overlayColor and 0x00FFFFFF) or (0xFF shl 24) else Color.TRANSPARENT)
            alpha = overlayAlpha
            isClickable = true
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            if (overlayOn) setOnClickListener { tappedOutside() }
            addView(this, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        } else {
            null
        }
        if (popup.layout == PopupV3.Layout.FULLSCREEN) setBackgroundColor(probe.background)
        val render = PopupV3RenderContext(
            context = context,
            texts = popupTexts(context),
            variables = variables,
            state = state,
            actions = actions,
            sdk = sdk,
            screenWidthPx = metrics.widthPixels,
            screenHeightPx = metrics.heightPixels,
            frameBackground = probe.background
        )
        frame = PopupV3FrameView(context, swipeEdge = swipeEdge(popup), edgeRules = popup.layout != PopupV3.Layout.BANNER, onSwiped = { actions.close() })
        frame.onTouched = { held -> onHeld?.invoke(HOLD_TOUCH, held) }
        frame.setContent(PopupV3Renderer.content(design, render))
        addView(frame)
        if (popup.isToast) ViewCompat.setAccessibilityLiveRegion(frame, ViewCompat.ACCESSIBILITY_LIVE_REGION_POLITE)
        isClickable = false
        clipChildren = false
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        viewTreeObserver.addOnGlobalLayoutListener(layoutWatcher)
        viewTreeObserver.addOnGlobalFocusChangeListener(focusWatcher)
        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            requestLayout()
            insets
        }
        ViewCompat.requestApplyInsets(this)
    }

    override fun onDetachedFromWindow() {
        viewTreeObserver.removeOnGlobalLayoutListener(layoutWatcher)
        viewTreeObserver.removeOnGlobalFocusChangeListener(focusWatcher)
        onHeld?.invoke(HOLD_TOUCH, false)
        onHeld?.invoke(HOLD_FOCUS, false)
        super.onDetachedFromWindow()
    }

    /** Тап мимо рамки по затемнению: открытая клавиатура только убирается, иначе попап закрывается. */
    private fun tappedOutside() {
        val field = frame.findFocus()
        val keyboard = ViewCompat.getRootWindowInsets(this)?.isVisible(WindowInsetsCompat.Type.ime()) == true
        if (field != null && keyboard) {
            (context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
                ?.hideSoftInputFromWindow(field.windowToken, 0)
            field.clearFocus()
            return
        }
        onOutside()
    }

    /** Безопасные зоны (лево, верх, право, низ) и клавиатура — px. */
    private fun insets(): List<Int> {
        // До API 23 инсеты окна не узнать — считаются нулевыми.
        val root = ViewCompat.getRootWindowInsets(this) ?: return listOf(0, 0, 0, 0, 0)
        val bars = root.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
        val ime = root.getInsets(WindowInsetsCompat.Type.ime())
        return listOf(bars.left, bars.top, bars.right, bars.bottom, ime.bottom)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        val insets = insets()
        lastInsets = insets
        val (left, top, right, barBottom, ime) = insets
        val bottom = max(barBottom, ime)
        val density = resources.displayMetrics.density.toDouble()
        val widthDp = width / density
        val heightDp = height / density
        if (widthDp != resolvedFor) {
            resolvedFor = widthDp
            resolved = design.frame.resolve(widthDp)
            frame.applyFrame(resolved, fullscreen = popup.layout == PopupV3.Layout.FULLSCREEN, topCorners = popup.layout == PopupV3.Layout.BOTTOM_SHEET)
        }
        val margin = context.popupDp(LAYOUT_MARGIN)
        val safeWidth = (width - left - right).coerceAtLeast(0)
        when (popup.layout) {
            PopupV3.Layout.FULLSCREEN -> {
                val safeHeight = (height - top - bottom).coerceAtLeast(0)
                frame.configure(safeWidth, 0, safeHeight, safeHeight)
                frameX = left
                frameY = top
                anchoredBottom = false
            }
            PopupV3.Layout.MODAL -> {
                val frameWidth = minOf(context.popupDp(resolved.frameWidth(widthDp)), safeWidth)
                frame.configure(
                    frameWidth,
                    context.popupDp(resolved.frameMinHeight(heightDp)),
                    resolved.frameHeight(heightDp)?.let(context::popupDp),
                    (height - top - bottom - 2 * margin).coerceAtLeast(0)
                )
                frameX = left + (safeWidth - frameWidth) / 2
                frameY = top
                anchoredBottom = false
            }
            PopupV3.Layout.BOTTOM_SHEET -> {
                val offsetY = context.popupDp(resolved.offsetY)
                // Над клавиатурой; без неё лист у края экрана, а нижняя зона — отступом содержимого.
                val keyboard = ime > barBottom
                val edge = if (keyboard) ime else 0
                frame.setExtraBottom(if (keyboard) 0 else barBottom)
                val frameWidth = minOf(context.popupDp(resolved.frameWidth(widthDp)), safeWidth)
                frame.configure(
                    frameWidth,
                    context.popupDp(resolved.frameMinHeight(heightDp)),
                    resolved.frameHeight(heightDp)?.let(context::popupDp),
                    minOf((height * SHEET_MAX_HEIGHT).toInt(), height - top - edge - offsetY).coerceAtLeast(0)
                )
                frameX = left + (safeWidth - frameWidth) / 2
                anchoredBottom = true
                frameY = height - edge - offsetY
            }
            PopupV3.Layout.TOAST -> {
                val offsetY = context.popupDp(resolved.offsetY)
                val ownLimit = resolved.maxWidth != null && resolved.maxWidthMode != "none"
                val limit = if (ownLimit) safeWidth else safeWidth - context.popupDp(TOAST_SIDE_GAP)
                val frameWidth = minOf(context.popupDp(resolved.frameWidth(widthDp)), limit.coerceAtLeast(0))
                frame.configure(
                    frameWidth,
                    context.popupDp(resolved.frameMinHeight(heightDp)),
                    resolved.frameHeight(heightDp)?.let(context::popupDp),
                    (height - top - bottom - offsetY - margin).coerceAtLeast(0)
                )
                frameX = left + (safeWidth - frameWidth) / 2
                anchoredBottom = popup.placement == PopupV3.Placement.BOTTOM
                frameY = if (anchoredBottom) height - bottom - offsetY else top + offsetY
            }
            PopupV3.Layout.BANNER, PopupV3.Layout.INLINE -> {
                val offsetX = context.popupDp(resolved.offsetX)
                val offsetY = context.popupDp(resolved.offsetY)
                val frameWidth = minOf(context.popupDp(resolved.frameWidth(widthDp)), (safeWidth - 2 * offsetX).coerceAtLeast(0))
                frame.configure(
                    frameWidth,
                    context.popupDp(resolved.frameMinHeight(heightDp)),
                    resolved.frameHeight(heightDp)?.let(context::popupDp),
                    (height - top - bottom - offsetY - margin).coerceAtLeast(0)
                )
                frameX = left + (safeWidth - frameWidth) / 2
                anchoredBottom = popup.placement == PopupV3.Placement.BOTTOM
                frameY = if (anchoredBottom) height - bottom - offsetY else top + offsetY
            }
        }
        // Настоящие ограничения в спеках: с теми же спеками вью не перемеряется, и клавиатура не
        // сжала бы рамку.
        frame.measure(
            MeasureSpec.makeMeasureSpec(frame.frameWidth, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(frame.frameMaxHeight, MeasureSpec.AT_MOST)
        )
        if (popup.layout == PopupV3.Layout.MODAL) {
            val area = height - top - bottom
            frameY = top + ((area - frame.measuredHeight) / 2).coerceAtLeast(margin)
        }
        if (anchoredBottom) frameY -= frame.measuredHeight
        overlay?.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
        setMeasuredDimension(width, height)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        overlay?.layout(0, 0, r - l, b - t)
        frame.layout(frameX, frameY, frameX + frame.measuredWidth, frameY + frame.measuredHeight)
    }

    /** Сдвиг рамки за её край — откуда она выезжает и куда уходит. */
    private fun offscreen(): Float = if (anchoredBottom) (height - frame.top).toFloat() else -frame.bottom.toFloat()

    /**
     * Появление: баннер выезжает от края; боттомшит — снизу, тост — от своего края с проявлением
     * (0,25 с, как web); остальное проявляется. При выключенных анимациях системы — сразу.
     */
    fun animateIn() {
        overlay?.let { view ->
            view.alpha = 0f
            view.animate().alpha(overlayAlpha).setDuration(ANIMATION_MS).start()
        }
        frame.alpha = 0f
        frame.post {
            when (popup.layout) {
                PopupV3.Layout.BANNER, PopupV3.Layout.BOTTOM_SHEET -> {
                    frame.alpha = 1f
                    frame.translationY = offscreen()
                    frame.animate().translationY(0f).setDuration(EDGE_ANIMATION_MS).setInterpolator(DecelerateInterpolator()).start()
                }
                PopupV3.Layout.TOAST -> {
                    frame.translationY = offscreen()
                    frame.animate().translationY(0f).alpha(1f).setDuration(EDGE_ANIMATION_MS).setInterpolator(DecelerateInterpolator()).start()
                    announce()
                }
                else -> {
                    frame.scaleX = 0.96f
                    frame.scaleY = 0.96f
                    frame.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(ANIMATION_MS).setInterpolator(DecelerateInterpolator()).start()
                }
            }
        }
    }

    /** Текст тоста для скринридера — как `role="status"` web. */
    internal fun spokenText(): String = texts(frame).joinToString(". ")

    private fun texts(view: View): List<String> = when {
        view.visibility != View.VISIBLE -> emptyList()
        view is android.widget.TextView && view !is EditText -> listOfNotNull(view.text?.toString()?.trim()?.takeIf { it.isNotEmpty() })
        view is ViewGroup -> (0 until view.childCount).flatMap { texts(view.getChildAt(it)) }
        else -> emptyList()
    }

    @Suppress("DEPRECATION")
    private fun announce() {
        val manager = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? android.view.accessibility.AccessibilityManager
        if (manager?.isEnabled == true) spokenText().takeIf { it.isNotEmpty() }?.let(frame::announceForAccessibility)
    }

    fun animateOut(end: () -> Unit) {
        var finished = false
        val done = {
            if (!finished) {
                finished = true
                end()
            }
        }
        overlay?.animate()?.alpha(0f)?.setDuration(CLOSE_MS)?.start()
        val animator = frame.animate().setDuration(CLOSE_MS)
        when (popup.layout) {
            PopupV3.Layout.BANNER, PopupV3.Layout.BOTTOM_SHEET -> animator.translationY(offscreen())
            PopupV3.Layout.TOAST -> animator.translationY(offscreen()).alpha(0f)
            else -> animator.alpha(0f).scaleX(0.96f).scaleY(0.96f)
        }
        animator.withEndAction(done).start()
        // Окно могли снять раньше конца анимации: показ всё равно закрывается.
        postDelayed(done, CLOSE_MS + 100)
        if (!isAttachedToWindow) done()
    }

    companion object {
        const val LAYOUT_MARGIN = 16.0
        const val ANIMATION_MS = 220L
        const val EDGE_ANIMATION_MS = 250L
        const val CLOSE_MS = 180L
        const val SHEET_MAX_HEIGHT = 0.9
        const val TOAST_SIDE_GAP = 32.0
        const val HOLD_TOUCH = "touch"
        const val HOLD_FOCUS = "focus"

        /** -1 — свайп вверх (баннер или тост сверху), 1 — вниз (снизу, боттомшит), 0 — без свайпа. */
        fun swipeEdge(popup: PopupV3): Int = when (popup.layout) {
            PopupV3.Layout.BOTTOM_SHEET -> 1
            PopupV3.Layout.BANNER, PopupV3.Layout.TOAST -> if (popup.placement == PopupV3.Placement.BOTTOM) 1 else -1
            else -> 0
        }
    }
}

/**
 * Рамка попапа: фон, граница, радиус и отступ из `frameStyle`; содержимое прокручивается
 * внутри, если выше доступной высоты, — рамка остаётся на месте. У баннера, боттомшита и тоста
 * свайп к своему краю закрывает попап, когда прокручивать дальше некуда.
 *
 * [edgeRules] — пороги боттомшита и тоста ([PopupV3Swipe]): ось жеста фиксируется по первому
 * сдвигу (горизонтальный — карусели, не закрытию), свайп из поля ввода не начинается, рамка
 * идёт за пальцем только к краю и иначе пружиной возвращается.
 */
@SuppressLint("ViewConstructor")
internal class PopupV3FrameView(
    context: Context,
    /** -1 — свайп вверх, 1 — вниз, 0 — без свайпа. */
    private val swipeEdge: Int,
    private val onSwiped: () -> Unit,
    private val edgeRules: Boolean = false
) : FrameLayout(context) {

    private val scroll = ScrollView(context).apply {
        isFillViewport = true
        overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        isVerticalScrollBarEnabled = true
    }
    private var widthPx = 0
    private var minHeightPx = 0
    private var fixedHeightPx: Int? = null
    private var maxHeightPx = MAX_HEIGHT
    private var insetPx = 0
    private var extraBottomPx = 0
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var downTime = 0L
    private var dragging = false
    /** Жест этого касания уже решён: не свайп-закрытие (горизонтальный, из поля ввода, не к краю). */
    private var declined = false
    private var velocity: VelocityTracker? = null

    /** Палец на рамке: `true` на касании, `false` на отпускании. */
    var onTouched: ((Boolean) -> Unit)? = null

    init {
        addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        // Касания внутри рамки не уходят затемнению и приложению.
        isClickable = true
    }

    fun setContent(content: View) {
        scroll.removeAllViews()
        scroll.addView(content, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    /** [topCorners] — скруглены только верхние углы (боттомшит). */
    fun applyFrame(frame: PopupV3Frame.Resolved, fullscreen: Boolean, topCorners: Boolean = false) {
        val border = if (fullscreen) 0.0 else frame.borderWidth
        val radius = if (fullscreen) 0.0 else frame.radius
        background = popupBackground(context, frame.background, radius, border, frame.borderColor).apply {
            if (topCorners) {
                val r = context.popupDpF(radius)
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
        }
        insetPx = context.popupDp(frame.padding) + if (border > 0) context.popupDp(border).coerceAtLeast(1) else 0
        setPadding(insetPx, insetPx, insetPx, insetPx + extraBottomPx)
        if (topCorners && radius > 0) {
            val r = context.popupDpF(radius)
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: View, outline: android.graphics.Outline) {
                    // Нижние углы прямые: скруглённый контур уходит за низ рамки.
                    outline.setRoundRect(0, 0, view.width, view.height + r.toInt(), r)
                }
            }
        }
        clipToOutline = radius > 0
    }

    /** Добавка к нижнему отступу содержимого — безопасная зона под боттомшитом. */
    fun setExtraBottom(px: Int) {
        if (px == extraBottomPx) return
        extraBottomPx = px
        setPadding(insetPx, insetPx, insetPx, insetPx + extraBottomPx)
    }

    val frameWidth: Int get() = widthPx
    val frameMaxHeight: Int get() = maxHeightPx

    fun configure(width: Int, minHeight: Int, fixedHeight: Int?, maxHeight: Int) {
        if (width == widthPx && minHeight == minHeightPx && fixedHeight == fixedHeightPx && maxHeight == maxHeightPx) return
        widthPx = width
        minHeightPx = minHeight
        fixedHeightPx = fixedHeight
        maxHeightPx = maxHeight
        forceLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val inner = (widthPx - paddingLeft - paddingRight).coerceAtLeast(0)
        val padding = paddingTop + paddingBottom
        scroll.measure(MeasureSpec.makeMeasureSpec(inner, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        val content = (scroll.getChildAt(0)?.measuredHeight ?: 0) + padding
        val wanted = (fixedHeightPx ?: content).coerceAtLeast(minHeightPx)
        val height = wanted.coerceAtMost(maxHeightPx).coerceAtLeast(padding)
        scroll.measure(
            MeasureSpec.makeMeasureSpec(inner, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec((height - padding).coerceAtLeast(0), MeasureSpec.EXACTLY)
        )
        setMeasuredDimension(widthPx, height)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> onTouched?.invoke(true)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> onTouched?.invoke(false)
        }
        return super.dispatchTouchEvent(event)
    }

    /** Свайп к краю, когда содержимое дальше в эту сторону не прокручивается. */
    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (swipeEdge == 0) return super.onInterceptTouchEvent(event)
        return track(event) || super.onInterceptTouchEvent(event)
    }

    /**
     * Начало свайпа: касание запоминается, на сдвиге решается, свайп ли это к краю. Зовётся и из
     * [onTouchEvent]: касание мимо дочерних вью (по отступу рамки) достаётся самой рамке, и
     * перехвата у неё тогда не бывает. `true` — свайп пошёл.
     */
    private fun track(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.rawX
                downY = event.rawY
                downTime = event.eventTime
                dragging = false
                // Поле ввода: там свой жест (выделение, курсор).
                declined = edgeRules && inInput(this, event.rawX, event.rawY)
                velocity?.recycle()
                velocity = VelocityTracker.obtain().also { it.addMovement(event) }
            }
            MotionEvent.ACTION_MOVE -> {
                if (dragging) return true
                velocity?.addMovement(event)
                if (declined) return false
                val dx = event.rawX - downX
                val dy = event.rawY - downY
                if (edgeRules && abs(dx) > touchSlop && abs(dx) >= abs(dy)) {
                    // Ось — по первому сдвигу: горизонтальный жест (карусель) закрытие не начинает.
                    declined = true
                    return false
                }
                val towardEdge = if (swipeEdge < 0) dy < -touchSlop else dy > touchSlop
                val canScroll = scroll.canScrollVertically(if (swipeEdge < 0) 1 else -1)
                if (towardEdge && !canScroll) {
                    dragging = true
                    animate().cancel()
                    parent?.requestDisallowInterceptTouchEvent(true)
                    return true
                }
                if (edgeRules && abs(dy) > touchSlop) declined = true
            }
        }
        return false
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (swipeEdge != 0 && !dragging && event.actionMasked == MotionEvent.ACTION_MOVE) track(event)
        if (!dragging) return super.onTouchEvent(event)
        velocity?.addMovement(event)
        val dy = event.rawY - downY
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> translationY = if (swipeEdge < 0) dy.coerceAtMost(0f) else dy.coerceAtLeast(0f)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = false
                val tracker = velocity
                tracker?.computeCurrentVelocity(1000)
                val speed = (tracker?.yVelocity ?: 0f) * swipeEdge
                velocity?.recycle()
                velocity = null
                val density = resources.displayMetrics.density.toDouble()
                val closes = if (edgeRules) {
                    // The only MOVE may have intercepted a child, leaving translationY unchanged.
                    // The final position also accounts for a finger returning away from the edge.
                    val shift = (dy * swipeEdge).coerceAtLeast(0f) / density
                    event.actionMasked == MotionEvent.ACTION_UP &&
                        PopupV3Swipe.closes(shift, height / density, event.eventTime - downTime)
                } else {
                    abs(translationY) > height / 3f || speed > FLING_DP * resources.displayMetrics.density
                }
                if (closes) {
                    onSwiped()
                } else if (edgeRules) {
                    animate().translationY(0f).setDuration(SPRING_MS).setInterpolator(android.view.animation.OvershootInterpolator(SPRING_TENSION)).start()
                } else {
                    animate().translationY(0f).setDuration(150).start()
                }
            }
        }
        return true
    }

    /** Точка экрана ([x], [y]) попадает в поле ввода внутри [view]. */
    private fun inInput(view: View, x: Float, y: Float): Boolean {
        if (!view.isShown) return false
        val location = IntArray(2)
        view.getLocationOnScreen(location)
        if (x < location[0] || y < location[1] || x > location[0] + view.width || y > location[1] + view.height) return false
        if (view is EditText) return true
        val group = view as? ViewGroup ?: return false
        return (0 until group.childCount).any { inInput(group.getChildAt(it), x, y) }
    }

    private companion object {
        const val FLING_DP = 800f
        const val SPRING_MS = 200L
        const val SPRING_TENSION = 1.2f
        /** Без предела: верхняя граница размера в `MeasureSpec`. */
        const val MAX_HEIGHT = (1 shl 30) - 1
    }
}

/**
 * Действия элементов на устройстве: события попапа, ссылки (сначала обработчик хоста),
 * буфер, подписка и сегмент, профиль, отзыв опроса через API v3 опросов, клик по товару.
 */
internal class PopupV3ActionHandler(
    private val sdk: SDK,
    private val popupId: Int,
    private val transport: PopupsV3Transport,
    private val appHost: () -> String,
    private val linkHandler: () -> ((String) -> Boolean)?,
    private val productHandler: () -> ((PersonalizationProduct) -> Boolean)?,
    private val texts: () -> PopupV3Texts,
    private val context: () -> Context,
    private val onClose: () -> Unit,
    /** Хост открыл ссылку или товар у себя: попап уходит, как со страницы web при переходе, — без `close`. */
    private val onNavigate: () -> Unit = {},
    /** Игра на экране: окно попапа закрывается с `close`, как `closePopup()` web; баннер группы остаётся. */
    private val onGame: () -> Unit = onClose
) : PopupV3Actions {

    private val formEvents = PopupV3FormEvents()
    override val formSubmitted: Boolean get() = formEvents.submitted

    private fun formEvent(event: String, channel: String? = null) {
        MainThread.run {
            formEvents.send { done -> transport.event(popupId, event, channel, done) }
        }
    }

    override fun wheelSpin(elementId: String, requireForm: Boolean, callback: (com.personalization.popups.PopupV3WheelReply) -> Unit) {
        val spin = { transport.wheelSpin(popupId, elementId, sdk.popups.testMode, callback) }
        if (requireForm) formEvents.await(spin) else spin()
    }

    override fun prize() = transport.event(popupId, "prize")

    /**
     * Открытие игры: `false` — не начато; [shown] — дошло до показа (`true` — игра на экране). В тестах — подмена.
     */
    internal var games: (context: Context, code: String, sdk: SDK, popupId: String, host: String, shown: (Boolean) -> Unit) -> Boolean =
        { context, code, sdk, popupId, host, shown ->
            com.personalization.games.PersonalizationGames.open(
                context, code, sdk, null, com.personalization.games.PersonalizationGameSource.POPUP, popupId, host, null, shown
            )
        }

    /**
     * Игра с `source=popup` и id попапа на хосте попапов. Попап закрывается, когда игра на экране; не открылась или
     * не показалась — запасная ссылка, попап остаётся.
     */
    override fun game(code: String, fallback: String?) {
        var settled = false
        val outcome = { shown: Boolean ->
            if (!settled) {
                settled = true
                if (shown) onGame() else openLink(fallback)
            }
        }
        val started = code.isNotBlank() && try {
            games(context(), code, sdk, popupId.toString(), appHost(), outcome)
        } catch (throwable: Throwable) {
            popupsV3Log(sdk, LogLevel.ERROR, "popups v3: the game could not be opened", throwable = throwable)
            false
        }
        if (!started) outcome(false)
    }

    /** Транспорт опросов; в тестах — подмена. */
    internal var reviews: com.personalization.ui.widgets.StoriesPollsTransport? = null

    override fun close() = onClose()

    override fun click() = transport.event(popupId, EVENT_CLICK)

    /**
     * Ссылка попапа (кнопка, ссылка элемента, «применить» промокода, товар) — с метками и источником
     * попапа ([PopupV3Attribution]): сначала обработчик
     * хоста — открыл сам, попап уходит без `close`, как после товара; нет обработчика, он вернул
     * `false` или упал — системно (`ACTION_VIEW`), попап остаётся.
     */
    override fun openLink(url: String?) {
        val safe = PopupV3Links.safe(url) ?: return
        PopupV3Attribution.remember(sdk, popupId)
        val link = PopupV3Attribution.mark(safe, popupId)
        val handler = linkHandler()
        if (handler != null) {
            val handled = try {
                handler(link)
            } catch (throwable: Throwable) {
                SdkLogs.log(LogLevel.ERROR, LogCodes.CALLBACK_FAILED, "popups v3: the link handler threw", sdk.logShopId, throwable = throwable)
                false
            }
            if (handled) {
                onNavigate()
                return
            }
        }
        val host = context()
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(link))
        if (host !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            host.startActivity(intent)
        } catch (exception: ActivityNotFoundException) {
            popupsV3Log(sdk, LogLevel.ERROR, "popups v3: no app can open the link")
        } catch (exception: RuntimeException) {
            popupsV3Log(sdk, LogLevel.ERROR, "popups v3: the link could not be opened", throwable = exception)
        }
    }

    override fun copy(text: String) {
        val clipboard = context().getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText("promo", text))
    }

    /** Подписка email с флагами согласия, затем сегмент по did; события `subscribe` и `submit`. */
    override fun subscribe(spec: PopupV3Specs.Email, email: String, callback: (String?) -> Unit) {
        sdk.manageSubscription(email, null, flags(spec.consentFields), object : OnApiCallbackListener() {
            override fun onSuccess(response: JSONObject?) {
                spec.segmentId?.let(::addToSegment)
                formEvent(EVENT_SUBSCRIBE, CHANNEL_EMAIL)
                formEvent(EVENT_SUBMIT)
                MainThread.run { callback(null) }
            }

            override fun onError(code: Int, msg: String?) {
                MainThread.run { callback(errorText(msg)) }
            }
        })
    }

    /**
     * Профиль (стандартные поля и свои свойства), затем флаги согласия, если галочка
     * отмечена, затем сегмент по did; событие `submit`.
     */
    override fun saveProfile(spec: PopupV3Specs.Form, values: Map<String, String>, consent: Boolean, callback: (String?) -> Unit) {
        val finish = {
            spec.segmentId?.let(::addToSegment)
            formEvent(EVENT_SUBMIT)
            MainThread.run { callback(null) }
        }
        val fail = { message: String? -> MainThread.run { callback(errorText(message)) } }
        val consentStep = {
            if (consent && spec.consentFields.isNotEmpty()) {
                sdk.manageSubscription(values["email"], values["phone"], flags(spec.consentFields), object : OnApiCallbackListener() {
                    override fun onSuccess(response: JSONObject?) = finish()
                    override fun onError(code: Int, msg: String?) = fail(msg)
                })
            } else {
                finish()
            }
        }
        if (values.isEmpty()) {
            consentStep()
            return
        }
        val params = ProfileParams.Builder().apply { values.forEach { (key, value) -> put(key, value) } }.build()
        sdk.profile(params, object : OnApiCallbackListener() {
            override fun onSuccess(response: JSONObject?) = consentStep()
            override fun onError(code: Int, msg: String?) = fail(msg)
        })
    }

    /**
     * Сегмент попапа по did: на новом ядре — `segments.add` (тот же `segments/add`, `segment_id` числом, как в
     * контракте); на старом ядре или для id, который не целое положительное число, — старый `addToSegment`.
     */
    @OptIn(BridgeApi::class)
    private fun addToSegment(segmentId: String) {
        val id = segmentId.trim().toIntOrNull()?.takeIf { it > 0 }
        if (id != null && sdk.core?.isV2 == true) {
            sdk.segments.add(id, null, null, CompletionListener { })
        } else {
            sdk.addToSegment(segmentId, null, null)
        }
    }

    /** Отзыв: `POST /api/v3/polls/{type}/reviews` на хосте ЛК; событие `submit`. */
    override fun review(spec: PopupV3Specs.Survey, rate: Int, comment: String?, callback: (String?) -> Unit) {
        val transport = reviews ?: StoriesPollsApi(sdk, appHost())
        transport.review(spec.type, spec.reviewBody(rate, comment)) { result ->
            when (result) {
                is StoriesPollsResult.Success -> {
                    formEvent(EVENT_SUBMIT)
                    callback(null)
                }
                is StoriesPollsResult.Failure -> callback(result.message?.takeIf { it.isNotBlank() } ?: texts().sendFailed)
            }
        }
    }

    /**
     * Тап по товару ленты: `click`, затем обработчик хоста — открыл сам, попап уходит без `close`;
     * нет обработчика, он вернул `false` или упал — ссылка товара (`deeplink`, иначе `url`)
     * обычным путём ссылок ([openLink]).
     */
    override fun product(product: PersonalizationProduct) {
        click()
        PopupV3Attribution.remember(sdk, popupId)
        val handler = productHandler()
        if (handler != null) {
            val handled = try {
                handler(product)
            } catch (throwable: Throwable) {
                SdkLogs.log(LogLevel.ERROR, LogCodes.CALLBACK_FAILED, "popups v3: the product handler threw", sdk.logShopId, mapOf("product" to product.id), throwable)
                false
            }
            if (handled) {
                onNavigate()
                return
            }
        }
        openLink(product.deeplink?.takeIf { it.isNotBlank() } ?: product.url)
    }

    private fun flags(fields: List<String>): HashMap<String, Boolean> = HashMap(fields.associateWith { true })

    /** Сообщение сервера (`message` тела ошибки), иначе общий текст. */
    private fun errorText(raw: String?): String {
        val message = raw?.let { body ->
            runCatching { JSONObject(body).optString("message") }.getOrNull()?.takeIf { it.isNotBlank() }
        }
        return message ?: texts().sendFailed
    }

    companion object {
        const val EVENT_CLICK = "click"
        const val EVENT_SUBMIT = "submit"
        const val EVENT_SUBSCRIBE = "subscribe"
        const val CHANNEL_EMAIL = "email"
    }
}
