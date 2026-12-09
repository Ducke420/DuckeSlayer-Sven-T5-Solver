package com.duckeslayer.mixin;

import com.duckeslayer.config.StatusEffectsSetting;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** "Hide Status Effects", on screen: the effect icons in the corner are not drawn. */
@Mixin(Hud.class)
public abstract class HideEffectsHudMixin {

    @Inject(method = "extractEffects", at = @At("HEAD"), cancellable = true, require = 0)
    private void duckeslayer$hideStatusEffects(GuiGraphicsExtractor guiGraphics, DeltaTracker dt, CallbackInfo ci) {
        try {
            if (StatusEffectsSetting.hide()) ci.cancel();
        } catch (Throwable ignored) {}
    }
}
