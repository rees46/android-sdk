package com.personalization.demo

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.appcompat.widget.AppCompatTextView
import androidx.compose.runtime.Composable
import com.personalization.R as SdkR
import com.personalization.ui.PersonalizationTheme
import com.personalization.ui.components.PersonalizationAlertBar
import com.personalization.ui.components.PersonalizationAvatar
import com.personalization.ui.components.PersonalizationBadge
import com.personalization.ui.components.PersonalizationButton
import com.personalization.ui.components.PersonalizationButtonGroup
import com.personalization.ui.components.PersonalizationCheckbox
import com.personalization.ui.components.PersonalizationCheckboxWithLabel
import com.personalization.ui.components.PersonalizationDrawer
import com.personalization.ui.components.PersonalizationDropdown
import com.personalization.ui.components.PersonalizationFieldLabel
import com.personalization.ui.components.PersonalizationFieldMessage
import com.personalization.ui.components.PersonalizationHeader
import com.personalization.ui.components.PersonalizationHeartBadge
import com.personalization.ui.components.PersonalizationInputField
import com.personalization.ui.components.PersonalizationMenuItem
import com.personalization.ui.components.PersonalizationMessageDate
import com.personalization.ui.components.PersonalizationModalBar
import com.personalization.ui.components.PersonalizationPageTitle
import com.personalization.ui.components.PersonalizationProgressBar
import com.personalization.ui.components.PersonalizationRadio
import com.personalization.ui.components.PersonalizationRadioGroup
import com.personalization.ui.components.PersonalizationRadioWithLabel
import com.personalization.ui.components.PersonalizationRating
import com.personalization.ui.components.PersonalizationRatingFull
import com.personalization.ui.components.PersonalizationReviewStars
import com.personalization.ui.components.PersonalizationSectionTitle
import com.personalization.ui.components.PersonalizationState
import com.personalization.ui.components.PersonalizationStatus
import com.personalization.ui.components.PersonalizationToggle

/** Exhibits of the base components for the "Components" tab, grouped the way [UiKitPane] groups the rest. */

@Composable
internal fun FieldExhibits() {
    Exhibit("Input Field — label, message, danger, disabled") { ctx ->
        ctx.column(
            ctx.field(PersonalizationInputField.Size.LG, PersonalizationInputField.Type.INPUT) {
                label = "Email"; placeholder = "name@company.com"; message = "We will send the receipt here"
            },
            ctx.field(PersonalizationInputField.Size.MD, PersonalizationInputField.Type.INPUT) {
                label = "Phone"; text = "+1 212"; message = "The number is too short"; danger = true
            },
            ctx.field(PersonalizationInputField.Size.SM, PersonalizationInputField.Type.INPUT) {
                label = "City"; text = "New York"; message = "Cannot be changed"; isEnabled = false
            }
        )
    }
    Exhibit("Input Field — search: empty, filled, danger, disabled") { ctx ->
        ctx.column(
            ctx.field(PersonalizationInputField.Size.MD, PersonalizationInputField.Type.SEARCH) { placeholder = "Search" },
            ctx.field(PersonalizationInputField.Size.MD, PersonalizationInputField.Type.SEARCH) { text = "Boots" },
            ctx.field(PersonalizationInputField.Size.MD, PersonalizationInputField.Type.SEARCH) { text = "Boots"; danger = true },
            ctx.field(PersonalizationInputField.Size.MD, PersonalizationInputField.Type.SEARCH) { text = "Boots"; isEnabled = false }
        )
    }
    Exhibit("Input Field — number LG / MD / SM, at the limit, disabled") { ctx ->
        ctx.column(
            ctx.number(PersonalizationInputField.Size.LG) { value = 2 },
            ctx.number(PersonalizationInputField.Size.MD) { value = 2 },
            ctx.number(PersonalizationInputField.Size.SM) { value = 1 },
            ctx.number(PersonalizationInputField.Size.MD) { value = 3; danger = true; message = "Only 2 left in stock" },
            ctx.number(PersonalizationInputField.Size.MD) { value = 2; isEnabled = false }
        )
    }
    Exhibit("Input Field — password: hidden, shown") { ctx ->
        ctx.column(
            ctx.field(PersonalizationInputField.Size.MD, PersonalizationInputField.Type.PASSWORD) { label = "Password"; text = "secret123" },
            ctx.field(PersonalizationInputField.Size.MD, PersonalizationInputField.Type.PASSWORD) {
                text = "secret123"; isPasswordRevealed = true
            }
        )
    }
    Exhibit("Input Field — select LG, filled, danger, disabled") { ctx ->
        ctx.column(
            ctx.field(PersonalizationInputField.Size.LG, PersonalizationInputField.Type.SELECT) { placeholder = "Choose" },
            ctx.field(PersonalizationInputField.Size.MD, PersonalizationInputField.Type.SELECT) { text = "Size 42" },
            ctx.field(PersonalizationInputField.Size.MD, PersonalizationInputField.Type.SELECT) { text = "Size 42"; danger = true },
            ctx.field(PersonalizationInputField.Size.SM, PersonalizationInputField.Type.SELECT) { text = "Size 42"; isEnabled = false }
        )
    }
    Exhibit("Field Label and Field Message — LG / MD / SM, default · danger · disabled") { ctx ->
        ctx.column(
            *PersonalizationFieldLabel.Size.values().map { size ->
                ctx.row(
                    *PersonalizationFieldLabel.State.values().map { state ->
                        ctx.column(
                            PersonalizationFieldLabel(ctx).apply { text = "Label"; this.size = size; this.state = state },
                            PersonalizationFieldMessage(ctx).apply { text = "Message"; this.size = size; this.state = state }
                        )
                    }.toTypedArray()
                )
            }.toTypedArray()
        )
    }
    Exhibit("Dropdown — opens under a select and under a button") { ctx ->
        val field = ctx.field(PersonalizationInputField.Size.MD, PersonalizationInputField.Type.SELECT) { text = "By date" }
        val fieldMenu = ctx.dropdown("By date", "By rating", "With photos", "Useful first")
        fieldMenu.onSelect = { field.text = it.title }
        field.onSelectClick = { fieldMenu.show(field) }
        val button = ctx.button("A long list", PersonalizationButton.Size.MD, PersonalizationButton.ButtonView.SECONDARY)
        val longMenu = ctx.dropdown(*(1..40).map { "Menu item $it" }.toTypedArray())
        button.setOnClickListener { longMenu.show(button) }
        ctx.column(field, ctx.row(button))
    }
    Exhibit("Dropdown — the menu itself: selected, plain, disabled") { ctx ->
        FrameLayout(ctx).apply {
            // Room for the Elevation 2 shadow, which the exhibit's bounds would otherwise cut square.
            setPadding(ctx.dp(12), ctx.dp(8), ctx.dp(12), ctx.dp(24))
            clipToPadding = false
            addView(
                ctx.dropdown("Menu item", "Menu item 2", "Menu item 3", "Disabled", disabled = "Disabled"),
                FrameLayout.LayoutParams(ctx.dp(173), ViewGroup.LayoutParams.WRAP_CONTENT)
            )
        }
    }
}

@Composable
internal fun ControlExhibits() {
    Exhibit("Toggle — MD and SM: on, off, disabled") { ctx ->
        ctx.column(
            *PersonalizationToggle.Size.values().map { size ->
                ctx.row(
                    ctx.toggle(size, checked = true), ctx.toggle(size, checked = false),
                    ctx.toggle(size, checked = true, enabled = false), ctx.toggle(size, checked = false, enabled = false)
                )
            }.toTypedArray()
        )
    }
    Exhibit("Radio — off, on, disabled") { ctx ->
        ctx.row(
            ctx.radio(checked = false), ctx.radio(checked = true),
            ctx.radio(checked = false, enabled = false), ctx.radio(checked = true, enabled = false)
        )
    }
    Exhibit("Radio with label — MD and SM, disabled; a group keeps one choice") { ctx ->
        ctx.column(
            ctx.row(
                ctx.radioLabel(PersonalizationRadioWithLabel.Size.MD, checked = true),
                ctx.radioLabel(PersonalizationRadioWithLabel.Size.MD, checked = true, enabled = false),
                ctx.radioLabel(PersonalizationRadioWithLabel.Size.SM, checked = true),
                ctx.radioLabel(PersonalizationRadioWithLabel.Size.SM, checked = false, enabled = false)
            ),
            PersonalizationRadioGroup(ctx).apply {
                items = listOf(
                    PersonalizationRadioGroup.Item("courier", "Courier"),
                    PersonalizationRadioGroup.Item("pickup", "Pickup point"),
                    PersonalizationRadioGroup.Item("post", "Post, not available", isEnabled = false)
                )
                selectedId = "courier"
            }
        )
    }
    Exhibit("Checkbox with label — MD and SM, disabled") { ctx ->
        ctx.row(
            ctx.checkboxLabel(PersonalizationCheckboxWithLabel.Size.MD),
            ctx.checkboxLabel(PersonalizationCheckboxWithLabel.Size.MD, enabled = false),
            ctx.checkboxLabel(PersonalizationCheckboxWithLabel.Size.SM),
            ctx.checkboxLabel(PersonalizationCheckboxWithLabel.Size.SM, checked = false, enabled = false)
        )
    }
    Exhibit("Button Group — text: primary and secondary, MD and SM") { ctx ->
        ctx.column(
            *PersonalizationButtonGroup.GroupView.values().map { view ->
                ctx.row(
                    ctx.textGroup(view, PersonalizationButtonGroup.Size.MD),
                    ctx.textGroup(view, PersonalizationButtonGroup.Size.SM)
                )
            }.toTypedArray()
        )
    }
    Exhibit("Button Group — icons, secondary") { ctx ->
        ctx.row(
            ctx.buttonGroup(PersonalizationButtonGroup.Size.MD).apply { groupView = PersonalizationButtonGroup.GroupView.SECONDARY },
            ctx.buttonGroup(PersonalizationButtonGroup.Size.SM).apply { groupView = PersonalizationButtonGroup.GroupView.SECONDARY }
        )
    }
}

@Composable
internal fun IndicatorExhibits() {
    Exhibit("Badge — primary, secondary, success, danger, warning, info; LG / MD / SM") { ctx ->
        val views = listOf(
            PersonalizationBadge.BadgeView.PRIMARY, PersonalizationBadge.BadgeView.SECONDARY,
            PersonalizationBadge.BadgeView.SUCCESS, PersonalizationBadge.BadgeView.DANGER,
            PersonalizationBadge.BadgeView.WARNING, PersonalizationBadge.BadgeView.INFO
        )
        ctx.column(
            *PersonalizationBadge.Size.values().map { size ->
                ctx.row(*views.map { ctx.badge("5", size, it) }.toTypedArray())
            }.toTypedArray()
        )
    }
    Exhibit("Heart Badge — a label, and a button that toggles") { ctx ->
        ctx.row(
            PersonalizationHeartBadge(ctx),
            PersonalizationHeartBadge(ctx).apply { isChecked = true },
            PersonalizationHeartBadge(ctx).apply { onChange = {} }
        )
    }
    Exhibit("Status — LG / MD / SM, and without a label") { ctx ->
        ctx.column(
            *PersonalizationStatus.Size.values().map { size ->
                ctx.hscroll(ctx.row(*PersonalizationStatus.Status.values().map { ctx.status(size, it) }.toTypedArray()))
            }.toTypedArray(),
            ctx.row(*PersonalizationStatus.Status.values().map { status ->
                ctx.status(PersonalizationStatus.Size.MD, status).apply { showLabel = false }
            }.toTypedArray())
        )
    }
    Exhibit("Avatar — LG / MD / SM, initials and image") { ctx ->
        ctx.column(
            ctx.row(*PersonalizationAvatar.Size.values().map { ctx.avatar(it, image = false) }.toTypedArray()),
            ctx.row(*PersonalizationAvatar.Size.values().map { ctx.avatar(it, image = true) }.toTypedArray())
        )
    }
    Exhibit("Rating — short and full, with reviews and without") { ctx ->
        ctx.column(
            ctx.row(
                PersonalizationRating(ctx).apply { set("4.7", 257) },
                PersonalizationRating(ctx).apply { set("0", 0) }
            ),
            PersonalizationRatingFull(ctx).apply { set(4.7f, "4.7", 257) },
            PersonalizationRatingFull(ctx).apply { set(0f, "0", 0) }
        )
    }
    Exhibit("Review Stars — LG / MD / SM, tap or drag the last ones") { ctx ->
        ctx.column(
            *PersonalizationReviewStars.Size.values().map { size ->
                ctx.row(PersonalizationReviewStars(ctx).apply { this.size = size; rating = 3f })
            }.toTypedArray(),
            ctx.row(PersonalizationReviewStars(ctx).apply {
                size = PersonalizationReviewStars.Size.LG
                rating = 4f
                onChange = {}
            })
        )
    }
    Exhibit("Progress Bar — 0, 35, 50 and 100 %") { ctx ->
        ctx.column(*listOf(0f, 0.35f, 0.5f, 1f).map { PersonalizationProgressBar(ctx).apply { value = it } }.toTypedArray())
    }
}

@Composable
internal fun NavigationExhibits() {
    Exhibit("Header — cart with a count, empty cart, title only") { ctx ->
        ctx.column(
            ctx.header { cartCount = 5 },
            ctx.header { cartCount = 0; showMenu = false },
            ctx.header { showMenu = false; showCart = false; showAccount = false }
        )
    }
    Exhibit("Page Title — with actions, with close, details") { ctx ->
        ctx.column(
            PersonalizationPageTitle(ctx).apply {
                text = "Subcategory"
                setActions(ctx.buttonGroup(PersonalizationButtonGroup.Size.MD))
            },
            PersonalizationPageTitle(ctx).apply { text = "Filters"; showBack = false; showClose = true },
            PersonalizationPageTitle(ctx).apply {
                variant = PersonalizationPageTitle.Variant.DETAILS
                text = "Title"
                description = "Description"
                avatar.initials = "AV"
                showClose = true
            }
        )
    }
    Exhibit("Section Title — with and without Show all") { ctx ->
        ctx.column(
            PersonalizationSectionTitle(ctx).apply { text = "New arrivals"; showAllText = "Show all" },
            PersonalizationSectionTitle(ctx).apply { text = "Description" }
        )
    }
    Exhibit("Menu Item — icon, badge, arrow") { ctx ->
        ctx.column(
            ctx.menuItem("Orders", SdkR.drawable.personalization_ic_bags, "2"),
            ctx.menuItem("Favorites", SdkR.drawable.personalization_ic_heart),
            ctx.menuItem("Messages", SdkR.drawable.personalization_ic_message_center, "33"),
            ctx.menuItem("Log out", SdkR.drawable.personalization_ic_log_out).apply { showArrow = false },
            ctx.menuItem("No icon", null)
        )
    }
    Exhibit("Drawer — categories; open Games to see the levels") { ctx ->
        PersonalizationDrawer(ctx).apply {
            title = "Catalog"
            items = DemoCategories.all
            activeId = "ps4"
        }.let { drawer ->
            // A full-screen menu in a list of exhibits: it is given a height, and scrolls instead of the list.
            OwnScrollFrame(ctx).apply {
                addView(drawer, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ctx.dp(420)))
            }
        }
    }
    Exhibit("Message Date") { ctx -> PersonalizationMessageDate(ctx).apply { text = "20 December 2026" } }
    Exhibit("State — success with an action, neutral without one") { ctx ->
        ctx.column(
            PersonalizationState(ctx).apply {
                icon = SdkR.drawable.personalization_ic_check_circle
                tone = PersonalizationState.Tone.SUCCESS
                title = "Order placed"
                message = "We will message you when it is on the way"
                actionText = "Continue shopping"
            },
            PersonalizationState(ctx).apply {
                icon = SdkR.drawable.personalization_ic_check_rosette
                title = "Nothing here yet"
            }
        )
    }
    Exhibit("Modal Bar — the cart total") { ctx ->
        // On the screen's own background: the bar is white in the light theme.
        FrameLayout(ctx).apply {
            setBackgroundColor(PersonalizationTheme.color(ctx, SdkR.color.personalization_background_generic))
            setPadding(0, ctx.dp(24), 0, 0)
            addView(ctx.cartBar())
        }
    }
    Exhibit("Alert Bar — dark in both themes") { ctx ->
        PersonalizationAlertBar(ctx).apply {
            text = "Keep at least one channel, otherwise we cannot tell you about the delivery"
        }
    }
}

// --- View factories -----------------------------------------------------------------------------

private fun Context.field(
    size: PersonalizationInputField.Size,
    type: PersonalizationInputField.Type,
    configure: PersonalizationInputField.() -> Unit
): PersonalizationInputField = PersonalizationInputField(this).apply {
    this.size = size
    this.type = type
    configure()
}

private fun Context.number(
    size: PersonalizationInputField.Size,
    configure: PersonalizationInputField.() -> Unit
): PersonalizationInputField = field(size, PersonalizationInputField.Type.NUMBER) {
    minValue = 1
    maxValue = 10
    configure()
}

private fun Context.dropdown(vararg titles: String, disabled: String? = null): PersonalizationDropdown =
    PersonalizationDropdown(this).apply {
        items = titles.map { PersonalizationDropdown.Item(it, it, isEnabled = it != disabled) }
        selectedId = titles.first()
    }

private fun Context.toggle(size: PersonalizationToggle.Size, checked: Boolean, enabled: Boolean = true) =
    PersonalizationToggle(this).apply {
        this.size = size
        isChecked = checked
        isEnabled = enabled
        contentDescription = "Toggle"
    }

private fun Context.radio(checked: Boolean, enabled: Boolean = true) = PersonalizationRadio(this).apply {
    isChecked = checked
    isEnabled = enabled
    contentDescription = "Radio"
}

private fun Context.radioLabel(size: PersonalizationRadioWithLabel.Size, checked: Boolean, enabled: Boolean = true) =
    PersonalizationRadioWithLabel(this).apply {
        text = "Label"
        this.size = size
        isChecked = checked
        isEnabled = enabled
    }

private fun Context.checkboxLabel(
    size: PersonalizationCheckboxWithLabel.Size,
    checked: Boolean = true,
    enabled: Boolean = true
) = PersonalizationCheckboxWithLabel(this).apply {
    text = "Label"
    this.size = size
    checkState = if (checked) PersonalizationCheckbox.CheckState.CHECKED else PersonalizationCheckbox.CheckState.UNCHECKED
    isEnabled = enabled
}

private fun Context.textGroup(view: PersonalizationButtonGroup.GroupView, size: PersonalizationButtonGroup.Size) =
    PersonalizationButtonGroup(this).apply {
        groupView = view
        this.size = size
        texts = listOf("Button", "Button")
    }

private fun Context.status(size: PersonalizationStatus.Size, status: PersonalizationStatus.Status) =
    PersonalizationStatus(this).apply {
        this.size = size
        this.status = status
        text = status.name.lowercase().replaceFirstChar(Char::uppercase)
    }

private fun Context.avatar(size: PersonalizationAvatar.Size, image: Boolean) = PersonalizationAvatar(this).apply {
    this.size = size
    initials = "AV"
    if (image) imageView.setImageBitmap(assetBitmap("uikit/jacket.jpg"))
}

private fun Context.header(configure: PersonalizationHeader.() -> Unit) = PersonalizationHeader(this).apply {
    text = "Demo Store"
    configure()
}

private fun Context.menuItem(label: String, icon: Int?, badge: String? = null) = PersonalizationMenuItem(this).apply {
    text = label
    this.icon = icon
    this.badge = badge
    setOnClickListener {}
}

private fun Context.cartBar() = PersonalizationModalBar(this).apply {
    val total = column(
        caption("5 items for", SdkR.color.personalization_text_secondary, 16f),
        caption("8 450 ₽", SdkR.color.personalization_text_primary, 20f)
    )
    addView(total, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    addView(button("Check out", PersonalizationButton.Size.MD))
}

private fun Context.caption(text: String, color: Int, sizeSp: Float): View = AppCompatTextView(this).apply {
    this.text = text
    textSize = sizeSp
    setTextColor(PersonalizationTheme.color(context, color))
}

/** Keeps the touches inside: the list of exhibits would scroll instead of what is in the frame. */
private class OwnScrollFrame(context: Context) : FrameLayout(context) {
    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) parent?.requestDisallowInterceptTouchEvent(true)
        return super.onInterceptTouchEvent(event)
    }
}

private object DemoCategories {
    private fun leaves(vararg titles: String) = titles.map { PersonalizationDrawer.Item(it, it) }

    val all = listOf(
        PersonalizationDrawer.Item(
            "games", "Games", listOf(
                PersonalizationDrawer.Item("ps", "PlayStation", leaves("PlayStation accessories")),
                PersonalizationDrawer.Item("acc", "Gaming accessories", leaves("Racing wheels", "Joysticks", "Headsets")),
                PersonalizationDrawer.Item(
                    "console", "Console games",
                    listOf(
                        PersonalizationDrawer.Item("ps4", "PlayStation 4 games"),
                        PersonalizationDrawer.Item("ps5", "PlayStation 5 games", leaves("Action", "Sport", "Strategy")),
                        PersonalizationDrawer.Item("xbox", "Xbox games")
                    )
                ),
                PersonalizationDrawer.Item("pc", "Gaming computers", leaves("Motherboards", "Video cards", "Processors")),
                PersonalizationDrawer.Item("furniture", "Gaming furniture", leaves("Desks", "Chairs"))
            )
        ),
        PersonalizationDrawer.Item("garden", "House and garden", leaves("Tools", "Plants")),
        PersonalizationDrawer.Item("tv", "TV, audio, photo", leaves("TV", "Audio")),
        PersonalizationDrawer.Item("kids", "Kids", leaves("Toys")),
        PersonalizationDrawer.Item("sale", "Sale")
    )
}
