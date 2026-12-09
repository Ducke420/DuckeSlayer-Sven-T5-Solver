package com.duckeslayer;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;

/**
 * The line in chat that says where the settings are (user request: "add a msg in the chat
 * when they load into the game mentioning how to access the settings either by pressing
 * ESC or typing /ds make it pretty").
 *
 * <p>On Hypixel it comes every time SkyBlock is joined, right under SkyBlock's own
 * welcome (user requests: "make the text display after this", and later: "the msg only
 * displays initially after loading into the game, i have to restart to make it appear
 * again"). That welcome is a block of lines:
 * <pre>
 *   Welcome to Hypixel SkyBlock!
 *   HOLIDAYS! Temporarily earn 30% more skill AND dungeon experience!
 *
 *   Latest update: SkyBlock v0.28 CLICK
 *   Your radio signal is strong!
 *   You are playing on profile: Apple (Co-op)
 *   Profile ID: ...
 * </pre>
 * and the message waits for the last of them. In the lobby, before SkyBlock, and on
 * warps between islands, which have no such welcome, nothing is said. Anywhere that is
 * not Hypixel it comes a few seconds after joining.
 */
public final class Welcome {

    private Welcome() {}

    /** When to speak. No game classes in here, so it is tested on its own. */
    static final class Trigger {
        /** Ticks after joining a server that is not Hypixel. */
        static final int AFTER_JOIN = 60;
        /** Ticks after a closing line of SkyBlock's welcome: time for the next one, if there is one, to arrive first. */
        static final int AFTER_LAST_LINE = 10;
        /** Ticks after "Welcome to Hypixel SkyBlock!" when none of its closing lines ever comes. */
        static final int AFTER_FIRST_LINE = 60;

        private boolean inSkyBlockWelcome;
        private int countdown = -1;

        void onJoin(boolean hypixel) {
            if (inSkyBlockWelcome) return;
            // On Hypixel the first thing joined is a lobby: wait for SkyBlock to say hello.
            countdown = hypixel ? -1 : AFTER_JOIN;
        }

        /** The lines that close SkyBlock's welcome: each one that arrives puts the message off a little longer. */
        private static boolean closingLine(String l) {
            return l.startsWith("Latest update:") || l.startsWith("Your radio signal")
                    || l.startsWith("You are playing on profile:") || l.startsWith("Profile ID:");
        }

        /** A line of chat, colour codes removed. */
        void onChat(String line) {
            if (line == null) return;
            String l = line.trim();
            if (l.startsWith("Welcome to Hypixel SkyBlock")) {
                inSkyBlockWelcome = true;
                countdown = AFTER_FIRST_LINE;
            } else if (inSkyBlockWelcome && closingLine(l)) {
                countdown = AFTER_LAST_LINE;
            }
        }

        /** Once a tick; true on the one tick the message is due. */
        boolean tick() {
            if (countdown < 0) return false;
            if (countdown-- > 0) return false;
            inSkyBlockWelcome = false;          // said: the next welcome gets it again
            return true;
        }
    }

    private static final Trigger trigger = new Trigger();

    static void onJoin() {
        boolean hypixel = false;
        try {
            var server = Minecraft.getInstance().getCurrentServer();
            hypixel = server != null && server.ip != null && server.ip.toLowerCase(java.util.Locale.ROOT).contains("hypixel");
        } catch (Throwable ignored) {}
        trigger.onJoin(hypixel);
    }

    static void onChat(String stripped) {
        trigger.onChat(stripped);
    }

    static void tick(Minecraft mc) {
        if (mc.player == null) return;
        if (trigger.tick()) for (Component line : lines()) mc.player.sendSystemMessage(line);
    }

    private static MutableComponent rule() {
        return Component.literal("                                                  ")
                .withStyle(ChatFormatting.DARK_PURPLE, ChatFormatting.STRIKETHROUGH);
    }

    /** The message, a line each: a rule, the name, the way to the settings, a rule. */
    static Component[] lines() {
        MutableComponent title = Component.literal(" ⚔ ").withStyle(ChatFormatting.LIGHT_PURPLE)
                .append(Component.literal("DuckeSlayer").withStyle(ChatFormatting.LIGHT_PURPLE, ChatFormatting.BOLD))
                .append(Component.literal(" is ready").withStyle(ChatFormatting.GRAY));

        MutableComponent command = Component.literal("/ds").withStyle(s -> s
                .withColor(ChatFormatting.AQUA)
                .withUnderlined(true)
                .withClickEvent(new ClickEvent.RunCommand("/ds"))
                .withHoverEvent(new HoverEvent.ShowText(Component.literal("Click to open the settings").withStyle(ChatFormatting.GRAY))));

        MutableComponent how = Component.literal(" ⚙ ").withStyle(ChatFormatting.DARK_GRAY)
                .append(Component.literal("Settings: ").withStyle(ChatFormatting.GRAY))
                .append(Component.literal("ESC").withStyle(ChatFormatting.WHITE, ChatFormatting.BOLD))
                .append(Component.literal(" » ").withStyle(ChatFormatting.DARK_GRAY))
                .append(Component.literal("DuckeSlayer").withStyle(ChatFormatting.LIGHT_PURPLE))
                .append(Component.literal("  or type  ").withStyle(ChatFormatting.GRAY))
                .append(command);

        return new Component[]{rule(), title, how, rule()};
    }
}
