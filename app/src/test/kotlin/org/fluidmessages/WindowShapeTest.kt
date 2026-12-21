package org.fluidmessages

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The window shapes, at the sizes the mockup's presets use; server/layout.js is checked against the same table by scripts/test-local. */
class WindowShapeTest {
    @Test
    fun shapesFollowWidthAndHeight() {
        val cases = listOf(
            Triple(390, 800, "narrow"), Triple(700, 820, "medium"), Triple(1180, 760, "wide"), Triple(1700, 760, "very-wide"),
            Triple(820, 390, "short-wide"), Triple(1000, 330, "very-short"),
            // A tall, narrow window under 840 wide is phone-shaped even past 600 wide (9:16).
            Triple(640, 1100, "narrow"),
            // A small phone sideways that's under 600 wide and short: very short.
            Triple(560, 320, "very-short"))
        for ((w, h, shape) in cases) assertEquals("$w x $h", shape, WindowShape.of(w, h))
    }

    @Test
    fun theListSitsBesideTheChatWheneverThereIsRoom() {
        assertFalse(WindowShape.twoPanes(390, 800))
        assertTrue(WindowShape.twoPanes(700, 820))
        assertTrue(WindowShape.twoPanes(820, 390))
        assertFalse(WindowShape.twoPanes(560, 320))
        assertEquals(400, WindowShape.listWidth(WindowShape.VERY_WIDE))
    }
}
