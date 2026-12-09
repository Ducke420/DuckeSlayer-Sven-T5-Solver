package com.duckeslayer.sven;

import java.util.Locale;

/**
 * Which of the four Alpha Chiefs the Packmaster Soul is hiding in (Tier V Sven, user:
 * "make a solver for t5 sven, i need to know which one to kill, highlight the correct
 * wolf").
 *
 * <p>The boss possesses one Chief at a time. Killing that Chief throws the boss out and
 * leaves it open for five seconds; killing any other one is punished. The game shows
 * the player no mark on the possessed Chief, but it does not hide where the boss is:
 * the boss's own wolf turns invisible and is moved onto the Chief it possesses, and the
 * server goes on sending its position like any other creature's.
 *
 * <p>That is from a fight the user recorded on 8 December 2026 (the first version of
 * this guessed from the wiki's description of how a possessed Chief behaves; in that
 * fight it named no Chief during either possession and a wrong one afterwards). In the
 * recording the boss was invisible and within 0.3 blocks of the Ranger Wolf for the two
 * seconds before the Ranger's death threw it out, then invisible and within 0.3 blocks
 * of the Warrior Wolf for the six seconds before the Warrior's death did; at every
 * other time it was visible, or still on its way and more than three blocks from any
 * Chief. Below a third of its health it stops possessing and fights in the open.
 *
 * <p>No game classes here, so the rule is tested against that recording.
 */
public final class ChiefSolver {

    private ChiefSolver() {}

    public enum Chief {
        WARRIOR("Warrior Wolf"), RANGER("Ranger Wolf"), HOWLING("Howling Wolf"), EXPLOSIVE("Explosive Wolf");

        public final String tag;

        Chief(String tag) { this.tag = tag; }

        /** The Chief a name tag belongs to, or null. */
        public static Chief ofTag(String plain) {
            if (plain == null) return null;
            String p = plain.toLowerCase(Locale.ROOT);
            for (Chief c : values()) if (p.contains(c.tag.toLowerCase(Locale.ROOT))) return c;
            return null;
        }
    }

    /**
     * How close the hidden boss has to be to a Chief to count as inside it, in blocks.
     * In the recording it was never more than 0.3 away while possessing and never less
     * than 3 while it was invisible and not possessing yet.
     */
    public static final double INSIDE = 1.2;

    /**
     * The possessed Chief: the one the invisible boss is inside of. Null while the boss
     * can be seen (it possesses nobody then) or is not on a Chief.
     *
     * @param chiefs where each Chief is, by {@link Chief#ordinal()}: {x, y, z}, or null for one that is not there
     */
    public static Chief possessed(boolean bossInvisible, double bx, double by, double bz, double[][] chiefs) {
        if (!bossInvisible || chiefs == null) return null;
        Chief best = null;
        double bestD = INSIDE * INSIDE;
        for (Chief c : Chief.values()) {
            double[] p = c.ordinal() < chiefs.length ? chiefs[c.ordinal()] : null;
            if (p == null) continue;
            double dx = p[0] - bx, dy = p[1] - by, dz = p[2] - bz;
            double d = dx * dx + dy * dy + dz * dz;
            if (d <= bestD) { bestD = d; best = c; }
        }
        return best;
    }

    /** The boss fights in the open from a third of its health down, and can simply be hit. */
    public static boolean inTheOpen(double bossHealth, double bossMaxHealth) {
        return bossHealth >= 0 && bossMaxHealth > 0 && bossHealth <= bossMaxHealth / 3 + 1;
    }

    // ─── name tags ───────────────────────────────────────────────────

    /** A health figure of a name tag ("872k", "8M", "370.3k", "0") as a number; -1 when it is none. */
    public static double health(String figure) {
        if (figure == null) return -1;
        String f = figure.trim().replace(",", "");
        if (f.isEmpty()) return -1;
        double mul = 1;
        char last = Character.toLowerCase(f.charAt(f.length() - 1));
        if (last == 'k') mul = 1e3;
        else if (last == 'm') mul = 1e6;
        else if (last == 'b') mul = 1e9;
        if (mul != 1) f = f.substring(0, f.length() - 1);
        try { return Double.parseDouble(f) * mul; } catch (NumberFormatException e) { return -1; }
    }

    private static String figure(String plain, boolean max) {
        if (plain == null) return null;
        int slash = plain.lastIndexOf('/');
        if (slash <= 0) return null;
        if (!max) return plain.substring(plain.lastIndexOf(' ', slash) + 1, slash);
        int end = slash + 1;
        while (end < plain.length() && (Character.isLetterOrDigit(plain.charAt(end)) || plain.charAt(end) == '.' || plain.charAt(end) == ',')) end++;
        return plain.substring(slash + 1, end);
    }

    /** The current health in a name tag like "[Lv353] ☠ Howling Wolf 872k/8M❤"; -1 when there is none. */
    public static double healthOfTag(String plain) {
        String f = figure(plain, false);
        return f == null ? -1 : health(f);
    }

    /** The full health in such a name tag; -1 when there is none. */
    public static double maxHealthOfTag(String plain) {
        String f = figure(plain, true);
        return f == null ? -1 : health(f);
    }
}
