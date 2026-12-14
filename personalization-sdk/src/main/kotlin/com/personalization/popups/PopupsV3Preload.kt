package com.personalization.popups

/** Загрузка картинки в кеш; [done] — на главном потоке, и при ошибке. Подменяется в тестах. */
internal fun interface PopupsV3ImageLoader {
    fun load(url: String, lowPriority: Boolean, done: () -> Unit)
}

/**
 * Предзагрузка картинок попапов (DEV-4957, как `preload.ts` web): сразу после ленты картинки
 * попапов, которые могут показаться, грузятся заранее с низким приоритетом ([prefetch]); показ
 * ждёт свои картинки ([await]) не дольше [TIMEOUT_MS], потом идёт как есть. Ошибка загрузки
 * считается загрузкой. Показ не ждёт фоновой загрузки: тот же адрес запрашивается заново
 * с обычным приоритетом, готовое отдаёт кеш. Всё — на главном потоке.
 */
internal class PopupsV3Preload(
    private val loader: PopupsV3ImageLoader,
    private val scheduler: PopupsV3Scheduler
) {
    private class Load(var low: Boolean) {
        val waiters = ArrayList<() -> Unit>()
    }

    private val loaded = HashSet<String>()
    private val loads = HashMap<String, Load>()

    /** Загрузить заранее, в фоне. */
    fun prefetch(urls: List<String>) {
        urls.forEach { url -> whenLoaded(url, lowPriority = true) {} }
    }

    /** [callback] — когда все [urls] загружены (или с ошибкой) либо через [timeoutMs]; без картинок — сразу. */
    fun await(urls: List<String>, timeoutMs: Long = TIMEOUT_MS, callback: () -> Unit) {
        val waiting = urls.distinct().filter { it !in loaded }
        if (waiting.isEmpty()) {
            callback()
            return
        }
        var finished = false
        var left = waiting.size
        var cancel: (() -> Unit)? = null
        val finish = {
            if (!finished) {
                finished = true
                cancel?.invoke()
                callback()
            }
        }
        cancel = scheduler.schedule(timeoutMs) { finish() }
        waiting.forEach { url ->
            whenLoaded(url, lowPriority = false) {
                left--
                if (left == 0) finish()
            }
        }
    }

    fun isLoaded(url: String): Boolean = url in loaded

    private fun whenLoaded(url: String, lowPriority: Boolean, callback: () -> Unit) {
        if (url in loaded) {
            callback()
            return
        }
        val known = loads[url]
        if (known != null) {
            known.waiters += callback
            if (known.low && !lowPriority) {
                known.low = false
                start(url, lowPriority = false)
            }
            return
        }
        loads[url] = Load(lowPriority).also { it.waiters += callback }
        start(url, lowPriority)
    }

    private fun start(url: String, lowPriority: Boolean) {
        val done = {
            loads.remove(url)?.let { load ->
                loaded += url
                load.waiters.forEach { it() }
            }
            Unit
        }
        try {
            loader.load(url, lowPriority, done)
        } catch (throwable: Throwable) {
            done()
        }
    }

    companion object {
        /** Дольше показ картинок не ждёт. */
        const val TIMEOUT_MS = 3_000L
    }
}
