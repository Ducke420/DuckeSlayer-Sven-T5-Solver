package com.duckeslayer.slayer;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The Slayer Timer panel cannot be put, or end up, partly off the screen. */
class PanelOnScreenTest {

    @Test
    void aPanelThatFitsStaysWhereItWasPut() {
        assertEquals(5, SlayerHud.keepOnScreen(5, 150, 480));
        assertEquals(330, SlayerHud.keepOnScreen(330, 150, 480), "touching the right edge is still on the screen");
    }

    @Test
    void aPanelPastTheRightOrBottomEdgeIsPulledBackSoAllOfItShows() {
        // the report: dragged to the right edge until only its first few letters were left
        assertEquals(330, SlayerHud.keepOnScreen(445, 150, 480));
        assertEquals(175, SlayerHud.keepOnScreen(240, 95, 270));
    }

    @Test
    void aPanelPastTheLeftOrTopEdgeIsPulledBack() {
        assertEquals(0, SlayerHud.keepOnScreen(-60, 150, 480));
    }

    @Test
    void aWiderPanelIsPulledBackFurther() {
        // the Profit tab is 200 wide where the timer is 150: same stored place, both whole
        assertEquals(330, SlayerHud.keepOnScreen(400, 150, 480));
        assertEquals(280, SlayerHud.keepOnScreen(400, 200, 480));
    }

    @Test
    void aPanelLargerThanTheScreenStartsAtItsEdge() {
        assertEquals(0, SlayerHud.keepOnScreen(40, 150, 100));
    }
}
