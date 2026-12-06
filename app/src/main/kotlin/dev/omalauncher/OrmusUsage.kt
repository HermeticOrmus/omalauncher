package dev.omalauncher

import android.os.SystemClock
import dev.omalauncher.widgets.lang.Json
import dev.omalauncher.widgets.lang.Num
import dev.omalauncher.widgets.lang.Obj
import dev.omalauncher.widgets.lang.Str
import dev.omalauncher.widgets.lang.Value
import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.time.ZoneId

/**
 * Omalauncher Ormus: counts of how home is used, kept on the phone, so that a nightly report on sg can say which tiles
 * earn their place and where a tap is lost (Ormus, 2026-12-06: "I want to upgrade the system every night based on how
 * am I using it"; what may be recorded, his pick: "Phone events, no words").
 *
 * One file a day. The launcher keeps its own in [dir], which nothing else can reach, and goes on from it after a
 * restart. Each time it writes one, it puts a copy in [out], which Linux sees as ~/.config/omalauncher/usage/<day>.json.
 * It never reads [out]: what Linux writes there changes no count. The launcher sends the files nowhere; sg reads the
 * copies over ssh, as it reads the widget files. The newest [KEEP] days stay in both.
 *
 * A file holds numbers, the file names of widgets, page numbers and the fixed words of [ACTS] and [TAPS], and nothing
 * else: never a value that a widget showed, got, sent or was told, never an app's name, never a key that was pressed.
 * An action's arguments never get here, only its name, and a name outside [ACTS] counts as "other".
 *
 * - home: how often home came into view and for how long (also while a panel or the drawer lies over it);
 * - pages: the same for each home page, by its number (a page number carries its space, [Ormus.SPACE_PAGES] each);
 * - tiles: for each widget file, how often and how long its tile was in view while home was (so never longer than
 *   home), its taps by what they did ([TAPS]), the actions it ran by name ([ACTS], from taps and triggers alike) and
 *   its runtime errors as a number.
 *
 * Times are measured on [ticks] (time since boot, sleep counted) and added up to milliseconds. What is still in view is
 * added up to the moment of each [save], so a launcher that is killed loses at most the counts since the last one.
 * After midnight the counts start again in the new day's file. What is in view over midnight is cut at the first count
 * or save after it, so the old day can get up to a minute of the new one. A clock that goes back to a day goes on
 * with that day's file.
 *
 * The count functions only change numbers in memory. [save] alone touches the disk; call it off the main thread.
 */
class OrmusUsage(
    private val dir: File,
    private val out: File,
    private val build: Int,
    /** Wall time in milliseconds, for the day a count belongs to. */
    private val now: () -> Long = System::currentTimeMillis,
    /** Milliseconds that only go forward, for how long something was in view. */
    private val ticks: () -> Long = SystemClock::elapsedRealtime,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) {
    private class Seen {
        var shows = 0
        var ms = 0L

        fun add(other: Seen) {
            shows = plus(shows, other.shows)
            ms += other.ms
        }

        val none get() = shows == 0 && ms == 0L
    }

    private class Tile {
        val seen = Seen()
        var errors = 0
        val taps = sortedMapOf<String, Int>()
        val acts = sortedMapOf<String, Int>()

        fun add(other: Tile) {
            seen.add(other.seen)
            errors = plus(errors, other.errors)
            other.taps.forEach { (k, v) -> taps[k] = plus(taps[k] ?: 0, v) }
            other.acts.forEach { (k, v) -> acts[k] = plus(acts[k] ?: 0, v) }
        }

        val none get() = seen.none && errors == 0 && taps.isEmpty() && acts.isEmpty()
    }

    /** The counts of one day. */
    private class Day(
        val day: String,
    ) {
        val home = Seen()
        val pages = sortedMapOf<Int, Seen>()
        val tiles = sortedMapOf<String, Tile>()

        /** Whether the launcher's own file of this day, if there is one, is added in already. */
        var merged = false
        var readTries = 0

        fun page(number: Int): Seen? = pages[number] ?: if (pages.size < PAGES_MAX) Seen().also { pages[number] = it } else null

        fun tile(name: String): Tile? = tiles[name] ?: if (tiles.size < TILES_MAX) Tile().also { tiles[name] = it } else null

        fun add(other: Day) {
            home.add(other.home)
            other.pages.forEach { (k, v) -> page(k)?.add(v) }
            other.tiles.forEach { (k, v) -> tile(k)?.add(v) }
        }
    }

    /** Guards every count. Nothing slow happens under it: no file is read or written. */
    private val lock = Any()

    /** One [save] at a time. */
    private val io = Any()

    private var cur = Day(today())

    /** Days that ended and are not on the disk yet, oldest first. */
    private val ended = ArrayDeque<Day>()
    private var dirty = false

    /** [ticks] when home came into view; null while it is out of view. */
    private var homeSince: Long? = null
    private var page = 1
    private var pageSince: Long? = null

    /** The tiles the launcher says are in view, and since when each is counted (only while home is in view). */
    private val wanted = sortedSetOf<String>()
    private val tileSince = HashMap<String, Long>()

    /** The widget whose tap handler runs now, and the actions it ran so far. */
    private var tapOf: String? = null
    private val tapActs = mutableSetOf<String>()

    /** Each tile's last counted tap kind, with its day: what a long press after a counted press takes over. */
    private val lastKind = mutableMapOf<String, Pair<String, String>>()

    /** Home came into view, or went out of it; then no page and no tile is counted either. */
    fun home(shown: Boolean) {
        synchronized(lock) {
            roll()
            val t = ticks()
            if (shown && homeSince == null) {
                homeSince = t
                cur.home.shows++
                openPage(t)
                wanted.forEach { openTile(it, t) }
            } else if (!shown && homeSince != null) {
                settle(t)
                homeSince = null
                pageSince = null
                tileSince.clear()
            }
        }
    }

    /** The home page on screen is now [number]. Counted only while home is in view. */
    fun page(number: Int) {
        synchronized(lock) {
            roll()
            if (number == page) return
            val t = ticks()
            settle(t)
            page = number
            if (homeSince != null) openPage(t)
        }
    }

    /** The tile of [widget] came into view, or went out of it. */
    fun tile(
        widget: String,
        shown: Boolean,
    ) {
        synchronized(lock) {
            roll()
            val name = name(widget)
            val t = ticks()
            if (shown) {
                if (wanted.size >= TILES_MAX && name !in wanted) return
                wanted += name
                if (homeSince != null) openTile(name, t)
            } else {
                wanted -= name
                val since = tileSince.remove(name) ?: return
                add(cur.tile(name)?.seen, since, t)
            }
        }
    }

    /**
     * Runs the handler of a tap, a long press, a key press or the end of a drag of [widget], and counts it once by the
     * actions the handler ran, as one of [TAPS]. A handler runs to its end on the thread that calls this, so every
     * action in between is its own.
     *
     * [again]: the handler is the long press of a touch whose press was counted already (a key with a press and a long
     * press, no tap, like the key bar's Hold). It adds no count: when the press only buzzed and the long press did more,
     * it moves that touch's count from "buzz" to its own kind, so a held Hold that sent a key is "local". A press that
     * did more keeps its kind.
     */
    fun tap(
        widget: String,
        again: Boolean = false,
        handler: () -> Unit,
    ) {
        val name = name(widget)
        synchronized(lock) {
            tapOf = name
            tapActs.clear()
        }
        try {
            handler()
        } finally {
            synchronized(lock) {
                roll()
                val kind = tapKind(tapActs)
                cur.tile(name)?.let { tile ->
                    if (!again) {
                        count(tile.taps, kind)
                        lastKind[name] = cur.day to kind
                    } else {
                        val before = lastKind[name]?.takeIf { it.first == cur.day }?.second
                        if (before == "buzz" && kind != "buzz" && (tile.taps[before] ?: 0) > 0) {
                            tile.taps[before] = tile.taps.getValue(before) - 1
                            count(tile.taps, kind)
                            lastKind[name] = cur.day to kind
                        }
                    }
                }
                tapOf = null
                tapActs.clear()
            }
        }
    }

    /** [widget] ran the action [name] (run, post, url, haptic, ...): its name only, never what it was given. */
    fun act(
        widget: String,
        name: String,
    ) {
        synchronized(lock) {
            roll()
            val tile = name(widget)
            val word = if (name in ACTS) name else OTHER
            cur.tile(tile)?.let { count(it.acts, word) }
            if (tapOf == tile) tapActs += word
        }
    }

    /** [widget] reported a runtime error. What it said stays in the launcher. */
    fun error(widget: String) {
        synchronized(lock) {
            roll()
            cur.tile(name(widget))?.let {
                it.errors = plus(it.errors, 1)
                dirty = true
            }
        }
    }

    /**
     * Writes what changed since the last time: each file whole or not at all (a temp file, then a rename), first the
     * launcher's own, then the copy for Linux. False when the launcher's own file could not be written; the counts
     * stay in memory and the next save tries again. Reads and writes files: not for the main thread.
     */
    fun save(): Boolean =
        synchronized(io) {
            // Days that ended first, oldest first: while one of them waits, today's file waits too, so a day's file
            // always gets its counts in the order they were made.
            lateinit var today: Day
            while (true) {
                // Today is taken in the same breath that finds no ended day: a day that ends after this is seen below.
                val old = synchronized(lock) { roll().let { ended.firstOrNull().also { if (it == null) today = cur } } } ?: break
                if (!merge(old)) return false
                val text = synchronized(lock) { json(old) }
                if (!write(old.day, text)) return false
                synchronized(lock) { ended.remove(old) }
            }
            if (!merge(today)) return false
            val text =
                synchronized(lock) {
                    roll()
                    if (cur !== today || ended.isNotEmpty()) return false // midnight came in between: the next save
                    settle(ticks())
                    if (!dirty) return true
                    dirty = false
                    json(today)
                }
            if (!write(today.day, text)) {
                // Midnight can have come while the file was written: then the day waits with the ended ones.
                synchronized(lock) { if (cur === today) dirty = true else if (today !in ended) ended.addFirst(today) }
                return false
            }
            prune(dir)
            if (!linked(out)) prune(out)
            true
        }

    /** The counts of one widget, for its running instance. */
    inner class Of(
        private val widget: String,
    ) {
        fun shown(shown: Boolean) = tile(widget, shown)

        fun tap(handler: () -> Unit) = tap(widget, false, handler)

        fun tapAgain(handler: () -> Unit) = tap(widget, true, handler)

        fun act(name: String) = act(widget, name)

        fun error() = error(widget)
    }

    fun of(widget: String) = Of(widget)

    /** A widget file's name, which the user or an agent chose: kept short, and no path. */
    private fun name(widget: String) = widget.substringAfterLast('/').take(NAME_MAX)

    private fun count(
        counts: MutableMap<String, Int>,
        word: String,
    ) {
        counts[word] = plus(counts[word] ?: 0, 1)
        dirty = true
    }

    private fun openPage(t: Long) {
        pageSince = t
        cur.page(page)?.let { it.shows++ }
        dirty = true
    }

    private fun openTile(
        name: String,
        t: Long,
    ) {
        if (name in tileSince) return
        tileSince[name] = t
        cur.tile(name)?.let { it.seen.shows++ }
        dirty = true
    }

    private fun add(
        seen: Seen?,
        since: Long,
        t: Long,
    ) {
        if (seen == null || t <= since) return
        seen.ms += t - since
        dirty = true
    }

    /** Adds what is in view up to [t] to its time, and counts it from [t] on. */
    private fun settle(t: Long) {
        homeSince?.let {
            add(cur.home, it, t)
            homeSince = t
        }
        pageSince?.let {
            add(cur.page(page), it, t)
            pageSince = t
        }
        for (entry in tileSince) {
            add(cur.tile(entry.key)?.seen, entry.value, t)
            entry.setValue(t)
        }
    }

    /**
     * On another day than the counts': that day gets what was in view up to now and waits in [ended] for the next
     * save; the counts start again from nothing, with one show for each thing still in view.
     */
    private fun roll() {
        val today = today()
        if (today == cur.day) return
        settle(ticks())
        if (dirty) ended += cur // with nothing new, the day's file is right as it is
        while (ended.size > ENDED_MAX) ended.removeFirst() // the disk refused every save for days
        cur = Day(today)
        if (homeSince != null) cur.home.shows = 1
        if (pageSince != null) cur.page(page)?.shows = 1
        tileSince.keys.forEach { cur.tile(it)?.seen?.shows = 1 }
        dirty = homeSince != null || tileSince.isNotEmpty()
    }

    private fun today(): String = Instant.ofEpochMilli(now()).atZone(zone()).toLocalDate().toString()

    /**
     * Adds the launcher's own file of [day]'s date, as an earlier run left it, to [day]'s counts: once. False when the
     * file is there and could not be read: then nothing is written over it, and the next save tries again, [READ_TRIES]
     * times at most (after that the day's counts in memory are worth more than a file nobody can read).
     */
    private fun merge(day: Day): Boolean {
        if (synchronized(lock) { day.merged }) return true
        val file = File(dir, "${day.day}.json")
        val text = if (file.exists() && file.length() <= FILE_MAX) runCatching { file.readText() }.getOrNull() else ""
        synchronized(lock) {
            if (day.merged) return true
            if (text == null && ++day.readTries < READ_TRIES) return false
            text?.let { read(day.day, it) }?.let(day::add)
            day.merged = true
        }
        return true
    }

    /**
     * [text] as the launcher's own file of [day], which decides the result, then as the copy for Linux. Both temp
     * files are in the launcher's own folder: a link that Linux puts in [out] is replaced by the rename, never written
     * through. A copy that cannot be put there (Linux made a folder of that name) is tried again with the next change.
     */
    private fun write(
        day: String,
        text: String,
    ): Boolean {
        fun put(target: File): Boolean =
            runCatching {
                target.parentFile?.mkdirs()
                dir.mkdirs()
                val tmp = File(dir, "$day.tmp")
                try {
                    tmp.writeText(text)
                    tmp.renameTo(target)
                } finally {
                    tmp.delete() // gone already after a rename; left over after a write that failed
                }
            }.getOrDefault(false)
        if (!put(File(dir, "$day.json"))) return false
        if (!linked(out)) put(File(out, "$day.json"))
        return true
    }

    private fun json(day: Day): String {
        fun n(v: Number): Value = Num(v.toDouble())

        fun seen(s: Seen) = mapOf("shows" to n(s.shows), "ms" to n(s.ms))

        fun counts(m: Map<String, Int>): Value = Obj(m.mapValues { n(it.value) })
        return Json
            .write(
                Obj(
                    linkedMapOf(
                        "v" to n(VERSION),
                        "day" to Str(day.day),
                        "build" to n(build),
                        "updated" to n(now() / 1000),
                        "home" to Obj(seen(day.home)),
                        "pages" to Obj(day.pages.filterValues { !it.none }.entries.associate { (k, v) -> k.toString() to Obj(seen(v)) }),
                        "tiles" to
                            Obj(
                                day.tiles.filterValues { !it.none }.entries.associate { (k, t) ->
                                    k to Obj(seen(t.seen) + mapOf("errors" to n(t.errors), "taps" to counts(t.taps), "acts" to counts(t.acts)))
                                },
                            ),
                    ),
                ),
            ).orEmpty() + "\n"
    }

    /**
     * The counts in [text], the launcher's own file of [day] as an earlier run left it (an update, a crash, a clock set
     * back); null when it is of another shape, version or day.
     */
    private fun read(
        day: String,
        text: String,
    ): Day? {
        val read = runCatching { Json.parse(text) as? Obj }.getOrNull() ?: return null
        if (read.int("v") != VERSION || (read.fields["day"] as? Str)?.v != day) return null
        val kept = Day(day)
        (read.fields["home"] as? Obj)?.let { kept.home.take(it) }
        (read.fields["pages"] as? Obj)?.fields?.forEach { (k, v) ->
            val number = k.toIntOrNull() ?: return@forEach
            if (v is Obj) kept.page(number)?.take(v)
        }
        (read.fields["tiles"] as? Obj)?.fields?.forEach { (k, v) ->
            if (v !is Obj || k != name(k) || k.isEmpty()) return@forEach
            val tile = kept.tile(k) ?: return@forEach
            tile.seen.take(v)
            tile.errors = v.int("errors") ?: 0
            tile.taps.putAll(v.counts("taps", TAPS))
            tile.acts.putAll(v.counts("acts", ACTS + OTHER))
        }
        return kept
    }

    private fun Seen.take(o: Obj) {
        shows = o.int("shows") ?: 0
        ms = o.long("ms") ?: 0
    }

    private fun Obj.long(key: String): Long? = (fields[key] as? Num)?.v?.takeIf { it >= 0 && it <= MS_MAX }?.toLong()

    private fun Obj.int(key: String): Int? = long(key)?.takeIf { it <= Int.MAX_VALUE }?.toInt()

    /** The counts under [key] whose word is one of [words]: no other word is taken from a file. */
    private fun Obj.counts(
        key: String,
        words: Set<String>,
    ): Map<String, Int> {
        val o = fields[key] as? Obj ?: return emptyMap()
        return o.fields.keys.filter { it in words }.mapNotNull { k -> o.int(k)?.let { k to it } }.toMap()
    }

    /** [folder] itself is a link: then nothing is put into it or removed from it, wherever it points. */
    private fun linked(folder: File) = Files.isSymbolicLink(folder.toPath())

    /** Keeps the newest [KEEP] day files of [folder]; any other file there is not touched. */
    private fun prune(folder: File) {
        val days = folder.list().orEmpty().filter { DAY_FILE.matches(it) }.sorted()
        days.dropLast(KEEP).forEach { File(folder, it).delete() }
    }

    companion object {
        const val VERSION = 1

        /** Days of files kept on the phone. */
        const val KEEP = 35

        /** Where Linux sees the copies, from its home. */
        const val GUEST_DIR = ".config/omalauncher/usage"
        const val OTHER = "other"
        private const val NAME_MAX = 80
        private const val TILES_MAX = 200
        private const val PAGES_MAX = 200
        private const val ENDED_MAX = 7
        private const val FILE_MAX = 1_000_000L
        private const val READ_TRIES = 3

        /** More milliseconds than a file can honestly hold (about 30 years); a bigger number is not one of ours. */
        private const val MS_MAX = 1e12
        private val DAY_FILE = Regex("""\d{4}-\d{2}-\d{2}\.json""")

        /** A count that stops at the largest number instead of turning negative. */
        private fun plus(
            a: Int,
            b: Int,
        ): Int = (a.toLong() + b).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

        /** What sends something off the phone, or to Linux on it. */
        private val SENDS = setOf("run", "post", "send")

        /** What opens something over home. */
        private val OPENS = setOf("app", "open", "url", "androidApp", "androidIntent", "terminal", "notification", "install", "settings", "launcher", "ask", "share", "appAction", "pickImages")

        /** What opens or closes the widget's own screen. */
        private val SCREENS = setOf("screen", "close")

        /** The action names a file may hold; any other name is [OTHER]. */
        val ACTS: Set<String> =
            SENDS + OPENS + SCREENS + setOf("speech", "haptic", "refresh", "notify", "copy", "media", "volume", "dnd", "torch", "sound", "web", "calendar", "location")

        /** What a tap did: the first of these that fits. "buzz" is a tap that only buzzed: a key that waits, or a refusal. */
        val TAPS: Set<String> = linkedSetOf("send", "open", "speech", "screen", "buzz", "local")

        /**
         * Whether a key's press is counted as the touch: only where the same key has no tap, which counts itself. So a
         * short touch on a key with a press and a long press (the key bar's Hold) counts, at its press.
         */
        fun pressCounts(hasTap: Boolean) = !hasTap

        /** Whether a long press is counted: not where the same touch was counted at its press already. */
        fun longPressCounts(
            hasPress: Boolean,
            hasTap: Boolean,
        ) = !(hasPress && pressCounts(hasTap))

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
