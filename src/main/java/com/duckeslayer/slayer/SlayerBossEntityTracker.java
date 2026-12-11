package com.duckeslayer.slayer;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.WeakHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Locates the live slayer-boss entity in the world and fires
 * spawn/death callbacks. General-purpose slayer infrastructure for
 * any feature that needs the active boss entity.
 *
 * <h3>How a "boss entity" is identified</h3>
 *
 * <p>Hypixel renders the boss as a vanilla mob of the right type
 * (Zombie / Spider / Wolf / Enderman / Blaze) plus a stack of
 * armor-stand labels above it carrying "Spawned by: &lt;you&gt;" and
 * the boss name. We use the existing
 * {@link SlayerBoss#matchesEntity} type filter, then confirm by
 * scanning nearby armor-stand labels for the boss name — the same
 * dual-path technique {@code FarmingAnimalNames} and
 * {@code LittlefootTracker} use, since a regular mob of that type
 * could be standing nearby.
 *
 * <h3>Behavior model</h3>
 *
 * <p>One "current boss" at a time — exactly what
 * {@link SlayerTimer#getCurrentBoss()} reports. Spawn is detected when
 * we first find a matching entity while {@code bossAlive} is true;
 * death is detected when {@code bossAlive} flips to false (Slayer
 * Timer already handles that transition via the sidebar). On death
 * we record the entity's last-known world position for downstream
 * features that want it.
 *
 * <h3>Cost</h3>
 *
 * <p>Scans every 4 ticks (~5 Hz) while a boss is alive; otherwise
 * no-ops. The scan iterates {@code level.entitiesForRendering()} which
 * is bounded to what's loaded in render range.
 */
public final class SlayerBossEntityTracker {

    private SlayerBossEntityTracker() {}

    /** Callbacks for boss spawn / death. */
    public interface Listener {
        default void onBossSpawn(LivingEntity boss, SlayerBoss kind, int tier) {}
        default void onBossDeath(LivingEntity boss, SlayerBoss kind, int tier, Vec3 deathPos) {}
    }

    private static final List<Listener> listeners = new CopyOnWriteArrayList<>();
    public static void register(Listener l) { if (l != null) listeners.add(l); }

    private static volatile LivingEntity currentBossEntity = null;
    private static volatile Vec3 lastDeathPos = null;
    private static volatile long lastDeathAtMs = 0L;
    private static int tickCounter = 0;
    private static boolean registered = false;

    /**
     * Cached "this mob is the boss" decisions — checking name
     * proximity per-tick is moderately expensive (entity list scan),
     * and a mob doesn't switch identities. WeakHashMap so entries
     * vanish when entities unload.
     */
    private static final WeakHashMap<Entity, Boolean> bossMatchCache = new WeakHashMap<>();

    public static void register() {
        if (registered) return;
        registered = true;
        ClientTickEvents.END_CLIENT_TICK.register(SlayerBossEntityTracker::onTick);
        System.out.println("[DuckeSlayer] Boss entity tracker registered");
    }

    public static LivingEntity getCurrentBossEntity() { return currentBossEntity; }
    public static Vec3 getLastDeathPos() { return lastDeathPos; }
    public static long getLastDeathAtMs() { return lastDeathAtMs; }

    private static void onTick(Minecraft mc) {
        try {
            if (mc == null || mc.level == null || mc.player == null) return;

            // 1) State transitions driven by SlayerTimer's authoritative flag.
            SlayerBoss kind = SlayerTimer.getCurrentBoss();
            boolean alive = SlayerTimer.isBossAlive();
            int tier = SlayerTimer.getCurrentTier();

            // Log every state transition so cocoon-respawn weirdness
            // shows up clearly in the log. Pre-cocoon: (alive=true,
            // boss=Sven). Cocoon chat fires. Old boss dies: (alive=false,
            // boss=null). 6s later, respawn: (alive=true, boss=Sven). We
            // want to see all three transitions if the cocoon path runs
            // normally — missing one means SlayerTimer didn't get the
            // expected chat message and the tracker is stuck in stale state.
            if (alive != lastLoggedAlive || kind != lastLoggedKind) {
                System.out.println("[DuckeSlayer/Tracker] state -> alive="
                        + alive + " kind=" + (kind != null ? kind.displayName : "null")
                        + " entityBound=" + (currentBossEntity != null));
                lastLoggedAlive = alive;
                lastLoggedKind = kind;
            }

            // Boss died (alive→dead) — capture last-known position and fire callback.
            if (!alive && currentBossEntity != null) {
                LivingEntity dying = currentBossEntity;
                SlayerBoss dyingKind = lastTrackedKind;
                int dyingTier = lastTrackedTier;
                Vec3 pos = dying.position();
                lastDeathPos = pos;
                lastDeathAtMs = System.currentTimeMillis();
                currentBossEntity = null;
                bossMatchCache.clear();
                for (Listener l : listeners) {
                    try { l.onBossDeath(dying, dyingKind, dyingTier, pos); }
                    catch (Throwable ignored) {}
                }
            }

            // Periodic search while boss is alive but we haven't bound an entity yet.
            if (alive && kind != null && currentBossEntity == null) {
                if (++tickCounter < 4) return;
                tickCounter = 0;
                LivingEntity found = findBossEntity(mc, kind);
                if (found != null) {
                    currentBossEntity = found;
                    lastTrackedKind = kind;
                    lastTrackedTier = tier;
                    for (Listener l : listeners) {
                        try { l.onBossSpawn(found, kind, tier); }
                        catch (Throwable ignored) {}
                    }
                }
                return;
            }

            // While we have a bound entity, evict it if it unloaded or
            // dies in the world (sometimes the entity dies a moment
            // before the chat/sidebar slain transition); the next tick
            // will see SlayerTimer flip and the death branch above will
            // fire.
            if (currentBossEntity != null && !currentBossEntity.isAlive()) {
                // The entity is dead in the world but SlayerTimer
                // hasn't flipped bossAlive yet (the chat-driven
                // transition is lagging). Evict the stale reference so
                // the next tick re-scans and finds whatever boss is
                // actually there. Previously this branch was a no-op
                // ("wait for chat") but during cocoon respawns Hypixel
                // can swap the wolf entity between OLD and NEW without
                // ever flipping bossAlive in chat — the OLD entity
                // becomes !isAlive while bossAlive stays true, and we'd
                // be holding a dead reference forever, never re-binding
                // to the NEW wolf. Releasing the reference here makes
                // the next tick's search branch kick in.
                System.out.println("[DuckeSlayer/Tracker] bound entity died in world without chat death; releasing for rescan");
                lastBoundDeathMs = System.currentTimeMillis();
                currentBossEntity = null;
                bossMatchCache.clear();
            }
        } catch (Throwable ignored) {}
    }

    private static boolean lastLoggedAlive = false;
    private static SlayerBoss lastLoggedKind = null;

    private static SlayerBoss lastTrackedKind = null;
    private static int lastTrackedTier = -1;

    /** Wall-clock of the most recent bound-boss-entity death observed in
     *  the world. SlayerTimer uses this as kill evidence for sub-2s
     *  kills (the user one-shots low tiers faster than the sidebar's
     *  2s stale-status debounce allows), consuming the stamp once per
     *  recorded kill so a stale "Boss slain!" flicker at the NEXT
     *  quest's start can't reuse the previous kill's death. */
    private static volatile long lastBoundDeathMs = 0;

    public static boolean recentBoundDeath(long windowMs) {
        return lastBoundDeathMs > 0
                && System.currentTimeMillis() - lastBoundDeathMs <= windowMs;
    }

    public static void consumeBoundDeath() {
        lastBoundDeathMs = 0;
    }

    /** When the bound boss was last seen dying in the world; 0 when none is pending. */
    public static long lastBoundDeathAt() {
        return lastBoundDeathMs;
    }

    /**
     * Find the boss entity for {@code kind} — closest matching-type mob
     * to the local player that has a "[XX] BossName" armor-stand label
     * stacked above it.
     */
    private static LivingEntity findBossEntity(Minecraft mc, SlayerBoss kind) {
        LivingEntity best = null;
        double bestDistSq = Double.MAX_VALUE;
        Vec3 playerPos = mc.player.position();
        // Use the LAST word of the boss name as the match token
        // ("Horror", "Broodfather", "Packmaster", "Seraph",
        // "Demonlord", "Bloodfiend"). The full two-word name can be
        // split across separate armor-stand labels on Hypixel's
        // setup, and a substring match on just the distinctive
        // second word is robust to that.
        String fullName = kind.displayName.toUpperCase();
        int space = fullName.lastIndexOf(' ');
        String matchToken = space >= 0 ? fullName.substring(space + 1) : fullName;

        int typeCandidates = 0;
        int withLabel = 0;

        Iterator<Entity> it = mc.level.entitiesForRendering().iterator();
        while (it.hasNext()) {
            Entity e = it.next();
            if (!(e instanceof LivingEntity living)) continue;
            if (!kind.matchesEntity(e)) continue;
            typeCandidates++;

            // Cache POSITIVE matches only — a confirmed boss never
            // un-becomes a boss. A negative result is provisional
            // (the labels might not be loaded yet) so we re-check
            // every tick. The previous "cache both directions"
            // logic was the bug behind "boss spawned but tracker
            // never bound" — a single failed scan locked the wolf
            // out for the rest of its lifetime.
            Boolean cached = bossMatchCache.get(e);
            boolean ok;
            if (cached != null && cached) {
                ok = true;
            } else {
                ok = hasBossLabelNearby(mc, e, matchToken)
                        && ownedByUs(mc, e);   // never bind another player's boss
                if (ok) bossMatchCache.put(e, true);
            }
            if (!ok) continue;
            withLabel++;

            double d = e.position().distanceToSqr(playerPos);
            if (d < bestDistSq) {
                bestDistSq = d;
                best = living;
            }
        }

        // First-attempt diagnostic — surfaces whether the failure
        // mode is "no candidate entities of the right type" vs.
        // "candidates exist but their labels don't match".
        if (best == null && typeCandidates > 0 && !loggedFirstFailScan) {
            loggedFirstFailScan = true;
            System.out.println("[DuckeSlayer/Tracker] First failed scan for "
                    + kind.displayName + ": "
                    + typeCandidates + " entity(s) of the right type were in range, "
                    + withLabel + " carried a '" + matchToken + "' label nearby.");
        }
        return best;
    }

    private static volatile boolean loggedFirstFailScan = false;

    /**
     * Ownership check: slayer bosses carry a "Spawned by: <name>"
     * hologram stand. In crowded slayer areas the closest labeled
     * wolf is frequently ANOTHER player's boss — binding it meant
     * their kill recorded as ours (the 0:01 "kills" / 0:00.4 "Best").
     * If any spawned-by stand exists in the column, it must name us;
     * with none present (label not loaded yet / Hypixel change) the
     * candidate passes, preserving the old behavior.
     */
    private static boolean ownedByUs(Minecraft mc, Entity self) {
        try {
            String us = mc.player.getName().getString();
            var box = self.getBoundingBox().inflate(2.0, 3.5, 2.0);
            List<ArmorStand> stands = mc.level.getEntitiesOfClass(
                    ArmorStand.class, box,
                    as -> as.hasCustomName() && as.getCustomName() != null);
            boolean sawSpawnedBy = false;
            for (ArmorStand stand : stands) {
                String name = stand.getCustomName().getString();
                if (name == null) continue;
                String low = name.toLowerCase();
                if (low.contains("spawned by")) {
                    sawSpawnedBy = true;
                    if (BossOwner.names(name.replaceAll("\u00A7.", ""), us)) return true;
                }
            }
            return !sawSpawnedBy;
        } catch (Throwable t) { return true; }
    }

    /**
     * True if a label-carrier armor stand within the boss's column
     * carries the boss's name token. The XZ tolerance is wide enough
     * (1.5 blocks) to keep labels matched while a moving boss drifts
     * relative to its nameplate stands, but still tight enough to
     * not grab a neighbor mob's label.
     */
    private static boolean hasBossLabelNearby(Minecraft mc, Entity self, String bossNameUpper) {
        try {
            var box = self.getBoundingBox().inflate(2.0, 3.5, 2.0);
            List<ArmorStand> stands = mc.level.getEntitiesOfClass(
                    ArmorStand.class, box,
                    as -> as.hasCustomName() && as.getCustomName() != null);
            double selfX = self.getX();
            double selfZ = self.getZ();
            for (ArmorStand stand : stands) {
                double dx = stand.getX() - selfX;
                double dz = stand.getZ() - selfZ;
                // 1.5² ≈ 2.25 — loose enough that a baby-wolf boss
                // drifting a block while moving still keeps its
                // nameplate match, tight enough to exclude a
                // genuinely different mob's labels nearby.
                if (dx * dx + dz * dz > 1.5 * 1.5) continue;
                String label = stand.getCustomName().getString()
                        .replaceAll("\u00A7.", "").toUpperCase();
                if (label.contains(bossNameUpper)) return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }
}
