package com.duckeslayer.slayer;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Split: where the profit tracker's own panel goes while the player has never dragged it. */
class SplitPanelPlaceTest {

    @Test
    void itGoesToTheRightOfTheTimerWhenThereIsRoom() {
        // timer 150 wide at x=5 on a 480 wide screen; the profit panel is 200 wide
        assertEquals(159, SlayerHud.besideX(5, 150, 200, 480));
    }

    @Test
    void itGoesToTheLeftWhenTheTimerIsAtTheRightEdge() {
        assertEquals(126, SlayerHud.besideX(330, 150, 200, 480));
    }

    @Test
    void theButtonsLabelGoesAboveTheTabsNotUnderThem() {
        // the report: panel at y=40 with its tab strip above it at y=27; the label was drawn at the
        // strip's height and the tabs were drawn over it
        assertEquals(14, SlayerHud.splitTipY(41, 40, true, 27), "clear of the strip: 13 above its top");
        assertEquals(27, SlayerHud.splitTipY(41, 40, false, 0), "no strip above (split): right above the panel");
    }

    @Test
    void theButtonsLabelGoesUnderTheButtonWhenThereIsNoRoomAbove() {
        assertEquals(22, SlayerHud.splitTipY(10, 9, false, 0));
        assertEquals(27, SlayerHud.splitTipY(15, 14, true, 1));
    }

    @Test
    void onAScreenTooNarrowForBothItStaysOnTheScreen() {
        // no room on either side: all of it is still on the screen, overlapping the timer
        assertEquals(100, SlayerHud.besideX(60, 150, 200, 300));
    }
}
