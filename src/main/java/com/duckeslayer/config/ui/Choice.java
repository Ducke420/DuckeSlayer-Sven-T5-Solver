package com.duckeslayer.config.ui;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * One value out of a fixed list: a position ("Top", "Bottom", "Custom"), a mode, a
 * style. A few short choices are shown side by side; more, or long ones, become a
 * button that opens a list.
 *
 * @param <V> what is stored: a String, an Integer or a Boolean
 */
public final class Choice<V> extends Setting<Choice<V>> {

    private final Supplier<V> getter;
    private final Consumer<V> setter;
    private final V def;
    private final List<V> values = new ArrayList<>();
    private final List<String> labels = new ArrayList<>();
    private Consumer<V> onChange;
    private boolean asList;
    private static final int MAX_INLINE_W = 190;

    private Choice(String label, String description, V def, Supplier<V> getter, Consumer<V> setter) {
        super(label, description);
        this.def = def;
        this.getter = getter;
        this.setter = setter;
    }

    /** A choice stored as text under a config key. */
    public static Choice<String> ofString(String key, String def, String label, String description) {
        return new Choice<String>(label, description, def, () -> Cfg.str(key, def), v -> Cfg.set(key, v)).key(key);
    }

    /** A choice stored as a whole number under a config key. */
    public static Choice<Integer> ofInt(String key, int def, String label, String description) {
        return new Choice<Integer>(label, description, def, () -> Cfg.num(key, def), v -> Cfg.set(key, (int) v)).key(key);
    }

    /** A choice kept somewhere else. */
    public static <V> Choice<V> of(String label, String description, Supplier<V> getter, Consumer<V> setter) {
        return new Choice<>(label, description, null, getter, setter);
    }

    /** Adds one possible value with the text shown for it. Order is the order shown. */
    public Choice<V> option(V value, String shown) {
        values.add(value);
        labels.add(shown);
        return this;
    }

    /** Always shows a button that opens a list, even when the choices would fit side by side. */
    public Choice<V> asList() {
        asList = true;
        return this;
    }

    public Choice<V> onChange(Consumer<V> listener) {
        onChange = listener;
        return this;
    }

    public V get() {
        try { return getter.get(); } catch (Throwable t) { return def; }
    }

    public void set(V value) {
        safely(() -> setter.accept(value));
        if (onChange != null) safely(() -> onChange.accept(value));
    }

    private int index() {
        V v = get();
        for (int i = 0; i < values.size(); i++) if (same(values.get(i), v)) return i;
        return -1;
    }

    private static boolean same(Object a, Object b) {
        if (a instanceof String x && b instanceof String y) return x.equalsIgnoreCase(y);
        return Objects.equals(a, b);
    }

    @Override
    public boolean isDefault() { return def == null || same(get(), def); }

    @Override
    public void reset() { if (def != null) set(def); }

    private int inlineWidth(Ui ui) {
        int w = 0;
        for (String l : labels) w += ui.g.width(l) + 10;
        return w + Math.max(0, labels.size() - 1);
    }

    private boolean inline(Ui ui) {
        return !asList && labels.size() <= 4 && inlineWidth(ui) <= MAX_INLINE_W;
    }

    private int listWidth(Ui ui) {
        int w = 40;
        for (String l : labels) w = Math.max(w, ui.g.width(l) + 22);
        return Math.min(w, 150);
    }

    @Override
    protected int controlWidth(Ui ui) { return inline(ui) ? inlineWidth(ui) : listWidth(ui); }

    @Override
    public void draw(Ui ui, int x, int y, int width) {
        Gfx g = ui.g;
        int[] c = frame(ui, x, y, width);
        int cur = index();
        int cy = c[1] - 7, ch = 14;
        if (inline(ui)) {
            int bx = c[0];
            for (int i = 0; i < labels.size(); i++) {
                int bw = g.width(labels.get(i)) + 10;
                boolean sel = i == cur, hov = ui.hover(bx, cy, bw, ch);
                g.fill(bx, cy, bx + bw, cy + ch, sel ? Theme.SELECTED : hov ? Theme.BUTTON_HOVER : Theme.FIELD);
                g.outline(bx, cy, bw, ch, sel ? Theme.BORDER : hov ? Theme.TEXT : Theme.FIELD_BORDER);
                g.text(labels.get(i), bx + 5, cy + 3, sel ? Theme.TEXT : Theme.TEXT_DIM, false);
                final int idx = i;
                ui.click(bx, cy, bw, ch, (button, mx, my) -> { if (button == 0 && idx != index()) set(values.get(idx)); });
                bx += bw + 1;
            }
            return;
        }
        int bw = c[2];
        boolean hov = ui.hover(c[0], cy, bw, ch);
        g.fill(c[0], cy, c[0] + bw, cy + ch, hov ? Theme.BUTTON_HOVER : Theme.FIELD);
        g.outline(c[0], cy, bw, ch, hov ? Theme.TEXT : Theme.FIELD_BORDER);
        String shown = cur >= 0 ? labels.get(cur) : String.valueOf(get());
        g.text(Theme.fit(g, shown, bw - 18), c[0] + 5, cy + 3, Theme.TEXT, false);
        g.text("▾", c[0] + bw - 10, cy + 3, Theme.TEXT_DIM, false);
        final int ax = c[0], aw = bw;
        ui.click(c[0], cy, bw, ch, (button, mx, my) -> {
            if (button == 1) {                                  // right click steps to the next choice
                if (!values.isEmpty()) set(values.get(Math.floorMod(index() + 1, values.size())));
                return;
            }
            ui.popup(new Popup.Options(ax, cy, aw, ch, labels, index(), i -> set(values.get(i))));
        });
    }
}
