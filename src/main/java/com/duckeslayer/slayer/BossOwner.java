package com.duckeslayer.slayer;

import java.util.List;
import java.util.Locale;

/**
 * Whose slayer boss a mob is, read from the name tags that float over it.
 *
 * <p>Hypixel puts the owner on a tag of its own over every slayer boss: "Spawned by:
 * Name", and over a Tier V Sven's wolves "Name's SLAYER BOSS". In a busy slayer area
 * several bosses of the same kind stand close together, so "there is a tag with my name
 * somewhere near" is not enough: the tags that count are the ones in the mob's own column.
 *
 * <p>Nothing here touches the game, so it can be tested as it is.
 */
public final class BossOwner {

    private BossOwner() {}

    public enum Verdict {
        /** The mob's own tags name the player. */
        OURS,
        /** The mob's own tags name somebody, and not the player. */
        SOMEONE_ELSES,
        /** No owner tag near the mob (not loaded yet, or out of sight). */
        UNKNOWN
    }

    /** A name tag near a mob: its text without colour codes, and how far it is from the mob on the ground plane. */
    public record Tag(String text, double dx, double dz) {
        double flatSq() { return dx * dx + dz * dz; }
    }

    /**
     * Tags this much further out than the nearest owner tag still belong to the same mob:
     * a moving boss and the tags above it are a fraction of a block apart for a moment.
     */
    static final double SAME_COLUMN = 0.6;

    /** A tag that says whose boss this is. */
    public static boolean isOwnerTag(String text) {
        if (text == null) return false;
        String low = text.toLowerCase(Locale.ROOT);
        return low.contains("spawned by") || low.contains("slayer boss");
    }

    /**
     * True when the text has the player's name as a whole word. "Spawned by: Ducke4200"
     * does not name Ducke420, and neither does "NotDucke420".
     */
    public static boolean names(String text, String player) {
        if (text == null || player == null || player.isEmpty()) return false;
        for (String word : text.split("[^A-Za-z0-9_]+")) if (word.equalsIgnoreCase(player)) return true;
        return false;
    }

    /**
     * Whose boss the mob is, from the tags around it. Only the owner tags of the nearest
     * column count, so a neighbour's boss two blocks away does not lend its owner.
     */
    public static Verdict verdict(List<Tag> tags, String player) {
        double nearest = Double.MAX_VALUE;
        for (Tag t : tags) if (isOwnerTag(t.text())) nearest = Math.min(nearest, Math.sqrt(t.flatSq()));
        if (nearest == Double.MAX_VALUE) return Verdict.UNKNOWN;
        double reach = nearest + SAME_COLUMN;
        for (Tag t : tags) {
            if (isOwnerTag(t.text()) && t.flatSq() <= reach * reach && names(t.text(), player)) return Verdict.OURS;
        }
        return Verdict.SOMEONE_ELSES;
    }
}
