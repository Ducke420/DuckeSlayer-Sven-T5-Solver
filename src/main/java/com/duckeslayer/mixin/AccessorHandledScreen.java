package com.duckeslayer.mixin;

import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The slot under the mouse in an open inventory, which the profit editor steps aside for. */
@Mixin(AbstractContainerScreen.class)
public interface AccessorHandledScreen {

    @Accessor("hoveredSlot")
    net.minecraft.world.inventory.Slot duckeslayer_getHoveredSlot();
}
