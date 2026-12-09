package com.duckeslayer.sven;

import com.duckeslayer.sven.ChiefSolver.Chief;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The rule of the Tier V Sven solver, as its class comment states it. */
class ChiefSolverTest {

    private static double[][] chiefs() {
        double[][] c = new double[Chief.values().length][];
        c[Chief.WARRIOR.ordinal()] = new double[]{10, 70, 10};
        c[Chief.RANGER.ordinal()] = new double[]{20, 70, 10};
        c[Chief.HOWLING.ordinal()] = new double[]{10, 70, 20};
        c[Chief.EXPLOSIVE.ordinal()] = new double[]{20, 70, 20};
        return c;
    }

    @Test
    void theHiddenBossIsInTheChiefItStandsIn() {
        assertEquals(Chief.RANGER, ChiefSolver.possessed(true, 20.2, 70, 10.1, chiefs()));
        assertEquals(Chief.WARRIOR, ChiefSolver.possessed(true, 9.8, 70.1, 10, chiefs()));
    }

    @Test
    void aBossThatCanBeSeenPossessesNobody() {
        assertNull(ChiefSolver.possessed(false, 20, 70, 10, chiefs()));
    }

    @Test
    void aHiddenBossStillOnItsWayIsInNoChief() {
        // three blocks from the nearest Chief: on its way, as in the recorded fight
        assertNull(ChiefSolver.possessed(true, 15, 70, 13, chiefs()));
    }

    @Test
    void aChiefThatIsGoneIsNotNamed() {
        double[][] c = chiefs();
        c[Chief.RANGER.ordinal()] = null;
        assertNull(ChiefSolver.possessed(true, 20, 70, 10, c));
    }

    @Test
    void nameTagsGiveHealth() {
        assertEquals(872_000, ChiefSolver.healthOfTag("[Lv353] ☠ Howling Wolf 872k/8M❤"));
        assertEquals(8_000_000, ChiefSolver.maxHealthOfTag("[Lv353] ☠ Howling Wolf 872k/8M❤"));
        assertEquals(Chief.HOWLING, Chief.ofTag("[Lv353] ☠ Howling Wolf 872k/8M❤"));
        assertNull(Chief.ofTag("[Lv600] ☠ Packmaster Soul 30M/30M❤"));
    }

    @Test
    void theBossFightsInTheOpenFromAThirdDown() {
        assertTrue(ChiefSolver.inTheOpen(9_000_000, 30_000_000));
        assertFalse(ChiefSolver.inTheOpen(20_000_000, 30_000_000));
        assertFalse(ChiefSolver.inTheOpen(-1, 30_000_000));
    }
}
