package com.duckeslayer;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** When the welcome message is shown. */
class WelcomeTimingTest {

    /** Ticks until the message is due, or -1 when it is not within {@code max} ticks. */
    private static int ticksUntilShown(Welcome.Trigger t, int max) {
        for (int i = 1; i <= max; i++) if (t.tick()) return i;
        return -1;
    }

    /** SkyBlock's welcome as in the report's picture, all in one tick. */
    private static void skyBlockSaysHello(Welcome.Trigger t) {
        t.onChat("Welcome to Hypixel SkyBlock!");
        t.onChat("HOLIDAYS! Temporarily earn 30% more skill AND dungeon experience!");
        t.onChat("");
        t.onChat("Latest update: SkyBlock v0.28 CLICK");
        t.onChat("Your radio signal is strong!");
        t.onChat("You are playing on profile: Apple (Co-op)");
        t.onChat("Profile ID: 00000000-0000-0000-0000-000000000000");
    }

    @Test
    void onHypixelItComesRightAfterSkyBlocksOwnWelcome() {
        Welcome.Trigger t = new Welcome.Trigger();
        t.onJoin(true);
        assertEquals(-1, ticksUntilShown(t, 600), "nothing in the lobby, however long");
        skyBlockSaysHello(t);
        assertEquals(Welcome.Trigger.AFTER_LAST_LINE + 1, ticksUntilShown(t, 100), "half a second after its last line");
    }

    @Test
    void itWaitsForTheProfileLinesWhenTheyTrickleIn() {
        Welcome.Trigger t = new Welcome.Trigger();
        t.onJoin(true);
        t.onChat("Welcome to Hypixel SkyBlock!");
        t.onChat("Latest update: SkyBlock v0.28 CLICK");
        for (int i = 0; i < 6; i++) assertFalse(t.tick());
        t.onChat("You are playing on profile: Apple (Co-op)");      // later than the rest
        for (int i = 0; i < 6; i++) assertFalse(t.tick(), "not between the update line and the profile lines");
        t.onChat("Profile ID: 00000000-0000-0000-0000-000000000000");
        assertEquals(Welcome.Trigger.AFTER_LAST_LINE + 1, ticksUntilShown(t, 100));
    }

    @Test
    void itIsSaidAgainEveryTimeSkyBlockIsJoined() {
        // the report: "only displays initially after loading into the game, i have to restart"
        Welcome.Trigger t = new Welcome.Trigger();
        t.onJoin(true);
        skyBlockSaysHello(t);
        assertTrue(ticksUntilShown(t, 100) > 0);
        assertEquals(-1, ticksUntilShown(t, 600), "once per welcome, not over and over");
        // back to the lobby and into SkyBlock again
        t.onJoin(true);
        skyBlockSaysHello(t);
        assertEquals(Welcome.Trigger.AFTER_LAST_LINE + 1, ticksUntilShown(t, 100));
        skyBlockSaysHello(t);
        assertEquals(Welcome.Trigger.AFTER_LAST_LINE + 1, ticksUntilShown(t, 100));
    }

    @Test
    void warpingBetweenIslandsDoesNotSetItOff() {
        // a warp prints the profile lines but no "Welcome to Hypixel SkyBlock!"
        Welcome.Trigger t = new Welcome.Trigger();
        t.onJoin(true);
        skyBlockSaysHello(t);
        assertTrue(ticksUntilShown(t, 100) > 0);
        t.onChat("You are playing on profile: Apple (Co-op)");
        t.onChat("Profile ID: 00000000-0000-0000-0000-000000000000");
        assertEquals(-1, ticksUntilShown(t, 600));
    }

    @Test
    void aWelcomeWithoutItsClosingLinesStillGetsIt() {
        Welcome.Trigger t = new Welcome.Trigger();
        t.onJoin(true);
        t.onChat("Welcome to Hypixel SkyBlock!");
        assertEquals(Welcome.Trigger.AFTER_FIRST_LINE + 1, ticksUntilShown(t, 600));
    }

    @Test
    void offHypixelItComesAFewSecondsAfterJoining() {
        Welcome.Trigger t = new Welcome.Trigger();
        t.onJoin(false);
        assertEquals(Welcome.Trigger.AFTER_JOIN + 1, ticksUntilShown(t, 600));
    }

    @Test
    void someoneSayingLatestUpdateInTheLobbyDoesNotSetItOff() {
        Welcome.Trigger t = new Welcome.Trigger();
        t.onJoin(true);
        t.onChat("Latest update: SkyBlock v0.28 CLICK");
        assertEquals(-1, ticksUntilShown(t, 600));
    }

    @Test
    void theSkyBlockWelcomeDecidesEvenWhenTheServerWasNotRecognised() {
        // joined through an address without "hypixel" in it: the join timer is running, in the lobby
        Welcome.Trigger t = new Welcome.Trigger();
        t.onJoin(false);
        for (int i = 0; i < 20; i++) assertFalse(t.tick());
        skyBlockSaysHello(t);
        assertEquals(Welcome.Trigger.AFTER_LAST_LINE + 1, ticksUntilShown(t, 100));
    }
}
