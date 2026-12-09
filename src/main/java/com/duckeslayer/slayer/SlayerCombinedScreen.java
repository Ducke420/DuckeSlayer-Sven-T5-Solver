package com.duckeslayer.slayer;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * Your own slayer kill times, in two columns: the ten most recent kills of one boss on
 * the left (click the boss or the tier to change it), and the fastest kill of every
 * boss on the right. Everything shown is read from {@link SlayerKillStore}, which lives
 * on this computer; this screen talks to no server.
 */
public class SlayerCombinedScreen extends Screen {

    private SlayerBoss selectedBoss;
    private int selectedTier;

    /**
     * Where this frame drew the "clear" buttons: {boss ordinal, tier, x, y, w, h}. They
     * are only there while Shift is held, so a stray click cannot wipe a best time.
     */
    private final java.util.List<int[]> clearBtnBounds = new java.util.ArrayList<>();

    public SlayerCombinedScreen() {
        super(Component.literal("Slayer Kill Times"));
        SlayerBoss active = SlayerTimer.getCurrentBoss();
        int activeTier = SlayerTimer.getCurrentTier();
        if (active != null && activeTier > 0) {
            this.selectedBoss = active;
            this.selectedTier = activeTier;
        } else {
            this.selectedBoss = SlayerBoss.SVEN_PACKMASTER;
            this.selectedTier = 4;
        }
    }

    @Override
    protected void extractBlurredBackground(GuiGraphicsExtractor g) { /* no-op */ }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        g.fill(0, 0, this.width, this.height, 0xC0101018);
        super.extractRenderState(g, mouseX, mouseY, delta);

        // Wipe per-row clear-button bounds from the previous frame. The two
        // drawFastestColumn helper sections re-populate this list for every
        // visible row during this frame's render, so mouseClicked can hit-test
        // against the current layout.
        clearBtnBounds.clear();

        int cx = width / 2;
        int top = 18;

        Component title = Component.literal("Slayer Kill Times")
                .withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD);
        g.text(font, title, cx - font.width(title) / 2, top, 0xFFFFFFFF);

        int filterY = top + FILTER_DY;
        drawFilters(g, cx, filterY, mouseX, mouseY);

        int contentTop = filterY + 22;
        drawPersonalView(g, contentTop, mouseX, mouseY);

        Component esc = Component.literal(shiftHeld()
                        ? "Click a red ✕ to clear that boss and tier's times  •  ESC to close"
                        : "Click boss/tier to cycle  •  Hold Shift to clear times  •  ESC to close")
                .withStyle(ChatFormatting.DARK_GRAY);
        g.text(font, esc, cx - font.width(esc) / 2, height - 18, 0xFFFFFFFF);
    }

    /** The tier selector sits this far under the title. */
    private static final int FILTER_DY = 20;

    private static boolean shiftHeld() {
        try {
            long win = org.lwjgl.glfw.GLFW.glfwGetCurrentContext();
            return win != 0 && (org.lwjgl.glfw.GLFW.glfwGetKey(win, org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT_SHIFT) == org.lwjgl.glfw.GLFW.GLFW_PRESS
                    || org.lwjgl.glfw.GLFW.glfwGetKey(win, org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT_SHIFT) == org.lwjgl.glfw.GLFW.GLFW_PRESS);
        } catch (Throwable t) { return false; }
    }

    // ─── Filters ───

    private void drawFilters(GuiGraphicsExtractor g, int cx, int y, int mouseX, int mouseY) {
        String tierLabel = "◀ Tier " + romanTier(selectedTier) + " ▶";
        int tierW = font.width(tierLabel);
        int tierX = cx - tierW / 2;
        boolean tierHover = isOver(mouseX, mouseY, tierX, y, tierW, 10);
        Component tierComp = Component.literal(tierLabel)
                .withStyle(tierHover ? ChatFormatting.YELLOW : ChatFormatting.WHITE);
        g.text(font, tierComp, tierX, y, 0xFFFFFFFF);
    }

    // ─── Personal view ───

    private void drawPersonalView(GuiGraphicsExtractor g, int contentTop, int mouseX, int mouseY) {
        int cx = width / 2;
        int columnGap = 20;
        int columnWidth = Math.min(280, (width - columnGap - 40) / 2);
        int leftX = cx - columnGap / 2 - columnWidth;
        int rightX = cx + columnGap / 2;
        g.fill(cx, contentTop, cx + 1, height - 30, 0x40FFFFFF);
        drawRecentColumn(g, leftX, contentTop, columnWidth, mouseX, mouseY);
        drawFastestColumn(g, rightX, contentTop, columnWidth, mouseX, mouseY);
    }

    private void drawRecentColumn(GuiGraphicsExtractor g, int x, int y, int w, int mouseX, int mouseY) {
        Component heading = Component.literal("Recent")
                .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD);
        g.text(font, heading, x + (w - font.width(heading)) / 2, y, 0xFFFFFFFF);
        y += 14;

        String bossLabel = "◀ " + selectedBoss.displayName + " ▶";
        int bossW = font.width(bossLabel);
        int bossX = x + (w - bossW) / 2;
        boolean bossHover = isOver(mouseX, mouseY, bossX, y, bossW, 10);
        Component bossComp = Component.literal(bossLabel)
                .withStyle(bossHover ? ChatFormatting.YELLOW : ChatFormatting.WHITE);
        g.text(font, bossComp, bossX, y, 0xFFFFFFFF);
        y += 16;

        int killCount = SlayerKillStore.getKillCount(selectedBoss, selectedTier);
        Component count = Component.literal(killCount + " kill" + (killCount == 1 ? "" : "s") + " recorded")
                .withStyle(ChatFormatting.DARK_GRAY);
        g.text(font, count, x + (w - font.width(count)) / 2, y, 0xFFFFFFFF);
        y += 14;

        List<SlayerKillStore.KillRecord> recent = SlayerKillStore.getRecent(selectedBoss, selectedTier, 10);
        if (recent.isEmpty()) {
            Component empty = Component.literal("No kills recorded yet")
                    .withStyle(ChatFormatting.DARK_GRAY);
            g.text(font, empty, x + (w - font.width(empty)) / 2, y + 8, 0xFFFFFFFF);
            return;
        }

        int colNumX = x + 6, colTimeX = x + 36, colWhenX = x + 120;
        g.text(font, Component.literal("#").withStyle(ChatFormatting.GRAY), colNumX, y, 0xFFFFFFFF);
        g.text(font, Component.literal("Time").withStyle(ChatFormatting.GRAY), colTimeX, y, 0xFFFFFFFF);
        g.text(font, Component.literal("When").withStyle(ChatFormatting.GRAY), colWhenX, y, 0xFFFFFFFF);
        y += 12;

        long fastest = Long.MAX_VALUE;
        for (var r : recent) fastest = Math.min(fastest, r.durationMs());

        for (int i = 0; i < recent.size(); i++) {
            SlayerKillStore.KillRecord r = recent.get(i);
            ChatFormatting timeColor = r.durationMs() == fastest ? ChatFormatting.GREEN
                    : r.durationMs() <= fastest * 1.2 ? ChatFormatting.AQUA
                    : ChatFormatting.WHITE;
            g.text(font, Component.literal(String.valueOf(i + 1))
                    .withStyle(ChatFormatting.DARK_GRAY), colNumX, y, 0xFFFFFFFF);
            g.text(font, Component.literal(SlayerKillStore.formatDuration(r.durationMs()))
                    .withStyle(timeColor), colTimeX, y, 0xFFFFFFFF);
            g.text(font, Component.literal(SlayerKillStore.formatTimeAgo(r.killedAtEpochMs()))
                    .withStyle(ChatFormatting.DARK_GRAY), colWhenX, y, 0xFFFFFFFF);
            y += 12;
        }
    }

    // The Fastest tables: the name column is as wide as the longest boss name, and the other
    // columns follow it. (They were at fixed places first, and "Tarantula Broodfather" and
    // "Riftstalker Bloodfiend" ran into the Tier column: user report.)
    private static final int COL_GAP = 8, TIER_COL_W = 24, TIME_COL_W = 64, KILLS_COL_W = 36;

    /** Width of everything right of the name column in the widest table, clear button included. */
    static final int REST_W = COL_GAP + TIER_COL_W + TIME_COL_W + KILLS_COL_W + 12;

    /** Whether a table with a name column this wide fits a column of the screen this wide. */
    static boolean fits(int nameWidth, int columnWidth) {
        return 6 + nameWidth + REST_W <= columnWidth;
    }

    private static String bossName(SlayerBoss boss, boolean shortNames) {
        return shortNames ? boss.abbreviated() : boss.displayName;
    }

    private int nameColumnWidth(boolean shortNames) {
        int widest = font.width("Boss");
        for (SlayerBoss b : SlayerBoss.values()) widest = Math.max(widest, font.width(bossName(b, shortNames)));
        return widest;
    }

    /** On a narrow window the full names leave no room for the numbers; the short ones (Rev, Tara, Sven...) are used then. */
    private boolean longNamesFit(int columnWidth) {
        return fits(nameColumnWidth(false), columnWidth);
    }

    private void drawFastestColumn(GuiGraphicsExtractor g, int x, int y, int w, int mouseX, int mouseY) {
        Component heading = Component.literal("Fastest (All Bosses)")
                .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD);
        g.text(font, heading, x + (w - font.width(heading)) / 2, y, 0xFFFFFFFF);
        y += 14;

        Component sub = Component.literal("Tier " + romanTier(selectedTier))
                .withStyle(ChatFormatting.GRAY);
        g.text(font, sub, x + (w - font.width(sub)) / 2, y, 0xFFFFFFFF);
        y += 14;

        boolean shortNames = !longNamesFit(w);
        int nameW = nameColumnWidth(shortNames);
        int colNameX = x + 6, colTimeX = colNameX + nameW + COL_GAP, colKillsX = colTimeX + TIME_COL_W;
        g.text(font, Component.literal("Boss").withStyle(ChatFormatting.GRAY), colNameX, y, 0xFFFFFFFF);
        g.text(font, Component.literal("Best").withStyle(ChatFormatting.GRAY), colTimeX, y, 0xFFFFFFFF);
        g.text(font, Component.literal("Kills").withStyle(ChatFormatting.GRAY), colKillsX, y, 0xFFFFFFFF);
        y += 12;

        for (SlayerBoss boss : SlayerBoss.values()) {
            boolean tierValid = selectedTier <= boss.maxTier();
            boolean isSelected = boss == selectedBoss;
            if (isSelected) g.fill(x + 2, y - 1, x + w - 2, y + 10, 0x302060A0);

            ChatFormatting nameColor = !tierValid ? ChatFormatting.DARK_GRAY
                    : isSelected ? ChatFormatting.AQUA : ChatFormatting.WHITE;
            g.text(font, Component.literal(bossName(boss, shortNames)).withStyle(nameColor),
                    colNameX, y, 0xFFFFFFFF);

            if (!tierValid) {
                g.text(font, Component.literal("—").withStyle(ChatFormatting.DARK_GRAY),
                        colTimeX, y, 0xFFFFFFFF);
                g.text(font, Component.literal("—").withStyle(ChatFormatting.DARK_GRAY),
                        colKillsX, y, 0xFFFFFFFF);
            } else {
                SlayerKillStore.KillRecord fastest = SlayerKillStore.getFastest(boss, selectedTier);
                int killCount = SlayerKillStore.getKillCount(boss, selectedTier);
                if (fastest == null) {
                    g.text(font, Component.literal("—").withStyle(ChatFormatting.DARK_GRAY),
                            colTimeX, y, 0xFFFFFFFF);
                    g.text(font, Component.literal("0").withStyle(ChatFormatting.DARK_GRAY),
                            colKillsX, y, 0xFFFFFFFF);
                } else {
                    g.text(font, Component.literal(SlayerKillStore.formatDuration(fastest.durationMs()))
                                    .withStyle(ChatFormatting.GREEN), colTimeX, y, 0xFFFFFFFF);
                    g.text(font, Component.literal(String.valueOf(killCount))
                                    .withStyle(ChatFormatting.GRAY), colKillsX, y, 0xFFFFFFFF);

                    // While Shift is held: a small red ✕ that wipes this boss and tier's times.
                    if (shiftHeld()) {
                        int btnX = colKillsX + KILLS_COL_W;
                        int btnY = y - 1;
                        int btnW = 10;
                        int btnH = 10;
                        g.fill(btnX, btnY, btnX + btnW, btnY + btnH, 0xFF602020);
                        g.text(font, Component.literal("✕").withStyle(ChatFormatting.RED),
                                btnX + 2, btnY + 1, 0xFFFFFFFF);
                        clearBtnBounds.add(new int[]{boss.ordinal(), selectedTier, btnX, btnY, btnW, btnH});
                    }
                }
            }
            y += 12;
        }

        // ─── Fastest (Max Tier per boss) ──────────────────────────────────
        // A second list under the tier-specific one: for each boss, show the best
        // time at the highest tier the player has ever killed. Separate from the
        // above because the user cares about "what's the hardest fight I've won?",
        // independent of whichever tier is currently selected above.
        y += 10; // spacer
        Component mtHeading = Component.literal("Fastest (Max Tier)")
                .withStyle(ChatFormatting.LIGHT_PURPLE, ChatFormatting.BOLD);
        g.text(font, mtHeading, x + (w - font.width(mtHeading)) / 2, y, 0xFFFFFFFF);
        y += 14;

        int mtNameX = x + 6, mtTierX = mtNameX + nameW + COL_GAP, mtTimeX = mtTierX + TIER_COL_W, mtKillsX = mtTimeX + TIME_COL_W;
        g.text(font, Component.literal("Boss").withStyle(ChatFormatting.GRAY), mtNameX, y, 0xFFFFFFFF);
        g.text(font, Component.literal("Tier").withStyle(ChatFormatting.GRAY), mtTierX, y, 0xFFFFFFFF);
        g.text(font, Component.literal("Best").withStyle(ChatFormatting.GRAY), mtTimeX, y, 0xFFFFFFFF);
        g.text(font, Component.literal("Kills").withStyle(ChatFormatting.GRAY), mtKillsX, y, 0xFFFFFFFF);
        y += 12;

        for (SlayerBoss boss : SlayerBoss.values()) {
            int maxTier = SlayerKillStore.getHighestKilledTier(boss);
            if (maxTier == 0) {
                // No kills recorded at any tier — dim out the whole row.
                g.text(font, Component.literal(bossName(boss, shortNames))
                                .withStyle(ChatFormatting.DARK_GRAY),
                        mtNameX, y, 0xFFFFFFFF);
                g.text(font, Component.literal("—")
                                .withStyle(ChatFormatting.DARK_GRAY),
                        mtTierX, y, 0xFFFFFFFF);
                g.text(font, Component.literal("—")
                                .withStyle(ChatFormatting.DARK_GRAY),
                        mtTimeX, y, 0xFFFFFFFF);
                g.text(font, Component.literal("0")
                                .withStyle(ChatFormatting.DARK_GRAY),
                        mtKillsX, y, 0xFFFFFFFF);
            } else {
                SlayerKillStore.KillRecord fastest = SlayerKillStore.getFastest(boss, maxTier);
                int killCount = SlayerKillStore.getKillCount(boss, maxTier);
                // Gold on max-tier-V rows to make capstone kills pop visually.
                ChatFormatting nameColor = maxTier == boss.maxTier()
                        ? ChatFormatting.GOLD : ChatFormatting.WHITE;
                g.text(font, Component.literal(bossName(boss, shortNames)).withStyle(nameColor),
                        mtNameX, y, 0xFFFFFFFF);
                g.text(font, Component.literal(romanTier(maxTier))
                                .withStyle(nameColor),
                        mtTierX, y, 0xFFFFFFFF);
                g.text(font, Component.literal(fastest != null
                                ? SlayerKillStore.formatDuration(fastest.durationMs())
                                : "—").withStyle(ChatFormatting.GREEN),
                        mtTimeX, y, 0xFFFFFFFF);
                g.text(font, Component.literal(String.valueOf(killCount))
                                .withStyle(ChatFormatting.GRAY),
                        mtKillsX, y, 0xFFFFFFFF);

                if (shiftHeld()) {
                    int btnX = mtKillsX + KILLS_COL_W;
                    int btnY = y - 1;
                    int btnW = 10;
                    int btnH = 10;
                    g.fill(btnX, btnY, btnX + btnW, btnY + btnH, 0xFF602020);
                    g.text(font, Component.literal("✕").withStyle(ChatFormatting.RED),
                            btnX + 2, btnY + 1, 0xFFFFFFFF);
                    clearBtnBounds.add(new int[]{boss.ordinal(), maxTier, btnX, btnY, btnW, btnH});
                }
            }
            y += 12;
        }
    }

    // ─── Input ───

    @Override
    public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent event, boolean doubleClick) {
        double mouseX = event.x();
        double mouseY = event.y();
        int cx = width / 2;

        // The clear buttons first: they sit on the rows.
        for (int[] b : clearBtnBounds) {
            if (mouseX >= b[2] && mouseX < b[2] + b[4]
                    && mouseY >= b[3] && mouseY < b[3] + b[5]) {
                SlayerBoss targetBoss = SlayerBoss.values()[b[0]];
                int targetTier = b[1];
                int removed = SlayerKillStore.clearLocalPB(targetBoss, targetTier);
                System.out.println("[DuckeSlayer] cleared " + removed
                        + " kill times for " + targetBoss.displayWithTier(targetTier));
                return true;
            }
        }

        long win = org.lwjgl.glfw.GLFW.glfwGetCurrentContext();
        boolean rightClick = win != 0 && org.lwjgl.glfw.GLFW.glfwGetMouseButton(
                win, org.lwjgl.glfw.GLFW.GLFW_MOUSE_BUTTON_RIGHT) == org.lwjgl.glfw.GLFW.GLFW_PRESS;
        int direction = rightClick ? -1 : 1;

        int filterY = 18 + FILTER_DY;
        String tierLabel = "◀ Tier " + romanTier(selectedTier) + " ▶";
        int tierW = font.width(tierLabel);
        int tierX = cx - tierW / 2;
        if (isOver((int) mouseX, (int) mouseY, tierX, filterY, tierW, 10)) {
            cycleTier(direction);
            return true;
        }
        int contentTop = filterY + 22;
        int columnGap = 20;
        int columnWidth = Math.min(280, (width - columnGap - 40) / 2);
        int leftX = cx - columnGap / 2 - columnWidth;
        String bossLabel = "◀ " + selectedBoss.displayName + " ▶";
        int bossW = font.width(bossLabel);
        int bossX = leftX + (columnWidth - bossW) / 2;
        int bossY = contentTop + 14;
        if (isOver((int) mouseX, (int) mouseY, bossX, bossY, bossW, 10)) {
            cycleBoss(direction);
            return true;
        }

        return super.mouseClicked(event, doubleClick);
    }

    private void cycleBoss(int direction) {
        SlayerBoss[] all = SlayerBoss.values();
        int idx = selectedBoss.ordinal();
        idx = (idx + direction + all.length) % all.length;
        selectedBoss = all[idx];
        if (selectedTier > selectedBoss.maxTier()) selectedTier = selectedBoss.maxTier();
    }

    private void cycleTier(int direction) {
        int max = 5;
        selectedTier = ((selectedTier - 1 + direction + max) % max) + 1;
    }

    private static String romanTier(int tier) {
        return switch (tier) {
            case 1 -> "I"; case 2 -> "II"; case 3 -> "III"; case 4 -> "IV"; case 5 -> "V";
            default -> "?";
        };
    }

    private static boolean isOver(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }
}
