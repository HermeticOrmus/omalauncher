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
 * [dir] is the launcher's own folder, [out] the one Linux sees.
 */
class OrmusUsageTest {
    private val root = Files.createTempDirectory("oma-usage").toFile()
    private val dir = File(root, "own")
    private val out = File(root, "linux")
    private var wall = 1_796_580_000_000L // 2026-12-06 in UTC, well inside the day
    private var tick = 5_000L

    private fun usage(build: Int = 58) = OrmusUsage(dir, out, build, { wall }, { tick }, { ZoneId.of("UTC") })

    private fun pass(millis: Long) {
        wall += millis
        tick += millis
    }

    private fun file(day: String = "2026-12-06") = File(dir, "$day.json")

    private fun copy(day: String = "2026-12-06") = File(out, "$day.json")

    /** The day's counts, which are the same in the launcher's own file and in the copy for Linux. */
    private fun read(day: String = "2026-12-06"): Obj {
        assertEquals(file(day).readText(), copy(day).readText())
        return Json.parse(file(day).readText()) as Obj
    }

    private fun Obj.at(vararg path: String): Any? {
        var v: Any? = this
        for (key in path) v = (v as? Obj)?.fields?.get(key)
        return (v as? Num)?.v?.toLong() ?: (v as? Str)?.v ?: v
    }

    @After fun clean() {
        root.deleteRecursively()
    }

    @Test fun theDayOfTheTestClockIsTheOneTheTestsName() {
        usage().apply { home(true) }.save()
        assertEquals(listOf("2026-12-06.json"), dir.list()!!.toList())
        assertEquals(listOf("2026-12-06.json"), out.list()!!.toList())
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

    @Test fun aTileIsCountedOnlyWhileHomeIsInViewAndGoesOnWhenHomeComesBack() {
        // The tile's own "out of view" can come late or never, and its "in view" can come while home is hidden.
        val u = usage()
        u.home(true)
        u.tile("a.owl", true)
        pass(3_000)
        u.home(false)
        u.tile("b.owl", true)
        pass(50_000)
        u.save()
        assertEquals(3_000L, read().at("tiles", "a.owl", "ms"))
        assertNull("in view only while home was hidden: nothing to say yet", read().at("tiles", "b.owl"))
        u.home(true) // no new "in view" from either tile
        u.home(true) // said twice: one show
        pass(2_000)
        u.tile("a.owl", false)
        pass(1_000)
        u.home(false)
        u.save()
        val d = read()
        assertEquals(5_000L, d.at("tiles", "a.owl", "ms"))
        assertEquals(2L, d.at("tiles", "a.owl", "shows"))
        assertEquals(3_000L, d.at("tiles", "b.owl", "ms"))
        assertEquals(1L, d.at("tiles", "b.owl", "shows"))
        assertEquals(6_000L, d.at("home", "ms"))
        assertEquals(2L, d.at("home", "shows"))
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
        u.tap("t.owl") { u.act("t.owl", "send") } // to a web socket
        u.tap("t.owl") { u.act("t.owl", "appAction") }
        u.save()
        val taps = (read().at("tiles", "t.owl", "taps") as Obj).fields.mapValues { (it.value as Num).v.toInt() }
        assertEquals(mapOf("buzz" to 1, "send" to 2, "open" to 2, "speech" to 1, "screen" to 1, "local" to 2), taps)
        assertEquals(9, taps.values.sum())
    }

    @Test fun aLongPressAfterACountedPressTakesOverTheTouchsKindNotASecondCount() {
        // The key bar's Hold: its press only buzzes, its long press sends a key.
        val u = usage()
        u.tap("k.owl") { u.act("k.owl", "haptic") }
        u.tap("k.owl", again = true) {
            u.act("k.owl", "haptic")
            u.act("k.owl", "pressKey")
        }
        u.tap("k.owl") { u.act("k.owl", "haptic") } // a short touch: it only buzzed
        u.tap("k.owl") { u.act("k.owl", "haptic") }
        u.tap("k.owl", again = true) { u.act("k.owl", "haptic") } // a long press that also only buzzed
        u.tap("j.owl", again = true) { u.act("j.owl", "run") } // no counted press before it: no count
        u.tap("s.owl") { u.act("s.owl", "run") } // a press that sent
        u.tap("s.owl", again = true) { u.act("s.owl", "haptic") } // and a long press that only buzzed: still a send
        u.save()
        val taps = (read().at("tiles", "k.owl", "taps") as Obj).fields.mapValues { (it.value as Num).v.toInt() }
        assertEquals(mapOf("local" to 1, "buzz" to 2), taps)
        u.tap("s.owl") { u.act("s.owl", "run") } // a press that sent
        u.tap("s.owl", again = true) { u.act("s.owl", "pressKey") } // and a long press that did something else
        u.save()
        assertEquals("a press that did more keeps its kind", 2L, read().at("tiles", "s.owl", "taps", "send"))
        assertNull(read().at("tiles", "s.owl", "taps", "buzz"))
        assertNull(read().at("tiles", "s.owl", "taps", "local"))
        assertNull(read().at("tiles", "j.owl", "taps", "send"))
        assertEquals(1L, read().at("tiles", "j.owl", "acts", "run")) // its actions still count by name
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
        dir.writeText("a file where the folder should be")
        val u = usage()
        u.error("a.owl")
        assertFalse(u.save())
        assertFalse("no copy without the launcher's own file", copy().exists())
        dir.delete()
        assertTrue(u.save())
        assertEquals(1L, read().at("tiles", "a.owl", "errors"))
        assertFalse("no temp file is left", (dir.list()!! + out.list()!!).any { it.endsWith(".tmp") })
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
        val old = (1..OrmusUsage.KEEP + 4).map { "2025-01-%02d.json".format(it) }
        for (folder in listOf(dir, out)) {
            folder.mkdirs()
            old.forEach { File(folder, it).writeText("{}") }
            File(folder, "notes.txt").writeText("mine")
            File(folder, "2025-01-01.json.bak").writeText("mine")
        }
        usage().apply { error("a.owl") }.save()
        for (folder in listOf(dir, out)) {
            val left = folder.list()!!.toSet()
            assertEquals(OrmusUsage.KEEP, left.count { Regex("""\d{4}-\d{2}-\d{2}\.json""").matches(it) })
            assertTrue("2026-12-06.json" in left && "notes.txt" in left && "2025-01-01.json.bak" in left)
            assertTrue(old.take(5).none { it in left } && old.drop(5).all { it in left })
        }
    }

    @Test fun aFileOfTheLaunchersOwnOfAnotherShapeOrVersionAddsNothingOfItsOwn() {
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

    @Test fun whatLinuxPutsInItsFolderChangesNoCountAndIsNeverWrittenThrough() {
        // Linux (an agent, a script) can write in the folder it sees. The launcher only puts its copies there.
        out.mkdirs()
        copy().writeText("""{"v": 1, "day": "2026-12-06", "home": {"shows": 99, "ms": 99}, "tiles": {"msg to mum: meet at 5": {"shows": 1, "ms": 1, "errors": 1, "taps": {"send": 7}, "acts": {}}}}""")
        val u = usage()
        u.error("a.owl")
        assertTrue(u.save())
        assertFalse("mum" in file().readText() || "mum" in copy().readText())
        assertNull(read().at("home", "shows").takeIf { it == 99L })
        assertEquals(setOf("a.owl"), (read().at("tiles") as Obj).fields.keys)

        // A link where the copy goes, and where a temp file could go, points at a file the launcher must not write.
        val private = File(root, "private.secret").apply { writeText("mine") }
        for (name in listOf("2026-12-06.json", "2026-12-06.tmp", "2026-12-06.json.tmp")) {
            File(out, name).delete()
            Files.createSymbolicLink(File(out, name).toPath(), private.toPath())
        }
        u.error("a.owl")
        assertTrue(u.save())
        assertEquals("mine", private.readText())
        assertFalse("the link is replaced by the copy", Files.isSymbolicLink(copy().toPath()))
        assertEquals(2L, read().at("tiles", "a.owl", "errors"))

        // A folder where the copy goes: the launcher's own file is still written, and the copy comes back later.
        copy().delete()
        copy().mkdirs()
        File(copy(), "x").writeText("in the way")
        u.error("a.owl")
        assertTrue(u.save())
        assertEquals(3L, (Json.parse(file().readText()) as Obj).at("tiles", "a.owl", "errors"))
        assertFalse((dir.list()!!).any { it.endsWith(".tmp") })
        copy().deleteRecursively()
        u.error("a.owl")
        assertTrue(u.save())
        assertEquals(4L, read().at("tiles", "a.owl", "errors"))
    }

    @Test fun aClockThatGoesBackGoesOnWithThatDaysFile() {
        // A flight west over midnight, a clock that is set right: the earlier day's counts are not written over.
        val u = usage()
        (0..4).forEach { u.error("w$it.owl") }
        u.save()
        wall += 86_400_000L
        u.error("next.owl")
        u.save()
        wall -= 86_400_000L
        u.error("late.owl")
        u.error("w0.owl")
        u.save()
        val d = read("2026-12-06")
        assertEquals(setOf("w0.owl", "w1.owl", "w2.owl", "w3.owl", "w4.owl", "late.owl"), (d.at("tiles") as Obj).fields.keys)
        assertEquals(2L, d.at("tiles", "w0.owl", "errors"))
        assertEquals(setOf("next.owl"), (read("2026-12-07").at("tiles") as Obj).fields.keys)
        // Forward again, with no save in between the two changes of day.
        wall += 86_400_000L
        u.error("next.owl")
        wall -= 86_400_000L
        u.error("late.owl")
        wall += 86_400_000L
        u.save()
        assertEquals(2L, read("2026-12-07").at("tiles", "next.owl", "errors"))
        assertEquals(2L, read("2026-12-06").at("tiles", "late.owl", "errors"))
        assertEquals(2L, read("2026-12-06").at("tiles", "w0.owl", "errors"))
    }

    @Test fun aDayThatEndedWhileTheDiskRefusedIsWrittenLaterAndInOrder() {
        dir.writeText("a file where the folder should be")
        val u = usage()
        u.home(true)
        u.error("a.owl")
        pass(4_000)
        assertFalse(u.save())
        wall += 86_400_000L
        tick += 1_000
        u.error("b.owl")
        pass(2_000)
        assertFalse(u.save())
        assertFalse(copy("2026-12-07").exists())
        dir.delete()
        assertTrue(u.save())
        assertEquals(1L, read("2026-12-06").at("tiles", "a.owl", "errors"))
        assertEquals(5_000L, read("2026-12-06").at("home", "ms"))
        assertNull(read("2026-12-06").at("tiles", "b.owl"))
        assertEquals(1L, read("2026-12-07").at("tiles", "b.owl", "errors"))
        assertEquals(2_000L, read("2026-12-07").at("home", "ms"))
        assertEquals(1L, read("2026-12-07").at("home", "shows"))
    }

    @Test fun onlyASaveTouchesTheDisk() {
        dir.mkdirs()
        file().writeText("""{"v": 1, "day": "2026-12-06", "home": {"shows": 2, "ms": 500}}""")
        val before = file().lastModified()
        val u = usage()
        u.home(true)
        u.tile("a.owl", true)
        u.tap("a.owl") { u.act("a.owl", "run") }
        u.error("a.owl")
        u.page(2)
        pass(1_000)
        u.home(false)
        assertEquals(listOf("2026-12-06.json"), dir.list()!!.toList())
        assertEquals(before, file().lastModified())
        assertFalse(out.exists())
        u.save()
        assertEquals("the earlier run's counts are added at the first save", 3L, read().at("home", "shows"))
        assertEquals(1_500L, read().at("home", "ms"))
    }

    @Test fun aFileThatIsNotOneOfOursInSizeOrNumbersIsNotTaken() {
        dir.mkdirs()
        file().writeText("""{"v": 1, "day": "2026-12-06", "home": {"shows": 9, "ms": 9}}""" + " ".repeat(1_000_001))
        usage().apply { error("a.owl") }.save()
        assertEquals(0L, read().at("home", "shows"))

        val pages = (1..500).joinToString(",") { """"$it": {"shows": 1, "ms": 1}""" }
        val tiles = (1..500).joinToString(",") { """"t$it.owl": {"shows": 1, "ms": 1}""" }
        file().writeText("""{"v": 1, "day": "2026-12-06", "home": {"shows": 3000000000, "ms": 1e30}, "pages": {$pages}, "tiles": {$tiles, "a/b.owl": {"shows": 1}, "${"n".repeat(81)}": {"shows": 1}}}""")
        usage().apply { error("a.owl") }.save()
        val d = read()
        assertEquals(0L, d.at("home", "shows"))
        assertEquals(0L, d.at("home", "ms"))
        assertEquals(200, (d.at("pages") as Obj).fields.size)
        val names = (d.at("tiles") as Obj).fields.keys
        assertEquals(200, names.size)
        assertTrue(names.none { '/' in it || it.length > 80 })
    }

    @Test fun whatNeverHappenedIsNotInAFile() {
        val u = usage()
        u.tile("never-on-home.owl", false)
        u.tile("hidden.owl", true)
        u.page(3)
        u.error("a.owl")
        u.save()
        val d = read()
        assertEquals(setOf("a.owl"), (d.at("tiles") as Obj).fields.keys)
        assertEquals(emptySet<String>(), (d.at("pages") as Obj).fields.keys)
    }

    @Test fun oneTouchOnAKeyIsOneCount() {
        // How many counts one touch gives, by the handlers of its key: (short touch, long touch).
        fun counts(
            press: Boolean,
            tap: Boolean,
            long: Boolean,
        ): Pair<Int, Int> {
            val atPress = if (press && OrmusUsage.pressCounts(tap)) 1 else 0
            val short = atPress + if (tap) 1 else 0
            val held = atPress + if (long && OrmusUsage.longPressCounts(press, tap)) 1 else if (!long && tap) 1 else 0
            return short to held
        }
        // The key bar: D-pad keys (press only), the mic (press and tap), Hold (press and long press), Images (all three).
        for (press in listOf(true, false)) {
            for (tap in listOf(true, false)) {
                for (long in listOf(true, false)) {
                    if (!press && !tap && !long) continue
                    val (short, held) = counts(press, tap, long)
                    // A short touch on a key with only a long press runs nothing, so it counts nothing.
                    assertEquals("press $press tap $tap long $long: a short touch", if (!press && !tap) 0 else 1, short)
                    assertEquals("press $press tap $tap long $long: a long touch", 1, held)
                }
            }
        }
    }

    @Test fun aFileOfTheLaunchersOwnThatCannotBeReadIsNotWrittenOverAtOnce() {
        dir.mkdirs()
        file().mkdirs() // a folder where the file is: it is there, and reading it fails
        val u = usage()
        u.error("a.owl")
        assertFalse(u.save())
        assertFalse(u.save())
        file().delete()
        file().writeText("""{"v": 1, "day": "2026-12-06", "home": {"shows": 2, "ms": 500}}""")
        assertTrue(u.save())
        assertEquals("the earlier counts are still there", 2L, read().at("home", "shows"))
        assertEquals(1L, read().at("tiles", "a.owl", "errors"))
    }

    @Test fun aTempFileThatCouldNotBeWrittenIsNotLeftBehind() {
        dir.mkdirs()
        File(dir, "2026-12-06.tmp").mkdirs() // a folder where the temp file goes: the write fails
        val u = usage()
        u.error("a.owl")
        assertFalse(u.save())
        assertFalse(dir.list()!!.any { it.endsWith(".tmp") })
        assertTrue(u.save())
        assertEquals(1L, read().at("tiles", "a.owl", "errors"))
    }

    @Test fun aFolderForLinuxThatIsALinkGetsNothing() {
        val elsewhere = File(root, "elsewhere").apply { mkdirs() }
        (1..OrmusUsage.KEEP + 3).forEach { File(elsewhere, "2025-01-%02d.json".format(it)).writeText("{}") }
        Files.createSymbolicLink(out.toPath(), elsewhere.toPath())
        val u = usage()
        u.error("a.owl")
        assertTrue(u.save())
        assertEquals(1L, (Json.parse(file().readText()) as Obj).at("tiles", "a.owl", "errors"))
        assertEquals("nothing put there, nothing removed there", OrmusUsage.KEEP + 3, elsewhere.list()!!.size)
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
        u.home(true)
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
        // A rebase onto a new upstream must keep each of these lines: without one, a count is silently absent or wrong.
        val main = "src/main/kotlin/dev/omalauncher"
        val engine = "$main/widgets/WidgetEngine.kt"
        val render = "$main/widgets/render/Render.kt"
        // The switch: with Ormus.USAGE_COUNTS false there is no counter, so every `usage?.` and `use?.` below does nothing.
        assertOneLine(engine, "val usage = if (Ormus.USAGE_COUNTS) dev.omalauncher.OrmusUsage(LauncherData.usageDir(context), LauncherData.usageOutDir(context), BuildConfig.VERSION_CODE) else null")
        assertOneLine(engine, "inst.use = usage?.of(name)")
        assertOneLine(engine, "if (started == 1) usageShown(true)")
        assertOneLine(engine, "if (started == 0) usageShown(false)")
        assertOneLine(engine, "usage?.let { usage -> scope.launch { snapshotFlow { activePage }.collect(usage::page) } }")
        // A widget that is removed leaves the tiles in view.
        assertOneLine(engine, "usage?.tile(spec.file.name, false)")
        assertOneLine(engine, "previous.keys.forEach { usage?.tile(it, false) }")
        // The save runs off the main thread: OrmusUsage.save is the only thing there that touches the disk.
        assertOneLine(engine, "scope.launch(Dispatchers.IO) {")
        // A tap, a long press and the end of a drag count once; each step of a drag does not; a key press counts once.
        assertOneLine(render, "host != null && counted -> host.tapped { a.run(p.env, at) }")
        assertOneLine(render, "host != null && again -> host.tappedAgain { a.run(p.env, at) }")
        assertOneLine(render, "fire(a, dx, dy, change.position.x, change.position.y, counted = false)")
        assertOneLine(render, "end?.let { fire(it, v.x, v.y) }")
        // One touch is one count: a key's press counts only where its tap and long press do not (pressCounts).
        assertOneLine(render, "(p.env.host as? WidgetInstance)?.takeIf { dev.omalauncher.OrmusUsage.pressCounts(tap != null) }?.tapped { run(0) } ?: run(0)")
        assertOneLine(render, "val alone = dev.omalauncher.OrmusUsage.longPressCounts(el.handlers[\"onPress\"] != null, tap != null)")
        assertOneLine(render, "fire(a, o.x, o.y, counted = alone, again = !alone)")
        assertOneLine(render, "(p.env.host as? WidgetInstance)?.tapped { run(0) } ?: run(0)")
        assertOneLine(render, "if (tap == null && long == null) m = m.then(keyPressed(p, press, release))")
        assertEquals(1, File(render).readLines().count { "counted = false" in it })
        // Linux sees the folder of copies, never the launcher's own.
        assertOneLine("$main/linux/Proot.kt", "(\"\$GUEST_HOME/\${dev.omalauncher.OrmusUsage.GUEST_DIR}\" to LauncherData.usageOutDir(context)).takeIf { dev.omalauncher.Ormus.USAGE_COUNTS },")
        assertEquals(0, File("$main/linux/Proot.kt").readLines().count { "usageDir(" in it })
        assertOneLine("$main/storage/LauncherData.kt", "fun usageDir(context: Context) = File(context.filesDir, \"usage\")")
        assertOneLine("$main/storage/LauncherData.kt", "fun usageOutDir(context: Context) = File(context.filesDir, \"usage-out\")")
        assertEquals(".config/omalauncher/usage", OrmusUsage.GUEST_DIR)
        assertOneLine("$main/widgets/runtime/WidgetInstance.kt", "use?.act(\"send\")")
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
                "java.nio.file.Files",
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
