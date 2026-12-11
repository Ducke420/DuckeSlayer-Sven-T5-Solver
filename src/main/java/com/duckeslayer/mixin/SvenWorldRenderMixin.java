package com.duckeslayer.mixin;

import com.duckeslayer.render.MultiBufferSource;
import com.duckeslayer.slayer.BossLine;
import com.duckeslayer.sven.SvenT5;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Draws into the world: the Tier V Sven solver's box and "KILL THIS ONE" label, and the line to the player's boss. Does nothing with neither to draw. */
@Mixin(LevelRenderer.class)
public class SvenWorldRenderMixin {

    @Inject(method = "submitEntities", at = @At("HEAD"), require = 0)
    private void duckeslayer$onSubmitEntities(
            PoseStack poseStack,
            net.minecraft.client.renderer.state.level.LevelRenderState state,
            net.minecraft.client.renderer.SubmitNodeCollector collector,
            CallbackInfo ci) {
        try {
            boolean mark = SvenT5.hasMark();
            if (!mark && !BossLine.active()) return;
            Minecraft mc = Minecraft.getInstance();
            if (mc.level == null || mc.player == null || mc.gameRenderer == null) return;
            net.minecraft.client.Camera camera = mc.gameRenderer.mainCamera();
            MultiBufferSource.BufferSource buffers = MultiBufferSource.BufferSource.recording();
            if (mark) {
                try { SvenT5.renderLabels(poseStack, camera, collector, state.cameraRenderState); } catch (Throwable ignored) {}
                try { SvenT5.renderFromMixin(poseStack, camera, buffers); } catch (Throwable ignored) {}
            }
            try { BossLine.render(poseStack, camera, buffers); } catch (Throwable ignored) {}
            buffers.submitAll(collector);
        } catch (Throwable ignored) {}
    }
}
