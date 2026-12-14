package com.personalization.ui.widgets

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Paint
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.annotation.DimenRes
import androidx.core.view.ViewCompat
import com.personalization.LogLevel
import com.personalization.R
import com.personalization.SDK
import com.personalization.logs.LogCodes
import com.personalization.logs.SdkLogs
import com.personalization.ui.PersonalizationTheme
import java.io.Serializable
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt
import org.json.JSONArray
import org.json.JSONObject

/**
 * Интерактивный виджет слайда — элемент `widget` ленты API v3 (DEV-4962, контракт `widgets.md`, модуль
 * `stories-widget` веб-SDK). Только на слайде свободной раскладки и с рамкой (высота по содержимому). Вид рисует
 * рендер по [widgetType] ([StoryWidgetRenderers]); незнакомый вид не рисуется.
 *
 * [answer] и [results] — из ленты; после принятого ответа здесь ответ сервера: слайд, собранный из той же ленты заново
 * (повторный показ, новое открытие плеера), его покажет. Новая загрузка ленты — новые объекты и ответ сервера.
 */
internal class StoryWidget(
    val widgetType: String,
    /** `uniqid` — id виджета: по нему лежат ответы. */
    val id: String,
    val question: String?,
    val allowReanswer: Boolean,
    val showResults: Boolean,
    val options: List<Option>,
    /** `range` видов со шкалой, как пришёл (JSON); у голосования нет. */
    val range: String?,
    val labels: StoryPoll.Labels,
    /** `settings` вида, как пришли (JSON). */
    val settings: String?,
    @Volatile var answer: Answer?,
    @Volatile var results: Results?,
    val animation: StoryAnimation? = null
) : Serializable {

    /** Вариант: стабильный строковый [id], подпись и слайд, который открывается после ответа. */
    data class Option(val id: String, val label: String, val gotoSlideId: String? = null) : Serializable

    /** Ответ посетителя, как его хранит сервер. */
    data class Answer(
        val optionIds: List<String> = emptyList(),
        val value: Double? = null,
        val text: String? = null,
        val score: Int? = null
    ) : Serializable {
        /** Ответ есть: варианты, непустой текст или число — как `hasAnswer` веб-SDK. */
        val isAnswered: Boolean get() = optionIds.isNotEmpty() || !text.isNullOrEmpty() || value != null
    }

    /** Доли вариантов среди всех ответов. */
    data class Results(val total: Int, val options: List<Share>) : Serializable {
        data class Share(val id: String, val count: Int, val percent: Double) : Serializable

        /** Процент варианта: целый, 0…100; нет в итогах — 0. */
        fun percentOf(optionId: String): Int =
            (options.firstOrNull { it.id == optionId }?.percent ?: 0.0).roundToInt().coerceIn(0, 100)
    }

    companion object {
        private const val serialVersionUID = 1L
        const val ELEMENT_TYPE = "widget"

        /** Элемент ленты; без `widget_type` или `uniqid` — `null`. Вид не проверяется: это решает реестр. */
        fun parse(json: JSONObject): StoryWidget? {
            val type = json.opt("widget_type") as? String ?: return null
            val id = (json.opt("uniqid") as? String)?.takeIf { it.isNotEmpty() } ?: return null
            val labels = json.opt("labels") as? JSONObject
            return StoryWidget(
                widgetType = type,
                id = id,
                question = (json.opt("question") as? String)?.takeIf { it.isNotEmpty() },
                allowReanswer = json.opt("allow_reanswer") == true,
                showResults = json.opt("show_results") == true,
                options = objects(json.opt("options")).mapNotNull { option ->
                    val optionId = option.opt("id") as? String ?: return@mapNotNull null
                    Option(optionId, (option.opt("label") as? String).orEmpty(), slideId(option.opt("goto_slide_id")))
                },
                range = (json.opt("range") as? JSONObject)?.toString(),
                labels = StoryPoll.Labels(labels.string("reanswer"), labels.string("error"), labels.string("submit")),
                settings = (json.opt("settings") as? JSONObject)?.toString(),
                answer = (json.opt("answer") as? JSONObject)?.let(::answer),
                results = (json.opt("results") as? JSONObject)?.let(::results),
                animation = StoryAnimation.of(json)
            )
        }

        /** `answer` ленты или ответа сервера: `{option_ids, value, text, score}`. */
        fun answer(json: JSONObject): Answer = Answer(
            optionIds = (json.opt("option_ids") as? JSONArray)?.let { ids -> (0 until ids.length()).mapNotNull { ids.opt(it)?.takeIf { id -> id != JSONObject.NULL }?.toString() } }.orEmpty(),
            value = number(json.opt("value")),
            text = json.opt("text") as? String,
            score = number(json.opt("score"))?.roundToInt()
        )

        /** `results`: `{total, options: [{id, count, percent}]}`; `options` не массив — итогов нет. */
        fun results(json: JSONObject): Results? {
            val options = json.opt("options") as? JSONArray ?: return null
            return Results(
                total = number(json.opt("total"))?.toInt() ?: 0,
                options = objects(options).mapNotNull { option ->
                    val id = option.opt("id")?.takeIf { it != JSONObject.NULL }?.toString() ?: return@mapNotNull null
                    Results.Share(id, number(option.opt("count"))?.toInt() ?: 0, number(option.opt("percent")) ?: 0.0)
                }
            )
        }

        /** Id слайда перехода: положительное целое число JSON, как `typeof goto_slide_id === 'number'` в JS. */
        fun slideId(value: Any?): String? = (value as? Number)?.toDouble()?.takeIf { it > 0 && it == Math.floor(it) }?.toLong()?.toString()

        private fun number(value: Any?): Double? = (value as? Number)?.toDouble()?.takeIf { !it.isNaN() && !it.isInfinite() }

        private fun objects(value: Any?): List<JSONObject> {
            val array = value as? JSONArray ?: return emptyList()
            return (0 until array.length()).mapNotNull { array.optJSONObject(it) }
        }

        private fun JSONObject?.string(key: String): String? = (this?.opt(key) as? String)?.takeIf { it.isNotEmpty() }
    }
}

/** Ответ сервера на ответ виджету (`payload`): ответ, его баллы, баллы кампании, доли, слайд перехода. */
internal data class StoryWidgetReply(
    val answer: StoryWidget.Answer? = null,
    val score: Int? = null,
    val widgetScore: Int? = null,
    val results: StoryWidget.Results? = null,
    val gotoSlideId: String? = null
) {
    companion object {
        fun parse(payload: JSONObject?): StoryWidgetReply {
            if (payload == null) return StoryWidgetReply()
            return StoryWidgetReply(
                answer = (payload.opt("answer") as? JSONObject)?.let(StoryWidget::answer),
                score = (payload.opt("score") as? Number)?.toDouble()?.roundToInt(),
                widgetScore = (payload.opt("widget_score") as? Number)?.toDouble()?.roundToInt(),
                results = (payload.opt("results") as? JSONObject)?.let(StoryWidget::results),
                gotoSlideId = StoryWidget.slideId(payload.opt("goto_slide_id"))
            )
        }
    }
}

/** Чем кончилась отправка ответа виджету. */
internal sealed class StoryWidgetResult {
    /** Сервер записал ответ. */
    class Success(val reply: StoryWidgetReply) : StoryWidgetResult()

    /** `409`: ответ уже есть и менять его нельзя — [reply] с прежним ответом; события нет. */
    class Previous(val reply: StoryWidgetReply) : StoryWidgetResult()

    /** Сеть, HTTP не 2xx (и `409` без ответа — блок остановлен), ответ не JSON. [code] — HTTP или -1. */
    class Failure(val code: Int, val message: String?) : StoryWidgetResult()
}

/**
 * Куда уходит ответ виджету: `POST /api/v3/storefront/stories/{code}/widget_answers`. [params] — что нужно виду
 * (`option_ids`, `value`, `text`). [callback] — один раз, с любого потока.
 */
internal fun interface StoriesWidgetsTransport {
    fun answer(storyId: Int, slideId: String, widgetId: String, params: Map<String, Any>, callback: (StoryWidgetResult) -> Unit)
}

/**
 * HTTP-транспорт виджетов на хост API v3 ленты, как `answerWidget` веб-SDK: JSON `shop_id`, `did`, `sid`, `segment`,
 * `stream` (и `testmode`) — как у событий сторис, — `story_id`, `slide_id` строками, `widget_id` и поля ответа.
 */
internal class StoriesWidgetsApi(private val sdk: SDK, private val domain: String, private val code: String) : StoriesWidgetsTransport {

    override fun answer(storyId: Int, slideId: String, widgetId: String, params: Map<String, Any>, callback: (StoryWidgetResult) -> Unit) {
        val claimed = AtomicBoolean(false)
        val timeout = Runnable {
            if (!claimed.compareAndSet(false, true)) return@Runnable
            callback(StoryWidgetResult.Failure(StoriesLoader.ERROR_CODE, "no did"))
        }
        handler.postDelayed(timeout, StoriesPollsApi.DID_TIMEOUT_MS)
        StoriesApiV3.whenDid(sdk) {
            if (!claimed.compareAndSet(false, true)) return@whenDid
            handler.removeCallbacks(timeout)
            val body = body(StoriesApiV3.identity(sdk), storyId, slideId, widgetId, params)
            val result = request(url(domain, code), body)
            MainThread.run { callback(result) }
        }
    }

    /** Синхронный запрос и разбор `{status, payload}`; ошибка пишется в debug-лог. */
    fun request(url: String, body: JSONObject): StoryWidgetResult {
        val response = try {
            StoriesApiV3.post(url, body, sdk.logShopId)
        } catch (throwable: Throwable) {
            return failure(url, StoriesLoader.ERROR_CODE, throwable.message)
        }
        return parse(response) ?: failure(url, response.code, null)
    }

    private fun failure(url: String, code: Int, message: String?): StoryWidgetResult {
        SdkLogs.log(LogLevel.DEBUG, LogCodes.STORIES_V3, "stories widget: ${StoriesApiV3.pathOf(url)} failed: $code", sdk.logShopId)
        return StoryWidgetResult.Failure(code, message)
    }

    companion object {
        private val handler = Handler(Looper.getMainLooper())

        fun url(domain: String, code: String): String =
            StoriesApiV3.base(domain) + "/api/v3/storefront/stories/" + StoriesApiV3.segment(code) + "/widget_answers"

        fun body(identity: StoriesApiV3.Identity, storyId: Int, slideId: String, widgetId: String, params: Map<String, Any>): JSONObject {
            val json = identity.putInto(JSONObject())
            json.put("story_id", storyId.toString())
            json.put("slide_id", slideId)
            json.put("widget_id", widgetId)
            params.forEach { (key, value) -> json.put(key, if (value is Collection<*>) JSONArray(value) else value) }
            return json
        }

        /**
         * Ответ сервера: 2xx с `payload` — записан; `409` с прежним ответом в `payload` — [StoryWidgetResult.Previous];
         * остальное — `null` (ошибка).
         */
        fun parse(response: StoriesApiV3.Response): StoryWidgetResult? {
            val json = runCatching { JSONObject(response.body) }.getOrNull()
            val payload = json?.optJSONObject("payload")
            if (response.code == 409) {
                val previous = payload?.optJSONObject("answer") ?: return null
                return StoryWidgetResult.Previous(StoryWidgetReply.parse(payload).copy(answer = StoryWidget.answer(previous)))
            }
            if (response.code !in 200..299 || json == null) return null
            val status = json.optString("status")
            if (status == "fail" || status == "error" || payload == null) return null
            return StoryWidgetResult.Success(StoryWidgetReply.parse(payload))
        }
    }
}

/** Что виджетам слайда нужно от просмотра: транспорт и тексты хоста (те же, что у опросов). */
internal class StoryWidgetsContext(val transport: StoriesWidgetsTransport, val texts: PollTexts)

/**
 * Логика карточки виджета без вьюх — как `createWidget` веб-SDK. Два состояния: форма и отвеченное. Пока ответ
 * отправляется, всё выключено, повторное нажатие — игнор; ошибка — текст под карточкой, выделение возвращается.
 * Ответ сервера (и прежний при `409`) пишется в элемент ленты, затем [onAnswer] (`fresh` — ответ новый, а не прежний).
 * Слайд стоит, пока на карточке палец или ждут ответа ([onHold]).
 */
internal class StoryWidgetController(
    val widget: StoryWidget,
    private val storyId: Int,
    private val slideId: String,
    private val transport: StoriesWidgetsTransport,
    hostTexts: PollTexts,
    private val onHold: (Boolean) -> Unit,
    private val onAnswer: (reply: StoryWidgetReply, fresh: Boolean) -> Unit = { _, _ -> },
    private val post: (() -> Unit) -> Unit = MainThread::run
) {
    val texts: PollTexts = hostTexts.with(widget.labels)

    var answer: StoryWidget.Answer? = widget.answer
        private set
    var results: StoryWidget.Results? = widget.results
        private set
    var answered = false
        private set

    /** Номер сборки: форма или отвеченное собраны заново — вьюха перестраивается. */
    var renderCount = 0
        private set
    var sending = false
        private set
    var error = false
        private set

    /** Выделенные варианты формы. */
    val selected: Set<String> get() = selection
    private val selection = LinkedHashSet<String>()

    var onChange: (() -> Unit)? = null

    private var pressed = false
    private var paused = false
    private var attached = true
    private var request = 0

    init {
        render(answer?.isAnswered == true)
    }

    /** Голосование: выбранный вариант подсвечен сразу и уходит; не ушло — выделен прежний ответ. */
    fun choose(optionId: String) {
        if (answered || sending) return
        val previous = previousIds()
        select(setOf(optionId))
        send(mapOf("option_ids" to listOf(optionId)), StoryWidget.Answer(optionIds = listOf(optionId))) { select(previous) }
    }

    /** «Ответить заново»: снова форма, прежний ответ выделен. */
    fun reanswer() {
        if (!answered || !widget.allowReanswer || sending) return
        render(false)
    }

    fun setPressed(value: Boolean) {
        pressed = value
        sync()
    }

    fun attach() {
        attached = true
    }

    /** Карточка ушла со слайдом: пауза снимается без [onHold], поздний ответ всё равно пишется в ленту. */
    fun detach() {
        attached = false
        pressed = false
        paused = false
    }

    private fun previousIds(): Set<String> = answer?.optionIds.orEmpty().toSet()

    private fun select(ids: Set<String>) {
        selection.clear()
        selection.addAll(widget.options.map { it.id }.filter { it in ids })
        changed()
    }

    private fun send(params: Map<String, Any>, sent: StoryWidget.Answer, onFailure: () -> Unit) {
        if (sending) return
        sending = true
        error = false
        val token = ++request
        changed()
        sync()
        val callback: (StoryWidgetResult) -> Unit = { result -> post { finish(token, sent, result, onFailure) } }
        try {
            transport.answer(storyId, slideId, widget.id, params, callback)
        } catch (throwable: Throwable) {
            callback(StoryWidgetResult.Failure(StoriesLoader.ERROR_CODE, throwable.message))
        }
    }

    private fun finish(token: Int, sent: StoryWidget.Answer, result: StoryWidgetResult, onFailure: () -> Unit) {
        if (token != request || !sending) return
        sending = false
        when (result) {
            is StoryWidgetResult.Success -> accept(result.reply, result.reply.answer ?: sent, fresh = true)
            is StoryWidgetResult.Previous -> accept(result.reply, result.reply.answer ?: sent, fresh = false)
            is StoryWidgetResult.Failure -> if (attached) {
                error = true
                onFailure()
                changed()
            }
        }
        sync()
    }

    private fun accept(reply: StoryWidgetReply, saved: StoryWidget.Answer, fresh: Boolean) {
        answer = saved
        results = reply.results
        // The slide is built again from the same feed when it is shown again.
        widget.answer = saved
        widget.results = reply.results
        if (attached) render(true)
        onAnswer(reply.copy(answer = saved), fresh)
    }

    private fun render(answered: Boolean) {
        this.answered = answered
        error = false
        renderCount++
        selection.clear()
        if (!answered) selection.addAll(widget.options.map { it.id }.filter { it in previousIds() })
        changed()
    }

    private fun sync() {
        val hold = pressed || sending
        if (hold == paused) return
        paused = hold
        if (attached) onHold(hold)
    }

    private fun changed() {
        onChange?.invoke()
    }
}

/**
 * Рендер вида виджета ([StoryWidget.widgetType]): форма и отвеченное состояние — строки карточки под вопросом. Отправку,
 * ошибку, «Ответить заново» и паузу слайда берёт на себя карточка ([StoryWidgetView]).
 */
internal interface StoryWidgetRenderer {
    /** Элемент достаточно полный, чтобы его рисовать; иначе виджета нет. */
    fun accepts(widget: StoryWidget): Boolean = true

    fun form(card: StoryWidgetView): List<View>

    fun answered(card: StoryWidgetView): List<View>
}

/** Реестр рендеров по `widget_type`, как `registry.ts` веб-SDK. Виды добавляют подзадачи DEV-4877. */
internal object StoryWidgetRenderers {

    private val renderers: Map<String, StoryWidgetRenderer> = mapOf("vote" to StoryVoteRenderer)

    /** Рендер виджета; незнакомый вид или неполный элемент — `null`: SDK может быть старше ленты. */
    fun of(widget: StoryWidget?): StoryWidgetRenderer? {
        if (widget == null || widget.id.isEmpty()) return null
        return renderers[widget.widgetType]?.takeIf { it.accepts(widget) }
    }
}

/**
 * Голосование `vote` (DEV-4882): вопрос и от двух вариантов, ответ — тапом по варианту. Строки — как у мини-опроса с
 * выбором одного: буква, подпись; выбранный подсвечен. После ответа выбранный отмечен, при `show_results` — доли.
 */
internal object StoryVoteRenderer : StoryWidgetRenderer {

    override fun accepts(widget: StoryWidget): Boolean = widget.options.size >= 2

    override fun form(card: StoryWidgetView): List<View> = listOf(card.optionList(interactive = true))

    override fun answered(card: StoryWidgetView): List<View> = listOf(card.optionList(interactive = false))
}

/**
 * Карточка виджета на холсте — вид карточки опроса ([StoryPollView]): матовая подложка, вопрос, строки рендера,
 * «Ответить заново» при `allow_reanswer`, ошибка отправки. Касание, начатое на карточке, слайду не достаётся; пока
 * палец на карточке, слайд стоит.
 */
@SuppressLint("ViewConstructor")
internal class StoryWidgetView(
    base: Context,
    val controller: StoryWidgetController,
    private val renderer: StoryWidgetRenderer
) : FrameLayout(PollUi.lightContext(base)) {

    private val scroll = ScrollView(context)
    private val content = LinearLayout(context)
    private val error = TextView(context)
    private val options = ArrayList<Pair<String, PollOptionRow>>()
    private var reanswer: TextView? = null
    private var builtFor = -1
    private val primary = PollUi.color(context, R.color.personalization_text_primary)

    init {
        background = PollUi.rounded(PollStyle.CARD, PersonalizationTheme.radius(context, R.dimen.personalization_radius_xl6), PollStyle.CARD_BORDER, PollUi.dp(this, PollStyle.BORDER_DP))
        scroll.overScrollMode = View.OVER_SCROLL_NEVER
        content.orientation = LinearLayout.VERTICAL
        val padding = space(R.dimen.personalization_spacing_xl2)
        content.setPadding(padding, padding, padding, padding)
        scroll.addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        PollUi.style(error, R.dimen.personalization_font_size_xs, R.dimen.personalization_line_height_xs, PollWeight.REGULAR, PollStyle.ERROR)
        ViewCompat.setAccessibilityLiveRegion(error, ViewCompat.ACCESSIBILITY_LIVE_REGION_POLITE)
        controller.onChange = ::update
        update()
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                controller.setPressed(true)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> controller.setPressed(false)
        }
        super.dispatchTouchEvent(event)
        return true
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean = true

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        controller.attach()
    }

    override fun onDetachedFromWindow() {
        controller.detach()
        super.onDetachedFromWindow()
    }

    /** Строки вариантов: в форме — кнопки, в ответе — с отметкой ответа и долями при `show_results`. */
    fun optionList(interactive: Boolean): View {
        val list = LinearLayout(context)
        list.orientation = LinearLayout.VERTICAL
        val widget = controller.widget
        val chosen = controller.answer?.optionIds.orEmpty()
        val results = if (widget.showResults) controller.results else null
        val gap = space(R.dimen.personalization_spacing_md)
        widget.options.forEachIndexed { index, option ->
            val row = PollOptionRow(context, PollUi.letter(index), result = !interactive)
            row.label.text = option.label
            if (interactive) {
                row.setOnClickListener { controller.choose(option.id) }
                PollUi.buttonRole(row)
                options += option.id to row
            } else {
                row.selectedState = option.id in chosen
                if (results != null) row.showPercent(results.percentOf(option.id))
            }
            list.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                if (index > 0) topMargin = gap
            })
        }
        return list
    }

    /** Строки вариантов карточки (для тестов и TalkBack): форма и ответ. */
    val rows: List<PollOptionRow>
        get() = content.allChildren().filterIsInstance<PollOptionRow>()

    /** Видна ли ошибка отправки. */
    val errorShown: Boolean get() = error.visibility == View.VISIBLE

    /** Ссылка «Ответить заново»; нет — `null`. */
    val reanswerLink: TextView? get() = reanswer

    private fun update() {
        if (builtFor != controller.renderCount) rebuild()
        refresh()
    }

    private fun rebuild() {
        builtFor = controller.renderCount
        content.removeAllViews()
        options.clear()
        reanswer = null
        val widget = controller.widget
        widget.question?.let { question ->
            add(text(question, R.dimen.personalization_font_size_lg, R.dimen.personalization_line_height_base, PollWeight.SEMIBOLD))
        }
        val gap = space(if (widget.question != null) R.dimen.personalization_spacing_xl else R.dimen.personalization_spacing_lg)
        (if (controller.answered) renderer.answered(this) else renderer.form(this)).forEach { add(it, top = gap) }
        if (controller.answered && widget.allowReanswer) {
            val link = text(controller.texts.reanswer, R.dimen.personalization_font_size_xs, R.dimen.personalization_line_height_xs, PollWeight.SEMIBOLD)
            link.paintFlags = link.paintFlags or Paint.UNDERLINE_TEXT_FLAG
            val vertical = space(R.dimen.personalization_spacing_sm)
            link.setPadding(0, vertical, space(R.dimen.personalization_spacing_md), vertical)
            link.setOnClickListener { controller.reanswer() }
            PollUi.buttonRole(link)
            reanswer = link
            add(link, width = ViewGroup.LayoutParams.WRAP_CONTENT, top = space(R.dimen.personalization_spacing_md))
        }
        error.visibility = View.GONE
        error.text = ""
        add(error, top = space(R.dimen.personalization_spacing_lg))
    }

    private fun refresh() {
        val sending = controller.sending
        alpha = if (sending) PollStyle.SENDING_ALPHA else 1f
        if (!controller.answered) options.forEach { (id, row) ->
            row.selectedState = id in controller.selected
            row.isEnabled = !sending
        }
        reanswer?.isEnabled = !sending
        val show = controller.error
        if (show != errorShown) {
            error.visibility = if (show) View.VISIBLE else View.GONE
            error.text = if (show) controller.texts.error else ""
        }
    }

    private fun add(view: View, width: Int = ViewGroup.LayoutParams.MATCH_PARENT, top: Int = 0) {
        val params = LinearLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT)
        if (content.childCount > 0) params.topMargin = top
        content.addView(view, params)
    }

    private fun text(value: CharSequence, @DimenRes size: Int, @DimenRes lineHeight: Int, weight: PollWeight): TextView =
        TextView(context).apply {
            text = value
            PollUi.style(this, size, lineHeight, weight, primary)
        }

    private fun space(@DimenRes token: Int): Int = resources.getDimensionPixelSize(token)

    private fun View.allChildren(): List<View> =
        if (this !is ViewGroup) listOf(this) else listOf(this) + (0 until childCount).flatMap { getChildAt(it).allChildren() }
}

/**
 * Переход после ответа виджету (`navigation.ts` веб-SDK): слайд, задержка и пропущенные слайды прогресса.
 */
internal object StoryWidgetNavigation {

    /** Пауза перед переходом: зритель видит выбор, а при долях — и их, мс. */
    const val GOTO_DELAY_MS = 400L
    const val GOTO_RESULTS_DELAY_MS = 1_500L

    /** Слайд после ответа: из ответа сервера, без него — первый выбранный вариант с переходом; нет — `null`. */
    fun gotoSlideOf(widget: StoryWidget, reply: StoryWidgetReply): String? {
        reply.gotoSlideId?.let { return it }
        val ids = reply.answer?.optionIds.orEmpty()
        return widget.options.firstOrNull { it.id in ids && it.gotoSlideId != null }?.gotoSlideId
    }

    /** Задержка перехода: при показанных долях дольше. */
    fun delayOf(widget: StoryWidget, reply: StoryWidgetReply): Long =
        if (widget.showResults && reply.results != null) GOTO_RESULTS_DELAY_MS else GOTO_DELAY_MS
}
