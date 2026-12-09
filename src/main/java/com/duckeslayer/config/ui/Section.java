package com.duckeslayer.config.ui;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.BooleanSupplier;

/** A titled, collapsible group of rows inside a {@link Category}. */
public final class Section {

    public final String id, title;
    private String blurb = "";
    private BooleanSupplier shown;
    private boolean startClosed;
    private final List<String> keywords = new ArrayList<>();
    private final List<Setting<?>> settings = new ArrayList<>();
    Category category;

    Section(String id, String title) {
        this.id = id;
        this.title = title;
    }

    /** Adds a row and hands it back, so a switch can be kept to hang sub-settings on. */
    public <S extends Setting<?>> S add(S setting) {
        setting.section = this;
        settings.add(setting);
        return setting;
    }

    /** One line under the title saying what the section is for. */
    public Section blurb(String text) {
        blurb = text == null ? "" : text;
        return this;
    }

    public Section showIf(BooleanSupplier condition) {
        shown = condition;
        return this;
    }

    /** Words the search should find every row of this section by. */
    public Section keywords(String... words) {
        keywords.addAll(Arrays.asList(words));
        return this;
    }

    /** Starts folded up until the player opens it: for long lists most players never touch. */
    public Section collapsed() {
        startClosed = true;
        return this;
    }

    public boolean startsClosed() { return startClosed; }

    public String blurb() { return blurb; }

    public List<String> keywords() { return keywords; }

    public List<Setting<?>> settings() { return settings; }

    public Category category() { return category; }

    public boolean available() {
        if (shown == null) return true;
        try { return shown.getAsBoolean(); } catch (Throwable t) { return true; }
    }
}
