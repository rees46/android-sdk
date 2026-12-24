package com.personalization.ui.widgets

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.widget.ScrollView
import com.personalization.ui.components.PersonalizationReviewSection
import com.personalization.ui.components.PersonalizationStatus

/**
 * Товар, который ждёт отзыва, для экрана [PersonalizationNewReviewScreen]. [id] хост составляет сам (например, заказ
 * и товар: один товар из двух заказов — два отзыва) и получает его обратно в `submit` и `onSubmitted`.
 */
data class PersonalizationReviewItem @JvmOverloads constructor(
    val id: String,
    val name: CharSequence,
    val brand: CharSequence? = null,
    val imageUrl: String? = null
)

/**
 * Оставленный отзыв для списка [PersonalizationReviewsScreen]. Все тексты — готовые строки хоста: дату, время,
 * рекомендацию («I recommend this product») и статус модерации кит не форматирует и не переводит.
 *
 * - [id] — по нему экран убирает повторы между страницами.
 * - [rating] — от 0 до 5; [sections] — части с подписями (достоинства, недостатки, комментарий); [photos] — адреса.
 * - [statusText] — статус модерации словами, `null` — без него; [status] — цвет точки у него.
 */
data class PersonalizationReviewRecord @JvmOverloads constructor(
    val id: String,
    val name: CharSequence,
    val brand: CharSequence? = null,
    val imageUrl: String? = null,
    val rating: Float = 0f,
    val date: CharSequence? = null,
    val time: CharSequence? = null,
    val recommendation: CharSequence? = null,
    val sections: List<PersonalizationReviewSection> = emptyList(),
    val photos: List<String> = emptyList(),
    val statusText: CharSequence? = null,
    val status: PersonalizationStatus.Status = PersonalizationStatus.Status.INFO
)

/**
 * Страница отзывов: [reviews] — по порядку хоста; [hasMore] — есть ли следующая; [total] — сколько отзывов всего, для
 * «Showed 10 from 55» (`null` — без строки); [waitingCount] — сколько товаров ждут отзыва, экран берёт его из
 * страницы 1.
 */
data class PersonalizationReviewsPage @JvmOverloads constructor(
    val reviews: List<PersonalizationReviewRecord>,
    val hasMore: Boolean = false,
    val total: Int? = null,
    val waitingCount: Int = 0
)

/**
 * Введённый отзыв ([PersonalizationNewReviewScreen.submit]): [rating] — от 1 до 5; [recommended] — `null`, если
 * покупатель не выбрал; тексты — без пробелов по краям, пустой — пустая строка; [photos] — адреса, которые дал
 * `onAddPhotos` хоста, без него всегда пусто.
 */
data class PersonalizationReviewForm @JvmOverloads constructor(
    val rating: Int,
    val recommended: Boolean? = null,
    val advantages: String = "",
    val disadvantages: String = "",
    val comment: String = "",
    val photos: List<String> = emptyList()
)

/**
 * Ответ отправки отзыва хостом ([PersonalizationNewReviewScreen.submit]).
 *
 * - [Ok] — отправлен: тост `sentText`, `onSubmitted`, товар уходит из формы.
 * - [Error] — не отправлен: тост с [Error.message] (без него — `errorText` экрана), введённое остаётся.
 *   [Error.cause] — исключение, если обработчик его бросил.
 */
sealed class PersonalizationReviewSubmitResult {
    object Ok : PersonalizationReviewSubmitResult()
    data class Error @JvmOverloads constructor(
        val message: CharSequence? = null,
        val cause: Throwable? = null
    ) : PersonalizationReviewSubmitResult()
}

/** Прокрутка, которая сообщает, что её потянул покупатель: программная прокрутка [onDrag] не зовёт. */
internal class DragScrollView(context: Context) : ScrollView(context) {

    var onDrag: () -> Unit = {}

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        val dragged = super.onInterceptTouchEvent(event)
        if (dragged && event.actionMasked == MotionEvent.ACTION_MOVE) onDrag()
        return dragged
    }

    // Сюда движение приходит, только когда прокрутка его уже забрала: содержимое нажимается само.
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_MOVE) onDrag()
        return super.onTouchEvent(event)
    }
}
