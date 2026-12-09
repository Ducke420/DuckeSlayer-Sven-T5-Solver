package com.duckeslayer.config.ui;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * What a row draws with, and where it says what can be clicked. One lives for the life
 * of the settings screen; {@link #begin} starts each frame.
 *
 * <h3>Why clicks are registered while drawing</h3>
 * The old screen drew each tab in one method and handled its clicks in a second method
 * that had to repeat the same layout arithmetic; whenever the two drifted apart a row
 * stopped responding. Here a row registers its clickable rectangles in the same code
 * that draws them ({@link #click}, {@link #scroll}, {@link #tip}), and the screen sends
 * each mouse event to the rectangles of the frame just drawn. What is on screen is what
 * is clickable, by construction.
 *
 * <p>Rectangles are cut to the current clip, so a row scrolled out of the list cannot
 * be clicked through the header. Later registrations lie on top of earlier ones.
 */
public final class Ui {

    /** A click on a registered rectangle: button 0 left, 1 right, 2 middle. */
    @FunctionalInterface
    public interface Click { void click(int button, int mx, int my); }

    /** Mouse wheel over a registered rectangle; return true when it was used. */
    @FunctionalInterface
    public interface Scroll { boolean scroll(double amount); }

    /** A drag in progress: started from a click handler with {@link Ui#drag}, fed until the button is released. */
    public interface Drag {
        void move(int mx, int my);
        default void end() {}
    }

    /** Takes the very next key or mouse press, whatever it is: how a key binding is recorded. */
    public interface Capture {
        void key(int key, int mods);
        void mouse(int button);
    }

    /** What the screen provides to rows. */
    public interface Host {
        String clipboard();
        void setClipboard(String s);
        boolean shiftDown();
        boolean ctrlDown();
        /** Jump to a category (and a section in it; null for the top). */
        void navigate(String categoryId, String sectionId);
        /** A short line shown at the bottom of the screen for a few seconds. */
        void toast(String message);
        /** The set of rows changed (a skill was switched, a config was imported): build the lists again. */
        void rebuild();
        /** The settings screen itself, to pass as the parent of a screen opened from a row. Null in tests. */
        Object screen();
        int screenWidth();
        int screenHeight();
    }

    private record Region(int x0, int y0, int x1, int y1, int layer, Click click, Scroll scroll, List<String> tip) {
        boolean has(int mx, int my) { return mx >= x0 && mx < x1 && my >= y0 && my < y1; }
    }

    public final Gfx g;
    public final Host host;
    public int mx, my;
    public long now;
    /** Lower-case words being searched for, so rows can mark them in their labels; empty when not searching. */
    public List<String> highlight = List.of();

    private final List<Region> regions = new ArrayList<>();
    private final ArrayDeque<int[]> clips = new ArrayDeque<>();
    private int layer;                 // 0 the page, 1 a popup above it
    private Popup popup, popupNext;
    private boolean popupChanged;
    private Drag drag;
    private TextInput focus;
    private boolean focusTouched;
    private Capture capture;

    public Ui(Gfx g, Host host) {
        this.g = g;
        this.host = host;
    }

    // ─── the frame ───────────────────────────────────────────────────

    public void begin(int mx, int my) {
        this.mx = mx;
        this.my = my;
        this.now = System.currentTimeMillis();
        regions.clear();
        clips.clear();
        layer = 0;
        if (popupChanged) { popup = popupNext; popupNext = null; popupChanged = false; }
        if (drag != null) drag.move(mx, my);
    }

    /** Draws the open popup, if any, above everything registered so far. Call once, after the page. */
    public void drawPopup() {
        if (popup == null) return;
        layer = 1;
        clips.clear();
        popup.draw(this);
        layer = 0;
    }

    /** The first tooltip under the mouse, or null. Call after everything is drawn. */
    public List<String> tooltipAt() {
        if (drag != null) return null;
        boolean pop = popup != null;
        for (int i = regions.size() - 1; i >= 0; i--) {
            Region r = regions.get(i);
            if (pop && r.layer == 0) continue;
            if (r.tip != null && r.has(mx, my)) return r.tip;
        }
        return null;
    }

    // ─── clipping ────────────────────────────────────────────────────

    public void pushClip(int x0, int y0, int x1, int y1) {
        int[] c = clips.peek();
        if (c != null) {
            x0 = Math.max(x0, c[0]); y0 = Math.max(y0, c[1]);
            x1 = Math.min(x1, c[2]); y1 = Math.min(y1, c[3]);
        }
        clips.push(new int[]{x0, y0, Math.max(x0, x1), Math.max(y0, y1)});
        g.pushClip(x0, y0, Math.max(x0, x1), Math.max(y0, y1));
    }

    public void popClip() {
        if (!clips.isEmpty()) clips.pop();
        g.popClip();
    }

    /** How many clips are open: lets a caller close the ones a failed row left behind. */
    public int clipDepth() { return clips.size(); }

    /** True when any part of the rows between y0 and y1 can be seen: rows outside need not be drawn. */
    public boolean visible(int y0, int y1) {
        int[] c = clips.peek();
        return c == null || (y1 > c[1] && y0 < c[3]);
    }

    private int[] cut(int x, int y, int w, int h) {
        int x0 = x, y0 = y, x1 = x + w, y1 = y + h;
        int[] c = clips.peek();
        if (c != null) {
            x0 = Math.max(x0, c[0]); y0 = Math.max(y0, c[1]);
            x1 = Math.min(x1, c[2]); y1 = Math.min(y1, c[3]);
        }
        return x1 > x0 && y1 > y0 ? new int[]{x0, y0, x1, y1} : null;
    }

    // ─── what rows register ──────────────────────────────────────────

    /** True when the mouse is over the rectangle, the rectangle is not clipped away there, and no popup covers it. */
    public boolean hover(int x, int y, int w, int h) {
        if (popup != null && layer == 0) return false;
        if (drag != null) return false;
        int[] r = cut(x, y, w, h);
        return r != null && mx >= r[0] && mx < r[2] && my >= r[1] && my < r[3];
    }

    public void click(int x, int y, int w, int h, Click handler) {
        int[] r = cut(x, y, w, h);
        if (r != null) regions.add(new Region(r[0], r[1], r[2], r[3], layer, handler, null, null));
    }

    public void scroll(int x, int y, int w, int h, Scroll handler) {
        int[] r = cut(x, y, w, h);
        if (r != null) regions.add(new Region(r[0], r[1], r[2], r[3], layer, null, handler, null));
    }

    public void tip(int x, int y, int w, int h, String... lines) {
        tip(x, y, w, h, Arrays.asList(lines));
    }

    public void tip(int x, int y, int w, int h, List<String> lines) {
        if (lines == null || lines.isEmpty()) return;
        int[] r = cut(x, y, w, h);
        if (r != null) regions.add(new Region(r[0], r[1], r[2], r[3], layer, null, null, lines));
    }

    /** From inside a click handler: keep receiving the mouse until the button is released. */
    public void drag(Drag d) {
        drag = d;
        if (d != null) d.move(mx, my);
    }

    public boolean dragging() { return drag != null; }

    /** The next key or mouse press goes to this and nowhere else. Null stops waiting. */
    public void capture(Capture c) { capture = c; }

    public boolean capturing() { return capture != null; }

    /** Starts typing in a field (null stops). A field's own click handler calls this even when it already has focus. */
    public void focus(TextInput t) {
        if (focus != null && focus != t) focus.blur();
        focus = t;
        focusTouched = true;
    }

    public TextInput focused() { return focus; }

    public boolean isFocused(TextInput t) { return t != null && focus == t; }

    /** Opens a popup above the page from the next frame on; null closes the open one. */
    public void popup(Popup p) {
        popupNext = p;
        popupChanged = true;
    }

    public Popup popup() { return popupChanged ? popupNext : popup; }

    // ─── events from the screen ──────────────────────────────────────

    /** A mouse press. True when something took it. */
    public boolean mouseDown(int button, int x, int y) {
        mx = x;
        my = y;
        if (capture != null) {
            Capture c = capture;
            capture = null;
            c.mouse(button);
            return true;
        }
        boolean pop = popup != null;
        for (int i = regions.size() - 1; i >= 0; i--) {
            Region r = regions.get(i);
            if (r.click == null || !r.has(x, y)) continue;
            if (pop && r.layer == 0) break;              // the page under a popup: not clickable
            focusTouched = false;
            r.click.click(button, x, y);
            if (!focusTouched && focus != null) focus(null);   // a click that is not on a text field ends typing
            return true;
        }
        if (pop) { popup(null); return true; }           // a click outside the popup closes it
        if (focus != null) focus(null);
        return false;
    }

    public void mouseUp() {
        if (drag != null) {
            Drag d = drag;
            drag = null;
            d.end();
        }
    }

    public void mouseMove(int x, int y) {
        mx = x;
        my = y;
        if (drag != null) drag.move(x, y);
    }

    public boolean mouseScroll(int x, int y, double amount) {
        boolean pop = popup != null;
        for (int i = regions.size() - 1; i >= 0; i--) {
            Region r = regions.get(i);
            if (r.scroll == null || !r.has(x, y)) continue;
            if (pop && r.layer == 0) continue;
            if (r.scroll.scroll(amount)) return true;
        }
        return false;
    }

    /** A key press: goes to the popup, then to the text field being typed in. True when it was used. */
    public boolean keyDown(int key, int mods) {
        if (capture != null) {
            if (Keys.isModifier(key)) return true;        // wait for a real key
            Capture c = capture;
            capture = null;
            c.key(key, mods);
            return true;
        }
        if (popup != null) {
            if (key == Keys.ESCAPE) { popup(null); return true; }
            if (popup.key(this, key, mods)) return true;
        }
        if (focus != null) {
            if (key == Keys.ESCAPE) {
                boolean search = focus.escapeClears;
                boolean kept = focus.escape();
                if (kept) return true;                 // the text was cleared; typing goes on
                focus(null);
                return !search;                        // a text field swallows the key; an empty search box lets the screen close
            }
            return focus.key(this, key, mods);
        }
        return false;
    }

    public boolean charTyped(String ch) {
        if (focus != null) return focus.type(ch);
        return false;
    }

    /** Ends whatever is in progress (typing, a drag, a popup): the page under it is about to change. */
    public void reset() {
        if (drag != null) { Drag d = drag; drag = null; d.end(); }
        focus(null);
        capture = null;
        popup = null;
        popupNext = null;
        popupChanged = false;
    }
}
