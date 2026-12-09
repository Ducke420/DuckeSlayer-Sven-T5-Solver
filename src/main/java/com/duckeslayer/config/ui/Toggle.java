package com.duckeslayer.config.ui;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** An ON / OFF row. A click anywhere on the row flips it, as on the old screen. */
public final class Toggle extends Setting<Toggle> {

    private final BooleanSupplier getter;
    private final Consumer<Boolean> setter;
    private final Boolean def;                 // null when the row has no known default
    private final String configKey;            // null when not a plain config key
    private Consumer<Boolean> onChange;

    private Toggle(String label, String description, String configKey, Boolean def, BooleanSupplier getter, Consumer<Boolean> setter) {
        super(label, description);
        this.configKey = configKey;
        this.def = def;
        this.getter = getter;
        this.setter = setter;
        if (configKey != null) key(configKey);
    }

    /** A switch stored under a config key. The default is what the key reads as when it was never set. */
    public static Toggle of(String key, boolean def, String label, String description) {
        return new Toggle(label, description, key, def, () -> Cfg.bool(key, def), v -> Cfg.set(key, (boolean) v));
    }

    /** A switch kept somewhere else (the profile viewer's own config, a feature's own state). */
    public static Toggle of(String label, String description, BooleanSupplier getter, Consumer<Boolean> setter) {
        return new Toggle(label, description, null, null, getter, setter);
    }

    /** Runs after the value was stored, with the new value: for caches to clear and the like. */
    public Toggle onChange(Consumer<Boolean> listener) {
        onChange = listener;
        return this;
    }

    /** The config key this switch is stored under, or null. */
    public String configKey() { return configKey; }

    public boolean get() {
        try { return getter.getAsBoolean(); } catch (Throwable t) { return def != null && def; }
    }

    public void set(boolean value) {
        safely(() -> setter.accept(value));
        if (onChange != null) safely(() -> onChange.accept(value));
    }

    @Override
    public boolean isDefault() { return def == null || get() == def; }

    @Override
    public void reset() { if (def != null && get() != def) set(def); }

    @Override
    protected int controlWidth(Ui ui) { return Theme.SWITCH_W; }

    @Override
    public void draw(Ui ui, int x, int y, int width) {
        int h = height(ui, width) - GAP;
        int[] c = frame(ui, x, y, width);
        boolean on = get();
        boolean hov = ui.hover(x, y, width, h);
        Theme.drawSwitch(ui.g, c[0], c[1] - Theme.SWITCH_H / 2, on, hov, parentOff());
        ui.click(x, y, width, h, (button, mx, my) -> { if (button == 0) set(!get()); });
    }
}
