package dev.omalauncher.widgets.render

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `tileShown` (Omalauncher Ormus) is home not covered and the launcher's window focused. The fifth review of the one-tap
 * Needs you card: the notification shade, an app opened from the drawer and the lock screen do not cover home in the
 * launcher's own state, but they take the window's focus; a card that changed under them must wait after he comes back.
 */
class TileInViewTest {
    @Test fun aTileIsInViewOnlyWhileHomeIsUncoveredAndTheWindowHasTheFocus() {
        assertTrue(tileInView(homeCovered = false, windowFocused = true))
        assertFalse("the shade, another app, the lock screen", tileInView(homeCovered = false, windowFocused = false))
        assertFalse("the drawer, a widget's screen, a pulled panel", tileInView(homeCovered = true, windowFocused = true))
        assertFalse(tileInView(homeCovered = true, windowFocused = false))
    }
}
