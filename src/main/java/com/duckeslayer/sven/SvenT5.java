package com.duckeslayer.sven;

import com.duckeslayer.render.MultiBufferSource;
import com.duckeslayer.config.DuckeAddonsConfig;
import com.duckeslayer.render.BoxRender;
import com.duckeslayer.sven.ChiefSolver.Chief;
import com.duckeslayer.slayer.SlayerBoss;
import com.duckeslayer.slayer.SlayerTimer;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.wolf.Wolf;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.awt.Color;
import java.io.BufferedWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Tier V Sven in the game: finds the player's four Alpha Chiefs and the boss by their
 * name tags and marks the Chief the hidden boss is inside of ({@link ChiefSolver}).
 * While the boss can be hit (thrown out and "Vulnerable", or fighting in the open in
 * its last third), the boss is marked instead.
 *
 * <p>The boss's wolf wears a purple collar and the Chiefs' wear red ones (in the
 * recorded fight, all through it); that is how the boss is told from the Chief it sits
 * in, since both are then in the same spot under the same name tags.
 *
 * <p>It also records the fight, when that is switched on: where every creature near
 * the fight is, a few times a second, with everything the game knows about it, in
 * {@code config/duckeaddons/sven_t5/} (the full DuckeAddons' folder for them). One such recording is where the solver's rule
 * comes from; more of them are how it gets checked. They stay on this computer; the
 * five newest are kept.
 */
public final class SvenT5 {

    private SvenT5() {}

    private static final String K_SOLVER = "svenT5Solver", K_RECORD = "svenT5Record";
    private static final double RANGE = 48;

    private static long tick;
    private static final Map<Chief, LivingEntity> chiefs = new EnumMap<>(Chief.class);
    private static final Map<Chief, Long> lastSeen = new EnumMap<>(Chief.class);
    /** The boss's wolf, once found: it keeps its id for the whole fight. -1 for not found. */
    private static int bossId = -1;
    private static volatile LivingEntity target;
    private static volatile Entity bossOut;
    private static long activeUntil;

    // ── the glow: the marked wolf lights up in its own shape (user: "make the glow in the shape of the
    //    mob instead a cube, it's hard to see it") ──
    public static final int NO_GLOW = -1, KILL_RGB = 0x55FF55, BOSS_RGB = 0xFFAA00;
    private static volatile int glowTargetId = -1, glowBossId = -1;
    /** The other Chiefs while one is marked: their usual red slayer glow is switched off, so only the right wolf glows. */
    private static volatile Set<Integer> quiet = Set.of();
    /** "glow", "both" or "box", read once a tick. */
    private static volatile String style = "glow";

    private static boolean boxes() {
        // with every glow switched off by "Disable All ESP" the box is all there is to show
        return !style.equals("glow") || DuckeAddonsConfig.getBoolean("espMasterDisabled", false);
    }

    /**
     * For the glow mixin, asked for every creature drawn: null when this fight has nothing
     * to say about it, {@link #NO_GLOW} when it must not glow right now, else the colour
     * it glows in.
     */
    public static Integer glowFor(Entity e) {
        int t = glowTargetId, b = glowBossId;
        if (t == -1 && b == -1) return null;
        int id = e.getId();
        if (id == t) return KILL_RGB;
        if (id == b) return BOSS_RGB;
        return quiet.contains(id) ? NO_GLOW : null;
    }

    private static void updateGlow() {
        LivingEntity t = target;
        Entity b = bossOut;
        boolean on = !style.equals("box");
        glowTargetId = on && t != null ? t.getId() : -1;
        glowBossId = on && b != null ? b.getId() : -1;
        if (on && t != null) {
            Set<Integer> others = new HashSet<>();
            for (LivingEntity c : chiefs.values()) if (c != t) others.add(c.getId());
            quiet = others;
        } else if (!quiet.isEmpty()) {
            quiet = Set.of();
        }
    }

    private static boolean solverOn() { return DuckeAddonsConfig.getBoolean(K_SOLVER, true); }

    /**
     * Recording is off until asked for (/duckeslayer sven record). In the full DuckeAddons
     * it is on from the start, there to gather fights for checking the solver's rule;
     * someone who only installed this mod should not find files written that they did
     * not ask for. A player who set the switch in the full mod keeps what they set.
     */
    public static final boolean RECORD_DEFAULT = false;

    /** True while there is a wolf to mark: the world renderer asks before doing anything. */
    public static boolean hasMark() { return target != null || bossOut != null; }

    /** True in a Tier V fight of the player's own: their Chiefs or their boss's wolf have been found. Game thread. */
    public static boolean inFight() { return !chiefs.isEmpty() || bossId != -1; }

    /** The Chief the boss is hiding in, when the solver is on and has an answer. */
    public static Entity chiefToKill() { return target; }

    /** The boss while it can be hit, when the solver is on. */
    public static Entity bossInTheOpen() { return bossOut; }

    private static String plain(Component c) {
        return c == null ? "" : c.getString().replaceAll("§.", "").trim();
    }

    private static boolean purpleCollar(LivingEntity e) {
        try { return e instanceof Wolf w && w.getCollarColor() == net.minecraft.world.item.DyeColor.PURPLE; } catch (Throwable t) { return false; }
    }

    /** The creature a name tag floats over: the nearest one right below it. */
    private static LivingEntity under(List<LivingEntity> bodies, Entity tag) {
        LivingEntity best = null;
        double bestD = Double.MAX_VALUE;
        for (LivingEntity e : bodies) {
            double dx = e.getX() - tag.getX(), dz = e.getZ() - tag.getZ(), up = tag.getY() - e.getY();
            if (Math.abs(dx) > 1.3 || Math.abs(dz) > 1.3 || up < -1.0 || up > 3.5) continue;
            double d = dx * dx + dz * dz + up * up * 0.05;
            if (d < bestD) { bestD = d; best = e; }
        }
        return best;
    }

    private static boolean near(Entity a, Entity b, double flat, double up) {
        return Math.abs(a.getX() - b.getX()) <= flat && Math.abs(a.getZ() - b.getZ()) <= flat && Math.abs(a.getY() - b.getY()) <= up;
    }

    public static void tick(Minecraft mc) {
        tick++;
        boolean solve = solverOn(), record = DuckeAddonsConfig.getBoolean(K_RECORD, RECORD_DEFAULT);
        if (mc == null || mc.level == null || mc.player == null || (!solve && !record)) {
            clear();
            Recorder.stop();
            return;
        }
        // nothing to do outside a Sven quest: the name-tag search is only worth it then
        boolean sven = SlayerTimer.getCurrentBoss() == SlayerBoss.SVEN_PACKMASTER || SlayerTimer.getPreSpawnBoss() == SlayerBoss.SVEN_PACKMASTER;
        if (!sven && tick > activeUntil) {
            if (!chiefs.isEmpty() || target != null || bossId != -1) clear();
            Recorder.stop();
            return;
        }
        String me = mc.player.getName().getString();
        Vec3 here = mc.player.position();
        List<ArmorStand> chiefTags = new ArrayList<>(), ownerTags = new ArrayList<>(), vulnerableTags = new ArrayList<>();
        List<Chief> chiefOfTag = new ArrayList<>();
        ArmorStand bossTag = null;
        String bossText = "";
        List<LivingEntity> bodies = new ArrayList<>();
        List<Entity> around = new ArrayList<>();
        LivingEntity boss = null;
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e == null || e == mc.player || e.isRemoved() || e.distanceToSqr(here) > RANGE * RANGE) continue;
            around.add(e);
            if (e instanceof ArmorStand stand) {
                if (stand.getCustomName() == null) continue;
                String name = plain(stand.getCustomName());
                Chief c = Chief.ofTag(name);
                if (c != null) { chiefTags.add(stand); chiefOfTag.add(c); }
                else if (name.contains("Packmaster Soul")) {
                    if (bossTag == null || stand.distanceToSqr(here) < bossTag.distanceToSqr(here)) { bossTag = stand; bossText = name; }
                }
                else if (name.contains("SLAYER BOSS") && com.duckeslayer.slayer.BossOwner.names(name, me)) ownerTags.add(stand);
                else if (name.startsWith("Vulnerable")) vulnerableTags.add(stand);
            } else if (e instanceof LivingEntity le && !(e instanceof Player)) {
                bodies.add(le);
                if (e.getId() == bossId) boss = le;
            }
        }

        boolean bossMine = false;
        if (bossTag != null) for (ArmorStand o : ownerTags) if (near(o, bossTag, 1.2, 1.6)) { bossMine = true; break; }
        // the boss's wolf: found once under its own name tag, by its purple collar, then followed by its id
        if (boss == null && bossMine) {
            List<LivingEntity> purple = new ArrayList<>();
            for (LivingEntity b : bodies) if (purpleCollar(b)) purple.add(b);
            boss = under(purple, bossTag);
            if (boss != null) bossId = boss.getId();
        }

        // the player's own Chiefs: the ones with their "…'s SLAYER BOSS" line above the name. The boss sits in
        // the very spot of the Chief it possesses, so it is left out when looking for the Chief's own wolf.
        List<LivingEntity> chiefBodies = new ArrayList<>();
        for (LivingEntity b : bodies) if (b != boss && !purpleCollar(b)) chiefBodies.add(b);
        Map<Chief, LivingEntity> now = new EnumMap<>(Chief.class);
        for (int i = 0; i < chiefTags.size(); i++) {
            ArmorStand tag = chiefTags.get(i);
            boolean mine = false;
            for (ArmorStand o : ownerTags) if (near(o, tag, 1.2, 1.6)) { mine = true; break; }
            if (!mine) continue;
            LivingEntity body = under(chiefBodies, tag);
            if (body != null) now.put(chiefOfTag.get(i), body);
        }

        if (!now.isEmpty() || bossMine) activeUntil = tick + 200;
        if (tick > activeUntil) {
            if (!chiefs.isEmpty() || target != null || bossId != -1) clear();
            Recorder.stop();
            return;
        }

        for (Chief c : Chief.values()) {
            LivingEntity body = now.get(c);
            if (body != null) {
                chiefs.put(c, body);
                lastSeen.put(c, tick);
            } else if (chiefs.containsKey(c) && tick - lastSeen.getOrDefault(c, 0L) > 30) {
                chiefs.remove(c);
            }
        }

        // thrown out of its Chief, the boss carries a "Vulnerable (5s)" line
        boolean vulnerable = false;
        if (bossTag != null) for (ArmorStand v : vulnerableTags) if (near(v, bossTag, 1.5, 2.5)) { vulnerable = true; break; }

        Chief in = null;
        if (boss != null && !vulnerable) {
            double[][] where = new double[Chief.values().length][];
            for (Map.Entry<Chief, LivingEntity> en : chiefs.entrySet()) {
                LivingEntity b = en.getValue();
                if (b.isAlive()) where[en.getKey().ordinal()] = new double[]{b.getX(), b.getY(), b.getZ()};
            }
            in = ChiefSolver.possessed(boss.isInvisible(), boss.getX(), boss.getY(), boss.getZ(), where);
        }
        boolean open = boss != null && !boss.isInvisible() && boss.isAlive()
                && (vulnerable || ChiefSolver.inTheOpen(ChiefSolver.healthOfTag(bossText), ChiefSolver.maxHealthOfTag(bossText)));
        target = solve && in != null ? chiefs.get(in) : null;
        bossOut = solve && open ? boss : null;
        style = DuckeAddonsConfig.getString("svenT5Style", "glow");
        updateGlow();

        if (record) Recorder.tick(mc, around, (in == null ? "none" : in.name()) + (vulnerable ? " VULNERABLE" : "") + (open && !vulnerable ? " OPEN" : "")
                + (boss == null ? " boss-not-found" : boss.isInvisible() ? " boss-hidden" : ""));
        else Recorder.stop();
    }

    private static void clear() {
        chiefs.clear();
        lastSeen.clear();
        bossId = -1;
        target = null;
        bossOut = null;
        updateGlow();
    }

    public static void onWorldChange() {
        clear();
        activeUntil = 0;
        Recorder.stop();
    }

    // ─── in the world ────────────────────────────────────────────────

    private static final Color KILL_FILL = new Color(85, 255, 85, 70), KILL_LINE = new Color(85, 255, 85, 255),
            BOSS_FILL = new Color(255, 170, 0, 70), BOSS_LINE = new Color(255, 170, 0, 255);

    private static AABB boxOf(Entity e) {
        float pt = 1f;
        try { pt = Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(true); } catch (Throwable ignored) {}
        return e.getBoundingBox().inflate(0.12).move((e.xOld - e.getX()) * (1 - pt), (e.yOld - e.getY()) * (1 - pt), (e.zOld - e.getZ()) * (1 - pt));
    }

    public static void renderFromMixin(PoseStack pose, Camera camera, MultiBufferSource.BufferSource buffers) {
        if (!solverOn() || !boxes()) return;
        LivingEntity t = target;
        if (t != null && t.isAlive()) {
            AABB box = boxOf(t);
            BoxRender.renderFilled(pose, buffers, camera, box, KILL_FILL, true);
            BoxRender.outline(pose, buffers, camera, box, KILL_LINE, 4f, true);
        }
        Entity b = bossOut;
        if (b != null && b.isAlive()) {
            AABB box = boxOf(b);
            BoxRender.renderFilled(pose, buffers, camera, box, BOSS_FILL, true);
            BoxRender.outline(pose, buffers, camera, box, BOSS_LINE, 4f, true);
        }
    }

    public static void renderLabels(PoseStack pose, Camera camera,
                                    net.minecraft.client.renderer.SubmitNodeCollector collector,
                                    net.minecraft.client.renderer.state.level.CameraRenderState camState) {
        if (!solverOn() || collector == null || camState == null) return;
        LivingEntity t = target;
        Vec3 cam = camera.position();
        if (t != null && t.isAlive()) label(pose, collector, camState, cam, t, 1.1, "§a§lKILL THIS ONE §7(the boss is in it)");
        Entity b = bossOut;
        if (b != null && b.isAlive()) label(pose, collector, camState, cam, b, 1.6, "§6§lHIT THE BOSS");
    }

    private static void label(PoseStack pose, net.minecraft.client.renderer.SubmitNodeCollector collector,
                              net.minecraft.client.renderer.state.level.CameraRenderState camState, Vec3 cam, Entity e, double above, String text) {
        pose.pushPose();
        pose.translate(e.getX() - cam.x, e.getBoundingBox().maxY + above - cam.y, e.getZ() - cam.z);
        try {
            collector.submitNameTag(pose, Vec3.ZERO, 0, Component.literal(text), true, 0xF000F0, camState);
        } catch (Throwable ignored) {}
        pose.popPose();
    }

    // ─── the recording ───────────────────────────────────────────────

    private static final class Recorder {
        private static BufferedWriter out;
        private static long startedAt;
        private static int lines;
        private static String lastVerdict = "";
        private static final Set<Integer> known = new HashSet<>();

        private static Path dir() { return Paths.get("config", "duckeaddons", "sven_t5"); }

        private static void start() {
            try {
                Path d = dir();
                Files.createDirectories(d);
                // the five newest stay
                try (Stream<Path> files = Files.list(d)) {
                    List<Path> old = files.filter(p -> p.getFileName().toString().startsWith("fight-")).sorted(Comparator.reverseOrder()).toList();
                    for (int i = 4; i < old.size(); i++) Files.deleteIfExists(old.get(i));
                }
                String stamp = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
                out = Files.newBufferedWriter(d.resolve("fight-" + stamp + ".csv"), StandardCharsets.UTF_8);
                out.write("ms,kind,id,type,name,x,y,z,ground,invisible,glowing,health,maxHealth,speed,scale,hurt,vehicle,extra\n");
                startedAt = System.currentTimeMillis();
                lines = 0;
                lastVerdict = "";
                known.clear();
            } catch (Throwable t) {
                out = null;
                System.out.println("[DuckeSlayer/SvenT5] the fight could not be recorded: " + t);
            }
        }

        static void stop() {
            if (out == null) return;
            try { out.close(); } catch (Throwable ignored) {}
            out = null;
        }

        private static String q(String s) {
            return '"' + s.replace("\"", "'").replace("\n", " ") + '"';
        }

        private static String n(double v) {
            return String.format(Locale.ROOT, "%.2f", v);
        }

        static void tick(Minecraft mc, List<Entity> around, String vs) {
            if (out == null) start();
            if (out == null || lines > 120_000) return;
            long ms = System.currentTimeMillis() - startedAt;
            try {
                if (!vs.equals(lastVerdict)) {
                    lastVerdict = vs;
                    out.write(ms + ",V,,,," + ",,,,,,,,,,,," + q(vs) + "\n");
                    lines++;
                }
                boolean full = tick % 2 == 0, tags = tick % 4 == 0;
                for (Entity e : around) {
                    if (e instanceof Player || e instanceof ItemEntity) continue;
                    boolean isNew = known.add(e.getId());
                    String type = net.minecraft.world.entity.EntityType.getKey(e.getType()).getPath();
                    if (e instanceof ArmorStand stand) {
                        if (stand.getCustomName() == null || !(tags || isNew)) continue;
                        out.write(ms + ",S," + e.getId() + "," + type + "," + q(plain(stand.getCustomName())) + "," + n(e.getX()) + "," + n(e.getY()) + "," + n(e.getZ())
                                + ",,,,,,,,,,\n");
                        lines++;
                        continue;
                    }
                    if (!(full || isNew)) continue;
                    StringBuilder sb = new StringBuilder();
                    sb.append(ms).append(isNew ? ",N," : ",E,").append(e.getId()).append(',').append(type).append(',')
                            .append(q(plain(e.getCustomName()))).append(',').append(n(e.getX())).append(',').append(n(e.getY())).append(',').append(n(e.getZ()))
                            .append(',').append(e.onGround() ? 1 : 0).append(',').append(e.isInvisible() ? 1 : 0).append(',').append(e.isCurrentlyGlowing() ? 1 : 0);
                    if (e instanceof LivingEntity le) {
                        double speed = -1, scale = -1;
                        try { if (le.getAttribute(Attributes.MOVEMENT_SPEED) != null) speed = le.getAttributeValue(Attributes.MOVEMENT_SPEED); } catch (Throwable ignored) {}
                        try { scale = le.getScale(); } catch (Throwable ignored) {}
                        sb.append(',').append(n(le.getHealth())).append(',').append(n(le.getMaxHealth())).append(',').append(String.format(Locale.ROOT, "%.4f", speed))
                                .append(',').append(n(scale)).append(',').append(le.hurtTime);
                    } else {
                        sb.append(",,,,,");
                    }
                    sb.append(',').append(e.getVehicle() == null ? "" : String.valueOf(e.getVehicle().getId()));
                    String extra = "";
                    if (e instanceof Wolf w) {
                        try {
                            extra = "collar=" + w.getCollarColor() + " interested=" + w.isInterested() + " tail=" + n(w.getTailAngle())
                                    + " angry=" + ((net.minecraft.world.entity.NeutralMob) w).isAngry() + " sitting=" + w.isInSittingPose() + " tame=" + w.isTame();
                        } catch (Throwable ignored) {}
                    }
                    sb.append(',').append(q(extra)).append('\n');
                    out.write(sb.toString());
                    lines++;
                }
                if (tick % 40 == 0) out.flush();
            } catch (Throwable t) {
                stop();
            }
        }
    }
}
