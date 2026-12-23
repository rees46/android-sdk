package com.personalization.ui.widgets

import android.annotation.SuppressLint
import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.personalization.R
import com.personalization.ui.components.PersonalizationButton
import com.personalization.ui.components.PersonalizationLoader
import com.personalization.ui.components.PersonalizationMessage
import com.personalization.ui.components.PersonalizationMessageDate
import com.personalization.ui.components.kitDimen
import com.personalization.ui.components.kitDp

/** Строка ленты сообщений; [gap] — отступ сверху в пикселях. */
internal sealed class FeedRow {
    abstract val key: String
    abstract val gap: Int

    data class Loading(override val gap: Int = 0) : FeedRow() {
        override val key get() = "top"
    }

    data class Retry(val text: CharSequence?, override val gap: Int = 0) : FeedRow() {
        override val key get() = "top"
    }

    data class Date(override val key: String, val text: CharSequence, override val gap: Int) : FeedRow()

    data class Message(val message: PersonalizationInboxMessage, val clickable: Boolean, override val gap: Int) : FeedRow() {
        override val key get() = "message:${message.id}"
    }
}

/**
 * Строки ленты: [messages] новые первыми переворачиваются, подряд идущие с одной датой — секция под подписью даты.
 * Дата или первая строка секции — [sectionGap] от прошлой, сообщение — [messageGap] от строки над ним.
 */
internal fun feedRows(
    messages: List<PersonalizationInboxMessage>,
    top: FeedRow?,
    messageGap: Int,
    sectionGap: Int,
    clicks: Boolean
): List<FeedRow> = buildList {
    top?.let(::add)
    var date: String? = null
    messages.asReversed().forEach { message ->
        val section = message.date.toString() != date
        var gap = messageGap
        if (section) {
            date = message.date.toString()
            val before = if (isEmpty()) 0 else sectionGap
            if (message.date.isBlank()) gap = before else add(FeedRow.Date("date:${message.id}", message.date, before))
        }
        add(FeedRow.Message(message, clicks && message.clickable, gap))
    }
}

/**
 * Лента сообщений: старые сверху, новые снизу. Строки создаются и переиспользуются по мере прокрутки.
 *
 * Прокрутка: пока видно самое новое сообщение, лента держится низа — и когда пришли новые, и когда экран стал ниже;
 * иначе верхнее видимое сообщение остаётся на своём месте, что бы ни добавилось сверху и снизу; его больше нет —
 * следующее видимое, нет ни одного — лента показывает самое новое.
 */
@SuppressLint("ViewConstructor")
internal class MessageFeedView(context: Context) : RecyclerView(context) {

    /** Что над самым старым сообщением: ничего, загрузчик следующей страницы или Retry после её сбоя. */
    enum class Top { NONE, LOADER, RETRY }

    /** Верх ленты на экране или рядом: пора загружать старые. Зовётся не из раскладки и не из прокрутки. */
    var onTop: () -> Unit = {}
    var onRetry: () -> Unit = {}

    var onMessageClick: ((PersonalizationInboxMessage) -> Unit)? = null
        set(value) {
            val changed = (field == null) != (value == null)
            field = value
            if (changed) update(toEnd = false)
        }

    var retryText: CharSequence? = null
        set(value) {
            field = value
            update(toEnd = false)
        }

    private val layout = LinearLayoutManager(context)
    private val rows = RowsAdapter()
    private var messages: List<PersonalizationInboxMessage> = emptyList()
    private var top = Top.NONE

    // Видно самое новое: лента держится низа. До первой прокрутки — тоже: лента открывается с конца.
    private var atEnd = true
    private var checking = false

    init {
        val padding = kitDimen(R.dimen.personalization_spacing_xl)
        setPadding(0, padding, 0, padding)
        clipToPadding = false
        // Тени сообщений выходят за строки.
        clipChildren = false
        // Добавленное сразу на месте: анимация вставки двигала бы видимое.
        itemAnimator = null
        layoutManager = layout
        adapter = rows
    }

    /** Строки как сейчас, сверху вниз. */
    internal val feedRows: List<FeedRow> get() = rows.rows

    /** Показать [messages] (новые первыми); [toEnd] — с самого нового, иначе прокрутка остаётся на месте. */
    fun show(messages: List<PersonalizationInboxMessage>, top: Top, toEnd: Boolean) {
        if (messages.isEmpty()) atEnd = true
        this.messages = messages
        this.top = top
        update(toEnd)
    }

    private fun update(toEnd: Boolean) {
        val next = feedRows(
            messages = messages,
            top = when (top) {
                Top.NONE -> null
                Top.LOADER -> FeedRow.Loading()
                Top.RETRY -> FeedRow.Retry(retryText)
            },
            messageGap = kitDimen(R.dimen.personalization_spacing_md),
            sectionGap = kitDimen(R.dimen.personalization_spacing_xl),
            clicks = onMessageClick != null
        )
        if (toEnd) atEnd = true
        if (next == rows.rows) {
            if (toEnd) requestLayout()
            return
        }
        val visible = if (atEnd) emptyList() else visibleMessages()
        rows.set(next)
        if (next.isEmpty()) return
        if (atEnd) {
            layout.scrollToPosition(next.lastIndex)
            return
        }
        // Своё место прокрутки: сам список держался бы верхней строки, а это загрузчик — всё новое встало бы под ним.
        if (visible.isEmpty()) return
        visible.forEach { (key, top) ->
            val position = next.indexOfFirst { it.key == key }
            if (position >= 0) {
                layout.scrollToPositionWithOffset(position, top - next[position].gap - paddingTop)
                return
            }
        }
        atEnd = true
        layout.scrollToPosition(next.lastIndex)
    }

    /** Видимые сообщения сверху вниз и где на экране верх каждого, без отступа строки. */
    private fun visibleMessages(): List<Pair<String, Int>> = (0 until childCount).mapNotNull { index ->
        val view = getChildAt(index)
        val row = (getChildViewHolder(view) as? RowHolder)?.row as? FeedRow.Message
        if (row == null || view.bottom <= 0 || view.top >= height) null else row.key to view.top + row.gap
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        // Самое новое выше экрана — видно его конец, а не начало; здесь, а не после кадра, чтобы лента не дёргалась.
        if (atEnd && canScrollVertically(1)) scrollBy(0, computeVerticalScrollRange() + height)
        checkTop()
    }

    override fun onScrolled(dx: Int, dy: Int) {
        super.onScrolled(dx, dy)
        // Ноль — раскладка, а не прокрутка: она места покупателя не меняет.
        if (dy == 0) return
        atEnd = !canScrollVertically(1)
        checkTop()
    }

    /** Проверить, не виден ли верх ленты, — следующим сообщением очереди: из раскладки и прокрутки список менять нельзя. */
    fun checkTop() {
        if (checking) return
        checking = true
        post {
            checking = false
            // Раскладка впереди: что видно, ещё неизвестно; она проверит сама.
            if (isLayoutRequested || hasPendingAdapterUpdates()) return@post
            val first = layout.findFirstVisibleItemPosition()
            if (first != NO_POSITION && first <= PREFETCH_ROWS) onTop()
        }
    }

    private class RowHolder(view: FrameLayout) : ViewHolder(view) {
        var row: FeedRow? = null
    }

    private inner class RowsAdapter : Adapter<RowHolder>() {

        var rows: List<FeedRow> = emptyList()
            private set

        fun set(next: List<FeedRow>) {
            val previous = rows
            rows = next
            DiffUtil.calculateDiff(object : DiffUtil.Callback() {
                override fun getOldListSize() = previous.size
                override fun getNewListSize() = next.size
                override fun areItemsTheSame(old: Int, new: Int) =
                    previous[old].key == next[new].key && previous[old].javaClass == next[new].javaClass

                override fun areContentsTheSame(old: Int, new: Int) = previous[old] == next[new]
            }, false).dispatchUpdatesTo(this)
        }

        override fun getItemCount() = rows.size

        override fun getItemViewType(position: Int) = when (rows[position]) {
            is FeedRow.Loading -> TYPE_LOADER
            is FeedRow.Retry -> TYPE_RETRY
            is FeedRow.Date -> TYPE_DATE
            is FeedRow.Message -> TYPE_MESSAGE
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RowHolder {
            val row = FrameLayout(context)
            // Обрезала бы тень сообщения.
            row.clipChildren = false
            row.clipToPadding = false
            row.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            val side = kitDimen(R.dimen.personalization_spacing_xl)
            when (viewType) {
                TYPE_LOADER -> row.addView(PersonalizationLoader(context), wrap(Gravity.CENTER))
                TYPE_RETRY -> row.addView(PersonalizationButton(context).apply {
                    size = PersonalizationButton.Size.MD
                    buttonView = PersonalizationButton.ButtonView.SECONDARY
                    iconStart = R.drawable.personalization_ic_arrow_rotate_cw
                    setOnClickListener { onRetry() }
                }, wrap(Gravity.CENTER))
                TYPE_DATE -> row.addView(
                    PersonalizationMessageDate(context),
                    FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                        marginStart = side
                        marginEnd = side
                    }
                )
                // Хвост 8 — в поле слева: само облачко на 16; справа столько же сверх поля, чтобы его ширина считалась
                // от места между полями.
                TYPE_MESSAGE -> row.addView(PersonalizationMessage(context), wrap(Gravity.START).apply {
                    marginStart = side - kitDp(TAIL_DP)
                    marginEnd = side + kitDp(TAIL_DP)
                })
            }
            // Загрузчик и Retry одной высоты: смена одного другим ничего не двигает.
            if (viewType == TYPE_LOADER || viewType == TYPE_RETRY) row.minimumHeight = kitDp(TOP_ROW_DP)
            return RowHolder(row)
        }

        override fun onBindViewHolder(holder: RowHolder, position: Int) {
            val row = rows[position]
            holder.row = row
            holder.itemView.setPadding(0, row.gap, 0, 0)
            val view: View = (holder.itemView as FrameLayout).getChildAt(0)
            when (row) {
                is FeedRow.Loading -> Unit
                is FeedRow.Retry -> (view as PersonalizationButton).text = row.text
                is FeedRow.Date -> (view as PersonalizationMessageDate).text = row.text
                is FeedRow.Message -> (view as PersonalizationMessage).apply {
                    title = row.message.title
                    text = row.message.text
                    time = row.message.time
                    onClick = if (row.clickable) { { onMessageClick?.invoke(row.message) } } else null
                }
            }
        }

        private fun wrap(gravity: Int) =
            FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, gravity)
    }

    private companion object {
        const val TYPE_LOADER = 0
        const val TYPE_RETRY = 1
        const val TYPE_DATE = 2
        const val TYPE_MESSAGE = 3

        /** За сколько строк до верха загружать следующую страницу. */
        const val PREFETCH_ROWS = 3

        const val TOP_ROW_DP = 40

        /** Хвост сообщения снаружи облачка. */
        const val TAIL_DP = 8
    }
}
