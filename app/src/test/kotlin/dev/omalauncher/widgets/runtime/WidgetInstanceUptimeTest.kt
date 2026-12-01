package dev.omalauncher.widgets.runtime

import dev.omalauncher.linux.ShellResult
import dev.omalauncher.ui.EmbeddedBrowser
import dev.omalauncher.ui.home.EmbeddedTerminal
import dev.omalauncher.widgets.lang.Bool
import dev.omalauncher.widgets.lang.Compiler
import dev.omalauncher.widgets.lang.Null
import dev.omalauncher.widgets.lang.Num
import dev.omalauncher.widgets.lang.Program
import dev.omalauncher.widgets.lang.Value
import kotlinx.coroutines.flow.Flow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * `uptime` and `tileShown` (Omalauncher Ormus). The reviews of the one-tap Needs you card: `time` restarts with each frame
 * clock (a tile, its screen, a page composed anew), so a wait stamped on one clock and checked on another was wrong; the
 * cards' waits now count `uptime`, one base everywhere.
 */
class WidgetInstanceUptimeTest {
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

    @Test fun uptimeIsThePhonesSecondsWhateverTheFrameClocksWrite() {
        val w = widget()
        val before = System.nanoTime() / 1e9
        // A frame clock writes its own base: 40 s on the tile's, then 0.1 on a screen's that just started.
        w.time = 40.0
        val a = (w.tile("uptime") as Num).v
        w.time = 0.1
        Thread.sleep(20)
        val b = (w.tile("uptime") as Num).v
        val after = System.nanoTime() / 1e9
        assertTrue("on the phone's base: $before <= $a <= $b <= $after", before <= a && a < b && b <= after)
        assertTrue("about the 20 ms that passed, not 40 s - 0.1: ${b - a}", b - a in 0.015..1.0)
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
