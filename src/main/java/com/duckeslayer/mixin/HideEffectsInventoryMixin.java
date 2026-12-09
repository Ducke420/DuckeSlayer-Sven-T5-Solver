package com.duckeslayer.mixin;

import com.duckeslayer.config.StatusEffectsSetting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.EffectsInInventory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** "Hide Status Effects", in the inventory: the list of effect boxes beside it is not drawn. */
@Mixin(EffectsInInventory.class)
public abstract class HideEffectsInventoryMixin {

    @Inject(method = "extractRenderState", at = @At("HEAD"), cancellable = true, require = 0)
    private void duckeslayer$hideInventoryEffects(GuiGraphicsExtractor g, int mouseX, int mouseY, CallbackInfo ci) {
        try {
            if (StatusEffectsSetting.hide()) ci.cancel();
        } catch (Throwable ignored) {}
    }
}
