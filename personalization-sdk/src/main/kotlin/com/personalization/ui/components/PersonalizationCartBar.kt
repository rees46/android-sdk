package com.personalization.ui.components

import android.content.Context
import android.util.AttributeSet
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.view.isVisible
import com.personalization.R

/**
 * Плашка корзины: сумма и кнопка.
 *
 * Источник: Figma Mobile SDK UI Kit, фрейм Modal/Template/Shopping cart (665:13604) — та же плашка,
 * что [PersonalizationModalBar]: тёмная в обеих темах. Подпись 16/24 Text/Secondary, под ней сумма
 * 20/32 Emphasized и через 8 по линии текста прежняя сумма 16/24 Emphasized Text/Hint (не зачёркнута);
 * справа основная кнопка MD. Не влезает (экран 320, крупный шрифт) — кнопка под текстом, у его начала.
 */
class PersonalizationCartBar @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(StorySupport.darkContext(context), attrs, defStyleAttr) {

    private val captionView = PersonalizationTextView(getContext())
    private val totalView = PersonalizationTextView(getContext())
    private val oldTotalView = PersonalizationTextView(getContext())
    private val button = PersonalizationButton(getContext())

    /** Подпись над суммой. `null` — без неё. */
    var caption: CharSequence? = null
        set(value) {
            field = value
            captionView.text = value
            captionView.isVisible = !value.isNullOrEmpty()
        }

    var total: CharSequence?
        get() = totalView.text
        set(value) {
            totalView.text = value
        }

    /** Прежняя сумма. `null` — без неё. */
    var oldTotal: CharSequence? = null
        set(value) {
            field = value
            oldTotalView.text = value
            oldTotalView.isVisible = !value.isNullOrEmpty()
        }

    /** Подпись кнопки; видна только с [onAction]. */
    var actionText: CharSequence? = null
        set(value) {
            field = value
            button.text = value
            applyAction()
        }

    /** Нажатие на кнопку. `null` — без кнопки. */
    var onAction: (() -> Unit)? = null
        set(value) {
            field = value
            applyAction()
        }

    /** Активна ли кнопка: например, пока не выбран ни один товар, — нет. */
    var actionEnabled: Boolean
        get() = button.isEnabled
        set(value) {
            button.isEnabled = value
        }

    init {
        val horizontal = kitDimen(R.dimen.personalization_spacing_padding_modal)
        val vertical = kitDimen(R.dimen.personalization_spacing_xl)
        setPadding(horizontal, vertical, horizontal, vertical)
        kitBottomBar()

        captionView.kitText(16, 24)
        captionView.kitTextColor(R.color.personalization_text_secondary)
        captionView.isVisible = false
        totalView.kitText(20, 32, emphasized = true)
        totalView.kitTextColor(R.color.personalization_text_primary)
        oldTotalView.kitText(16, 24, emphasized = true)
        oldTotalView.kitTextColor(R.color.personalization_text_hint)
        oldTotalView.isVisible = false
        button.size = PersonalizationButton.Size.MD
        button.isVisible = false
        button.setOnClickListener { onAction?.invoke() }

        val gap = kitDimen(R.dimen.personalization_spacing_md)
        val texts = LinearLayout(getContext()).apply {
            orientation = LinearLayout.VERTICAL
            addView(captionView, wrap())
            addView(
                PersonalizationWrapRow(getContext(), horizontalGap = gap, verticalGap = 0, pinEnd = false, alignBottom = true, mirrored = true).apply {
                    addView(totalView, wrap())
                    addView(oldTotalView, wrap())
                },
                wrap()
            )
        }
        addView(
            PersonalizationWrapRow(
                getContext(),
                horizontalGap = kitDimen(R.dimen.personalization_spacing_gap_modal),
                verticalGap = gap,
                pinEnd = true,
                mirrored = true,
                wrapped = PersonalizationWrapRow.Wrapped.START
            ).apply {
                addView(texts, wrap())
                addView(button, wrap())
            },
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        )
    }

    private fun applyAction() {
        button.isVisible = onAction != null && !actionText.isNullOrEmpty()
    }

    private fun wrap() = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
}
