package dev.omalauncher

import android.os.SystemClock
import dev.omalauncher.widgets.lang.Json
import dev.omalauncher.widgets.lang.Num
import dev.omalauncher.widgets.lang.Obj
import dev.omalauncher.widgets.lang.Str
import dev.omalauncher.widgets.lang.Value
import java.io.File
import java.time.Instant
import java.time.ZoneId

/**
 * Omalauncher Ormus: counts of how home is used, kept on the phone, so that a nightly report on sg can say which tiles
 * earn their place and where a tap is lost (Ormus, 2026-12-06: "I want to upgrade the system every night based on how
 * am I using it"; what may be recorded, his pick: "Phone events, no words").
 *
 * One file a day in [dir], which Linux sees as ~/.config/omalauncher/usage/<day>.json. The launcher sends it nowhere:
 * sg reads it over ssh, as it reads the widget files. The newest [KEEP] days stay.
 *
 * A file holds numbers, the file names of widgets, page numbers and the fixed words of [ACTS] and [TAPS], and nothing
 * else: never a value that a widget showed, got, sent or was told, never an app's name, never a key that was pressed.
 * An action's arguments never get here, only its name, and a name outside [ACTS] counts as "other".
 *
 * - home: how often home came into view and for how long;
 * - pages: the same for each home page, by its number (a page number carries its space, [Ormus.SPACE_PAGES] each);
 * - tiles: for each widget file, how often and how long its tile was in view (`tileShown`), its taps by what they did
 *   ([TAPS]), the actions it ran by name ([ACTS], from taps and triggers alike) and its runtime errors as a number.
 *
 * Times are measured on [ticks] (time since boot, sleep counted) and added up to milliseconds. An interval still open
 * is added up to the moment of each [save], so a launcher that is killed loses at most the time since the last one.
 * After midnight the counts start again in the new day's file; an interval open over midnight is cut there.
 */
class OrmusUsage(
    private val dir: File,
    private val build: Int,
    /** Wall time in milliseconds, for the day a count belongs to. */
    private val now: () -> Long = System::currentTimeMillis,
    /** Milliseconds that only go forward, for how long something was in view. */
    private val ticks: () -> Long = SystemClock::elapsedRealtime,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) {
    private class Span {
        var shows = 0
        var millis = 0L

        /** [ticks] when it came into view; null while out of view. */
        var since: Long? = null
    }

    private class Tile {
        val span = Span()
        var errors = 0
        val taps = sortedMapOf<String, Int>()
        val acts = sortedMapOf<String, Int>()
    }

    private var day = today()
    private val home = Span()
    private val pages = sortedMapOf<Int, Span>()
    private val tiles = sortedMapOf<String, Tile>()
    private var page = 1

    /** The widget whose tap handler runs now, and the actions it ran so far. */
    private var tapOf: String? = null
    private val tapActs = mutableSetOf<String>()
    private var dirty = false

    init {
        load()
    }

    /** Home came into view, or went out of it; then no page and no tile is in view either. */
    @Synchronized
    fun home(shown: Boolean) {
        roll()
        if (shown) {
            open(home)
            open(pages.getOrPut(page) { Span() })
        } else {
            close(home)
            pages.values.forEach(::close)
            tiles.values.forEach { close(it.span) }
        }
    }

    /** The home page on screen is now [number]. Counted only while home is in view. */
    @Synchronized
    fun page(number: Int) {
        roll()
        if (number == page) return
        pages[page]?.let(::close)
        page = number
        if (home.since != null) open(pages.getOrPut(page) { Span() })
    }

    /** The tile of [widget] came into view, or went out of it. */
    @Synchronized
    fun tile(
        widget: String,
        shown: Boolean,
    ) {
        roll()
        val tile = tile(widget) ?: return
        if (shown) open(tile.span) else close(tile.span)
    }

    /**
     * Runs a tap's (or a long press's) handler of [widget] and counts the tap by the actions the handler ran, as one
     * of [TAPS]. A handler runs to its end on the thread that calls this, so every action in between is its own.
     */
    fun tap(
        widget: String,
        handler: () -> Unit,
    ) {
        synchronized(this) {
            tapOf = widget
            tapActs.clear()
        }
        try {
            handler()
        } finally {
            synchronized(this) {
                roll()
                tile(widget)?.let { count(it.taps, tapKind(tapActs)) }
                tapOf = null
                tapActs.clear()
            }
        }
    }

    /** [widget] ran the action [name] (run, post, url, haptic, ...): its name only, never what it was given. */
    @Synchronized
    fun act(
        widget: String,
        name: String,
    ) {
        roll()
        val word = if (name in ACTS) name else OTHER
        tile(widget)?.let { count(it.acts, word) }
        if (tapOf == widget) tapActs += word
    }

    /** [widget] reported a runtime error. What it said stays in the launcher. */
    @Synchronized
    fun error(widget: String) {
        roll()
        tile(widget)?.let {
            it.errors++
            dirty = true
        }
    }

    /**
     * Writes today's file if a count changed since the last time: whole or not at all (a temp file, then a rename).
     * False when it could not be written; the counts stay and the next save tries again.
     */
    @Synchronized
    fun save(): Boolean {
        roll()
        settle()
        if (!dirty) return true
        if (!write(day)) return false
        dirty = false
        prune()
        return true
    }

    /** The counts of one widget, for its running instance. */
    inner class Of(
        private val widget: String,
    ) {
        fun shown(shown: Boolean) = tile(widget, shown)

        fun tap(handler: () -> Unit) = tap(widget, handler)

        fun act(name: String) = act(widget, name)

        fun error() = error(widget)
    }

    fun of(widget: String) = Of(widget)

    private fun tile(widget: String): Tile? {
        // A name is a widget file's name, which the user or an agent chose: kept short, and no path.
        val name = widget.substringAfterLast('/').take(NAME_MAX)
        return tiles[name] ?: if (tiles.size < TILES_MAX) Tile().also { tiles[name] = it } else null
    }

    private fun count(
        counts: MutableMap<String, Int>,
        word: String,
    ) {
        counts[word] = (counts[word] ?: 0) + 1
        dirty = true
    }

    private fun open(span: Span) {
        if (span.since != null) return
        span.since = ticks()
        span.shows++
        dirty = true
    }

    private fun close(span: Span) {
        val since = span.since ?: return
        span.millis += (ticks() - since).coerceAtLeast(0)
        span.since = null
        dirty = true
    }

    /** Adds what is in view up to now to its time, and keeps it open from now. */
    private fun settle() {
        val t = ticks()
        for (span in spans()) {
            val since = span.since ?: continue
            if (t > since) {
                span.millis += t - since
                dirty = true
            }
            span.since = t
        }
    }

    private fun spans() = listOf(home) + pages.values + tiles.values.map { it.span }

    /** After midnight: yesterday's file gets what was open up to now, and the counts start again from nothing. */
    private fun roll() {
        val today = today()
        if (today == day) return
        settle()
        if (dirty) write(day)
        day = today
        val inView = spans().filter { it.since != null }.toSet()
        home.reset(home in inView)
        pages.entries.removeAll { (_, span) -> span !in inView }
        pages.values.forEach { it.reset(true) }
        tiles.entries.removeAll { (_, tile) -> tile.span !in inView }
        tiles.values.forEach {
            it.span.reset(true)
            it.errors = 0
            it.taps.clear()
            it.acts.clear()
        }
        dirty = inView.isNotEmpty()
    }

    /** A span of a new day: still in view (one show of the new day) or not, with no time yet. */
    private fun Span.reset(inView: Boolean) {
        shows = if (inView) 1 else 0
        millis = 0
        if (!inView) since = null
    }

    private fun today(): String = Instant.ofEpochMilli(now()).atZone(zone()).toLocalDate().toString()

    private fun write(day: String): Boolean =
        runCatching {
            dir.mkdirs()
            val tmp = File(dir, "$day.json.tmp")
            tmp.writeText(json(day) + "\n")
            check(tmp.renameTo(File(dir, "$day.json")))
        }.isSuccess

    private fun json(day: String): String {
        fun n(v: Number): Value = Num(v.toDouble())

        fun span(s: Span) = mapOf("shows" to n(s.shows), "ms" to n(s.millis))

        fun counts(m: Map<String, Int>): Value = Obj(m.mapValues { n(it.value) })
        return Json.write(
            Obj(
                linkedMapOf(
                    "v" to n(VERSION),
                    "day" to Str(day),
                    "build" to n(build),
                    "updated" to n(now() / 1000),
                    "home" to Obj(span(home)),
                    "pages" to Obj(pages.entries.associate { (k, v) -> k.toString() to Obj(span(v)) }),
                    "tiles" to
                        Obj(
                            tiles.entries.associate { (k, t) ->
                                k to Obj(span(t.span) + mapOf("errors" to n(t.errors), "taps" to counts(t.taps), "acts" to counts(t.acts)))
                            },
                        ),
                ),
            ),
        ).orEmpty()
    }

    /**
     * Today's counts as the last run of the launcher left them (an update, a crash): they go on from there. A file of
     * another shape, or one that is not this version's, is left as it is and the day starts from nothing.
     */
    private fun load() {
        val file = File(dir, "$day.json")
        val read = runCatching { Json.parse(file.readText()) as? Obj }.getOrNull() ?: return
        if (read.int("v") != VERSION || (read.fields["day"] as? Str)?.v != day) return
        (read.fields["home"] as? Obj)?.let { home.take(it) }
        (read.fields["pages"] as? Obj)?.fields?.forEach { (k, v) ->
            val number = k.toIntOrNull() ?: return@forEach
            if (v is Obj) pages.getOrPut(number) { Span() }.take(v)
        }
        (read.fields["tiles"] as? Obj)?.fields?.forEach { (k, v) ->
            if (v !is Obj) return@forEach
            val tile = tile(k) ?: return@forEach
            tile.span.take(v)
            tile.errors = v.int("errors") ?: 0
            tile.taps.putAll(v.counts("taps", TAPS))
            tile.acts.putAll(v.counts("acts", ACTS + OTHER))
        }
    }

    private fun Span.take(o: Obj) {
        shows = o.int("shows") ?: 0
        millis = o.long("ms") ?: 0
    }

    private fun Obj.long(key: String): Long? = (fields[key] as? Num)?.v?.takeIf { it >= 0 && it < Long.MAX_VALUE.toDouble() }?.toLong()

    private fun Obj.int(key: String): Int? = long(key)?.takeIf { it <= Int.MAX_VALUE }?.toInt()

    /** The counts under [key] whose word is one of [words]: a file from another hand adds no word of its own. */
    private fun Obj.counts(
        key: String,
        words: Set<String>,
    ): Map<String, Int> {
        val o = fields[key] as? Obj ?: return emptyMap()
        return o.fields.keys.filter { it in words }.mapNotNull { k -> o.int(k)?.let { k to it } }.toMap()
    }

    private fun prune() {
        val days = dir.list().orEmpty().filter { DAY_FILE.matches(it) }.sorted()
        days.dropLast(KEEP).forEach { File(dir, it).delete() }
    }

    companion object {
        const val VERSION = 1

        /** Days of files kept on the phone. */
        const val KEEP = 35

        /** Where Linux sees [dir], from its home. */
        const val GUEST_DIR = ".config/omalauncher/usage"
        const val OTHER = "other"
        private const val NAME_MAX = 80
        private const val TILES_MAX = 200
        private val DAY_FILE = Regex("""\d{4}-\d{2}-\d{2}\.json""")

        /** What sends something off the phone, or to Linux on it. */
        private val SENDS = setOf("run", "post")

        /** What opens something over home. */
        private val OPENS = setOf("app", "open", "url", "androidApp", "androidIntent", "terminal", "notification", "install", "settings", "launcher", "ask", "share")

        /** What opens or closes the widget's own screen. */
        private val SCREENS = setOf("screen", "close")

        /** The action names a file may hold; any other name is [OTHER]. */
        val ACTS: Set<String> =
            SENDS + OPENS + SCREENS + setOf("speech", "haptic", "refresh", "notify", "copy", "media", "volume", "dnd", "torch", "sound", "web", "calendar", "location")

        /** What a tap did: the first of these that fits. "buzz" is a tap that only buzzed: a key that waits, or a refusal. */
        val TAPS: Set<String> = linkedSetOf("send", "open", "speech", "screen", "buzz", "local")

        /** One of [TAPS] for a tap whose handler ran the actions [acts] ([ACTS] words or [OTHER]). */
        fun tapKind(acts: Set<String>): String =
            when {
                acts.any { it in SENDS } -> "send"
                acts.any { it in OPENS } -> "open"
                "speech" in acts -> "speech"
                acts.any { it in SCREENS } -> "screen"
                acts == setOf("haptic") -> "buzz"
                else -> "local"
            }
    }
}
