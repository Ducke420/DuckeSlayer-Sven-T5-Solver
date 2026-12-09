package com.duckeslayer.profit;

import com.duckeslayer.config.DuckeAddonsConfig;
import com.duckeslayer.slayer.SlayerBoss;
import com.duckeslayer.slayer.SlayerTimer;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Slayer Item Profit Tracker — counts every item gained while a slayer
 * quest is active, prices it (bazaar instant-buy first, else lowest
 * BIN via {@link Prices}), subtracts the coins paid to start
 * quests, and shows running profit as the Profit tab of the Slayer
 * Timer panel, laid out like SkyHanni's Slayer Profit Tracker.
 *
 * <h3>Item intake — two paths</h3>
 * <ol>
 *   <li><b>Physical pickups</b> — {@link ItemPickupLog}'s per-tick
 *       inventory diff. Only fires
 *       with no screen open, so bazaar buys / chest moves / sack
 *       pulls never count.</li>
 *   <li><b>Sack-routed drops</b> — Hypixel's "[Sacks] +N items" chat
 *       line carries the per-item breakdown in a sibling's
 *       hover text ("Added items: +64 Wolf Tooth (Wolf Tooth Sack)").
 *       {@link #onSackChat} walks the component's siblings for the
 *       "Added" hover and books every positive line. Requires the
 *       Hypixel "Sack Notifications" chat setting to be ON (it is by
 *       default) — with it off there is nothing on the wire to
 *       read.</li>
 * </ol>
 * Both paths gate on the same quest-context rule: live boss →
 * pre-spawn quest → just-killed boss within 30s.
 *
 * <h3>Kills</h3>
 * <p>Counted from the "SLAYER QUEST COMPLETE!" chat line (400ms
 * duplicate-delivery dedup — never a human-pace floor) —
 * the earlier sidebar-grace edge detector both missed sub-6s
 * back-to-back kills and could double-fire on long grace windows; the
 * chat line is exactly once per completion (same trigger philosophy as
 * SlayerExpChat's fast-kill credit fix).
 *
 * <h3>Spawn costs</h3>
 * <p>"SLAYER QUEST STARTED!" arms a pending flag; the next tick that
 * sees the quest on the sidebar resolves boss + tier and books the
 * fixed tier cost (2k/7.5k/20k/50k/100k). Vampire quests cost motes —
 * booked as 0.
 *
 * <h3>Persistence</h3>
 * <p>{@code config/duckeaddons/slayer_profit.json} — per-boss item
 * counts + kills + spawn cost total, saved debounced (5s).
 */
public final class SlayerProfitTracker {

    private SlayerProfitTracker() {}

    // Fixed quest start costs by tier (1-5) for the coin slayers.
    private static final long[] TIER_COST = {0, 2_000, 7_500, 20_000, 50_000, 100_000};

    // ─── Per-slayer drop allowlist (MIT SkyHanni-REPO constant
    // SlayerProfitTrackerItems) ────────────────────────────────────
    //
    // Without this, EVERY inventory gain during a quest was booked —
    // live screenshot: the user's own weapon flickering +1/-1 in the
    // pickup diff filed "Fanged Bouquet of Lies 17x". SkyHanni gates
    // tryAddItem on exactly this list; now we do too. Matching is
    // id-first (name → SkyBlock id via the repo index / enchant-book
    // overrides), with a prettified-base-name fallback for the short
    // window before the index is built. The user's explicit [+ Add]
    // picks BYPASS the allowlist (addManualItem is a separate path).

    private static final Map<SlayerBoss, java.util.Set<String>> ALLOWED_IDS = new java.util.HashMap<>();
    private static final Map<SlayerBoss, java.util.Set<String>> ALLOWED_BASES = new java.util.HashMap<>();
    static {
ALLOWED_IDS.put(SlayerBoss.REVENANT_HORROR, java.util.Set.of("REVENANT_FLESH", "FOUL_FLESH", "ZOMBIE_SLAYER_RUNE;1", "UNDEAD_CATALYST", "SMITE;6", "BEHEADED_HORROR", "REVENANT_CATALYST", "SNAKE_RUNE;1", "REVENANT_VISCERA", "SCYTHE_BLADE", "SMITE;7", "SHARD_OF_THE_SHREDDED", "WARDEN_HEART", "ROTTEN_FLESH", "GOLD_INGOT", "GOLDEN_POWDER", "GHOUL;3", "GHOUL;4", "DYE_MATCHA", "ATTRIBUTE_SHARD_UNDEAD_ESSENCE;1", "ATTRIBUTE_SHARD_LIFE_RECOVERY;1", "ATTRIBUTE_SHARD_MIDAS_TOUCH;1", "ATTRIBUTE_SHARD_EXPERIENCE;1", "ATTRIBUTE_SHARD_ROTTEN_PICKAXE;1", "FESTERING_MAGGOT", "SEVERED_HAND"));
        ALLOWED_IDS.put(SlayerBoss.TARANTULA_BROODFATHER, java.util.Set.of("TARANTULA_WEB", "TOXIC_ARROW_POISON", "BITE_RUNE;1", "SPIDER_CATALYST", "BANE_OF_ARTHROPODS;6", "FLY_SWATTER", "TARANTULA_TALISMAN", "DIGESTED_MOSQUITO", "SPIDER_EYE", "STRING", "BONE", "TARANTULA;3", "TARANTULA;4", "SPIDERS_DEN_TOP_TRAVEL_SCROLL", "ARACHNE_KEEPER_FRAGMENT", "BURNING_EYE", "DARKNESS_WITHIN_RUNE;1", "TARANTULA_CATALYST", "VIAL_OF_VENOM", "PRIMORDIAL_EYE", "ENSNARED_SNAIL", "SHRIVELED_WASP", "TARANTULA_SILK", "ATTRIBUTE_SHARD_ARACHNO;1", "ATTRIBUTE_SHARD_ARACHNO_RESISTANCE;1", "ATTRIBUTE_SHARD_SPIDER_ESSENCE;1", "DYE_BRICK_RED"));
        ALLOWED_IDS.put(SlayerBoss.SVEN_PACKMASTER, java.util.Set.of("WOLF_TOOTH", "HAMSTER_WHEEL", "SPIRIT_RUNE;1", "CRITICAL;6", "FURBALL", "RED_CLAW_EGG", "COUTURE_RUNE;1", "OVERFLUX_CAPACITOR", "GRIZZLY_BAIT", "BONE", "WOLF_TALISMAN", "PARK_CAVE_TRAVEL_SCROLL", "HOUND;3", "HOUND;4", "WEAK_WOLF_CATALYST", "PET_ITEM_FORAGING_SKILL_BOOST_EPIC", "DYE_CELESTE", "ATTRIBUTE_SHARD_COMBO;1"));
        ALLOWED_IDS.put(SlayerBoss.VOIDGLOOM_SERAPH, java.util.Set.of("NULL_SPHERE", "TWILIGHT_ARROW_POISON", "ENDERSNAKE_RUNE;1", "SUMMONING_EYE", "MANA_STEAL;1", "TRANSMISSION_TUNER", "NULL_ATOM", "HAZMAT_ENDERMAN", "POCKET_ESPRESSO_MACHINE", "SMARTY_PANTS;1", "DRAGON_RUNE;1", "HANDY_BLOOD_CHALICE", "SINFUL_DICE", "EXCEEDINGLY_RARE_ENDER_ARTIFACT_UPGRADER", "PET_SKIN_ENDERMAN_SLAYER", "ETHERWARP_MERGER", "JUDGEMENT_CORE", "ENCHANT_RUNE;1", "ENDER_SLAYER;7", "ENCHANTED_ENDER_PEARL", "ENDER_PEARL", "ENDERMAN_CORTEX_REWRITER", "ENDERMAN;0", "ENDERMAN;1", "ENDERMAN;2", "ENDERMAN;3", "ENDERMAN;4", "DYE_BYZANTIUM", "ATTRIBUTE_SHARD_ENDER;1", "ATTRIBUTE_SHARD_ENDER_RESISTANCE;1", "ENDSTONE_IDOL"));
        ALLOWED_IDS.put(SlayerBoss.INFERNO_DEMONLORD, java.util.Set.of("DERELICT_ASHE", "LAVATEARS_RUNE;1", "WISP_POTION", "ARROW_BUNDLE_MAGMA", "MANA_DISINTEGRATOR", "SCORCHED_BOOKS", "KELVIN_INVERTER", "BLAZE_ROD_DISTILLATE", "GLOWSTONE_DUST_DISTILLATE", "MAGMA_CREAM_DISTILLATE", "NETHER_STALK_DISTILLATE", "CRUDE_GABAGOOL_DISTILLATE", "SCORCHED_POWER_CRYSTAL", "ARCHFIEND_DICE", "FIRE_ASPECT;3", "FIERY_BURST_RUNE;1", "FLAWED_OPAL_GEM", "ULTIMATE_REITERATE;1", "HIGH_CLASS_ARCHFIEND_DICE", "WILSON_ENGINEERING_PLANS", "SUBZERO_INVERTER", "BLAZE_ASHES", "BLAZE_ROD", "ENCHANTED_BLAZE_POWDER", "NETHERRACK_LOOKING_SUNSHADE", "MILLENIA_OLD_BLAZE_ASHES", "SMOLDERING;1", "SWORD_OF_BAD_HEALTH", "DYE_FLAME", "ATTRIBUTE_SHARD_ATTACK_SPEED;1"));
        ALLOWED_IDS.put(SlayerBoss.RIFTSTALKER_BLOODFIEND, java.util.Set.of("COVEN_SEAL", "ENCHANTED_BOOK_BUNDLE_QUANTUM", "SOULTWIST_RUNE;1", "BUBBA_BLISTER", "CHOCOLATE_CHIP", "GUARDIAN_LUCKY_BLOCK", "MCGRUBBER_BURGER", "UNFANGED_VAMPIRE_PART", "ENCHANTED_BOOK_BUNDLE_THE_ONE", "HEMOVIBE", "VAMPIRIC_MELON", "DYE_SANGRIA"));
        for (var e : ALLOWED_IDS.entrySet()) {
            java.util.Set<String> bases = new java.util.HashSet<>();
            for (String id : e.getValue()) {
                String base = id.contains(";") ? id.substring(0, id.indexOf(';')) : id;
                bases.add(base.replace('_', ' ').toLowerCase(Locale.ROOT));
            }
            ALLOWED_BASES.put(e.getKey(), bases);
        }
    }

    /** Ledger name → comparable base: lowercase, no [Lvl N]/rune glyph
     *  prefixes, no trailing roman/arabic tier token. */
    private static String baseName(String name) {
        String n = name.toLowerCase(Locale.ROOT).trim();
        n = n.replaceFirst("^\\[lvl \\d+\\] ", "");
        n = n.replaceFirst("^\u25c6 ", "");
        n = n.replaceFirst(" (?:[ivx]+|\\d+)$", "");
        return n.trim();
    }

    /** SkyHanni's tryAddItem gate: only known drops of this slayer
     *  count. Unknown-id names fall back to base-name matching so the
     *  first drops before the repo index builds aren't lost. */
    private static boolean isAllowed(SlayerBoss boss, String name) {
        java.util.Set<String> ids = ALLOWED_IDS.get(boss);
        if (ids == null) return false;
        String id = resolveId(name);
        if (id != null) return ids.contains(id);
        java.util.Set<String> bases = ALLOWED_BASES.get(boss);
        return bases != null && bases.contains(baseName(name));
    }

    /**
     * Magic Find on rare-drop lines. Hypixel has written it three ways, all in the user's
     * logs: "(+309% [star] Magic Find)", then "(+144 [star] Magic Find)", and now
     * "(+144[star] Magic Find)" with no percent sign. Only the first was matched, so the
     * header kept the last value from before the change (user report: "refuses to update").
     */
    private static final Pattern MAGIC_FIND = Pattern.compile("\\(\\+([\\d,]+)%?[^)]*Magic Find\\)");

    /** The Magic Find a chat line states, or -1 when it states none. */
    static int parseMagicFind(String stripped) {
        if (stripped == null || !stripped.contains("Magic Find)")) return -1;
        Matcher mf = MAGIC_FIND.matcher(stripped);
        if (!mf.find()) return -1;
        try { return Integer.parseInt(mf.group(1).replace(",", "")); } catch (Exception e) { return -1; }
    }

    /** Header label "(+144 MF)" from the last slayer rare drop, or null when none seen yet. */
    public static String magicFindLabel() {
        int mf = DuckeAddonsConfig.getInt("slayerLastMagicFind", -1);
        return mf >= 0 ? "\u00A7b(+" + mf + " MF)" : null;
    }

    /** Hover breakdown line: "+64 Wolf Tooth (Wolf Tooth Sack)". */
    private static final Pattern SACK_CHANGE = Pattern.compile("([+-][\\d,]+) (.+?) \\((.+)\\)");

    /** Per-boss ledger. */
    public static final class BossData {
        public final Map<String, Long> items = new LinkedHashMap<>();
        public long kills = 0;
        public long spawnCost = 0;
        /** Active grinding time in ms — accumulated by tick() while a
         *  quest context exists. Only the SESSION ledger uses it (rates
         *  are live-progression numbers); never persisted. */
        public long activeMs = 0;
        /** Kill-to-kill cycle time (grind + spawn wait + fight): sum of
         *  deltas between consecutive completions and their count.
         *  SESSION ledger only; never persisted. */
        public long cycleMsSum = 0;
        public int cycleCount = 0;
    }

    private static final Map<String, BossData> data = new ConcurrentHashMap<>();
    /** Current-session ledger — same shape, never persisted. Every
     *  intake writes BOTH; the display-mode toggle picks which one
     *  the HUD / inventory editor shows. */
    private static final Map<String, BossData> sessionData = new ConcurrentHashMap<>();
    private static volatile boolean loaded = false;
    private static volatile boolean dirty = false;
    private static long lastSaveAt = 0;

    // Quest-start pending flag (armed by chat, consumed by tick).
    private static volatile long pendingQuestStartAt = 0;
    // Kill bookkeeping (chat-driven).
    private static volatile long lastKillCountedAt = 0;
    /** "boss|item" → last gain epoch ms, for SkyHanni's §a§l recent-drop
     *  amount highlight (<10s). Transient. */
    private static final Map<String, Long> lastGainAt = new ConcurrentHashMap<>();
    /** boss → previous completion epoch ms (kill-cycle average). */
    private static final Map<String, Long> lastKillAtByBoss = new ConcurrentHashMap<>();

    // ─── Pricing: item display name → coins, resolved async ──────────
    private static final Map<String, Double> priceByName = new ConcurrentHashMap<>();
    private static final java.util.Set<String> pricePending = ConcurrentHashMap.newKeySet();
    private static volatile Map<String, String> nameToId = null;      // stripped lower name → SB id
    private static volatile Map<String, String> nameToColored = null; // stripped lower name → colored display
    private static volatile boolean nameIndexBuilding = false;
    private static final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "DuckeSlayer-Profit");
        t.setDaemon(true);
        return t;
    });

    public static boolean enabled() {
        return DuckeAddonsConfig.getBoolean("slayerProfitEnabled", true);
    }

    // ─── Event intake ─────────────────────────────────────────────────

    /** Boss the current pickup/kill should be booked to, or null. */
    private static SlayerBoss activeBoss() {
        SlayerBoss b = SlayerTimer.getCurrentBoss();
        if (b != null && SlayerTimer.isBossAlive()) return b;
        if (SlayerTimer.isPreSpawn()) return SlayerTimer.getPreSpawnBoss();
        // Post-kill pickup window: drops (and their sack messages, which
        // batch up to ~3s) land after the completion line.
        SlayerBoss lk = SlayerTimer.getLastKillBoss();
        if (lk != null && System.currentTimeMillis() - lastKillCountedAt < 30_000) return lk;
        return lk != null && SlayerTimer.isInPostKillGrace() ? lk : null;
    }

    /** Physical inventory gain (from ItemPickupLog's diff). */
    /** Wall-clock of the last Archfiend Dice ROLL, set from the roll
     *  chat line. Rolling throws the dice and re-picks it up, which the
     *  inventory-diff intake would otherwise book as a fresh Inferno
     *  drop. We suppress dice item-gains for a short window after a roll. */
    private static volatile long lastDiceRollMs = 0L;
    private static final long DICE_ROLL_SUPPRESS_MS = 5_000L;

    /** Called when "Your (High Class) Archfiend Dice rolled a N!" fires. */
    public static void noteDiceRoll() { lastDiceRollMs = System.currentTimeMillis(); }

    private static boolean isArchfiendDiceName(String n) {
        return n.equalsIgnoreCase("Archfiend Dice")
                || n.equalsIgnoreCase("High Class Archfiend Dice");
    }

    public static void onItemGain(String strippedName, int delta) {
        if (!enabled() || delta <= 0 || strippedName == null || strippedName.isEmpty()) return;
        if (strippedName.equals("SkyBlock Menu") || strippedName.startsWith("Quiver ")) return;
        // A dice roll throws + re-collects the die; don't count that as a
        // drop. Only suppress within the post-roll window so a genuine
        // Inferno dice DROP (no recent roll) still books normally.
        if (isArchfiendDiceName(strippedName)
                && System.currentTimeMillis() - lastDiceRollMs <= DICE_ROLL_SUPPRESS_MS) return;
        SlayerBoss boss = activeBoss();
        if (boss == null) return;
        // .286 SHARD PICKUPS (user: "paragon shards don't always display as a
        // drop in chat, but I'm picking it up after I kill a boss — the pickup
        // log captures it"): shards now DO arrive as physical pickups. They are
        // not on any boss allowlist (ids are SHARD_<NAME>), so book them with
        // force like the announce path, and dedup against an announce for the
        // same shard inside SHARD_DEDUP_MS so a drop that fires both signals
        // is still counted once.
        if (isShardName(strippedName)) {
            String key = boss.displayName + "|" + strippedName;
            Long ann = lastShardAnnounce.get(key);
            if (ann != null && System.currentTimeMillis() - ann <= SHARD_DEDUP_MS) {
                System.out.println("[DuckeSlayer/Profit] shard pickup " + delta + "x " + strippedName + " skipped (announce already booked)");
                return;
            }
            lastShardPickup.put(key, System.currentTimeMillis());
            registerId(strippedName, shardId(strippedName));
            addItem(boss, strippedName, delta, true);
            System.out.println("[DuckeSlayer/Profit] shard pickup booked: " + delta + "x " + strippedName + " (" + boss.displayName + ")");
            return;
        }
        addItem(boss, strippedName, delta);
    }

    private static final long SHARD_DEDUP_MS = 15_000L;
    private static final Map<String, Long> lastShardAnnounce = new java.util.concurrent.ConcurrentHashMap<>();
    private static final Map<String, Long> lastShardPickup = new java.util.concurrent.ConcurrentHashMap<>();
    private static boolean isShardName(String n) {
        return n != null && n.endsWith(" Shard") && n.length() > 6 && !n.startsWith("Shard of");
    }
    /** "Paragon Shard" → SHARD_PARAGON (verified live: SHARD_ prefix + upper-snake name). */
    private static String shardId(String shard) {
        return "SHARD_" + shard.substring(0, shard.length() - " Shard".length())
                .trim().toUpperCase(Locale.ROOT).replace(' ', '_');
    }

    /**
     * "[Sacks] +N items" chat — book the hover breakdown's additions.
     * Called from the GAME dispatch with the full component (hover
     * lives on a sibling, not in the flat string).
     */
    public static void onSackChat(Component message) {
        try {
            if (!enabled() || message == null) return;
            String stripped = message.getString().replaceAll("\u00A7.", "").trim();
            if (!stripped.startsWith("[Sacks]")) return;
            SlayerBoss boss = activeBoss();
            if (boss == null) return;

            String added = findHoverText(message, "Added");
            if (added == null) return;

            Matcher m = SACK_CHANGE.matcher(added);
            while (m.find()) {
                int delta;
                try { delta = Integer.parseInt(m.group(1).replace(",", "").replace("+", "")); }
                catch (Exception ex) { continue; }
                if (delta <= 0) continue;
                String item = m.group(2).trim();
                if (!item.isEmpty()) addItem(boss, item, delta);
            }
        } catch (Throwable ignored) {}
    }

    /** First hover ShowText on the component tree whose stripped text
     *  starts with the prefix ("Added"/"Removed"), or null. */
    private static String findHoverText(Component message, String prefix) {
        List<Component> parts = new ArrayList<>();
        parts.add(message);
        parts.addAll(message.getSiblings());
        for (Component part : parts) {
            try {
                if (part.getStyle() == null) continue;
                if (!(part.getStyle().getHoverEvent() instanceof HoverEvent.ShowText show)) continue;
                String text = show.value().getString().replaceAll("\u00A7.", "");
                if (text.startsWith(prefix)) return text;
            } catch (Throwable ignored) {}
        }
        return null;
    }

    /** Shared booking for both intake paths — writes all-time AND session.
     *  Gated on the per-slayer allowlist (manual [+ Add] bypasses via
     *  its own addManualItem path). */
    private static void addItem(SlayerBoss boss, String strippedName, int delta) {
        addItem(boss, strippedName, delta, false);
    }

    /** force=true skips the allowlist — ONLY for the shard-announce
     *  intake (.168): shard ids are SHARD_<NAME> (verified live:
     *  Primordial Shard = SHARD_PRIMORDIAL) and NO boss allowlist
     *  contains any SHARD_* id, so registerId-then-addItem made
     *  isAllowed reject EVERY shard the moment its id was known —
     *  the ".162 shard drop booked" log printed while the booking was
     *  silently discarded (user: Primordial Shard "isnt being counted
     *  in the tara profit tracker"). The announce branch is already
     *  own-line + activeBoss gated, and shards can't arrive via the
     *  other intakes, so bypassing the list cannot double-count or
     *  book another player's drop. */
    private static void addItem(SlayerBoss boss, String strippedName, int delta, boolean force) {
        if (!force && !isAllowed(boss, strippedName)) return;
        ensureLoaded();
        BossData d = data.computeIfAbsent(boss.displayName, k -> new BossData());
        synchronized (d) {
            d.items.merge(strippedName, (long) delta, Long::sum);
        }
        BossData s = sessionData.computeIfAbsent(boss.displayName, k -> new BossData());
        synchronized (s) {
            s.items.merge(strippedName, (long) delta, Long::sum);
        }
        lastGainAt.put(boss.displayName + "|" + strippedName, System.currentTimeMillis());
        requestPrice(strippedName);
        markDirty();
    }

    /** Chat hook (stripped text): quest-start cost arming + kill count. */
    /** Drop-announce prefixes (mirrors RareDropCounter) — own-line only,
     *  so other players' shared announces ("[123] ... Name: RARE DROP!")
     *  never match (they don't START with the prefix). */
    private static boolean isDropAnnounceLine(String s) {
        return s.startsWith("RARE DROP!") || s.startsWith("VERY RARE DROP!")
                || s.startsWith("CRAZY RARE DROP!") || s.startsWith("SUPER RARE DROP!")
                || s.startsWith("INSANE DROP!") || s.startsWith("PET DROP!");
    }

    /** "(2x Paragon Shard)" / "(Paragon Shard)" inside an announce. */
    private static final Pattern SHARD_DROP = Pattern.compile(
            "\\(\\s*(?:(\\d+)x\\s+)?([A-Za-z' ]+?\\s+Shard)\\s*\\)");

    public static void onChat(String stripped) {
        if (!enabled() || stripped == null) return;
        // .162 SHARD DROPS (user: Paragon Shard drops on every slayer
        // but is never tracked): attribute shards route to the SHARD
        // BAG — they never enter the physical inventory and never
        // appear in "[Sacks]" chat, so BOTH existing intakes are blind
        // to them. Their rare-drop announce is the ONLY signal, and
        // because shards can never arrive via the other intakes,
        // booking the announce cannot double-count (.147 rule holds).
        if (isDropAnnounceLine(stripped) && stripped.contains(" Shard)")) {
            Matcher sm = SHARD_DROP.matcher(stripped);
            if (sm.find()) {
                int smult = 1;
                if (sm.group(1) != null) {
                    try { smult = Integer.parseInt(sm.group(1)); } catch (Exception ignored) {}
                }
                String shard = sm.group(2).trim();
                SlayerBoss sb0 = activeBoss();
                if (sb0 != null) {
                    String key = sb0.displayName + "|" + shard;
                    Long pk = lastShardPickup.get(key);
                    if (pk != null && System.currentTimeMillis() - pk <= SHARD_DEDUP_MS) {
                        System.out.println("[DuckeSlayer/Profit] shard announce " + shard + " skipped (pickup already booked)");
                    } else {
                        lastShardAnnounce.put(key, System.currentTimeMillis());
                        registerId(shard, shardId(shard));
                        addItem(sb0, shard, smult, true);
                        System.out.println("[DuckeSlayer/Profit] shard drop booked: "
                                + smult + "x " + shard + " (" + sb0.displayName + ")");
                    }
                }
            }
        }
        // Magic Find from SLAYER rare-drop announcements only:
        // "RARE DROP! (4x Hamster Wheel) (+309% \u272f Magic Find)" —
        // remembered (persisted) and shown in the tracker header.
        if (stripped.contains("Magic Find)") && activeBoss() != null) {
            int mf = parseMagicFind(stripped);
            if (mf >= 0 && mf != DuckeAddonsConfig.getInt("slayerLastMagicFind", -1))
                DuckeAddonsConfig.setInt("slayerLastMagicFind", mf);
        }
        if (stripped.contains("SLAYER QUEST STARTED!")) {
            pendingQuestStartAt = System.currentTimeMillis();
            return;
        }
        // Exactly once per completion — the reliable kill signal even for
        // sub-second back-to-back kills the sidebar detector misses.
        if (stripped.contains("SLAYER QUEST COMPLETE!")) {
            long now = System.currentTimeMillis();
            if (now - lastKillCountedAt < 400) {
                System.out.println("[DuckeSlayer/Profit] completion dedup-swallowed ("
                        + (now - lastKillCountedAt) + "ms since last)");
                return;
            }
            SlayerBoss b = SlayerTimer.getCurrentBoss();
            if (b == null) b = SlayerTimer.getLastKillBoss();
            if (b == null && SlayerTimer.isPreSpawn()) b = SlayerTimer.getPreSpawnBoss();
            if (b == null) {
                System.out.println("[DuckeSlayer/Profit] completion NOT counted — no boss resolved");
                return;
            }
            // Kill-to-kill cycle time — includes the grind + spawn
            // wait, per user spec ("how long it's taking between
            // kills"). Deltas over 20 min are treated as an AFK break
            // and skipped so one lunch doesn't wreck the average.
            Long prevKill = lastKillAtByBoss.get(b.displayName);
            lastKillAtByBoss.put(b.displayName, now);
            if (prevKill != null) {
                long cycle = now - prevKill;
                if (cycle > 0 && cycle < 20 * 60_000) {
                    BossData sCyc = sessionData.computeIfAbsent(b.displayName, k -> new BossData());
                    synchronized (sCyc) { sCyc.cycleMsSum += cycle; sCyc.cycleCount++; }
                }
            }
            lastKillCountedAt = now;
            ensureLoaded();
            BossData d = data.computeIfAbsent(b.displayName, k -> new BossData());
            synchronized (d) { d.kills++; }
            BossData s = sessionData.computeIfAbsent(b.displayName, k -> new BossData());
            synchronized (s) { s.kills++; }
            System.out.println("[DuckeSlayer/Profit] kill counted: " + b.displayName);
            markDirty();
        }
    }

    // NOTE (cocoon model, corrected): Hypixel fires "SLAYER QUEST
    // COMPLETE!" per BOSS DEATH *including* the cocoon — the cocooned
    // boss's own quest completes at hatch (~6s after the cocoon chat),
    // and the respawned boss belongs to the NEXT quest. So the chat
    // counter above already counts every cocoon death; a separate
    // cocoon hook here was a pure double count and was removed.

    /** All-time total dropped count of an item across every boss
     *  (case-insensitive on the item display name; the rare-drop
     *  counter uses this so its ordinal matches the tracker HUD). */
    public static long totalItemCount(String name) {
        if (name == null || name.isEmpty()) return 0;
        try {
            ensureLoaded();
            long total = 0;
            for (BossData d : data.values()) {
                synchronized (d) {
                    for (Map.Entry<String, Long> en : d.items.entrySet()) {
                        if (en.getKey().equalsIgnoreCase(name)) total += en.getValue();
                    }
                }
            }
            return total;
        } catch (Throwable t) { return 0; }
    }

    /** Client tick — resolves pending quest starts + debounced save. */
    private static long lastActiveTickAt = 0;
    private static long lastZeroRetryAt = 0;

    public static void tick() {
        try { refreshPricesIfDue(); } catch (Throwable ignored) {}
        if (!enabled()) return;
        ensureLoaded();
        try {
            // Live per-hour rates: accumulate active grind time on the
            // session ledger while any quest context exists. Delta is
            // capped so lag spikes / tab-outs don't inflate uptime.
            long nowT = System.currentTimeMillis();
            long dt = lastActiveTickAt > 0 ? nowT - lastActiveTickAt : 0;
            lastActiveTickAt = nowT;
            SlayerBoss ab = activeBoss();
            if (ab != null && dt > 0 && dt < 2_000) {
                BossData sAct = sessionData.computeIfAbsent(ab.displayName, k -> new BossData());
                synchronized (sAct) { sAct.activeMs += dt; }
            }
            if (pendingQuestStartAt > 0) {
                if (System.currentTimeMillis() - pendingQuestStartAt > 15_000) {
                    pendingQuestStartAt = 0; // never resolved; drop it
                } else {
                    SlayerBoss b = SlayerTimer.isPreSpawn() ? SlayerTimer.getPreSpawnBoss()
                            : (SlayerTimer.isBossAlive() ? SlayerTimer.getCurrentBoss() : null);
                    int tier = SlayerTimer.isPreSpawn() ? SlayerTimer.getPreSpawnTier()
                            : SlayerTimer.getCurrentTier();
                    if (b != null && tier >= 1 && tier <= 5) {
                        long cost = b == SlayerBoss.RIFTSTALKER_BLOODFIEND ? 0 : TIER_COST[tier];
                        BossData d = data.computeIfAbsent(b.displayName, k -> new BossData());
                        synchronized (d) { d.spawnCost += cost; }
                        BossData s = sessionData.computeIfAbsent(b.displayName, k -> new BossData());
                        synchronized (s) { s.spawnCost += cost; }
                        pendingQuestStartAt = 0;
                        markDirty();
                    }
                }
            }
            if (dirty && System.currentTimeMillis() - lastSaveAt > 5_000) save();
            purgeDisallowedOnce();
            // Zero-priced entries retry every 60s — bazaar data loads
            // late on cold start, and the instant-sell fallback (thin
            // books) can begin returning a value after the first fetch
            // cached a 0. Without this, a 0 sticks until relaunch.
            evictZeroPrices();
        } catch (Throwable ignored) {}
    }

    /** One-shot cleanup of entries booked before the allowlist existed
     *  (own weapons, random pickups). Runs once per session after the
     *  repo name index is ready so id resolution is authoritative;
     *  entries whose id resolves to an allowed item stay, everything
     *  else (unresolvable AND base-name not allowed) is dropped. */
    private static volatile boolean purgedOnce = false;

    private static void purgeDisallowedOnce() {
        if (purgedOnce || nameToId == null) return;
        purgedOnce = true;
        int removed = 0;
        for (Map<String, BossData> ledger : java.util.List.of(data, sessionData)) {
            for (var e : ledger.entrySet()) {
                SlayerBoss boss = null;
                for (SlayerBoss b : SlayerBoss.values()) {
                    if (b.displayName.equals(e.getKey())) { boss = b; break; }
                }
                if (boss == null) continue;
                BossData d = e.getValue();
                synchronized (d) {
                    var it = d.items.keySet().iterator();
                    while (it.hasNext()) {
                        if (!isAllowed(boss, it.next())) { it.remove(); removed++; }
                    }
                }
            }
        }
        if (removed > 0) {
            markDirty();
            save();
            System.out.println("[DuckeSlayer] SlayerProfit: purged " + removed
                    + " non-slayer entr" + (removed == 1 ? "y" : "ies"));
        }
    }

    // ─── Pricing ─────────────────────────────────────────────────────

    private static void requestPrice(String name) {
        if (priceByName.containsKey(name)) return;
        fetchPrice(name);
    }

    // A price used to be looked up once and kept for the whole session. Looked up before the
    // Bazaar data had loaded, a Bazaar item fell through to its lowest BIN on the Auction
    // House, which for such items is whatever someone listed a stack for: Ancient Claw was
    // valued at about 1,440 coins for hours while the Bazaar had it at 193 (user report,
    // 2026-12-01: the Diana tracker "seems inflated"). So: wait for the Bazaar before the
    // first price, and look every price up again every two minutes.
    static final long PRICE_TTL_MS = 120_000;
    private static long lastPriceSweep = 0;

    /** Called from the client tick (by this tracker and the Diana one): re-prices what is tracked. */
    public static void refreshPricesIfDue() {
        long now = System.currentTimeMillis();
        if (now - lastPriceSweep < PRICE_TTL_MS) return;
        lastPriceSweep = now;
        for (String n : new ArrayList<>(priceByName.keySet())) fetchPrice(n);
    }

    /** What a fresh lookup leaves in the cache: a lookup that finds no price keeps the one there was. */
    static double keepOrReplace(Double old, double fresh) {
        return fresh > 0 || old == null ? fresh : old;
    }

    private static void fetchPrice(String name) {
        if (!pricePending.add(name)) return;
        worker.submit(() -> {
            try {
                String id = resolveId(name);
                // the Bazaar first: up to ten seconds for its data to arrive after a start
                for (int i = 0; i < 25 && !Prices.bazaarWarm(); i++) {
                    try { Thread.sleep(400); } catch (InterruptedException ie) { break; }
                }
                // and the lowest-BIN list, for what is only sold on the Auction House
                if (id != null) {
                    for (int i = 0; i < 6 && Prices.lowestBinPending(id); i++) {
                        try { Thread.sleep(400); } catch (InterruptedException ie) { break; }
                    }
                }
                double v = id == null ? 0
                        : Prices.unitPrice(id);
                priceByName.put(name, keepOrReplace(priceByName.get(name), v));
            } catch (Throwable t) {
                priceByName.putIfAbsent(name, 0.0);
            } finally { pricePending.remove(name); }
        });
    }

    /** Stripped display name → SkyBlock id via the NEU repo index. */
    /** Explicit name→id overrides (enchant books register
     *  "Sharpness VII" → "SHARPNESS;7" from the pickup diff). */
    private static final Map<String, String> idOverrides = new ConcurrentHashMap<>();

    /** Register a known SkyBlock id for a display name (pricing). */
    // .226: overrides learned from pickups ("Chimera I" → "ULTIMATE_CHIMERA;1")
    // used to live only in memory, so after a relog a persisted tracker row
    // could no longer resolve and priced 0 forever. Persist them.
    private static boolean overridesLoaded = false;
    private static synchronized void loadOverrides() {
        if (overridesLoaded) return;
        overridesLoaded = true;
        try {
            String raw = DuckeAddonsConfig.getString("priceIdOverrides", "");
            if (raw == null || raw.isEmpty()) return;
            var obj = com.google.gson.JsonParser.parseString(raw).getAsJsonObject();
            for (var e : obj.entrySet()) idOverrides.putIfAbsent(e.getKey(), e.getValue().getAsString());
        } catch (Throwable ignored) {}
    }
    private static void saveOverrides() {
        try {
            var obj = new com.google.gson.JsonObject();
            for (var e : idOverrides.entrySet()) obj.addProperty(e.getKey(), e.getValue());
            DuckeAddonsConfig.setString("priceIdOverrides", obj.toString());
        } catch (Throwable ignored) {}
    }

    /** Enchanted-book names ("Chimera I", "Sharpness VII") → NEU id guess when
     *  no index/override knows them: try ULTIMATE_<NAME>;<n> then <NAME>;<n>,
     *  keeping the first that the price sources actually know. */
    private static String guessBookId(String name) {
        try {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(.+?)\\s+(X|IX|VIII|VII|VI|V|IV|III|II|I)$").matcher(name.trim());
            if (!m.find()) return null;
            String[] romans = {"", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"};
            int tier = java.util.Arrays.asList(romans).indexOf(m.group(2));
            String base = m.group(1).toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]+", "_");
            for (String cand : new String[]{"ULTIMATE_" + base + ";" + tier, base + ";" + tier}) {
                if (Prices.unitPrice(cand) > 0) return cand;
            }
        } catch (Throwable ignored) {}
        return null;
    }

    public static void registerId(String name, String id) {
        if (name == null || id == null) return;
        loadOverrides();
        if (idOverrides.putIfAbsent(name.toLowerCase(Locale.ROOT), id) == null) {
            saveOverrides();
            // A price may have been filed as 0 before the id was known.
            Double v = priceByName.get(name);
            if (v != null && v == 0.0) { priceByName.remove(name); requestPrice(name); }
        }
    }

    private static String resolveId(String name) {
        loadOverrides();
        String ov = idOverrides.get(name.toLowerCase(Locale.ROOT));
        if (ov != null) return ov;
        Map<String, String> idx = nameToId;
        if (idx != null && idx.isEmpty()) { nameToId = null; idx = null; } // pre-fix self-heal
        if (idx == null) {
            buildNameIndex();
            return null; // resolves on a later request; price shows once known
        }
        String id = idx.get(name.toLowerCase(Locale.ROOT));
        if (id == null) {
            id = guessBookId(name);
            if (id != null) { idOverrides.put(name.toLowerCase(Locale.ROOT), id); saveOverrides();
                System.out.println("[DuckeSlayer/Price] book id guessed: '" + name + "' -> " + id); }
        }
        return id;
    }

    /** Lower-case display name -> item id for every known item; null while the list is still being read. */
    public static Map<String, String> nameIndex() {
        Map<String, String> idx = nameToId;
        if (idx == null || idx.isEmpty()) { buildNameIndex(); return null; }
        return idx;
    }

    private static long lastIndexBuildAt = 0;

    private static void buildNameIndex() {
        long now = System.currentTimeMillis();
        if (nameIndexBuilding || now - lastIndexBuildAt < 5_000) return;
        lastIndexBuildAt = now;
        nameIndexBuilding = true;
        worker.submit(() -> {
            try {
                Map<String, String> idx = new java.util.HashMap<>();
                Map<String, String> colored = new java.util.HashMap<>();
                for (String id : ItemNames.allIds()) {
                    try {
                        String dn = ItemNames.displayName(id);
                        if (dn == null || dn.isEmpty()) continue;
                        String clean = dn.replaceAll("\u00A7.", "").trim().toLowerCase(Locale.ROOT);
                        idx.putIfAbsent(clean, id);
                        colored.putIfAbsent(clean, dn.trim());
                    } catch (Throwable ignored) {}
                }
                if (idx.isEmpty()) {
                    // ROOT CAUSE of "prices aren't loading": the NEU repo
                    // index is lazy — allIds() returns an EMPTY list while
                    // it's still loading. Publishing that froze an empty
                    // name index forever (built once), so every resolve
                    // nulled and every price filed as 0. Leave nameToId
                    // null and retry once the repo is actually ready.
                    System.out.println("[DuckeSlayer] SlayerProfit name index: repo not ready, will retry");
                    return;
                }
                nameToId = idx;
                nameToColored = colored;
                // Re-kick prices for anything filed before the index existed.
                for (String n : new ArrayList<>(priceByName.keySet())) {
                    Double v = priceByName.get(n);
                    if (v != null && v == 0.0) {
                        priceByName.remove(n);
                        requestPrice(n);
                    }
                }
                System.out.println("[DuckeSlayer] SlayerProfit name index: " + idx.size() + " items");
            } finally { nameIndexBuilding = false; }
        });
    }

    // ─── HUD — SkyHanni Slayer Profit Tracker layout, 1:1 ────────────
    //
    //   §e§lSven Packmaster 4 Profit Tracker
    //    §7141x §fWolf Tooth §6277.7k          (amount | name | price)
    //    §71x §9Hamster Wheel §6180k
    //    §7Slayer Spawn Costs: §c-850k
    //   §7Bosses killed: §e17
    //   §eTotal Profit: §6469,251 coins
    //
    // Amount flashes §a§l for 10s after a fresh gain; price color is
    // §6 positive / §c negative; total profit uses full separators and
    // pluralized "coins" exactly like the reference tracker.

    /** One immutable frame of tracker state for the renderers. */
    public static final class Row {
        public final String key;      // stripped item name (ledger key)
        public final String colored;  // colored display for rendering
        public final long amount;
        public final double value;    // amount × unit price
        public final boolean recent;  // gained <10s ago → §a§l amount
        Row(String key, String colored, long amount, double value, boolean recent) {
            this.key = key; this.colored = colored; this.amount = amount;
            this.value = value; this.recent = recent;
        }
    }

    public static final class Snapshot {
        public String title;
        public List<Row> rows = new ArrayList<>();
        public long spawnCost;
        public long kills;
        public double profit;
        public String modeLabel; // "Session" / "Total"
        public int hiddenCount;  // rows beyond the display cap
        /** Live-progression rates (this session's grind, extrapolated
         *  to /hr from active time — shown from the first minute). */
        public double killsPerHour;
        public double profitPerHour;
        public boolean haveRates;
        /** Avg kill-to-kill cycle ms this session (incl. spawn wait);
         *  0 when fewer than 2 kills. */
        public long avgKillMs;
        /** Active grind time this session (ms) — .303 "Time:" on the Avg-kill line. */
        public long sessionMs;
    }

    /** Build the current display state (null = nothing to show). */
    public static Snapshot snapshot(boolean sample) {
        Snapshot sn = new Snapshot();
        sn.modeLabel = sessionMode() ? "Session" : "Total";
        if (sample) {
            sn.title = "Sven 4 Profit Tracker";
            sn.rows.add(new Row("Wolf Tooth", "\u00A7fWolf Tooth", 505, 446_600, true));
            sn.rows.add(new Row("Hamster Wheel", "\u00A79Hamster Wheel", 35, 747_800, false));
            sn.rows.add(new Row("Sharpness VII", "\u00A79Sharpness VII", 1, 900_000, false));
            sn.spawnCost = 850_000;
            sn.kills = 17;
            sn.profit = 1_244_400;
            sn.modeLabel = "Total";
            sn.killsPerHour = 122;
            sn.profitPerHour = 4_100_000;
            sn.haveRates = true;
            sn.avgKillMs = 29_500;
            sn.sessionMs = 47 * 60_000L;
            return sn;
        }
        // Visibility follows the Slayer Timer exactly (user request):
        // when the timer's session window closes (kill grace over, or
        // dungeon area), this panel goes with it — the old 120s
        // last-kill tail made it linger long after the timer hid.
        if (!com.duckeslayer.slayer.SlayerHud.sessionVisible()) return null;
        SlayerBoss boss = displayedBoss();
        if (boss == null) return null;
        ensureLoaded();
        BossData d = (sessionMode() ? sessionData : data).get(boss.displayName);
        if (d == null) return null;

        sn.title = categoryName(boss) + " Profit Tracker";

        List<Map.Entry<String, Long>> entries;
        synchronized (d) {
            entries = new ArrayList<>(d.items.entrySet());
            sn.spawnCost = d.spawnCost;
            sn.kills = d.kills;
        }
        Map<String, Double> values = new java.util.HashMap<>();
        double profit = 0;
        for (var e : entries) {
            Double unit = priceByName.get(e.getKey());
            if (unit == null) { requestPrice(e.getKey()); unit = 0.0; }
            double v = unit * e.getValue();
            values.put(e.getKey(), v);
            profit += v;
        }
        entries.sort(Comparator.comparingDouble((Map.Entry<String, Long> e)
                -> values.getOrDefault(e.getKey(), 0.0)).reversed());

        long now = System.currentTimeMillis();
        int max = Math.max(3, Math.min(12, DuckeAddonsConfig.getInt("slayerProfitMaxLines", 10)));
        Map<String, String> colored = nameToColored;
        int shown = 0;
        for (var e : entries) {
            if (shown++ >= max) { sn.hiddenCount = entries.size() - max; break; }
            Long gainedAt = lastGainAt.get(boss.displayName + "|" + e.getKey());
            boolean recent = gainedAt != null && now - gainedAt < 10_000;
            String display = coloredNameOf(e.getKey());
            sn.rows.add(new Row(e.getKey(), display, e.getValue(),
                    values.getOrDefault(e.getKey(), 0.0), recent));
        }
        sn.profit = profit - sn.spawnCost;

        // Per-hour rates always come from the SESSION ledger (live
        // progression of the current grind) regardless of display
        // mode — the all-time ledger has no recorded uptime, so an
        // all-time rate would be meaningless.
        BossData sd = sessionData.get(boss.displayName);
        if (sd != null) {
            long sActive;
            long sKills;
            long sSpawn;
            List<Map.Entry<String, Long>> sEntries;
            synchronized (sd) {
                sActive = sd.activeMs;
                sKills = sd.kills;
                sSpawn = sd.spawnCost;
                sEntries = new ArrayList<>(sd.items.entrySet());
            }
            long cycSum;
            int cycN;
            synchronized (sd) { cycSum = sd.cycleMsSum; cycN = sd.cycleCount; }
            if (cycN > 0) sn.avgKillMs = cycSum / cycN;
            sn.sessionMs = sActive;
            if (sActive > 5_000) {
                double sValue = 0;
                for (var e : sEntries) {
                    Double unit = priceByName.get(e.getKey());
                    if (unit != null) sValue += unit * e.getValue();
                }
                // Floor 30s so the first seconds can't print absurd
                // extrapolations; live from then on.
                double hours = Math.max(sActive, 30_000) / 3_600_000.0;
                sn.killsPerHour = sKills / hours;
                sn.profitPerHour = (sValue - sSpawn) / hours;
                sn.haveRates = true;
            }
        }
        return sn;
    }

    // ─── Themed table renderer (shared: HUD element + inventory UI) ──
    //
    // Panel theme mirrors the Slayer Timer HUD: 0xB0101018 body,
    // 0xD0202030 header bar, 2px gold accent stripe, "Kill Times"-blue
    // section bar for the footer. Rows are a strict 3-column table —
    // [Item Name | Amount | Price] per user spec — name column trimmed
    // with an ellipsis so long names can never leak into the numbers.

    public static final int PANEL_PAD = 4;
    public static final int COL_PRICE_W = 36;
    public static final int COL_AMT_W = 34;
    public static final int ROW_H = 10;
    public static final int HEADER_H = 12;

    /** Draw the themed tracker panel; returns drawn height (0 = nothing). */
    public static int renderPanel(net.minecraft.client.gui.GuiGraphicsExtractor g,
                                  net.minecraft.client.gui.Font f,
                                  int x, int y, int w, boolean sample) {
        return renderPanel(g, f, x, y, w, sample, false);
    }

    /** {@code stripeRight}: the accent line on the right edge instead of the left. */
    public static int renderPanel(net.minecraft.client.gui.GuiGraphicsExtractor g,
                                  net.minecraft.client.gui.Font f,
                                  int x, int y, int w, boolean sample, boolean stripeRight) {
        Snapshot sn = snapshot(sample);
        if (sn == null) return 0;
        int rows = sn.rows.size();
        int extra = sn.hiddenCount > 0 ? 1 : 0;
        int footer = (sn.avgKillMs > 0 ? 4 : 3) * ROW_H + 4; // costs/kills[/avg]/profit + sep
        int h = HEADER_H + 2 + (rows + extra) * ROW_H + footer + 3;

        // Body + header + accent stripe (Slayer Timer theme).
        g.fill(x, y, x + w, y + h, 0xB0101018);
        g.fill(x, y, x + w, y + HEADER_H, 0xD0202030);
        g.fill(stripeRight ? x + w - 2 : x, y, stripeRight ? x + w : x + 2, y + h, 0xFFFFAA00);
        g.text(f, "\u00A7e\u00A7l" + sn.title, x + 5, y + 2, 0xFFFFFFFF, true);
        String mfLabel = sample ? "\u00A7b(+309 MF)" : magicFindLabel();
        if (mfLabel != null) {
            g.text(f, mfLabel, x + w - PANEL_PAD - fWidthPlain(f, mfLabel), y + 2, 0xFFFFFFFF, true);
        }

        int ry = y + HEADER_H + 2;
        int priceR = x + w - PANEL_PAD;          // price right edge
        int amtR = priceR - COL_PRICE_W - 4;     // amount right edge
        int nameX = x + 5;
        int nameW = amtR - COL_AMT_W - 4 - nameX;
        for (Row r : sn.rows) {
            String name = trimToWidth(f, r.colored, nameW);
            g.text(f, name, nameX, ry, 0xFFFFFFFF, true);
            String amt = (r.recent ? "\u00A7a\u00A7l" : "\u00A77") + addSeparators(r.amount) + "x";
            g.text(f, amt, amtR - f.width(amt.replaceAll("\u00A7.", "")), ry, 0xFFFFFFFF, true);
            if (r.value != 0) {
                String pr = formatCoin(r.value);
                g.text(f, pr, priceR - f.width(pr.replaceAll("\u00A7.", "")), ry, 0xFFFFFFFF, true);
            }
            ry += ROW_H;
        }
        if (sn.hiddenCount > 0) {
            g.text(f, "\u00A78+ " + sn.hiddenCount + " more\u2026", nameX, ry, 0xFFFFFFFF, true);
            ry += ROW_H;
        }

        // Footer separator bar — Kill Times blue. Values sit right
        // after their labels (no column split — user request), with
        // live /hr rates alongside kills and profit.
        g.fill(x + 2, ry, x + w, ry + 1, 0xFF1F3355);
        ry += 3;
        for (String line : footerLines(sn)) {
            g.text(f, line, nameX, ry, 0xFFFFFFFF, true);
            ry += ROW_H;
        }
        return h;
    }

    /**
     * For the Slayer Timer (user request): this session's "Bosses: 39 (104/hr)" and,
     * under it, "Profit: 3.9m (10.4m/hr)" for the boss on screen. The profit is
     * short-formatted to fit the timer's narrower panel. Empty when nothing is tracked yet.
     */
    public static List<String> sessionSummaryLines() {
        List<String> out = new ArrayList<>(2);
        try {
            if (!enabled()) return out;
            SlayerBoss boss = displayedBoss();
            if (boss == null) return out;
            ensureLoaded();
            BossData sd = sessionData.get(boss.displayName);
            if (sd == null) return out;
            long active, kills, spawn;
            List<Map.Entry<String, Long>> entries;
            synchronized (sd) {
                active = sd.activeMs; kills = sd.kills; spawn = sd.spawnCost;
                entries = new ArrayList<>(sd.items.entrySet());
            }
            double value = 0;
            for (var e : entries) {
                Double unit = priceByName.get(e.getKey());
                if (unit == null) { requestPrice(e.getKey()); continue; }
                value += unit * e.getValue();
            }
            // same floor as the panel's own rates: no wild numbers in the first seconds
            double hours = active > 5_000 ? Math.max(active, 30_000) / 3_600_000.0 : 0;
            out.add(summaryLine(false, kills, hours > 0 ? kills / hours : -1));
            out.add(summaryLine(true, value - spawn, hours > 0 ? (value - spawn) / hours : Double.NaN));
        } catch (Throwable ignored) {}
        return out;
    }

    /** One of the timer's two lines; a negative kill rate or a NaN profit rate leaves the rate off. */
    static String summaryLine(boolean profit, double amount, double perHour) {
        if (!profit) {
            return "\u00A77Bosses: \u00A7e" + addSeparators((long) amount)
                    + (perHour >= 0 ? " \u00A77(\u00A7e" + rateFmt(perHour) + "/hr\u00A77)" : "");
        }
        return "\u00A7eProfit: " + formatCoin(amount)
                + (Double.isNaN(perHour) ? "" : " \u00A77(" + formatCoin(perHour) + "/hr\u00A77)");
    }

    /** h:mm:ss / m:ss for the session clock. */
    private static String fmtSession(long ms) {
        long t = ms / 1000, h = t / 3600, m = (t % 3600) / 60, sec = t % 60;
        return h > 0 ? h + ":" + String.format("%02d:%02d", m, sec) : m + ":" + String.format("%02d", sec);
    }

    /** Compact footer: label + value glued together, live /hr rates
     *  appended to kills and profit (session-based, extrapolated from
     *  the first minute of grinding — "live progression"). */
    public static List<String> footerLines(Snapshot sn) {
        List<String> out = new ArrayList<>(3);
        out.add("\u00A77Slayer Spawn Costs: \u00A7c" + shortFormat(-sn.spawnCost));
        String kl = "\u00A77Bosses killed: \u00A7e" + addSeparators(sn.kills);
        if (sn.haveRates) kl += " \u00A77(\u00A7e" + rateFmt(sn.killsPerHour) + "/hr\u00A77)";
        out.add(kl);
        if (sn.avgKillMs > 0) {
            long t = sn.avgKillMs / 1000;
            String fmtT = t >= 60 ? (t / 60) + "m " + String.format("%02d", t % 60) + "s"
                    : t + "s";
            String line = "\u00A77Avg kill: \u00A7e" + fmtT + " \u00A78(incl. spawn)";
            if (sn.sessionMs > 0) line += " \u00A77Time: \u00A7e" + fmtSession(sn.sessionMs); // .303
            out.add(line);
        }
        String profitPrefix = sn.profit < 0 ? "\u00A7c" : "\u00A76";
        long pl = (long) sn.profit;
        String pv = "\u00A7e" + sn.modeLabel + " Profit: " + profitPrefix + addSeparators(pl)
                + " " + (Math.abs(pl) == 1 ? "coin" : "coins");
        if (sn.haveRates) {
            String rp = (sn.profitPerHour < 0 ? "\u00A7c" : "\u00A76") + shortFormat(sn.profitPerHour);
            pv += " \u00A77(" + rp + "/hr\u00A77)";
        }
        out.add(pv);
        return out;
    }

    /** Kills-per-hour: one decimal under 10, whole numbers above. */
    private static String rateFmt(double v) {
        if (v < 10) {
            String r = String.format(Locale.ROOT, "%.1f", v);
            return r.endsWith(".0") ? r.substring(0, r.length() - 2) : r;
        }
        return addSeparators(Math.round(v));
    }

    private static int fWidthPlain(net.minecraft.client.gui.Font f, String colored) {
        return f.width(colored.replaceAll("\u00A7.", ""));
    }

    /** Trim a legacy-colored string to a pixel width, appending an
     *  ellipsis, without splitting a \u00A7 code pair. */
    public static String trimToWidth(net.minecraft.client.gui.Font f, String colored, int maxW) {
        if (f.width(colored.replaceAll("\u00A7.", "")) <= maxW) return colored;
        String ell = "\u2026";
        int budget = maxW - f.width(ell);
        StringBuilder out = new StringBuilder();
        int wAcc = 0;
        for (int i = 0; i < colored.length(); i++) {
            char c = colored.charAt(i);
            if (c == '\u00A7' && i + 1 < colored.length()) {
                out.append(c).append(colored.charAt(i + 1));
                i++;
                continue;
            }
            int cw = f.width(String.valueOf(c));
            if (wAcc + cw > budget) break;
            out.append(c);
            wAcc += cw;
        }
        return out + ell;
    }

    /** Ducke's short slayer names — same convention as SlayerExpChat. */
    public static String shortName(SlayerBoss b) {
        return switch (b) {
            case SVEN_PACKMASTER       -> "Sven";
            case REVENANT_HORROR       -> "Rev";
            case TARANTULA_BROODFATHER -> "Tara";
            case VOIDGLOOM_SERAPH      -> "Eman";
            case INFERNO_DEMONLORD     -> "Blaze";
            case RIFTSTALKER_BLOODFIEND -> "Vamp";
        };
    }

    /** Tracker title category: short boss name + arabic tier ("Sven 4"). */
    public static String categoryName(SlayerBoss b) {
        int tier = SlayerTimer.getCurrentTier();
        if (tier < 1) tier = SlayerTimer.getPreSpawnTier();
        if (tier < 1) tier = SlayerTimer.getLastKillTier();
        return tier >= 1 ? shortName(b) + " " + tier : shortName(b);
    }

    // ─── Display mode + inventory-editor API ─────────────────────────
    //
    // "Session" = since game launch (transient parallel ledger);
    // "Total" = the persisted all-time ledger. Edits from the
    // inventory editor apply to the DISPLAYED ledger only, so a
    // session correction never rewrites all-time history and vice
    // versa. All-time edits persist; session edits live until relog.

    public static boolean sessionMode() {
        return DuckeAddonsConfig.getBoolean("slayerProfitSession", false);
    }

    public static void toggleSessionMode() {
        DuckeAddonsConfig.setBoolean("slayerProfitSession", !sessionMode());
    }

    /** Boss whose board is currently shown (active quest, or the last
     *  kill within the 120s linger window), or null. */
    /** One boss row for the all-slayers overview. */
    public static final class OverviewRow {
        public final String label;   // short name ("Sven")
        public final long kills;
        public final double profit;  // items value − spawn costs (all-time)
        OverviewRow(String label, long kills, double profit) {
            this.label = label; this.kills = kills; this.profit = profit;
        }
    }

    /**
     * All-time profit per slayer from the persisted ledger, sorted by
     * profit desc. Prices come from the shared cache (missing ones are
     * requested, so the numbers settle within a second on cold start).
     */
    public static List<OverviewRow> allTimeOverview() {
        ensureLoaded();
        List<OverviewRow> out = new ArrayList<>();
        for (SlayerBoss b : SlayerBoss.values()) {
            BossData d = data.get(b.displayName);
            if (d == null) continue;
            long kills;
            long spawn;
            List<Map.Entry<String, Long>> entries;
            synchronized (d) {
                kills = d.kills;
                spawn = d.spawnCost;
                entries = new ArrayList<>(d.items.entrySet());
            }
            if (kills == 0 && spawn == 0 && entries.isEmpty()) continue;
            double value = 0;
            for (var e : entries) {
                Double unit = priceByName.get(e.getKey());
                if (unit == null) { requestPrice(e.getKey()); unit = 0.0; }
                value += unit * e.getValue();
            }
            out.add(new OverviewRow(shortName(b), kills, value - spawn));
        }
        out.sort(Comparator.comparingDouble((OverviewRow r) -> r.profit).reversed());
        return out;
    }

    public static SlayerBoss displayedBoss() {
        SlayerBoss boss = activeBoss();
        if (boss == null) {
            SlayerBoss lk = SlayerTimer.getLastKillBoss();
            if (lk != null && System.currentTimeMillis() - lastKillCountedAt < 120_000) boss = lk;
        }
        return boss;
    }

    /** Mode-selected ledger entry for a boss (created on demand). */
    public static BossData displayedData(String bossName) {
        ensureLoaded();
        Map<String, BossData> m = sessionMode() ? sessionData : data;
        return m.computeIfAbsent(bossName, k -> new BossData());
    }

    /** Inventory editor: bump an item count by delta (floor 0; a line
     *  at 0 stays until removed so a mis-click is recoverable). */
    public static void adjustItem(String bossName, String item, int delta) {
        BossData d = displayedData(bossName);
        synchronized (d) {
            long v = Math.max(0, d.items.getOrDefault(item, 0L) + delta);
            d.items.put(item, v);
        }
        if (!sessionMode()) { markDirty(); save(); }
    }

    /** Inventory editor: drop a line entirely. */
    public static void removeItem(String bossName, String item) {
        BossData d = displayedData(bossName);
        synchronized (d) { d.items.remove(item); }
        if (!sessionMode()) { markDirty(); save(); }
    }

    /** Inventory editor: add a brand-new line (from the picked stack). */
    public static void addManualItem(String bossName, String item, int count) {
        if (item == null || item.isEmpty() || count <= 0) return;
        BossData d = displayedData(bossName);
        synchronized (d) { d.items.merge(item, (long) count, Long::sum); }
        requestPrice(item);
        if (!sessionMode()) { markDirty(); save(); }
    }

    /** Inventory editor: wipe the displayed ledger for this boss. */
    public static void resetDisplayed(String bossName) {
        Map<String, BossData> m = sessionMode() ? sessionData : data;
        m.remove(bossName);
        if (!sessionMode()) { markDirty(); save(); }
    }

    /** Pricing pipeline health, for /duckeprices. */
    public static String priceDebug() {
        Map<String, String> idx = nameToId;
        int repoIds = 0;
        try { repoIds = ItemNames.allIds().size(); } catch (Throwable ignored) {}
        long zeros = priceByName.values().stream().filter(v -> v != null && v == 0.0).count();
        String sampleId = null; double sampleP = -1;
        try {
            sampleId = resolveId("Bone");
            if (sampleId != null) sampleP = Prices.unitPrice(sampleId);
        } catch (Throwable ignored) {}
        return "\u00A76[DuckeSlayer] Price debug \u00A78- \u00A77repo ids: \u00A7f" + repoIds
                + " \u00A78- \u00A77name index: \u00A7f" + (idx == null ? "not built" : idx.size() + " names")
                + " \u00A78- \u00A77cached prices: \u00A7f" + priceByName.size()
                + " \u00A77(\u00A7c" + zeros + " zero\u00A77)"
                + " \u00A78- \u00A77Bone \u2192 \u00A7f" + sampleId
                + (sampleP >= 0 ? " \u00A76" + String.format("%,d", (long) sampleP) : "");
    }

    /** Unit price for a tracked item name (0 while resolving). */
    /** Zero-priced entries retry every 60s (self-throttled) — bazaar
     *  data loads late on cold start and fallbacks can begin working
     *  after a 0 was cached. .185: PUBLIC + called from CraftTracker's
     *  tick too — the profit tracker's own tick gates on enabled(), so
     *  crafting outside a slayer session never healed craft-item 0s. */
    public static void evictZeroPrices() {
        long nowT = System.currentTimeMillis();
        if (nowT - lastZeroRetryAt < 60_000) return;
        lastZeroRetryAt = nowT;
        for (String n : new ArrayList<>(priceByName.keySet())) {
            Double v0 = priceByName.get(n);
            if (v0 != null && v0 == 0.0) {
                priceByName.remove(n);
                requestPrice(n);
            }
        }
    }

    /** SkyBlock id for a display name, or null while unknown (the name
     *  index builds in the background, so ask again later). */
    public static String idOf(String name) {
        if (name == null || name.isEmpty()) return null;
        try { return resolveId(name); } catch (Throwable t) { return null; }
    }

    public static double unitPriceOf(String name) {
        Double v = priceByName.get(name);
        if (v == null) { requestPrice(name); return 0; }
        return v;
    }

    /** Colored repo display name, or white fallback. */
    public static String coloredNameOf(String stripped) {
        Map<String, String> c = nameToColored;
        if (c == null) return "\u00A7f" + stripped;
        return c.getOrDefault(stripped.toLowerCase(Locale.ROOT), "\u00A7f" + stripped);
    }

    /** Recent-gain flash check (for the inventory editor rows). */
    public static boolean recentlyGained(String bossName, String item) {
        Long t = lastGainAt.get(bossName + "|" + item);
        return t != null && System.currentTimeMillis() - t < 10_000;
    }

    /** Reset one boss ("all" clears everything). */
    public static int reset(String which) {
        ensureLoaded();
        if ("all".equalsIgnoreCase(which)) {
            int n = data.size();
            data.clear();
            sessionData.clear();
            markDirty(); save();
            return n;
        }
        for (String key : new ArrayList<>(data.keySet())) {
            if (key.toLowerCase().contains(which.toLowerCase())) {
                data.remove(key);
                sessionData.remove(key);
                markDirty(); save();
                return 1;
            }
        }
        return 0;
    }

    // ─── Persistence ─────────────────────────────────────────────────

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private static Path file() { return Paths.get("config", "duckeaddons", "slayer_profit.json"); }

    private static void markDirty() { dirty = true; }

    private static synchronized void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        try {
            Path p = file();
            if (!Files.exists(p)) return;
            JsonObject root = JsonParser.parseString(Files.readString(p)).getAsJsonObject();
            for (String bossName : root.keySet()) {
                JsonObject bo = root.getAsJsonObject(bossName);
                BossData d = new BossData();
                d.kills = bo.has("kills") ? bo.get("kills").getAsLong() : 0;
                d.spawnCost = bo.has("spawnCost") ? bo.get("spawnCost").getAsLong() : 0;
                if (bo.has("items")) {
                    JsonObject items = bo.getAsJsonObject("items");
                    for (String item : items.keySet()) d.items.put(item, items.get(item).getAsLong());
                }
                data.put(bossName, d);
            }
        } catch (Throwable t) {
            System.err.println("[DuckeSlayer] SlayerProfit load failed: " + t);
        }
    }

    private static synchronized void save() {
        dirty = false;
        lastSaveAt = System.currentTimeMillis();
        try {
            JsonObject root = new JsonObject();
            for (var e : data.entrySet()) {
                JsonObject bo = new JsonObject();
                BossData d = e.getValue();
                synchronized (d) {
                    bo.addProperty("kills", d.kills);
                    bo.addProperty("spawnCost", d.spawnCost);
                    JsonObject items = new JsonObject();
                    for (var it : d.items.entrySet()) items.addProperty(it.getKey(), it.getValue());
                    bo.add("items", items);
                }
                root.add(e.getKey(), bo);
            }
            Path p = file();
            Files.createDirectories(p.getParent());
            Files.writeString(p, GSON.toJson(root));
        } catch (Throwable t) {
            System.err.println("[DuckeSlayer] SlayerProfit save failed: " + t);
        }
    }

    // ─── formatting (SkyHanni conventions) ───────────────────────────

    private static String addSeparators(long v) { return String.format("%,d", v); }

    /** SkyHanni shortFormat: one decimal, trailing zero stripped, sign
     *  preserved: 277742 → "277.7k", -850000 → "-850k". */
    private static String shortFormat(double v) {
        String sign = v < 0 ? "-" : "";
        double a = Math.abs(v);
        String s;
        if (a >= 1_000_000_000) s = strip1(a / 1_000_000_000d) + "b";
        else if (a >= 1_000_000) s = strip1(a / 1_000_000d) + "m";
        else if (a >= 1_000)     s = strip1(a / 1_000d) + "k";
        else                     s = String.valueOf((long) a);
        return sign + s;
    }

    public static String shortFormatPublic(double v) { return shortFormat(v); }

    /** SkyHanni formatCoin: §6 positive, §c negative, short-formatted. */
    private static String formatCoin(double v) {
        return (v < 0 ? "\u00A7c" : "\u00A76") + shortFormat(v);
    }

    private static String strip1(double d) {
        String s = String.format(Locale.ROOT, "%.1f", d);
        if (s.endsWith(".0")) s = s.substring(0, s.length() - 2);
        return s;
    }
}
