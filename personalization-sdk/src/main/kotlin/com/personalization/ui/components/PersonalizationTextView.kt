package com.personalization.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.text.TextPaint
import android.widget.TextView
import androidx.appcompat.widget.AppCompatTextView

/**
 * Текст компонентов: каждая строка — ровно интерлиньяж, как в макете.
 *
 * Android добавляет интерлиньяж только между строками: однострочный текст 16/24 занимал бы 19,
 * двухстрочный 43 вместо 48. Недостающее делится поровну над текстом и под ним — по внутреннему
 * полю, а не по `padding`: свои поля вью остаются её полями.
 */
@SuppressLint("ViewConstructor")
internal class PersonalizationTextView(context: Context) : AppCompatTextView(context) {

    override fun getCompoundPaddingTop(): Int = super.getCompoundPaddingTop() + kitLeadingTop

    override fun getCompoundPaddingBottom(): Int = super.getCompoundPaddingBottom() + kitLeadingBottom
}

/**
 * На сколько интерлиньяж выше шрифта. Интерлиньяж ниже шрифта (20/20, 14/16) текст не ужимает:
 * буквы обрезались бы.
 */
private val TextView.kitLeading: Int
    get() {
        // Базовый конструктор может спросить поля раньше, чем создан Paint.
        val metrics: TextPaint? = paint
        return if (metrics == null) 0 else (lineHeight - metrics.getFontMetricsInt(null)).coerceAtLeast(0)
    }

/** Для публичных компонентов, которые сами — текст: родителя, невидимого хосту, у них быть не может. */
internal val TextView.kitLeadingTop: Int
    get() = kitLeading / 2

internal val TextView.kitLeadingBottom: Int
    get() = kitLeading - kitLeading / 2
