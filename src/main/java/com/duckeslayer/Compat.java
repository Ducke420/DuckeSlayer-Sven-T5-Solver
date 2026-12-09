package com.duckeslayer;

import net.fabricmc.loader.api.FabricLoader;

/**
 * Living next to the full DuckeAddons.
 *
 * <p>Everything in this mod is a part of DuckeAddons, so with both installed each
 * feature would run twice: two timers on screen, every kill written to the times file
 * twice, two glows fighting over one wolf. So when the full mod is there, this one does
 * nothing at all: it registers no events, commands or panels, and its mixins are not
 * applied ({@link com.duckeslayer.mixin.DuckeSlayerMixinPlugin}). The full mod then
 * does the same work from the same files, so nothing is lost by the switch.
 *
 * <p>What makes that switch seamless is that the two share their files:
 * <ul>
 *   <li>{@code config/duckeaddons.txt}: settings, under the full mod's keys;</li>
 *   <li>{@code config/pv_config.json}: the one setting the full mod keeps there, Hide Status Effects;</li>
 *   <li>{@code config/duckeaddons/slayer_times.json}: personal kill times;</li>
 *   <li>{@code config/duckeaddons/slayer_profit.json}: the profit tracker's totals;</li>
 *   <li>{@code config/duckeaddons/sven_t5/}: recorded Tier V Sven fights.</li>
 * </ul>
 * The code itself lives under its own mod id ({@code duckeslayer}) and its own package,
 * so no class, mixin, command or HUD element of one mod can be mistaken for the other's.
 */
public final class Compat {

    private Compat() {}

    /** The full mod's id, from its fabric.mod.json. */
    public static final String FULL_MOD_ID = "duckeaddons";

    private static Boolean fullModPresent;

    /** True when the full DuckeAddons is installed, whatever its version. */
    public static synchronized boolean fullModPresent() {
        if (fullModPresent == null) {
            boolean there;
            try { there = FabricLoader.getInstance().isModLoaded(FULL_MOD_ID); }
            catch (Throwable t) { there = false; }
            fullModPresent = there;
        }
        return fullModPresent;
    }
}
