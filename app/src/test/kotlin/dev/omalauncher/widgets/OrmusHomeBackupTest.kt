package dev.omalauncher.widgets

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Omalauncher Ormus: at every start the home store keeps a layout.toml from a build before the nine once, whatever the
 * move did (the review of e2b12d74: a move that waited, or stopped half way after its marker, left no backup before the
 * file was written again). HomeStore.loaded() needs a Context, so its helper is tested here.
 */
class OrmusHomeBackupTest {
    private fun inTempDir(block: (File) -> Unit) {
        val dir = Files.createTempDirectory("home-backup").toFile()
        try {
            block(dir)
        } finally {
            dir.deleteRecursively()
        }
    }

    /** His file as v62 wrote it: now, then a workboard space. */
    private val v62 =
        """
        [[page]]
        tiles = [ { widget = "32-decisions.owl" } ]
        [[page]]
        space = "raven"
        tiles = [ { widget = "75-raven.owl" } ]
        """.trimIndent()

    @Test fun aFileNamingARetiredSpaceIsKeptOnceAndNeverWrittenOver() {
        inTempDir { dir ->
            val file = File(dir, HomeStore.FILE)
            val backup = File(dir, HomeStore.BEFORE_VIRTUES)
            file.writeText(v62)
            HomeStore.keepIfFromOlderBuild(v62, file, backup)
            assertEquals(v62, backup.readText())
            // A later start finds another file that still names a retired space: the first backup stays.
            val later = v62.replace("32-decisions.owl", "12-comms.owl")
            file.writeText(later)
            HomeStore.keepIfFromOlderBuild(later, file, backup)
            assertEquals(v62, backup.readText())
        }
    }

    @Test fun aFileOfTheNineOrOneThatDoesNotParseIsNotKept() {
        inTempDir { dir ->
            val file = File(dir, HomeStore.FILE)
            val backup = File(dir, HomeStore.BEFORE_VIRTUES)
            for (text in listOf(v62.replace("raven", "justice"), "[[page]\nspace = ", "")) {
                file.writeText(text)
                HomeStore.keepIfFromOlderBuild(text, file, backup)
                assertFalse("\"$text\" is kept", backup.exists())
            }
        }
    }
}
