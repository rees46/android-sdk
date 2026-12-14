package com.personalization.ui.widgets

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Handler
import android.os.SystemClock
import android.view.Choreographer
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import androidx.lifecycle.LifecycleOwner
import com.personalization.R
import kotlin.math.abs

/** Тексты блока сторис — одни имена на всех платформах (раздел D правил). */
internal data class StoriesTexts(
    val promoCaption: CharSequence,
    val promoCopiedText: CharSequence,
    val productButtonText: CharSequence,
    val showProductsText: CharSequence,
    val hideProductsText: CharSequence,
    val retryText: CharSequence,
    val closeLabel: CharSequence,
    val soundOnLabel: CharSequence,
    val soundOffLabel: CharSequence,
    val shareLabel: CharSequence,
    /** Опросы: ссылка «ответить заново», ошибка отправки, кнопка без `submit_label`. */
    val pollReanswerText: CharSequence = PollTexts.DEFAULT_REANSWER,
    val pollErrorText: CharSequence = PollTexts.DEFAULT_ERROR,
    val pollSubmitText: CharSequence = PollTexts.DEFAULT_SUBMIT
) {
    /** Тексты карточки опроса от хоста; `labels` опроса их перекрывают. */
    val pollTexts: PollTexts get() = PollTexts(pollReanswerText, pollErrorText, pollSubmitText)

    companion object {
        /**
         * Тексты по умолчанию — из ресурсов SDK (английские, с переводом в `values-ru`). Три текста опросов —
         * постоянные английские веб-SDK ([PollTexts.DEFAULTS]) при любом языке, как в веб-SDK.
         */
        fun defaults(context: Context) = StoriesTexts(
            promoCaption = context.getString(R.string.personalization_stories_promo_caption),
            promoCopiedText = context.getString(R.string.personalization_stories_promo_copied),
            productButtonText = context.getString(R.string.personalization_stories_product_button),
            showProductsText = context.getString(R.string.personalization_stories_show_products),
            hideProductsText = context.getString(R.string.personalization_stories_hide_products),
            retryText = context.getString(R.string.personalization_stories_retry),
            closeLabel = context.getString(R.string.personalization_stories_close),
            soundOnLabel = context.getString(R.string.personalization_stories_sound_on),
            soundOffLabel = context.getString(R.string.personalization_stories_sound_off),
            shareLabel = context.getString(R.string.personalization_stories_share),
            pollReanswerText = PollTexts.DEFAULT_REANSWER,
            pollErrorText = PollTexts.DEFAULT_ERROR,
            pollSubmitText = PollTexts.DEFAULT_SUBMIT
        )
    }
}

internal fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

/**
 * Открыть ссылку сторис (кнопка, шапка, товар, кампания-ссылка) — `ACTION_VIEW` из активности хоста, без неё —
 * новой задачей. `false` — открыть нечем.
 */
internal fun Context.openStoriesUrl(url: String): Boolean {
    if (url.isEmpty()) return true
    val activity = findActivity()
    val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
    if (activity == null) intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
    return try {
        (activity ?: this).startActivity(intent)
        true
    } catch (_: android.content.ActivityNotFoundException) {
        false
    }
}

internal fun Context.findLifecycleOwner(): LifecycleOwner? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is LifecycleOwner) return current
        current = current.baseContext
    }
    return null
}

/**
 * Часы слайда (B7): кадры [Choreographer], время — по меткам кадров. От масштаба анимаций
 * системы они не зависят, в отличие от `ValueAnimator`: при «Отключить анимацию» слайды не
 * пролетают. Шаг между кадрами ограничен — подвисший поток не перескакивает слайд.
 */
internal class StoryFrameClock(private val onTick: (deltaMs: Long) -> Unit) : Choreographer.FrameCallback {

    private var running = false
    private var lastFrameNanos = 0L

    fun start() {
        if (running) return
        running = true
        lastFrameNanos = 0L
        Choreographer.getInstance().postFrameCallback(this)
    }

    fun stop() {
        if (!running) return
        running = false
        Choreographer.getInstance().removeFrameCallback(this)
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!running) return
        val delta = if (lastFrameNanos == 0L) 0L else (frameTimeNanos - lastFrameNanos) / 1_000_000L
        lastFrameNanos = frameTimeNanos
        Choreographer.getInstance().postFrameCallback(this)
        onTick(delta.coerceIn(0L, MAX_FRAME_MS))
    }

    private companion object {
        const val MAX_FRAME_MS = 250L
    }
}

/**
 * Отложенное действие просмотра: ожидание готовности медиа (10 с) и автоповтор видео (15 с).
 * В фоне оно заморожено ([freeze]): время не идёт, а после возврата продолжается с остатка
 * (F5) — пока приложение свёрнуто, слайд не успевает «не загрузиться».
 */
internal class StoryTimer(private val handler: Handler, private val action: () -> Unit) {

    /** Сколько осталось до срабатывания, мс; `null` — не заведён. */
    private var remainingMs: Long? = null
    private var postedAt = 0L
    private var frozen = false
    private val runnable = Runnable {
        remainingMs = null
        action()
    }

    val isScheduled: Boolean get() = remainingMs != null

    /** Завести заново на [delayMs]. В заморозке отсчёт начнётся после разморозки. */
    fun start(delayMs: Long) {
        cancel()
        remainingMs = delayMs
        if (!frozen) post()
    }

    fun cancel() {
        handler.removeCallbacks(runnable)
        remainingMs = null
    }

    /** Заморозить отсчёт или продолжить его с остатка. */
    fun freeze(value: Boolean) {
        if (frozen == value) return
        frozen = value
        val left = remainingMs ?: return
        if (value) {
            handler.removeCallbacks(runnable)
            remainingMs = (left - (SystemClock.uptimeMillis() - postedAt)).coerceAtLeast(0L)
        } else {
            post()
        }
    }

    private fun post() {
        val delay = remainingMs ?: return
        postedAt = SystemClock.uptimeMillis()
        handler.postDelayed(runnable, delay)
    }
}

/**
 * Слой касаний слайда: тап по трети ширины (B1) и удержание (B2). Нажатие дольше 200 мс —
 * пауза; отпускание её снимает и никуда не листает. Сдвинутый палец — не тап: его заберёт
 * пейджер или свайп закрытия.
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
internal class StoryTouchLayer(
    context: Context,
    private val onTap: (x: Float, width: Int, rtl: Boolean) -> Unit,
    private val onHold: (Boolean) -> Unit
) : View(context) {

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var moved = false
    private var holding = false
    private val holdRunnable = Runnable {
        holding = true
        onHold(true)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                moved = false
                postDelayed(holdRunnable, HOLD_MS)
            }
            MotionEvent.ACTION_MOVE ->
                if (abs(event.x - downX) > touchSlop || abs(event.y - downY) > touchSlop) moved = true
            MotionEvent.ACTION_UP -> {
                removeCallbacks(holdRunnable)
                if (holding) release() else if (!moved) onTap(event.x, width, layoutDirection == LAYOUT_DIRECTION_RTL)
            }
            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(holdRunnable)
                release()
            }
        }
        return true
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(holdRunnable)
        release()
        super.onDetachedFromWindow()
    }

    private fun release() {
        if (!holding) return
        holding = false
        onHold(false)
    }

    private companion object {
        const val HOLD_MS = 200L
    }
}

/**
 * Корень просмотра: свайп вниз утаскивает сторис (B4). Закрывает, если протянуть дальше
 * 120 dp или бросить быстрее 800 dp/с, иначе пружинит обратно. Пока тянут — пауза
 * ([onDragChange]). При открытой шторке ([canDrag] = false) не тянется вовсе (B5).
 * Горизонтальные жесты остаются пейджеру и карусели.
 */
@SuppressLint("ViewConstructor")
internal class StoryDismissLayout(context: Context) : FrameLayout(context) {

    var canDrag: () -> Boolean = { true }
    var onDragChange: ((Boolean) -> Unit)? = null
    var onDismiss: (() -> Unit)? = null

    /**
     * Свайпы API v3, как в веб-SDK, которые берёт этот слой, а не пейджер: к предыдущей сторис там, где её нет
     * (первая сторис), — [onSwipeBack]; к следующей там, где её нет (последняя), — [onSwipeForward]; вверх —
     * [onSwipeUp]. Срабатывают только по расстоянию, как в веб-SDK: длиннее 100 dp. Вниз — перетаскивание
     * [onDismiss], как было.
     */
    var canSwipeBack: () -> Boolean = { false }
    var onSwipeBack: (() -> Unit)? = null
    var canSwipeForward: () -> Boolean = { false }
    var onSwipeForward: (() -> Unit)? = null
    var canSwipeUp: () -> Boolean = { false }
    var onSwipeUp: (() -> Unit)? = null

    /**
     * Вертикальный свайп закрывает по правилу веб-SDK (API v3): длиннее 100 dp вверх или вниз и вертикальнее,
     * чем вбок, — только по расстоянию, быстрый короткий свайп не закрывает. Иначе вниз — 120 dp или бросок.
     */
    var verticalAsWeb: () -> Boolean = { false }

    private enum class Swipe { BACK, FORWARD, UP }
    private var swipe: Swipe? = null

    /** Палец лёг на то, что само листается вверх (карточка опроса, поле): свайп вверх остаётся ему. */
    private var downOverScrollable = false

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val density = resources.displayMetrics.density
    private var velocity: VelocityTracker? = null
    private var downX = 0f
    private var downY = 0f
    private var dragging = false

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.rawX
                downY = event.rawY
                dragging = false
                swipe = null
                downOverScrollable = scrollsUp(this, event.rawX, event.rawY)
                velocity?.recycle()
                velocity = VelocityTracker.obtain()
                track(event)
            }
            MotionEvent.ACTION_MOVE -> {
                track(event)
                val dy = event.rawY - downY
                val dx = event.rawX - downX
                if (canDrag() && dy > touchSlop && dy > abs(dx) * 1.5f) {
                    dragging = true
                    onDragChange?.invoke(true)
                    return true
                }
                // К предыдущей странице: вправо, в RTL — влево.
                val back = if (layoutDirection == View.LAYOUT_DIRECTION_RTL) -dx else dx
                swipe = when {
                    canSwipeBack() && back > touchSlop && back > abs(dy) * 1.5f -> Swipe.BACK
                    canSwipeForward() && -back > touchSlop && -back > abs(dy) * 1.5f -> Swipe.FORWARD
                    canSwipeUp() && !downOverScrollable && -dy > touchSlop && -dy > abs(dx) * 1.5f -> Swipe.UP
                    else -> null
                }
                if (swipe != null) return true
            }
        }
        return false
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val taken = swipe
        if (taken != null) {
            track(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_UP -> {
                    swipe = null
                    val rtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    val back = if (rtl) -dx else dx
                    // Как веб-SDK: только по расстоянию, вбок — горизонтальнее, чем вертикально, вверх — наоборот.
                    val distance = when (taken) {
                        Swipe.BACK -> if (abs(dx) > abs(dy)) back else 0f
                        Swipe.FORWARD -> if (abs(dx) > abs(dy)) -back else 0f
                        Swipe.UP -> if (abs(dy) > abs(dx)) -dy else 0f
                    }
                    velocity?.recycle()
                    velocity = null
                    // Как свайп веб-SDK: больше 100 px; быстрый короткий не в счёт.
                    if (distance / density > SWIPE_DP) {
                        when (taken) {
                            Swipe.BACK -> onSwipeBack?.invoke()
                            Swipe.FORWARD -> onSwipeForward?.invoke()
                            Swipe.UP -> onSwipeUp?.invoke()
                        }
                    }
                }
                MotionEvent.ACTION_CANCEL -> swipe = null
            }
            return true
        }
        if (!dragging) return super.onTouchEvent(event)
        track(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> translationY = (event.rawY - downY).coerceAtLeast(0f)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = false
                val tracker = velocity
                tracker?.computeCurrentVelocity(1000)
                val speedDp = (tracker?.yVelocity ?: 0f) / density
                velocity?.recycle()
                velocity = null
                val close = if (verticalAsWeb()) {
                    // Как веб-SDK: больше 100 dp вниз и вертикальнее, чем вбок; бросок не в счёт.
                    val dy = event.rawY - downY
                    event.actionMasked == MotionEvent.ACTION_UP && dy / density > SWIPE_DP && abs(dy) > abs(event.rawX - downX)
                } else {
                    val far = translationY / density > DISMISS_DISTANCE_DP
                    val fast = event.actionMasked == MotionEvent.ACTION_UP && speedDp > DISMISS_VELOCITY_DP
                    far || fast
                }
                if (close) {
                    animate().translationY(height.toFloat()).setDuration(ANIMATION_MS)
                        .withEndAction { onDismiss?.invoke() }.start()
                } else {
                    animate().translationY(0f).setDuration(ANIMATION_MS)
                        .withEndAction { onDragChange?.invoke(false) }.start()
                }
            }
        }
        return true
    }

    /** Под точкой экрана есть вьюха, которой есть куда листаться вниз по содержимому (палец — вверх). */
    private fun scrollsUp(view: View, x: Float, y: Float): Boolean {
        if (view.visibility != View.VISIBLE) return false
        val location = IntArray(2)
        view.getLocationOnScreen(location)
        if (x < location[0] || x > location[0] + view.width || y < location[1] || y > location[1] + view.height) return false
        if (view !== this && view.canScrollVertically(1)) return true
        if (view is android.view.ViewGroup) {
            for (index in 0 until view.childCount) if (scrollsUp(view.getChildAt(index), x, y)) return true
        }
        return false
    }

    /** Скорость — по координатам экрана: сама вьюха едет за пальцем. */
    private fun track(event: MotionEvent) {
        val copy = MotionEvent.obtain(event)
        copy.setLocation(event.rawX, event.rawY)
        velocity?.addMovement(copy)
        copy.recycle()
    }

    private companion object {
        const val DISMISS_DISTANCE_DP = 120f
        const val SWIPE_DP = 100f
        const val DISMISS_VELOCITY_DP = 800f
        const val ANIMATION_MS = 200L
    }
}

/**
 * Обёртка карусели внутри пейджера: пока карусель может листаться в сторону жеста,
 * родители (пейджер, свайп закрытия) жест не перехватывают. Схема NestedScrollableHost
 * из примеров ViewPager2.
 */
@SuppressLint("ViewConstructor")
internal class StoryNestedScrollHost(context: Context, private val target: View) : FrameLayout(context) {

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var initialX = 0f
    private var initialY = 0f

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (target.canScrollHorizontally(1) || target.canScrollHorizontally(-1)) {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = event.x
                    initialY = event.y
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.x - initialX
                    val dy = event.y - initialY
                    if (abs(dx) > touchSlop || abs(dy) > touchSlop) {
                        val horizontal = abs(dx) > abs(dy)
                        val canScroll = target.canScrollHorizontally(if (dx > 0) -1 else 1)
                        parent?.requestDisallowInterceptTouchEvent(horizontal && canScroll)
                    }
                }
            }
        }
        return super.onInterceptTouchEvent(event)
    }
}
