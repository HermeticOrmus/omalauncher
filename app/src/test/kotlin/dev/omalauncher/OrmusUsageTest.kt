package dev.omalauncher

import dev.omalauncher.widgets.lang.Compiler
import dev.omalauncher.widgets.lang.Json
import dev.omalauncher.widgets.lang.Num
import dev.omalauncher.widgets.lang.Obj
import dev.omalauncher.widgets.lang.Str
import dev.omalauncher.widgets.runtime.Services
import dev.omalauncher.widgets.runtime.WidgetInstance
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.lang.reflect.Proxy
import java.nio.file.Files
import java.time.ZoneId

/**
 * The usage counts of Omalauncher Ormus (OrmusUsage): what a day's file holds and, as much, what it never holds (Ormus,
 * 2026-12-06: "Phone events, no words"). The clocks are the test's own: [wall] for the day, [tick] for durations.
 */
class OrmusUsageTest {
    private val dir = Files.createTempDirectory("oma-usage").toFile()
    private var wall = 1_796_580_000_000L // 2026-12-06 in UTC, well inside the day
    private var tick = 5_000L

    private fun usage(build: Int = 58) = OrmusUsage(dir, build, { wall }, { tick }, { ZoneId.of("UTC") })

    private fun pass(millis: Long) {
        wall += millis
        tick += millis
    }

    private fun file(day: String = "2026-12-06") = File(dir, "$day.json")

    private fun read(day: String = "2026-12-06") = Json.parse(file(day).readText()) as Obj

    private fun Obj.at(vararg path: String): Any? {
        var v: Any? = this
        for (key in path) v = (v as? Obj)?.fields?.get(key)
        return (v as? Num)?.v?.toLong() ?: (v as? Str)?.v ?: v
    }

    @After fun clean() {
        dir.deleteRecursively()
    }

    @Test fun theDayOfTheTestClockIsTheOneTheTestsName() {
        usage().apply { home(true) }.save()
        assertEquals(listOf("2026-12-06.json"), dir.list()!!.toList())
    }

    @Test fun homeAPageAndATileGetTheTimeTheyWereInView() {
        val u = usage()
        u.home(true)
        u.tile("32-decisions.owl", true)
        pass(4_000)
        u.tile("32-decisions.owl", false)
        pass(6_000)
        u.home(false)
        pass(60_000) // out of view: nobody's time
        assertTrue(u.save())
        val d = read()
        assertEquals(10_000L, d.at("home", "ms"))
        assertEquals(1L, d.at("home", "shows"))
        assertEquals(10_000L, d.at("pages", "1", "ms"))
        assertEquals(4_000L, d.at("tiles", "32-decisions.owl", "ms"))
        assertEquals(1L, d.at("tiles", "32-decisions.owl", "shows"))
    }

    @Test fun aTileStillInViewWhenHomeLeavesStopsThere() {
        // The tile's own "out of view" can come late or never (a widget file deleted while it showed).
        val u = usage()
        u.home(true)
        u.tile("a.owl", true)
        pass(3_000)
        u.home(false)
        pass(50_000)
        u.save()
        assertEquals(3_000L, read().at("tiles", "a.owl", "ms"))
    }

    @Test fun theTimeGoesToThePageOnScreenAndToNoPageWhileHomeIsHidden() {
        val u = usage()
        u.page(101) // set while home is hidden: no time, no show
        pass(9_000)
        u.home(true)
        pass(2_000)
        u.page(102)
        pass(5_000)
        u.page(102) // the same page again is no new show
        pass(1_000)
        u.home(false)
        u.save()
        val d = read()
        assertEquals(2_000L, d.at("pages", "101", "ms"))
        assertEquals(1L, d.at("pages", "101", "shows"))
        assertEquals(6_000L, d.at("pages", "102", "ms"))
        assertEquals(1L, d.at("pages", "102", "shows"))
        assertEquals(8_000L, d.at("home", "ms"))
        assertNull("page 1 was never on screen", d.at("pages", "1"))
    }

    @Test fun aTapIsCountedByWhatItsHandlerDid() {
        val u = usage()
        u.tap("t.owl") { u.act("t.owl", "haptic") } // a key that waits: it only buzzed
        u.tap("t.owl") {
            u.act("t.owl", "haptic")
            u.act("t.owl", "run")
        }
        u.tap("t.owl") { u.act("t.owl", "androidApp") }
        u.tap("t.owl") { u.act("t.owl", "speech") }
        u.tap("t.owl") { u.act("t.owl", "screen") }
        u.tap("t.owl") {} // changed its own state only
        u.tap("t.owl") {
            u.act("t.owl", "haptic")
            u.act("t.owl", "refresh")
        }
        u.save()
        val taps = (read().at("tiles", "t.owl", "taps") as Obj).fields.mapValues { (it.value as Num).v.toInt() }
        assertEquals(mapOf("buzz" to 1, "send" to 1, "open" to 1, "speech" to 1, "screen" to 1, "local" to 2), taps)
        assertEquals(7, taps.values.sum())
    }

    @Test fun anActionOutsideATapIsNoTapAndAnotherWidgetsActionIsNotThisTaps() {
        val u = usage()
        u.act("t.owl", "run") // from a trigger
        u.tap("t.owl") { u.act("other.owl", "run") }
        u.save()
        val d = read()
        assertEquals(1L, d.at("tiles", "t.owl", "acts", "run"))
        assertEquals(1L, d.at("tiles", "t.owl", "taps", "local"))
        assertNull(d.at("tiles", "t.owl", "taps", "send"))
        assertEquals(1L, d.at("tiles", "other.owl", "acts", "run"))
        assertEquals("no tap of its own", Obj(emptyMap()), d.at("tiles", "other.owl", "taps"))
    }

    @Test fun aHandlerThatThrowsIsStillOneTapAndTheNextTapStartsClean() {
        val u = usage()
        runCatching { u.tap("t.owl") { u.act("t.owl", "run"); error("boom") } }
        u.tap("t.owl") {}
        u.save()
        assertEquals(1L, read().at("tiles", "t.owl", "taps", "send"))
        assertEquals(1L, read().at("tiles", "t.owl", "taps", "local"))
    }

    @Test fun everyWordInAFileIsOneOfTheFixedWords() {
        val u = usage()
        u.home(true)
        u.tile("t.owl", true)
        for (name in OrmusUsage.ACTS + listOf("pressKey", "typeText", "pasteText", "a name nobody knows", "")) u.tap("t.owl") { u.act("t.owl", name) }
        u.error("t.owl")
        u.save()
        val d = read()
        assertEquals(setOf("v", "day", "build", "updated", "home", "pages", "tiles"), d.fields.keys)
        val tile = d.at("tiles", "t.owl") as Obj
        assertEquals(setOf("shows", "ms", "errors", "taps", "acts"), tile.fields.keys)
        assertTrue((tile.fields["taps"] as Obj).fields.keys.all { it in OrmusUsage.TAPS })
        assertTrue((tile.fields["acts"] as Obj).fields.keys.all { it in OrmusUsage.ACTS + OrmusUsage.OTHER })
        // The keys of the key bar and anything unknown are "other": a file never says which.
        assertEquals(5L, d.at("tiles", "t.owl", "acts", "other"))
        assertEquals(1L, d.at("tiles", "t.owl", "errors"))
        assertEquals(58L, d.at("build"))
    }

    @Test fun aWidgetsNameIsItsFileNameCutShort() {
        val u = usage()
        u.error("some/folder/" + "n".repeat(300) + ".owl")
        u.save()
        val names = (read().at("tiles") as Obj).fields.keys
        assertEquals(1, names.size)
        assertTrue(names.single().length <= 80 && '/' !in names.single())
    }

    @Test fun whatIsInViewIsAddedAtEachSaveSoAKilledLauncherLosesLittle() {
        val u = usage()
        u.home(true)
        u.tile("a.owl", true)
        pass(7_000)
        u.save()
        assertEquals(7_000L, read().at("tiles", "a.owl", "ms"))
        pass(2_000)
        // The process dies here with no "out of view". The next one goes on from the file.
        val next = usage()
        next.home(true)
        pass(1_000)
        next.home(false)
        next.save()
        val d = read()
        assertEquals("the 2 s after the last save are lost, nothing else", 7_000L, d.at("tiles", "a.owl", "ms"))
        assertEquals(8_000L, d.at("home", "ms"))
        assertEquals(2L, d.at("home", "shows"))
    }

    @Test fun aSaveWithNothingNewWritesNothing() {
        val u = usage()
        u.error("a.owl")
        u.save()
        val first = file().readText()
        pass(90_000) // `updated` would change
        assertTrue(u.save())
        assertEquals(first, file().readText())
        u.error("a.owl")
        u.save()
        assertFalse(first == file().readText())
    }

    @Test fun aSaveThatFailsKeepsTheCountsForTheNextOne() {
        dir.deleteRecursively()
        dir.writeText("a file where the folder should be")
        val u = usage()
        u.error("a.owl")
        assertFalse(u.save())
        dir.delete()
        assertTrue(u.save())
        assertEquals(1L, read().at("tiles", "a.owl", "errors"))
        assertFalse("no temp file is left", dir.list()!!.any { it.endsWith(".tmp") })
    }

    @Test fun afterMidnightTheCountsStartAgainAndAnOpenTimeIsCutThere() {
        val u = usage()
        u.home(true)
        u.tile("a.owl", true)
        u.tap("a.owl") { u.act("a.owl", "run") }
        u.error("gone.owl")
        pass(10_000)
        wall += 86_400_000L // the next day; the tile stayed in view (a kiosk)
        tick += 20_000
        u.act("a.owl", "haptic")
        pass(5_000)
        u.home(false)
        u.save()
        val before = read("2026-12-06")
        assertEquals(30_000L, before.at("tiles", "a.owl", "ms"))
        assertEquals(1L, before.at("tiles", "a.owl", "taps", "send"))
        assertEquals(1L, before.at("tiles", "gone.owl", "errors"))
        val after = read("2026-12-07")
        assertEquals(5_000L, after.at("tiles", "a.owl", "ms"))
        assertEquals(5_000L, after.at("home", "ms"))
        assertEquals(1L, after.at("tiles", "a.owl", "acts", "haptic"))
        assertNull("yesterday's tap is not today's", after.at("tiles", "a.owl", "taps", "send"))
        assertNull("a tile not in view starts the day absent", after.at("tiles", "gone.owl"))
    }

    @Test fun onlyTheNewestDaysStayAndNoOtherFileIsTouched() {
        dir.mkdirs()
        val old = (1..OrmusUsage.KEEP + 4).map { "2025-01-%02d.json".format(it) }.onEach { File(dir, it).writeText("{}") }
        File(dir, "notes.txt").writeText("mine")
        File(dir, "2025-01-01.json.bak").writeText("mine")
        usage().apply { error("a.owl") }.save()
        val left = dir.list()!!.toSet()
        assertEquals(OrmusUsage.KEEP, left.count { Regex("""\d{4}-\d{2}-\d{2}\.json""").matches(it) })
        assertTrue("2026-12-06.json" in left && "notes.txt" in left && "2025-01-01.json.bak" in left)
        assertTrue(old.take(5).none { it in left } && old.drop(5).all { it in left })
    }

    @Test fun aFileOfAnotherShapeOrFromAnotherHandAddsNothingOfItsOwn() {
        dir.mkdirs()
        for (text in listOf("not json", "[]", """{"v": 2, "day": "2026-12-06", "home": {"shows": 9, "ms": 9}}""", """{"v": 1, "day": "2026-12-05", "home": {"shows": 9, "ms": 9}}""")) {
            file().writeText(text)
            val u = usage()
            u.error("a.owl")
            u.save()
            assertNull(text, read().at("home", "shows").takeIf { it == 9L })
        }
        // This version's file with words and shapes of its own: the numbers of known words come over, nothing else.
        file().writeText(
            """{"v": 1, "day": "2026-12-06", "home": {"shows": 2, "ms": 500, "note": "hello"}, "pages": {"7": {"shows": 1, "ms": 5}, "x": {"shows": 1}},
               "tiles": {"a.owl": {"shows": 1, "ms": -4, "errors": "many", "taps": {"send": 3, "a secret word": 4}, "acts": {"run": 3, "to mum": 1, "other": 2}}, "b.owl": 5}}""",
        )
        val u = usage()
        u.error("a.owl")
        u.save()
        val text = file().readText()
        assertFalse("secret" in text || "mum" in text || "hello" in text)
        val d = read()
        assertEquals(2L, d.at("home", "shows"))
        assertEquals(5L, d.at("pages", "7", "ms"))
        assertNull(d.at("pages", "x"))
        assertEquals(0L, d.at("tiles", "a.owl", "ms"))
        assertEquals(1L, d.at("tiles", "a.owl", "errors"))
        assertEquals(3L, d.at("tiles", "a.owl", "taps", "send"))
        assertEquals(2L, d.at("tiles", "a.owl", "acts", "other"))
        assertNull(d.at("tiles", "b.owl"))
    }

    @Test fun aRunningWidgetIsCountedByNameAndWhatItsActionsWereGivenStaysOut() {
        val program = Compiler.compile("widget \"x\" {\n  meta { owl: 18 }\n  Text { text: \"x\" }\n}\n")
        val acted = ArrayList<String>()
        val services =
            Proxy.newProxyInstance(Services::class.java.classLoader, arrayOf(Services::class.java)) { _, method, _ ->
                if (method.name == "act") acted += "act"
                null
            } as Services
        val u = usage()
        val inst = WidgetInstance(program, services, {})
        inst.tapped { inst.act("url", listOf(Str("https://example.test/a-private-word"))) } // no counter yet: the handler still runs
        assertEquals(listOf("act"), acted)
        inst.use = u.of("x.owl")
        inst.setShown(true)
        pass(3_000)
        inst.tapped { inst.act("url", listOf(Str("https://example.test/a-private-word"))) }
        inst.tapped { inst.act("haptic", emptyList()) }
        inst.act("copy", listOf(Str("another-private-word")))
        inst.report("a message with a-private-word")
        inst.report("a message with a-private-word") // the launcher reports a message once
        inst.setShown(false)
        u.save()
        assertEquals(4, acted.size)
        val text = file().readText()
        assertFalse("private" in text || "example" in text)
        val d = read()
        assertEquals(3_000L, d.at("tiles", "x.owl", "ms"))
        assertEquals(1L, d.at("tiles", "x.owl", "taps", "open"))
        assertEquals(1L, d.at("tiles", "x.owl", "taps", "buzz"))
        assertEquals(1L, d.at("tiles", "x.owl", "acts", "copy"))
        assertEquals(1L, d.at("tiles", "x.owl", "errors"))
    }

    @Test fun theLauncherIsWiredToTheCountsAndASwitchTurnsThemOff() {
        // A rebase onto a new upstream must keep each of these lines: without one, a count is silently absent.
        val main = "src/main/kotlin/dev/omalauncher"
        assertTrue(Ormus.USAGE_COUNTS)
        assertOneLine("$main/widgets/WidgetEngine.kt", "val usage = if (Ormus.USAGE_COUNTS) dev.omalauncher.OrmusUsage(LauncherData.usageDir(context), BuildConfig.VERSION_CODE) else null")
        assertOneLine("$main/widgets/WidgetEngine.kt", "inst.use = usage?.of(name)")
        assertOneLine("$main/widgets/WidgetEngine.kt", "if (started == 1) usageShown(true)")
        assertOneLine("$main/widgets/WidgetEngine.kt", "if (started == 0) usageShown(false)")
        assertOneLine("$main/widgets/WidgetEngine.kt", "usage?.let { usage -> scope.launch { snapshotFlow { activePage }.collect(usage::page) } }")
        assertOneLine("$main/widgets/render/Render.kt", "(p.env.host as? WidgetInstance)?.tapped { a.run(p.env, at) } ?: a.run(p.env, at)")
        assertOneLine("$main/linux/Proot.kt", "\"\$GUEST_HOME/\${dev.omalauncher.OrmusUsage.GUEST_DIR}\" to LauncherData.usageDir(context),")
        assertEquals(".config/omalauncher/usage", OrmusUsage.GUEST_DIR)
    }

    @Test fun theCountsUseNoNetworkAndNoAndroidBeyondTheClock() {
        val imports = File("src/main/kotlin/dev/omalauncher/OrmusUsage.kt").readLines().filter { it.startsWith("import ") }.map { it.removePrefix("import ") }
        assertEquals(
            listOf(
                "android.os.SystemClock",
                "dev.omalauncher.widgets.lang.Json",
                "dev.omalauncher.widgets.lang.Num",
                "dev.omalauncher.widgets.lang.Obj",
                "dev.omalauncher.widgets.lang.Str",
                "dev.omalauncher.widgets.lang.Value",
                "java.io.File",
                "java.time.Instant",
                "java.time.ZoneId",
            ),
            imports,
        )
    }

    private fun assertOneLine(
        path: String,
        line: String,
    ) = assertEquals("$path: $line", 1, File(path).readLines().count { it.trim() == line })
}
