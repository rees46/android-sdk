package com.personalization.ui.widgets

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Typeface
import androidx.core.content.res.ResourcesCompat
import com.personalization.LogLevel
import com.personalization.logs.LogCodes
import com.personalization.logs.SdkLogs
import java.util.Locale

/**
 * Шрифт проекта в текстовом блоке слайда (DEV-4947, контракт `fonts_palette.md`, `font-family.ts` веб-SDK): SDK
 * шрифты не ставит, `font_family` — имя шрифта, встроенного в приложение. Ищется по имени:
 *
 * 1. font resource: имя в нижнем регистре, всё кроме `a-z`, `0-9` и `_` — `_` (`Tele2 Sans` → `R.font.tele2_sans`).
 *    Это может быть и `<font-family>` с начертаниями, тогда жирный и курсив берутся из него;
 * 2. asset `fonts/<имя>.ttf|.otf` или `<имя>.ttf|.otf` в корне assets; имя без учёта регистра, как в ЛК, без пробелов
 *    или с `_`/`-` вместо них.
 *
 * Жирный и курсив — отдельные файлы того же шрифта, если они есть: ресурсы `<имя>_bold`, `<имя>_italic`,
 * `<имя>_bold_italic`, assets `<имя>-Bold`, `<имя>-Italic`, `<имя>-BoldItalic` (или `_bold`…). Нет файла начертания —
 * начертание достраивает система из обычного. Нет шрифта — [resolve] даёт `null`: текст рисуется базовым семейством
 * `font_type` того же кегля, а в лог уходит одно предупреждение на имя.
 */
internal object StoriesFonts {

    /** Найденный шрифт: [typeface] и начертание, которое системе ещё достроить ([Typeface.BOLD] и т. п.). */
    class Font(val typeface: Typeface, val style: Int)

    /** Где искать шрифты приложения; в тестах подменяется. */
    interface Source {
        /** Typeface font resource [name] (`R.font.<name>`), `null` — такого нет. */
        fun resource(name: String): Typeface?

        /** Файлы шрифтов в assets: путь от корня assets (`fonts/Tele2Sans.ttf`). */
        fun assets(): List<String>

        fun asset(path: String): Typeface?
    }

    private class AppSource(context: Context) : Source {
        private val context = context.applicationContext

        @SuppressLint("DiscouragedApi")
        override fun resource(name: String): Typeface? {
            val id = context.resources.getIdentifier(name, "font", context.packageName)
            if (id == 0) return null
            return runCatching { ResourcesCompat.getFont(context, id) }.getOrNull()
        }

        override fun assets(): List<String> = ASSET_FOLDERS.flatMap { folder ->
            runCatching { context.assets.list(folder.trimEnd('/')) }.getOrNull().orEmpty().map { folder + it }
        }

        override fun asset(path: String): Typeface? = runCatching { Typeface.createFromAsset(context.assets, path) }.getOrNull()
    }

    /** Подмена источника (тесты); `null` — ресурсы и assets приложения. */
    @Volatile
    internal var source: ((Context) -> Source)? = null

    private val cache = HashMap<String, Map<Int, Typeface>?>()
    private val logged = HashSet<String>()
    private var assetFiles: Map<String, String>? = null

    /**
     * Шрифт [name] (`font_family`) для [bold] и [italic]; имя пустое или шрифта в приложении нет — `null`. Ищется
     * один раз на имя.
     */
    fun resolve(context: Context, name: String?, bold: Boolean, italic: Boolean, shopId: String? = null): Font? {
        val family = clean(name) ?: return null
        val styles = synchronized(this) {
            if (!cache.containsKey(family)) cache[family] = find(sourceFor(context), family)
            cache[family]
        }
        if (styles == null) {
            val first = synchronized(this) { logged.add(family) }
            if (first) SdkLogs.log(LogLevel.WARNING, LogCodes.STORIES, "Stories: the font \"$family\" is not in the app, the base family is used", shopId)
            return null
        }
        val wanted = style(bold, italic)
        styles[wanted]?.let { return Font(it, Typeface.NORMAL) }
        // No file of the style: the system draws it from the closest one.
        if (wanted == Typeface.BOLD_ITALIC) {
            styles[Typeface.BOLD]?.let { return Font(it, Typeface.ITALIC) }
            styles[Typeface.ITALIC]?.let { return Font(it, Typeface.BOLD) }
        }
        return Font(styles.getValue(Typeface.NORMAL), wanted)
    }

    /** Имя по правилам ЛК: буквы, цифры, пробел, `.`, `-`, `_`, до 64 символов; кавычки и прочее отбрасываются. */
    fun clean(name: String?): String? =
        name?.filter { it.isLetterOrDigit() || it in " .-_" }?.trim()?.take(MAX_NAME)?.trim()?.takeIf { it.isNotEmpty() }

    /** Имя font resource: `Tele2 Sans` → `tele2_sans`. */
    fun resourceName(name: String): String =
        name.lowercase(Locale.ROOT).map { if (it in 'a'..'z' || it in '0'..'9' || it == '_') it else '_' }.joinToString("")

    /** Сбросить найденное (тесты). */
    @Synchronized
    internal fun reset() {
        cache.clear()
        logged.clear()
        assetFiles = null
    }

    private fun sourceFor(context: Context): Source = source?.invoke(context) ?: AppSource(context)

    private fun style(bold: Boolean, italic: Boolean): Int = when {
        bold && italic -> Typeface.BOLD_ITALIC
        bold -> Typeface.BOLD
        italic -> Typeface.ITALIC
        else -> Typeface.NORMAL
    }

    /** Начертания шрифта [family]: обычное обязательно, без него — `null`. */
    private fun find(source: Source, family: String): Map<Int, Typeface>? {
        val resource = resourceName(family)
        val fromResources = HashMap<Int, Typeface>()
        source.resource(resource)?.let { regular ->
            fromResources[Typeface.NORMAL] = regular
            RESOURCE_SUFFIXES.forEach { (style, suffix) -> source.resource(resource + suffix)?.let { fromResources[style] = it } }
            // One <font-family> resource: the system picks its bold and italic fonts itself.
            if (fromResources.size == 1) return mapOf(Typeface.NORMAL to regular)
            return fromResources
        }

        val files = assetFiles(source)
        val bases = assetBases(family)
        fun asset(suffixes: List<String>): Typeface? {
            for (base in bases) for (suffix in suffixes) for (extension in EXTENSIONS) {
                val path = files[base + suffix + extension] ?: continue
                source.asset(path)?.let { return it }
            }
            return null
        }
        val regular = asset(listOf("", "-regular", "_regular")) ?: return null
        val styles = hashMapOf(Typeface.NORMAL to regular)
        ASSET_SUFFIXES.forEach { (style, suffixes) -> asset(suffixes)?.let { styles[style] = it } }
        return styles
    }

    /** Имена файлов assets без папки, в нижнем регистре → путь. Корень и `fonts/`; первым — `fonts/`. */
    private fun assetFiles(source: Source): Map<String, String> = synchronized(this) {
        assetFiles ?: LinkedHashMap<String, String>().also { files ->
            source.assets().forEach { path ->
                val name = path.substringAfterLast('/').lowercase(Locale.ROOT)
                if (name !in files) files[name] = path
            }
            assetFiles = files
        }
    }

    /** Как имя может стоять в имени файла: `tele2 sans`, `tele2sans`, `tele2_sans`, `tele2-sans`. */
    private fun assetBases(family: String): List<String> {
        val lower = family.lowercase(Locale.ROOT)
        return listOf(lower, lower.replace(" ", ""), lower.replace(' ', '_'), lower.replace(' ', '-')).distinct()
    }

    private const val MAX_NAME = 64
    private val ASSET_FOLDERS = listOf("fonts/", "")
    private val EXTENSIONS = listOf(".ttf", ".otf")
    private val RESOURCE_SUFFIXES = listOf(
        Typeface.BOLD to "_bold",
        Typeface.ITALIC to "_italic",
        Typeface.BOLD_ITALIC to "_bold_italic"
    )
    private val ASSET_SUFFIXES = listOf(
        Typeface.BOLD to listOf("-bold", "_bold", " bold"),
        Typeface.ITALIC to listOf("-italic", "_italic", " italic"),
        Typeface.BOLD_ITALIC to listOf("-bolditalic", "_bold_italic", "-bold-italic", " bold italic")
    )
}
