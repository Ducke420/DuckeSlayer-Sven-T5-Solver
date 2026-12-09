package com.duckeslayer.profit;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import com.duckeslayer.config.DuckeAddonsConfig;
import com.duckeslayer.slayer.SlayerBoss;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * Interactive Slayer Profit Tracker panel — while the player's own
 * inventory (E) is open, the tracker becomes editable at its HUD
 * position, drawn with the same Slayer-Timer theme and 3-column
 * [Item | Amount | Price] table as the passive HUD element
 * ({@link SlayerProfitTracker#renderPanel}):
 * <ul>
 *   <li>each item row gains [-] [+] steppers (Shift = ±10) and a red
 *       [x] that removes the line entirely</li>
 *   <li>[Session]/[Total] header button flips the display mode (the
 *       same mode the passive HUD shows)</li>
 *   <li>[+ Add] arms pick mode — the next click on an inventory item
 *       adds that stack (name + count) as a new tracked line; the
 *       click is consumed so nothing gets picked up. Right-click
 *       cancels.</li>
 *   <li>[Reset] wipes the displayed ledger for this boss</li>
 *   <li>DRAG the header bar (or any empty panel area) to MOVE the
 *       tracker — position writes straight to the HUD element keys
 *       (sbaX_/sbaY_slayerProfitHud), so the passive HUD follows.</li>
 * </ul>
 * Edits apply to the DISPLAYED ledger only. Rendering hooks in via
 * the AbstractContainerScreen afterExtract pass; clicks via
 * ScreenMouseEvents.allowMouseClick (return-false = consumed).
 */
public final class SlayerProfitInventoryUi {

    private SlayerProfitInventoryUi() {}

    /** One clickable rect + action, rebuilt every rendered frame. */
    private record Btn(int x, int y, int w, int h, Runnable action) {
        boolean hit(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    /** SAME width as the passive HUD element — the panel and the HUD
     *  share one anchor position, so any width mismatch made the view
     *  jump when the panel was dragged against the right screen edge
     *  (the wider editor clamped further left than the HUD would
     *  render). Buttons live INSIDE this width now. */
    private static final int PANEL_W = 200;
    /** Room reserved right of the price column for [-][+][x]. */
    private static final int BTN_COL_W = 34;

    private static final List<Btn> buttons = new ArrayList<>();
    /** Panel bounds this frame — clicks inside are consumed even when
     *  they miss a button, so slot clicks under the panel can't fire. */
    private static int panelX, panelY, panelW, panelH;
    private static boolean rendered = false;
    /** Pick-an-item add mode (armed by [+ Add]). */
    private static boolean addArmed = false;
    private static String addBossName = null;
    /** All-slayers all-time overview mode (toggled by the [All] header
     *  button; transient — reverts to the boss view next session). */
    private static boolean allView = false;

    /** Drag-to-move state (panel drag writes the HUD element keys). */
    private static boolean dragging = false;
    private static int dragOffX = 0, dragOffY = 0;

    public static boolean enabled() {
        // Hidden during Diana: the Diana editor takes the same default
        // position and this one's click handler runs first — its
        // [Session]/[Total] button was swallowing the Diana mode button.
        // Not on the Private Island either: no slayer tracker belongs there (user request).
        try { if (!com.duckeslayer.slayer.SlayerHud.areaAllowsSlayer()) return false; } catch (Throwable ignored) {}
        // As a tab of the Slayer Timer it shows only while that tab is the open one.
        try {
            if (com.duckeslayer.slayer.SlayerHud.profitInTimer()
                    && !com.duckeslayer.slayer.SlayerHud.profitTabShown()) return false;
        } catch (Throwable ignored) {}
        return SlayerProfitTracker.enabled()
                && DuckeAddonsConfig.getBoolean("slayerProfitInvEdit", true);
    }

    /** Top-left corner: the Slayer Timer's while this is its Profit tab, else the tracker's own panel's. */
    private static int[] anchor(Minecraft mc) {
        if (com.duckeslayer.slayer.SlayerHud.profitTabShown())
            return new int[]{com.duckeslayer.slayer.SlayerHud.getX(), com.duckeslayer.slayer.SlayerHud.getY()};
        return com.duckeslayer.slayer.SlayerHud.profitPos(panelH > 0 ? panelH : 96);
    }

    /** Dragging moves whichever panel this is standing in for. */
    private static void storePos(int x, int y) {
        if (com.duckeslayer.slayer.SlayerHud.profitTabShown()) {
            com.duckeslayer.slayer.SlayerHud.moveTo(x, y);
            return;
        }
        com.duckeslayer.slayer.SlayerHud.moveProfitTo(x, y);
    }

    /** Where the panel was drawn last frame, [x, y, width, height]; null when it was not. */
    public static int[] lastBounds() {
        return rendered ? new int[]{panelX, panelY, panelW, panelH} : null;
    }

    /** Called from the container afterExtract pass (own inventory only). */
    public static void render(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        rendered = false;
        buttons.clear();
        if (!enabled()) { addArmed = false; dragging = false; return; }
        Minecraft mc = Minecraft.getInstance();
        if (!(mc.gui.screen() instanceof InventoryScreen)) { addArmed = false; dragging = false; return; }

        // User request: hide the tracker while hovering an item — its
        // tooltip (EIV etc.) renders in the same corner and the panel
        // shows through behind it. Skip the whole panel when the cursor
        // is over a slot holding a stack, UNLESS we're mid-drag (don't
        // interrupt a move) or the add-a-stack pick is armed (the user
        // is deliberately hovering items to add them).
        if (!dragging && !addArmed && mc.gui.screen()
                instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>) {
            try {
                var hov = ((com.duckeslayer.mixin.AccessorHandledScreen)
                        mc.gui.screen()).duckeslayer_getHoveredSlot();
                if (hov != null && hov.hasItem()) { rendered = false; return; }
            } catch (Throwable ignored) {}
        }

        SlayerBoss boss = SlayerProfitTracker.displayedBoss();
        if (boss == null) { addArmed = false; dragging = false; return; }
        SlayerProfitTracker.Snapshot sn = SlayerProfitTracker.snapshot(false);
        if (sn == null) { dragging = false; return; }
        Font f = mc.font;
        if (allView) { renderOverview(g, f, mc, mouseX, mouseY); return; }

        // Anchor at the HUD element's (clamped) position so the editor
        // appears where the passive board lives.
        int[] anchor = anchor(mc);
        int x = anchor[0], y = anchor[1];

        int rowH = SlayerProfitTracker.ROW_H;
        int w = PANEL_W;
        int extra = (sn.hiddenCount > 0 ? 1 : 0) + (addArmed ? 1 : 0);
        int h = SlayerProfitTracker.HEADER_H + 2 // header
                + rowH + 2                        // header-button strip
                + (sn.rows.size() + extra) * rowH
                + (sn.avgKillMs > 0 ? 4 : 3) * rowH + 4 + 3; // footer (avg-kill row optional)
        int sw = mc.getWindow().getGuiScaledWidth(), sh = mc.getWindow().getGuiScaledHeight();

        // Drag-to-move: while the left button is held, follow the mouse
        // and persist to the shared HUD element keys every frame (posOf
        // clamps on read, so the write itself may run ahead of screen
        // bounds safely — but clamp here too so the visual never jumps).
        if (dragging) {
            if (leftDown(mc)) {
                x = Math.max(0, Math.min(sw - w, mouseX - dragOffX));
                y = Math.max(0, Math.min(sh - h, mouseY - dragOffY));
                storePos(x, y);
            } else {
                dragging = false;
            }
        }

        x = Math.max(0, Math.min(sw - w, x));
        y = Math.max(0, Math.min(sh - h, y));
        panelX = x; panelY = y; panelW = w; panelH = h;
        rendered = true;

        // ── Slayer Timer theme: body / header bar / gold accent ──
        g.fill(x, y, x + w, y + h, 0xB0101018);
        g.fill(x, y, x + w, y + SlayerProfitTracker.HEADER_H, dragging ? 0xD0303048 : 0xD0202030);
        // as the Slayer Timer's tab the accent line takes the timer's side (see SlayerHud.stripeOnRight)
        boolean stripeRight = com.duckeslayer.slayer.SlayerHud.profitTabShown()
                && com.duckeslayer.slayer.SlayerHud.stripeOnRight(x, w);
        g.fill(stripeRight ? x + w - 2 : x, y, stripeRight ? x + w : x + 2, y + h, 0xFFFFAA00);
        g.text(f, "\u00A7e\u00A7l" + sn.title, x + 5, y + 2, 0xFFFFFFFF, true);
        String grip = "\u00A78\u2261";
        int gripX = x + w - 4 - f.width("\u2261");
        g.text(f, grip, gripX, y + 2, 0xFFFFFFFF, true);
        String mfLabel = SlayerProfitTracker.magicFindLabel();
        if (mfLabel != null) {
            g.text(f, mfLabel, gripX - 4 - f.width(mfLabel.replaceAll("\u00A7.", "")),
                    y + 2, 0xFFFFFFFF, true);
        }

        // ── Header buttons: mode toggle / add / reset ──
        int bx = x + 5;
        int by = y + SlayerProfitTracker.HEADER_H + 2;
        boolean session = SlayerProfitTracker.sessionMode();
        bx = headerBtn(g, f, bx, by, "[All]", 0xFFFFD700,
                mouseX, mouseY, () -> { allView = true; addArmed = false; });
        bx = headerBtn(g, f, bx, by, session ? "[Session]" : "[Total]",
                session ? 0xFF55FFFF : 0xFFFFAA00,
                mouseX, mouseY, () -> SlayerProfitTracker.toggleSessionMode());
        String bossName = boss.displayName;
        bx = headerBtn(g, f, bx, by, addArmed ? "[Cancel]" : "[+ Add]",
                addArmed ? 0xFFFF5555 : 0xFF55FF55,
                mouseX, mouseY, () -> {
                    addArmed = !addArmed;
                    addBossName = bossName;
                });
        headerBtn(g, f, bx, by, "[Reset]", 0xFFFF5555, mouseX, mouseY,
                () -> SlayerProfitTracker.resetDisplayed(bossName));

        int ry = by + rowH + 2;
        if (addArmed) {
            g.text(f, "\u00A7a\u21D2 Click an item in your inventory to add it",
                    x + 5, ry, 0xFFFFFFFF, true);
            ry += rowH;
        }

        // ── Item table: [Name | Amount | Price] + row buttons ──
        int btnX = x + w - SlayerProfitTracker.PANEL_PAD - BTN_COL_W + 4;
        int priceR = btnX - 6;                               // price right edge
        int amtR = priceR - SlayerProfitTracker.COL_PRICE_W - 4;
        int nameX = x + 5;
        int nameW = amtR - SlayerProfitTracker.COL_AMT_W - 4 - nameX;
        for (SlayerProfitTracker.Row r : sn.rows) {
            g.text(f, SlayerProfitTracker.trimToWidth(f, r.colored, nameW),
                    nameX, ry, 0xFFFFFFFF, true);
            String amt = (r.recent ? "\u00A7a\u00A7l" : "\u00A77")
                    + String.format("%,d", r.amount) + "x";
            g.text(f, amt, amtR - f.width(amt.replaceAll("\u00A7.", "")), ry, 0xFFFFFFFF, true);
            if (r.value != 0) {
                String pr = (r.value < 0 ? "\u00A7c" : "\u00A76") + SlayerProfitTracker.shortFormatPublic(r.value);
                g.text(f, pr, priceR - f.width(pr.replaceAll("\u00A7.", "")), ry, 0xFFFFFFFF, true);
            }
            String item = r.key;
            rowBtn(g, f, btnX, ry, "-", 0xFFFFAA00, mouseX, mouseY,
                    () -> SlayerProfitTracker.adjustItem(bossName, item, shiftDown() ? -10 : -1));
            rowBtn(g, f, btnX + 11, ry, "+", 0xFF55FF55, mouseX, mouseY,
                    () -> SlayerProfitTracker.adjustItem(bossName, item, shiftDown() ? 10 : 1));
            rowBtn(g, f, btnX + 22, ry, "x", 0xFFFF5555, mouseX, mouseY,
                    () -> SlayerProfitTracker.removeItem(bossName, item));
            ry += rowH;
        }
        if (sn.hiddenCount > 0) {
            g.text(f, "\u00A78+ " + sn.hiddenCount + " more\u2026", nameX, ry, 0xFFFFFFFF, true);
            ry += rowH;
        }

        // ── Footer (Kill Times-blue separator bar) — same compact
        // label+value lines and live /hr rates as the passive HUD. ──
        g.fill(x + 2, ry, x + w, ry + 1, 0xFF1F3355);
        ry += 3;
        for (String line : SlayerProfitTracker.footerLines(sn)) {
            g.text(f, line, nameX, ry, 0xFFFFFFFF, true);
            ry += rowH;
        }
    }

    private static boolean leftDown(Minecraft mc) {
        try {
            return org.lwjgl.glfw.GLFW.glfwGetMouseButton(mc.getWindow().handle(),
                    org.lwjgl.glfw.GLFW.GLFW_MOUSE_BUTTON_LEFT) == org.lwjgl.glfw.GLFW.GLFW_PRESS;
        } catch (Throwable t) { return false; }
    }

    private static int headerBtn(GuiGraphicsExtractor g, Font f, int bx, int by, String label,
                                 int color, int mouseX, int mouseY, Runnable action) {
        int bw = f.width(label) + 4;
        boolean hover = mouseX >= bx && mouseX < bx + bw && mouseY >= by - 1 && mouseY < by + 10;
        g.fill(bx - 1, by - 1, bx + bw - 1, by + 9, hover ? 0x80FFFFFF : 0x60000000);
        g.text(f, label, bx + 1, by, color, true);
        buttons.add(new Btn(bx - 1, by - 1, bw, 10, action));
        return bx + bw + 4;
    }

    private static void rowBtn(GuiGraphicsExtractor g, Font f, int bx, int by, String label,
                               int color, int mouseX, int mouseY, Runnable action) {
        boolean hover = mouseX >= bx && mouseX < bx + 10 && mouseY >= by - 1 && mouseY < by + 9;
        g.fill(bx, by - 1, bx + 10, by + 9, hover ? 0x80FFFFFF : 0x60000000);
        g.text(f, label, bx + 3, by, color, true);
        buttons.add(new Btn(bx, by - 1, 10, 10, action));
    }

    /**
     * Screen click hook (allowMouseClick). Returns true when the click
     * was consumed by the panel / pick mode — the caller then cancels
     * the vanilla slot click.
     */
    public static boolean handleMouseClick(Screen screen, double mx, double my, int button) {
        try {
            if (!rendered || !enabled()) return false;
            if (!(screen instanceof InventoryScreen)) return false;

            // Pick mode: right-click anywhere cancels; left-click on a
            // slot adds that stack as a new tracked line.
            if (addArmed) {
                if (button == 1) { addArmed = false; return true; }
                if (button == 0) {
                    // Buttons still work while armed (Cancel/Reset/mode).
                    for (Btn b : buttons) {
                        if (b.hit(mx, my)) { b.action.run(); return true; }
                    }
                    net.minecraft.world.inventory.Slot hovered =
                            ((com.duckeslayer.mixin.AccessorHandledScreen) screen).duckeslayer_getHoveredSlot();
                    if (hovered != null) {
                        ItemStack st = hovered.getItem();
                        if (st != null && !st.isEmpty() && addBossName != null) {
                            String name = st.getHoverName().getString().replaceAll("\u00A7.", "").trim();
                            if (name.equalsIgnoreCase("Enchanted Book")) {
                                try {
                                    String[] r = com.duckeslayer.profit.ItemPickupLog.resolveEnchantBookPublic(st);
                                    if (r != null) { name = r[0]; SlayerProfitTracker.registerId(r[0], r[1]); }
                                } catch (Throwable ignored) {}
                            }
                            SlayerProfitTracker.addManualItem(addBossName, name, st.getCount());
                            addArmed = false;
                        }
                        return true; // consume even on empty slot — no accidental pickup
                    }
                    // Click on empty space while armed: swallow it so the
                    // screen doesn't close/drop anything mid-pick.
                    return true;
                }
                return false;
            }

            if (button != 0) return false;
            for (Btn b : buttons) {
                if (b.hit(mx, my)) { b.action.run(); return true; }
            }
            // Inside the panel but not on a button → start a drag; the
            // render loop follows the mouse until the button releases.
            if (mx >= panelX - 3 && mx < panelX + panelW + 3
                    && my >= panelY - 3 && my < panelY + panelH + 3) {
                dragging = true;
                dragOffX = (int) mx - panelX;
                dragOffY = (int) my - panelY;
                return true;
            }
            return false;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 26.2: Screen.hasShiftDown() is gone — poll GLFW directly. */
    private static boolean shiftDown() {
        try {
            long handle = org.lwjgl.glfw.GLFW.glfwGetCurrentContext();
            return org.lwjgl.glfw.GLFW.glfwGetKey(handle, org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT_SHIFT) == org.lwjgl.glfw.GLFW.GLFW_PRESS
                    || org.lwjgl.glfw.GLFW.glfwGetKey(handle, org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT_SHIFT) == org.lwjgl.glfw.GLFW.GLFW_PRESS;
        } catch (Throwable t) { return false; }
    }

    /**
     * All-slayers all-time overview: one row per boss (short name,
     * kills, profit) from the persisted ledger, plus a combined total.
     * Same theme + drag scaffolding as the boss view; [Back] returns.
     */
    private static void renderOverview(GuiGraphicsExtractor g, Font f, Minecraft mc,
                                       int mouseX, int mouseY) {
        java.util.List<SlayerProfitTracker.OverviewRow> rows = SlayerProfitTracker.allTimeOverview();

        int[] anchor = anchor(mc);
        int x = anchor[0], y = anchor[1];

        int rowH = SlayerProfitTracker.ROW_H;
        int w = PANEL_W;
        int h = SlayerProfitTracker.HEADER_H + 2   // header
                + rowH + 2                          // header-button strip
                + Math.max(1, rows.size()) * rowH
                + rowH + 4 + 3;                     // combined total + sep
        int sw = mc.getWindow().getGuiScaledWidth(), sh = mc.getWindow().getGuiScaledHeight();

        if (dragging) {
            if (leftDown(mc)) {
                x = Math.max(0, Math.min(sw - w, mouseX - dragOffX));
                y = Math.max(0, Math.min(sh - h, mouseY - dragOffY));
                storePos(x, y);
            } else {
                dragging = false;
            }
        }
        x = Math.max(0, Math.min(sw - w, x));
        y = Math.max(0, Math.min(sh - h, y));
        panelX = x; panelY = y; panelW = w; panelH = h;
        rendered = true;

        g.fill(x, y, x + w, y + h, 0xB0101018);
        g.fill(x, y, x + w, y + SlayerProfitTracker.HEADER_H, dragging ? 0xD0303048 : 0xD0202030);
        // as the Slayer Timer's tab the accent line takes the timer's side (see SlayerHud.stripeOnRight)
        boolean stripeRight = com.duckeslayer.slayer.SlayerHud.profitTabShown()
                && com.duckeslayer.slayer.SlayerHud.stripeOnRight(x, w);
        g.fill(stripeRight ? x + w - 2 : x, y, stripeRight ? x + w : x + 2, y + h, 0xFFFFAA00);
        g.text(f, "\u00A7e\u00A7lAll Slayers \u2014 Total Profit", x + 5, y + 2, 0xFFFFFFFF, true);
        g.text(f, "\u00A78\u2261", x + w - 4 - f.width("\u2261"), y + 2, 0xFFFFFFFF, true);

        int by = y + SlayerProfitTracker.HEADER_H + 2;
        headerBtn(g, f, x + 5, by, "[Back]", 0xFF55FFFF, mouseX, mouseY, () -> allView = false);

        int ry = by + rowH + 2;
        int priceR = x + w - SlayerProfitTracker.PANEL_PAD;
        int killsR = priceR - 64;
        double combined = 0;
        if (rows.isEmpty()) {
            g.text(f, "\u00A78No slayer data yet", x + 5, ry, 0xFFFFFFFF, true);
            ry += rowH;
        }
        for (SlayerProfitTracker.OverviewRow r : rows) {
            combined += r.profit;
            g.text(f, "\u00A7f" + r.label, x + 5, ry, 0xFFFFFFFF, true);
            String kl = "\u00A77" + String.format("%,d", r.kills) + "x";
            g.text(f, kl, killsR - f.width(kl.replaceAll("\u00A7.", "")), ry, 0xFFFFFFFF, true);
            String pv = (r.profit < 0 ? "\u00A7c" : "\u00A76")
                    + SlayerProfitTracker.shortFormatPublic(r.profit);
            g.text(f, pv, priceR - f.width(pv.replaceAll("\u00A7.", "")), ry, 0xFFFFFFFF, true);
            ry += rowH;
        }
        g.fill(x + 2, ry, x + w, ry + 1, 0xFF1F3355);
        ry += 3;
        String total = "\u00A7eCombined: " + (combined < 0 ? "\u00A7c" : "\u00A76")
                + String.format("%,d", (long) combined) + " coins";
        g.text(f, total, x + 5, ry, 0xFFFFFFFF, true);
    }
}
