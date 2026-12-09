package com.duckeslayer.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * "Hide Status Effects": whether the potion effect list beside the inventory and the
 * effect icons in the corner of the screen are drawn.
 *
 * <p>The full DuckeAddons does not keep this one in {@code duckeaddons.txt} with the
 * rest: it is a setting of its profile viewer, stored as {@code hideStatusEffects} in
 * {@code config/pv_config.json}. To stay the same setting in both mods it is read from
 * and written to that file here too. The file holds the profile viewer's other settings
 * as well; they are read as they are and written back untouched.
 *
 * <p>On by default, as in the full mod.
 */
public final class StatusEffectsSetting {

    private StatusEffectsSetting() {}

    private static final String KEY = "hideStatusEffects";
    private static final boolean DEFAULT = true;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private static Path file;
    private static volatile Boolean hide;

    private static Path file() {
        if (file == null) file = FabricLoader.getInstance().getConfigDir().resolve("pv_config.json");
        return file;
    }

    /** Points the setting at a file and forgets what was read: for tests, which have no game folder. */
    static synchronized void useFileForTest(Path p) {
        file = p;
        hide = null;
    }

    /** The whole file as it stands; null when it is there but cannot be read as settings. */
    private static JsonObject read() throws Exception {
        Path p = file();
        if (!Files.exists(p)) return new JsonObject();
        JsonElement e = JsonParser.parseString(Files.readString(p));
        return e != null && e.isJsonObject() ? e.getAsJsonObject() : null;
    }

    /** True when status effects are to be hidden. Asked every frame, so the file is read once. */
    public static boolean hide() {
        Boolean h = hide;
        if (h != null) return h;
        synchronized (StatusEffectsSetting.class) {
            if (hide == null) {
                boolean v = DEFAULT;
                try {
                    JsonObject o = read();
                    if (o != null && o.has(KEY)) v = o.get(KEY).getAsBoolean();
                } catch (Throwable ignored) {}
                hide = v;
            }
            return hide;
        }
    }

    public static synchronized void set(boolean value) {
        hide = value;
        try {
            JsonObject o = read();
            if (o == null) {
                // not a file this mod understands: the choice holds for this session, the file stays as it is
                System.out.println("[DuckeSlayer] pv_config.json could not be read; Hide Status Effects is not saved.");
                return;
            }
            o.addProperty(KEY, value);
            Path p = file();
            Files.createDirectories(p.getParent());
            Files.writeString(p, GSON.toJson(o));
        } catch (Throwable t) {
            System.out.println("[DuckeSlayer] Hide Status Effects could not be saved: " + t);
        }
    }
}
