package dev.omalauncher.widgets.runtime

import dev.omalauncher.linux.ShellResult
import dev.omalauncher.ui.EmbeddedBrowser
import dev.omalauncher.ui.home.EmbeddedTerminal
import dev.omalauncher.widgets.lang.Bool
import dev.omalauncher.widgets.lang.Compiler
import dev.omalauncher.widgets.lang.Null
import dev.omalauncher.widgets.lang.Program
import dev.omalauncher.widgets.lang.Value
import kotlinx.coroutines.flow.Flow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The widget's clock as a new frame clock starts, and `tileShown` (Omalauncher Ormus). The third review of the one-tap
 * Needs you card: a page dropped and composed again gets a new frame clock that may wait covered before its first frame;
 * meanwhile `time` gave the last frame of the clock that was gone, so a card stamped then had its 0.7 s wait over at once.
 */
class WidgetInstanceClockTest {
    private class NoServices : Services {
        override fun browser(
            url: String?,
            js: Boolean,
            zoom: Double,
        ): EmbeddedBrowser = error("no browser")

        override suspend fun cmd(
            command: String,
            timeoutSeconds: Int,
        ): ShellResult = error("no shell")

        override suspend fun http(
            url: String,
            headers: Map<String, String>,
            timeoutSeconds: Int,
            body: ByteArray?,
            method: String,
            pin: String?,
        ): ShellResult = error("no http")

        override fun run(
            command: String,
            done: (ShellResult?) -> Unit,
        ) = error("no run")

        override suspend fun stream(
            command: String,
            onLine: (String) -> Unit,
        ) = error("no stream")

        override fun android(name: String): Value = error("no android")

        override fun act(
            name: String,
            args: List<Value>,
            done: () -> Unit,
        ) = error("no act")

        override fun guestFile(path: String): File = error("no guest")

        override fun fileUpdates(path: String): Flow<String> = error("no files")

        override fun terminal(
            command: String?,
            fontSize: Double?,
        ): EmbeddedTerminal = error("no terminal")
    }

    private fun widget() =
        WidgetInstance(
            Program(
                name = "clock-test",
                meta = emptyMap(),
                level = Compiler.LEVEL,
                globals = emptyList(),
                triggers = emptyList(),
                commands = emptyList(),
                requires = emptyMap(),
                needsLinux = false,
                programs = emptySet(),
                animated = true,
                nodeCount = 0,
            ),
            NoServices(),
            { },
        )

    @Test fun aNewClockCountsItsOwnRealSecondsBeforeItsFirstFrameNotTheLastFrameOfTheOldOne() {
        val w = widget()
        // The old clock ran 40 s, then its page was dropped.
        w.time = 40.0
        assertEquals("what a read gave before the fix: the old clock's last frame", 40.0, w.time(), 1e-9)
        // A new clock started half a second ago and waits covered: no frame written yet.
        w.startClock(System.nanoTime() - 500_000_000L)
        val t = w.time()
        assertTrue("about 0.5 s on the new clock, not 40: $t", t in 0.5..5.0)
        // Its first frame, on the same base, takes over.
        w.time = 0.6
        assertTrue("the first frame counts on the same base: ${w.time()}", w.time() >= 0.6 - 1e-9)
    }

    @Test fun tileShownIsNullUntilATileSaysThenFollowsIt() {
        val w = widget()
        assertEquals(Null, w.tile("tileShown"))
        w.setShown(true)
        assertEquals(Bool(true), w.tile("tileShown"))
        w.setShown(false)
        assertEquals(Bool(false), w.tile("tileShown"))
    }
}
