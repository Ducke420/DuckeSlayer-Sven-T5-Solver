package com.duckeslayer.config.ui;

import java.util.function.Consumer;
import java.util.function.IntPredicate;

/**
 * A one-line text field: caret, selection, clipboard, Home/End, word-free and simple.
 * It is fed real key and character events by the screen (the old screen polled the
 * keyboard every frame and could only produce US-layout letters, digits and a few
 * symbols, which is why its search box dropped characters).
 *
 * <p>The owner keeps one instance per field, calls {@link #draw} every frame, and reads
 * {@link #text()} or listens with {@link #onChange}.
 */
public final class TextInput {

    private String text = "";
    private int cursor, anchor;            // the selection runs between the two
    private int offset;                    // pixels scrolled to the left
    public int maxLength = 256;
    public String placeholder = "";
    /** Which characters may be typed or pasted (by code point). Default: anything printable. */
    public IntPredicate allowed = cp -> cp >= 32 && cp != 127;
    public Consumer<String> onChange;
    public Consumer<String> onEnter;
    /** A search box: the first Escape empties it, the second stops typing. */
    public boolean escapeClears;
    private Ui.Host clip;

    public String text() { return text; }

    /** Replaces the text without telling {@link #onChange}: for showing a value that changed elsewhere. */
    public TextInput setText(String s) {
        text = s == null ? "" : s;
        if (text.length() > maxLength) text = text.substring(0, maxLength);
        cursor = anchor = text.length();
        offset = 0;
        return this;
    }

    /** Shows a stored value unless the user is in the middle of typing here. */
    public void sync(Ui ui, String stored) {
        if (!ui.isFocused(this) && !text.equals(stored == null ? "" : stored)) setText(stored);
    }

    public boolean isEmpty() { return text.isEmpty(); }

    public void selectAll() { anchor = 0; cursor = text.length(); }

    void blur() { anchor = cursor; }

    /** Escape was pressed while typing here. True to keep typing (the text was just cleared). */
    boolean escape() {
        if (escapeClears && !text.isEmpty()) {
            replaceAll("");
            return true;
        }
        return false;
    }

    private void changed() { if (onChange != null) onChange.accept(text); }

    private void replaceAll(String s) {
        text = s;
        cursor = anchor = text.length();
        changed();
    }

    private int selStart() { return Math.min(cursor, anchor); }

    private int selEnd() { return Math.max(cursor, anchor); }

    private boolean hasSelection() { return cursor != anchor; }

    private String clean(String s) {
        StringBuilder sb = new StringBuilder();
        s.codePoints().forEach(cp -> { if (allowed.test(cp)) sb.appendCodePoint(cp); });
        return sb.toString();
    }

    /** Puts text where the caret is, replacing the selection. Returns true when anything changed. */
    public boolean insert(String raw) {
        String s = clean(raw == null ? "" : raw.replace("\r", "").replace("\n", " ").replace("\t", " "));
        int a = selStart(), b = selEnd();
        int room = maxLength - (text.length() - (b - a));
        if (room <= 0 && s.length() > 0) s = "";
        if (s.length() > room) s = s.substring(0, Math.max(0, room));
        if (s.isEmpty() && a == b) return false;
        text = text.substring(0, a) + s + text.substring(b);
        cursor = anchor = a + s.length();
        changed();
        return true;
    }

    private void delete(int from, int to) {
        from = Math.max(0, from);
        to = Math.min(text.length(), to);
        if (to <= from) return;
        text = text.substring(0, from) + text.substring(to);
        cursor = anchor = from;
        changed();
    }

    private void move(int to, boolean extend) {
        cursor = Math.max(0, Math.min(text.length(), to));
        if (!extend) anchor = cursor;
    }

    boolean type(String ch) {
        if (ch == null || ch.isEmpty()) return false;
        insert(ch);
        return true;
    }

    boolean key(Ui ui, int key, int mods) {
        boolean ctrl = Keys.ctrl(mods), shift = Keys.shift(mods);
        if (ctrl) {
            switch (key) {
                case Keys.A -> { selectAll(); return true; }
                case Keys.C -> { if (hasSelection()) ui.host.setClipboard(text.substring(selStart(), selEnd())); return true; }
                case Keys.X -> {
                    if (hasSelection()) { ui.host.setClipboard(text.substring(selStart(), selEnd())); delete(selStart(), selEnd()); }
                    return true;
                }
                case Keys.V -> { String c = ui.host.clipboard(); if (c != null) insert(c); return true; }
                default -> { }
            }
        }
        switch (key) {
            case Keys.BACKSPACE -> {
                if (hasSelection()) delete(selStart(), selEnd());
                else if (ctrl) delete(wordStart(cursor), cursor);
                else delete(cursor - 1, cursor);
                return true;
            }
            case Keys.DELETE -> {
                if (hasSelection()) delete(selStart(), selEnd());
                else delete(cursor, cursor + 1);
                return true;
            }
            case Keys.LEFT -> { move(!shift && hasSelection() ? selStart() : ctrl ? wordStart(cursor) : cursor - 1, shift); return true; }
            case Keys.RIGHT -> { move(!shift && hasSelection() ? selEnd() : ctrl ? wordEnd(cursor) : cursor + 1, shift); return true; }
            case Keys.HOME -> { move(0, shift); return true; }
            case Keys.END -> { move(text.length(), shift); return true; }
            case Keys.ENTER, Keys.KP_ENTER -> {
                if (onEnter != null) onEnter.accept(text);
                ui.focus(null);
                return true;
            }
            case Keys.TAB -> { ui.focus(null); return true; }
            default -> { }
        }
        // every other key belongs to the field while it has focus, so typing "e" does not close the screen
        return true;
    }

    private int wordStart(int i) {
        while (i > 0 && text.charAt(i - 1) == ' ') i--;
        while (i > 0 && text.charAt(i - 1) != ' ') i--;
        return i;
    }

    private int wordEnd(int i) {
        while (i < text.length() && text.charAt(i) != ' ') i++;
        while (i < text.length() && text.charAt(i) == ' ') i++;
        return i;
    }

    /** What is drawn: the text itself, with the section sign shown as an ampersand so it cannot swallow the next letter. */
    private String shown() { return text.replace('§', '&'); }

    private int indexAt(Gfx g, int px) {
        String s = shown();
        int best = 0, bestD = Integer.MAX_VALUE;
        for (int i = 0; i <= s.length(); i++) {
            int d = Math.abs(g.width(s.substring(0, i)) - px);
            if (d < bestD) { bestD = d; best = i; }
        }
        return best;
    }

    /** Draws the field and registers its clicks. Height 14 suits one line of text. */
    public void draw(Ui ui, int x, int y, int w, int h) {
        Gfx g = ui.g;
        boolean focused = ui.isFocused(this);
        boolean hov = ui.hover(x, y, w, h);
        g.fill(x, y, x + w, y + h, Theme.FIELD);
        g.outline(x, y, w, h, focused ? Theme.FOCUS : hov ? 0xFF8888AA : Theme.FIELD_BORDER);
        int ix = x + 4, iw = w - 8, ty = y + (h - 8) / 2;
        String s = shown();
        if (cursor > s.length()) cursor = s.length();
        if (anchor > s.length()) anchor = s.length();

        // keep the caret inside the visible part
        int caretPx = g.width(s.substring(0, cursor));
        if (!focused) offset = 0;
        else {
            if (caretPx - offset > iw - 2) offset = caretPx - iw + 2;
            if (caretPx - offset < 0) offset = caretPx;
            offset = Math.max(0, Math.min(offset, Math.max(0, g.width(s) - iw + 2)));
        }

        ui.pushClip(ix, y + 1, ix + iw, y + h - 1);
        if (s.isEmpty() && !focused) {
            g.text(Theme.fit(g, placeholder, iw), ix, ty, Theme.TEXT_FAINT, false);
        } else {
            if (focused && hasSelection()) {
                int a = g.width(s.substring(0, selStart())) - offset, b = g.width(s.substring(0, selEnd())) - offset;
                g.fill(ix + a, y + 2, ix + b, y + h - 2, 0xFF3366CC);
            }
            g.text(s, ix - offset, ty, Theme.TEXT, false);
            if (focused && (ui.now / 500) % 2 == 0) {
                int cx = ix + caretPx - offset;
                g.fill(cx, y + 2, cx + 1, y + h - 2, Theme.TEXT);
            }
        }
        ui.popClip();

        final int fx = ix;
        ui.click(x, y, w, h, (button, mx, my) -> {
            boolean was = ui.isFocused(this);
            ui.focus(this);
            int idx = indexAt(ui.g, mx - fx + offset);
            if (button == 1) {                                   // right click: empty the field
                if (!text.isEmpty()) replaceAll("");
                return;
            }
            if (was && ui.host.shiftDown()) cursor = idx;
            else cursor = anchor = idx;
            ui.drag((dx, dy) -> cursor = indexAt(ui.g, dx - fx + offset));
        });
    }
}
