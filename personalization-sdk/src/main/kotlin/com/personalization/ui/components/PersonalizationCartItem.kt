package com.personalization.ui.components

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.view.isVisible
import com.personalization.R

/**
 * Товар в корзине.
 *
 * Источник: Figma Mobile SDK UI Kit, фрейм Card/Shopping cart (657:12418). Сверху картинка 120 с
 * радиусом Button SM и чекбоксом в углу, справа цена 16/24 Emphasized со старой ценой 14/20
 * Text/Hint (в корзине она не зачёркнута) и название 14/20 до четырёх строк. Снизу сердце, корзина,
 * поле количества SM шириной 110 и вторичная кнопка SM; не влезают в строку (экран 320, крупный
 * шрифт) — поле с кнопкой уходят на вторую.
 *
 * Часть без своего колбэка не рисуется: чекбокс, сердце, корзина, кнопка. Поле количества есть
 * всегда, без [onQuantityChange] оно неактивно. Отмечен ли товар — [isSelected].
 * Изображение хост грузит сам в `image.imageView`.
 */
class PersonalizationCartItem @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    /** Изображение: хост грузит картинку в `image.imageView`. */
    val image = PersonalizationProductImage(context)

    private val imageFrame = FrameLayout(context)
    private val checkbox = PersonalizationCheckbox(context)
    private val checkboxPlate = FrameLayout(context)
    private val priceView = PersonalizationTextView(context)
    private val oldPriceView = PersonalizationTextView(context)
    private val nameView = PersonalizationTextView(context)
    private val heartButton = iconButton()
    private val removeButton = iconButton()
    private val quantityField = PersonalizationInputField(context)
    private val actionButton = PersonalizationButton(context)

    var price: CharSequence?
        get() = priceView.text
        set(value) {
            priceView.text = value
        }

    /** Старая цена. `null` — не показывать. */
    var oldPrice: CharSequence? = null
        set(value) {
            field = value
            oldPriceView.text = value
            oldPriceView.isVisible = !value.isNullOrEmpty()
        }

    var name: CharSequence? = null
        set(value) {
            field = value
            nameView.text = value
            checkbox.contentDescription = value
        }

    /** В избранном ли товар; видно только с [onFavoriteChange]. */
    var isFavorite: Boolean = false
        set(value) {
            field = value
            applyHeart()
        }

    var quantity: Int
        get() = quantityField.value
        set(value) {
            quantityField.value = value
        }

    var minQuantity: Int = 1
        set(value) {
            field = value
            quantityField.minValue = value
        }

    /** Наибольшее количество; `null` — без границы. */
    var maxQuantity: Int? = null
        set(value) {
            field = value
            quantityField.maxValue = value
        }

    /** Можно ли менять количество; без [onQuantityChange] — нет. */
    var quantityEnabled: Boolean = true
        set(value) {
            field = value
            applyQuantity()
        }

    /** Подпись кнопки; видна только с [onAction]. */
    var actionText: CharSequence? = null
        set(value) {
            field = value
            actionButton.text = value
            applyAction()
        }

    /** Пользователь отметил товар или снял отметку. `null` — без чекбокса. */
    var onSelectedChange: ((Boolean) -> Unit)? = null
        set(value) {
            field = value
            checkboxPlate.isVisible = value != null
        }

    /** Нажатие на сердце: новое состояние, уже показанное. `null` — без сердца. */
    var onFavoriteChange: ((Boolean) -> Unit)? = null
        set(value) {
            field = value
            heartButton.isVisible = value != null
        }

    /** Нажатие на корзину. `null` — без неё. */
    var onRemove: (() -> Unit)? = null
        set(value) {
            field = value
            removeButton.isVisible = value != null
        }

    /** Пользователь сменил количество; новое уже показано. */
    var onQuantityChange: ((Int) -> Unit)? = null
        set(value) {
            field = value
            applyQuantity()
        }

    /** Нажатие на кнопку. `null` — без кнопки. */
    var onAction: (() -> Unit)? = null
        set(value) {
            field = value
            applyAction()
        }

    /** Нажатие на картинку или название. */
    var onClick: (() -> Unit)? = null
        set(value) {
            field = value
            listOf(imageFrame, nameView).forEach { view ->
                if (value == null) view.setOnClickListener(null) else view.setOnClickListener { onClick?.invoke() }
                view.isClickable = value != null
            }
        }

    init {
        orientation = VERTICAL
        buildTop()
        buildBottom()
        applyHeart()
        applyQuantity()
        applyPlate()
    }

    private fun buildTop() {
        val side = kitDp(IMAGE_DP)
        image.kitClip(R.dimen.personalization_radius_button_sm)
        imageFrame.addView(image, FrameLayout.LayoutParams(side, side))

        checkbox.onCheckedChange = { state ->
            isSelected = state == PersonalizationCheckbox.CheckState.CHECKED
            onSelectedChange?.invoke(isSelected)
        }
        PersonalizationTouchTarget.install(checkbox)
        checkboxPlate.isVisible = false
        checkboxPlate.addView(checkbox)
        imageFrame.addView(
            checkboxPlate,
            FrameLayout.LayoutParams(kitDp(PLATE_DP), kitDp(PLATE_DP), Gravity.TOP or Gravity.START)
        )

        priceView.kitText(16, 24, emphasized = true)
        priceView.kitTextColor(R.color.personalization_text_primary)
        oldPriceView.kitText(14, 20)
        oldPriceView.kitTextColor(R.color.personalization_text_hint)
        oldPriceView.isVisible = false
        nameView.kitText(14, 20)
        nameView.kitTextColor(R.color.personalization_text_primary)
        nameView.maxLines = NAME_MAX_LINES
        nameView.ellipsize = TextUtils.TruncateAt.END

        val gap = kitDimen(R.dimen.personalization_spacing_sm)
        val column = LinearLayout(context).apply {
            orientation = VERTICAL
            minimumHeight = side
            addView(
                PersonalizationWrapRow(context, horizontalGap = gap, verticalGap = 0, pinEnd = false, alignBottom = true, mirrored = true).apply {
                    addView(priceView, wrap())
                    addView(oldPriceView, wrap())
                },
                LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            )
            // Название занимает всё, что осталось до низа картинки: по нему нажимают.
            addView(nameView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, 1f).apply { topMargin = gap })
        }
        addView(LinearLayout(context).apply {
            orientation = HORIZONTAL
            addView(imageFrame, LayoutParams(side, side))
            addView(column, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = kitDimen(R.dimen.personalization_spacing_lg)
            })
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    private fun buildBottom() {
        val md = kitDimen(R.dimen.personalization_spacing_md)
        heartButton.contentDescription = resources.getString(R.string.personalization_ui_favorite)
        heartButton.kitRole(CheckBox::class.java) {
            it.isCheckable = true
            it.isChecked = isFavorite
        }
        heartButton.setOnClickListener {
            isFavorite = !isFavorite
            onFavoriteChange?.invoke(isFavorite)
        }
        removeButton.iconStart = R.drawable.personalization_ic_trash_can_alt
        removeButton.iconColorRes = R.color.personalization_text_secondary
        removeButton.contentDescription = resources.getString(R.string.personalization_ui_remove)
        removeButton.setOnClickListener { onRemove?.invoke() }
        // Группа остаётся и пустой: количество стоит справа, есть ли слева кнопки или нет.
        val start = LinearLayout(context).apply {
            orientation = HORIZONTAL
            addView(heartButton, wrap().apply { marginEnd = md })
            addView(removeButton, wrap())
        }

        quantityField.size = PersonalizationInputField.Size.SM
        quantityField.type = PersonalizationInputField.Type.NUMBER
        quantityField.minValue = minQuantity
        quantityField.minimumWidth = fieldWidth()
        quantityField.onValueChange = { onQuantityChange?.invoke(it) }
        actionButton.size = PersonalizationButton.Size.SM
        actionButton.buttonView = PersonalizationButton.ButtonView.SECONDARY
        actionButton.isVisible = false
        actionButton.setOnClickListener { onAction?.invoke() }
        PersonalizationTouchTarget.install(actionButton)
        val end = PersonalizationWrapRow(
            context,
            horizontalGap = kitDimen(R.dimen.personalization_spacing_xl),
            verticalGap = md,
            pinEnd = false,
            mirrored = true,
            wrapped = PersonalizationWrapRow.Wrapped.END
        ).apply {
            addView(quantityField, wrap())
            addView(actionButton, wrap())
        }
        addView(
            PersonalizationWrapRow(
                context, horizontalGap = kitDimen(R.dimen.personalization_spacing_lg), verticalGap = md, pinEnd = true, mirrored = true
            ).apply {
                addView(start, wrap())
                addView(end, wrap())
            },
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = kitDimen(R.dimen.personalization_spacing_sm)
            }
        )
    }

    private fun iconButton() = PersonalizationButton(context).apply {
        size = PersonalizationButton.Size.SM
        buttonView = PersonalizationButton.ButtonView.GHOST
        isVisible = false
        PersonalizationTouchTarget.install(this)
    }

    /** 110: иконки с отступами — 72 — и число, которое растёт с системным шрифтом. */
    private fun fieldWidth(): Int =
        kitDp(FIELD_DP - FIELD_TEXT_DP) + (FIELD_TEXT_DP * resources.displayMetrics.scaledDensity).toInt()

    private fun applyHeart() {
        heartButton.iconStart =
            if (isFavorite) R.drawable.personalization_ic_heart_fill else R.drawable.personalization_ic_heart
        heartButton.iconColorRes =
            if (isFavorite) R.color.personalization_semantic_danger else R.color.personalization_text_secondary
    }

    private fun applyQuantity() {
        quantityField.isEnabled = quantityEnabled && onQuantityChange != null
    }

    private fun applyAction() {
        actionButton.isVisible = onAction != null && !actionText.isNullOrEmpty()
    }

    /** Отмечен ли товар: чекбокс в углу картинки. */
    override fun setSelected(selected: Boolean) {
        super.setSelected(selected)
        checkbox.checkState = if (selected) {
            PersonalizationCheckbox.CheckState.CHECKED
        } else {
            PersonalizationCheckbox.CheckState.UNCHECKED
        }
    }

    /** Отмечен товар, а не его кнопки: чтецу они «выбранными» не называются. */
    override fun dispatchSetSelected(selected: Boolean) = Unit

    override fun onRtlPropertiesChanged(layoutDirection: Int) {
        super.onRtlPropertiesChanged(layoutDirection)
        applyPlate()
    }

    /** Плашка чекбокса закрывает угол картинки; скруглён её угол внутрь картинки. */
    private fun applyPlate() {
        val radius = kitDimen(R.dimen.personalization_radius_md).toFloat()
        val inner = kitDimen(R.dimen.personalization_spacing_sm)
        val rtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
        checkboxPlate.setPaddingRelative(0, 0, inner, inner)
        checkboxPlate.background = GradientDrawable().apply {
            cornerRadii = if (rtl) {
                floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, radius, radius)
            } else {
                floatArrayOf(0f, 0f, 0f, 0f, radius, radius, 0f, 0f)
            }
            setColor(kitColor(R.color.personalization_brand_background))
        }
    }

    private fun wrap() = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)

    private companion object {
        const val IMAGE_DP = 120
        const val PLATE_DP = 24
        const val FIELD_DP = 110
        const val FIELD_TEXT_DP = 38
        const val NAME_MAX_LINES = 4
    }
}
