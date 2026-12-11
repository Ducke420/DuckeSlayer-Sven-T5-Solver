package com.duckeslayer;

import com.duckeslayer.config.DuckeAddonsConfig;
import com.duckeslayer.config.DuckeSlayerSettingsScreen;
import com.duckeslayer.profit.ItemPickupLog;
import com.duckeslayer.profit.SlayerProfitInventoryUi;
import com.duckeslayer.profit.SlayerProfitTracker;
import com.duckeslayer.slayer.SlayerBoss;
import com.duckeslayer.slayer.BossLine;
import com.duckeslayer.slayer.SlayerBossEntityTracker;
import com.duckeslayer.slayer.SlayerCombinedScreen;
import com.duckeslayer.slayer.SlayerHud;
import com.duckeslayer.slayer.SlayerKillStore;
import com.duckeslayer.slayer.SlayerTimer;
import com.duckeslayer.sven.SvenT5;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * DuckeSlayer: a few things out of DuckeAddons, on their own.
 * <ul>
 *   <li>the Tier V Sven solver ({@link SvenT5});</li>
 *   <li>the slayer timer with the player's own kill times ({@link SlayerTimer},
 *       {@link SlayerHud}, {@link SlayerKillStore}, {@link SlayerCombinedScreen});</li>
 *   <li>the slayer profit tracker ({@link SlayerProfitTracker});</li>
 *   <li>two small ones that are mixins and a setting each: 1.8.9 Sneak
 *       ({@link com.duckeslayer.mixin.OldCrouchMixin}) and Hide Status Effects
 *       ({@link com.duckeslayer.config.StatusEffectsSetting}).</li>
 * </ul>
 * Kill times stay on the player's computer. The full mod's kill-times server (its global
 * leaderboard) is not in this mod: no kill is sent anywhere and no leaderboard is read.
 *
 * <p>With the full DuckeAddons installed this mod does nothing: see {@link Compat}.
 */
public final class DuckeSlayerClient implements ClientModInitializer {

    private static final String PREFIX = "§a[DuckeSlayer] §r";

    @Override
    public void onInitializeClient() {
        if (Compat.fullModPresent()) {
            System.out.println("[DuckeSlayer] DuckeAddons is installed and has all of this mod in it: DuckeSlayer stays off. "
                    + "Your kill times, profit totals and settings are in the files both mods share.");
            return;
        }

        DuckeAddonsConfig.init();
        SlayerKillStore.load();
        SlayerBossEntityTracker.register();

        final ClientLevel[] lastLevel = {null};
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            // Another world or island: forget the boss of the one before.
            if (mc.level != lastLevel[0]) {
                lastLevel[0] = mc.level;
                try { com.duckeslayer.area.SkyBlockAreaDetector.invalidate(); } catch (Throwable ignored) {}
                try { SlayerTimer.reset(); } catch (Throwable ignored) {}
                try { SvenT5.onWorldChange(); } catch (Throwable ignored) {}
                try { BossLine.clear(); } catch (Throwable ignored) {}
            }
            try { SlayerTimer.tick(); } catch (Throwable ignored) {}
            try { SlayerProfitTracker.tick(); } catch (Throwable ignored) {}
            try { SvenT5.tick(mc); } catch (Throwable ignored) {}
            try { BossLine.tick(mc); } catch (Throwable ignored) {}
            try { ItemPickupLog.tick(mc); } catch (Throwable ignored) {}
            try { Welcome.tick(mc); } catch (Throwable ignored) {}
        });

        ClientPlayConnectionEvents.JOIN.register((handler, sender, mc) -> {
            try { ItemPickupLog.resetBaseline(); } catch (Throwable ignored) {}
            try { Welcome.onJoin(); } catch (Throwable ignored) {}
        });

        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (overlay) return;
            String stripped = message.getString().replaceAll("§.", "");
            try { SlayerTimer.onChat(message, stripped); } catch (Throwable ignored) {}
            try { Welcome.onChat(stripped); } catch (Throwable ignored) {}
            try {
                // Rolling an Archfiend Dice throws it and picks it up again, which is not a drop.
                if (stripped.contains("Archfiend Dice rolled a")) SlayerProfitTracker.noteDiceRoll();
                SlayerProfitTracker.onChat(stripped);
                SlayerProfitTracker.onSackChat(message);
            } catch (Throwable ignored) {}
        });

        // The timer panel on screen while no screen is open.
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("duckeslayer", "slayer_timer"), (graphics, tickCounter) -> {
            try {
                if (Minecraft.getInstance().gui.screen() == null) SlayerHud.renderHud(graphics);
            } catch (Throwable ignored) {}
        });

        // And over an open inventory or chest, where it can be dragged, has its tabs and
        // its Kill Times button; in the player's own inventory the Profit tab can be edited.
        ScreenEvents.AFTER_INIT.register((client, screen, w, h) -> {
            if (screen instanceof PauseScreen pause && pause.showsPauseMenu()) addPauseButton(pause);
            if (screen instanceof InventoryScreen) {
                ScreenMouseEvents.allowMouseClick(screen).register((scr, ev) -> {
                    try {
                        return !SlayerProfitInventoryUi.handleMouseClick(scr, ev.x(), ev.y(), ev.button());
                    } catch (Throwable t) { return true; }
                });
            }
            if (screen instanceof AbstractContainerScreen) {
                ScreenEvents.afterExtract(screen).register((scr, gfx, mx, my, delta) -> {
                    try { SlayerHud.renderInventoryOverlay(gfx); } catch (Throwable ignored) {}
                    if (scr instanceof InventoryScreen) {
                        try { SlayerProfitInventoryUi.render(gfx, mx, my); } catch (Throwable ignored) {}
                    }
                });
            }
        });

        registerCommands();
        System.out.println("[DuckeSlayer] ready: Sven T5 solver, slayer timer, slayer profit tracker. /ds opens the settings.");
    }

    // ─── /duckeslayer ────────────────────────────────────────────────
    // /duckeslayer alone, or /ds for short, opens the settings screen, which has every switch. The
    // sub-commands below switch the timer panel and the profit tracker too, and do what
    // has no row there: kill times, resetting the profit tracker. All of it is stored
    // under the full mod's keys, so its settings screen shows the same.

    /**
     * The Escape menu's way into the settings: a "DuckeSlayer" button in its top left
     * corner, pink-framed, where the full DuckeAddons has its own "DuckeAddons" one.
     */
    private static void addPauseButton(PauseScreen pause) {
        try {
            Button button = Button.builder(
                    Component.literal("DuckeSlayer").withStyle(ChatFormatting.LIGHT_PURPLE),
                    b -> Minecraft.getInstance().gui.setScreen(new DuckeSlayerSettingsScreen(pause))
            ).bounds(5, 5, 100, 20).build();
            Screens.getWidgets(pause).add(button);
            ScreenEvents.afterExtract(pause).register((scr, g, mx, my, delta) -> {
                int x = button.getX(), y = button.getY(), bw = button.getWidth(), bh = button.getHeight();
                g.fill(x - 1, y - 1, x + bw + 1, y, 0xFFFF55FF);
                g.fill(x - 1, y + bh, x + bw + 1, y + bh + 1, 0xFFFF55FF);
                g.fill(x - 1, y - 1, x, y + bh + 1, 0xFFFF55FF);
                g.fill(x + bw, y - 1, x + bw + 1, y + bh + 1, 0xFFFF55FF);
            });
        } catch (Throwable t) {
            System.out.println("[DuckeSlayer] could not add the Escape menu button: " + t);
        }
    }

    private static void say(String text) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) mc.player.sendSystemMessage(Component.literal(PREFIX + text));
    }

    private static String onOff(boolean on) { return on ? "§aon" : "§coff"; }

    private static int toggle(String key, boolean def, String what, Boolean to) {
        boolean now = to != null ? to : !DuckeAddonsConfig.getBoolean(key, def);
        DuckeAddonsConfig.setBoolean(key, now);
        say(what + ": " + onOff(now));
        return 1;
    }

    private static int openSettings() {
        // a tick later: the chat screen the command was typed in closes first
        Minecraft.getInstance().execute(DuckeSlayerSettingsScreen::open);
        return 1;
    }

    private static int openTimes() {
        Minecraft.getInstance().execute(() -> Minecraft.getInstance().gui.setScreen(new SlayerCombinedScreen()));
        return 1;
    }

    private static int help() {
        say("§fthe slayer part of DuckeAddons");
        say("§7/ds §8or §7/duckeslayer §8- §7settings");
        say("§7/duckeslayer timer §8- §7slayer timer panel: " + onOff(DuckeAddonsConfig.getBoolean("slayerHudEnabled", true)));
        say("§7/duckeslayer profit §8- §7profit tracker: " + onOff(DuckeAddonsConfig.getBoolean("slayerProfitEnabled", true))
                + " §8(profit reset <boss|all>, profit session)");
        say("§7/duckeslayer line §8- §7line to your boss: " + onOff(DuckeAddonsConfig.getBoolean(BossLine.KEY, BossLine.DEFAULT)));
        say("§7/duckeslayer times §8- §7your kill times (also /killtimes)");
        say("§8Drag the panel by its top bar with an inventory open.");
        return 1;
    }

    private static void registerCommands() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> {
            dispatcher.register(ClientCommands.literal("killtimes").executes(ctx -> openTimes()));

            // /ds is /duckeslayer, sub-commands and all
            for (String root : new String[]{"duckeslayer", "ds"}) dispatcher.register(ClientCommands.literal(root)
                .executes(ctx -> openSettings())
                .then(ClientCommands.literal("help").executes(ctx -> help()))
                .then(ClientCommands.literal("times").executes(ctx -> openTimes()))
                .then(ClientCommands.literal("timer")
                    .executes(ctx -> toggle("slayerHudEnabled", true, "Slayer timer panel", null))
                    .then(ClientCommands.literal("on").executes(ctx -> toggle("slayerHudEnabled", true, "Slayer timer panel", true)))
                    .then(ClientCommands.literal("off").executes(ctx -> toggle("slayerHudEnabled", true, "Slayer timer panel", false))))
                .then(ClientCommands.literal("line")
                    .executes(ctx -> toggle(BossLine.KEY, BossLine.DEFAULT, "Line to your boss", null))
                    .then(ClientCommands.literal("on").executes(ctx -> toggle(BossLine.KEY, BossLine.DEFAULT, "Line to your boss", true)))
                    .then(ClientCommands.literal("off").executes(ctx -> toggle(BossLine.KEY, BossLine.DEFAULT, "Line to your boss", false))))
                .then(ClientCommands.literal("profit")
                    .executes(ctx -> toggle("slayerProfitEnabled", true, "Slayer profit tracker", null))
                    .then(ClientCommands.literal("on").executes(ctx -> toggle("slayerProfitEnabled", true, "Slayer profit tracker", true)))
                    .then(ClientCommands.literal("off").executes(ctx -> toggle("slayerProfitEnabled", true, "Slayer profit tracker", false)))
                    .then(ClientCommands.literal("session").executes(ctx -> {
                        SlayerProfitTracker.toggleSessionMode();
                        say("Profit tracker shows: §f" + (SlayerProfitTracker.sessionMode() ? "this session" : "all time"));
                        return 1;
                    }))
                    .then(ClientCommands.literal("prices").executes(ctx -> {
                        Minecraft mc = Minecraft.getInstance();
                        if (mc.player != null) mc.player.sendSystemMessage(Component.literal(SlayerProfitTracker.priceDebug()));
                        return 1;
                    }))
                    .then(ClientCommands.literal("reset")
                        .then(ClientCommands.argument("boss", StringArgumentType.word())
                            .suggests((ctx, b) -> {
                                b.suggest("all");
                                for (SlayerBoss boss : SlayerBoss.values()) b.suggest(boss.abbreviated().toLowerCase(java.util.Locale.ROOT));
                                return b.buildFuture();
                            })
                            .executes(ctx -> {
                                String which = StringArgumentType.getString(ctx, "boss");
                                String name = which;
                                for (SlayerBoss boss : SlayerBoss.values()) {
                                    if (boss.abbreviated().equalsIgnoreCase(which)) name = boss.displayName;
                                }
                                int n = SlayerProfitTracker.reset(name);
                                say(n > 0 ? "Profit tracker reset: §f" + name : "§cNothing tracked under §f" + which);
                                return 1;
                            })))));
        });
    }
}
