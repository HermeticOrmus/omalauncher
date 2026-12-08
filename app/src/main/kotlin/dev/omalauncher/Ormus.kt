package dev.omalauncher

import android.content.Context
import android.util.Log
import dev.omalauncher.linux.Proot
import dev.omalauncher.storage.LauncherData
import dev.omalauncher.ui.home.TerminalTiles
import dev.omalauncher.widgets.lang.Global
import dev.omalauncher.widgets.lang.Json
import dev.omalauncher.widgets.lang.Program
import dev.omalauncher.widgets.lang.Value
import dev.omalauncher.widgets.lang.sha256Hex
import dev.omalauncher.widgets.runtime.Services
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import dev.omalauncher.linux.run
import java.io.File
import java.security.MessageDigest
import kotlin.concurrent.thread

/**
 * What makes this build Omalauncher Ormus rather than upstream's: its theme, home widgets, agent and the SSH bridge to
 * Sun. Everything Ormus-only lives here and in assets/ormus, so upstream changes rebase with one-line hooks to fix up.
 */
object Ormus {
    /** The default theme, in assets/ormus/themes: the Sun of the Ormus brand's seven planets (scripts/ormus-themes.py). */
    const val THEME = "ormus-sun"

    /**
     * Every theme in assets/ormus/themes, seeded into the user's themes so they show before Linux and need no
     * download: the seven planets of the brand, and the older aurum palette, which stays available.
     */
    val THEMES = listOf("ormus-sun", "ormus-moon", "ormus-mercury", "ormus-venus", "ormus-mars", "ormus-jupiter", "ormus-saturn", "ormus-aurum")

    /** The agent setup picks first, which becomes the bar's default. */
    const val AGENT = "grok"

    /**
     * Upstream's news: settings ask GitHub for upstream's releases (LauncherUpdates, foss) and fetch its developer's
     * announcements. This build updates through The Pass, and upstream's "update" points at its own app, another
     * package, so both ask nothing (Ormus, 2026-11-14: "Switch both off"). OrmusUpstreamNewsTest pins both guards.
     */
    const val UPSTREAM_NEWS = false

    /**
     * Whether the launcher counts how home is used, into a file a day on the phone ([OrmusUsage]): numbers, widget file
     * names and fixed words, never a value. Nothing is sent; sg reads the files over ssh for the nightly report (Ormus,
     * 2026-12-06: "Phone events, no words"). False turns every count off: no file is read or written.
     */
    const val USAGE_COUNTS = true

    /**
     * The phone's calendars are the today tile's, not the Linux guest's: the calendar permission is the whole app's, so
     * once allowed every guest process (an agent too) could read them all with `omalauncher calendar`. Off here, that
     * command answers "not allowed" (Ormus, 2026-11-14, after the review of the today tile 2.0). OrmusGuestCalendarTest
     * pins the guard.
     */
    const val GUEST_CALENDAR = false

    /**
     * The one widget that may read the phone's calendars: the today tile exactly as this build ships it. The widgets
     * folder is in the Linux guest's home, so a widget the guest writes (an agent) could otherwise read every calendar
     * once the app holds the permission; a changed today tile gets none either (review of the today tile 2.0).
     */
    const val CALENDAR_WIDGET = "80-today.owl"

    /** The calendar as a widget sees it when it may not read it: not granted, no events, and `gated`, so it can say why. */
    val NO_CALENDAR: Value = Json.parse("""{"granted": false, "gated": true, "events": []}""")

    /** Why owl-check gets no picture of a tile that reads the calendar: the picture would show the meetings in the guest's folder. */
    const val NO_CALENDAR_PREVIEW = "it reads the phone's calendar, and its picture would show the meetings"

    /** Whether the widget file [name], whose compiled text hashes to [hash], may read the calendars; [shipped] is the bundled today tile's hash. */
    fun calendarAllowed(
        name: String,
        hash: String?,
        shipped: String?,
    ): Boolean = name == CALENDAR_WIDGET && hash != null && shipped != null && hash == shipped

    /** The bundled today tile's SHA-256, read once; null when the build has none. */
    @Volatile private var shippedToday: String? = null

    private fun shippedTodayHash(context: Context): String? =
        shippedToday ?: runCatching { context.assets.open("ormus/widgets/$CALENDAR_WIDGET").use { sha256Hex(it.readBytes()) } }.getOrNull()?.also { shippedToday = it }

    /** [calendarAllowed] for one widget file, against the bundled today tile. */
    fun calendarOk(
        context: Context,
        name: String,
        hash: String?,
    ): Boolean = calendarAllowed(name, hash, shippedTodayHash(context))

    /** Whether [program] has an android.calendar source. */
    fun readsCalendar(program: Program): Boolean = program.globals.any { it is Global.Source && it.kind == "android.calendar" }

    /**
     * Whether a widget's new instance may take the values of the one it replaces (WidgetInstance.adopt copies sources by
     * name): never into one that may not read the calendar from one that read it, or a changed tile keeps the meetings.
     */
    fun mayAdopt(
        previous: Program,
        calendarOk: Boolean,
    ): Boolean = calendarOk || !readsCalendar(previous)

    /**
     * The gated calendar: [NO_CALENDAR] once, then open until the widget stops listening. It must not end: a widget's
     * source loop asks an android source again at once when its flow ends (WidgetInstance.start), so a flow of one value
     * asked again without rest on the main thread (review of e9304b3: 129,188 asks in 2 s).
     */
    fun noCalendar(): Flow<Value> =
        flow {
            emit(NO_CALENDAR)
            awaitCancellation()
        }

    /** [services] as they are when [allowed], else with android.calendar replaced by [noCalendar]. */
    fun gate(
        services: Services,
        allowed: Boolean,
    ): Services =
        if (allowed) {
            services
        } else {
            object : Services by services {
                override fun androidUpdates(name: String): Flow<Value>? = if (name == "calendar") noCalendar() else services.androidUpdates(name)
            }
        }

    /**
     * Swiping up on home until the gesture settings say otherwise (style.toml's gestures.swipe-up): the letter rail
     * opens apps, so up and down move through spaces, and the drawer opens from the bar.
     */
    const val SWIPE_UP = "spaces"

    /**
     * Apps the recent strip starts with on every page of every space, whatever was opened last: Ormus said "I want to be
     * able to open mercurio from anywhere", and Mercurio and WhatsApp are most of his phone. By package, the first of
     * each line that's installed (Mercurio's release build before its debug one).
     */
    val STRIP_FIRST = listOf(listOf("solutions.ormus.logos", "solutions.ormus.logos.debug"), listOf("com.whatsapp"))

    /**
     * Home's spaces (Ormus, 2026-12-08), in the order a swipe down steps through them (and wraps). What each is for:
     * - now: what needs him now;
     * - knowledge: what he learns;
     * - happiness: his life and people;
     * - continence: restraint, his limits;
     * - perseverance: the long builds;
     * - justice: what he owes others, Raven and clients;
     * - generosity: what he gives;
     * - truth: measured state;
     * - good: the core question, does this empower or extract.
     * Lowercase here and in layout.toml; the space flash and the list of spaces show them in capitals, as he wrote them.
     * A page number carries its space, a hundred each: a space's tile pages count up from its first page (now 1,
     * knowledge 101, happiness 201, ...), and its faces' pages count down from just left of it (now's 0, -1, ... as
     * upstream; knowledge's 100 down to 51), so saved layouts need nothing new. Swiping up goes to the next space, down
     * to the one before; Home on home goes back to now. The spaces before were the workboards (now, raven, ormus,
     * alqvimia, clients, mercury, more): a home laid out under them is moved over once, see OrmusVirtues.
     */
    val SPACES = listOf("now", "knowledge", "happiness", "continence", "perseverance", "justice", "generosity", "truth", "good")
    const val SPACE_PAGES = 100

    /** Page numbers a space keeps left of its first page, for its faces. */
    const val FACE_PAGES = 50

    fun spaceOf(page: Int) = Math.floorDiv(page - 1 + FACE_PAGES, SPACE_PAGES).coerceIn(0, SPACES.lastIndex)

    fun firstPage(space: Int) = space * SPACE_PAGES + 1

    /** Left of its space's first page: a face's place, never a tile's (upstream's pages left of page 1, in each space). */
    fun isFacePage(page: Int) = page < firstPage(spaceOf(page))

    /**
     * Page numbers for pages in order, in [spaces] and with [tiles] saying which hold tiles. Each space is numbered on
     * its own, as upstream numbers home: its first page of tiles is the space's first page, the ones before it count down
     * from just left of it and the rest count up.
     */
    fun pageNumbers(
        spaces: List<Int>,
        tiles: List<Boolean>,
    ): List<Int> {
        val within = IntArray(spaces.size)
        val count = HashMap<Int, Int>()
        val first = HashMap<Int, Int>()
        spaces.forEachIndexed { i, space ->
            within[i] = count.getOrDefault(space, 0)
            count[space] = within[i] + 1
            if (tiles[i] && space !in first) first[space] = within[i]
        }
        return spaces.indices.map { i -> firstPage(spaces[i]) + within[i] - (first[spaces[i]] ?: count.getValue(spaces[i])) }
    }

    /**
     * Upstream's home widgets this build leaves off home; assets/ormus/widgets takes their place. keybar.owl too: the
     * build seeds its own [KEYBAR_ASSET] there instead, so one file never has two sources.
     */
    val HIDDEN_WIDGETS = setOf("10-today.owl", "20-fetch.owl", "50-koi.owl", "60-owl.owl", "keybar.owl")

    /**
     * The key bar this build ships, in place of upstream's: the stock keys plus an agent page (1, 2, 3, enter, shift+tab,
     * ctrl+c and hc attach's detach) and a page of shell ctrl keys. It seeds keybar.owl through assets/ormus/widgets, and
     * is .stock-keybar.owl too, so the fallback and settings' "back to stock" give this bar, not upstream's.
     */
    const val KEYBAR_ASSET = "ormus/widgets/keybar.owl"

    /** Whether a Linux window is a terminal: plain foot, one [Runtime.terminal] started ([launched]), or a home tile's. */
    fun isTerminalWindow(
        appId: String,
        launched: Boolean,
    ) = appId == "foot" || launched || appId.startsWith(TerminalTiles.APP_ID_PREFIX)

    /**
     * Whether a Linux window shows the extra keys under it. Upstream shows them only over a docked soft keyboard
     * ([keyboardPx] > 0). This build keeps them on in a terminal with the keyboard down too, as Mercurio's bar is, so
     * an agent behind `hc attach` gets its answer keys (1, 2, 3, enter) without the keyboard. Not with a hardware
     * keyboard in, which has these keys already.
     */
    fun windowKeysShown(
        keyboardPx: Int,
        terminal: Boolean,
        hardwareKeyboard: Boolean,
    ) = keyboardPx > 0 || (terminal && !hardwareKeyboard)

    /** Beside a seeded theme's colors.toml: the hash of the colors it was seeded from. A dotfile, so Linux never gets it. */
    const val SEED_STAMP = ".ormus-seed"

    /** The stamp of [colors], the bytes of a bundled theme's colors.toml. */
    fun stampOf(colors: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(colors).joinToString("") { "%02x".format(it) }

    /**
     * Whether [dir], a seeded copy of a theme, is out of date with the bundled [colors]: no colors, no stamp, or a stamp of
     * other colors. A regenerated theme (scripts/ormus-themes.py) reaches an installed phone this way.
     */
    fun needsSeed(
        dir: File,
        colors: ByteArray,
    ): Boolean = !File(dir, "colors.toml").isFile || runCatching { File(dir, SEED_STAMP).readText().trim() }.getOrNull() != stampOf(colors)

    /** Copies the Ormus themes into the user's themes, each when it is missing or out of date; a half-copied one never counts, as it's renamed in whole. */
    fun seedTheme(context: Context) {
        val themes = LauncherData.userThemesDir(context)
        for (name in THEMES) {
            val dir = File(themes, name)
            val colors = context.assets.open("ormus/themes/$name/colors.toml").use { it.readBytes() }
            if (!needsSeed(dir, colors)) continue
            val tmp = File(themes, ".$name.tmp")
            tmp.deleteRecursively()
            copyAssets(context, "ormus/themes/$name", tmp)
            File(tmp, SEED_STAMP).writeText(stampOf(colors))
            dir.deleteRecursively()
            if (!tmp.renameTo(dir)) Log.w("ormus", "couldn't seed the $name theme")
        }
    }

    private fun copyAssets(
        context: Context,
        path: String,
        target: File,
    ) {
        val children = context.assets.list(path).orEmpty()
        if (children.isEmpty()) {
            target.parentFile?.mkdirs()
            context.assets.open(path).use { input -> target.outputStream().use { input.copyTo(it) } }
            return
        }
        for (child in children) copyAssets(context, "$path/$child", File(target, child))
    }
}

/**
 * Keeps sshd running in Linux on port 2223 for the keys in assets/ormus/authorized_keys, so Sun reaches this phone over
 * Tailscale, and sets up `ssh sun` and `mosh sun` (assets/ormus/bridge.sh). Supervised like PulseAudio in AudioBridge:
 * guest processes die with their proot, so a daemonizing sshd wouldn't outlive the command that started it.
 */
class OrmusBridge(
    private val context: Context,
    private val proot: Proot,
) {
    private var started = false

    fun start() {
        if (started) return
        started = true
        thread(name = "ormus-bridge", isDaemon = true) { supervise() }
    }

    private fun supervise() {
        var backoff = 2000L
        while (true) {
            val code =
                runCatching {
                    for (name in listOf("bridge.sh", "authorized_keys", "notif-score")) {
                        proot.hostFile("/tmp/ormus-$name").writeBytes(context.assets.open("ormus/$name").use { it.readBytes() })
                    }
                    proot.run("exec sh /tmp/ormus-bridge.sh /tmp/ormus-authorized_keys") { Log.i(TAG, it) }
                }.getOrElse {
                    Log.w(TAG, "bridge couldn't start", it)
                    -1
                }
            // Installing openssh can lose the race for pacman's lock to the launcher's own updates; the next try wins.
            Log.w(TAG, "bridge exited $code; restarting in ${backoff / 1000} s")
            Thread.sleep(backoff)
            backoff = (backoff * 2).coerceAtMost(MAX_BACKOFF_MS)
        }
    }

    private companion object {
        const val TAG = "ormus-bridge"
        const val MAX_BACKOFF_MS = 5 * 60_000L
    }
}
