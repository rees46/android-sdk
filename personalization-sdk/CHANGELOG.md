# personalization-sdk changelog

## Unreleased

### Features

* Stories on API v3: the look of a slide from the editor. `overlay` (`color`, `opacity` 0–100) darkens the whole slide over its picture, video and colour and under its elements, taking no touch. `animation` (`fade`, `slide_up` / `down` / `left` / `right` by 32 dp, `zoom` from 0.8; `animation_delay` 0–10000 ms, `animation_duration` 100–3000 ms, ease-out) brings in text blocks, buttons and polls with the clock of the slide: after the background loads, standing while the slide is paused; with animations off in the system (animator duration scale 0) they are in place at once. Buttons take `border_radius` (0–28 dp) and `border_width` (1–4 dp) with `border_color`. Without the keys a slide looks as before.
* Stories on API v3: the font of the project in a text block (`font_family`). The SDK finds the font in the app by its name — a font resource (`Tele2 Sans` → `R.font.tele2_sans`, a `<font-family>` too) or an asset `fonts/<name>.ttf|otf`; bold and italic are its own files (`tele2_sans_bold`, `Tele2Sans-Bold.ttf`…) when there are any. Without the font the text is drawn by the base family `font_type` of the same size, with one warning in the log per name. Any font size 8–96.
* Stories on API v3 follow the player behaviour of the block theme: `close_swipe` (`any` / `down` / `up`) picks the vertical swipe that closes the player; `slow_network_video: poster` (the default) shows a video slide by its `preview` for the slide's time when Data Saver is on a metered network or the network is 2G, when the video gets no data for 3 s (the next videos of this opening too) or has data but does not start in 10 s (this slide only); `viewed_order: end` puts viewed campaigns after the pinned and the new ones when the feed loads and after the player closes.
* Stories on API v3: link campaigns (`type: link`). The feed asks for them with `campaign_types=link`; a tap on the cover opens no player but follows `link_android` (without it `link`) through `OnClickListener.onClick(url)`, sends `preview_click`, `view` and `click` with the slide `{id}_0` and marks the campaign viewed; the listeners of SDK events hear one `link_open` (`url`). A campaign without a link for Android is not shown, the player skips link campaigns. `Story.type`, `isLink`, `link`.
* Stories on API v3: "Like", "Dislike" and "Save" buttons of the player, each on in the block theme (`like_button` / `dislike_button` / `save_button`, colours `action_color` / `action_active_color`), with the state of the feed; a second tap takes a reaction back. The "Saved" folder at the end of the feed (`saved_count`, `GET …/saved`), also `PersonalizationStories.openSaved()` and `savedCount`. The star of a pinned campaign is "Pinned" now, not "Favorites".
* Stories on API v3 send `preview_click` (a campaign opened from the feed or by the app, not by a link), `complete` (the last slide is over), `close` (the viewer closed) and `view_time` (`duration` ms, `progress` %, when a slide is left or the app goes to the background), and the reactions: `Story.reaction` (`StoryReaction.LIKE` / `DISLIKE`) and `Story.isFavorite` come from the feed, `PersonalizationStories.setReaction(storyId, reaction)` / `setFavorite(storyId, favorite)` (and the same on the viewer) change them and send `like` / `dislike` / `unlike` / `favorite` / `unfavorite`. The listeners of SDK events hear them as `campaign_open`, `campaign_complete`, `close`, `slide_time`, `like`… on either API; the old API gets none of them.
* Events of stories and popups for an external analytics (AppMetrica and the like): `Rees46.addEventListener([source,] SdkEventListener)` / `removeEventListener`, before initialization too. `SdkEvent` has the web SDK's format (`source`, `type`, `blockId`, `campaignId`, `slideId`, `params`; `toMap()`), the listener runs on the main thread, and what it throws costs the SDK nothing. Stories: `slide_view`, `click` (`url`, `product_id`), `share`, `shared_open`, `widget_answer`; popups: `show`, `click`, `close`, `submit`, `subscribe` (`channel`).
* Stories on API v3, links to stories and popups v3 are public API, no opt-in: `PersonalizationStories.enableApiV3()` (or `apiV3Domain`, `app.rees46.ru` by default, the shop's own dashboard host as an option) turns on the v3 feed with block rules, events and polls; `PersonalizationStories.handleLink(context, url): Boolean` opens a link `?r46_stories=…&r46_story=…[&r46_slide=…]`, also on a cold start. `show()` of a v3 feed with nothing to show reports `onError`. `InternalPersonalizationV3Api` is deprecated and requires nothing.
* In-app popups find the activity on screen themselves, so `initializeFragmentManager` is no longer needed. `SDK.popupPresentationListener` (`PopupPresentationListener.shouldPresentPopup(sdk, popup)`) lets the host pick the activity for a popup, or return `null` to hold it back or draw it itself — a popup drawn by the host is reported with `sdk.tracking.popupShown(popup.id)`. `SDK.enableAutoPopupPresentation` / `Rees46Config.enableAutoPopupPresentation` turns automatic presentation off.
* Search responses carry more of what the server sends: `Product.oldPrice`, `oldPriceFormatted`, `discount`, `discountFormatted`, `isNew`; `SearchBlankResponse.lastQueries`; `SearchFullResponse.filters` and `industrialFilters`; instant search `queries` as typed `Query` items.
* Purchase tracking: optional `isGiftPackage` on `PurchaseTrackingRequest` — sent as `gift_package` only when `true`, the way `tax_free` is.
* Strict purchase tracking: `SDK.trackPurchase(PurchaseTrackingRequest, …)` with `PurchaseItemRequest` / `PurchaseTrackingRequest` (camelCase in public API; wire keys snake_case inside serialization). Client validation before network; `tax_free` only when `isTaxFree` is true; optional fields omitted when unset. Demo app and Espresso e2e taps for minimal and full payloads.

### Behaviour changes

* Popups are shown automatically in the `FragmentActivity` on screen, including in apps that never called `initializeFragmentManager` — there they used not to appear at all. Set `enableAutoPopupPresentation = false` to keep them off.
* `SearchInstantResponse.queries` is `List<Query>` instead of `List<Any>`; code that cast its items to `Map` should read the `Query` fields instead.

### Fixes

* A popup that cannot be shown no longer fails the init or tracking request that brought it; popups are shown on the main thread, and a throwing presentation listener costs the popup, not the app.

### Deprecations

* `SDK.initializeFragmentManager` / `InAppNotificationManager.initFragmentManager` — popups follow the activity on screen without it.
* `TrackEvent.PURCHASE` (and `track(TrackEvent.PURCHASE, Params, ...)`) — use `SDK.trackPurchase(PurchaseTrackingRequest, ...)` instead.

## Earlier releases

See the repository root and release tags for history prior to this file.
