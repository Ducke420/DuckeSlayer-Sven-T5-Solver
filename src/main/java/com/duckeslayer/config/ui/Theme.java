package com.duckeslayer.config.ui;

import java.util.ArrayList;
import java.util.List;

/**
 * The settings screen's colours and the small drawing pieces every row shares. The
 * palette is the one the old screen used (dark navy panels, pink border, purple
 * selection, green and red switches), so the redesign reads as the same mod.
 */
public final class Theme {

    private Theme() {}

    // the old screen's palette, unchanged
    public static final int BACKGROUND = 0xE0101020;
    public static final int BORDER = 0xFFFF55FF;
    public static final int HEADER = 0xFF202040;
    public static final int SIDEBAR = 0xFF181830;
    public static final int SELECTED = 0xFF352060;
    public static final int HOVER = 0xFF252045;
    public static final int ON = 0xFF00AA00;
    public static final int OFF = 0xFFAA0000;
    public static final int SLIDER_BG = 0xFF333355;
    public static final int SLIDER_FILL = 0xFF6666AA;
    public static final int SECTION = 0xFF26263A;
    public static final int SECTION_HOVER = 0xFF33334A;
    public static final int ROW = 0x10FFFFFF;
    public static final int ROW_HOVER = 0x20FFFFFF;
    public static final int SCROLL_THUMB = 0xAAFF55FF;
    public static final int SCROLL_THUMB_HOT = 0xFFFF55FF;
    public static final int FOCUS = 0xFF4488FF;

    // text
    public static final int TEXT = 0xFFFFFFFF;
    public static final int TEXT_DIM = 0xFFAAAAAA;
    public static final int TEXT_FAINT = 0xFF777788;
    public static final int TITLE = 0xFFFFFF55;      // section titles: the old screen's yellow
    public static final int ACCENT = 0xFFFF55FF;
    public static final int GOOD = 0xFF55FF55;
    public static final int WARN = 0xFFFFAA00;
    public static final int BAD = 0xFFFF5555;

    // pieces
    public static final int FIELD = 0xFF14141E;
    public static final int FIELD_BORDER = 0xFF555577;
    public static final int BUTTON = 0xFF3A3A5A;
    public static final int BUTTON_HOVER = 0xFF4A4A7A;
    public static final int BUTTON_BORDER = 0xFF7777AA;
    public static final int POPUP = 0xF8181828;
    public static final int TOOLTIP = 0xF0100010;
    public static final int TOOLTIP_BORDER = 0xFF5000AA;

    public static final int LINE = 10;               // distance between lines of text
    public static final int SWITCH_W = 30, SWITCH_H = 14;

    /** A colour with its alpha replaced: 0x55 on white gives a faint white. */
    public static int alpha(int argb, int a) { return (argb & 0x00FFFFFF) | (a << 24); }

    /** The colour at half strength, for things that are switched off. */
    public static int dim(int argb) {
        int a = argb >>> 24, r = (argb >> 16) & 0xFF, g = (argb >> 8) & 0xFF, b = argb & 0xFF;
        return (a << 24) | ((r * 6 / 10) << 16) | ((g * 6 / 10) << 8) | (b * 6 / 10);
    }

    /** Text without its colour codes. */
    public static String plain(String s) { return s == null ? "" : s.replaceAll("§.", ""); }

    /** The ON / OFF switch, exactly as the old screen drew it. */
    public static void drawSwitch(Gfx g, int x, int y, boolean on, boolean hovered, boolean dimmed) {
        int c = on ? ON : OFF;
        if (dimmed) c = dim(c);
        g.fill(x, y, x + SWITCH_W, y + SWITCH_H, c);
        g.outline(x, y, SWITCH_W, SWITCH_H, dimmed ? 0xFF888888 : hovered ? 0xFFFFFFFF : 0xFFDDDDDD);
        String t = on ? "ON" : "OFF";
        g.text(t, x + (SWITCH_W - g.width(t)) / 2, y + 3, dimmed ? 0xFFBBBBBB : TEXT, false);
    }

    /** A push button with its label centred; returns nothing, the caller registers the click. */
    public static void drawButton(Gfx g, int x, int y, int w, int h, String label, boolean hovered, boolean enabled) {
        g.fill(x, y, x + w, y + h, !enabled ? 0xFF2A2A3A : hovered ? BUTTON_HOVER : BUTTON);
        g.outline(x, y, w, h, !enabled ? 0xFF444455 : hovered ? TEXT : BUTTON_BORDER);
        String t = fit(g, label, w - 6);
        g.text(t, x + (w - g.width(t)) / 2, y + (h - 8) / 2, enabled ? TEXT : TEXT_FAINT, false);
    }

    /** A slider track with its filled part; share is 0..1. */
    public static void drawTrack(Gfx g, int x, int y, int w, int h, double share, boolean hot) {
        g.fill(x, y, x + w, y + h, SLIDER_BG);
        int f = (int) Math.round(w * Math.max(0, Math.min(1, share)));
        g.fill(x, y, x + f, y + h, hot ? 0xFF8888CC : SLIDER_FILL);
        g.outline(x, y, w, h, hot ? TEXT : 0xFF888888);
        // the knob: a bright line where the value is
        int kx = Math.max(x, Math.min(x + w - 2, x + f - 1));
        g.fill(kx, y - 1, kx + 2, y + h + 1, TEXT);
    }

    /** Text cut to a width, with ".." when something was cut off. */
    public static String fit(Gfx g, String s, int maxW) {
        if (s == null) return "";
        if (g.width(s) <= maxW) return s;
        String t = s;
        while (t.length() > 1 && g.width(t + "..") > maxW) t = t.substring(0, t.length() - 1);
        return t + "..";
    }

    /**
     * Text broken into lines no wider than maxW, at spaces. A word longer than a line is
     * cut. Colour codes carry over to the next line. Explicit "\n" starts a new line.
     */
    public static List<String> wrap(Gfx g, String text, int maxW) {
        List<String> out = new ArrayList<>();
        if (text == null || text.isEmpty()) return out;
        maxW = Math.max(20, maxW);
        for (String para : text.split("\n", -1)) {
            String carry = "";                       // colour codes in force
            StringBuilder line = new StringBuilder();
            for (String word : para.split(" ")) {
                String trial = line.length() == 0 ? word : line + " " + word;
                if (g.width(carry + trial) <= maxW) {
                    line.setLength(0);
                    line.append(trial);
                    continue;
                }
                if (line.length() > 0) {
                    out.add(carry + line);
                    carry = lastCodes(carry + line);
                    line.setLength(0);
                }
                String w = word;
                while (g.width(carry + w) > maxW && w.length() > 1) {     // a word wider than the line
                    int n = w.length() - 1;
                    while (n > 1 && g.width(carry + w.substring(0, n)) > maxW) n--;
                    out.add(carry + w.substring(0, n));
                    w = w.substring(n);
                }
                line.append(w);
            }
            out.add(carry + line);
        }
        return out;
    }

    /** The colour and style codes still in force at the end of a string. */
    static String lastCodes(String s) {
        StringBuilder codes = new StringBuilder();
        for (int i = 0; i + 1 < s.length(); i++) {
            if (s.charAt(i) != '§') continue;
            char c = Character.toLowerCase(s.charAt(i + 1));
            boolean colour = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || c == 'r';
            if (colour) codes.setLength(0);
            if (c != 'r') codes.append('§').append(c);
            i++;
        }
        return codes.toString();
    }

    /** A framed note above the mouse: lines of text on the old screen's tooltip colours. */
    public static void drawTooltip(Gfx g, int mx, int my, List<String> lines, int screenW, int screenH) {
        if (lines == null || lines.isEmpty()) return;
        int w = 0;
        for (String l : lines) w = Math.max(w, g.width(l));
        w += 8;
        int h = lines.size() * LINE + 6;
        int x = mx + 10, y = my + 12;
        if (x + w > screenW - 4) x = Math.max(4, screenW - w - 4);
        if (y + h > screenH - 4) y = Math.max(4, my - h - 6);
        g.fill(x - 1, y - 1, x + w + 1, y + h + 1, TOOLTIP_BORDER);
        g.fill(x, y, x + w, y + h, TOOLTIP);
        int ty = y + 4;
        for (String l : lines) { g.text(l, x + 4, ty, TEXT, false); ty += LINE; }
    }

    /** RRGGBB (or AARRGGBB) text as a colour with full alpha; the fallback when it is not hex. */
    public static int parseHex(String hex, int fallback) {
        if (hex == null) return fallback;
        String h = hex.trim();
        if (h.startsWith("#")) h = h.substring(1);
        try {
            if (h.length() == 6) return 0xFF000000 | Integer.parseInt(h, 16);
            if (h.length() == 8) return (int) Long.parseLong(h, 16);
        } catch (NumberFormatException ignored) {}
        return fallback;
    }

    public static String hex6(int rgb) { return String.format("%06X", rgb & 0xFFFFFF); }

    /** HSB (each 0..1) to RGB without java.awt, which is not always loadable in the game. */
    public static int hsb(float h, float s, float b) {
        h = h - (float) Math.floor(h);
        s = Math.max(0, Math.min(1, s));
        b = Math.max(0, Math.min(1, b));
        float r, g, bl;
        float hh = h * 6f;
        int i = (int) hh;
        float f = hh - i, p = b * (1 - s), q = b * (1 - s * f), t = b * (1 - s * (1 - f));
        switch (i % 6) {
            case 0 -> { r = b; g = t; bl = p; }
            case 1 -> { r = q; g = b; bl = p; }
            case 2 -> { r = p; g = b; bl = t; }
            case 3 -> { r = p; g = q; bl = b; }
            case 4 -> { r = t; g = p; bl = b; }
            default -> { r = b; g = p; bl = q; }
        }
        return (Math.round(r * 255) << 16) | (Math.round(g * 255) << 8) | Math.round(bl * 255);
    }

    /** RGB to {hue, saturation, brightness}, each 0..1. */
    public static float[] toHsb(int rgb) {
        float r = ((rgb >> 16) & 0xFF) / 255f, g = ((rgb >> 8) & 0xFF) / 255f, b = (rgb & 0xFF) / 255f;
        float max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
        float d = max - min, h;
        if (d == 0) h = 0;
        else if (max == r) h = ((g - b) / d) % 6f;
        else if (max == g) h = (b - r) / d + 2f;
        else h = (r - g) / d + 4f;
        h /= 6f;
        if (h < 0) h += 1f;
        return new float[]{h, max == 0 ? 0 : d / max, max};
    }
}
