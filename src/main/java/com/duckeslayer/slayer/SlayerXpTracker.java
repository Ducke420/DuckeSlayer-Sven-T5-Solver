package com.duckeslayer.slayer;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Slayer XP per hour for the session, from the bosses the timer saw die and the XP
 * each tier gives.
 *
 * <p>The full DuckeAddons' tracker of this name reads the player's real XP total from
 * their Hypixel profile after every kill (through its profile viewer) and works out
 * level, XP to the next level and the true XP per kill, bonuses included. This mod has
 * no profile viewer and asks no server about the player, so it has the one figure that
 * needs neither: kills times the tier's base XP, over the time since the first kill.
 * With an XP bonus active (Aatrox as mayor, say) the real rate is higher than shown.
 */
public final class SlayerXpTracker {

    private SlayerXpTracker() {}

    /** No kill for this long ends the session: the time since was not spent on slayers. */
    private static final long SESSION_IDLE_MS = 30 * 60 * 1000L;

    private static final long[][] BASE_XP_PER_KILL = {
            {5, 25, 100, 500, 1500},     // zombie / Revenant
            {5, 25, 100, 500, 1500},     // spider / Tarantula
            {20, 100, 500, 500, 5000},   // wolf / Sven (tier IV is 500, not 1500)
            {10, 100, 500, 500, 5000},   // enderman / Voidgloom
            {10, 100, 500, 500, 5000},   // blaze / Inferno Demonlord
            {20, 75, 240, 840, 2400}     // vampire / Riftstalker
    };

    private static int slayerIdx(SlayerBoss boss) {
        return switch (boss) {
            case REVENANT_HORROR        -> 0;
            case TARANTULA_BROODFATHER  -> 1;
            case SVEN_PACKMASTER        -> 2;
            case VOIDGLOOM_SERAPH       -> 3;
            case INFERNO_DEMONLORD      -> 4;
            case RIFTSTALKER_BLOODFIEND -> 5;
        };
    }

    private static final Map<SlayerBoss, Long> sessionStartMs = new ConcurrentHashMap<>();
    private static final Map<SlayerBoss, Double> sessionXp = new ConcurrentHashMap<>();
    private static final Map<SlayerBoss, Long> lastKillAtMs = new ConcurrentHashMap<>();

    /** What one kill of this boss and tier gives before any bonus; -1 when unknown. */
    public static double getBaseXpPerKill(SlayerBoss boss, int tier) {
        if (boss == null || tier < 1 || tier > 5) return -1;
        return BASE_XP_PER_KILL[slayerIdx(boss)][tier - 1];
    }

    /** Called by the timer for every boss it records as slain. */
    public static void onBossSlain(SlayerBoss boss, int tier) {
        if (boss == null || tier < 1) return;
        long now = System.currentTimeMillis();
        Long prev = lastKillAtMs.get(boss);
        if (prev != null && now - prev < 3000) return;      // the same kill, seen by two detectors
        if (prev != null && now - prev > SESSION_IDLE_MS) { // back after a break: a new session
            sessionStartMs.remove(boss);
            sessionXp.remove(boss);
        }
        lastKillAtMs.put(boss, now);
        double xp = getBaseXpPerKill(boss, tier);
        if (xp <= 0) return;
        // The clock starts at the first kill, which itself is not counted: its grind
        // happened before the clock did, and counting it would overstate the rate.
        if (sessionStartMs.putIfAbsent(boss, now) == null) return;
        sessionXp.merge(boss, xp, Double::sum);
    }

    /** XP per hour this session; -1 until there are two kills at least 30 seconds apart. */
    public static double getXpPerHour(SlayerBoss boss) {
        if (boss == null) return -1;
        Long start = sessionStartMs.get(boss);
        Double xp = sessionXp.get(boss);
        Long last = lastKillAtMs.get(boss);
        if (start == null || xp == null || last == null) return -1;
        long now = System.currentTimeMillis();
        if (now - last > SESSION_IDLE_MS) return -1;
        long ms = now - start;
        if (ms < 30_000L) return -1;
        return xp * 3_600_000.0 / ms;
    }
}
