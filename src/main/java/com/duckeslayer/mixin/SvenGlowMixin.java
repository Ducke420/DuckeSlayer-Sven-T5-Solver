package com.duckeslayer.mixin;

import com.duckeslayer.config.DuckeAddonsConfig;
import com.duckeslayer.sven.SvenT5;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The Tier V Sven glow: the Chief the boss is hiding in glows green, the boss glows
 * orange while it can be hit, and the other Chiefs do not glow meanwhile, so only the
 * right wolf is lit. {@link SvenT5#glowFor} says which is which; for every other
 * creature in the game it says nothing and this mixin changes nothing.
 */
@Mixin(Entity.class)
public class SvenGlowMixin {

    @Inject(method = "hasGlowingTag", at = @At("RETURN"), cancellable = true, require = 0)
    private void duckeslayer$glowTag(CallbackInfoReturnable<Boolean> cir) {
        duckeslayer$glow(cir);
    }

    @Inject(method = "isCurrentlyGlowing", at = @At("RETURN"), cancellable = true, require = 0)
    private void duckeslayer$glowNow(CallbackInfoReturnable<Boolean> cir) {
        duckeslayer$glow(cir);
    }

    @Unique
    private void duckeslayer$glow(CallbackInfoReturnable<Boolean> cir) {
        try {
            Integer sven = SvenT5.glowFor((Entity) (Object) this);
            if (sven == null) return;
            // DuckeAddons' "Disable All ESP" switch, if the player set it there, holds here too
            if (DuckeAddonsConfig.getBoolean("espMasterDisabled", false)) return;
            cir.setReturnValue(sven != SvenT5.NO_GLOW);
        } catch (Throwable ignored) {}
    }

    @Inject(method = "getTeamColor", at = @At("RETURN"), cancellable = true, require = 0)
    private void duckeslayer$glowColor(CallbackInfoReturnable<Integer> cir) {
        try {
            Integer sven = SvenT5.glowFor((Entity) (Object) this);
            if (sven == null || sven == SvenT5.NO_GLOW) return;
            if (DuckeAddonsConfig.getBoolean("espMasterDisabled", false)) return;
            cir.setReturnValue(sven);
        } catch (Throwable ignored) {}
    }
}
