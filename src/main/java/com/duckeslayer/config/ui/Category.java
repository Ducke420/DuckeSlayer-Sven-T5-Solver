package com.duckeslayer.config.ui;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/** One entry of the settings sidebar: a named page of {@link Section}s. */
public final class Category {

    /** A page that draws itself instead of listing rows (the profile page, the list of other mods). */
    public interface Page {
        /** Draws at x, y with the given width and returns the y below what was drawn. */
        int draw(Ui ui, int x, int y, int width);
    }

    public final String id, name, icon;
    public final int color;
    private String blurb = "";
    private BooleanSupplier shown;
    private Page page;
    private boolean pinnedBottom;
    private final List<Section> sections = new ArrayList<>();

    public Category(String id, String name, String icon, int color) {
        this.id = id;
        this.name = name;
        this.icon = icon;
        this.color = color;
    }

    public Section section(String id, String title) {
        Section s = new Section(id, title);
        s.category = this;
        sections.add(s);
        return s;
    }

    public Category blurb(String text) {
        blurb = text == null ? "" : text;
        return this;
    }

    public Category showIf(BooleanSupplier condition) {
        shown = condition;
        return this;
    }

    /** Draws above the sections (or alone, when there are none). */
    public Category page(Page p) {
        page = p;
        return this;
    }

    /** Keeps the entry at the foot of the sidebar, apart from the main list. */
    public Category pinBottom() {
        pinnedBottom = true;
        return this;
    }

    public String blurb() { return blurb; }

    public Page page() { return page; }

    public boolean pinnedBottom() { return pinnedBottom; }

    public List<Section> sections() { return sections; }

    public boolean available() {
        if (shown == null) return true;
        try { return shown.getAsBoolean(); } catch (Throwable t) { return true; }
    }
}
