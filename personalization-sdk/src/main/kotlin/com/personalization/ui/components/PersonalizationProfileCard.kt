package com.personalization.ui.components

import android.content.Context
import android.util.AttributeSet
import android.view.Gravity
import android.widget.LinearLayout
import androidx.core.view.isVisible
import com.personalization.R

/**
 * Покупатель в кабинете: аватар, имя и кнопка правки.
 *
 * Источник: Figma Mobile SDK UI Kit, фрейм Card/User profile (679:23856). Аватар LG, через 16 имя
 * 20/32 Emphasized и под ним строка 14/20 Text/Hint, справа ghost-кнопка MD с карандашом —
 * только с [onEdit]. Картинку хост грузит сам в `avatar.imageView`.
 */
class PersonalizationProfileCard @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    /** Аватар: инициалы и картинку задаёт хост. */
    val avatar = PersonalizationAvatar(context)

    private val nameView = PersonalizationTextView(context)
    private val detailsView = PersonalizationTextView(context)
    private val editButton = PersonalizationButton(context)

    var name: CharSequence?
        get() = nameView.text
        set(value) {
            nameView.text = value
        }

    /** Строка под именем, например телефон. `null` — без неё. */
    var details: CharSequence? = null
        set(value) {
            field = value
            detailsView.text = value
            detailsView.isVisible = !value.isNullOrEmpty()
        }

    /** Нажатие на карандаш. `null` — без него. */
    var onEdit: (() -> Unit)? = null
        set(value) {
            field = value
            editButton.isVisible = value != null
        }

    /** Подпись карандаша для чтеца экрана; по умолчанию «Edit» из строк кита. */
    var editLabel: CharSequence?
        get() = editButton.contentDescription
        set(value) {
            editButton.contentDescription = value
        }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val gap = kitDimen(R.dimen.personalization_spacing_xl)

        avatar.size = PersonalizationAvatar.Size.LG
        addView(avatar, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))

        nameView.kitText(20, 32, emphasized = true)
        nameView.kitTextColor(R.color.personalization_text_primary)
        detailsView.kitText(14, 20)
        detailsView.kitTextColor(R.color.personalization_text_hint)
        detailsView.isVisible = false
        addView(LinearLayout(context).apply {
            orientation = VERTICAL
            addView(nameView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            addView(detailsView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = gap })

        editButton.size = PersonalizationButton.Size.MD
        editButton.buttonView = PersonalizationButton.ButtonView.GHOST
        editButton.iconStart = R.drawable.personalization_ic_pen_paper
        editButton.contentDescription = resources.getString(R.string.personalization_ui_edit)
        editButton.isVisible = false
        editButton.setOnClickListener { onEdit?.invoke() }
        addView(editButton, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = gap })
    }
}
