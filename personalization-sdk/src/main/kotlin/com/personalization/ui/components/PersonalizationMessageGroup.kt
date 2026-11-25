package com.personalization.ui.components

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import androidx.core.view.isVisible
import com.personalization.R
import com.personalization.ui.PersonalizationTheme

/**
 * Группа сообщений: о чём они, когда последнее и сколько не прочитано.
 *
 * Источник: Figma Mobile SDK UI Kit, фрейм Card/Messages/Message group (688:7997). Подложка
 * Background/Card с радиусом Card, рамка 1 Line/Generic Subtle, тень Elevation 1, поля и зазор 12.
 * Аватар SM, заголовок 16/20 Emphasized, текст 14/20 Text/Secondary; справа время 12/16 Text/Hint
 * и внизу бейдж SM Info с числом непрочитанных. Для экранного чтеца группа — один элемент.
 */
class PersonalizationMessageGroup @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    /** Аватар: инициалы, подложку и картинку задаёт хост. */
    val avatar = PersonalizationAvatar(context)

    private val titleView = PersonalizationTextView(context)
    private val detailsView = PersonalizationTextView(context)
    private val timeView = PersonalizationTextView(context)
    private val badge = PersonalizationBadge(context)

    /** Подложка аватара — то же, что `avatar.avatarView`. */
    var avatarView: PersonalizationAvatar.AvatarView
        get() = avatar.avatarView
        set(value) {
            avatar.avatarView = value
        }

    var title: CharSequence? = null
        set(value) {
            field = value
            titleView.text = value
            describe()
        }

    /** Текст под заголовком. `null` — без него. */
    var details: CharSequence? = null
        set(value) {
            field = value
            detailsView.text = value
            detailsView.isVisible = !value.isNullOrEmpty()
            describe()
        }

    /** Время последнего сообщения, готовой строкой. */
    var time: CharSequence? = null
        set(value) {
            field = value
            timeView.text = value
            describe()
        }

    /** Не прочитано сообщений; 0 — без бейджа, больше 99 — «99+». */
    var unreadCount: Int = 0
        set(value) {
            field = value
            badge.text = if (value > MAX_COUNT) "$MAX_COUNT+" else value.toString()
            badge.isVisible = value > 0
            describe()
        }

    /** Нажатие на группу. */
    var onClick: (() -> Unit)? = null
        set(value) {
            field = value
            if (value == null) setOnClickListener(null) else setOnClickListener { onClick?.invoke() }
            isClickable = value != null
        }

    init {
        orientation = HORIZONTAL
        val gap = kitDimen(R.dimen.personalization_spacing_lg)
        setPadding(gap, gap, gap, gap)
        background = kitRounded(context, R.color.personalization_background_card, R.dimen.personalization_radius_card)
        foreground = GradientDrawable().apply {
            cornerRadius = PersonalizationTheme.radius(context, R.dimen.personalization_radius_card)
            setStroke(kitDp(1), kitColor(R.color.personalization_line_generic_subtle))
        }
        elevation = resources.getDimension(R.dimen.personalization_elevation_e1)

        avatar.size = PersonalizationAvatar.Size.SM
        addView(avatar, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))

        titleView.kitText(16, 20, emphasized = true)
        titleView.kitTextColor(R.color.personalization_text_primary)
        detailsView.kitText(14, 20)
        detailsView.kitTextColor(R.color.personalization_text_secondary)
        detailsView.isVisible = false
        addView(LinearLayout(context).apply {
            orientation = VERTICAL
            // Время и бейдж друг под другом при крупном шрифте выше одной строки заголовка.
            minimumHeight = sp(TIME_LINE_SP) + sp(BADGE_LINE_SP) + kitDimen(R.dimen.personalization_spacing_sm)
            addView(titleView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            addView(detailsView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = gap })

        timeView.kitText(12, 16)
        timeView.kitTextColor(R.color.personalization_text_hint)
        badge.size = PersonalizationBadge.Size.SM
        badge.badgeView = PersonalizationBadge.BadgeView.INFO
        badge.isVisible = false
        addView(LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.END
            addView(timeView, wrap())
            addView(View(context), LayoutParams(0, 0, 1f))
            addView(badge, wrap())
        }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT).apply { marginStart = gap })

        listOf(avatar, titleView, detailsView, timeView, badge).forEach {
            it.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
        describe()
    }

    override fun getAccessibilityClassName(): CharSequence =
        if (isClickable) Button::class.java.name else super.getAccessibilityClassName()

    /** Группа читается целиком, с числом непрочитанных. */
    private fun describe() {
        val unread = if (unreadCount > 0) resources.getString(R.string.personalization_ui_unread, unreadCount) else null
        contentDescription = listOfNotNull(title, details, time, unread).filter { it.isNotEmpty() }.joinToString(", ")
    }

    private fun sp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value.toFloat(), resources.displayMetrics).toInt()

    private fun wrap() = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)

    private companion object {
        const val MAX_COUNT = 99
        const val TIME_LINE_SP = 16
        const val BADGE_LINE_SP = 16
    }
}
