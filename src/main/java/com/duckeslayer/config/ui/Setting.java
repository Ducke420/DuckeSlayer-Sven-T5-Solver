package com.duckeslayer.config.ui;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * One row of the settings screen: a label, a description, and a control on the right.
 * Every setting of the mod is declared once as one of these (see the classes in
 * {@code defs}); the screen lays them out and the search finds them, and the skill
 * switches hide them, without any of that being written again per setting.
 *
 * <p>The modifier methods return the setting itself, so a declaration reads as one
 * expression: {@code Toggle.of("key", true, "Label", "What it does").keywords("x").requires(parent)}.
 *
 * @param <T> the concrete row type, so the modifiers keep returning it
 */
public abstract class Setting<T extends Setting<T>> {

    public final String label;
    public String description;
    private final List<String> keywords = new ArrayList<>();
    private final List<String> keys = new ArrayList<>();
    private BooleanSupplier shown;
    private Toggle parent;
    private int indent;
    private String note;

    // filled in when the row is added to a section
    Section section;

    // wrapped description, remembered per width
    private int wrapW = -1;
    private List<String> wrapLines = List.of();

    protected Setting(String label, String description) {
        this.label = label == null ? "" : label;
        this.description = description == null ? "" : description;
    }

    @SuppressWarnings("unchecked")
    protected final T self() { return (T) this; }

    // ─── declaring ───────────────────────────────────────────────────

    /** Extra words the search should find this row by (synonyms, abbreviations, the old tab's name). */
    public T keywords(String... words) {
        keywords.addAll(Arrays.asList(words));
        return self();
    }

    /** Shows the row only while the condition holds (an unlock, another mod being installed). */
    public T showIf(BooleanSupplier condition) {
        shown = condition;
        return self();
    }

    /**
     * Makes this a sub-setting of a switch: indented under it, and listed only while
     * that switch is on. A search still finds it, marked as needing its parent.
     */
    public T requires(Toggle parentSwitch) {
        parent = parentSwitch;
        indent = parentSwitch == null ? 0 : parentSwitch.indent() + 1;
        return self();
    }

    /** Indents the row without tying it to a switch. */
    public T indent(int levels) {
        indent = Math.max(0, levels);
        return self();
    }

    /** A config key this row reads or writes, beyond the one it was created with: for the search and for resets. */
    public T key(String... more) {
        for (String k : more) if (k != null && !k.isEmpty() && !keys.contains(k)) keys.add(k);
        return self();
    }

    /** A short remark shown after the description in a fainter colour (a command, a caveat). */
    public T note(String text) {
        note = text;
        wrapW = -1;
        return self();
    }

    // ─── what the screen asks ────────────────────────────────────────

    public List<String> keywords() { return keywords; }

    public List<String> keys() { return keys; }


    public Toggle parent() { return parent; }

    public int indent() { return indent; }

    public Section section() { return section; }

    /** True when the row's own condition holds, whatever its parent says. */
    public boolean available() {
        if (shown == null) return true;
        try { return shown.getAsBoolean(); } catch (Throwable t) { return true; }
    }

    /**
     * Whether the row is listed. While browsing, a sub-setting hides with its switch
     * off; while searching it is listed anyway, so a search never comes up empty for
     * something that exists.
     */
    public boolean listed(boolean searching) {
        if (!available()) return false;
        for (Toggle p = parent; p != null; p = p.parent()) {
            if (!p.available()) return false;
            if (!searching && !p.get()) return false;
        }
        return true;
    }

    /** True when a switch this row depends on is off: its control is drawn faint. */
    public boolean parentOff() {
        for (Toggle p = parent; p != null; p = p.parent()) if (!p.get()) return true;
        return false;
    }

    /** True when the stored value is the default. Rows that cannot tell say true. */
    public boolean isDefault() { return true; }

    /** Puts the default back. Rows without one do nothing. */
    public void reset() {}

    // ─── layout shared by every row ──────────────────────────────────

    public static final int PAD = 5, GAP = 2, MIN_H = 20, INDENT = 10;

    /** How wide the control on the right is, so the text knows where to wrap. */
    protected abstract int controlWidth(Ui ui);

    /** Extra height under the text, for a control that opens downward (a colour picker). */
    protected int extraHeight(Ui ui, int width) { return 0; }

    protected final List<String> descLines(Ui ui, int width) {
        int textW = width - PAD * 2 - indent * INDENT - controlWidth(ui) - 8;
        if (textW != wrapW) {
            wrapW = textW;
            String d = description;
            if (note != null && !note.isEmpty()) d = d.isEmpty() ? "§8" + note : d + " §8" + note;
            wrapLines = Theme.wrap(ui.g, d, textW);
        }
        return wrapLines;
    }

    /** The row's height at a width, including the gap to the next row. */
    public int height(Ui ui, int width) {
        int text = 4 + 9 + descLines(ui, width).size() * Theme.LINE + 3;
        return Math.max(MIN_H, text) + extraHeight(ui, width) + GAP;
    }

    /** Draws the row and registers its clicks. The row owns the rectangle x, y, width, height(ui, width) - GAP. */
    public abstract void draw(Ui ui, int x, int y, int width);

    private boolean failureLogged;

    private void failed(Throwable t) {
        if (failureLogged) return;
        failureLogged = true;
        System.out.println("[DuckeAddons/Settings] the row \"" + label + "\" could not be shown: " + t);
    }

    /** {@link #height} that cannot throw: a row that fails gets one line, where {@link #safeDraw} says so. */
    public final int safeHeight(Ui ui, int width) {
        try {
            int h = height(ui, width);
            return h < GAP ? MIN_H + GAP : h;
        } catch (Throwable t) {
            failed(t);
            return MIN_H + GAP;
        }
    }

    /**
     * {@link #draw} that cannot throw, so that one row whose feature misbehaves never
     * takes the whole screen down with it: the row is replaced by a line saying so.
     */
    public final void safeDraw(Ui ui, int x, int y, int width) {
        int depth = ui.clipDepth();
        try {
            draw(ui, x, y, width);
        } catch (Throwable t) {
            failed(t);
            while (ui.clipDepth() > depth) ui.popClip();
            ui.g.fill(x, y, x + width, y + MIN_H, Theme.ROW);
            ui.g.text("§c" + Theme.fit(ui.g, label + " could not be shown (see the log)", Math.max(20, width - PAD * 2)), x + PAD, y + 6, Theme.TEXT, false);
        }
    }

    /**
     * Draws what every row has (background, indent rule, label with the searched words
     * marked, description) and returns where the control goes: {x, y of the text block's
     * vertical middle, width}. The caller draws its control there.
     */
    protected final int[] frame(Ui ui, int x, int y, int width) {
        Gfx g = ui.g;
        int h = height(ui, width) - GAP;
        int baseH = h - extraHeight(ui, width);
        boolean hov = ui.hover(x, y, width, h);
        g.fill(x, y, x + width, y + h, hov ? Theme.ROW_HOVER : Theme.ROW);
        int ix = x + PAD + indent * INDENT;
        if (indent > 0) g.fill(ix - 6, y + 2, ix - 5, y + baseH - 2, 0x60FFFFFF);
        int cw = controlWidth(ui);
        int textW = width - PAD * 2 - indent * INDENT - cw - 8;
        boolean faint = parentOff();
        String shownLabel = mark(Theme.fit(g, label, textW), ui.highlight, faint ? "§7" : "§f");
        g.text(shownLabel, ix, y + 4, Theme.TEXT, false);
        int ty = y + 4 + 10;
        for (String line : descLines(ui, width)) {
            g.text("§7" + line, ix, ty, Theme.TEXT_DIM, false);
            ty += Theme.LINE;
        }
        if (faint && parent != null) ui.tip(ix, y, Math.max(20, textW), baseH, "§7Needs §f" + parent.label + " §7switched on");
        return new int[]{x + width - PAD - cw, y + baseH / 2, cw};
    }

    /** The label with each searched word shown in gold. */
    public static String mark(String text, List<String> words, String base) {
        if (words == null || words.isEmpty()) return base + text;
        String lower = text.toLowerCase(java.util.Locale.ROOT);
        boolean[] hit = new boolean[text.length()];
        boolean any = false;
        for (String w : words) {
            if (w.isEmpty()) continue;
            for (int i = lower.indexOf(w); i >= 0; i = lower.indexOf(w, i + 1)) {
                for (int j = i; j < i + w.length() && j < hit.length; j++) hit[j] = true;
                any = true;
            }
        }
        if (!any) return base + text;
        StringBuilder sb = new StringBuilder(base);
        boolean on = false;
        for (int i = 0; i < text.length(); i++) {
            if (hit[i] != on) { sb.append(hit[i] ? "§6" : base); on = hit[i]; }
            sb.append(text.charAt(i));
        }
        return sb.toString();
    }

    /** Runs a change listener without letting it break the screen: a feature that throws must not eat the click. */
    protected static void safely(Runnable r) {
        try { r.run(); } catch (Throwable t) {
            System.out.println("[DuckeAddons/Settings] change handler failed: " + t);
        }
    }

    @Override
    public String toString() { return getClass().getSimpleName() + "[" + label + "]"; }
}
