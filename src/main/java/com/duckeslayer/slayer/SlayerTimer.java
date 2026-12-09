package com.duckeslayer.slayer;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Tracks slayer boss kill times.
 *
 * <h3>Detection strategy</h3>
 * <p>The tab-list / sidebar scoreboard is our source of truth for START and END triggers.
 * The server fully controls tablist team prefix/suffix text — players <b>cannot</b> inject
 * fake entries via chat or commands. State machine:
 * <pre>
 *   IDLE ──(tablist shows "Slayer Quest" + boss name + active status)──→ BOSS_ALIVE
 *   BOSS_ALIVE ──(tablist status changes to "Boss slain!")──→ record time, return to IDLE
 *   BOSS_ALIVE ──(cocoon chat, verified §4 DARK_RED)──────→ RESET start time, stay BOSS_ALIVE
 *   BOSS_ALIVE ──(fail chat / quest disappears)───────────→ discard, return to IDLE
 * </pre>
 *
 * <p><b>When the sidebar has no slayer block</b> (an island objective takes its place, as in
 * The Park) the same states are driven from chat and from the boss's own nametag instead;
 * see "Quests the sidebar does not show" below.
 *
 * <h3>Anti-cheat</h3>
 * <ul>
 *   <li><b>Tablist reads:</b> inherently safe; the server controls tab entries, not players.</li>
 *   <li><b>Chat triggers:</b> we read the raw {@link Component}'s {@link Style} and require
 *       Hypixel's actual color codes on the message. Player-typed chat is rendered with the
 *       player's default/rank color, not the system message's §4 dark red. Pasting
 *       "YOU COCOONED YOUR SLAYER BOSS" or "SLAYER QUEST FAILED!" in chat will NOT match
 *       because {@link #hasMatchingColor} checks the Component's style color, not the
 *       stripped text.</li>
 * </ul>
 */
public final class SlayerTimer {

    private SlayerTimer() {}

    // State
    private static SlayerBoss currentBoss = null;
    private static int currentTier = -1;
    private static long startTimeMs = -1L;
    // Cocoon respawn tracker. Set to (chat_time + 6s) when we see the
    // "YOU COCOONED YOUR SLAYER BOSS" message. When >0, the next boss-alive
    // scoreboard detection uses this value as the new startTimeMs instead of
    // System.currentTimeMillis(), so the 6s respawn window isn't counted as
    // part of the kill time. Cleared back to -1 once consumed.
    private static long cocoonRespawnAtMs = -1L;
    private static boolean bossAlive = false;

    /** Wall-clock of the last poll where the sidebar's "Slayer Quest"
     *  header was actually present. Hypixel rewrites the sidebar
     *  non-atomically and briefly clears/swaps the display objective
     *  during updates, so the quest block can be MISSING for a poll
     *  or two mid-fight. Resetting on first sight of that flicker hid
     *  the HUD and RESTARTED the kill timer mid-boss / mid-cocoon
     *  (user report; the re-arm branch treats the block's return as a
     *  fresh spawn and the cocoon anchor is discarded) - the quest
     *  must now be gone for {@link #QUEST_GONE_GRACE_MS} continuously
     *  before state resets. World-change resets (called directly from
     *  the client) stay immediate - they don't route through here. */
    private static long lastQuestSeenMs = 0;
    private static final long QUEST_GONE_GRACE_MS = 4_000L;

    private static boolean questGoneConfirmed() {
        return lastQuestSeenMs > 0
                && System.currentTimeMillis() - lastQuestSeenMs > QUEST_GONE_GRACE_MS;
    }
    /** Consecutive polls showing "Boss slain!" — see the debounce note. */
    private static int slainPolls = 0;

    // Pre-spawn state — a slayer quest is active but we're still grinding combat XP.
    // Exposed to the HUD so it can say "Waiting for boss…" instead of "idle".
    private static SlayerBoss preSpawnBoss = null;
    private static int preSpawnTier = -1;
    /**
     * Human-readable progress string like {@code "11/91 Kills"} or {@code "(1,034/7.2k) Combat"}
     * captured directly from the sidebar while the quest is pre-spawn. Displayed in the HUD
     * so the user can see how close the boss is to spawning. Cleared when the boss spawns
     * or the quest ends.
     */
    private static String preSpawnProgress = null;

    // ─── Post-kill grace window ────────────────────────────────────────
    /**
     * Timestamp (epoch ms) of the most recent "Boss slain!" event. While the grace
     * window is active (5 seconds) we keep showing the previous fight's stats so the
     * HUD doesn't blink out between kill and next quest. Without this, the panel
     * disappears for the split second between the slain-message parse and the next
     * sidebar tick that reports the new pre-spawn state, which looked like a bug.
     */
    private static long lastKillAtMs = 0L;
    private static SlayerBoss lastKillBoss = null;
    private static int lastKillTier = -1;

    /** Cocoon respawn kill reconciliation — CORRECTED MODEL (cape-point
     *  payouts are the arbitration ground truth): a cocoon kills the boss
     *  NOW; that boss's own quest completes at HATCH (~6s later, its
     *  "SLAYER QUEST COMPLETE!" + the next "SLAYER QUEST STARTED!" arrive
     *  then), and the respawned boss belongs to the NEXT quest
     *  (pre-spawned). So the quest-start line at hatch says NOTHING about
     *  the respawn dying — it is still alive at that moment. Triggering
     *  the reconcile off quest-start (the old model) fired a PHANTOM kill
     *  whenever the respawn took >4s to kill: deferral dispatched before
     *  the real kill, then the real record landed = +1 extra per cocoon.
     *  The respawn's death signal is the SECOND "SLAYER QUEST COMPLETE!"
     *  after the cocoon (the FIRST is the cocooned boss's own quest at
     *  hatch — that death was already recorded at cocoon time). If no
     *  sidebar record covered the respawn by that second complete, the
     *  kill was sidebar-blind: dispatch it COUNT-ONLY (Lucky Lobby, cape
     *  points, XP — no SlayerKillStore entry, we have no honest
     *  duration) via the 4s deferral so a racing sidebar record can
     *  still cancel it. Fields survive reset() on purpose. */
    private static long cocoonCheckRespawnAt = -1L;
    private static long cocoonCheckUntil = -1L;
    private static SlayerBoss cocoonCheckBoss = null;
    private static int cocoonCheckTier = -1;
    private static boolean cocoonCheckHatchCompleteSeen = false;

    /** If a cocoon-respawn check is pending, due, and no kill was
     *  recorded since the respawn moment, dispatch exactly one
     *  count-only kill for it. Called on the SECOND quest-complete
     *  chat after the cocoon (= the respawned boss's own quest ending
     *  at its death) AND on a repeat cocoon chat (chained cocoons:
     *  cocooning the respawned boss is itself proof it existed and
     *  just died — a cocoon needs a live boss). Callers clear/re-arm
     *  the check fields themselves. */
    private static long pendingReconcileEvalAt = -1L;
    private static long pendingReconcileRespawnAt = -1L;
    private static SlayerBoss pendingReconcileBoss = null;
    private static int pendingReconcileTier = -1;
    private static String pendingReconcileReason = null;

    /** Chat runs ahead of the scoreboard: the quest-start line can arrive
     *  while the sidebar recorder is still mid-way through its 3 slain
     *  polls for the SAME kill — dispatching the reconcile inline then
     *  double-counted (reconcile + late sidebar record). So the reconcile
     *  is now a 4s DEFERRAL: schedule here, and the tick evaluator
     *  dispatches only if no record has covered the respawn by then. */
    private static void reconcilePendingCocoonKill(String reason) {
        long now = System.currentTimeMillis();
        if (cocoonCheckRespawnAt > 0 && now <= cocoonCheckUntil
                && now >= cocoonCheckRespawnAt - 2_000L
                && lastKillAtMs < cocoonCheckRespawnAt
                && cocoonCheckBoss != null && cocoonCheckTier >= 1) {
            pendingReconcileEvalAt = now + 4_000L;
            pendingReconcileRespawnAt = cocoonCheckRespawnAt;
            pendingReconcileBoss = cocoonCheckBoss;
            pendingReconcileTier = cocoonCheckTier;
            pendingReconcileReason = reason;
            System.out.println("[DuckeSlayer/Tracker] cocoon-respawn kill reconcile scheduled ("
                    + reason + ") — waiting 4s for a sidebar record");
        }
    }

    /** Deferred-reconcile evaluator — called every tick. */
    private static void evaluateDeferredReconcile() {
        if (pendingReconcileEvalAt <= 0) return;
        long now = System.currentTimeMillis();
        if (now < pendingReconcileEvalAt) return;
        SlayerBoss b = pendingReconcileBoss;
        int tier = pendingReconcileTier;
        String reason = pendingReconcileReason;
        long respawnAt = pendingReconcileRespawnAt;
        pendingReconcileEvalAt = -1L;
        pendingReconcileBoss = null;
        if (lastKillAtMs >= respawnAt) {
            System.out.println("[DuckeSlayer/Tracker] deferred reconcile DROPPED — "
                    + "a record covered the respawn (chat/sidebar race)");
            return;
        }
        if (b == null || tier < 1) return;
        {
            System.out.println("[DuckeSlayer/Tracker] reconciled cocoon-respawn kill ("
                    + reason + ") — " + b.displayName + " T" + tier);
            lastKillAtMs = now;
            try { SlayerXpTracker.onBossSlain(b, tier); }
            catch (Throwable ignored) {}
        }
    }
    private static long lastKillDurationMs = 0L;
    private static final long POST_KILL_GRACE_MS = 5_000L;

    // Tablist poll dedup — only re-evaluate every N ticks
    private static long lastPollTick = -1L;

    // ─── Getters for the UI ──────────────────────────────────────────────
    public static SlayerBoss getCurrentBoss() { return currentBoss; }
    public static int getCurrentTier() { return currentTier; }
    public static boolean isBossAlive() { return bossAlive; }
    public static long getElapsedMs() {
        if (!bossAlive || startTimeMs <= 0) return 0;
        long end = fbDriving && fbGoneAtMs >= startTimeMs ? fbGoneAtMs : System.currentTimeMillis();
        return end - startTimeMs;
    }
    /** True while a slayer quest is active and we're grinding XP toward spawning the boss. */
    public static boolean isPreSpawn() { return !bossAlive && preSpawnBoss != null; }
    public static SlayerBoss getPreSpawnBoss() { return preSpawnBoss; }
    public static int getPreSpawnTier() { return preSpawnTier; }
    public static String getPreSpawnProgress() { return preSpawnProgress; }

    /**
     * Parse the current pre-spawn progress into a ratio 0.0-1.0 showing how
     * close the quest is to spawning the boss. Looks for an N/M pattern in the
     * preSpawnProgress string — works for both "(327/2.4k) Combat" (XP-based
     * grind) and "11/91 Kills" (kill-count-based grind). Suffixes k/m scale
     * accordingly.
     *
     * <p>Returns -1 if progress isn't parseable or the quest isn't in
     * pre-spawn. Used by the HUD to pick a dynamic color on the timer label
     * so the user has a visual "how close am I to the boss" cue without
     * reading the numbers.
     */
    public static double getPreSpawnProgressRatio() {
        String p = preSpawnProgress;
        if (p == null || p.isEmpty()) return -1;
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(\\d+(?:\\.\\d+)?)([kKmM]?)\\s*/\\s*(\\d+(?:\\.\\d+)?)([kKmM]?)")
                .matcher(p);
        if (!m.find()) return -1;
        try {
            double cur = scaled(Double.parseDouble(m.group(1)), m.group(2));
            double tot = scaled(Double.parseDouble(m.group(3)), m.group(4));
            if (tot <= 0) return -1;
            return Math.max(0.0, Math.min(1.0, cur / tot));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static double scaled(double v, String suffix) {
        if (suffix == null || suffix.isEmpty()) return v;
        char c = Character.toLowerCase(suffix.charAt(0));
        if (c == 'k') return v * 1_000;
        if (c == 'm') return v * 1_000_000;
        return v;
    }

    /** True while we should keep showing the just-killed boss's stats in the HUD. */
    public static boolean isInPostKillGrace() {
        return lastKillAtMs > 0
                && (System.currentTimeMillis() - lastKillAtMs) < POST_KILL_GRACE_MS;
    }
    public static SlayerBoss getLastKillBoss() { return lastKillBoss; }
    public static int getLastKillTier() { return lastKillTier; }
    public static long getLastKillDurationMs() { return lastKillDurationMs; }

    /**
     * True during ANY slayer content where boss-fight particle effects
     * should be nuked: pre-spawn (mini-boss farming to charge the boss),
     * boss-alive, or the post-kill grace window — EXCEPT Sven Packmaster
     * and Revenant Horror slayers, whose gameplay-relevant particles
     * (snow/dust in the Park, smoke/combat dust in the Graveyard) are
     * part of the fight atmosphere and should render normally.
     * Centralizes the condition used by the three particle mixins
     * to decide whether to nuke the particle stream.
     *
     * <p>Earlier iterations were either Inferno-only (too narrow — let
     * Voidgloom particles through) or every-slayer (too broad — killed
     * Sven + Rev atmosphere). This version covers Tara / Eman / Inferno
     * / Rift uniformly and carves Sven + Rev out as the exceptions.
     */
    public static boolean isInAnySlayerFight() {
        if (bossOrPrespawnIs(SlayerBoss.SVEN_PACKMASTER)) return false;
        if (bossOrPrespawnIs(SlayerBoss.REVENANT_HORROR)) return false;
        if (bossAlive) return true;
        if (isPreSpawn()) return true;
        if (isInPostKillGrace()) return true;
        return false;
    }

    /**
     * True if either the active boss or the current pre-spawn target
     * matches {@code which}. Small helper used by
     * {@link #isInAnySlayerFight()} so the Sven-exclusion branch reads
     * cleanly.
     */
    private static boolean bossOrPrespawnIs(SlayerBoss which) {
        if (currentBoss == which) return true;
        if (isPreSpawn() && preSpawnBoss == which) return true;
        // Post-kill grace — lastKillBoss carries the last fight's identity
        // for POST_KILL_GRACE_MS after the kill.
        if (isInPostKillGrace() && lastKillBoss == which) return true;
        return false;
    }


    // ─── Quests the sidebar does not show ────────────────────────────────
    //
    // Hypixel draws an island's "Objective" block in the same sidebar slot as the
    // "Slayer Quest" block. While an objective is open (The Park's "Complete Campfire
    // Trials", say) the slayer block is simply not there, and everything above saw no
    // quest at all: no timer, no kill, no profit, no RNG meter. So when the sidebar
    // has had no slayer block for a few seconds, the same state is driven from two
    // other things the server controls:
    //   chat      - "SLAYER QUEST STARTED!" / "SLAYER QUEST COMPLETE!" (exact system
    //               lines; a player's message always carries their name in front),
    //               the "» Slay ... worth of Wolves." line and the "Wolf Slayer LVL"
    //               line for which boss it is;
    //   the world - the boss's own nametag with our "Spawned by" label under it: the
    //               boss is alive from the first tick it is seen, and its tier is
    //               read from the tag ("Sven Packmaster IV").
    // The sidebar stays the source wherever it shows the quest; this never runs then.

    private static boolean fbQuest;             // chat says a quest is running
    private static long fbQuestStartedAt;
    private static SlayerBoss fbBoss;           // its boss, as far as known
    private static boolean fbDriving;           // the state was set here, not from the sidebar
    private static boolean fbSkipNextComplete;  // that completion's kill was taken at the cocoon
    private static long fbGoneAtMs;             // when our boss left the world (0 while it is there)
    private static long fbIgnoreBossUntil;      // just after a kill a dying boss can still be standing
    private static long lastSkyBlockSidebarMs;
    private static int fbScanTick;
    private static boolean fbLoggedLabel, fbLoggedNoTier;
    private static final java.util.EnumMap<SlayerBoss, Integer> TIER_MEMO = new java.util.EnumMap<>(SlayerBoss.class);
    private static SlayerBoss fbLvlBoss;        // boss named by the last "X Slayer LVL" line
    private static long fbLvlAt;
    private static final java.util.EnumMap<SlayerBoss, Long> RNG_PREV = new java.util.EnumMap<>(SlayerBoss.class);

    private static final java.util.regex.Pattern FB_LVL = java.util.regex.Pattern.compile(
            "^(?:»\\s*)?(Zombie|Spider|Wolf|Enderman|Blaze|Vampire) Slayer LVL \\d+.*");
    private static final java.util.regex.Pattern FB_RNG = java.util.regex.Pattern.compile(
            "^RNG Meter - ([\\d,]+) Stored XP$");

    /** True when the sidebar has shown no slayer block for long enough that it is not just a redraw. */
    private static boolean sidebarSilent() {
        return lastQuestSeenMs == 0 || System.currentTimeMillis() - lastQuestSeenMs > QUEST_GONE_GRACE_MS;
    }

    /** Which boss a chat line is about, by the mob family it names. */
    static SlayerBoss familyOf(String text) {
        if (text == null) return null;
        String l = text.toLowerCase(java.util.Locale.ROOT);
        if (l.contains("zombie")) return SlayerBoss.REVENANT_HORROR;
        if (l.contains("spider")) return SlayerBoss.TARANTULA_BROODFATHER;
        if (l.contains("wolf") || l.contains("wolves")) return SlayerBoss.SVEN_PACKMASTER;
        if (l.contains("enderm")) return SlayerBoss.VOIDGLOOM_SERAPH;
        if (l.contains("vampire")) return SlayerBoss.RIFTSTALKER_BLOODFIEND;
        if (l.contains("blaze")) return SlayerBoss.INFERNO_DEMONLORD;
        return null;
    }

    /** Boss and tier from a nametag; tier -1 when the tag does not carry one. Null when it is not a slayer boss, or it is dead. */
    static Object[] parseBossLabel(String label) {
        if (label == null) return null;
        String up = label.replaceAll("§.", "").toUpperCase(java.util.Locale.ROOT).trim();
        if (up.isEmpty() || up.contains("SPAWNED BY")) return null;
        SlayerBoss boss = null;
        int tier = -1;
        if (up.contains("ATONED HORROR")) { boss = SlayerBoss.REVENANT_HORROR; tier = 5; }
        else if (up.contains("CONJOINED BROOD")) { boss = SlayerBoss.TARANTULA_BROODFATHER; tier = 5; }
        else {
            for (SlayerBoss b : SlayerBoss.values()) {
                if (up.contains(b.displayName.toUpperCase(java.util.Locale.ROOT))) { boss = b; break; }
            }
        }
        if (boss == null) return null;
        String[] tok = up.split("\\s+");
        for (String t : tok) {
            if (t.equals("0❤") || t.startsWith("0/")) return null;   // health 0: this one is already dead
            switch (t) {                                           // a whole word, never letters picked out of a name
                case "I" -> tier = 1;
                case "II" -> tier = 2;
                case "III" -> tier = 3;
                case "IV" -> tier = 4;
                case "V" -> tier = 5;
                default -> { }
            }
        }
        return new Object[]{boss, tier};
    }

    /** "Spawned by: Name" naming exactly this player (not a longer name that starts the same). */
    static boolean ownerLabel(String label, String us) {
        if (label == null || us == null || us.isEmpty()) return false;
        String s = label.replaceAll("§.", "");
        if (!s.toLowerCase(java.util.Locale.ROOT).contains("spawned by")) return false;
        int i = s.indexOf(us);
        while (i >= 0) {
            int end = i + us.length();
            boolean left = i == 0 || !nameChar(s.charAt(i - 1));
            boolean right = end >= s.length() || !nameChar(s.charAt(end));
            if (left && right) return true;
            i = s.indexOf(us, i + 1);
        }
        return false;
    }

    private static boolean nameChar(char c) {
        return c == '_' || (c >= '0' && c <= '9') || (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
    }

    /** Tier from how much one kill added to the RNG meter (slayer XP of the tier, times at most a few bonuses). */
    static int tierFromMeterGain(long gain) {
        int[] base = {5, 25, 100, 500, 1500};
        for (int i = 0; i < base.length; i++) if (gain >= base[i] && gain <= base[i] * 1.6) return i + 1;
        return -1;
    }

    private static SlayerBoss lastBoss() {
        if (fbBoss == null) {
            try {
                String s = com.duckeslayer.config.DuckeAddonsConfig.getString("slayerLastBoss", "");
                if (s != null && !s.isEmpty()) fbBoss = SlayerBoss.valueOf(s);
            } catch (Throwable ignored) {}
        }
        return fbBoss;
    }

    private static int rememberedTier(SlayerBoss b) {
        if (b == null) return -1;
        Integer t = TIER_MEMO.get(b);
        if (t != null) return t;
        int v = -1;
        try { v = com.duckeslayer.config.DuckeAddonsConfig.getInt("slayerLastTier_" + b.name(), -1); } catch (Throwable ignored) {}
        if (v >= 1 && v <= 5) { TIER_MEMO.put(b, v); return v; }
        return -1;
    }

    /** Note the boss (and tier, when known) of the quest in hand, for the times nothing on screen says it. */
    private static void remember(SlayerBoss b, int tier) {
        if (b == null) return;
        if (fbBoss != b) {
            fbBoss = b;
            try { com.duckeslayer.config.DuckeAddonsConfig.setString("slayerLastBoss", b.name()); } catch (Throwable ignored) {}
        }
        if (tier >= 1 && tier <= 5) {
            Integer old = TIER_MEMO.put(b, tier);
            if (old == null || old != tier) {
                try { com.duckeslayer.config.DuckeAddonsConfig.setInt("slayerLastTier_" + b.name(), tier); } catch (Throwable ignored) {}
            }
        }
    }

    /** Chat lines that describe the quest. Called for every chat line, sidebar or not. */
    private static void fallbackChat(String line) {
        long now = System.currentTimeMillis();
        if (line.equals("SLAYER QUEST STARTED!")) {
            fbQuest = true;
            fbQuestStartedAt = now;
            fbSkipNextComplete = false;
            return;
        }
        if (fbQuest && now - fbQuestStartedAt < 3000 && line.startsWith("»")) {
            SlayerBoss b = familyOf(line);                  // "» Slay 3,000 Combat XP worth of Wolves."
            if (b != null) remember(b, -1);
            return;
        }
        java.util.regex.Matcher lv = FB_LVL.matcher(line);
        if (lv.matches()) {                                 // "Wolf Slayer LVL 9 - ..." in the completion block
            fbLvlBoss = familyOf(lv.group(1));
            fbLvlAt = now;
            if (fbLvlBoss != null && sidebarSilent()) remember(fbLvlBoss, -1);
            return;
        }
        java.util.regex.Matcher rm = FB_RNG.matcher(line);
        if (rm.matches() && fbLvlBoss != null && now - fbLvlAt < 3000) {
            try {
                long v = Long.parseLong(rm.group(1).replace(",", ""));
                Long prev = RNG_PREV.put(fbLvlBoss, v);
                if (prev != null && sidebarSilent()) {
                    int t = tierFromMeterGain(v - prev);
                    if (t >= 1 && t <= fbLvlBoss.maxTier()) remember(fbLvlBoss, t);
                }
            } catch (NumberFormatException ignored) {}
        }
    }

    /** "SLAYER QUEST COMPLETE!": one boss died. */
    private static void fallbackOnComplete() {
        boolean skip = fbSkipNextComplete;
        fbSkipNextComplete = false;
        fbQuest = false;
        if (!sidebarSilent()) return;                       // the sidebar recorder has this kill
        if (skip) {                                         // the cocooned boss: counted when it was cocooned
            if (fbDriving && !bossAlive) reset();
            return;
        }
        fallbackKill("quest complete");
    }

    /** "YOU COCOONED YOUR SLAYER BOSS": that boss is dead now; its quest only completes when the cocoon hatches. */
    private static void fallbackOnCocoon() {
        if (!sidebarSilent()) return;
        fallbackKill("cocooned");
        fbSkipNextComplete = true;
    }

    /** Record one kill without a sidebar: timed when the boss was seen alive, counted only when it never was. */
    private static void fallbackKill(String why) {
        long now = System.currentTimeMillis();
        boolean seen = bossAlive && currentBoss != null && currentTier >= 1 && startTimeMs > 0;
        SlayerBoss b = seen ? currentBoss : lastBoss();
        int tier = seen ? currentTier : rememberedTier(b);
        if (b == null || tier < 1) {
            System.out.println("[DuckeSlayer/Tracker] sidebar-less kill (" + why + ") NOT counted - boss or tier unknown");
            if (fbDriving) reset();
            return;
        }
        long duration = -1;
        if (seen) {
            long end = now;
            long died = SlayerBossEntityTracker.lastBoundDeathAt();
            if (died >= startTimeMs && died < end) end = died;                 // the mob itself was seen dying
            if (fbGoneAtMs >= startTimeMs && fbGoneAtMs < end) end = fbGoneAtMs; // or its nametag left the world
            duration = Math.max(0, end - startTimeMs);
        }
        System.out.println("[DuckeSlayer/Tracker] sidebar-less kill (" + why + "): " + b.displayWithTier(tier)
                + (duration >= 0 ? " in " + duration + "ms" : ", boss never seen - counted without a time"));
        SlayerBossEntityTracker.consumeBoundDeath();
        if (duration >= 0) {
            // Kept in your own times, like every kill.
            try {
                SlayerKillStore.AddResult result = SlayerKillStore.addKill(b, tier, duration);
                notifyKill(b, tier, duration, result);
            } catch (Throwable t) {
                System.out.println("[DuckeSlayer/Tracker] could not store the kill time: " + t);
            }
        }
        try { SlayerXpTracker.onBossSlain(b, tier); } catch (Throwable ignored) {}
        lastKillBoss = b;
        lastKillTier = tier;
        lastKillDurationMs = duration;
        lastKillAtMs = now;
        fbIgnoreBossUntil = now + 300;
        reset();
    }

    /** Our own boss in the world: {boss, tier (-1 unknown), nametag text}, or null. */
    private static Object[] scanOwnBoss(Minecraft mc) {
        String us = mc.player.getName().getString();
        for (net.minecraft.world.entity.Entity e : mc.level.entitiesForRendering()) {
            if (!(e instanceof net.minecraft.world.entity.decoration.ArmorStand as)) continue;
            if (!as.hasCustomName() || as.getCustomName() == null) continue;
            String own = as.getCustomName().getString();
            if (own.indexOf("pawned by") < 0 || !ownerLabel(own, us)) continue;
            List<net.minecraft.world.entity.decoration.ArmorStand> near = mc.level.getEntitiesOfClass(
                    net.minecraft.world.entity.decoration.ArmorStand.class, as.getBoundingBox().inflate(1.5, 3.5, 1.5),
                    x -> x.hasCustomName() && x.getCustomName() != null);
            for (net.minecraft.world.entity.decoration.ArmorStand s : near) {
                String text = s.getCustomName().getString();
                Object[] f = parseBossLabel(text);
                if (f != null) return new Object[]{f[0], f[1], text.replaceAll("§.", "")};
            }
        }
        return null;
    }

    /** Runs after the sidebar poll; does something only while the sidebar shows no slayer block. */
    private static void pollFallback(Minecraft mc) {
        long now = System.currentTimeMillis();
        if (!sidebarSilent()) return;
        if (now - lastSkyBlockSidebarMs > QUEST_GONE_GRACE_MS) return;      // not on SkyBlock
        try {
            com.duckeslayer.area.WaypointArea area = com.duckeslayer.area.SkyBlockAreaDetector.current();
            if (area == com.duckeslayer.area.WaypointArea.DUNGEON_HUB
                    || area == com.duckeslayer.area.WaypointArea.CATACOMBS) return;
        } catch (Throwable ignored) {}
        boolean fighting = bossAlive && fbDriving;
        // With a quest running look every tick (bosses here die within a few); otherwise twice a second,
        // which also picks up a quest that was already running when the game started.
        if (!fighting && !fbQuest && ++fbScanTick < 10) return;
        fbScanTick = 0;

        Object[] f = now < fbIgnoreBossUntil ? null : scanOwnBoss(mc);
        if (f != null) {
            SlayerBoss boss = (SlayerBoss) f[0];
            int tier = (Integer) f[1];
            if (tier < 1) tier = rememberedTier(boss);
            if (tier < 1) {
                if (!fbLoggedNoTier) {
                    fbLoggedNoTier = true;
                    System.out.println("[DuckeSlayer/Tracker] sidebar-less boss seen but its tier is not known yet; nametag: '" + f[2] + "'");
                }
                return;
            }
            if (!fbLoggedLabel) {
                fbLoggedLabel = true;
                System.out.println("[DuckeSlayer/Tracker] sidebar shows no slayer quest - reading the boss from its nametag: '"
                        + f[2] + "' -> " + boss.displayWithTier(tier));
            }
            remember(boss, tier);
            fbGoneAtMs = 0;
            if (!bossAlive || currentBoss != boss || currentTier != tier) {
                currentBoss = boss;
                currentTier = tier;
                if (cocoonRespawnAtMs > 0 && Math.abs(now - cocoonRespawnAtMs) <= 10_000L) startTimeMs = cocoonRespawnAtMs;
                else startTimeMs = now;
                cocoonRespawnAtMs = -1L;
                bossAlive = true;
                preSpawnBoss = null;
                preSpawnTier = -1;
                preSpawnProgress = null;
                fbDriving = true;
                fbQuest = true;
                System.out.println("[DuckeSlayer] Slayer: " + boss.displayWithTier(tier) + " started (no sidebar quest; from nametag)");
            }
            return;
        }
        if (fighting) {
            if (fbGoneAtMs == 0) fbGoneAtMs = now;                       // dead or out of sight: the clock stops here
            else if (now - fbGoneAtMs > 30_000L && !fbQuest) reset();    // and nothing ever said it died
            return;
        }
        if (bossAlive) return;
        if (fbQuest) {
            SlayerBoss b = lastBoss();
            int tier = rememberedTier(b);
            if (b != null && tier >= 1 && (preSpawnBoss != b || preSpawnTier != tier)) {
                preSpawnBoss = b;
                preSpawnTier = tier;
                preSpawnProgress = null;                                 // the progress numbers only exist on the sidebar
                fbDriving = true;
            }
        } else if (fbDriving && preSpawnBoss != null) {
            reset();
        }
    }

    // ─── Public entry points ─────────────────────────────────────────────

    /** Called every client tick from DuckeAddonsClient. */
    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null || mc.player == null) return;
        long now = mc.level.getGameTime();
        if (now == lastPollTick) return;
        lastPollTick = now;
        evaluateDeferredReconcile();
        pollSidebar();
        pollFallback(mc);
    }

    /**
     * Called from the chat listener with the raw Component.
     *
     * <p>The {@code stripped} convenience parameter is the plain text (no §-codes) for
     * cheap string checks; style inspection happens on {@code raw}.
     */
    public static void onChat(Component raw, String stripped) {
        if (raw == null || stripped == null) return;
        String upper = stripped.toUpperCase();
        String exact = stripped.trim();
        try { fallbackChat(exact); } catch (Throwable ignored) {}

        // Cocoon = you killed the boss, but instead of the normal post-kill
        // reset, Hypixel rerolls and respawns the same tier immediately. In
        // chat you see "YOU COCOONED YOUR SLAYER BOSS" and then exactly 6
        // seconds later the new boss spawns. To keep the timer accurate we
        // DO NOT reset startTimeMs to "now" here — by the time the cocoon
        // chat fires, the previous boss is already dead and reset() has
        // nulled currentBoss. Instead, set a pending-respawn timestamp. The
        // scoreboard scan consults this when it next detects the boss alive
        // and uses (chat_fire_time + 6s) as the new start, not System.now.
        if (upper.contains("YOU COCOONED YOUR SLAYER BOSS")) {
            if (!hasMatchingColor(raw, ChatFormatting.DARK_RED, ChatFormatting.RED)) {
                System.out.println("[DuckeSlayer] Slayer: cocoon message without expected color, ignored");
                return;
            }
            // No sidebar quest block: this chat line is the only word that the boss died.
            try { fallbackOnCocoon(); } catch (Throwable ignored) {}
            // Chained cocoon: if the PREVIOUS respawned boss was never
            // recorded, this very cocoon proves it lived and just died —
            // reconcile it before re-arming for the new respawn.
            reconcilePendingCocoonKill("respawned boss cocooned again with no record");
            cocoonRespawnAtMs = System.currentTimeMillis() + 6000L;
            System.out.println("[DuckeSlayer] Slayer: cocoon detected — respawn expected at " + cocoonRespawnAtMs);
            cocoonCheckRespawnAt = cocoonRespawnAtMs;
            cocoonCheckUntil = cocoonRespawnAtMs + 30_000L;
            cocoonCheckBoss = currentBoss != null ? currentBoss : lastKillBoss;
            cocoonCheckTier = currentBoss != null ? currentTier : lastKillTier;
            cocoonCheckHatchCompleteSeen = false;
            // (No profit hook here — the profit tracker's own chat counter
            // already counts the cocoon death via its hatch-time
            // "SLAYER QUEST COMPLETE!"; a second source double-counted.)
            return;
        }

        // Quest complete = a boss DIED (Hypixel fires exactly one per
        // death, cocoon deaths included — their quest completes at hatch,
        // and the respawned boss belongs to the next quest). While a
        // cocoon window is armed, sequence the completes: the FIRST is
        // the cocooned boss's own quest at hatch (that death was already
        // recorded at cocoon time — ignore); the SECOND is the respawned
        // boss dying. If no sidebar record covered the respawn by then,
        // that kill was sidebar-blind — schedule the deferred count-only
        // reconcile (4s, so a racing sidebar record still cancels it).
        // NOTE: do NOT trigger this off "SLAYER QUEST STARTED" — the
        // start line at hatch arrives while the respawn is still ALIVE
        // and produced a phantom +1 whenever it took >4s to kill.
        if (exact.equals("SLAYER QUEST COMPLETE!")) {
            try { fallbackOnComplete(); } catch (Throwable ignored) {}
        }
        if (upper.contains("SLAYER QUEST COMPLETE")) {
            long nowMs = System.currentTimeMillis();
            if (cocoonCheckRespawnAt > 0 && nowMs <= cocoonCheckUntil) {
                if (!cocoonCheckHatchCompleteSeen) {
                    cocoonCheckHatchCompleteSeen = true;
                    System.out.println("[DuckeSlayer/Tracker] hatch-time quest complete "
                            + "(cocooned boss's own quest) — respawn window stays armed");
                } else {
                    reconcilePendingCocoonKill("respawn quest completed with no sidebar record");
                    cocoonCheckRespawnAt = -1L;
                    cocoonCheckUntil = -1L;
                }
            }
            return;
        }

        // Fail = quest aborted, don't record
        // Seen variants: "SLAYER QUEST FAILED!", "Your slayer quest has been cancelled!"
        if (upper.contains("SLAYER QUEST FAILED")
                || upper.contains("SLAYER QUEST HAS BEEN CANCELLED")
                || upper.contains("SLAYER QUEST HAS BEEN CANCELED")) {
            if (!hasMatchingColor(raw, ChatFormatting.DARK_RED, ChatFormatting.RED)) {
                System.out.println("[DuckeSlayer] Slayer: fail message without expected color, ignored");
                return;
            }
            if (bossAlive) {
                System.out.println("[DuckeSlayer] Slayer: quest failed — discarding active timer");
            }
            cocoonCheckRespawnAt = -1L;
            cocoonCheckUntil = -1L;
            fbQuest = false;
            fbSkipNextComplete = false;
            reset();
        }
    }

    // ─── Sidebar parsing ─────────────────────────────────────────────────

    /**
     * Read the SkyBlock sidebar scoreboard. SkyBlock renders the slayer quest as a block
     * of three lines:
     * <pre>
     * Slayer Quest
     *   Sven Packmaster IV
     *   (327/2.4k) Combat X        ← PRE-SPAWN — farming combat XP to spawn boss
     * </pre>
     * <pre>
     * Slayer Quest
     *   Sven Packmaster IV
     *   Slay the boss!             ← boss is alive and must be killed
     * </pre>
     * <pre>
     * Slayer Quest
     *   Sven Packmaster IV
     *   Boss slain!                ← boss is dead (§a green)
     * </pre>
     *
     * <p>We only start the timer when we see the "Slay the boss!" signal — the
     * pre-spawn XP-progress state isn't a kill in progress.
     */
    private static void pollSidebar() {
        Minecraft mc = Minecraft.getInstance();
        Scoreboard board = mc.level.getScoreboard();
        if (board == null) return;
        Objective sidebar = board.getDisplayObjective(DisplaySlot.SIDEBAR);
        if (sidebar == null) {
            // No sidebar - but the display objective is briefly cleared
            // or swapped during Hypixel's own updates, so require the
            // quest to be gone for the full grace window before
            // dropping state (flicker-proof; see lastQuestSeenMs).
            if (fbDriving) {
                if (System.currentTimeMillis() - lastSkyBlockSidebarMs > QUEST_GONE_GRACE_MS) reset();
                return;
            }
            if ((bossAlive || preSpawnBoss != null) && questGoneConfirmed()) reset();
            return;
        }
        try {
            String title = ChatFormatting.stripFormatting(sidebar.getDisplayName().getString());
            String t = title == null ? "" : title.replaceAll("§.", "").toUpperCase();
            boolean skyblock = t.contains("SKYBLOCK") || t.contains("SKIBLOCK");
            if (!skyblock) {
                com.duckeslayer.area.WaypointArea area = com.duckeslayer.area.SkyBlockAreaDetector.current();
                skyblock = area != null && area != com.duckeslayer.area.WaypointArea.VANILLA
                        && area != com.duckeslayer.area.WaypointArea.UNKNOWN;
            }
            if (skyblock) lastSkyBlockSidebarMs = System.currentTimeMillis();
        } catch (Throwable ignored) {}

        List<PlayerScoreEntry> scores = new ArrayList<>(board.listPlayerScores(sidebar));
        scores.sort(Comparator.comparingInt(PlayerScoreEntry::value).reversed());

        // Pull all sidebar text lines (stripped), in display order
        List<String> lines = new ArrayList<>();
        for (PlayerScoreEntry entry : scores) {
            String owner = entry.owner();
            if (owner == null) continue;
            PlayerTeam team = board.getPlayersTeam(owner);
            String display = team != null
                    ? team.getPlayerPrefix().getString() + owner + team.getPlayerSuffix().getString()
                    : owner;
            String stripped = ChatFormatting.stripFormatting(display);
            if (stripped != null) {
                stripped = stripped.replaceAll("§.", "").trim();
                if (!stripped.isEmpty()) lines.add(stripped);
            }
        }

        // Locate "Slayer Quest" header; the two lines directly after it are the boss
        // identifier and the status line.
        int headerIdx = -1;
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).toLowerCase().contains("slayer quest")) {
                headerIdx = i;
                break;
            }
        }

        if (headerIdx < 0 || headerIdx + 1 >= lines.size()) {
            // No slayer quest block - either it truly ended, or this is
            // one of Hypixel's non-atomic sidebar rewrites where the
            // block is missing for a poll or two. Only reset once it
            // has been continuously gone for the grace window.
            if (fbDriving) return;      // nothing to lose: this state never came from the sidebar
            if ((bossAlive || preSpawnBoss != null) && questGoneConfirmed()) reset();
            return;
        }

        lastQuestSeenMs = System.currentTimeMillis();
        fbDriving = false;              // the sidebar shows the quest: it is the source again
        String bossLine = lines.get(headerIdx + 1);
        String statusLine = headerIdx + 2 < lines.size() ? lines.get(headerIdx + 2) : "";
        String statusLower = statusLine.toLowerCase();

        SlayerBoss detected = SlayerBoss.match(bossLine);
        int tier = SlayerBoss.parseTier(bossLine);
        if (detected == null || tier < 1) return;
        remember(detected, tier);

        if (!statusLine.toLowerCase().contains("boss slain")) slainPolls = 0;

        // "Boss slain!" is the end trigger — record the kill.
        // DEBOUNCED: right after a quest starts, Hypixel updates the
        // boss line and the status line non-atomically, so the sidebar
        // can briefly show the NEW boss with the PREVIOUS kill's stale
        // "Boss slain!" status — that race was recording bogus 0:00.4
        // and 0:01.0 kills. Require the slain status on 3 consecutive
        // polls AND a boss that lived at least 2 seconds.
        if (statusLower.contains("boss slain")) {
            if (++slainPolls < 3) return;
            boolean livedLongEnough = System.currentTimeMillis() - startTimeMs >= 2000;
            // Sub-2s kills are REAL for this user (one-shot low tiers):
            // accept them when the entity tracker saw the bound boss die
            // in the world within the last 3s. The stamp is consumed on
            // record, so the stale "Boss slain!" flicker right after the
            // next quest starts finds no evidence and still needs the 2s
            // floor — the race the debounce was built for stays dead.
            boolean entityDeathEvidence = SlayerBossEntityTracker.recentBoundDeath(3000);
            if (bossAlive && currentBoss == detected && currentTier == tier && startTimeMs > 0
                    && (livedLongEnough || entityDeathEvidence)) {
                long duration = System.currentTimeMillis() - startTimeMs;
                if (!livedLongEnough) {
                    System.out.println("[DuckeSlayer/Tracker] fast-kill recorded via entity-death evidence ("
                            + duration + "ms)");
                }
                SlayerBossEntityTracker.consumeBoundDeath();
                SlayerKillStore.AddResult result = SlayerKillStore.addKill(currentBoss, currentTier, duration);
                notifyKill(currentBoss, currentTier, duration, result);
                // Count the kill toward this session's slayer XP per hour.
                try { SlayerXpTracker.onBossSlain(currentBoss, currentTier); }
                catch (Throwable ignored) {}
                // Latch the kill into the grace-window fields so the HUD can keep showing
                // the result for a few seconds while the sidebar transitions back to the
                // pre-spawn grind status line.
                lastKillBoss = currentBoss;
                lastKillTier = currentTier;
                lastKillDurationMs = duration;
                lastKillAtMs = System.currentTimeMillis();
                if (cocoonCheckRespawnAt > 0 && lastKillAtMs >= cocoonCheckRespawnAt) {
                    cocoonCheckRespawnAt = -1L;
                    cocoonCheckUntil = -1L;
                }
                if (pendingReconcileEvalAt > 0 && lastKillAtMs >= pendingReconcileRespawnAt) {
                    pendingReconcileEvalAt = -1L;
                    pendingReconcileBoss = null;
                    System.out.println("[DuckeSlayer/Tracker] deferred reconcile CANCELED — sidebar record arrived");
                }
            }
            reset();
            return;
        }

        // Boss-alive signals: the only two text shapes that mean "the boss has spawned
        // and is being fought right now". Everything else counts as pre-spawn.
        //   1. Literal "Slay the boss!"
        //   2. A mm:ss countdown timer ("5:23" or "5:23 / 10:00")
        boolean looksAlive = statusLower.contains("slay the boss")
                || looksLikeTimer(statusLower);

        if (!looksAlive) {
            // Pre-spawn: could be "(327/2.4k) Combat X" (Sven/Tarantula/Voidgloom XP grind)
            // or "11/91 Kills" (Revenant/others — kill-count grind). Either way the quest
            // is active but the boss hasn't spawned, so DO NOT start the timer.
            // Also covers server-join where the status line is transient/unknown — defaulting
            // to pre-spawn means the HUD reflects the active quest immediately.
            if (bossAlive) reset();
            preSpawnBoss = detected;
            preSpawnTier = tier;
            // Capture the cleaned status line as the progress display — trim leading
            // parens/spaces but keep the counters intact so the HUD shows "11/91 Kills"
            // or "(327/2.4k) Combat".
            preSpawnProgress = statusLine.trim();
            return;
        }

        // State transition: boss has just spawned (or changed) — start the timer.
        if (!bossAlive || currentBoss != detected || currentTier != tier) {
            currentBoss = detected;
            currentTier = tier;
            long now = System.currentTimeMillis();
            // If a cocoon respawn was pending, anchor startTimeMs to the
            // expected respawn moment (chat_time + 6s). The 6s buffer absorbs
            // the period where the boss is in the process of spawning so the
            // displayed kill time matches the actual fight.
            //
            // Safety: only honor a cocoon anchor if it's within ±10s of "now",
            // so a stale cocoon flag from a previous unrelated run can't set a
            // wildly wrong start time.
            if (cocoonRespawnAtMs > 0 && Math.abs(now - cocoonRespawnAtMs) <= 10_000L) {
                startTimeMs = cocoonRespawnAtMs;
                System.out.println("[DuckeSlayer] Slayer: cocoon respawn consumed, timer anchored to " + startTimeMs);
            } else {
                startTimeMs = now;
            }
            cocoonRespawnAtMs = -1L;
            bossAlive = true;
            preSpawnBoss = null;
            preSpawnTier = -1;
            preSpawnProgress = null;
            System.out.println("[DuckeSlayer] Slayer: " + detected.displayWithTier(tier) + " started");
        }
    }

    /** "5:23" or "5:23 / 10:00" style countdown timers. */
    private static boolean looksLikeTimer(String lower) {
        return lower.matches(".*\\b\\d+:\\d{2}\\b.*");
    }

    /**
     * Clear all tracked state. Called from {@code DuckeAddonsClient} on world change
     * so joining a new server / swapping islands doesn't carry over a stale boss name
     * in the HUD while the scoreboard hasn't loaded yet.
     */
    public static void reset() {
        currentBoss = null;
        currentTier = -1;
        startTimeMs = -1L;
        cocoonRespawnAtMs = -1L;
        bossAlive = false;
        preSpawnBoss = null;
        preSpawnTier = -1;
        fbDriving = false;
        fbGoneAtMs = 0;
        preSpawnProgress = null;
    }

    // ─── Notifications ───────────────────────────────────────────────────

    /**
     * Chat line after a kill that is a new personal best, or the first kill of that
     * boss and tier. The time itself is already in {@link SlayerKillStore}, on this
     * computer; nothing is sent anywhere.
     */
    private static void notifyKill(SlayerBoss boss, int tier, long durationMs,
                                   SlayerKillStore.AddResult result) {
        if (!result.wasNewPB()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null) return;

        String abbr = boss.abbreviatedWithTier(tier);
        String newTime = SlayerKillStore.formatDuration(durationMs);
        String lead = result.wasFirstKill() ? "First kill " : "New PB ";

        net.minecraft.network.chat.MutableComponent msg = net.minecraft.network.chat.Component
                .literal("[DuckeSlayer] ").withStyle(ChatFormatting.GREEN)
                .append(net.minecraft.network.chat.Component.literal("Wow! " + lead)
                        .withStyle(ChatFormatting.WHITE))
                .append(net.minecraft.network.chat.Component.literal(abbr)
                        .withStyle(ChatFormatting.GOLD))
                .append(net.minecraft.network.chat.Component.literal(" Kill: ")
                        .withStyle(ChatFormatting.WHITE))
                .append(net.minecraft.network.chat.Component.literal(newTime)
                        .withStyle(ChatFormatting.AQUA));

        mc.player.sendSystemMessage(msg);
    }

    // ─── Component color verification ────────────────────────────────────

    /**
     * Returns true iff the Component's style (or any sibling's style) uses one of the
     * expected {@link ChatFormatting} colors. This is the core anti-cheat: Hypixel's
     * system messages carry specific colors set by the server; player-typed chat is
     * rendered with the player's default color (or their rank color) and will not match.
     *
     * @param component the message component (or any sub-component)
     * @param expected  one or more accepted colors
     */
    private static boolean hasMatchingColor(Component component, ChatFormatting... expected) {
        if (component == null) return false;
        Style style = component.getStyle();
        if (style != null) {
            TextColor c = style.getColor();
            if (c != null) {
                for (ChatFormatting f : expected) {
                    Integer legacyColor = legacyColorOf(f);
                    if (legacyColor != null && c.getValue() == legacyColor.intValue()) return true;
                }
            }
        }
        for (Component sib : component.getSiblings()) {
            if (hasMatchingColor(sib, expected)) return true;
        }
        return false;
    }

    /**
     * 26.2 compatibility helper for the now-removed
     * {@code ChatFormatting.getColor()}. In 1.21.12 / Fabric 26.2
     * Mojang stripped the color int off the {@code ChatFormatting}
     * enum — the wire-protocol color values still exist conceptually
     * but the enum no longer carries them as a public field.
     *
     * <p>The legacy MC color palette has been stable since Beta 1.3
     * (the same hex values are documented in the §-code reference for
     * every public protocol document), so embedding the lookup table
     * here is correct and stable. Returns {@code null} for formatting
     * codes that aren't actual colors (OBFUSCATED, BOLD, etc.).
     */
    private static Integer legacyColorOf(ChatFormatting f) {
        return switch (f) {
            case BLACK         -> 0x000000;
            case DARK_BLUE     -> 0x0000AA;
            case DARK_GREEN    -> 0x00AA00;
            case DARK_AQUA     -> 0x00AAAA;
            case DARK_RED      -> 0xAA0000;
            case DARK_PURPLE   -> 0xAA00AA;
            case GOLD          -> 0xFFAA00;
            case GRAY          -> 0xAAAAAA;
            case DARK_GRAY     -> 0x555555;
            case BLUE          -> 0x5555FF;
            case GREEN         -> 0x55FF55;
            case AQUA          -> 0x55FFFF;
            case RED           -> 0xFF5555;
            case LIGHT_PURPLE  -> 0xFF55FF;
            case YELLOW        -> 0xFFFF55;
            case WHITE         -> 0xFFFFFF;
            default            -> null;
        };
    }
}
