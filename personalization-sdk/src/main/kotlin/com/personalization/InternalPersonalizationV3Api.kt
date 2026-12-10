package com.personalization

/**
 * Бывший маркер v3 (попапы нового конструктора `sdk.popups`, сторис на API v3 — `apiV3Domain`,
 * [com.personalization.ui.widgets.PersonalizationStories.handleLink], «Поделиться», опросы).
 * Теперь всё это публичный API и ничем не помечено: маркер ничего не требует.
 *
 * Класс оставлен, чтобы собирались приложения, которые подключали v3 явно —
 * `@OptIn(InternalPersonalizationV3Api::class)` или
 * `freeCompilerArgs += ['-opt-in=com.personalization.InternalPersonalizationV3Api']`.
 * И то и другое можно убрать.
 */
@Deprecated("v3 is public API now: drop @OptIn(InternalPersonalizationV3Api::class) and -opt-in=com.personalization.InternalPersonalizationV3Api.")
@RequiresOptIn(
    level = RequiresOptIn.Level.WARNING,
    message = "v3 is public API now: the marker requires nothing.",
)
@Retention(AnnotationRetention.BINARY)
@Target(
    AnnotationTarget.CLASS,
    AnnotationTarget.FUNCTION,
    AnnotationTarget.PROPERTY,
    AnnotationTarget.TYPEALIAS,
)
annotation class InternalPersonalizationV3Api
