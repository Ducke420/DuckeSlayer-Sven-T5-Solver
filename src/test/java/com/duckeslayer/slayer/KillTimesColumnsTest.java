package com.duckeslayer.slayer;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The Fastest tables of the Kill Times screen: boss names never run into the columns beside them. */
class KillTimesColumnsTest {

    @Test
    void theLongestNamesFitAFullWidthColumn() {
        // "Riftstalker Bloodfiend" is about 125 wide in the game's font; a column is up to 280
        assertTrue(SlayerCombinedScreen.fits(125, 280));
    }

    @Test
    void onANarrowWindowTheShortNamesAreUsedInstead() {
        assertFalse(SlayerCombinedScreen.fits(125, 200), "full names would push the numbers off the column");
        assertTrue(SlayerCombinedScreen.fits(30, 200), "Rev, Tara, Sven... fit");
    }
}
