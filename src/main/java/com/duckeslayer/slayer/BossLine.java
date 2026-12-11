package com.duckeslayer.slayer;

import com.duckeslayer.config.DuckeAddonsConfig;
import com.duckeslayer.render.BoxRender;
import com.duckeslayer.render.MultiBufferSource;
import com.duckeslayer.slayer.BossOwner.Verdict;
import com.duckeslayer.sven.SvenT5;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3fc;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;

/**
 * A line from the crosshair to the player's own slayer boss, seen through walls (user:
 * "draw a line that leads to the boss, and make sure it only target the current players
 * boss").
 *
 * <p>Only the player's own boss gets a line. The boss the timer follows is not taken on
 * trust: the line waits until a tag in that mob's own column names the player
 * ({@link BossOwner}), and goes away again if those tags name somebody else. With no
 * owner tag in sight there is no line.
 *
 * <p>In a Tier V Sven fight the boss hides inside an Alpha Chief, and where it is hiding
 * is the solver's answer. So there the line leads to whatever the solver marks (the Chief
 * to kill, or the boss once it is out), and with the solver switched off there is none.
 */
public final class BossLine {

    private BossLine() {}

    public static final String KEY = "slayerBossLine";
    public static final boolean DEFAULT = true;

    private static final Color BOSS = new Color(255, 85, 85, 255),
            KILL = new Color(SvenT5.KILL_RGB | 0xFF000000, true), OUT = new Color(SvenT5.BOSS_RGB | 0xFF000000, true);
    private static final float WIDTH = 3f;
    /** How far in front of the eye the line starts: far enough to be past the near plane, near enough to sit on the crosshair. */
    private static final double START = 1.0;

    private static volatile Entity target;
    private static volatile Color color = BOSS;

    private static int checkedId = -1;
    private static Verdict verdict = Verdict.UNKNOWN;
    private static int tick;

    /** True while there is a boss to lead to: the world renderer asks before doing anything. */
    public static boolean active() { return target != null; }

    public static void clear() {
        target = null;
        checkedId = -1;
        verdict = Verdict.UNKNOWN;
    }

    public static void tick(Minecraft mc) {
        tick++;
        if (mc == null || mc.level == null || mc.player == null || !DuckeAddonsConfig.getBoolean(KEY, DEFAULT)) {
            clear();
            return;
        }
        boolean sven = SlayerTimer.getCurrentBoss() == SlayerBoss.SVEN_PACKMASTER;
        if (SvenT5.inFight() || (sven && SlayerTimer.getCurrentTier() == 5)) {
            // the solver's wolves are the player's own already: it only looks at the ones under their name
            Entity out = SvenT5.bossInTheOpen(), kill = SvenT5.chiefToKill();
            checkedId = -1;
            verdict = Verdict.UNKNOWN;
            if (out != null && out.isAlive()) { color = OUT; target = out; }
            else if (kill != null && kill.isAlive()) { color = KILL; target = kill; }
            else target = null;
            return;
        }

        LivingEntity boss = SlayerTimer.isBossAlive() ? SlayerBossEntityTracker.getCurrentBossEntity() : null;
        if (boss == null || !boss.isAlive() || boss.isRemoved()) {
            clear();
            return;
        }
        if (boss.getId() != checkedId) {
            checkedId = boss.getId();
            verdict = Verdict.UNKNOWN;
            check(mc, boss);
        } else if (tick % 4 == 0) {
            check(mc, boss);
        }
        color = BOSS;
        target = verdict == Verdict.OURS ? boss : null;
    }

    /** Reads the tags over the mob. A look that finds no owner tag changes nothing: they come and go at the edge of sight. */
    private static void check(Minecraft mc, Entity boss) {
        try {
            String me = mc.player.getName().getString();
            List<BossOwner.Tag> tags = new ArrayList<>();
            for (ArmorStand stand : mc.level.getEntitiesOfClass(ArmorStand.class, boss.getBoundingBox().inflate(3.0, 4.0, 3.0),
                    s -> s.hasCustomName() && s.getCustomName() != null)) {
                String text = stand.getCustomName().getString().replaceAll("§.", "");
                tags.add(new BossOwner.Tag(text, stand.getX() - boss.getX(), stand.getZ() - boss.getZ()));
            }
            Verdict now = BossOwner.verdict(tags, me);
            if (now != Verdict.UNKNOWN) verdict = now;
        } catch (Throwable ignored) {}
    }

    public static void render(PoseStack pose, Camera camera, MultiBufferSource.BufferSource buffers) {
        Entity e = target;
        if (e == null || !e.isAlive()) return;
        float pt = 1f;
        try { pt = Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(true); } catch (Throwable ignored) {}
        Vec3 end = new Vec3(
                e.xOld + (e.getX() - e.xOld) * pt,
                e.yOld + (e.getY() - e.yOld) * pt + e.getBbHeight() * 0.5,
                e.zOld + (e.getZ() - e.zOld) * pt);
        Vec3 cam = camera.position();
        Vector3fc look = camera.forwardVector();
        Vec3 start = cam.add(look.x() * START, look.y() * START, look.z() * START);
        if (start.distanceToSqr(end) < 0.01) return;
        BoxRender.renderLine(pose, buffers, camera, start, end, color, WIDTH, true);
    }
}
