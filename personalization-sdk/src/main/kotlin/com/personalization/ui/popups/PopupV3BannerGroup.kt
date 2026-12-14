package com.personalization.ui.popups

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.bumptech.glide.Glide
import com.bumptech.glide.Priority
import com.bumptech.glide.request.target.CustomTarget
import com.bumptech.glide.request.transition.Transition
import com.personalization.Cancellable
import com.personalization.LogLevel
import com.personalization.R
import com.personalization.Rees46
import com.personalization.SDK
import com.personalization.popups.PopupV3
import com.personalization.popups.PopupV3Design
import com.personalization.popups.PopupV3Frame
import com.personalization.popups.PopupsV3Engine
import com.personalization.popups.PopupsV3ImageLoader
import com.personalization.popups.PopupsV3Transport
import com.personalization.popups.popupsV3Log
import com.personalization.ui.components.PersonalizationProduct
import com.personalization.ui.widgets.MainThread
import java.io.File
import kotlin.math.abs
import kotlin.math.max

/**
 * Загрузка картинок попапов в дисковый кеш Glide (DEV-4957): заранее — с низким приоритетом,
 * для показа — с обычным. Показ потом берёт картинку из кеша.
 */
internal class PopupV3GlideImages(context: Context) : PopupsV3ImageLoader {

    private val app = context.applicationContext

    override fun load(url: String, lowPriority: Boolean, done: () -> Unit) {
        MainThread.run {
            try {
                Glide.with(app)
                    .downloadOnly()
                    .load(url)
                    .priority(if (lowPriority) Priority.LOW else Priority.NORMAL)
                    .into(object : CustomTarget<File>() {
                        override fun onResourceReady(resource: File, transition: Transition<in File>?) = done()
                        override fun onLoadFailed(errorDrawable: Drawable?) = done()
                        override fun onLoadCleared(placeholder: Drawable?) = Unit
                    })
            } catch (throwable: Throwable) {
                done()
            }
        }
    }
}

/**
 * Группа встроенных баннеров (DEV-4957): место на экране приложения по коду группы из ЛК
 * ([code], атрибут `app:code`). Берёт из ленты попапов v3 баннеры `inline` этой группы,
 * прошедшие частоту и лимиты показов на устройстве, и рисует их по своему дизайну:
 *
 * - ротация `priority` — один баннер с наибольшим `priority`, при равных — следующий по кругу
 *   на каждую отрисовку группы;
 * - `carousel` — все баннеры по убыванию `priority`, автосмена через `interval_seconds`, свайп
 *   (сбрасывает отсчёт) и точки-индикатор.
 *
 * Ширина — ширина группы, высота — по дизайну (у карусели — по самому высокому баннеру). Пустая
 * группа скрыта и места не занимает. «Отрисовка» — появление группы в окне (или [reload]):
 * `show` уходит, когда баннер виден на экране, не чаще раза за отрисовку, и пишет частоту и
 * счётчики лимитов. Крестик баннера шлёт `close` и убирает баннер из группы до конца сеанса.
 * Новая лента перестраивает группу, только если её состав изменился. Группа появляется после
 * загрузки картинок баннеров, но не позже чем через 3 с.
 *
 * Инстанс SDK: [shopId] (атрибут `app:shop_id`) или единственный зарегистрированный; явный —
 * через [attach]. Попапы v3 должны быть включены (`sdk.popups.enabled`).
 */
class PersonalizationBannerGroupView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    /** Код группы баннеров из ЛК (`home_top`). */
    var code: String? = null
        set(value) {
            if (field == value) return
            field = value
            if (isAttachedToWindow) render(fresh = true)
        }

    /** Магазин инстанса SDK; без него — единственный зарегистрированный. */
    var shopId: String? = null

    /** Состав группы изменился: id баннеров на экране (пусто — группа скрыта). */
    var onChange: ((bannerIds: List<Int>) -> Unit)? = null

    /** Id баннеров отрисовки в порядке показа. */
    val bannerIds: List<Int> get() = pages.map { it.popup.id }

    /** В группе нет баннеров: она скрыта. */
    val isEmpty: Boolean get() = pages.isEmpty()

    /** Баннер на экране (у карусели — текущая страница). */
    val currentIndex: Int get() = current

    /** То, что группе нужно от SDK; в тестах — подмена. */
    internal class Host(
        val sdk: SDK,
        val engine: PopupsV3Engine,
        val transport: PopupsV3Transport,
        val appHost: () -> String,
        val linkHandler: () -> ((String) -> Boolean)?,
        val productHandler: () -> ((PersonalizationProduct) -> Boolean)?
    )

    private class Page(val popup: PopupV3, val view: PopupV3BannerView)

    private var host: Host? = null
    private var instanceHandle: Cancellable? = null
    private var pages: List<Page> = emptyList()
    private var current = 0
    private val shown = HashSet<Int>()
    private var renderSeq = 0
    private var rotation: PopupV3.BannerGroup? = null

    private val handler = Handler(Looper.getMainLooper())
    private val dots = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var drag = 0f
    private var velocity: VelocityTracker? = null

    private val bannerListener: () -> Unit = { render(fresh = false) }
    private val advance = Runnable { if (pages.size > 1) goTo((current + 1) % pages.size, user = false) }

    /**
     * Баннер на экране, но ещё не виден (группа ниже края, окно не отрисовано): проверка раз в
     * [VISIBILITY_POLL_MS], не больше [VISIBILITY_POLL_ATTEMPTS] раз на показ страницы. Дальше `show` ловят
     * слушатели прокрутки и раскладки окна.
     */
    private var visibilityPolls = 0
    private val visibilityPoll = object : Runnable {
        override fun run() {
            checkVisibility()
            if (isAttachedToWindow && pages.isNotEmpty() && pages.getOrNull(current)?.popup?.id !in shown &&
                ++visibilityPolls < VISIBILITY_POLL_ATTEMPTS
            ) {
                handler.postDelayed(this, VISIBILITY_POLL_MS)
            }
        }
    }

    private fun pollVisibility() {
        handler.removeCallbacks(visibilityPoll)
        visibilityPolls = 0
        handler.post(visibilityPoll)
    }

    private val scrollWatcher = ViewTreeObserver.OnScrollChangedListener { checkVisibility() }
    private val layoutWatcher = ViewTreeObserver.OnGlobalLayoutListener { checkVisibility() }

    init {
        attrs?.let {
            val array = context.obtainStyledAttributes(it, R.styleable.PersonalizationBannerGroupView, defStyleAttr, 0)
            try {
                code = array.getString(R.styleable.PersonalizationBannerGroupView_code)
                shopId = array.getString(R.styleable.PersonalizationBannerGroupView_shop_id)
            } finally {
                array.recycle()
            }
        }
        addView(dots)
        visibility = View.GONE
    }

    /** Явный инстанс SDK вместо резолва по [shopId]. */
    fun attach(sdk: SDK) {
        instanceHandle?.cancel()
        instanceHandle = null
        val popups = sdk.popups
        attachHost(
            Host(sdk, popups.engine, popups.transport, { popups.appHost }, { popups.linkHandler }, { popups.productHandler })
        )
    }

    /** Новая отрисовка группы: баннеры заново из ленты, следующий круг ротации, новые `show`. */
    fun reload() = render(fresh = true)

    internal fun attachHost(host: Host) {
        this.host?.engine?.removeBannerListener(bannerListener)
        this.host = host
        if (isAttachedToWindow) {
            host.engine.addBannerListener(bannerListener)
            render(fresh = true)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        viewTreeObserver.addOnScrollChangedListener(scrollWatcher)
        viewTreeObserver.addOnGlobalLayoutListener(layoutWatcher)
        val current = host
        if (current == null) {
            instanceHandle = try {
                Rees46.awaitInstance(shopId) { resolved -> MainThread.run { if (isAttachedToWindow) attach(resolved) } }
            } catch (throwable: Throwable) {
                bannerLog(null, "PersonalizationBannerGroupView: cannot resolve an SDK for shopId=$shopId: ${throwable.message}")
                null
            }
        } else {
            current.engine.addBannerListener(bannerListener)
            render(fresh = true)
        }
    }

    override fun onDetachedFromWindow() {
        instanceHandle?.cancel()
        instanceHandle = null
        host?.engine?.removeBannerListener(bannerListener)
        viewTreeObserver.removeOnScrollChangedListener(scrollWatcher)
        viewTreeObserver.removeOnGlobalLayoutListener(layoutWatcher)
        handler.removeCallbacksAndMessages(null)
        renderSeq++
        super.onDetachedFromWindow()
    }

    /**
     * [fresh] — новая отрисовка; иначе обновилась лента: группа перестраивается, только если
     * состав изменился, баннеры на экране остаются, пока они в ленте.
     */
    private fun render(fresh: Boolean) {
        val host = host ?: return
        val code = code?.trim()?.takeIf { it.isNotEmpty() }
        if (code == null) {
            setPages(emptyList())
            return
        }
        val keep = if (fresh) emptySet() else pages.map { it.popup.id }.toSet()
        if (fresh) shown.clear()
        val banners = host.engine.banners(code, keep)
        if (!fresh && banners.map { it.id } == bannerIds) return
        val seq = ++renderSeq
        host.engine.prepareBanners(banners) { prepared ->
            if (seq != renderSeq) return@prepareBanners
            setPages(prepared)
        }
    }

    private fun setPages(prepared: List<Pair<PopupV3, Map<String, String>>>) {
        val host = host
        val previousId = pages.getOrNull(current)?.popup?.id
        pages.forEach { removeView(it.view) }
        pages = if (host == null) {
            emptyList()
        } else {
            prepared.mapNotNull { (popup, variables) ->
                val view = try {
                    bannerView(host, popup, variables)
                } catch (throwable: Throwable) {
                    bannerLog(host.sdk, "popups v3: banner ${popup.id} render failed: ${throwable.javaClass.simpleName}")
                    return@mapNotNull null
                }
                addView(view, 0)
                Page(popup, view)
            }
        }
        rotation = pages.firstOrNull()?.popup?.bannerGroup
        current = pages.indexOfFirst { it.popup.id == previousId }.takeIf { it >= 0 } ?: 0
        drag = 0f
        changed()
    }

    private fun bannerView(host: Host, popup: PopupV3, variables: Map<String, String>): PopupV3BannerView {
        val actions = PopupV3ActionHandler(
            sdk = host.sdk,
            popupId = popup.id,
            transport = host.transport,
            appHost = host.appHost,
            linkHandler = host.linkHandler,
            productHandler = host.productHandler,
            texts = { popupTexts(context) },
            context = { context },
            onClose = { closeBanner(popup) },
            // Ссылка, открытая хостом, баннер не убирает: он часть экрана.
            onNavigate = {},
            // Игра поверх экрана: баннер остаётся в группе.
            onGame = {}
        )
        return PopupV3BannerView(context, popup, variables, actions, host.sdk)
    }

    private fun closeBanner(popup: PopupV3) {
        val host = host ?: return
        val index = pages.indexOfFirst { it.popup.id == popup.id }
        if (index < 0) return
        host.transport.event(popup.id, PopupV3Session.EVENT_CLOSE)
        host.engine.bannerClosed(popup)
        removeView(pages[index].view)
        pages = pages.filterIndexed { i, _ -> i != index }
        if (current >= pages.size) current = (pages.size - 1).coerceAtLeast(0) else if (index < current) current--
        changed()
    }

    private fun changed() {
        visibility = if (pages.isEmpty()) View.GONE else View.VISIBLE
        updateDots()
        applyTranslation()
        restartAutoplay()
        requestLayout()
        handler.removeCallbacks(visibilityPoll)
        if (pages.isNotEmpty()) pollVisibility()
        onChange?.invoke(bannerIds)
    }

    private val isCarousel: Boolean get() = pages.size > 1

    private fun restartAutoplay() {
        handler.removeCallbacks(advance)
        val group = rotation ?: return
        if (isCarousel && isAttachedToWindow) handler.postDelayed(advance, group.intervalSeconds * 1000L)
    }

    /** Перейти на страницу [index]; [user] — свайпом: отсчёт автосмены начинается заново. */
    private fun goTo(index: Int, user: Boolean) {
        if (pages.isEmpty()) return
        current = index.coerceIn(0, pages.size - 1)
        drag = 0f
        updateDots()
        pages.forEachIndexed { i, page ->
            page.view.animate().translationX(((i - current) * width).toFloat()).setDuration(PAGE_MS).start()
        }
        restartAutoplay()
        checkVisibility()
        pollVisibility()
    }

    private fun applyTranslation() {
        pages.forEachIndexed { i, page ->
            page.view.animate().cancel()
            page.view.translationX = (i - current) * width + drag
        }
    }

    /** Текущий баннер виден на экране — `show` раз за отрисовку. */
    internal fun checkVisibility() {
        val host = host ?: return
        val page = pages.getOrNull(current) ?: return
        if (page.popup.id in shown) return
        if (!isAttachedToWindow || !isShown || width == 0 || height == 0) return
        val rect = Rect()
        if (!getGlobalVisibleRect(rect) || rect.width() <= 0 || rect.height() <= 0) return
        shown += page.popup.id
        host.engine.bannerShown(page.popup)
    }

    private fun updateDots() {
        dots.removeAllViews()
        if (!isCarousel) {
            dots.visibility = View.GONE
            return
        }
        dots.visibility = View.VISIBLE
        val size = context.popupDp(DOT_DP)
        val active = current
        pages.indices.forEach { index ->
            dots.addView(View(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(if (index == active) DOT_ACTIVE else DOT_INACTIVE)
                }
            }, LinearLayout.LayoutParams(size, size).apply {
                val gap = context.popupDp(DOT_GAP_DP / 2)
                setMargins(gap, 0, gap, 0)
            })
        }
    }

    /** Скрытая группа не занимает места и в Compose: `AndroidView` меряет вьюху сам. */
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (visibility == View.GONE || pages.isEmpty()) {
            setMeasuredDimension(0, 0)
            return
        }
        val width = MeasureSpec.getSize(widthMeasureSpec)
        var height = 0
        pages.forEach { page ->
            page.view.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            height = max(height, page.view.measuredHeight)
        }
        if (isCarousel) {
            val dotsHeight = context.popupDp(DOTS_HEIGHT_DP)
            dots.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(dotsHeight, MeasureSpec.EXACTLY))
            height += dotsHeight
        }
        setMeasuredDimension(width, height)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val width = r - l
        var bannersHeight = 0
        pages.forEach { page ->
            page.view.layout(0, 0, width, page.view.measuredHeight)
            bannersHeight = max(bannersHeight, page.view.measuredHeight)
        }
        if (isCarousel) dots.layout(0, bannersHeight, width, bannersHeight + dots.measuredHeight)
        if (!dragging) applyTranslation()
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (!isCarousel) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> down(event)
            MotionEvent.ACTION_MOVE -> {
                velocity?.addMovement(event)
                if (startDrag(event)) return true
            }
        }
        return dragging
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isCarousel) return super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> down(event)
            MotionEvent.ACTION_MOVE -> {
                velocity?.addMovement(event)
                if (!dragging) startDrag(event)
                if (dragging) {
                    val dx = event.x - downX
                    val atEdge = (current == 0 && dx > 0) || (current == pages.size - 1 && dx < 0)
                    drag = if (atEdge) dx / EDGE_RESISTANCE else dx
                    applyTranslation()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (dragging) release(event)
            }
        }
        return true
    }

    private fun down(event: MotionEvent) {
        downX = event.x
        downY = event.y
        dragging = false
        velocity?.recycle()
        velocity = VelocityTracker.obtain().also { it.addMovement(event) }
    }

    private fun startDrag(event: MotionEvent): Boolean {
        val dx = event.x - downX
        val dy = event.y - downY
        if (abs(dx) > touchSlop && abs(dx) > abs(dy)) {
            dragging = true
            parent?.requestDisallowInterceptTouchEvent(true)
            handler.removeCallbacks(advance)
            return true
        }
        return false
    }

    private fun release(event: MotionEvent) {
        dragging = false
        velocity?.addMovement(event)
        velocity?.computeCurrentVelocity(1000)
        val speed = velocity?.xVelocity ?: 0f
        velocity?.recycle()
        velocity = null
        val fling = FLING_DP * resources.displayMetrics.density
        val target = when {
            drag < -width * SWIPE_FRACTION || speed < -fling -> current + 1
            drag > width * SWIPE_FRACTION || speed > fling -> current - 1
            else -> current
        }
        goTo(target, user = true)
    }

    private companion object {
        const val VISIBILITY_POLL_MS = 500L
        const val VISIBILITY_POLL_ATTEMPTS = 20
        const val PAGE_MS = 250L
        const val DOT_DP = 6.0
        const val DOT_GAP_DP = 6.0
        const val DOTS_HEIGHT_DP = 20.0
        const val DOT_ACTIVE = 0xCC333333.toInt()
        const val DOT_INACTIVE = 0x40333333
        const val FLING_DP = 600f
        const val SWIPE_FRACTION = 0.25f
        const val EDGE_RESISTANCE = 3f
    }
}

private fun bannerLog(sdk: SDK?, message: String) {
    if (sdk != null) {
        popupsV3Log(sdk, LogLevel.DEBUG, message)
    } else {
        com.personalization.logs.SdkLogs.log(LogLevel.DEBUG, com.personalization.logs.LogCodes.POPUPS_V3, message)
    }
}

/**
 * Один встроенный баннер: рамка из `frameStyle` (умолчания inline — радиус 12, отступ 16)
 * шириной группы и высотой по дизайну.
 */
@SuppressLint("ViewConstructor")
internal class PopupV3BannerView(
    context: Context,
    popup: PopupV3,
    variables: Map<String, String>,
    actions: PopupV3Actions,
    sdk: SDK?
) : FrameLayout(context) {

    private val design: PopupV3Design = popup.design
    val frame: PopupV3FrameView = PopupV3FrameView(context, swipeEdge = 0, onSwiped = {})
    private var resolvedFor = -1.0
    private lateinit var resolved: PopupV3Frame.Resolved

    init {
        val metrics = resources.displayMetrics
        val probe = design.frame.resolve(metrics.widthPixels / metrics.density.toDouble())
        val render = PopupV3RenderContext(
            context = context,
            texts = popupTexts(context),
            variables = variables,
            state = PopupV3State(),
            actions = actions,
            sdk = sdk,
            screenWidthPx = metrics.widthPixels,
            screenHeightPx = metrics.heightPixels,
            frameBackground = probe.background
        )
        frame.setContent(PopupV3Renderer.content(design, render))
        addView(frame)
        tag = "banner-${popup.id}"
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val density = resources.displayMetrics.density.toDouble()
        val widthDp = width / density
        if (widthDp != resolvedFor) {
            resolvedFor = widthDp
            resolved = design.frame.resolve(widthDp)
            frame.applyFrame(resolved, fullscreen = false)
        }
        val screenHeightDp = resources.displayMetrics.heightPixels / density
        frame.configure(
            width,
            context.popupDp(resolved.frameMinHeight(screenHeightDp)),
            resolved.frameHeight(screenHeightDp)?.let(context::popupDp),
            MAX_HEIGHT
        )
        frame.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(MAX_HEIGHT, MeasureSpec.AT_MOST))
        setMeasuredDimension(width, frame.measuredHeight)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        frame.layout(0, 0, frame.measuredWidth, frame.measuredHeight)
    }

    private companion object {
        const val MAX_HEIGHT = (1 shl 30) - 1
    }
}
