package com.duckeslayer.slayer;

import com.duckeslayer.config.DuckeAddonsConfig;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/**
 * Slayer Kill-Time HUD widget.
 *
 * <p>Rendered in two contexts:
 * <ol>
 *   <li><b>Regular HUD</b> (no screen open): text-only panel, positioned via config
 *       {@code slayerHudX}/{@code slayerHudY}.</li>
 *   <li><b>Inventory overlay</b> (any container screen open): same panel plus two
 *       clickable buttons [Recent] and [Fastest] that open the respective screens.
 *       Matches the pattern used by the Rat Buff Timer — the panel is click-to-drag
 *       from the header bar, and the positions are persisted back to config.</li>
 * </ol>
 *
 * <p>Shows the current boss's live elapsed time when a quest is active, or the last-fought
 * boss's best time when idle. If the player has never fought a slayer, shows a placeholder.
 */
public final class SlayerHud {

    private SlayerHud() {}

    // Panel geometry
    public static final int PANEL_WIDTH = 150;
    /**
     * Maximum panel height — the worst-case content layout (boss alive
     * with all kill-record rows + non-maxed XP block + Gummy Bear line +
     * inventory button). Acts as the upper bound for the HudPositionEditor's
     * drag region. The actual per-frame rendered height comes from
     * {@link #lastRenderedHeight}, which dynamically shrinks to fit
     * whatever content the current state produces — so an idle panel with
     * just a few XP rows doesn't have a giant empty void below the last
     * line of text.
     */
    public static final int PANEL_HEIGHT = 165;
    /**
     * Height the panel actually drew at on the most recent frame. Updated
     * at the end of {@link #extractRenderState(GuiGraphicsExtractor, boolean)}. Read by
     * {@link #getRenderedHeight()} so external hit-tests (HudPositionEditor,
     * mouse drag handlers in this class) line up with what's on screen
     * rather than the static maximum.
     */
    private static int lastRenderedHeight = PANEL_HEIGHT;
    private static final int HEADER_HEIGHT = 12;

    /**
     * Returns the height the panel rendered at on the most recent frame.
     * Use this for any hit-test or drag-bounds computation that needs to
     * match the visible panel; for the upper-bound layout-reservation
     * use {@link #PANEL_HEIGHT}.
     */
    public static int getRenderedHeight() { return lastRenderedHeight; }

    // In-inventory drag state — mirrors BuffTimerManager's pattern
    private static boolean dragging = false;
    private static int dragOffX = 0, dragOffY = 0;
    private static boolean mouseWasDown = false;

    // Cached button bounds so the click handler in DuckeAddonsClient can test them
    private static int recentBtnX = 0, recentBtnY = 0, recentBtnW = 0, recentBtnH = 0;
    private static int fastestBtnX = 0, fastestBtnY = 0, fastestBtnW = 0, fastestBtnH = 0;

    // Config helpers
    public static boolean isEnabled() { return DuckeAddonsConfig.getBoolean("slayerHudEnabled", true); }
    // ─── Where the panel is ──────────────────────────────────────────
    // The whole panel stays on the screen (user report: dragged to the right edge, most of
    // it was past it). The stored position is where the player put it; what is drawn is
    // that position pulled back so that the panel's far edge is still on the screen. A
    // panel that grows (a longer line, a row more) or a window that shrinks therefore
    // moves it inward, and it goes back out to where it was put once there is room again.

    /** A panel edge kept on the screen: {@code pos} for a panel {@code size} long on a screen {@code screen} long. */
    static int keepOnScreen(int pos, int size, int screen) {
        return Math.max(0, Math.min(pos, screen - size));
    }

    private static int rawX() { return DuckeAddonsConfig.getInt("slayerHudX", 5); }
    private static int rawY() { return DuckeAddonsConfig.getInt("slayerHudY", 180); }

    private static int screenW() {
        try { return Minecraft.getInstance().getWindow().getGuiScaledWidth(); } catch (Throwable t) { return Integer.MAX_VALUE / 2; }
    }

    private static int screenH() {
        try { return Minecraft.getInstance().getWindow().getGuiScaledHeight(); } catch (Throwable t) { return Integer.MAX_VALUE / 2; }
    }

    /** Where the panel's left edge is, for the size it last drew at. */
    public static int getX() { return keepOnScreen(rawX(), curWidth, screenW()); }
    /** Where the panel's top edge is, for the size it last drew at. */
    public static int getY() { return keepOnScreen(rawY(), lastRenderedHeight, screenH()); }

    private static void setPos(int x, int y) {
        // what is stored is on the screen too, so a drag past an edge does not have to be dragged all the way back
        DuckeAddonsConfig.setInt("slayerHudX", keepOnScreen(x, curWidth, screenW()));
        DuckeAddonsConfig.setInt("slayerHudY", keepOnScreen(y, lastRenderedHeight, screenH()));
    }

    /** Moves the panel (the profit editor calls this while it is shown as the Profit tab). */
    public static void moveTo(int x, int y) { setPos(x, y); }

    // ─── Tabs (user request: "add a tab into the Slayer timer and display the profit
    // tracker in there to save space") ─────────────────────────────────────────────
    // The panel has two tabs, Timer and Profit. The tab strip is drawn, and can be clicked,
    // only while an inventory is open; the choice is kept and decides what the on-screen
    // panel shows too. On the Profit tab the panel is the profit tracker: the editable one
    // in your own inventory, the read-only one elsewhere. While this is on, the profit
    // tracker has no separate HUD panel of its own.
    //
    // Split (user request: "split the tabs for slayer timer and profit tracker to be able to
    // see both"): a small button at the top right of the timer, there while an inventory is
    // open, takes the profit tracker out of the tabs and gives it a panel of its own next to
    // the timer; the same button puts it back. It is the full DuckeAddons' "Profit Tab in
    // Slayer Timer" switch (slayerProfitInTimer) and the separate panel is its Slayer Profit
    // Tracker HUD element, kept at the same place (sbaX_/sbaY_slayerProfitHud). The button
    // is the only place this mod has that switch: it has no row in the settings screen.

    public static final int TAB_TIMER = 0, TAB_PROFIT = 1;
    // Tabs are 13 tall with the label 2px from their top, so it clears the panel's own header
    // text underneath by 3px (at 11 it grazed it: user report).
    private static final int PROFIT_WIDTH = 200, TAB_W = 44, TAB_H = 13;

    /**
     * The accent line goes on the side facing the middle of the screen (user request): a
     * panel on the left half has it on its right edge, a panel on the right half on its left.
     */
    static boolean stripeOnRight(int x, int w, int screenW) {
        return x + w / 2 < screenW / 2;
    }

    public static boolean stripeOnRight(int x, int w) {
        try {
            return stripeOnRight(x, w, Minecraft.getInstance().getWindow().getGuiScaledWidth());
        } catch (Throwable t) { return false; }
    }

    /** True when the profit tracker lives inside this panel as a tab. */
    public static boolean profitInTimer() {
        return isEnabled() && DuckeAddonsConfig.getBoolean(SPLIT_KEY, true)
                && com.duckeslayer.profit.SlayerProfitTracker.enabled();
    }

    // ─── Split: the profit tracker in a panel of its own ─────────────

    /** True means "a tab of the timer"; false is split. */
    private static final String SPLIT_KEY = "slayerProfitInTimer";
    private static final String PROFIT_X = "sbaX_slayerProfitHud", PROFIT_Y = "sbaY_slayerProfitHud";
    private static final int UNSET = Integer.MIN_VALUE;
    /** The split button, in the timer's header: where it was drawn last frame (width 0: not drawn). */
    private static final int SPLIT_BTN_W = 11, SPLIT_BTN_H = 9;
    private static int splitBtnX = 0, splitBtnY = 0, splitBtnW = 0;

    /** True while the profit tracker has its own panel beside the timer. */
    public static boolean split() {
        return com.duckeslayer.profit.SlayerProfitTracker.enabled() && !DuckeAddonsConfig.getBoolean(SPLIT_KEY, true);
    }

    public static void setSplit(boolean split) {
        DuckeAddonsConfig.setBoolean(SPLIT_KEY, !split);
    }

    /**
     * Where a panel goes that has never been placed and should sit beside another: to its
     * right when all of it fits there, else to its left, else wherever is nearest on screen.
     */
    static int besideX(int otherX, int otherW, int w, int screenW) {
        int right = otherX + otherW + 4;
        if (right + w <= screenW) return right;
        int left = otherX - 4 - w;
        if (left >= 0) return left;
        return keepOnScreen(right, w, screenW);
    }

    /**
     * Top-left corner of the profit tracker's own panel, all of it on the screen: where the
     * player dragged it, or beside the timer for as long as they never have.
     */
    public static int[] profitPos(int panelHeight) {
        int x = DuckeAddonsConfig.getInt(PROFIT_X, UNSET), y = DuckeAddonsConfig.getInt(PROFIT_Y, UNSET);
        if (x == UNSET || y == UNSET) {
            x = isEnabled() ? besideX(getX(), curWidth, PROFIT_WIDTH, screenW()) : 6;
            y = isEnabled() ? getY() : 40;
        }
        return new int[]{keepOnScreen(x, PROFIT_WIDTH, screenW()), keepOnScreen(y, panelHeight, screenH())};
    }

    public static int[] profitPos() { return profitPos(profitPanelH > 0 ? profitPanelH : 96); }

    /** Moves the profit tracker's own panel (its editor calls this while it is dragged). */
    public static void moveProfitTo(int x, int y) {
        DuckeAddonsConfig.setInt(PROFIT_X, keepOnScreen(x, PROFIT_WIDTH, screenW()));
        DuckeAddonsConfig.setInt(PROFIT_Y, keepOnScreen(y, profitPanelH > 0 ? profitPanelH : 96, screenH()));
    }

    /** The profit tracker's own panel as it shows on screen and over chests: the read-only one. */
    private static void drawSplitProfit(GuiGraphicsExtractor g, Font font) {
        if (!split()) return;
        int[] p = profitPos();
        int h = com.duckeslayer.profit.SlayerProfitTracker.renderPanel(
                g, font, p[0], p[1], PROFIT_WIDTH, false, stripeOnRight(p[0], PROFIT_WIDTH));
        if (h > 0) profitPanelH = h;
    }

    /**
     * The split button: one window with a line down its middle, the usual sign for a split
     * view. (It was two separate panes first, which read as a pause button: user report.)
     * Grey while the tracker is a tab, gold while it is split.
     */
    private static void drawSplitButton(GuiGraphicsExtractor g, Font font, int bx, int by, int mx, int my) {
        boolean on = split();
        boolean hov = mx >= bx - 1 && mx <= bx + SPLIT_BTN_W && my >= by - 1 && my <= by + SPLIT_BTN_H;
        int c = on ? 0xFFFFAA00 : hov ? 0xFFFFFFFF : 0xFFAAAAAA;
        if (hov) g.fill(bx - 1, by - 1, bx + SPLIT_BTN_W + 1, by + SPLIT_BTN_H + 1, 0x60FFFFFF);
        int w = SPLIT_BTN_W, h = SPLIT_BTN_H;
        g.fill(bx, by, bx + w, by + 2, c);                      // the window's top bar
        g.fill(bx, by + h - 1, bx + w, by + h, c);              // its bottom,
        g.fill(bx, by, bx + 1, by + h, c);                      // left
        g.fill(bx + w - 1, by, bx + w, by + h, c);              // and right edges
        g.fill(bx + w / 2, by, bx + w / 2 + 1, by + h, c);      // and the line that splits it in two
        splitBtnX = bx; splitBtnY = by; splitBtnW = SPLIT_BTN_W;
        splitTip = hov ? (on ? "Unsplit" : "Split") : null;
    }

    /** The label of the split button while the mouse is on it; drawn by {@link #drawSplitTip}. */
    private static String splitTip = null;

    /** Where the label's top goes: above whatever is topmost of the panel and its tab strip, or under the button when that is off the screen. */
    static int splitTipY(int buttonY, int panelY, boolean tabsAbove, int tabStripY) {
        int top = tabsAbove ? Math.min(panelY, tabStripY) : panelY;
        int y = top - 13;
        return y >= 0 ? y : buttonY + SPLIT_BTN_H + 3;
    }

    /**
     * Draws the split button's label. Called after the tab strip, so the tabs cannot lie
     * over it (user report: they did, and the label could not be read).
     */
    private static void drawSplitTip(GuiGraphicsExtractor g, Font font) {
        String tip = splitTip;
        splitTip = null;
        if (tip == null || splitBtnW == 0) return;
        int tw = font.width(tip) + 6;
        int tx = keepOnScreen(splitBtnX + SPLIT_BTN_W - tw, tw, screenW());
        int ty = splitTipY(splitBtnY, shownY, tabsShown && tabY < shownY, tabY);
        g.fill(tx, ty, tx + tw, ty + 12, 0xF0101018);
        g.fill(tx, ty + 11, tx + tw, ty + 12, split() ? 0xFFFFAA00 : 0xFFAAAAAA);
        g.text(font, tip, tx + 3, ty + 2, 0xFFFFFFFF, true);
    }

    private static boolean overSplitButton(int mx, int my) {
        return splitBtnW > 0 && mx >= splitBtnX - 1 && mx <= splitBtnX + splitBtnW
                && my >= splitBtnY - 1 && my <= splitBtnY + SPLIT_BTN_H;
    }

    public static int tab() {
        return profitInTimer() && DuckeAddonsConfig.getInt("slayerHudTab", TAB_TIMER) == TAB_PROFIT ? TAB_PROFIT : TAB_TIMER;
    }

    public static boolean profitTabShown() { return tab() == TAB_PROFIT; }

    /** Width the panel drew at last frame: the timer grows to fit its longest line. */
    private static int curWidth = PANEL_WIDTH;
    /** Height the profit tracker drew at, the last time it stood in this panel's place on screen. */
    private static int profitPanelH = 0;
    private static int measuredW = 0;
    /** Where whatever stands for the panel was drawn last frame, for the tab strip. */
    private static int shownX = 0, shownY = 0;
    private static int tabX = 0, tabY = 0;
    private static boolean tabsShown = false;

    private static void note(Font font, String s) {
        if (s != null) measuredW = Math.max(measuredW, Math.min(230, font.width(s)));
    }

    /** Panel width for the widest noted line, never under the standard width. */
    static int widthFor(int widestLine) { return Math.max(PANEL_WIDTH, widestLine + 10); }

    /** Which tab a strip at (stripX, stripY) has under the mouse; -1 for none. */
    static int tabAt(int stripX, int stripY, int mx, int my) {
        if (my < stripY || my >= stripY + TAB_H || mx < stripX) return -1;
        int i = (mx - stripX) / (TAB_W + 1);
        return i < 2 && mx < stripX + i * (TAB_W + 1) + TAB_W ? i : -1;
    }

    /** The strip sits on top of the panel, or under it when the panel touches the top of the screen. */
    static int tabStripY(int panelY, int panelHeight) {
        return panelY >= TAB_H ? panelY - TAB_H : panelY + panelHeight;
    }

    private static void drawTabs(GuiGraphicsExtractor g, Font font, int mx, int my) {
        tabsShown = false;
        if (!profitInTimer()) return;
        boolean above = shownY >= TAB_H;
        tabX = shownX;
        tabY = tabStripY(shownY, lastRenderedHeight);
        tabsShown = true;
        String[] names = {"Timer", "Profit"};
        int cur = tab();
        for (int i = 0; i < 2; i++) {
            int tx = tabX + i * (TAB_W + 1);
            boolean hover = tabAt(tabX, tabY, mx, my) == i;
            g.fill(tx, tabY, tx + TAB_W, tabY + TAB_H, i == cur ? 0xD0202030 : hover ? 0xD0181826 : 0xB0101018);
            if (i == cur) {
                int ly = above ? tabY : tabY + TAB_H - 1;
                g.fill(tx, ly, tx + TAB_W, ly + 1, 0xFFFFAA00);
            }
            String label = (i == cur ? "\u00A7e" : hover ? "\u00A7f" : "\u00A77") + names[i];
            g.text(font, label, tx + (TAB_W - font.width(label)) / 2, tabY + (above ? 2 : 3), 0xFFFFFFFF, true);
        }
    }

    /** True while the editable profit tracker is what stands in this panel's place. */
    private static boolean editorStandsIn(Minecraft mc) {
        return profitTabShown()
                && mc.gui.screen() instanceof net.minecraft.client.gui.screens.inventory.InventoryScreen
                && com.duckeslayer.profit.SlayerProfitInventoryUi.enabled();
    }

    /**
     * Returns true only when there's something slayer-related actively happening —
     * a live boss fight, a pre-spawn grind, OR the just-after-kill grace window that
     * keeps the HUD visible for a few seconds so it doesn't blink out between states.
     */
    /** Public mirror of this HUD's visibility window — boss alive,
     *  pre-spawn, or post-kill grace, minus dungeon areas. Other
     *  slayer HUDs (RNG meter, profit tracker) share this so the whole
     *  suite hides on the same clock as the timer (user request). */
    public static boolean sessionVisible() {
        return hasActiveSlayerSession();
    }

    // ─── Where the slayer panels may show ────────────────────────────
    // A quest stays active wherever you go, so the panels used to follow you to the island,
    // the Garden and anywhere else. User: "never in garden, never in my island, just have it
    // scan and remember places where I've spawned the boss". So:
    //   - the Private Island, Garden, Dungeon Hub and Catacombs never show them;
    //   - every island a boss of yours spawns on is remembered (config slayerSpawnAreas);
    //   - once at least one is remembered, the panels show on remembered islands only.
    // Until the first boss spawns nothing is known, so nothing but the never-list hides them.

    private static final String AREAS_KEY = "slayerSpawnAreas";
    private static java.util.Set<String> spawnAreas = null;

    private static synchronized java.util.Set<String> spawnAreas() {
        if (spawnAreas == null) spawnAreas = parseAreas(DuckeAddonsConfig.getString(AREAS_KEY, ""));
        return spawnAreas;
    }

    /** "HUB,THE_PARK" -> the set; blanks and unknown names dropped. */
    static java.util.Set<String> parseAreas(String stored) {
        java.util.Set<String> out = new java.util.LinkedHashSet<>();
        if (stored == null) return out;
        for (String part : stored.split(",")) {
            String name = part.trim();
            if (name.isEmpty()) continue;
            try {
                com.duckeslayer.area.WaypointArea a = com.duckeslayer.area.WaypointArea.valueOf(name);
                if (!neverArea(a) && a != com.duckeslayer.area.WaypointArea.UNKNOWN) out.add(a.name());
            } catch (IllegalArgumentException ignored) {}
        }
        return out;
    }

    /** Places no slayer boss is fought: the panels never show there and nothing is learned there. */
    static boolean neverArea(com.duckeslayer.area.WaypointArea area) {
        return area == com.duckeslayer.area.WaypointArea.PRIVATE_ISLAND
                || area == com.duckeslayer.area.WaypointArea.GARDEN
                || area == com.duckeslayer.area.WaypointArea.DUNGEON_HUB
                || area == com.duckeslayer.area.WaypointArea.CATACOMBS;
    }

    /** The rule itself: {@code learned} is the set of islands a boss has spawned on. */
    static boolean areaAllowed(com.duckeslayer.area.WaypointArea area, java.util.Set<String> learned) {
        if (neverArea(area)) return false;
        // not known where we are (between servers): do not hide on a guess
        if (area == null || area == com.duckeslayer.area.WaypointArea.UNKNOWN) return true;
        return learned.isEmpty() || learned.contains(area.name());
    }

    /** A boss of the player's is alive here: remember the island. True when it was new. */
    static boolean learn(com.duckeslayer.area.WaypointArea area, java.util.Set<String> learned) {
        if (area == null || neverArea(area) || area == com.duckeslayer.area.WaypointArea.UNKNOWN
                || area == com.duckeslayer.area.WaypointArea.VANILLA) return false;
        return learned.add(area.name());
    }

    private static void rememberSpawnArea() {
        try {
            if (!SlayerTimer.isBossAlive()) return;
            com.duckeslayer.area.WaypointArea area = com.duckeslayer.area.SkyBlockAreaDetector.current();
            java.util.Set<String> learned = spawnAreas();
            boolean added;
            synchronized (SlayerHud.class) { added = learn(area, learned); }
            if (added) {
                DuckeAddonsConfig.setString(AREAS_KEY, String.join(",", learned));
                System.out.println("[DuckeSlayer] boss spawned on " + area + ": slayer panels now show on " + learned);
            }
        } catch (Throwable ignored) {}
    }

    /** False where the slayer panels should not show: see the rule above. */
    public static boolean areaAllowsSlayer() {
        rememberSpawnArea();
        return areaAllowed(com.duckeslayer.area.SkyBlockAreaDetector.current(), spawnAreas());
    }

    private static boolean hasActiveSlayerSession() {
        // Area gate: slayers don't happen in the Dungeon Hub or Catacombs, so
        // regardless of what the timer state says, don't show the HUD in those
        // areas. Previously a held "pre-spawn" quest would keep the HUD visible
        // when the user warped to dungeon_hub to queue for a run — pure clutter.
        if (!areaAllowsSlayer()) return false;
        return SlayerTimer.isBossAlive() || SlayerTimer.isPreSpawn() || SlayerTimer.isInPostKillGrace();
    }

    // ─── Public rendering entry points ──────────────────────────────────

    /** Called from HudRenderCallback when no screen is open. */
    public static void renderHud(GuiGraphicsExtractor g) {
        if (!isEnabled()) return;
        if (!hasActiveSlayerSession()) return;
        // Hide while the player list (Tab) is held.
        Minecraft mc = Minecraft.getInstance();
        try {
            if (DuckeAddonsConfig.getBoolean("hideHudOnPlayerList", true)
                    && mc.player != null && mc.options.keyPlayerList.isDown()) return;
        } catch (Throwable ignored) {}
        render(g, false);
        drawSplitProfit(g, mc.font);
    }

    /**
     * Called from ScreenEvents.afterExtract when an inventory/container screen is open.
     * Handles drag + button clicks and draws the panel on top of the inventory's gray overlay.
     */
    public static void renderInventoryOverlay(GuiGraphicsExtractor g) {
        boolean hadTabs = tabsShown;
        tabsShown = false;
        if (!isEnabled()) return;
        Minecraft mc = Minecraft.getInstance();

        // Also hide when there's no active slayer session — on login, on Hub, in any
        // container screen without an active quest, showing the HUD just noises up
        // the inventory view.
        if (!hasActiveSlayerSession()) return;

        // Mouse position in GUI-scaled coordinates. CRITICAL: divide by the
        // Window's *screen* width (logical coordinate space), NOT its
        // *framebuffer* width. On macOS Retina displays these differ by the
        // backing-scale factor (typically 2x) — using getWidth() produces
        // mouse coords that are half the actual on-screen position, which
        // breaks hit-testing for the buttons below. Vanilla's MouseHandler
        // uses getScreenWidth()/getScreenHeight() for this same reason.
        double mxD = mc.mouseHandler.xpos() * mc.getWindow().getGuiScaledWidth() / mc.getWindow().getScreenWidth();
        double myD = mc.mouseHandler.ypos() * mc.getWindow().getGuiScaledHeight() / mc.getWindow().getScreenHeight();
        int mx = (int) mxD, my = (int) myD;
        boolean mouseDown = org.lwjgl.glfw.GLFW.glfwGetMouseButton(
                org.lwjgl.glfw.GLFW.glfwGetCurrentContext(), 0) == 1;

        int px = getX(), py = getY();

        // Tab strip: a click picks the tab (it is drawn after the panel, from last frame's place).
        boolean editor = editorStandsIn(mc);
        if (hadTabs && mouseDown && !mouseWasDown && !dragging) {
            int t = tabAt(tabX, tabY, mx, my);
            if (t >= 0) {
                DuckeAddonsConfig.setInt("slayerHudTab", t);
                editor = editorStandsIn(mc);
                mouseWasDown = true;
            }
        }
        if (editor) {
            // The profit editor draws and drags itself (SlayerProfitInventoryUi); only the strip is ours.
            dragging = false;
            mouseWasDown = mouseDown;
            render(g, true);
            drawTabs(g, mc.font, mx, my);
            return;
        }

        // The split button: takes the profit tracker out of the tabs, or puts it back.
        boolean pressed = mouseDown && !mouseWasDown && !dragging;
        if (pressed && overSplitButton(mx, my)) {
            setSplit(!split());
            mouseWasDown = true;                                // this press is used up: it starts no drag
        }

        // Rising-edge click detection — both buttons now open the combined screen
        if (mouseDown && !mouseWasDown && !dragging) {
            if (mx >= recentBtnX && mx <= recentBtnX + recentBtnW
                    && my >= recentBtnY && my <= recentBtnY + recentBtnH) {
                mc.gui.setScreen(new SlayerCombinedScreen());
                mouseWasDown = mouseDown;
                return;
            }
            if (mx >= fastestBtnX && mx <= fastestBtnX + fastestBtnW
                    && my >= fastestBtnY && my <= fastestBtnY + fastestBtnH) {
                mc.gui.setScreen(new SlayerCombinedScreen());
                mouseWasDown = mouseDown;
                return;
            }
        }

        // Drag via the header bar only (top HEADER_HEIGHT px)
        if (mouseDown && !dragging && !mouseWasDown) {
            if (mx >= px && mx <= px + curWidth && my >= py && my <= py + HEADER_HEIGHT) {
                dragging = true;
                dragOffX = mx - px;
                dragOffY = my - py;
            }
        }
        if (dragging) {
            if (mouseDown) {
                setPos(mx - dragOffX, my - dragOffY);
            } else {
                dragging = false;
            }
        }
        mouseWasDown = mouseDown;

        render(g, true);
        drawTabs(g, mc.font, mx, my);
        drawSplitTip(g, mc.font);
        // Split: the read-only profit panel over chests and menus. In the player's own
        // inventory the editable one is drawn in its place (SlayerProfitInventoryUi).
        if (!(mc.gui.screen() instanceof net.minecraft.client.gui.screens.inventory.InventoryScreen
                && com.duckeslayer.profit.SlayerProfitInventoryUi.enabled())) {
            drawSplitProfit(g, mc.font);
        }
    }

    // ─── Panel render ───────────────────────────────────────────────────

    /**
     * Compute the HUD's accent color based on quest state:
     * - Boss alive or post-kill grace: RED (fight is happening)
     * - Pre-spawn with progress <50%: AQUA/teal (plenty of time)
     * - Pre-spawn with progress 50-85%: YELLOW (getting close)
     * - Pre-spawn with progress >=85%: GOLD/orange (about to spawn)
     * - Pre-spawn with unknown progress: AQUA fallback
     * - No active quest: default RED
     *
     * Used by the header title, accent stripe, and pre-spawn boss name so
     * the user has a single-glance cue for "how close is the boss to spawning".
     * Red is reserved exclusively for "boss is alive RIGHT NOW" — the near-
     * spawn phase uses gold so there's a clean visual escalation AQUA→YELLOW→
     * GOLD→RED without the pre-spawn top tier colliding with the fight color.
     */
    private static ChatFormatting progressColor() {
        // RED means exactly one thing: a boss is ALIVE right now.
        // The old logic also went red during post-kill grace and any
        // sidebar transition frame, so for a few seconds after every
        // kill the panel showed a red boss name over "(0/2.4k)" fresh
        // quest progress (user screenshot) — reading like something
        // was wrong. Grace/transition now fall through to the neutral
        // progress palette instead.
        if (SlayerTimer.isBossAlive()) return ChatFormatting.RED;
        if (SlayerTimer.isPreSpawn()) {
            double ratio = SlayerTimer.getPreSpawnProgressRatio();
            if (ratio >= 0.85) return ChatFormatting.GOLD;
            if (ratio >= 0.50) return ChatFormatting.YELLOW;
            return ChatFormatting.AQUA;
        }
        // Post-kill grace / between-quests transition: neutral.
        return ChatFormatting.AQUA;
    }

    /** ARGB int form of {@link #progressColor} for use with {@link GuiGraphicsExtractor#fill}. */
    private static int progressColorRgb() {
        return switch (progressColor()) {
            case AQUA -> 0xFF55FFFF;
            case YELLOW -> 0xFFFFFF55;
            case GOLD -> 0xFFFFAA00;
            case RED -> 0xFFFF5555;
            default -> 0xFFFF5555;
        };
    }

    private static void render(GuiGraphicsExtractor g, boolean inInventory) {
        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;
        int x = getX(), y = getY();
        shownX = x; shownY = y;

        // Profit tab: the profit tracker stands in this panel's place.
        if (profitTabShown()) {
            recentBtnW = recentBtnH = 0;
            fastestBtnW = fastestBtnH = 0;
            splitBtnW = 0;
            splitTip = null;
            if (inInventory && editorStandsIn(mc)) {
                // drawn right after this by SlayerProfitInventoryUi; remember where, for the strip
                int[] b = com.duckeslayer.profit.SlayerProfitInventoryUi.lastBounds();
                if (b != null) { shownX = b[0]; shownY = b[1]; curWidth = b[2]; lastRenderedHeight = b[3]; }
                return;
            }
            int px = keepOnScreen(rawX(), PROFIT_WIDTH, screenW());
            // its height is known once it is drawn; the one it had last time places it
            int py = keepOnScreen(rawY(), profitPanelH > 0 ? profitPanelH : lastRenderedHeight, screenH());
            int h = com.duckeslayer.profit.SlayerProfitTracker.renderPanel(
                    g, font, px, py, PROFIT_WIDTH, false, stripeOnRight(px, PROFIT_WIDTH));
            if (h > 0) {
                shownX = px;
                shownY = py;
                curWidth = PROFIT_WIDTH;
                lastRenderedHeight = h;
                profitPanelH = h;
                return;
            }
            // nothing tracked for this boss yet: the timer shows until there is
        }

        // Two-pass render — phase 1 walks the layout WITHOUT drawing
        // anything (dryRun=true) just to find where the content actually
        // ends, phase 2 draws the panel background sized to that
        // content + a small bottom padding (and a button strip if we're
        // in inventory mode), then re-walks the layout to actually draw.
        //
        // This is what keeps the panel from leaving a giant empty void
        // underneath the last line of text when state is sparse — e.g.
        // "Total + XP/hr only" while idle and maxed. Drawing the bg
        // first with a fixed height was the previous behaviour and the
        // source of the wasted space the user complained about.
        measuredW = 0;
        int contentEnd = drawBody(null, font, x, y, inInventory, /*dryRun=*/true);
        // wide enough for the longest of the lines that can outgrow the standard width
        curWidth = widthFor(measuredW);
        int contentPadding = 4;
        int buttonStrip = inInventory ? 13 : 0;
        int actualHeight = (contentEnd - y) + contentPadding + buttonStrip;
        // Defensive floor — if for some reason the measurement comes back
        // shorter than the header, don't shrink to a sliver of bg.
        int minHeight = HEADER_HEIGHT + 6 + buttonStrip;
        if (actualHeight < minHeight) actualHeight = minHeight;
        lastRenderedHeight = actualHeight;

        // Now that this frame's size is known: the place where all of it is on the screen.
        x = keepOnScreen(rawX(), curWidth, screenW());
        y = keepOnScreen(rawY(), actualHeight, screenH());
        shownX = x; shownY = y;

        // Background, header bar, accent stripe — sized to the measured height.
        g.fill(x, y, x + curWidth, y + actualHeight, 0xB0101018);
        g.fill(x, y, x + curWidth, y + HEADER_HEIGHT, 0xD0202030);
        boolean stripeRight = stripeOnRight(x, curWidth);
        g.fill(stripeRight ? x + curWidth - 2 : x, y, stripeRight ? x + curWidth : x + 2, y + actualHeight, progressColorRgb());

        // Title — same dynamic color so the header communicates urgency at a glance.
        g.text(font, Component.literal("Slayer Timer")
                .withStyle(progressColor(), ChatFormatting.BOLD),
                x + 5, y + 2, 0xFFFFFFFF);

        // Phase 2 — actually draw the body content at the same coords.
        drawBody(g, font, x, y, inInventory, /*dryRun=*/false);

        // Buttons — only rendered + clickable in inventory overlay mode.
        // Position relative to the measured height so the button always
        // sits on the bottom edge of the (now-trimmed) panel.
        splitBtnW = 0;
        if (inInventory) {
            drawButtons(g, font, x, y, actualHeight);
            if (com.duckeslayer.profit.SlayerProfitTracker.enabled()) {
                double mxD = mc.mouseHandler.xpos() * mc.getWindow().getGuiScaledWidth() / mc.getWindow().getScreenWidth();
                double myD = mc.mouseHandler.ypos() * mc.getWindow().getGuiScaledHeight() / mc.getWindow().getScreenHeight();
                // at the header's right end, clear of the accent line when that is on this side
                int bx = x + curWidth - SPLIT_BTN_W - (stripeRight ? 5 : 3);
                drawSplitButton(g, font, bx, y + 1, (int) mxD, (int) myD);
            }
        } else {
            // Reset bounds so a stale click in the inventory doesn't fire after closing
            recentBtnW = recentBtnH = 0;
            fastestBtnW = fastestBtnH = 0;
        }
    }

    /**
     * Walk the panel content layout, optionally drawing as we go.
     *
     * <p>{@code dryRun=true} skips every {@link GuiGraphicsExtractor} mutation —
     * no fills, no text — but still advances the {@code line}
     * cursor exactly the way the real draw would, so the caller can
     * learn where the content ends and size the background to match.
     * {@code requestSnapshot} is also gated so we don't double-fire
     * the API debounce.
     *
     * <p>{@code dryRun=false} is the actual draw pass.
     *
     * @return final {@code line} y-coordinate (the bottom of content).
     */
    private static int drawBody(GuiGraphicsExtractor g, Font font, int x, int y, boolean inInventory, boolean dryRun) {
        int line = y + HEADER_HEIGHT + 2;
        SlayerBoss activeBoss = SlayerTimer.getCurrentBoss();
        int activeTier = SlayerTimer.getCurrentTier();

        if (SlayerTimer.isBossAlive() && activeBoss != null) {
            // Current boss + live elapsed
            String who = activeBoss.displayWithTier(activeTier);
            if (!dryRun) g.text(font, Component.literal(who).withStyle(ChatFormatting.WHITE),
                    x + 5, line, 0xFFFFFFFF);
            line += 11;

            long elapsed = SlayerTimer.getElapsedMs();
            if (!dryRun) g.text(font, Component.literal("● " + SlayerKillStore.formatDuration(elapsed))
                            .withStyle(ChatFormatting.RED, ChatFormatting.BOLD),
                    x + 5, line, 0xFFFFFFFF);
            line += 11;

            // Best-known for comparison (if any) plus the last kill time so
            // the user can see "am I on pace to beat my best?" at a glance.
            SlayerKillStore.KillRecord best = SlayerKillStore.getFastest(activeBoss, activeTier);
            if (best != null) {
                String bestStr = "Best: " + SlayerKillStore.formatDuration(best.durationMs());
                if (!dryRun) g.text(font, Component.literal(bestStr).withStyle(ChatFormatting.GRAY),
                        x + 5, line, 0xFFFFFFFF);
                line += 11;
            }
            java.util.List<SlayerKillStore.KillRecord> recent =
                    SlayerKillStore.getRecent(activeBoss, activeTier, 1);
            if (!recent.isEmpty()) {
                String lastStr = "Last: " + SlayerKillStore.formatDuration(recent.get(0).durationMs());
                if (!dryRun) g.text(font, Component.literal(lastStr).withStyle(ChatFormatting.WHITE),
                        x + 5, line, 0xFFFFFFFF);
                line += 11;
            }
        } else if (SlayerTimer.isPreSpawn()) {
            // Slayer quest active but boss hasn't spawned yet — the timer is NOT running.
            SlayerBoss pre = SlayerTimer.getPreSpawnBoss();
            int preTier = SlayerTimer.getPreSpawnTier();
            if (!dryRun) g.text(font, Component.literal(pre.displayWithTier(preTier))
                            .withStyle(progressColor()),
                    x + 5, line, 0xFFFFFFFF);
            line += 11;
            // Kill / combat progress — parsed straight from the sidebar status line.
            String progress = SlayerTimer.getPreSpawnProgress();
            if (progress != null && !progress.isEmpty()) {
                // White (not yellow) — the line below this one is "⌛ Waiting for
                // boss…" which uses yellow, and stacking two yellow lines made
                // it hard to tell them apart. White contrasts cleanly with the
                // yellow status below and the gray boss name above.
                if (!dryRun) g.text(font, Component.literal(progress).withStyle(ChatFormatting.WHITE),
                        x + 5, line, 0xFFFFFFFF);
                line += 11;
            }
            if (!dryRun) g.text(font, Component.literal("⌛ Waiting for boss…")
                            .withStyle(ChatFormatting.YELLOW),
                    x + 5, line, 0xFFFFFFFF);
            line += 11;
            // Visual break between the "waiting" status line and the PB /
            // recent records below — otherwise they pack too tight and
            // read as one continuous block.
            line += 6;
            SlayerKillStore.KillRecord best = SlayerKillStore.getFastest(pre, preTier);
            if (best != null) {
                if (!dryRun) g.text(font, Component.literal("Best: " + SlayerKillStore.formatDuration(best.durationMs()))
                                .withStyle(ChatFormatting.GREEN),
                        x + 5, line, 0xFFFFFFFF);
                line += 11;
            }
            java.util.List<SlayerKillStore.KillRecord> recent =
                    SlayerKillStore.getRecent(pre, preTier, 1);
            if (!recent.isEmpty()) {
                if (!dryRun) g.text(font, Component.literal("Last: " + SlayerKillStore.formatDuration(recent.get(0).durationMs()))
                                .withStyle(ChatFormatting.WHITE),
                        x + 5, line, 0xFFFFFFFF);
                line += 11;
            }
        } else if (SlayerTimer.isInPostKillGrace()) {
            // 5-second grace window — show the just-killed boss so the HUD doesn't blink
            // out between "Boss slain!" and the next pre-spawn sidebar tick.
            SlayerBoss killedBoss = SlayerTimer.getLastKillBoss();
            int killedTier = SlayerTimer.getLastKillTier();
            long killedDuration = SlayerTimer.getLastKillDurationMs();
            if (killedBoss != null) {
                if (!dryRun) g.text(font, Component.literal(killedBoss.displayWithTier(killedTier))
                                .withStyle(ChatFormatting.GRAY),
                        x + 5, line, 0xFFFFFFFF);
                line += 11;
                if (!dryRun) g.text(font, Component.literal(killedDuration >= 0 ? "✓ SLAIN in " + SlayerKillStore.formatDuration(killedDuration) : "✓ SLAIN")
                                .withStyle(ChatFormatting.GREEN, ChatFormatting.BOLD),
                        x + 5, line, 0xFFFFFFFF);
                line += 11;
                SlayerKillStore.KillRecord best = SlayerKillStore.getFastest(killedBoss, killedTier);
                if (best != null) {
                    if (!dryRun) g.text(font, Component.literal("Best: " + SlayerKillStore.formatDuration(best.durationMs()))
                                    .withStyle(ChatFormatting.GREEN),
                            x + 5, line, 0xFFFFFFFF);
                }
                line += 11;
            }
        }

        // Slayer XP per hour for this session, from the kills counted here.
        SlayerBoss xpBoss = activeBossForXp();
        if (xpBoss != null) {
            line = drawXpBlock(g, font, x, line, xpBoss, dryRun);
        }

        // On-screen panel only (user request): bosses killed, and under it the session's
        // profit, from the profit tracker. In an inventory the Profit tab is a click away.
        // Not while split: the profit tracker's own panel is right there with both.
        if (!inInventory && !split()) {
            java.util.List<String> sum =
                    com.duckeslayer.profit.SlayerProfitTracker.sessionSummaryLines();
            if (!sum.isEmpty()) {
                line += 4;
                for (String s : sum) {
                    if (dryRun) note(font, s);
                    else g.text(font, s, x + 5, line, 0xFFFFFFFF, true);
                    line += 11;
                }
            }
        }

        return line;
    }

    /**
     * Resolve which slayer the XP block should display. Mirrors the
     * isBlazeSession() boss-pick chain: alive boss > pre-spawn boss >
     * post-kill grace boss. Returns null only when the panel itself
     * shouldn't be drawing (active session check happens upstream).
     */
    private static SlayerBoss activeBossForXp() {
        if (SlayerTimer.isBossAlive()) return SlayerTimer.getCurrentBoss();
        if (SlayerTimer.isPreSpawn()) return SlayerTimer.getPreSpawnBoss();
        if (SlayerTimer.isInPostKillGrace()) return SlayerTimer.getLastKillBoss();
        return null;
    }

    /**
     * One line: slayer XP per hour this session, worked out from the bosses killed and the
     * XP each tier gives. The full DuckeAddons also shows total XP, level and XP to the next
     * level here, which it reads from the player's Hypixel profile through its profile
     * viewer; this mod has no profile viewer, so those lines are not here.
     */
    private static int drawXpBlock(GuiGraphicsExtractor g, Font font, int x, int line,
                                   SlayerBoss boss, boolean dryRun) {
        double xph = SlayerXpTracker.getXpPerHour(boss);
        if (xph < 0) return line;
        line += 6;
        String xphStr = "XP/hr: " + formatXp(xph);
        if (dryRun) note(font, xphStr);
        else g.text(font, Component.literal(xphStr).withStyle(ChatFormatting.AQUA), x + 5, line, 0xFFFFFFFF);
        return line + 11;
    }

    /**
     * Format an XP value compactly. Always uses 2 decimal places for
     * the M magnitude so the user's actual value is preserved without
     * rounding — 12.98M reads as "12.98M", not "13.0M". Earlier the
     * ≥10M branch dropped to 1dp for visual compactness, but the
     * lossy rounding made the readout drift from /slayer stats which
     * users compare against.
     */
    private static String formatXp(double xp) {
        if (xp < 1000) return String.format("%,d", (long) xp);
        if (xp < 10_000) return String.format("%.2fk", xp / 1000.0);
        if (xp < 1_000_000) return String.format("%.1fk", xp / 1000.0);
        return String.format("%.2fM", xp / 1_000_000.0);
    }

    private static void drawButtons(GuiGraphicsExtractor g, Font font, int px, int py, int panelHeight) {
        int btnY = py + panelHeight - 13;
        int btnH = 11;

        // Single wide button spanning the panel — both old buttons went to the same screen
        recentBtnX = px + 4;
        recentBtnY = btnY;
        recentBtnW = curWidth - 8;
        recentBtnH = btnH;

        // Legacy "fastest" bounds: zero out so a stale click at the old position doesn't fire
        fastestBtnW = fastestBtnH = 0;

        Minecraft mc = Minecraft.getInstance();
        // See comment in update() — use getScreenWidth/Height so Retina/macOS
        // click coords match the button hit-boxes.
        double mx = mc.mouseHandler.xpos() * mc.getWindow().getGuiScaledWidth() / mc.getWindow().getScreenWidth();
        double my = mc.mouseHandler.ypos() * mc.getWindow().getGuiScaledHeight() / mc.getWindow().getScreenHeight();
        boolean hover = mx >= recentBtnX && mx <= recentBtnX + recentBtnW
                && my >= recentBtnY && my <= recentBtnY + recentBtnH;

        g.fill(recentBtnX, recentBtnY, recentBtnX + recentBtnW, recentBtnY + recentBtnH,
                hover ? 0xFF3355AA : 0xFF1F3355);
        Component label = Component.literal("Kill Times").withStyle(ChatFormatting.WHITE);
        int labelX = recentBtnX + (recentBtnW - font.width(label)) / 2;
        g.text(font, label, labelX, recentBtnY + 2, 0xFFFFFFFF);
    }
}
