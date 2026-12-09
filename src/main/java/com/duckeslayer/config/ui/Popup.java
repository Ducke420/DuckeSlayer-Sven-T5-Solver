package com.duckeslayer.config.ui;

import java.util.List;
import java.util.function.IntConsumer;

/**
 * Something drawn above the page that takes the mouse while it is open: a drop-down
 * list, a confirmation. Opened with {@link Ui#popup}; a click outside it or Escape
 * closes it.
 */
public abstract class Popup {

    /** Draws the popup and registers its clicks. Everything registered here lies above the page. */
    public abstract void draw(Ui ui);

    /** A key press while open; true when used. Escape is handled by the screen. */
    public boolean key(Ui ui, int key, int mods) { return false; }

    /** A list of choices under (or above) a control; picking one closes it. */
    public static final class Options extends Popup {
        private final int ax, ay, aw, ah;          // the control it belongs to
        private final List<String> labels;
        private final int selected;
        private final IntConsumer onPick;
        private int scroll;
        private static final int ROW = 13, MAX_ROWS = 12;

        public Options(int anchorX, int anchorY, int anchorW, int anchorH, List<String> labels, int selected, IntConsumer onPick) {
            this.ax = anchorX; this.ay = anchorY; this.aw = anchorW; this.ah = anchorH;
            this.labels = labels;
            this.selected = selected;
            this.onPick = onPick;
            this.scroll = Math.max(0, Math.min(selected - MAX_ROWS / 2, labels.size() - MAX_ROWS));
        }

        @Override
        public void draw(Ui ui) {
            Gfx g = ui.g;
            int w = aw;
            for (String l : labels) w = Math.max(w, g.width(l) + 12);
            int rows = Math.min(MAX_ROWS, labels.size());
            int h = rows * ROW + 2;
            int x = Math.min(ax, ui.host.screenWidth() - w - 2);
            int y = ay + ah;
            if (y + h > ui.host.screenHeight() - 2) y = Math.max(2, ay - h);     // no room below: open upward
            scroll = Math.max(0, Math.min(scroll, labels.size() - rows));
            g.fill(x, y, x + w, y + h, Theme.POPUP);
            g.outline(x, y, w, h, Theme.BORDER);
            ui.click(x, y, w, h, (b, mx, my) -> { });                              // the frame itself swallows clicks
            final int fw = w;
            ui.scroll(x, y, w, h, amt -> { scroll -= (int) Math.signum(amt) * 2; return true; });
            for (int i = 0; i < rows; i++) {
                int idx = scroll + i;
                int ry = y + 1 + i * ROW;
                boolean hov = ui.hover(x + 1, ry, w - 2, ROW);
                if (hov) g.fill(x + 1, ry, x + w - 1, ry + ROW, Theme.SELECTED);
                g.text((idx == selected ? "§a" : "§f") + Theme.fit(g, labels.get(idx), fw - 10), x + 5, ry + 3, Theme.TEXT, false);
                ui.click(x + 1, ry, w - 2, ROW, (b, mx, my) -> { ui.popup(null); onPick.accept(idx); });
            }
            if (labels.size() > rows) {                                            // a slim scroll marker
                int trackH = h - 2, barH = Math.max(6, trackH * rows / labels.size());
                int barY = y + 1 + (trackH - barH) * scroll / Math.max(1, labels.size() - rows);
                g.fill(x + w - 3, barY, x + w - 1, barY + barH, Theme.SCROLL_THUMB);
            }
        }
    }

    /** A question with two answers in the middle of the screen. */
    public static final class Confirm extends Popup {
        private final String title;
        private final List<String> lines;
        private final String yes, no;
        private final Runnable onYes;

        public Confirm(String title, List<String> lines, String yes, String no, Runnable onYes) {
            this.title = title;
            this.lines = lines;
            this.yes = yes;
            this.no = no;
            this.onYes = onYes;
        }

        @Override
        public void draw(Ui ui) {
            Gfx g = ui.g;
            int w = Math.max(200, g.width(title) + 24);
            for (String l : lines) w = Math.max(w, g.width(l) + 24);
            w = Math.min(w, ui.host.screenWidth() - 20);
            int h = 22 + lines.size() * Theme.LINE + 28;
            int x = (ui.host.screenWidth() - w) / 2, y = (ui.host.screenHeight() - h) / 2;
            g.fill(0, 0, ui.host.screenWidth(), ui.host.screenHeight(), 0x88000000);
            g.fill(x, y, x + w, y + h, Theme.POPUP);
            g.outline(x, y, w, h, Theme.BORDER);
            ui.click(x, y, w, h, (b, mx, my) -> { });
            g.text("§l" + title, x + 12, y + 8, Theme.TITLE, false);
            int ty = y + 22;
            for (String l : lines) { g.text(Theme.fit(g, l, w - 24), x + 12, ty, Theme.TEXT_DIM, false); ty += Theme.LINE; }
            int bw = 80, by = y + h - 22;
            int yx = x + w / 2 - bw - 6, nx = x + w / 2 + 6;
            Theme.drawButton(g, yx, by, bw, 16, yes, ui.hover(yx, by, bw, 16), true);
            Theme.drawButton(g, nx, by, bw, 16, no, ui.hover(nx, by, bw, 16), true);
            ui.click(yx, by, bw, 16, (b, mx, my) -> { ui.popup(null); onYes.run(); });
            ui.click(nx, by, bw, 16, (b, mx, my) -> ui.popup(null));
        }

        @Override
        public boolean key(Ui ui, int key, int mods) {
            if (key == Keys.ENTER || key == Keys.KP_ENTER) { ui.popup(null); onYes.run(); return true; }
            return true;                                   // nothing else reaches the page while a question is open
        }
    }
}
