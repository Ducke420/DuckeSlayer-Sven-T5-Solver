package com.duckeslayer.config.ui;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The settings window itself: header with the search box, the sidebar of categories,
 * the list of rows, the footer. It draws through {@link Ui} only, so the same code runs
 * in the game and in tests.
 *
 * <h3>How it is laid out</h3>
 * <pre>
 *  DuckeSlayer        [ search all settings......... ]                       x
 *  ----------------+---------------------------------------------------------
 *   Slayer         |  v Wolf Slayer (Sven)
 *                  |     T5 Possessed Wolf Solver                      [ON ]
 *                  |     description...
 *                  |     ...
 *  ----------------+---------------------------------------------------------
 *   Made by Ducke420                                                  v1.1.0
 * </pre>
 * Typing anywhere searches. While a query is in the box the list shows the matching
 * rows of every category, best first, each under a "Category > Section" line that
 * jumps there when clicked.
 *
 * <p>This is the full DuckeAddons' settings window, with what belongs to the whole of
 * that mod taken out: its main ON/OFF switch, the per-skill switches and the "your
 * settings were reset, restore a backup" banner.
 */
public final class SettingsView {

    /** What the surrounding screen supplies. */
    public interface Shell {
        String version();
        /** A short status for the right of the header, with colour codes; "" for none. */
        String headerInfo();
        /** Lines shown when the header status is hovered; empty for none. */
        List<String> headerInfoTip();
        void close();
        /** The buttons at the foot of the sidebar. */
        List<FootButton> buttons();
    }

    public record FootButton(String label, int color, String tip, Runnable action) {}

    /** What is remembered while the game runs, so reopening the screen lands where it was left. */
    public static final class State {
        public String category = "";
        public int scroll;
        public int sidebarScroll;
        public String query = "";
        public String filter;                                   // a category id the results are limited to, or null
        final Map<String, Boolean> open = new HashMap<>();      // sections the player folded or unfolded
        boolean openLoaded;
    }

    public static final int HEADER_H = 26, FOOTER_H = 16, SECTION_H = 16;
    private static final String OPEN_KEY = "settingsSectionsFolded";

    private final Ui ui;
    private final Shell shell;
    private final State state;
    private List<Category> categories;
    private List<SettingsSearch.Entry> index = List.of();
    private final TextInput search = new TextInput();

    // geometry of the last frame
    private int x0, y0, winW, winH, sideW, cx, cy, cw, ch;
    private int maxScroll, sideMax;
    private String scrollToSection;
    private String toast = "";
    private long toastUntil;
    // search results, remembered per query
    private String hitsFor = null;
    private List<SettingsSearch.Hit> hits = List.of();
    private int shownResults;

    public SettingsView(Ui ui, List<Category> categories, Shell shell, State state) {
        this.ui = ui;
        this.shell = shell;
        this.state = state;
        search.placeholder = "Search all settings...";
        search.maxLength = 60;
        search.escapeClears = true;
        search.setText(state.query);
        search.onChange = q -> {
            state.query = q;
            state.scroll = 0;
            state.filter = null;
        };
        setModel(categories);
        loadFolded();
    }

    // ─── the model ───────────────────────────────────────────────────

    public void setModel(List<Category> cats) {
        this.categories = cats;
        List<SettingsSearch.Entry> idx = new ArrayList<>();
        int order = 0;
        for (Category c : cats) {
            for (Section s : c.sections()) {
                for (Setting<?> st : s.settings()) {
                    idx.add(new SettingsSearch.Entry(st, order++, s.title, c.name, s.keywords()));
                }
            }
        }
        index = idx;
        hitsFor = null;
        if (find(state.category) == null) state.category = firstCategory();
    }

    public List<Category> categories() { return categories; }

    public List<SettingsSearch.Entry> index() { return index; }

    private String firstCategory() {
        for (Category c : categories) if (c.available()) return c.id;
        return "";
    }

    private Category find(String id) {
        for (Category c : categories) if (c.id.equals(id) && c.available()) return c;
        return null;
    }

    public Category selected() {
        Category c = find(state.category);
        if (c == null) {
            state.category = firstCategory();
            c = find(state.category);
        }
        return c;
    }

    public void select(String categoryId) {
        if (find(categoryId) == null) return;
        if (!categoryId.equals(state.category)) state.scroll = 0;
        state.category = categoryId;
    }

    /** Opens a category, unfolds a section in it and scrolls to that section. Clears the search. */
    public void navigate(String categoryId, String sectionId) {
        clearSearch();
        select(categoryId);
        state.scroll = 0;
        if (sectionId != null) {
            state.open.put(sectionId, true);
            scrollToSection = sectionId;
        }
    }

    public void clearSearch() {
        state.query = "";
        state.filter = null;
        search.setText("");
        hitsFor = null;
    }

    public void setQuery(String q) {
        search.setText(q);
        state.query = q;
        state.scroll = 0;
        state.filter = null;
    }

    public String query() { return state.query; }

    public void focusSearch() {
        ui.focus(search);
        search.selectAll();
    }

    public void toast(String message) {
        toast = message == null ? "" : message;
        toastUntil = System.currentTimeMillis() + 5000;
    }

    // ─── folded sections ─────────────────────────────────────────────

    private void loadFolded() {
        if (state.openLoaded) return;
        state.openLoaded = true;
        try {
            for (String part : Cfg.str(OPEN_KEY, "").split(",")) {
                int c = part.lastIndexOf(':');
                if (c > 0) state.open.put(part.substring(0, c), part.endsWith(":1"));
            }
        } catch (Throwable ignored) {}
    }

    private void saveFolded() {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Boolean> e : state.open.entrySet()) {
            if (sb.length() > 0) sb.append(',');
            sb.append(e.getKey()).append(e.getValue() ? ":1" : ":0");
        }
        try { Cfg.set(OPEN_KEY, sb.toString()); } catch (Throwable ignored) {}
    }

    public boolean isOpen(Section s) {
        Boolean b = state.open.get(s.id);
        return b != null ? b : !s.startsClosed();
    }

    private void setOpen(Section s, boolean open) {
        if (open == !s.startsClosed()) state.open.remove(s.id);
        else state.open.put(s.id, open);
        saveFolded();
    }

    // ─── drawing ─────────────────────────────────────────────────────

    /** Draws the whole window for a screen of this size. {@link Ui#begin} must have been called for the frame. */
    public void draw(int screenW, int screenH) {
        Gfx g = ui.g;
        ui.highlight = SettingsSearch.tokens(state.query);
        winW = Math.max(200, Math.min(720, screenW - 16));
        winH = Math.max(140, Math.min(440, screenH - 16));
        x0 = (screenW - winW) / 2;
        y0 = (screenH - winH) / 2;
        sideW = winW < 460 ? 96 : 116;

        g.fill(0, 0, screenW, screenH, 0x80000000);
        g.fill(x0, y0, x0 + winW, y0 + winH, Theme.BACKGROUND);
        ui.click(x0, y0, winW, winH, (b, mx, my) -> { });             // the window swallows clicks that hit nothing
        drawHeader();
        drawSidebar();
        cx = x0 + sideW + 8;
        cw = winW - sideW - 8 - 12;
        cy = y0 + HEADER_H + 4;
        ch = winH - HEADER_H - FOOTER_H - 6;
        ui.scroll(x0 + sideW, cy, winW - sideW, ch, amt -> { scrollBy((int) Math.round(-amt * 24)); return true; });
        if (state.query.isBlank()) drawPages(); else drawResults();
        drawScrollbar();
        drawFooter();
        g.outline(x0, y0, winW, winH, Theme.BORDER);
        ui.drawPopup();
        List<String> tip = ui.tooltipAt();
        if (tip != null) Theme.drawTooltip(g, ui.mx, ui.my, tip, screenW, screenH);
    }

    private void drawHeader() {
        Gfx g = ui.g;
        g.fill(x0, y0, x0 + winW, y0 + HEADER_H, Theme.HEADER);
        g.fill(x0, y0 + HEADER_H - 1, x0 + winW, y0 + HEADER_H, Theme.BORDER);

        // title: also the way to the About page
        String title = "DuckeSlayer";
        int tx = x0 + 8, tw = g.width("§l" + title);
        boolean about = find("about") != null;
        boolean th = about && ui.hover(tx, y0 + 5, tw, 14);
        g.text((th ? "§f" : "about".equals(state.category) && state.query.isBlank() ? "§6" : "§d") + "§l" + title, tx, y0 + 9, Theme.TEXT, false);
        if (about) {
            ui.tip(tx, y0 + 5, tw, 14, "§7About DuckeSlayer");
            ui.click(tx, y0 + 5, tw, 14, (b, mx, my) -> navigate("about", null));
        }

        // close
        int closeX = x0 + winW - 18;
        boolean chov = ui.hover(closeX, y0 + 6, 14, 14);
        if (chov) g.fill(closeX, y0 + 6, closeX + 14, y0 + 20, 0x40FF0000);
        g.text("§cX", closeX + 4, y0 + 9, Theme.TEXT, false);
        ui.click(closeX, y0 + 6, 14, 14, (b, mx, my) -> shell.close());

        // search box, then whatever room is left for the header status
        int sx = Math.max(tx + tw + 10, x0 + sideW + 8);
        String info = "";
        try { info = shell.headerInfo(); } catch (Throwable ignored) {}
        if (info == null) info = "";
        int infoW = info.isEmpty() ? 0 : g.width(info) + 10;
        int room = closeX - 6 - sx;
        boolean showInfo = infoW > 0 && room - infoW >= 120;
        int sw = Math.max(60, Math.min(280, room - (showInfo ? infoW : 0)));
        search.draw(ui, sx, y0 + 6, sw, 14);
        if (!ui.isFocused(search) && state.query.isEmpty()) ui.tip(sx, y0 + 6, sw, 14, "§7Just start typing to search", "§7Finds settings in every category");
        if (showInfo) {
            int ix = closeX - 6 - infoW + 6;
            g.text(info, ix, y0 + 9, Theme.TEXT, false);
            List<String> tipLines = List.of();
            try { tipLines = shell.headerInfoTip(); } catch (Throwable ignored) {}
            if (tipLines != null && !tipLines.isEmpty()) ui.tip(ix, y0 + 5, infoW - 6, 14, tipLines);
        }
    }

    private Map<String, Integer> resultCounts = Map.of();

    private void drawSidebar() {
        Gfx g = ui.g;
        int sy = y0 + HEADER_H, sh = winH - HEADER_H;
        g.fill(x0, sy, x0 + sideW, y0 + winH, Theme.SIDEBAR);
        g.fill(x0 + sideW, sy, x0 + sideW + 1, y0 + winH, Theme.BORDER);

        // buttons at the foot
        List<FootButton> buttons = List.of();
        try { buttons = shell.buttons(); } catch (Throwable ignored) {}
        int by = y0 + winH - 4;
        for (int i = buttons.size() - 1; i >= 0; i--) {
            FootButton b = buttons.get(i);
            by -= 17;
            int bx = x0 + 5, bw = sideW - 10;
            boolean hov = ui.hover(bx, by, bw, 15);
            g.fill(bx, by, bx + bw, by + 15, hov ? Theme.BUTTON_HOVER : Theme.BUTTON);
            g.outline(bx, by, bw, 15, hov ? Theme.TEXT : Theme.alpha(b.color(), 0xCC));
            String t = Theme.fit(g, b.label(), bw - 6);
            g.text(t, bx + (bw - g.width(t)) / 2, by + 4, b.color(), false);
            if (b.tip() != null && !b.tip().isEmpty()) ui.tip(bx, by, bw, 15, "§7" + b.tip());
            ui.click(bx, by, bw, 15, (btn, mx, my) -> { if (btn == 0) b.action().run(); });
        }

        // the category list, in two groups: the main ones, then the ones pinned to the foot
        List<Category> main = new ArrayList<>(), pinned = new ArrayList<>();
        for (Category c : categories) if (c.available()) (c.pinnedBottom() ? pinned : main).add(c);
        int rowH = 17;
        int listTop = sy + 4, listBottom = by - 4 - pinned.size() * rowH - (pinned.isEmpty() ? 0 : 5);
        int listH = Math.max(rowH, listBottom - listTop);
        sideMax = Math.max(0, main.size() * rowH - listH);
        state.sidebarScroll = Math.max(0, Math.min(state.sidebarScroll, sideMax));
        ui.scroll(x0, listTop, sideW, listH, amt -> {
            if (sideMax <= 0) return false;
            state.sidebarScroll = Math.max(0, Math.min(sideMax, state.sidebarScroll - (int) Math.signum(amt) * rowH));
            return true;
        });
        ui.pushClip(x0, listTop, x0 + sideW, listTop + listH);
        int y = listTop - state.sidebarScroll;
        for (Category c : main) {
            if (ui.visible(y, y + rowH)) sideRow(c, y, rowH);
            y += rowH;
        }
        ui.popClip();
        if (sideMax > 0) {                                           // a slim marker that there is more
            int barH = Math.max(8, listH * listH / (main.size() * rowH));
            int barY = listTop + (listH - barH) * state.sidebarScroll / sideMax;
            g.fill(x0 + sideW - 3, barY, x0 + sideW - 1, barY + barH, Theme.SCROLL_THUMB);
        }
        if (!pinned.isEmpty()) {
            int py = listBottom + 3;
            g.fill(x0 + 6, py - 2, x0 + sideW - 6, py - 1, 0x30FFFFFF);
            for (Category c : pinned) {
                sideRow(c, py, rowH);
                py += rowH;
            }
        }
    }

    private void sideRow(Category c, int y, int rowH) {
        Gfx g = ui.g;
        boolean searching = !state.query.isBlank();
        boolean sel = searching ? c.id.equals(state.filter) : c.id.equals(state.category);
        boolean hov = ui.hover(x0 + 2, y, sideW - 4, rowH - 1);
        if (sel || hov) g.fill(x0 + 2, y, x0 + sideW - 2, y + rowH - 1, sel ? Theme.SELECTED : Theme.HOVER);
        if (sel) g.fill(x0 + 2, y, x0 + 4, y + rowH - 1, Theme.BORDER);
        g.text(c.icon, x0 + 8, y + 4, c.color, false);
        String tail = "";
        if (searching) {
            Integer n = resultCounts.get(c.id);
            tail = n == null ? "" : String.valueOf(n);
        }
        int tailW = tail.isEmpty() ? 0 : g.width(tail) + 4;
        String name = Theme.fit(g, c.name, sideW - 22 - tailW - 4);
        g.text((sel ? "§f" : searching && tail.isEmpty() ? "§8" : "§7") + name, x0 + 21, y + 4, Theme.TEXT, false);
        if (!tail.isEmpty()) g.text("§e" + tail, x0 + sideW - 5 - g.width(tail), y + 4, Theme.TEXT, false);
        if (!c.blurb().isEmpty()) ui.tip(x0 + 2, y, sideW - 4, rowH - 1, "§7" + c.blurb());
        ui.click(x0 + 2, y, sideW - 4, rowH - 1, (b, mx, my) -> {
            if (!state.query.isBlank()) {
                // while searching, a category narrows the results to itself; again to widen
                state.filter = c.id.equals(state.filter) ? null : c.id;
                state.scroll = 0;
            } else {
                select(c.id);
            }
        });
    }

    // ─── a category's page ───────────────────────────────────────────

    private void drawPages() {
        Gfx g = ui.g;
        resultCounts = Map.of();
        Category c = selected();
        ui.pushClip(cx - 2, cy, cx + cw + 2, cy + ch);
        int y = cy - state.scroll;
        if (c == null) {
            g.text("§7Nothing to show.", cx, y + 4, Theme.TEXT_DIM, false);
            ui.popClip();
            maxScroll = 0;
            return;
        }
        if (!c.blurb().isEmpty()) {
            for (String l : Theme.wrap(g, c.blurb(), cw - 4)) {
                g.text("§8" + l, cx + 2, y + 1, Theme.TEXT_FAINT, false);
                y += Theme.LINE;
            }
            y += 4;
        }
        if (c.page() != null) {
            try { y = c.page().draw(ui, cx, y, cw); } catch (Throwable t) { g.text("§cThis page could not be drawn: " + t, cx, y, Theme.BAD, false); y += 12; }
            y += 4;
        }
        int stickyY = Integer.MIN_VALUE, stickyEnd = 0;
        Section sticky = null;
        int stickyCount = 0;
        for (Section s : c.sections()) {
            if (!s.available()) continue;
            List<Setting<?>> rows = new ArrayList<>();
            for (Setting<?> st : s.settings()) {
                if (!st.listed(false)) continue;
                rows.add(st);
            }
            if (rows.isEmpty()) continue;
            if (s.id.equals(scrollToSection)) {
                state.scroll = Math.max(0, state.scroll + (y - cy));
                scrollToSection = null;
            }
            int headerY = y;
            boolean open = isOpen(s);
            sectionHeader(s, cx, y, cw, rows.size(), open, false);
            y += SECTION_H + 2;
            if (open) {
                if (!s.blurb().isEmpty()) {
                    for (String l : Theme.wrap(g, s.blurb(), cw - 8)) {
                        g.text("§8" + l, cx + 4, y, Theme.TEXT_FAINT, false);
                        y += Theme.LINE;
                    }
                    y += 2;
                }
                for (Setting<?> st : rows) {
                    int h = st.safeHeight(ui, cw);
                    if (ui.visible(y, y + h)) drawRow(st, cx, y, cw, h);
                    y += h;
                }
                if (headerY < cy && y > cy + SECTION_H + 4) { sticky = s; stickyY = headerY; stickyEnd = y; stickyCount = rows.size(); }
            }
            y += 6;
        }
        int contentH = y + state.scroll - cy;
        maxScroll = Math.max(0, contentH - ch + 8);
        // the header of the section being read stays at the top, so it can be folded from anywhere inside it
        if (sticky != null && stickyY != Integer.MIN_VALUE) {
            int pin = Math.min(cy, stickyEnd - SECTION_H - 2);
            g.fill(cx - 2, pin, cx + cw + 2, pin + SECTION_H + 1, Theme.BACKGROUND | 0xFF000000);
            final int target = stickyY + state.scroll - cy;
            sectionHeader(sticky, cx, pin, cw, stickyCount, true, true);
            final Section st = sticky;
            ui.click(cx, pin, cw, SECTION_H, (b, mx, my) -> { setOpen(st, false); state.scroll = Math.max(0, target); });
        }
        ui.popClip();
        state.scroll = Math.max(0, Math.min(state.scroll, maxScroll));
    }

    private void sectionHeader(Section s, int x, int y, int w, int count, boolean open, boolean pinned) {
        Gfx g = ui.g;
        boolean hov = ui.hover(x, y, w, SECTION_H);
        g.fill(x, y, x + w, y + SECTION_H, hov ? Theme.SECTION_HOVER : pinned ? 0xFF2C2C44 : Theme.SECTION);
        if (pinned) g.fill(x, y + SECTION_H, x + w, y + SECTION_H + 1, 0x60FFFFFF);
        g.text((open ? "§f▼ " : "§7▶ ") + "§e" + Theme.fit(g, s.title, w - 70), x + 4, y + 4, Theme.TEXT, false);
        String n = count + (count == 1 ? " setting" : " settings");
        g.text("§8" + n, x + w - 5 - g.width(n), y + 4, Theme.TEXT_FAINT, false);
        if (!pinned) ui.click(x, y, w, SECTION_H, (b, mx, my) -> setOpen(s, !isOpen(s)));
    }

    private void drawRow(Setting<?> st, int x, int y, int w, int h) {
        try {
            st.safeDraw(ui, x, y, w);
        } catch (Throwable t) {
            ui.g.text("§c" + st.label + ": could not be drawn (" + t + ")", x + 4, y + 4, Theme.BAD, false);
            return;
        }
        // a value that is not the default can be put back from here
        boolean changed;
        try { changed = !st.isDefault(); } catch (Throwable t) { changed = false; }
        if (changed && ui.hover(x, y, w, h - Setting.GAP)) {
            int lx = x + Setting.PAD + st.indent() * Setting.INDENT + ui.g.width(Theme.plain(st.label)) + 6;
            if (lx < x + w - 60) {
                boolean hov = ui.hover(lx - 1, y + 2, 11, 11);
                ui.g.text(hov ? "§e↺" : "§8↺", lx, y + 4, Theme.TEXT, false);
                ui.tip(lx - 1, y + 2, 11, 11, "§7Back to the default");
                ui.click(lx - 1, y + 2, 11, 11, (b, mx, my) -> { if (b == 0) st.reset(); });
            }
        }
    }

    // ─── search results ──────────────────────────────────────────────

    private void drawResults() {
        Gfx g = ui.g;
        if (!state.query.equals(hitsFor)) {
            hits = SettingsSearch.search(index, state.query);
            hitsFor = state.query;
        }
        ui.pushClip(cx - 2, cy, cx + cw + 2, cy + ch);
        int y = cy - state.scroll;

        // what can be shown, and how many each category has
        List<Setting<?>> rows = new ArrayList<>();
        Map<String, Integer> counts = new HashMap<>();
        for (SettingsSearch.Hit h : hits) {
            Setting<?> st = h.setting();
            Section sec = st.section();
            if (sec == null || !sec.available() || sec.category() == null || !sec.category().available()) continue;
            if (!st.listed(true)) continue;
            counts.merge(sec.category().id, 1, Integer::sum);
            if (state.filter != null && !sec.category().id.equals(state.filter)) continue;
            rows.add(st);
        }
        resultCounts = counts;
        shownResults = rows.size();
        if (state.filter != null && find(state.filter) != null) {
            String note = "§7Only in §f" + find(state.filter).name + "§7. ";
            g.text(note + "§eShow all", cx + 2, y + 2, Theme.TEXT, false);
            int lx = cx + 2 + g.width(note);
            ui.click(lx, y, g.width("Show all") + 4, 12, (b, mx, my) -> { state.filter = null; state.scroll = 0; });
            y += 14;
        }
        if (rows.isEmpty()) {
            g.text("§7No settings match §f\"" + Theme.fit(g, state.query, cw - 140) + "§f\"", cx + 2, y + 6, Theme.TEXT, false);
            y += 20;
            List<String> sug = SettingsSearch.suggestions(index, state.query);
            if (!sug.isEmpty()) {
                g.text("§7Did you mean", cx + 2, y, Theme.TEXT_DIM, false);
                int sx = cx + 2 + g.width("Did you mean") + 6;
                for (String s : sug) {
                    int w = g.width(s) + 8;
                    boolean hov = ui.hover(sx, y - 2, w, 12);
                    g.fill(sx, y - 2, sx + w, y + 10, hov ? Theme.BUTTON_HOVER : Theme.BUTTON);
                    g.text(s, sx + 4, y, Theme.TITLE, false);
                    ui.click(sx, y - 2, w, 12, (b, mx, my) -> setQuery(s));
                    sx += w + 4;
                }
                y += 16;
            }
        }
        Section last = null;
        for (Setting<?> st : rows) {
            Section sec = st.section();
            if (sec != last) {
                last = sec;
                y += 3;
                String crumb = sec.category().name + " › " + sec.title;
                boolean hov = ui.hover(cx, y, cw, 11);
                g.text((hov ? "§e" : "§8") + Theme.fit(g, crumb, cw - 6), cx + 3, y + 1, Theme.TEXT, false);
                g.fill(cx + 6 + g.width(Theme.fit(g, crumb, cw - 6)), y + 5, cx + cw, y + 6, 0x20FFFFFF);
                final Section target = sec;
                ui.tip(cx, y, cw, 11, "§7Open this section");
                ui.click(cx, y, cw, 11, (b, mx, my) -> navigate(target.category().id, target.id));
                y += 12;
            }
            int h = st.safeHeight(ui, cw);
            if (ui.visible(y, y + h)) drawRow(st, cx, y, cw, h);
            y += h;
        }
        y += 4;
        int contentH = y + state.scroll - cy;
        maxScroll = Math.max(0, contentH - ch + 8);
        ui.popClip();
        state.scroll = Math.max(0, Math.min(state.scroll, maxScroll));
    }

    // ─── scrolling, footer ───────────────────────────────────────────

    private void scrollBy(int px) {
        state.scroll = Math.max(0, Math.min(maxScroll, state.scroll + px));
    }

    private void drawScrollbar() {
        if (maxScroll <= 0) return;
        Gfx g = ui.g;
        int sbX = x0 + winW - 8, top = cy, bottom = cy + ch, track = bottom - top;
        g.fill(sbX, top, sbX + 4, bottom, 0x40FFFFFF);
        int thumbH = Math.max(16, (int) ((long) track * track / (track + maxScroll)));
        int thumbY = top + (int) ((long) (track - thumbH) * state.scroll / maxScroll);
        boolean hov = ui.hover(sbX - 3, top, 10, track);
        g.fill(sbX, thumbY, sbX + 4, thumbY + thumbH, hov || ui.dragging() ? Theme.SCROLL_THUMB_HOT : Theme.SCROLL_THUMB);
        final int fTop = top, fTrack = track, fThumb = thumbH;
        ui.click(sbX - 3, top, 10, track, (b, mx, my) -> ui.drag((dx, dy) -> {
            double share = (dy - fTop - fThumb / 2.0) / Math.max(1, fTrack - fThumb);
            state.scroll = (int) Math.round(Math.max(0, Math.min(1, share)) * maxScroll);
        }));
    }

    private void drawFooter() {
        Gfx g = ui.g;
        int fy = y0 + winH - FOOTER_H;
        g.fill(x0 + sideW + 1, fy, x0 + winW, fy + 1, 0x40FFFFFF);
        int tx = x0 + sideW + 8, ty = fy + 5;
        boolean toasting = !toast.isEmpty() && System.currentTimeMillis() < toastUntil;
        String ver = "";
        try { ver = shell.version(); } catch (Throwable ignored) {}
        int verW = g.width(ver);
        if (toasting) {
            g.text(Theme.fit(g, "§a" + toast, winW - sideW - 24 - verW), tx, ty, Theme.GOOD, false);
        } else if (!state.query.isBlank()) {
            g.text("§7" + shownResults + (shownResults == 1 ? " result" : " results") + " §8· Esc clears the search", tx, ty, Theme.TEXT_DIM, false);
        } else {
            String credit = "Made by Ducke420";
            g.text("§7" + credit, tx, ty, Theme.TEXT_DIM, false);
            ui.tip(tx, ty - 2, g.width(credit), 12, "§dIDontIRLTrade was here");
        }
        g.text("§8" + ver, x0 + winW - 6 - verW, ty, Theme.TEXT_FAINT, false);
    }

    // ─── events the screen passes on ─────────────────────────────────

    /** A key press. False when the screen should treat it itself (Escape with nothing to clear closes it). */
    public boolean key(int key, int mods) {
        if (ui.keyDown(key, mods)) return true;
        if (key == Keys.ESCAPE) {
            if (!state.query.isEmpty()) { clearSearch(); return true; }
            return false;
        }
        if (Keys.ctrl(mods) && key == Keys.F) { focusSearch(); return true; }
        switch (key) {
            case Keys.UP -> { scrollBy(-24); return true; }
            case Keys.DOWN -> { scrollBy(24); return true; }
            case Keys.PAGE_UP -> { scrollBy(-(ch - 30)); return true; }
            case Keys.PAGE_DOWN -> { scrollBy(ch - 30); return true; }
            case Keys.HOME -> { state.scroll = 0; return true; }
            case Keys.END -> { state.scroll = maxScroll; return true; }
            default -> { return false; }
        }
    }

    /** A typed character: goes to the field being typed in, else starts a search. */
    public boolean typed(String ch) {
        if (ui.charTyped(ch)) return true;
        if (ch == null || ch.isBlank() || ui.capturing() || ui.popup() != null) return false;
        ui.focus(search);
        search.insert(ch);
        return true;
    }

    public int maxScroll() { return maxScroll; }

    public State state() { return state; }
}
