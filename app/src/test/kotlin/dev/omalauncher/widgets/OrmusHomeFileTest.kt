package dev.omalauncher.widgets

import dev.omalauncher.theme.Toml
import org.junit.Assert.assertEquals
import org.junit.Test

/** Omalauncher Ormus: layout.toml keeps each page's space, so an edit to it can't fold the spaces into now. */
class OrmusHomeFileTest {
    private val layout =
        HomeLayout(
            6,
            listOf(
                TilePage(listOf(WidgetTile("80-today.owl", Cell(0, 0, 6, 2))), space = 0),
                FacePage("money-face.owl", space = 1),
                TilePage(listOf(WidgetTile("60-owed.owl", Cell(0, 0, 6, 4))), space = 1),
                TilePage(listOf(WidgetTile("62-people.owl", Cell(0, 0, 6, 5))), space = 1),
                TilePage(listOf(WidgetTile("75-raven.owl", Cell(0, 0, 6, 7))), space = 2),
            ),
        )

    @Test fun readsTheSpacesItWrites() {
        val text = Toml.write(HomeFile.encode(emptyMap(), layout), HomeFile.HEADER)
        val decoded = HomeFile.decode(Toml.parse(text), 6)
        assertEquals(emptyList<String>(), decoded.problems)
        assertEquals(layout, decoded.layout)
        assertEquals(listOf(1, 100, 101, 102, 201), HomeFile.numbers(decoded.layout.pages))
    }

    @Test fun aPageWithoutASpaceIsInThePreviousPagesSpace() {
        val text =
            """
            [[page]]
            tiles = [ { widget = "80-today.owl" } ]
            [[page]]
            space = "knowledge"
            tiles = [ { widget = "60-owed.owl" } ]
            [[page]]
            tiles = [ { widget = "62-people.owl" } ]
            """.trimIndent()
        val decoded = HomeFile.decode(Toml.parse(text), 6)
        assertEquals(emptyList<String>(), decoded.problems)
        assertEquals(listOf(1, 101, 102), HomeFile.numbers(decoded.layout.pages))
    }

    private fun naming(space: String) =
        Toml.parse(
            """
            [[page]]
            tiles = [ { widget = "80-today.owl" } ]
            [[page]]
            space = "$space"
            tiles = [ { widget = "60-owed.owl" } ]
            """.trimIndent(),
        )

    /**
     * A file naming a space of any build before the nine (the areas of life, then the workboards) is seen, so the home
     * store keeps it as a backup and writes the file again from home; one naming the nine is not.
     */
    @Test fun aFileNamingASpaceOfAnyOlderBuildIsSeen() {
        val older = listOf("money", "work", "mind", "world", "raven", "ormus", "alqvimia", "clients", "mercury", "more")
        for (name in older) assertEquals("\"$name\"", true, HomeFile.namesOldSpaces(naming(name)))
        for (name in dev.omalauncher.Ormus.SPACES) assertEquals("\"$name\"", false, HomeFile.namesOldSpaces(naming(name)))
        assertEquals(false, HomeFile.namesOldSpaces(Toml.parse("version = 1")))
    }

    /** Each of the nine spaces, named in the file, puts its page in that space, at the space's first page. */
    @Test fun aFileNamingTheNineSpacesDecodesThem() {
        val names = listOf("now", "knowledge", "happiness", "continence", "perseverance", "justice", "generosity", "truth", "good")
        val text = names.joinToString("\n") { "[[page]]\nspace = \"$it\"\ntiles = [ { widget = \"$it.owl\" } ]" }
        val decoded = HomeFile.decode(Toml.parse(text), 6)
        assertEquals(emptyList<String>(), decoded.problems)
        assertEquals(names.indices.toList(), decoded.layout.pages.map { it.space })
        assertEquals(listOf(1, 101, 201, 301, 401, 501, 601, 701, 801), HomeFile.numbers(decoded.layout.pages))
    }

    @Test fun anUnknownSpaceIsSaidAndThePageStaysWhereItWas() {
        val text =
            """
            [[page]]
            tiles = [ { widget = "80-today.owl" } ]
            [[page]]
            space = "fun"
            tiles = [ { widget = "60-owed.owl" } ]
            """.trimIndent()
        val decoded = HomeFile.decode(Toml.parse(text), 6)
        assertEquals(listOf(1, 2), HomeFile.numbers(decoded.layout.pages))
        assertEquals(1, decoded.problems.size)
    }

    /** Upstream 1.x writes a foldable's cover screen as [[cover.page]] beside the main pages: its pages keep their spaces too. */
    @Test fun aScreenSectionKeepsTheSpacesAndLeavesTheMainPagesAlone() {
        val cover = layout.copy(pages = layout.pages.drop(2))
        val text = Toml.write(HomeFile.encode(emptyMap(), layout, mapOf(Screen.COVER to cover)), HomeFile.HEADER)
        val decoded = HomeFile.decode(Toml.parse(text), 6)
        assertEquals(emptyList<String>(), decoded.problems)
        assertEquals(layout, decoded.layout)
        assertEquals(cover, decoded.screens.getValue(Screen.COVER))
        assertEquals(listOf(101, 102, 201), HomeFile.numbers(decoded.screens.getValue(Screen.COVER).pages))
    }
}
