package com.duckeslayer.slayer;

import com.google.gson.*;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/**
 * Persistent store of slayer boss kill times.
 *
 * <p>Layout: {@code config/duckeaddons/slayer_times.json} — the very file, in the very
 * format, the full DuckeAddons keeps its own kill times in, so a player's times are
 * there whichever of the two mods is installed. One JSON object per boss+tier,
 * containing an ordered list of kill records (most-recent first). Records keep both the
 * duration (milliseconds the boss was alive after spawning) and the timestamp of the kill
 * (for the "recent 10" view).
 *
 * <p>All mutation happens on the main thread from {@link SlayerTimer}; no synchronization needed.
 */
public final class SlayerKillStore {

    private SlayerKillStore() {}

    public record KillRecord(long durationMs, long killedAtEpochMs) {}

    // Map key = "<BOSS_ENUM_NAME>:<tier>" e.g. "SVEN_PACKMASTER:4"
    private static final Map<String, List<KillRecord>> records = new LinkedHashMap<>();

    // No cap on recent kills. Earlier versions trimmed to 200 entries per
    // (boss, tier) slot as a "safety cap" — but that meant a player who
    // crossed 200 kills would lose their actual personal best the moment
    // it got evicted (the trimmer removed oldest by insertion order, not
    // by duration). Users reported their displayed "fastest" resetting
    // mid-grind because their PB happened to be in the evicted portion.
    //
    // The JSON file growing without bound is fine in practice: each
    // KillRecord is ~50 bytes serialized, so even 10,000 kills × 25
    // boss/tier slots = ~12MB worst case, which is trivial for a
    // local-only config file. If users start hitting "too many to load
    // efficiently" we can switch to a streaming reader or split files,
    // but for now the unbounded list is the simplest fix that respects
    // user data.
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private static Path filePath() {
        return Paths.get("config", "duckeaddons", "slayer_times.json");
    }

    private static String key(SlayerBoss boss, int tier) {
        return boss.name() + ":" + tier;
    }

    // ─── Public API ──────────────────────────────────────────────────────

    /**
     * Result of {@link #addKill} — tells the caller whether this kill was a new personal best.
     *
     * @param wasFirstKill  true if this is the very first recorded kill for this boss+tier
     * @param wasNewPB      true if this kill is strictly faster than the previous best (false for first kill or ties)
     * @param previousBestMs  previous best time in ms, or -1 if first kill
     */
    public record AddResult(boolean wasFirstKill, boolean wasNewPB, long previousBestMs) {}

    /**
     * Wipe every recorded kill for the given boss+tier: the red clear button on the
     * kill-times screen. Other bosses and tiers stay as they are. After clearing, the
     * next kill for this slot counts as a first kill again.
     *
     * @return the number of records removed (0 if no kills existed for this slot)
     */
    public static synchronized int clearLocalPB(SlayerBoss boss, int tier) {
        if (boss == null || tier < 1 || tier > 5) return 0;
        String k = key(boss, tier);
        List<KillRecord> removed = records.remove(k);
        int count = (removed == null) ? 0 : removed.size();
        if (count > 0) {
            save();
            System.out.println("[DuckeSlayer] Slayer: cleared local records for "
                    + boss.displayWithTier(tier) + " (" + count + " entries)");
        }
        return count;
    }

    /** Record a completed kill. */
    public static synchronized AddResult addKill(SlayerBoss boss, int tier, long durationMs) {
        if (boss == null || tier < 1 || tier > 5 || durationMs <= 0) {
            return new AddResult(false, false, -1);
        }
        String k = key(boss, tier);
        List<KillRecord> list = records.computeIfAbsent(k, x -> new ArrayList<>());

        // Compute previous best BEFORE adding the new kill
        long previousBest = -1;
        boolean wasFirstKill = list.isEmpty();
        if (!wasFirstKill) {
            long best = Long.MAX_VALUE;
            for (KillRecord r : list) best = Math.min(best, r.durationMs());
            previousBest = best;
        }

        list.add(0, new KillRecord(durationMs, System.currentTimeMillis()));
        // No trimming — see MAX_RECENT_PER_BOSS removal note above.
        save();
        System.out.println("[DuckeSlayer] Slayer kill recorded: " + boss.displayWithTier(tier)
                + " in " + formatDuration(durationMs));

        // First-ever kill counts as a PB — by definition, it's the current best.
        // Subsequent kills must strictly beat the previous best.
        boolean isPB = wasFirstKill || durationMs < previousBest;
        return new AddResult(wasFirstKill, isPB, previousBest);
    }

    /** Get up to {@code n} most-recent kills for a boss+tier (newest first). */
    public static synchronized List<KillRecord> getRecent(SlayerBoss boss, int tier, int n) {
        List<KillRecord> list = records.get(key(boss, tier));
        if (list == null || list.isEmpty()) return List.of();
        return new ArrayList<>(list.subList(0, Math.min(n, list.size())));
    }

    /** Get the fastest kill for a boss+tier, or null if no kills recorded. */
    public static synchronized KillRecord getFastest(SlayerBoss boss, int tier) {
        List<KillRecord> list = records.get(key(boss, tier));
        if (list == null || list.isEmpty()) return null;
        KillRecord fastest = list.get(0);
        for (KillRecord r : list) {
            if (r.durationMs() < fastest.durationMs()) fastest = r;
        }
        return fastest;
    }

    /** Total kill count for a boss+tier. */
    public static synchronized int getKillCount(SlayerBoss boss, int tier) {
        List<KillRecord> list = records.get(key(boss, tier));
        return list == null ? 0 : list.size();
    }

    /**
     * Returns the highest tier at which this boss has been killed, or 0 if
     * there are no recorded kills across any tier. Used by the Fastest screen
     * to show a per-boss Max-Tier column so the user can see their best
     * performance at the most difficult tier they've beaten.
     */
    public static synchronized int getHighestKilledTier(SlayerBoss boss) {
        int max = 0;
        for (int t = 1; t <= boss.maxTier(); t++) {
            List<KillRecord> list = records.get(key(boss, t));
            if (list != null && !list.isEmpty() && t > max) max = t;
        }
        return max;
    }

    // ─── Format helpers ──────────────────────────────────────────────────

    /** e.g. 67523 → "1:07.523" */
    public static String formatDuration(long ms) {
        long totalSeconds = ms / 1000;
        long minutes = totalSeconds / 60;
        long seconds = totalSeconds % 60;
        long millis = ms % 1000;
        return String.format("%d:%02d.%03d", minutes, seconds, millis);
    }

    /** e.g. 45_000 → "45s ago", 3_600_000 → "1h ago" */
    public static String formatTimeAgo(long epochMs) {
        long delta = System.currentTimeMillis() - epochMs;
        if (delta < 60_000) return (delta / 1000) + "s ago";
        if (delta < 3_600_000) return (delta / 60_000) + "m ago";
        if (delta < 86_400_000) return (delta / 3_600_000) + "h ago";
        return (delta / 86_400_000) + "d ago";
    }

    // ─── Persistence ─────────────────────────────────────────────────────

    /** Load from disk. Safe to call on init; no-op if file doesn't exist or is corrupt. */
    public static synchronized void load() {
        records.clear();
        try {
            Path p = filePath();
            if (!Files.exists(p)) return;
            String json = Files.readString(p);
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            for (Map.Entry<String, JsonElement> e : root.entrySet()) {
                List<KillRecord> list = new ArrayList<>();
                JsonArray arr = e.getValue().getAsJsonArray();
                for (JsonElement el : arr) {
                    JsonObject o = el.getAsJsonObject();
                    long dur = o.get("durationMs").getAsLong();
                    long at = o.has("killedAtEpochMs") ? o.get("killedAtEpochMs").getAsLong() : 0;
                    list.add(new KillRecord(dur, at));
                }
                records.put(e.getKey(), list);
            }
            System.out.println("[DuckeSlayer] Loaded " + records.size() + " slayer kill record sets");
        } catch (Exception e) {
            System.err.println("[DuckeSlayer] Failed to load slayer kills: " + e);
        }
    }

    /** Write to disk — called after every addKill. */
    private static synchronized void save() {
        try {
            Path p = filePath();
            Files.createDirectories(p.getParent());
            JsonObject root = new JsonObject();
            for (Map.Entry<String, List<KillRecord>> e : records.entrySet()) {
                JsonArray arr = new JsonArray();
                for (KillRecord r : e.getValue()) {
                    JsonObject o = new JsonObject();
                    o.addProperty("durationMs", r.durationMs());
                    o.addProperty("killedAtEpochMs", r.killedAtEpochMs());
                    arr.add(o);
                }
                root.add(e.getKey(), arr);
            }
            Files.writeString(p, GSON.toJson(root));
        } catch (Exception e) {
            System.err.println("[DuckeSlayer] Failed to save slayer kills: " + e);
        }
    }
}
