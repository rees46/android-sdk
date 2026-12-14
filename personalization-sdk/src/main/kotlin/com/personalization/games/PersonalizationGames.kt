package com.personalization.games

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.personalization.Cancellable
import com.personalization.LogLevel
import com.personalization.R
import com.personalization.Rees46
import com.personalization.SDK
import com.personalization.features.inAppNotification.impl.ForegroundActivity
import com.personalization.logs.LogCodes
import com.personalization.logs.SdkLogs
import com.personalization.ui.widgets.MainThread
import com.personalization.ui.widgets.PersonalizationStories
import com.personalization.ui.widgets.StoriesApiV3
import org.json.JSONObject

/**
 * Игры (DEV-4968): HTML5-страница игры на CDN кластера во весь экран поверх приложения, в WebView.
 * Страница сама грузит настройки, стартует попытку и получает приз; SDK пробрасывает ей
 * возможности устройства (вибрация, «Поделиться», ссылки, акселерометр) по протоколу
 * `r46_game` и передаёт события игры слушателям SDK ([com.personalization.Rees46.addEventListener],
 * `source: game`): `game_open`, `game_start` (`session_id`), `game_finish` (`session_id`, `won`,
 * `outcome`, `value`, `score`), `game_close` — у всех `source` и `source_id`.
 *
 * Открывают игру [open] (в том числе из обработчика диплинка приложения), кнопка «Игра» слайда
 * сторис API v3 и кнопка попапа v3. Одновременно открыта одна игра: новая закрывает прежнюю.
 * «Назад» закрывает игру.
 */
object PersonalizationGames {

    /** CDN страницы игр без схемы; `null` — по хосту API SDK (`api.rees46.ru` → `cdn.rees46.ru`). */
    @JvmStatic
    @Volatile
    var cdnHost: String? = null

    /**
     * Хост ЛК для параметра `api` страницы без схемы; `null` — хост ленты, откуда открыта игра,
     * затем [PersonalizationStories.apiV3Domain], затем `Rees46Config.appDomain`. Страница
     * принимает только https-хосты ЛК REES46 и white label.
     */
    @JvmStatic
    @Volatile
    var apiHost: String? = null

    /** Открыта ли сейчас игра. */
    @JvmStatic
    val isOpen: Boolean get() = current != null

    /** Игра на экране или уже открывается (ждёт инстанс или did, не дольше [OPEN_TIMEOUT_MS]): попапы v3 её ждут. */
    internal val isOpenOrOpening: Boolean get() = current != null || synchronized(requestLock) { pending != null }

    // Written on the main thread, read by isOpen and close() on any thread.
    @Volatile
    private var current: GameSession? = null
    private val requestLock = Any()
    private var generation = 0L
    private var pending: OpenRequest? = null

    @Volatile
    private var currentGeneration = 0L

    /** Пределы ожидания открытий; токен сообщения — запрос. */
    private val limits by lazy { Handler(Looper.getMainLooper()) }

    /** Слушатели закрытия игры или отмены открывающейся (движки попапов v3 ждут его); зовутся на главном потоке. */
    private val closeListeners = java.util.concurrent.CopyOnWriteArraySet<() -> Unit>()

    internal fun addCloseListener(listener: () -> Unit) {
        closeListeners += listener
    }

    internal fun removeCloseListener(listener: () -> Unit) {
        closeListeners -= listener
    }

    private fun notifyClosed() = closeListeners.forEach { listener ->
        try {
            listener()
        } catch (throwable: Throwable) {
            SdkLogs.log(LogLevel.ERROR, LogCodes.CALLBACK_FAILED, "games: a close listener threw", throwable = throwable)
        }
    }

    /** Запрос принадлежит pending до показа; затем его callback принадлежит сессии. */
    private class OpenRequest(val generation: Long, onClose: (() -> Unit)?) {
        private var callback = onClose

        /** Ожидание инстанса (открытие без [SDK]); снимается, когда запрос уходит из pending. */
        @Volatile
        var instanceWait: Cancellable? = null

        // Только на main, обнуляем до вызова пользовательского кода (возможен повторный open/close).
        fun finish() {
            val onClose = callback
            callback = null
            try {
                onClose?.invoke()
            } catch (throwable: Throwable) {
                SdkLogs.log(LogLevel.ERROR, LogCodes.CALLBACK_FAILED, "games: onClose threw", throwable = throwable)
            }
        }
    }

    private fun isPending(request: OpenRequest): Boolean = synchronized(requestLock) { pending === request }

    /** Запрос ушёл из pending (дошёл до показа, отменён, заменён, не дождался): его предел и ожидание инстанса больше не нужны. */
    private fun settle(request: OpenRequest) {
        limits.removeCallbacksAndMessages(request)
        request.instanceWait?.cancel()
        request.instanceWait = null
    }

    /**
     * Открытие не дождалось инстанса или did за [OPEN_TIMEOUT_MS]: отменяется, как неудавшийся показ, — onClose, слушатели
     * закрытия (попапы v3 больше не ждут), `onShown(false)` (кнопка попапа уходит на запасную ссылку). Прежняя игра остаётся.
     */
    private fun expire(request: OpenRequest, onShown: ((Boolean) -> Unit)?) {
        synchronized(requestLock) {
            if (pending !== request) return
            pending = null
        }
        settle(request)
        SdkLogs.log(LogLevel.WARNING, LogCodes.UI, "games: no SDK instance or did in ${OPEN_TIMEOUT_MS / 1000} s, the game is not opened")
        request.finish()
        notifyClosed()
        try {
            onShown?.invoke(false)
        } catch (throwable: Throwable) {
            SdkLogs.log(LogLevel.ERROR, LogCodes.CALLBACK_FAILED, "games: onShown threw", throwable = throwable)
        }
    }

    /**
     * Открыть игру [code] (`source=sdk`) поверх активности на экране. [sdk] — инстанс (иначе по
     * [shopId] или единственный зарегистрированный); показ ждёт did. Инстанс и did открытие ждёт не дольше 15 с:
     * не дождалось — отменяется. [onClose] — игру закрыли или отменили ожидающее открытие.
     * `false` — пустой код или инстанса нет.
     */
    @JvmStatic
    @JvmOverloads
    fun open(context: Context, code: String, sdk: SDK? = null, shopId: String? = null, onClose: (() -> Unit)? = null): Boolean =
        open(context, code, sdk, shopId, PersonalizationGameSource.SDK, null, null, onClose)

    /** Закрыть открытую игру и отменить ожидающее открытие. */
    @JvmStatic
    fun close() {
        val (closedGeneration, cancelled) = synchronized(requestLock) {
            val cancelled = pending
            pending = null
            ++generation to cancelled
        }
        cancelled?.let(::settle)
        MainThread.run {
            cancelled?.let {
                it.finish()
                notifyClosed()
            }
            if (currentGeneration < closedGeneration) current?.close()
        }
    }

    /**
     * Открытие с источником: кнопки сторис и попапов. [sourceHost] — хост ЛК ленты, откуда открыта игра.
     * [onShown] — на главном потоке, когда дошло до показа: `true` — игра на экране, `false` — показать её не вышло
     * (нет активности, окно не открылось, инстанс или did не пришли за [OPEN_TIMEOUT_MS]). Отменённое или заменённое
     * до показа открытие его не зовёт.
     */
    internal fun open(
        context: Context,
        code: String,
        sdk: SDK?,
        shopId: String?,
        source: PersonalizationGameSource,
        sourceId: String?,
        sourceHost: String?,
        onClose: (() -> Unit)?,
        onShown: ((Boolean) -> Unit)? = null
    ): Boolean {
        val game = code.trim()
        if (game.isEmpty()) return false
        val (request, replaced) = synchronized(requestLock) {
            val replaced = pending
            val request = OpenRequest(++generation, onClose)
            pending = request
            request to replaced
        }
        replaced?.let(::settle)
        MainThread.run { replaced?.finish() }
        // Callback отменённого запроса мог уже заменить или закрыть новый запрос.
        if (!isPending(request)) return true
        // Не дождалось инстанса или did — открытие отменяется, попапы v3 его больше не ждут.
        limits.postAtTime(Runnable { expire(request, onShown) }, request, SystemClock.uptimeMillis() + OPEN_TIMEOUT_MS)
        val start = { instance: SDK -> prepare(context, instance, game, source, sourceId, sourceHost, request, onShown) }
        if (sdk != null) {
            start(sdk)
            return true
        }
        return try {
            request.instanceWait = Rees46.awaitInstance(shopId) { start(it) }
            // Пока ждали, запрос мог уйти из pending: ожидание ему больше не нужно.
            if (!isPending(request)) settle(request)
            true
        } catch (throwable: Throwable) {
            synchronized(requestLock) { if (pending === request) pending = null }
            settle(request)
            MainThread.run { notifyClosed() }
            SdkLogs.log(LogLevel.ERROR, LogCodes.UI, "games: no SDK instance for shopId=$shopId: ${throwable.message}")
            false
        }
    }

    /** Хост ЛК для `api`: свой [apiHost], хост ленты, хост сторис v3, `appDomain` SDK. */
    internal fun apiHostFor(sdk: SDK, sourceHost: String?): String =
        GamePage.host(apiHost) ?: GamePage.host(sourceHost) ?: GamePage.host(PersonalizationStories.apiV3Domain)
            ?: GamePage.host(sdk.configAppDomain) ?: GamePage.host(sdk.popupsV3?.appHost) ?: DEFAULT_API_HOST

    internal fun cdnHostFor(sdk: SDK): String = GamePage.host(cdnHost) ?: GamePage.cdnHost(sdk.configApiDomain)

    /** Адрес страницы игры для [sdk] (did и sid уже есть). */
    internal fun pageUrl(sdk: SDK, code: String, source: PersonalizationGameSource, sourceId: String?, sourceHost: String?): String =
        GamePage.url(
            cdnHostFor(sdk),
            GamePage.Params(
                shopId = runCatching { StoriesApiV3.shopId(sdk) }.getOrDefault(""),
                did = sdk.getDid().orEmpty(),
                sid = runCatching { sdk.getSid() }.getOrNull().orEmpty(),
                code = code,
                apiHost = apiHostFor(sdk, sourceHost),
                source = source,
                sourceId = sourceId,
                lang = GamePage.lang(),
                testMode = sdk.popupsV3?.testMode == true
            )
        )

    /** Показ контейнера; подменяется в тестах. */
    @Volatile
    internal var presenter: (Context, SDK, GameSession) -> Unit = { context, sdk, session -> GameDialog.show(context, sdk, session) }

    /** Где ждать did; подменяется в тестах. */
    @Volatile
    internal var whenDid: (SDK, () -> Unit) -> Unit = { sdk, task -> StoriesApiV3.whenDid(sdk, task) }

    private fun prepare(
        context: Context,
        sdk: SDK,
        code: String,
        source: PersonalizationGameSource,
        sourceId: String?,
        sourceHost: String?,
        request: OpenRequest,
        onShown: ((Boolean) -> Unit)?
    ) {
        if (!isPending(request)) return
        whenDid(sdk) {
            if (!isPending(request)) return@whenDid
            val url = pageUrl(sdk, code, source, sourceId, sourceHost)
            MainThread.run {
                if (!isPending(request)) return@run
                current?.close()
                // onClose прежней игры может синхронно открыть другую игру или вызвать close().
                val session = synchronized(requestLock) {
                    if (pending !== request) return@run
                    pending = null
                    GameSession(code, source, sourceId, url, request::finish).also {
                        current = it
                        currentGeneration = request.generation
                    }
                }
                settle(request)
                session.onFinished = {
                    if (current === session) current = null
                    notifyClosed()
                }
                // The container closes the session when it cannot show the game.
                val shown = try {
                    presenter(context, sdk, session)
                    !session.isClosed
                } catch (throwable: Throwable) {
                    SdkLogs.log(LogLevel.ERROR, LogCodes.UI, "games: the game could not be opened", sdk.logShopId, throwable = throwable)
                    session.close()
                    false
                }
                try {
                    onShown?.invoke(shown)
                } catch (throwable: Throwable) {
                    SdkLogs.log(LogLevel.ERROR, LogCodes.CALLBACK_FAILED, "games: onShown threw", throwable = throwable)
                }
            }
        }
    }

    internal fun resetForTests() {
        synchronized(requestLock) { pending = null }
        limits.removeCallbacksAndMessages(null)
        current = null
        cdnHost = null
        apiHost = null
        presenter = { context, sdk, session -> GameDialog.show(context, sdk, session) }
        whenDid = { sdk, task -> StoriesApiV3.whenDid(sdk, task) }
    }

    const val DEFAULT_API_HOST = "app.rees46.ru"

    /** Сколько открытие ждёт инстанс и did (как did во Flutter SDK). */
    internal const val OPEN_TIMEOUT_MS = 15_000L
}

/** Короткое имя [PersonalizationGames] (`Games.open(context, "spring_wheel")`), как у iOS SDK. */
typealias Games = PersonalizationGames

/**
 * Одно открытие игры: адрес страницы и мост. Контейнер ([GameDialog]) ставит [device] и
 * [dismiss]; [close] — закрыть из кода, страницы или «Назад».
 */
internal class GameSession(
    val code: String,
    val source: PersonalizationGameSource,
    val sourceId: String?,
    val url: String,
    private val onClose: (() -> Unit)?
) {
    var onFinished: (() -> Unit)? = null
    var dismiss: (() -> Unit)? = null
    private var bridge: GameBridge? = null
    private var closed = false

    val isClosed: Boolean get() = closed

    /** Контейнер на экране: мост на [device], `game_open`. */
    fun attach(device: GameBridge.Device): GameBridge {
        val created = GameBridge(code, source, sourceId, device)
        bridge = created
        created.opened()
        return created
    }

    fun receive(message: String?) = bridge?.receive(message)

    val isReady: Boolean get() = bridge?.isReady == true

    fun close() {
        if (closed) return
        closed = true
        dismiss?.invoke()
        bridge?.closed()
        onFinished?.invoke()
        try {
            onClose?.invoke()
        } catch (throwable: Throwable) {
            SdkLogs.log(LogLevel.ERROR, LogCodes.CALLBACK_FAILED, "games: onClose threw", throwable = throwable)
        }
    }
}

/**
 * Контейнер игры: окно во весь экран поверх активности (тёмная подложка 85 %), WebView со страницей
 * игры и объектом моста `R46GameAndroid.postMessage(json)`; ответы — `window.r46GameHost.receive(json)`.
 * Запасной крестик — пока страница не прислала `ready`. Навигация — только страница игры: другая
 * http(s)-ссылка открывается системно. «Назад» и пересоздание активности закрывают игру.
 *
 * Мост принимает сообщения только от страницы игры: где WebView умеет `WEB_MESSAGE_LISTENER`, объект моста —
 * слушатель androidx.webkit с одним разрешённым origin `https://{cdn}` страницы ([GamePageMessages]), его нет
 * в других фреймах и на других адресах. Известный риск: на старом WebView без этой функции мост — прежний
 * `addJavascriptInterface`, его видят все фреймы страницы (и чужой iframe на ней), источник сообщения не проверить.
 */
@SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
internal class GameDialog private constructor(
    private val host: Activity,
    private val sdk: SDK,
    private val session: GameSession
) : Dialog(host, android.R.style.Theme_Translucent_NoTitleBar), GameBridge.Device, ForegroundActivity.Listener {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var web: WebView
    private lateinit var fallbackClose: TextView

    /** Мост — слушатель androidx.webkit (`true`) или `addJavascriptInterface` старого WebView. */
    private var listening = false
    private var sensors: SensorManager? = null
    private var sensorListener: SensorEventListener? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setCanceledOnTouchOutside(false)
        window?.let { window ->
            window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            WindowCompat.setDecorFitsSystemWindows(window, false)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                window.attributes = window.attributes.apply {
                    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
        }
        val root = FrameLayout(context).apply { setBackgroundColor(BACKDROP) }
        web = WebView(context).apply {
            setBackgroundColor(Color.TRANSPARENT)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.allowFileAccess = false
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    if (!request.isForMainFrame) return false
                    return leavePage(request.url?.toString())
                }

                @Deprecated("Deprecated in Java")
                override fun shouldOverrideUrlLoading(view: WebView, url: String?): Boolean = leavePage(url)
            }
        }
        // До загрузки: объект моста вставляется в документы, загруженные после.
        listening = listenToPage(web)
        root.addView(web, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val size = (40 * context.resources.displayMetrics.density).toInt()
        val margin = (8 * context.resources.displayMetrics.density).toInt()
        fallbackClose = TextView(context).apply {
            text = "×"
            textSize = 26f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            contentDescription = context.getString(R.string.personalization_popups_close)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0x66000000)
            }
            setOnClickListener { session.close() }
        }
        root.addView(fallbackClose, FrameLayout.LayoutParams(size, size, Gravity.TOP or Gravity.END).apply {
            setMargins(margin, margin * 4, margin, margin)
        })
        // Окно — под системными панелями (edge-to-edge): крестик — ниже статус-бара и выреза, в стороне от панели
        // навигации. Отступы ловит корень, раньше детей, и не поглощает: их получает и WebView.
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            (fallbackClose.layoutParams as? FrameLayout.LayoutParams)?.let { params ->
                params.setMargins(margin + safe.left, margin + safe.top, margin + safe.right, margin)
                fallbackClose.layoutParams = params
            }
            insets
        }
        setContentView(root)
        session.dismiss = { finish() }
        session.attach(this)
        ForegroundActivity.addListener(this)
        web.loadUrl(session.url)
    }

    /**
     * Объект моста `R46GameAndroid` на [web]: слушатель androidx.webkit только для origin страницы игры, где WebView
     * его умеет (`true`), иначе — прежний `addJavascriptInterface` (известный риск, см. класс).
     */
    private fun listenToPage(web: WebView): Boolean {
        val origin = GamePage.origin(session.url)
        // Нет провайдера WebView, с которым говорит androidx.webkit, — как старый WebView.
        val supported = runCatching { WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) }.getOrDefault(false)
        if (origin != null && supported) {
            try {
                WebViewCompat.addWebMessageListener(web, JS_INTERFACE, setOf(origin), GamePageMessages(origin, ::onPageMessage))
                return true
            } catch (exception: RuntimeException) {
                SdkLogs.log(LogLevel.WARNING, LogCodes.UI, "games: the page's message listener could not be added", sdk.logShopId, throwable = exception)
            }
        }
        log("games: the WebView has no message listener, the bridge is a JavaScript interface open to every frame")
        web.addJavascriptInterface(JsBridge(), JS_INTERFACE)
        return false
    }

    /** Сообщение страницы — на главном потоке. */
    private fun onPageMessage(message: String?) {
        session.receive(message)
        if (session.isReady) fallbackClose.visibility = android.view.View.GONE
    }

    /** Ссылка с другого адреса: страница игры остаётся, http(s) уходит в систему. */
    private fun leavePage(url: String?): Boolean {
        val target = url ?: return true
        if (samePage(target)) return false
        GameBridge.safeLink(target)?.let(::openLink)
        return true
    }

    private fun samePage(url: String): Boolean {
        val page = Uri.parse(session.url)
        val target = Uri.parse(url)
        return target.scheme == page.scheme && target.host == page.host && target.path == page.path
    }

    @Deprecated("Dialog still routes back here, also through OnBackInvokedDispatcher on API 33+")
    override fun onBackPressed() = session.close()

    override fun onActivityDestroyed(activity: Activity) {
        if (activity === host) session.close()
    }

    private fun finish() {
        ForegroundActivity.removeListener(this)
        stopMotion()
        runCatching {
            if (listening) WebViewCompat.removeWebMessageListener(web, JS_INTERFACE) else web.removeJavascriptInterface(JS_INTERFACE)
            web.stopLoading()
            web.destroy()
        }
        runCatching { dismiss() }
    }

    // --- GameBridge.Device ---

    override val capabilities: GameCapabilities by lazy {
        val vibrator = vibrator()
        GameCapabilities(
            vibrate = vibrator?.hasVibrator() == true &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.VIBRATE) == PackageManager.PERMISSION_GRANTED,
            share = true,
            openLink = true,
            // Акселерометр на Android разрешения не требует.
            motion = (context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager)?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null
        )
    }

    override val locale: String get() = GamePage.lang()

    override fun send(message: JSONObject) {
        if (session.isClosed) return
        web.evaluateJavascript("window.r46GameHost&&window.r46GameHost.receive($message)", null)
    }

    override fun close() = session.close()

    // Only with the app's VIBRATE: `capabilities.vibrate` checks it, and the bridge vibrates only then.
    @SuppressLint("MissingPermission")
    override fun vibrate(ms: Long) {
        val vibrator = vibrator() ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(ms)
            }
        } catch (throwable: SecurityException) {
            log("games: vibration is not permitted")
        }
    }

    override fun share(text: String, url: String?) {
        val body = listOf(text, url.orEmpty()).filter { it.isNotEmpty() }.joinToString(" ")
        val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, body)
        start(Intent.createChooser(intent, null))
    }

    override fun openLink(url: String) = start(Intent(Intent.ACTION_VIEW, Uri.parse(url)))

    override fun startMotion(listener: (x: Float, y: Float, z: Float) -> Unit): Boolean {
        val manager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return false
        val sensor = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return false
        var last = 0L
        val sensorsListener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val now = android.os.SystemClock.elapsedRealtime()
                if (now - last < MOTION_INTERVAL_MS) return
                last = now
                listener(event.values[0], event.values[1], event.values[2])
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        sensors = manager
        sensorListener = sensorsListener
        return manager.registerListener(sensorsListener, sensor, (MOTION_INTERVAL_MS * 1000).toInt(), handler)
    }

    override fun stopMotion() {
        sensorListener?.let { sensors?.unregisterListener(it) }
        sensorListener = null
    }

    private fun vibrator(): Vibrator? = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator

    private fun start(intent: Intent) {
        try {
            host.startActivity(intent)
        } catch (exception: ActivityNotFoundException) {
            log("games: no app can open the intent")
        } catch (exception: RuntimeException) {
            log("games: the intent could not be started")
        }
    }

    private fun log(message: String) = SdkLogs.log(LogLevel.DEBUG, LogCodes.UI, message, sdk.logShopId)

    /** Интерфейс страницы старого WebView: зовётся на потоке WebView, мост — на главном. */
    private inner class JsBridge {
        @JavascriptInterface
        fun postMessage(message: String?) {
            handler.post { onPageMessage(message) }
        }
    }

    companion object {
        const val JS_INTERFACE = "R46GameAndroid"
        const val BACKDROP = 0xD9000000.toInt()
        const val MOTION_INTERVAL_MS = 33L

        /** Окно игры на активности [context] или на активности на экране; нет активности — игра закрывается. */
        fun show(context: Context, sdk: SDK, session: GameSession) {
            val activity = (context as? Activity)?.takeUnless { it.isFinishing } ?: ForegroundActivity.get()
            if (activity == null || activity.isFinishing) {
                SdkLogs.log(LogLevel.DEBUG, LogCodes.UI, "games: no activity to open the game on", sdk.logShopId)
                session.close()
                return
            }
            try {
                GameDialog(activity, sdk, session).show()
            } catch (throwable: Throwable) {
                SdkLogs.log(LogLevel.ERROR, LogCodes.UI, "games: the game could not be opened", sdk.logShopId, throwable = throwable)
                session.close()
            }
        }
    }
}

/**
 * Сообщения страницы игры через androidx.webkit: WebView вставляет объект моста только во фреймы с origin страницы
 * [origin] (`https://{cdn}`), и страница зовёт его `postMessage(json)`. Слушатель сам ещё раз проверяет источник
 * ([accepts]) и отдаёт [onMessage] строку только главного фрейма страницы игры; ответы страница получает, как прежде,
 * через `window.r46GameHost.receive` — `replyProxy` она не слушает. Зовётся на главном потоке.
 */
internal class GamePageMessages(
    private val origin: String,
    private val onMessage: (String?) -> Unit
) : WebViewCompat.WebMessageListener {

    override fun onPostMessage(
        view: WebView,
        message: WebMessageCompat,
        sourceOrigin: Uri,
        isMainFrame: Boolean,
        replyProxy: JavaScriptReplyProxy
    ) {
        if (!accepts(sourceOrigin.toString(), isMainFrame)) return
        if (message.type != WebMessageCompat.TYPE_STRING) return
        onMessage(message.data)
    }

    /** Из главного фрейма и с origin страницы игры: схема, хост и порт те же. */
    fun accepts(sourceOrigin: String?, isMainFrame: Boolean): Boolean =
        isMainFrame && sourceOrigin != null && sourceOrigin.trimEnd('/').lowercase(java.util.Locale.ROOT) == origin
}
