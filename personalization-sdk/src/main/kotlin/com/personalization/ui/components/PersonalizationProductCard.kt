package com.personalization.ui.components

import android.content.Context
import android.graphics.Paint
import android.text.TextUtils
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Space
import androidx.core.view.isVisible
import androidx.core.widget.TextViewCompat
import com.personalization.ui.PersonalizationTheme
import com.personalization.R

/**
 * Карточка товара.
 *
 * Источник: Figma Mobile SDK UI Kit, секция Card, фрейм Product (126:2263):
 * Carousel — колонка 220, Grid — колонка 161 с картинкой во всю ширину, List — строка
 * с картинкой шириной 120 и ценой с кнопкой внизу справа. Пропорция картинки —
 * [imageAspect]: на странице ProductCard (88:69) карточка нарисована с 4:3, 1:1 и 3:4,
 * и её высота идёт за картинкой.
 * У трёх типов разная типографика названия, цены и старой цены, поэтому она задана
 * в таблице. Старая цена карусели — 16/24 по страницам ProductCard и Product Carousel;
 * мастер-компонент Product там же даёт 14/20 — расхождение в макете, взяты страницы.
 *
 * Собрана из готовых блоков: [PersonalizationProductImage], [PersonalizationRating],
 * [PersonalizationBadge] (скидка, вид danger), [PersonalizationButton], [PersonalizationHeartBadge].
 * Изображение хост грузит сам в `image.imageView`.
 *
 * Сердце «в избранном» есть только с [onFavoriteChange]: в правом верхнем углу картинки, отступ 4.
 * Скидка у колонок стоит там же и с сердцем уходит в левый нижний угол картинки, как в макете.
 */
class PersonalizationProductCard @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    enum class Type(
        val nameFontRes: Int,
        val nameLineHeightRes: Int,
        val nameLetterSpacingPx: Float,
        val priceFontRes: Int,
        val priceLineHeightRes: Int,
        val oldPriceFontRes: Int,
        val oldPriceLineHeightRes: Int,
        val oldPriceLetterSpacingPx: Float
    ) {
        CAROUSEL(
            R.dimen.personalization_font_size_base, R.dimen.personalization_line_height_base, 0f,
            R.dimen.personalization_font_size_xl, R.dimen.personalization_line_height_xl,
            R.dimen.personalization_font_size_base, R.dimen.personalization_line_height_base, 0f
        ),
        GRID(
            R.dimen.personalization_font_size_base, R.dimen.personalization_line_height_base, 0f,
            R.dimen.personalization_font_size_lg, R.dimen.personalization_line_height_lg,
            R.dimen.personalization_font_size_sm, R.dimen.personalization_line_height_sm, 0.05f
        ),
        LIST(
            R.dimen.personalization_font_size_sm, R.dimen.personalization_line_height_sm, 0.05f,
            R.dimen.personalization_font_size_base, R.dimen.personalization_line_height_base,
            R.dimen.personalization_font_size_sm, R.dimen.personalization_line_height_sm, 0.05f
        )
    }

    /** Изображение: хост грузит картинку в `image.imageView`. */
    val image = PersonalizationProductImage(context)

    private val imageFrame = FrameLayout(context)
    private val imageBadge = PersonalizationBadge(context)
    private val heart = PersonalizationHeartBadge(context)
    private val brandView = PersonalizationTextView(context)
    private val nameView = PersonalizationTextView(context)
    private val rating = PersonalizationRating(context)
    private val priceView = PersonalizationTextView(context)
    private val priceBadge = PersonalizationBadge(context)
    private val oldPriceView = PersonalizationTextView(context)
    private val button = PersonalizationButton(context)

    /** Колонка справа от картинки у List: она не ниже картинки. У других типов — `null`. */
    private var listColumn: LinearLayout? = null

    var type: Type = Type.CAROUSEL
        set(value) {
            field = value
            rebuild()
        }

    /** Пропорция картинки; высота карточки идёт за ней. */
    var imageAspect: PersonalizationProductImage.Aspect
        get() = image.aspect
        set(value) {
            image.aspect = value
            listColumn?.minimumHeight = image.heightFor(dpToPx(LIST_IMAGE_DP))
        }

    var brand: CharSequence? = null
        set(value) {
            field = value
            brandView.text = value
            brandView.isVisible = !value.isNullOrEmpty()
        }

    var name: CharSequence?
        get() = nameView.text
        set(value) {
            nameView.text = value
        }

    /**
     * Сколько строк резервировать под название (1 или 2). Карусель и плитка собраны на
     * RecyclerView, который не выравнивает высоту соседей по ряду, поэтому списки кита
     * резервируют две строки — цена и кнопка у соседних карточек остаются на одной линии,
     * даже когда одно название ушло на вторую строку. Одиночная карточка держит одну.
     * В макете такой случай не нарисован: там названия в одну строку.
     */
    var nameMinLines: Int = 1
        set(value) {
            field = value.coerceIn(1, NAME_MAX_LINES)
            nameView.minLines = field
        }

    var price: CharSequence?
        get() = priceView.text
        set(value) {
            priceView.text = value
        }

    /** Старая цена, зачёркнутая. `null` — не показывать. */
    var oldPrice: CharSequence? = null
        set(value) {
            field = value
            oldPriceView.text = value
            oldPriceView.isVisible = !value.isNullOrEmpty()
        }

    /** Скидка, например «-15%». `null` — без бейджа. */
    var discount: CharSequence? = null
        set(value) {
            field = value
            imageBadge.text = value
            priceBadge.text = value
            applyBadgeVisibility()
        }

    /** Подпись кнопки. `null` — без кнопки. */
    var actionText: CharSequence? = null
        set(value) {
            field = value
            button.text = value
            button.isVisible = !value.isNullOrEmpty()
        }

    var onAction: (() -> Unit)? = null

    /** В избранном ли товар; видно только с [onFavoriteChange]. */
    var isFavorite: Boolean
        get() = heart.isChecked
        set(value) {
            heart.isChecked = value
        }

    /** Нажатие на сердце: новое состояние, уже показанное. `null` — карточка без сердца. */
    var onFavoriteChange: ((Boolean) -> Unit)? = null
        set(value) {
            field = value
            heart.onChange = value
            heart.isVisible = value != null
            placeImageBadge()
        }

    /**
     * Высота самой высокой карточки списка при данной ширине: у колонок (карусель, плитка)
     * карточка тянется до неё, а цена с кнопкой уходят к низу — соседи по ряду ровные, даже когда
     * у одного старая цена перенеслась на свою строку. Задаёт адаптер кита; `null` — по содержимому.
     */
    internal var tallestFor: ((width: Int) -> Int)? = null

    /** Нажатие на карточку целиком (не на кнопку) — открыть товар. */
    var onClick: (() -> Unit)? = null
        set(value) {
            field = value
            isClickable = value != null
        }

    /**
     * @param value уже отформатированная оценка: в макете «4,7» с запятой;
     *   `null` — товар без оценки, ряд рейтинга прячется.
     */
    fun setRating(value: CharSequence?, reviews: Int) {
        rating.isVisible = value != null
        if (value != null) rating.set(value, reviews)
    }

    init {
        imageBadge.size = PersonalizationBadge.Size.SM
        imageBadge.badgeView = PersonalizationBadge.BadgeView.DANGER
        priceBadge.size = PersonalizationBadge.Size.SM
        priceBadge.badgeView = PersonalizationBadge.BadgeView.DANGER

        brandView.includeFontPadding = false
        brandView.setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.personalization_font_size_xs))
        TextViewCompat.setLineHeight(brandView, resources.getDimensionPixelSize(R.dimen.personalization_line_height_xs))
        brandView.setLetterSpacingCompat(0.05f / 12f)
        brandView.setTextColor(PersonalizationTheme.color(context, R.color.personalization_text_secondary))
        brandView.isVisible = false

        nameView.includeFontPadding = false
        nameView.maxLines = NAME_MAX_LINES
        nameView.ellipsize = TextUtils.TruncateAt.END
        nameView.setTextColor(PersonalizationTheme.color(context, R.color.personalization_text_primary))

        // Цены не ломаются посреди числа: не влезают рядом — старая цена уходит на свою строку.
        priceView.includeFontPadding = false
        priceView.maxLines = 1
        priceView.ellipsize = TextUtils.TruncateAt.END
        priceView.typeface = PersonalizationTheme.typeface(context, emphasized = true)
        priceView.setTextColor(PersonalizationTheme.color(context, R.color.personalization_text_primary))

        oldPriceView.includeFontPadding = false
        oldPriceView.maxLines = 1
        oldPriceView.ellipsize = TextUtils.TruncateAt.END
        oldPriceView.paintFlags = oldPriceView.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
        oldPriceView.setTextColor(PersonalizationTheme.color(context, R.color.personalization_text_hint))
        oldPriceView.isVisible = false

        button.size = PersonalizationButton.Size.MD
        button.buttonView = PersonalizationButton.ButtonView.PRIMARY
        button.isVisible = false
        button.setOnClickListener { onAction?.invoke() }
        setOnClickListener { onClick?.invoke() }
        isClickable = false

        imageFrame.addView(image, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        imageFrame.addView(imageBadge, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END))
        val heartInset = resources.getDimensionPixelSize(R.dimen.personalization_spacing_sm)
        heart.isVisible = false
        imageFrame.addView(
            heart,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END)
                .apply { topMargin = heartInset; marginEnd = heartInset }
        )

        rebuild()
    }

    private fun rebuild() {
        detachAll()
        removeAllViews()
        listColumn = null
        applyTypography()
        applyBadgeVisibility()
        if (type == Type.LIST) buildList() else buildColumn()
    }

    private fun applyTypography() {
        nameView.setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(type.nameFontRes))
        TextViewCompat.setLineHeight(nameView, resources.getDimensionPixelSize(type.nameLineHeightRes))
        nameView.setLetterSpacingCompat(
            if (type.nameLetterSpacingPx == 0f) 0f
            else type.nameLetterSpacingPx / pxToSp(resources.getDimension(type.nameFontRes))
        )
        priceView.setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(type.priceFontRes))
        TextViewCompat.setLineHeight(priceView, resources.getDimensionPixelSize(type.priceLineHeightRes))
        oldPriceView.setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(type.oldPriceFontRes))
        TextViewCompat.setLineHeight(oldPriceView, resources.getDimensionPixelSize(type.oldPriceLineHeightRes))
        oldPriceView.setLetterSpacingCompat(
            if (type.oldPriceLetterSpacingPx == 0f) 0f
            else type.oldPriceLetterSpacingPx / pxToSp(resources.getDimension(type.oldPriceFontRes))
        )
    }

    /** У колонок скидка лежит на картинке, у списка — рядом с ценой. */
    private fun applyBadgeVisibility() {
        val has = !discount.isNullOrEmpty()
        imageBadge.isVisible = has && type != Type.LIST
        priceBadge.isVisible = has && type == Type.LIST
    }

    /** Скидка на картинке: в правом верхнем углу, а с сердцем, которое стоит там, — в левом нижнем, отступ 4. */
    private fun placeImageBadge() {
        val heartShown = onFavoriteChange != null
        val inset = resources.getDimensionPixelSize(
            if (heartShown || type == Type.GRID) R.dimen.personalization_spacing_sm else R.dimen.personalization_spacing_md
        )
        val params = imageBadge.layoutParams as FrameLayout.LayoutParams
        params.gravity = if (heartShown) Gravity.BOTTOM or Gravity.START else Gravity.TOP or Gravity.END
        params.setMargins(0, 0, 0, 0)
        if (heartShown) {
            params.bottomMargin = inset
            params.marginStart = inset
        } else {
            params.topMargin = inset
            params.marginEnd = inset
        }
        imageBadge.layoutParams = params
    }

    /** Carousel и Grid: картинка, название, рейтинг, цена, кнопка — колонкой с шагом 8. */
    private fun buildColumn() {
        orientation = VERTICAL
        val gap = resources.getDimensionPixelSize(R.dimen.personalization_spacing_md)
        placeImageBadge()

        val imageWidth = if (type == Type.CAROUSEL) dpToPx(CAROUSEL_WIDTH_DP) else LayoutParams.MATCH_PARENT
        addView(imageFrame, LayoutParams(imageWidth, LayoutParams.WRAP_CONTENT))

        addView(nameBlock(gapBetween = R.dimen.personalization_spacing_xs), topMargin(gap))
        addView(rating, topMargin(gap))
        // Лишняя высота карточки (см. tallestFor) уходит сюда: цена с кнопкой прижаты к низу.
        // Space, а не View: пустая View в wrap_content-колонке раздувается на всё место.
        addView(Space(context), LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        addView(priceRow(), topMargin(gap))
        addView(button, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { setMargins(0, gap, 0, 0) })
    }

    /**
     * List: картинка шириной 120 слева, справа колонка — название с рейтингом сверху,
     * цена с кнопкой снизу (не влезают в строку — кнопка под ценой). Высота строки — большее из картинки и текста, как на iOS:
     * колонка тянется до картинки (цена с кнопкой уходят вниз), а низкая картинка 4:3
     * её не сжимает — картинка тогда стоит сверху.
     */
    private fun buildList() {
        orientation = HORIZONTAL
        val gap = resources.getDimensionPixelSize(R.dimen.personalization_spacing_lg)
        val side = dpToPx(LIST_IMAGE_DP)
        addView(imageFrame, LayoutParams(side, LayoutParams.WRAP_CONTENT))

        val top = LinearLayout(context).apply {
            orientation = VERTICAL
            addView(nameBlock(gapBetween = R.dimen.personalization_spacing_xs))
            addView(rating, topMargin(resources.getDimensionPixelSize(R.dimen.personalization_spacing_sm)))
        }
        // Вью переиспользуются между раскладками и приносят с собой прежние LayoutParams
        // (у кнопки из колонки — match_parent), поэтому параметры здесь задаются явно.
        val wrap = { LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT) }
        val md = resources.getDimensionPixelSize(R.dimen.personalization_spacing_md)
        // Цена, бейдж и кнопка в узкой колонке (360 dp, крупный шрифт) в строку не влезают:
        // тогда бейдж встаёт под цену, а кнопка — под блок цены в правый нижний угол.
        val priceLine = PersonalizationWrapRow(
            context,
            horizontalGap = md,
            verticalGap = resources.getDimensionPixelSize(R.dimen.personalization_spacing_sm),
            pinEnd = false
        ).apply {
            addView(priceView, wrap())
            addView(priceBadge, wrap())
        }
        val priceBlock = LinearLayout(context).apply {
            orientation = VERTICAL
            addView(priceLine, wrap())
            addView(oldPriceView, wrap())
        }
        val bottom = PersonalizationWrapRow(context, horizontalGap = md, verticalGap = md, pinEnd = true).apply {
            addView(priceBlock, wrap())
            addView(button, wrap())
        }
        // Колонка по содержимому, но не ниже картинки; лишнюю высоту забирает верх, и цена
        // с кнопкой прижимаются к низу. Пустая вью-распорка тут не годится: у колонки
        // wrap_content, и в режиме AT_MOST такая вью раздувается на всё доступное место.
        val column = LinearLayout(context).apply {
            orientation = VERTICAL
            minimumHeight = image.heightFor(side)
            addView(top, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, 1f))
            addView(bottom, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
        listColumn = column
        addView(column, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = gap })
    }

    private fun nameBlock(gapBetween: Int): LinearLayout =
        LinearLayout(context).apply {
            orientation = VERTICAL
            addView(brandView)
            addView(nameView, topMargin(resources.getDimensionPixelSize(gapBetween)))
        }

    /**
     * Цена и старая цена рядом, по линии текста. В колонку не влезают (длинные цены в плитке) —
     * старая цена встаёт мелкой строкой над ценой: цена и кнопка остаются на линии соседей.
     */
    private fun priceRow(): PersonalizationWrapRow =
        PersonalizationWrapRow(
            context,
            horizontalGap = resources.getDimensionPixelSize(R.dimen.personalization_spacing_md),
            verticalGap = 0,
            pinEnd = false,
            wrapAbove = true,
            alignBottom = true
        ).apply {
            addView(priceView, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
            addView(oldPriceView, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        val heightMode = MeasureSpec.getMode(heightMeasureSpec)
        if (type == Type.LIST || heightMode == MeasureSpec.EXACTLY) return
        var tallest = tallestFor?.invoke(measuredWidth) ?: return
        if (heightMode == MeasureSpec.AT_MOST) tallest = minOf(tallest, MeasureSpec.getSize(heightMeasureSpec))
        if (tallest <= measuredHeight) return
        super.onMeasure(
            MeasureSpec.makeMeasureSpec(measuredWidth, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(tallest, MeasureSpec.EXACTLY)
        )
    }

    private fun topMargin(px: Int): LayoutParams =
        LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = px }

    /** Снимает переиспользуемые вью с прежних родителей перед пересборкой. */
    private fun detachAll() {
        listOf(imageFrame, brandView, nameView, rating, priceView, priceBadge, oldPriceView, button)
            .forEach { (it.parent as? android.view.ViewGroup)?.removeView(it) }
    }

    private fun dpToPx(dp: Int): Int = (dp * resources.displayMetrics.density).toInt()
    private fun pxToSp(px: Float): Float = px / resources.displayMetrics.scaledDensity

    private companion object {
        const val NAME_MAX_LINES = 2
        const val CAROUSEL_WIDTH_DP = 220
        const val LIST_IMAGE_DP = 120
    }
}
