package com.duckeslayer.slayer;

import com.duckeslayer.slayer.BossOwner.Tag;
import com.duckeslayer.slayer.BossOwner.Verdict;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Whose boss a mob is: the line to the boss must only ever lead to the player's own. */
class BossOwnerTest {

    private static final String ME = "Ducke420";

    private static Tag over(String text) { return new Tag(text, 0.05, -0.05); }

    @Test
    void theNameCountsOnlyAsAWholeWord() {
        assertTrue(BossOwner.names("Spawned by: Ducke420", ME));
        assertTrue(BossOwner.names("Ducke420's SLAYER BOSS", ME));
        assertTrue(BossOwner.names("Spawned by: [MVP+] Ducke420", ME));
        assertTrue(BossOwner.names("Spawned by: ducke420", ME), "a name is the same name in any case");
        assertFalse(BossOwner.names("Spawned by: Ducke4200", ME));
        assertFalse(BossOwner.names("Spawned by: NotDucke420", ME));
        assertFalse(BossOwner.names("Spawned by: xDucke420x", ME));
        assertFalse(BossOwner.names("Spawned by: Ducke", ME));
        assertFalse(BossOwner.names("", ME));
        assertFalse(BossOwner.names("Spawned by: ", ""));
    }

    @Test
    void aNameInsideAnotherIsNotThatPlayer() {
        // a player called Ducke must not get a line to Ducke420's boss
        assertEquals(Verdict.SOMEONE_ELSES, BossOwner.verdict(List.of(over("Spawned by: Ducke420")), "Ducke"));
    }

    @Test
    void myOwnBossIsMine() {
        List<Tag> tags = List.of(over("☠ Sven Packmaster 1.9M❤"), over("Spawned by: Ducke420"), over("03:12"));
        assertEquals(Verdict.OURS, BossOwner.verdict(tags, ME));
    }

    @Test
    void theTierFiveTagCountsToo() {
        assertEquals(Verdict.OURS, BossOwner.verdict(List.of(over("Ducke420's SLAYER BOSS"), over("Alpha Chief ❤")), ME));
        assertEquals(Verdict.SOMEONE_ELSES, BossOwner.verdict(List.of(over("Somebody's SLAYER BOSS")), ME));
    }

    @Test
    void somebodyElsesBossIsNotMine() {
        List<Tag> tags = List.of(over("☠ Revenant Horror 400k❤"), over("Spawned by: Somebody"));
        assertEquals(Verdict.SOMEONE_ELSES, BossOwner.verdict(tags, ME));
    }

    @Test
    void withNoOwnerTagNobodyKnows() {
        assertEquals(Verdict.UNKNOWN, BossOwner.verdict(List.of(), ME));
        assertEquals(Verdict.UNKNOWN, BossOwner.verdict(List.of(over("☠ Revenant Horror 400k❤"), over("Ducke420")), ME),
                "a tag that is only a name says nothing about a boss");
    }

    @Test
    void aNeighboursBossDoesNotLendItsOwner() {
        // somebody's boss, with mine standing two blocks from it: its own tags name somebody
        List<Tag> tags = List.of(
                over("Spawned by: Somebody"),
                new Tag("Spawned by: Ducke420", 2.0, 0.3));
        assertEquals(Verdict.SOMEONE_ELSES, BossOwner.verdict(tags, ME));
    }

    @Test
    void myBossNextToANeighboursIsStillMine() {
        List<Tag> tags = List.of(
                over("Spawned by: Ducke420"),
                new Tag("Spawned by: Somebody", -1.8, 0.9));
        assertEquals(Verdict.OURS, BossOwner.verdict(tags, ME));
    }

    @Test
    void tagsTrailingAMovingBossAreStillItsOwn() {
        // the boss ran ahead of its tags by a fraction of a block
        List<Tag> tags = List.of(new Tag("☠ Voidgloom Seraph 30M❤", 0.4, 0.3), new Tag("Spawned by: Ducke420", 0.45, 0.3));
        assertEquals(Verdict.OURS, BossOwner.verdict(tags, ME));
    }
}
