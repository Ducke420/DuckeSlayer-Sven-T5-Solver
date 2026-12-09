package com.duckeslayer.config;

import com.duckeslayer.config.ui.Gfx;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** {@link Gfx} drawn with the game's graphics and font: the one place the settings framework meets Minecraft's drawing. */
public final class McGfx implements Gfx {

    private GuiGraphicsExtractor g;
    private final Font font;

    public McGfx(Font font) {
        this.font = font;
    }

    /** The graphics object changes every frame; the screen hands over the current one before drawing. */
    public void frame(GuiGraphicsExtractor graphics) {
        this.g = graphics;
    }

    @Override
    public void fill(int x0, int y0, int x1, int y1, int argb) {
        if (x1 > x0 && y1 > y0) g.fill(x0, y0, x1, y1, argb);
    }

    @Override
    public void text(String s, int x, int y, int argb, boolean shadow) {
        if (s == null || s.isEmpty()) return;
        g.text(font, s, x, y, argb, shadow);
    }

    @Override
    public int width(String s) {
        return s == null || s.isEmpty() ? 0 : font.width(s);
    }

    @Override
    public void pushClip(int x0, int y0, int x1, int y1) {
        g.enableScissor(x0, y0, Math.max(x0, x1), Math.max(y0, y1));
    }

    @Override
    public void popClip() {
        g.disableScissor();
    }

    @Override
    public void pushScale(float scale, float px, float py) {
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(px, py);
        pose.scale(scale, scale);
        pose.translate(-px, -py);
    }

    @Override
    public void popScale() {
        g.pose().popMatrix();
    }

    @Override
    public Object raw() {
        return g;
    }
}
