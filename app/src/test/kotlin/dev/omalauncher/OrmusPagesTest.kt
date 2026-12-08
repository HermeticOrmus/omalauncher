package dev.omalauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrmusPagesTest {
    @Test fun aSpacesTilePagesStartAtItsFirstPage() {
        assertEquals(listOf(0, 0, 1, 1, 2, 4), listOf(1, 2, 101, 102, 201, 402).map(Ormus::spaceOf))
    }

    @Test fun theLastSpacesTakeTheirPagesAndEverythingPastThem() {
        assertEquals(listOf(7, 7, 8, 8, 8, 8, 8), listOf(701, 750, 751, 800, 801, 851, 1000).map(Ormus::spaceOf))
        assertEquals(
            listOf("now", "knowledge", "happiness", "continence", "perseverance", "justice", "generosity", "truth", "good"),
            Ormus.SPACES,
        )
    }

    /** The ninth space, good, the last: its tile pages count up from 801 and its faces down from 800, as every space's. */
    @Test fun goodTheNinthSpaceHasItsPagesAndItsFaces() {
        assertEquals(8, Ormus.SPACES.indexOf("good"))
        assertEquals(801, Ormus.firstPage(8))
        assertEquals(listOf(8, 8, 8, 8), listOf(751, 800, 801, 802).map(Ormus::spaceOf))
        assertTrue("good's faces", listOf(751, 799, 800).all(Ormus::isFacePage))
        assertFalse("good's tile pages, and truth's last", listOf(801, 802, 750).any(Ormus::isFacePage))
        // Two faces and two tile pages in good: the faces count down from just left of its first page.
        assertEquals(listOf(799, 800, 801, 802), Ormus.pageNumbers(listOf(8, 8, 8, 8), listOf(false, false, true, true)))
        // Beside now's, each space numbered on its own.
        assertEquals(listOf(0, 1, 800, 801), Ormus.pageNumbers(listOf(0, 0, 8, 8), listOf(false, true, false, true)))
    }

    @Test fun theFiftyPagesLeftOfASpacesFirstAreItsFaces() {
        assertEquals(listOf(0, 0, 1, 1, 2), listOf(0, -7, 100, 51, 200).map(Ormus::spaceOf))
        assertTrue(listOf(0, -7, 100, 51, 151, 400).all(Ormus::isFacePage))
        assertFalse(listOf(1, 50, 101, 150, 201, 401).any(Ormus::isFacePage))
    }

    @Test fun pageNumbersAsUpstreamWithinOneSpace() {
        // A face, two tile pages: upstream's 0, 1, 2.
        assertEquals(listOf(0, 1, 2), Ormus.pageNumbers(listOf(0, 0, 0), listOf(false, true, true)))
    }

    @Test fun eachSpaceIsNumberedFromItsOwnFirstPage() {
        val spaces = listOf(0, 0, 1, 1, 1, 2, 4)
        val tiles = listOf(true, true, false, true, true, true, true)
        assertEquals(listOf(1, 2, 100, 101, 102, 201, 401), Ormus.pageNumbers(spaces, tiles))
    }

    @Test fun aSpaceWrittenApartStillCountsOnFromItsOwnPages() {
        assertEquals(listOf(101, 1, 102), Ormus.pageNumbers(listOf(1, 0, 1), listOf(true, true, true)))
    }
}
