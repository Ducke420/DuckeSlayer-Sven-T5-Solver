package com.duckeslayer.mixin;

import com.duckeslayer.config.DuckeAddonsConfig;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Pose;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 1.8.9 Sneak: sneaking as it looked in 1.8.9. Only the camera's eye height changes;
 * the hitbox and the pose are the game's own.
 *
 * <p>The game smooths the eye height in {@code Camera.tick()}
 * ({@code eyeHeight += (target - eyeHeight) * 0.5f}). After that has run:
 * <ul>
 *   <li>while crouching, both eye-height fields are pinned to 1.54, the 1.8.9 sneak
 *       eye height;</li>
 *   <li>for half a second after the last crouching frame, both are snapped to the
 *       height the pose calls for, which hides the slow climb back up.</li>
 * </ul>
 * Both fields are written because the renderer draws between the old and the current
 * one: a stale old value would bring back a one-frame dip.
 *
 * <p>Config key {@code oldCrouch}, off by default: the full DuckeAddons' key and default.
 */
@Mixin(value = Camera.class, priority = 1100)
public abstract class OldCrouchMixin {

    @Shadow private float eyeHeight;
    @Shadow private float eyeHeightOld;
    @Shadow private Entity entity;

    /** When 1.54 was last pinned for a crouching frame. */
    @Unique
    private static long duckeslayer$lastForcedFrameMs = 0L;

    /** How long after the last crouching frame the eye height is still snapped. */
    @Unique
    private static final long DUCKESLAYER_UNCROUCH_GRACE_MS = 500L;

    @Inject(method = "tick", at = @At("TAIL"), require = 0)
    private void duckeslayer$forceOldCrouchEye(CallbackInfo ci) {
        try {
            if (!DuckeAddonsConfig.getBoolean("oldCrouch", false)) return;

            // Only the player's own camera: never a spectated player or a mob.
            Minecraft mc = Minecraft.getInstance();
            if (mc == null || mc.player == null || entity != mc.player) return;

            long now = System.currentTimeMillis();

            if (entity.getPose() == Pose.CROUCHING) {
                duckeslayer$lastForcedFrameMs = now;
                this.eyeHeight = 1.54f;
                this.eyeHeightOld = 1.54f;
                return;
            }

            if (now - duckeslayer$lastForcedFrameMs < DUCKESLAYER_UNCROUCH_GRACE_MS) {
                float target;
                try {
                    target = entity.getDimensions(entity.getPose()).eyeHeight();
                } catch (Throwable t) {
                    target = Math.max(this.eyeHeight, 1.54f);
                }
                this.eyeHeight = target;
                this.eyeHeightOld = target;
            }
        } catch (Throwable ignored) {}
    }
}
