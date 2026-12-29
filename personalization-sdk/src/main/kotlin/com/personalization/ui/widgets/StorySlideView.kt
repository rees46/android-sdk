package com.personalization.ui.widgets

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.appcompat.widget.AppCompatImageView
import androidx.core.graphics.Insets
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.bumptech.glide.load.resource.gif.GifDrawable
import com.personalization.Product
import com.personalization.R
import com.personalization.stories.models.Slide
import com.personalization.stories.models.elements.ButtonElement
import com.personalization.stories.models.elements.HeaderElement
import com.personalization.stories.models.elements.ProductsElement
import com.personalization.stories.models.elements.TextBlockElement
import com.personalization.ui.PersonalizationTheme
import com.personalization.ui.components.PersonalizationButton
import com.personalization.ui.components.PersonalizationStoryNavigation
import com.personalization.ui.components.PersonalizationStoryUsedProducts
import kotlin.math.abs
import kotlin.math.roundToInt

/** Что слайд просит у просмотра: загрузку картинок, навигацию, клики. */
internal interface StorySlideHost {
    val texts: StoriesTexts
    val muted: Boolean
    val sheetOpen: Boolean
    val insets: Insets
    /** Картинка компонента — товар, постер видео: GIF стоит на первом кадре (G6). */
    fun loadImage(view: ImageView, url: String, onReady: (() -> Unit)? = null, onFailed: (() -> Unit)? = null)

    /**
     * Фон слайда — GIF здесь играет (G1). [onAnimation] зовётся до того, как картинка встанет
     * во вьюху, и только для GIF, загруженного SDK: с проходом, мс, и самим GIF (G2, G5).
     */
    fun loadSlideImage(
        view: ImageView,
        url: String,
        onAnimation: (loopMs: Long?, gif: GifDrawable) -> Unit,
        onReady: () -> Unit,
        onFailed: () -> Unit
    )

    fun onTap(x: Float, width: Int, rtl: Boolean)
    fun onHold(hold: Boolean)
    fun onOutsideSheetTap()
    fun onSheet(open: Boolean)
    fun onButton(button: ButtonElement, product: Product?)
    fun onProduct(product: Product)
    fun onCarouselProduct(product: Product)
    fun onPromoCopied()
    fun onSoundToggle()
    fun onRetry(view: StorySlideView)
    fun onClose()

    /** «Поделиться» ссылкой [url] показанного слайда. */
    fun onShare(url: String)

    /** Опросы (API v3 или свой транспорт); `null` — элементы `poll` не рисуются. */
    val polls: StoryPollsContext? get() = null

    /** Опрос или виджет слайда [view] держит его: карточку трогают, пишут в поле или ждут ответа. */
    fun onPollHold(view: StorySlideView, hold: Boolean) = Unit

    /** Виджеты слайда (API v3, DEV-4962); `null` — элементы `widget` не рисуются. */
    val widgets: StoryWidgetsContext? get() = null

    /**
     * Виджет [widget] слайда [view] получил ответ сервера [reply]: [fresh] — новый записанный ответ, иначе прежний (`409`).
     * Зовётся и после ухода со слайда: ответ уже в ленте.
     */
    fun onWidgetAnswer(view: StorySlideView, widget: StoryWidget, reply: StoryWidgetReply, fresh: Boolean) = Unit

    /**
     * Сторис с API v3: слайд рисуется по правилам веб-SDK — медиа по `type`, цвет `background_color`,
     * шапка `header`, текстовые блоки по общему правилу; кнопка без ссылки ничего не открывает. На
     * старой ленте — как было.
     */
    val v3: Boolean get() = false

    /** Нажата шапка слайда (`header`, API v3). */
    fun onHeader(header: HeaderElement) = Unit

    /** Кнопки плеера, включённые в теме блока (API v3, DEV-4937); пусто — их нет. */
    val actions: List<StoryAction> get() = emptyList()

    /** Цвета кнопок плеера: обычной и нажатой. */
    val actionColor: Int get() = StoryActionButton.DEFAULT_COLOR
    val actionActiveColor: Int get() = StoryActionButton.DEFAULT_ACTIVE_COLOR

    /** Кнопка [action] нажата у кампании слайда [view]. */
    fun isActionActive(view: StorySlideView, action: StoryAction): Boolean = false

    /** Нажата кнопка плеера [action] на слайде [view]. */
    fun onAction(view: StorySlideView, action: StoryAction) = Unit
}

/**
 * Вёрстка одного слайда (Card/Story). Медиа-слайд строится в тёмном контексте (C1),
 * слайд без медиа — в теме хоста на Background/Card (C2). Слои снизу вверх: поля вокруг
 * медиа, фото/видео (contain или cover), скрим (C3), слой касаний, органы управления с отступами
 * от системных панелей и выреза, опросы, ряд низа со шторкой товаров (открытая накрывает карточку
 * опроса, как на iOS), навигация (прогресс, крестик, «Поделиться» — поверх опросов, как в веб-SDK),
 * кнопка «Повторить» (C5). Медиа идёт под панели, органы управления — нет.
 */
@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
@SuppressLint("ViewConstructor")
internal class StorySlideView(
    baseContext: Context,
    val storyIndex: Int,
    val slideIndex: Int,
    val slide: Slide,
    slideCount: Int,
    private val host: StorySlideHost,
    /** Ссылка «Поделиться» слайда (API v3); `null` — кнопки нет. */
    val shareUrl: String? = null,
    /** Id сторис — для ответов на опросы. */
    private val storyId: Int = 0,
    /**
     * Видео-слайд показывается постером (`preview`, DEV-4951): медленная сеть или видео не стартовало. Слайд тогда —
     * картинка: таймер идёт по времени слайда, кнопки звука нет, видео не грузится.
     */
    val videoPoster: Boolean = false
) : FrameLayout(StoriesMapping.slideContext(baseContext, slide, host.v3)) {

    enum class ImageState { LOADING, READY, FAILED }

    val isMedia = StoriesMapping.isMedia(slide, host.v3)
    val isVideo = !videoPoster && StoriesMapping.isVideo(slide, host.v3)

    /** Слайд в тёмных токенах: медиа или `background_color`, на котором светлый текст контрастнее (API v3) — значки панелей светлые. */
    val isDark = StoriesMapping.isDark(baseContext, slide, host.v3)

    /** API v3: свой цвет слайда, на котором тёмный текст контрастнее, — светлые токены и в ночной теме хоста. */
    val lightScheme = !isDark && host.v3 && StoriesMapping.ownColor(slide) != null
    val navigation = PersonalizationStoryNavigation(context)
    var playerView: PlayerView? = null
        private set

    /** Медиа слайда уже запускали — повторный показ строит слайд заново. */
    var mediaStarted = false

    /** Медиа хоть раз было готово: дальше подгрузка — буферизация, а не загрузка. */
    var mediaReadyOnce = false

    var imageState = ImageState.LOADING
        private set

    /** Картинка слайда загрузилась или нет. */
    var onImageState: (() -> Unit)? = null

    /** Проход GIF фона, мс; `null` — не GIF, проход не разобран или GIF грузил хост (G2, G8). */
    var animationLoopMs: Long? = null
        private set

    /** GIF фона, которым управляет SDK: идёт вместе с часами слайда (G5). */
    private var animation: GifDrawable? = null

    /** Следующий запуск GIF — с первого кадра: слайд начался или начат заново (G5). */
    private var animationFromStart = true

    private val poster = StoryImageView(context)
    private val column = LinearLayout(context)

    /** Ряд навигации поверх опросов: карточка может зайти под него, а он виден и нажимается (P8). */
    private val navigationBar = FrameLayout(context)
    private val retry = PersonalizationButton(context)
    private var usedProducts: PersonalizationStoryUsedProducts? = null

    /** Ряд низа со шторкой товаров: лежит над опросами, в колонке — его место ([usedSlot]). */
    private var usedHost: View? = null
    private var usedSlot: View? = null
    private var sheetTapPending = false
    private var pollLayer: StoryPollLayer? = null

    /** Кнопки плеера (лайк, дизлайк, «Сохранить»); без них — пусто. */
    var actionButtons: List<StoryActionButton> = emptyList()
        private set
    /** Карточки опросов и виджетов, которые держат слайд. */
    private val pollHolds = HashSet<Any>()
    private var keyboardTapPending = false
    private val padding = resources.getDimensionPixelSize(R.dimen.personalization_spacing_xl)

    /**
     * Свободная раскладка (DEV-4949): API v3, `layout: 2` и хоть один элемент с рамкой; товарный слайд рисуется своей
     * карточкой и холста не имеет.
     */
    val freeLayout: Boolean = host.v3 && slide.isFreeLayout && slide.layers.isNotEmpty() && StoriesMapping.product(slide)?.item == null

    /** Холст 9:16 свободной раскладки; без неё — `null`. */
    var canvas: StoryCanvasView? = null
        private set

    /** Кнопка «Товары» на холсте: открывает шторку товаров. */
    private var canvasProducts: PersonalizationButton? = null

    /**
     * Анимации появления текстовых блоков, кнопок и опросов (DEV-4948): идут с часами слайда ([advanceAppearance]).
     * Системные анимации выключены — элементы сразу на месте.
     */
    val appearance = StoryAppearanceAnimator(StoriesAppearance.reducedMotion(context))

    /** Последние отступы системных панелей — ряд низа может пропасть позже ([setSoundAvailable]). */
    private var appliedInsets: Insets = Insets.NONE

    init {
        setBackgroundColor(StoriesMapping.slideColor(slide, host.v3, PersonalizationTheme.color(context, R.color.personalization_background_card)))
        if (isMedia) addMedia()
        // Затемнение фона (DEV-4948): над картинкой, видео и цветом слайда, под элементами; касаний не берёт.
        slide.overlayColor?.let { color ->
            addView(StoryOverlayView(context).apply { setBackgroundColor(color) }, matchParent())
        }
        addView(View(context).apply { background = scrim(StoriesMapping.scrimAlpha(slide, host.v3)) }, matchParent())
        addView(StoryTouchLayer(context, host::onTap, host::onHold), matchParent())
        // Холст — над фоном, затемнением и скримом на всё окно, под шапкой, элементами без рамки и шторкой товаров.
        if (freeLayout) canvas = StoryCanvasView(context).also { addView(it, matchParent()) }

        column.orientation = LinearLayout.VERTICAL
        navigation.closeContentDescription = host.texts.closeLabel
        navigation.onClose = { host.onClose() }
        navigation.shareContentDescription = host.texts.shareLabel
        navigation.onShare = shareUrl?.let { url -> { host.onShare(url) } }
        navigation.progress.count = slideCount
        navigation.progress.current = slideIndex
        // Навигация в том же отступе 16, что и контент слайда (Figma: content padding 16). Сама она —
        // в ряду поверх опросов, а в колонке — её место той же высоты: шапка и контент стоят как прежде.
        navigationBar.addView(navigation, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            marginStart = padding
            marginEnd = padding
            topMargin = padding
        })
        val slot = NavigationSlot(context, navigation)
        navigation.addOnLayoutChangeListener { _, _, top, _, bottom, _, _, _, _ -> if (bottom - top != slot.height) slot.requestLayout() }
        column.addView(slot, columnParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        if (host.v3) StoriesMapping.header(slide)?.let { header ->
            column.addView(StoryHeader.build(context, header, host), columnParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        buildContent()
        addView(column, matchParent())
        buildCanvas()
        // Опросы — над содержимым слайда и его кнопками, как в веб-SDK; шторка товаров и навигация — над ними.
        buildPolls()?.let { layer -> addView(layer, matchParent()) }
        usedHost?.let { addView(it, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM)) }
        addView(navigationBar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.TOP))

        retry.text = host.texts.retryText
        retry.buttonView = PersonalizationButton.ButtonView.PRIMARY
        retry.visibility = View.GONE
        retry.setOnClickListener { host.onRetry(this) }
        addView(retry, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        applyInsets(host.insets)
    }

    private fun addMedia() {
        val cover = host.v3 && slide.coverBackground
        poster.scaleType = if (cover) ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.FIT_CENTER
        if (isVideo) {
            playerView = PlayerView(context).apply {
                useController = false
                resizeMode = if (cover) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
                setShutterBackgroundColor(Color.TRANSPARENT)
                setBackgroundColor(Color.TRANSPARENT)
            }
            addView(playerView, matchParent())
        }
        addView(poster, matchParent())
        loadImage()
    }

    /** Картинка слайда или превью видео; у видео готовность решает плеер. */
    fun loadImage() {
        val url = if (isVideo || videoPoster) slide.preview else slide.background
        imageState = ImageState.LOADING
        animation?.stop()
        animation = null
        animationLoopMs = null
        if (url.isEmpty()) {
            setImageState(if (isVideo) ImageState.READY else ImageState.FAILED)
            return
        }
        poster.visibility = View.VISIBLE
        poster.onDrawable = { setImageState(ImageState.READY) }
        if (isVideo) {
            host.loadImage(poster, url, { setImageState(ImageState.READY) }, { setImageState(ImageState.FAILED) })
            return
        }
        host.loadSlideImage(
            poster,
            url,
            onAnimation = { loopMs, gif ->
                animationLoopMs = loopMs
                animation = gif
                animationFromStart = true
            },
            onReady = { setImageState(ImageState.READY) },
            onFailed = { setImageState(ImageState.FAILED) }
        )
    }

    /**
     * GIF фона идёт, только пока идут часы слайда (G5): пауза оставляет текущий кадр,
     * продолжение — с него же, новый или начатый заново слайд — с первого кадра.
     */
    fun setAnimationRunning(running: Boolean) {
        val gif = animation ?: return
        if (!running) {
            if (gif.isRunning) gif.stop()
            return
        }
        if (animationFromStart) {
            animationFromStart = false
            if (gif.isRunning) gif.stop()
            gif.startFromFirstFrame()
        } else if (!gif.isRunning) {
            gif.start()
        }
    }

    /** Слайд начат заново (B3): GIF пойдёт с первого кадра, без новой загрузки (F3); анимации появления — с начала. */
    fun restartAnimation() {
        animationFromStart = true
        appearance.reset()
    }

    /** Слайд ушёл с экрана — GIF стоит, анимации появления вернутся к началу. */
    fun stopAnimation() {
        animation?.stop()
        animationFromStart = true
        appearance.reset()
    }

    /** Часы слайда прошли [deltaMs]: анимации появления идут вместе с ними (DEV-4948). */
    fun advanceAppearance(deltaMs: Long) {
        appearance.advance(deltaMs)
    }

    private fun setImageState(state: ImageState) {
        if (imageState == state) return
        imageState = state
        onImageState?.invoke()
    }

    /**
     * Товарный слайд (C8) — карточка товара, все кнопки слайда и строка товаров/звука;
     * текстовые блоки на нём не рисуются. Медиа-слайд — текстовые блоки на своей высоте,
     * кнопки и та же строка.
     */
    private fun buildContent() {
        val productElement = StoriesMapping.product(slide)
        val product = productElement?.item
        val middle: View = if (productElement != null && product != null) {
            StoryProductCard.build(context, productElement, product, host, StoriesMapping.slidePromocode(slide))
        } else {
            StoryTextBlocks.build(context, slide, host, appearance, ::placed)
        }
        // Кнопки плеера — справа внизу над содержимым, прямо над кнопками и строкой товаров слайда.
        val actionViews = host.actions.map { action ->
            StoryActionButton(context, action, host.actionColor, host.actionActiveColor, host.isActionActive(this, action)).apply {
                setOnClickListener { host.onAction(this@StorySlideView, action) }
            }
        }
        actionButtons = actionViews
        if (actionViews.isEmpty()) {
            column.addView(middle, columnParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        } else {
            val area = FrameLayout(context)
            area.addView(middle, matchParent())
            area.addView(StoryActionButton.bar(context, actionViews), LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END))
            column.addView(area, columnParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        }

        val buttons = StoriesMapping.buttons(slide)
        buttons.filterNot(::placed).forEach { element -> addButton(element.title, element) { host.onButton(element, product) } }
        // Без своих кнопок товар открывает кнопка хоста — «More info» (C11); на API v3 её нет, как в веб-SDK.
        if (buttons.isEmpty() && product != null && !host.v3) addButton(host.texts.productButtonText) { host.onProduct(product) }

        val products = StoriesMapping.products(slide)?.let { element -> element to element.getProducts() }
        if (products != null || isVideo) addUsedProducts(products?.first, products?.second.orEmpty())
    }

    /** Элемент стоит на холсте свободной раскладки: у него есть рамка. */
    private fun placed(element: Any): Boolean = freeLayout && slide.frameOf(element) != null

    /**
     * Холст свободной раскладки (DEV-4949): элементы с рамкой в порядке слоёв. Текст — шириной рамки, высота по
     * содержимому; кнопка — размером с рамку; «Товары» — кнопка по рамке, открывает шторку снизу, как раньше; картинка;
     * опрос — карточкой шириной `w`. Анимации появления — те же, что у элементов вне холста.
     */
    private fun buildCanvas() {
        val layer = canvas?.layer ?: return
        val products = StoriesMapping.products(slide)
        slide.layers.forEach { item ->
            when (val element = item.element) {
                is TextBlockElement -> if (element.textInput.isNotBlank()) {
                    val block = StoryTextBlocks.block(context, element, host)
                    layer.add(block, item.frame)
                    appearance.add(block, element.animation)
                }
                is ButtonElement -> if (element.title.isNotBlank()) {
                    val button = button(element.title, element) { host.onButton(element, null) }
                    layer.add(button, item.frame)
                }
                is ProductsElement -> if (element === products && usedProducts != null) {
                    val button = PersonalizationButton(context).apply {
                        size = PersonalizationButton.Size.SM
                        buttonView = PersonalizationButton.ButtonView.SECONDARY
                        rounded = true
                        text = element.labelShow.takeIf { it.isNotBlank() } ?: host.texts.showProductsText
                        iconEnd = R.drawable.personalization_ic_angle_up
                        setOnClickListener { usedProducts?.expanded = true }
                    }
                    canvasProducts = button
                    layer.add(button, item.frame)
                }
                is StoryImageElement -> {
                    val image = StoryLayerImageView(context, element)
                    host.loadImage(image, element.src)
                    layer.add(image, item.frame)
                    appearance.add(image, element.animation)
                }
                is StoryPoll -> pollCard(element)?.let { card -> layer.add(card, item.frame, card = true) }
                is StoryWidget -> widgetCard(element)?.let { card -> layer.add(card, item.frame, card = true) }
            }
        }
    }

    /**
     * Опросы — слой во весь слайд, карточки по `y_offset` слайда, как в веб-SDK ([StoryPollLayer]); под
     * навигацией. Без транспорта (не API v3) их нет.
     */
    private fun buildPolls(): StoryPollLayer? {
        val free = slide.polls.filterNot(::placed)
        if (host.polls == null || free.isEmpty()) return null
        val layer = StoryPollLayer(context, ::bottomRowTop)
        free.forEach { poll -> pollCard(poll)?.let(layer::add) }
        pollLayer = layer
        return layer
    }

    /** Карточка опроса [poll] с анимацией появления; без транспорта опросов — `null`. */
    private fun pollCard(poll: StoryPoll): StoryPollView? {
        val polls = host.polls ?: return null
        lateinit var controller: StoryPollController
        controller = StoryPollController(poll, storyId, slide.id, polls.transport, polls.texts, onHold = { hold ->
            val before = pollHolds.isNotEmpty()
            if (hold) pollHolds.add(controller) else pollHolds.remove(controller)
            if (before != pollHolds.isNotEmpty()) host.onPollHold(this, pollHolds.isNotEmpty())
        }, answers = polls.answers, did = polls.did)
        val card = StoryPollView(context, controller)
        appearance.add(card, poll.animation)
        return card
    }

    /**
     * Карточка виджета [widget] (DEV-4962): рендер его вида, ответ через транспорт просмотра. Неизвестный вид, неполный
     * элемент или нет транспорта — `null`, виджета нет.
     */
    private fun widgetCard(widget: StoryWidget): StoryWidgetView? {
        val widgets = host.widgets ?: return null
        val renderer = StoryWidgetRenderers.of(widget) ?: return null
        lateinit var controller: StoryWidgetController
        controller = StoryWidgetController(widget, storyId, slide.id, widgets.transport, widgets.texts, onHold = { hold ->
            val before = pollHolds.isNotEmpty()
            if (hold) pollHolds.add(controller) else pollHolds.remove(controller)
            if (before != pollHolds.isNotEmpty()) host.onPollHold(this, pollHolds.isNotEmpty())
        }, onAnswer = { reply, fresh -> host.onWidgetAnswer(this, widget, reply, fresh) })
        val card = StoryWidgetView(context, controller, renderer)
        appearance.add(card, widget.animation)
        return card
    }

    /** Карточки виджетов на холсте. */
    val widgetCards: List<StoryWidgetView>
        get() = canvas?.layer?.let { layer -> (0 until layer.childCount).mapNotNull { layer.getChildAt(it) as? StoryWidgetView } }.orEmpty()

    /** Карточки опросов слайда: вне холста и на нём. */
    val pollCards: List<StoryPollView> get() = pollLayer?.cards.orEmpty() + canvas?.layer?.cards.orEmpty()

    /**
     * Верх ряда низа (кнопка звука, «Используемые товары») в слайде высотой [slideHeight], пока он виден:
     * над ним — карточка опроса. Ряд — последний в колонке, под ним только нижняя системная панель.
     */
    private fun bottomRowTop(slideHeight: Int): Int? {
        val wrapper = usedHost?.takeIf { it.visibility == View.VISIBLE } ?: return null
        val used = usedProducts ?: return null
        return slideHeight - wrapper.paddingBottom - used.rowHeight
    }

    /** Клавиатура окна: [bottom] — сколько она закрывает снизу. Слайд не сжимается — поднимается карточка. */
    fun applyIme(bottom: Int) {
        pollLayer?.setIme(bottom)
        canvas?.setIme(bottom)
    }

    /** Убрать клавиатуру опроса — сворачивание, закрытие просмотра. */
    fun hidePollKeyboard() {
        pollLayer?.hideKeyboard()
        canvas?.hideKeyboard()
    }

    private fun addButton(title: CharSequence, element: ButtonElement? = null, onClick: () -> Unit) {
        column.addView(button(title, element, onClick), columnParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
    }

    /** Кнопка слайда: вид кита, скругление и рамка DEV-4948, анимация появления. */
    private fun button(title: CharSequence, element: ButtonElement?, onClick: () -> Unit): PersonalizationButton {
        val button = PersonalizationButton(context).apply {
            size = PersonalizationButton.Size.LG
            buttonView = PersonalizationButton.ButtonView.PRIMARY
            text = title
            // DEV-4948: скругление и рамка кнопки; без ключей — вид кита.
            val density = resources.displayMetrics.density
            element?.borderRadius?.let { cornerRadiusPx = it * density }
            element?.borderColor?.let { color ->
                borderColor = color
                borderWidthPx = (element.borderWidth * density).roundToInt().coerceAtLeast(1)
            }
            setOnClickListener { onClick() }
        }
        appearance.add(button, element?.animation)
        return button
    }

    private fun addUsedProducts(
        element: com.personalization.stories.models.elements.ProductsElement?,
        products: List<Product>
    ) {
        val used = PersonalizationStoryUsedProducts(context).apply {
            this.products = products.map(StoriesMapping::cardProduct)
            showText = element?.labelShow?.takeIf { it.isNotBlank() } ?: host.texts.showProductsText
            hideText = element?.labelHide?.takeIf { it.isNotBlank() } ?: host.texts.hideProductsText
            imageLoader = { view, item -> item.imageUrl?.let { host.loadImage(view, it) } }
            onProductClick = { item -> products.firstOrNull { it.id == item.id }?.let(host::onCarouselProduct) }
            onExpandedChange = { open ->
                canvasProducts?.visibility = if (open) View.INVISIBLE else View.VISIBLE
                // Колонка над шторкой сжимается в том же проходе раскладки.
                usedSlot?.requestLayout()
                host.onSheet(open)
            }
            // На холсте свёрнутую шторку открывает кнопка «Товары» по рамке (DEV-4949).
            toggleWhenCollapsed = element == null || !placed(element)
            // На API v3 кнопку звука спрячет [setSoundAvailable], если у ролика точно нет звуковой дорожки.
            showSoundButton = isVideo
            soundOnDescription = host.texts.soundOnLabel
            soundOffDescription = host.texts.soundOffLabel
            muted = host.muted
            onSoundClick = { host.onSoundToggle() }
        }
        usedProducts = used
        val wrapper = StoryNestedScrollHost(context, used.carousel)
        wrapper.addView(used, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        usedHost = wrapper
        keepSheetTouches(wrapper, used)
        // Сам ряд лежит над опросами (init), в колонке — его место той же высоты: содержимое и кнопки стоят как прежде.
        val slot = SheetSlot(context, wrapper)
        usedSlot = slot
        wrapper.addOnLayoutChangeListener { _, _, top, _, bottom, _, _, _, _ -> if (bottom - top != slot.height) slot.requestLayout() }
        column.addView(slot, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
    }

    /**
     * Открытая шторка берёт касания на себе: пустое место в ней не пропускает их к карточке опроса под ней, а тап
     * по нему закрывает шторку, как раньше слой касаний под колонкой.
     */
    @SuppressLint("ClickableViewAccessibility")
    private fun keepSheetTouches(wrapper: View, used: PersonalizationStoryUsedProducts) {
        val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var moved = false
        wrapper.setOnTouchListener { _, event ->
            if (!used.expanded) return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    downY = event.y
                    moved = false
                }
                MotionEvent.ACTION_MOVE -> if (abs(event.x - downX) > touchSlop || abs(event.y - downY) > touchSlop) moved = true
                MotionEvent.ACTION_UP -> if (!moved) host.onOutsideSheetTap()
            }
            true
        }
    }

    private fun columnParams(width: Int, height: Int, weight: Float = 0f) =
        LinearLayout.LayoutParams(width, height, weight).apply {
            marginStart = padding
            marginEnd = padding
            topMargin = padding
        }

    /**
     * Отступы от системных панелей и выреза — только у органов управления (дефект
     * edge-to-edge). Шторка товаров уходит под панель навигации своим фоном.
     */
    fun applyInsets(insets: Insets) {
        appliedInsets = insets
        val used = usedHost?.takeIf { it.visibility == View.VISIBLE }
        column.setPadding(insets.left, insets.top, insets.right, if (used == null) insets.bottom + padding else 0)
        navigationBar.setPadding(insets.left, insets.top, insets.right, 0)
        used?.setPadding(0, 0, 0, insets.bottom)
        // Ряд низа — шириной колонки, как когда он стоял в ней.
        (usedHost?.layoutParams as? MarginLayoutParams)?.let { params ->
            if (params.leftMargin != insets.left || params.rightMargin != insets.right) {
                params.leftMargin = insets.left
                params.rightMargin = insets.right
                usedHost?.layoutParams = params
            }
        }
        usedSlot?.requestLayout()
        pollLayer?.setInsets(insets.top, insets.bottom)
    }

    fun setProgress(progress: Float) {
        navigation.progress.progress = progress
    }

    fun setMuted(muted: Boolean) {
        usedProducts?.muted = muted
    }

    /**
     * API v3: есть ли у видео звуковая дорожка. Точно нет — кнопки звука нет; без товаров пустой ряд низа
     * тогда убирается и места не занимает.
     */
    fun setSoundAvailable(available: Boolean) {
        if (!host.v3 || !isVideo) return
        val used = usedProducts ?: return
        used.showSoundButton = available
        val wrapper = usedHost ?: return
        val visibility = if (available || used.products.isNotEmpty()) View.VISIBLE else View.GONE
        if (wrapper.visibility == visibility) return
        wrapper.visibility = visibility
        applyInsets(appliedInsets)
        pollLayer?.requestLayout()
    }

    /** Состояние кнопок плеера — заново из кампании: реакцию могли поменять кодом хоста. */
    fun updateActions() {
        actionButtons.forEach { it.active = host.isActionActive(this, it.action) }
    }

    fun closeSheet() {
        usedProducts?.expanded = false
    }

    fun hidePoster() {
        if (isVideo) poster.visibility = View.GONE
    }

    fun showRetry(show: Boolean) {
        retry.visibility = if (show) View.VISIBLE else View.GONE
    }

    /**
     * TalkBack начинает слайд с навигации — крестика и «Поделиться», — как когда она стояла в колонке
     * первой: её ряд лежит поверх опросов, и по месту на экране чтец поставил бы его после содержимого.
     */
    override fun addChildrenForAccessibility(outChildren: ArrayList<View>) {
        val start = outChildren.size
        super.addChildrenForAccessibility(outChildren)
        val added = outChildren.subList(start, outChildren.size)
        val first = added.filter { isInNavigation(it) }
        if (first.isEmpty()) return
        added.removeAll(first.toSet())
        added.addAll(0, first)
    }

    private fun isInNavigation(view: View): Boolean {
        var node: View? = view
        while (node != null && node !== this) {
            if (node === navigationBar) return true
            node = node.parent as? View
        }
        return false
    }

    /**
     * При открытой шторке тап мимо неё только закрывает её (B5). Крестик и «Поделиться» не в
     * счёт: они работают всегда, и при открытой шторке тоже (F2).
     */
    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        // Клавиатура опроса открыта: тап мимо карточки только прячет её, слайд не листается.
        val typing = pollLayer?.focusedCard ?: canvas?.focusedCard
        if (event.actionMasked == MotionEvent.ACTION_DOWN && typing != null && !inside(typing, event) &&
            !inside(navigation.closeButton, event) && !inside(navigation.shareButton, event)
        ) {
            keyboardTapPending = true
            parent?.requestDisallowInterceptTouchEvent(true)
            return true
        }
        if (event.actionMasked == MotionEvent.ACTION_DOWN && host.sheetOpen &&
            !inside(usedHost, event) && !inside(navigation.closeButton, event) &&
            !inside(navigation.shareButton, event)
        ) {
            sheetTapPending = true
            return true
        }
        return false
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (keyboardTapPending) {
            when (event.actionMasked) {
                MotionEvent.ACTION_UP -> {
                    keyboardTapPending = false
                    pollLayer?.hideKeyboard()
                }
                MotionEvent.ACTION_CANCEL -> keyboardTapPending = false
            }
            return true
        }
        if (!sheetTapPending) return super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_UP -> {
                sheetTapPending = false
                host.onOutsideSheetTap()
            }
            MotionEvent.ACTION_CANCEL -> sheetTapPending = false
        }
        return true
    }

    private fun inside(view: View?, event: MotionEvent): Boolean {
        if (view == null || view.visibility != View.VISIBLE) return false
        val location = IntArray(2)
        view.getLocationOnScreen(location)
        // A card on the canvas is scaled with it.
        val scale = visualScale(view)
        return event.rawX >= location[0] && event.rawX <= location[0] + view.width * scale &&
            event.rawY >= location[1] && event.rawY <= location[1] + view.height * scale
    }

    /** Масштаб [view] на экране: произведение масштабов его и родителей до слайда. */
    private fun visualScale(view: View): Float {
        var scale = 1f
        var node: View? = view
        while (node != null && node !== this) {
            scale *= node.scaleX
            node = node.parent as? View
        }
        return scale
    }

    private fun matchParent() = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)

    private fun scrim(alpha: Int): GradientDrawable {
        val dark = Color.argb(alpha, 0, 0, 0)
        return GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(dark, Color.TRANSPARENT, Color.TRANSPARENT, Color.TRANSPARENT, Color.TRANSPARENT, dark)
        )
    }
}

/** Слой затемнения слайда (DEV-4948): только цвет, касания и TalkBack проходят сквозь. */
internal class StoryOverlayView(context: Context) : View(context) {
    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }
}

/**
 * Картинка, которая сообщает, что ей поставили изображение: так готовность видна и при
 * загрузчике хоста, который о себе ничего не сообщает.
 */
internal class StoryImageView(context: Context) : AppCompatImageView(context) {
    var onDrawable: (() -> Unit)? = null

    override fun setImageDrawable(drawable: Drawable?) {
        super.setImageDrawable(drawable)
        if (drawable != null) onDrawable?.invoke()
    }
}

/**
 * Место навигации в колонке слайда: высотой с саму навигацию, которая лежит в ряду поверх опросов
 * ([StorySlideView]). Ширина та же — отступы колонки и ряда совпадают.
 */
@SuppressLint("ViewConstructor")
private class NavigationSlot(context: Context, private val navigation: View) : View(context) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        navigation.measure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), navigation.measuredHeight)
    }
}

/**
 * Место ряда низа со шторкой товаров в колонке слайда: высотой с сам ряд, который лежит над опросами
 * ([StorySlideView]). Ширина та же — поля ряда совпадают с отступами колонки; скрытого ряда места нет.
 */
@SuppressLint("ViewConstructor")
private class SheetSlot(context: Context, private val sheet: View) : View(context) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        if (sheet.visibility == GONE) return setMeasuredDimension(width, 0)
        sheet.measure(widthMeasureSpec, heightMeasureSpec)
        setMeasuredDimension(width, sheet.measuredHeight)
    }
}
