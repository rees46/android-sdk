package com.personalization.ui.widgets

import android.content.Context
import android.content.SharedPreferences
import com.personalization.Cancellable
import com.personalization.PreferencesPartition
import com.personalization.SDK
import com.personalization.api.managers.TrackingApi
import com.personalization.ui.components.PersonalizationProduct
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Избранное покупателя — на устройстве, одно на магазин (инстанс SDK) на весь процесс: [of].
 *
 * Прямого метода «список избранного» в API нет, поэтому источник правды — это хранилище. Запись —
 * снимок карточки товара ([PersonalizationProduct]: название, бренд, картинка, цены, скидка,
 * рейтинг, ссылки), когда он добавлен (`addedAt`, мс) и откуда ([Origin]). Новые добавления —
 * сверху; товары, которые принёс блок рекомендаций с алгоритмом «Избранное», — после всех
 * имеющихся, в порядке ответа ([PersonalizationFavoritesScreen] с `blockCode`).
 *
 * События: [add] шлёт `wish` (`tracking.addToFavorites`), [remove] — `remove_wish`
 * (`tracking.removeFromFavorites`). Повтор того же состояния не шлёт ничего, слияние с ответом
 * блока — тоже. Полную синхронизацию (`full_wish`, `tracking.syncFavorites`) хранилище не шлёт
 * никогда: она удалила бы на сервере товары, которых это устройство не знает (добавлены на другом
 * устройстве, закончились).
 *
 * Удалённый товар оставляет метку удаления: ответ блока, который ещё не учёл `remove_wish`, его не
 * вернёт. Метка живёт [TOMBSTONE_TTL_MS] (30 дней), меток не больше [TOMBSTONE_LIMIT] (500, старые
 * вытесняются); повторное добавление её снимает.
 *
 * Хранится в своём файле SharedPreferences рядом с файлом магазина —
 * `personalization_sdk_<shopId>_favorites`, то же разбиение, что у просмотренных сторис. Битые
 * данные выбрасываются со строкой в лог: весь файл, если он не читается, или одна запись.
 *
 * Изменения приходят слушателям ([addListener]) на главном потоке. Методы можно звать с любого.
 *
 * `deleteUserCredentials()` инстанса стирает избранное его магазина вместе с метками удаления, как
 * и историю поиска кита: это данные покупателя.
 */
class PersonalizationFavorites internal constructor(
    // null — инстанс SDK не инициализирован: хранилище ничего не держит и ничего не шлёт, см. [of].
    private val preferences: SharedPreferences?,
    private val tracking: () -> TrackingApi?,
    private val now: () -> Long = System::currentTimeMillis
) {

    /** Откуда товар в избранном. */
    enum class Origin {
        /** Добавлен на этом устройстве ([add]). */
        LOCAL,

        /** Пришёл из блока рекомендаций «Избранное»: добавлен на другом устройстве или раньше. */
        SERVER
    }

    /** Товар в избранном: снимок карточки, когда добавлен (мс) и откуда. */
    data class Item(
        val id: String,
        val product: PersonalizationProduct,
        val addedAt: Long,
        val origin: Origin
    )

    /** Слушатель изменений; зовётся на главном потоке. */
    fun interface Listener {
        fun onFavoritesChanged(favorites: PersonalizationFavorites)
    }

    private val lock = Any()
    private val listeners = CopyOnWriteArrayList<Listener>()

    // id → когда удалён; порядок — порядок удаления.
    private val removed = LinkedHashMap<String, Long>()

    // Сколько раз хранилище стёрли ([clear]); меняется под [lock].
    @Volatile
    private var wipes = 0

    /** Товары в избранном: сверху — добавленные последними. */
    @Volatile
    var items: List<Item> = emptyList()
        private set

    init {
        synchronized(lock) { read() }
    }

    /** Хранилище неинициализированного инстанса: пустое, вызовы — строка в лог и ничего. */
    internal val inert: Boolean
        get() = preferences == null

    /** Id товаров в порядке [items]. */
    val ids: Set<String>
        get() = items.mapTo(LinkedHashSet()) { it.id }

    fun contains(id: String): Boolean = items.any { it.id == id }

    /**
     * Добавить товар: сверху списка, событие `wish`, метка удаления снимается. Товар уже в
     * избранном — ничего, ни события, ни нового снимка. Товар без id не добавляется.
     */
    fun add(product: PersonalizationProduct) {
        if (refused("add")) return
        val id = product.id
        if (id.isEmpty()) {
            SDK.warn("PersonalizationFavorites: a product without an id is not added")
            return
        }
        synchronized(lock) {
            if (items.any { it.id == id }) return
            items = listOf(Item(id, product.snapshot(), now(), Origin.LOCAL)) + items
            removed.remove(id)
            write()
        }
        tracking()?.addToFavorites(id)
        notifyListeners()
    }

    /** Убрать товар: событие `remove_wish` и метка удаления. Товара в избранном нет — ничего. */
    fun remove(id: String) {
        if (refused("remove")) return
        synchronized(lock) {
            if (items.none { it.id == id }) return
            items = items.filterNot { it.id == id }
            removed.remove(id)
            removed[id] = now()
            prune()
            write()
        }
        tracking()?.removeFromFavorites(id)
        notifyListeners()
    }

    /** Сердце карточки: [add] или [remove]. */
    fun set(product: PersonalizationProduct, favorite: Boolean) {
        if (favorite) add(product) else remove(product.id)
    }

    /** Подписаться на изменения; ручка отписывает. */
    fun addListener(listener: Listener): Cancellable {
        // У неинициализированного инстанса изменений не бывает: держать слушателя незачем.
        if (inert) return Cancellable { }
        listeners.addIfAbsent(listener)
        return Cancellable { removeListener(listener) }
    }

    fun removeListener(listener: Listener) {
        listeners.remove(listener)
    }

    /**
     * Слить с хранилищем товары, которые знает сервер: ответ блока рекомендаций с алгоритмом
     * «Избранное» (так делает [PersonalizationFavoritesScreen] с `blockCode`) или избранное
     * покупателя из своего бэкенда хоста. По товарам, по порядку:
     * 1. есть метка удаления — пропустить: сервер мог ещё не учесть `remove_wish`;
     * 2. товар уже есть — обновить снимок, место в списке не меняется: цена, старая цена и скидка —
     *    из [products], остальные поля — из [products], если они там не пустые, иначе прежние
     *    (рейтинга, например, в ответе API нет);
     * 3. иначе — в конец списка, после всех имеющихся, в порядке [products], с [Origin.SERVER].
     *
     * Товары, которых в [products] нет, остаются: слияние дополняет, но никогда не урезает (блок не
     * отдаёт закончившиеся, лежащие в корзине и купленные). Товар без id пропускается, повтор id в
     * [products] добавляется один раз.
     * Событий нет — ни `wish`, ни `full_wish`. Слушатели слышат слияние, только если список
     * изменился. `true` — список изменился.
     */
    fun merge(products: List<PersonalizationProduct>): Boolean = merge(products, generation = null)

    /**
     * Поколение хранилища: меняется с каждым стиранием покупателя ([clear]). Экран избранного берёт его
     * перед запросом блока и отдаёт ответ в [mergeUnlessWiped]: ответ, запрошенный до стирания, — товары
     * прежнего покупателя.
     */
    internal val generation: Int
        get() = wipes

    /**
     * [merge], если с [generation] хранилище не стирали; стёрли — ничего, строка в лог и `false`. Проверка и
     * слияние — под одной блокировкой: стирание между ними не пройдёт.
     */
    internal fun mergeUnlessWiped(products: List<PersonalizationProduct>, generation: Int): Boolean =
        merge(products, generation)

    private fun merge(products: List<PersonalizationProduct>, generation: Int?): Boolean {
        if (refused("merge")) return false
        synchronized(lock) {
            if (generation != null && generation != wipes) {
                log("an answer asked for before the customer was forgotten is not merged")
                return false
            }
            prune()
            val next = items.toMutableList()
            products.forEach { product ->
                val id = product.id
                if (id.isEmpty() || id in removed) return@forEach
                val index = next.indexOfFirst { it.id == id }
                if (index >= 0) {
                    next[index] = next[index].copy(product = refreshed(next[index].product, product))
                } else {
                    next += Item(id, product.snapshot(), now(), Origin.SERVER)
                }
            }
            if (next == items) return false
            items = next
            write()
        }
        notifyListeners()
        return true
    }

    /** Метки удаления: id → когда удалён (мс). Для тестов. */
    internal val removedIds: Map<String, Long>
        get() = synchronized(lock) { LinkedHashMap(removed) }

    /**
     * Стереть избранное и метки удаления: покупатель забыт (`deleteUserCredentials()`). Событий нет,
     * слушатели слышат пустой список, [generation] меняется. `false` — диск не принял.
     */
    internal fun clear(): Boolean {
        val preferences = preferences ?: return true
        val changed: Boolean
        val written: Boolean
        synchronized(lock) {
            wipes++
            changed = items.isNotEmpty()
            items = emptyList()
            removed.clear()
            written = !preferences.contains(KEY) || preferences.edit().remove(KEY).commit()
        }
        if (changed) notifyListeners()
        return written
    }

    private fun refused(call: String): Boolean {
        if (inert) SDK.warn("PersonalizationFavorites: the SDK instance is not initialized: $call did nothing")
        return inert
    }

    private fun notifyListeners() {
        MainThread.run { listeners.forEach { it.onFavoritesChanged(this) } }
    }

    /** Метки старше [TOMBSTONE_TTL_MS] уходят; сверх [TOMBSTONE_LIMIT] — самые старые. */
    private fun prune() {
        val time = now()
        removed.entries.removeAll { time - it.value > TOMBSTONE_TTL_MS }
        val extra = removed.size - TOMBSTONE_LIMIT
        if (extra > 0) {
            removed.entries.sortedBy { it.value }.take(extra).map { it.key }.forEach { removed.remove(it) }
        }
    }

    // --- Хранение ---------------------------------------------------------------------------------

    private fun read() {
        val preferences = preferences ?: return
        val raw = try {
            preferences.getString(KEY, null)
        } catch (error: ClassCastException) {
            drop("the stored value is not a string")
            return
        } ?: return
        val json = try {
            JSONObject(raw)
        } catch (error: Exception) {
            drop("the stored value does not parse")
            return
        }
        val seen = HashSet<String>()
        val read = mutableListOf<Item>()
        val storedItems = json.optJSONArray(FIELD_ITEMS)
        if (storedItems == null && json.has(FIELD_ITEMS)) log("the stored items are not a list, dropped")
        storedItems?.let { array ->
            for (index in 0 until array.length()) {
                val item = try {
                    itemFrom(array.getJSONObject(index))
                } catch (error: Exception) {
                    null
                }
                when {
                    item == null -> log("stored item $index is broken, dropped")
                    !seen.add(item.id) -> log("stored item $index repeats ${item.id}, dropped")
                    else -> read += item
                }
            }
        }
        val storedRemoved = json.optJSONArray(FIELD_REMOVED)
        if (storedRemoved == null && json.has(FIELD_REMOVED)) log("the stored removals are not a list, dropped")
        storedRemoved?.let { array ->
            for (index in 0 until array.length()) {
                val entry = array.optJSONObject(index)
                val id = entry?.opt(FIELD_ID) as? String
                val at = entry?.opt(FIELD_REMOVED_AT) as? Number
                if (id.isNullOrEmpty() || at == null) {
                    log("stored removal $index is broken, dropped")
                    continue
                }
                // Товар в списке и с меткой сразу не бывает: список главнее.
                if (id !in seen) removed[id] = at.toLong()
            }
        }
        items = read
        prune()
    }

    private fun write() {
        val preferences = preferences ?: return
        val json = JSONObject()
            .put(FIELD_VERSION, VERSION)
            .put(FIELD_ITEMS, JSONArray().apply { items.forEach { put(itemJson(it)) } })
            .put(FIELD_REMOVED, JSONArray().apply {
                removed.forEach { (id, at) -> put(JSONObject().put(FIELD_ID, id).put(FIELD_REMOVED_AT, at)) }
            })
        preferences.edit().putString(KEY, json.toString()).apply()
    }

    private fun drop(why: String) {
        log("$why, dropped")
        preferences?.edit()?.remove(KEY)?.apply()
    }

    private fun log(message: String) {
        SDK.warn("PersonalizationFavorites: $message")
    }

    companion object {
        /** Сколько живёт метка удаления: 30 дней. */
        const val TOMBSTONE_TTL_MS: Long = 30L * 24 * 60 * 60 * 1000

        /** Сколько меток удаления хранится; старые вытесняются. */
        const val TOMBSTONE_LIMIT: Int = 500

        internal const val KEY = "favorites"
        internal const val FILE_SUFFIX = "_favorites"
        private const val VERSION = 1

        private const val FIELD_VERSION = "version"
        private const val FIELD_ITEMS = "items"
        private const val FIELD_REMOVED = "removed"
        private const val FIELD_ID = "id"
        private const val FIELD_ADDED_AT = "added_at"
        private const val FIELD_REMOVED_AT = "removed_at"
        private const val FIELD_ORIGIN = "origin"
        private const val FIELD_PRODUCT = "product"

        private class Shop(val favorites: PersonalizationFavorites) {
            @Volatile
            var sdk: SDK? = null
        }

        private val shops = HashMap<String, Shop>()

        // Одно на все неинициализированные инстансы, как заглушки их менеджеров: ничего не держит.
        private val notInitialized by lazy { PersonalizationFavorites(null, { null }) }

        /**
         * Избранное магазина [sdk] — одно на весь процесс: экран избранного, сердца карточек и хост
         * видят одни и те же товары.
         *
         * Инстанс ещё не инициализирован — без исключения, как `sdk.tracking` и прочие менеджеры до
         * `initialize`: пустое избранное, которое ничего не хранит и ничего не шлёт, а каждый вызов
         * [add], [remove], [merge] — строка в лог. После `initialize` [of] отдаёт настоящее.
         */
        @JvmStatic
        fun of(sdk: SDK): PersonalizationFavorites {
            val context = sdk.contextOrNull ?: return notInitialized.also {
                SDK.warn("PersonalizationFavorites: the SDK instance is not initialized: its favorites keep nothing")
            }
            return forShop(context, storageKey(sdk, null), sdk)
        }

        internal fun forShop(context: Context, shopKey: String, sdk: SDK?): PersonalizationFavorites =
            synchronized(shops) {
                val shop = shops.getOrPut(shopKey) {
                    val preferences = preferencesOf(context, shopKey)
                    lateinit var holder: Shop
                    holder = Shop(PersonalizationFavorites(preferences, { holder.sdk?.tracking }))
                    holder
                }
                // Инстанс магазина мог смениться (release и новый initialize): события — через последний.
                if (sdk != null) shop.sdk = sdk
                shop.favorites
            }

        /**
         * Забыть избранное магазина [shopKey] вместе с метками удаления (`deleteUserCredentials()`):
         * это данные покупателя. Живое хранилище пустеет, и его слушатели — экран избранного, сердца —
         * это слышат. `false` — диск не принял.
         */
        internal fun forget(context: Context, shopKey: String): Boolean {
            synchronized(shops) { shops[shopKey]?.favorites }?.let { return it.clear() }
            val preferences = preferencesOf(context, shopKey)
            return !preferences.contains(KEY) || preferences.edit().remove(KEY).commit()
        }

        private fun preferencesOf(context: Context, shopKey: String): SharedPreferences =
            context.applicationContext.getSharedPreferences(
                PreferencesPartition.keyFor(shopKey) + FILE_SUFFIX,
                Context.MODE_PRIVATE
            )

        /** Для тестов: следующий [of] прочтёт файл заново. */
        internal fun reset() = synchronized(shops) { shops.clear() }

        /**
         * Снимок из ответа поверх прежнего: цены, старая цена и скидка — всегда из ответа (нет
         * старой цены — скидки больше нет), остальное — из ответа, если оно там есть: рейтинга,
         * например, в ответе API нет, и прежний остаётся.
         */
        internal fun refreshed(local: PersonalizationProduct, fresh: PersonalizationProduct): PersonalizationProduct {
            val hasRating = !fresh.ratingValue.isNullOrEmpty()
            return PersonalizationProduct(
                id = local.id,
                name = fresh.name.toString().ifEmpty { local.name.toString() },
                price = fresh.price.toString().ifEmpty { local.price.toString() },
                imageUrl = fresh.imageUrl?.takeIf { it.isNotEmpty() } ?: local.imageUrl,
                brand = fresh.brand?.toString()?.takeIf { it.isNotEmpty() } ?: local.brand?.toString(),
                ratingValue = if (hasRating) fresh.ratingValue.toString() else local.ratingValue?.toString(),
                reviews = if (hasRating) fresh.reviews else local.reviews,
                oldPrice = fresh.oldPrice?.toString(),
                discount = fresh.discount?.toString(),
                url = fresh.url?.takeIf { it.isNotEmpty() } ?: local.url,
                deeplink = fresh.deeplink?.takeIf { it.isNotEmpty() } ?: local.deeplink
            )
        }

        /** Снимок для хранения: строки, без подписи кнопки — её ставит экран, где карточка показана. */
        private fun PersonalizationProduct.snapshot(): PersonalizationProduct = PersonalizationProduct(
            id = id,
            name = name.toString(),
            price = price.toString(),
            imageUrl = imageUrl,
            brand = brand?.toString(),
            ratingValue = ratingValue?.toString(),
            reviews = reviews,
            oldPrice = oldPrice?.toString(),
            discount = discount?.toString(),
            url = url,
            deeplink = deeplink
        )

        private fun itemJson(item: Item): JSONObject {
            val product = item.product
            return JSONObject()
                .put(FIELD_ID, item.id)
                .put(FIELD_ADDED_AT, item.addedAt)
                .put(FIELD_ORIGIN, item.origin.name.lowercase())
                .put(FIELD_PRODUCT, JSONObject().apply {
                    put("name", product.name.toString())
                    put("price", product.price.toString())
                    putOpt("image_url", product.imageUrl)
                    putOpt("brand", product.brand?.toString())
                    putOpt("rating", product.ratingValue?.toString())
                    put("reviews", product.reviews)
                    putOpt("old_price", product.oldPrice?.toString())
                    putOpt("discount", product.discount?.toString())
                    putOpt("url", product.url)
                    putOpt("deeplink", product.deeplink)
                })
        }

        /** Запись строго по типам: id — непустая строка, дата — число, название и цена — строки. */
        private fun itemFrom(json: JSONObject): Item? {
            val id = json.opt(FIELD_ID) as? String
            val addedAt = json.opt(FIELD_ADDED_AT) as? Number
            val origin = when (json.opt(FIELD_ORIGIN)) {
                "local" -> Origin.LOCAL
                "server" -> Origin.SERVER
                else -> null
            }
            val product = json.opt(FIELD_PRODUCT) as? JSONObject
            val name = product?.opt("name") as? String
            val price = product?.opt("price") as? String
            if (id.isNullOrEmpty() || addedAt == null || origin == null || product == null || name == null || price == null) {
                return null
            }
            return Item(
                id = id,
                product = PersonalizationProduct(
                    id = id,
                    name = name,
                    price = price,
                    imageUrl = product.optionalString("image_url"),
                    brand = product.optionalString("brand"),
                    ratingValue = product.optionalString("rating"),
                    reviews = (product.opt("reviews") as? Number)?.toInt()?.coerceAtLeast(0) ?: 0,
                    oldPrice = product.optionalString("old_price"),
                    discount = product.optionalString("discount"),
                    url = product.optionalString("url"),
                    deeplink = product.optionalString("deeplink")
                ),
                addedAt = addedAt.toLong(),
                origin = origin
            )
        }

        private fun JSONObject.optionalString(name: String): String? = opt(name) as? String
    }
}
