package com.duckeslayer.config.ui;

/**
 * Everything the settings screen draws goes through this, and nothing in the settings
 * framework touches Minecraft's drawing classes directly. In the game it is backed by
 * the real graphics and font ({@code McGfx}); in tests it is backed by a recorder with a
 * fixed-width font, which is what lets the whole screen (layout, clicks, search) be
 * exercised without the game running.
 *
 * <p>Colours are ARGB. Text may carry legacy section-sign colour codes; {@link #width}
 * measures it as drawn (codes take no room).
 */
public interface Gfx {

    void fill(int x0, int y0, int x1, int y1, int argb);

    void text(String s, int x, int y, int argb, boolean shadow);

    int width(String s);

    /** Limits drawing to a rectangle until the matching {@link #popClip}. Clips nest (the result is the overlap). */
    void pushClip(int x0, int y0, int x1, int y1);

    void popClip();

    /** Scales what is drawn until the matching {@link #popScale}, keeping the point (px, py) where it is. */
    void pushScale(float scale, float px, float py);

    void popScale();

    /**
     * The game's own graphics object, for the few widgets that must draw something only
     * the game can (an item icon, a player model). Null outside the game: check it.
     */
    default Object raw() { return null; }

    // ─── conveniences built on the above ─────────────────────────────

    default void text(String s, int x, int y, int argb) { text(s, x, y, argb, false); }

    default void centered(String s, int cx, int y, int argb) { text(s, cx - width(s) / 2, y, argb, false); }

    default void right(String s, int rightX, int y, int argb) { text(s, rightX - width(s), y, argb, false); }

    /** A one-pixel outline just inside the rectangle. */
    default void outline(int x, int y, int w, int h, int argb) {
        if (w <= 0 || h <= 0) return;
        fill(x, y, x + w, y + 1, argb);
        fill(x, y + h - 1, x + w, y + h, argb);
        fill(x, y, x + 1, y + h, argb);
        fill(x + w - 1, y, x + w, y + h, argb);
    }
}
