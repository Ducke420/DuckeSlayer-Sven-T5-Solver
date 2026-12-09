package com.duckeslayer.config;

import net.minecraft.client.Minecraft;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The settings of this mod, kept in the file the full DuckeAddons keeps its own in:
 * {@code config/duckeaddons.txt}, one {@code key=value} per line, under the same keys
 * (slayerHudX, svenT5Solver, ...). So a player who moves to the full mod, or comes from
 * it, finds the timer where they left it and the same switches on.
 *
 * <p>The file is DuckeAddons' as much as this mod's, and holds hundreds of settings this
 * mod knows nothing about. Every line that is read is kept and written back as it was.
 * When the file cannot be read through, nothing is written for the rest of the session,
 * so a half-read file can never replace the real one.
 *
 * <p>Two things the full mod does on reading are left out on purpose: its main switch
 * ({@code masterEnabled}) and its per-skill switches. They are set in the full mod's
 * settings screen. This mod's own settings screen has neither switch, so obeying them
 * here could leave everything off with no way to turn it back on.
 *
 * <p>This class is not used at all while the full DuckeAddons is installed: then this
 * mod does nothing (see {@link com.duckeslayer.Compat}) and the file has one writer.
 */
public final class DuckeAddonsConfig {

    private DuckeAddonsConfig() {}

    private static final Map<String, Object> configValues = new ConcurrentHashMap<>();
    private static File configFile;
    private static volatile boolean loaded = false;
    private static volatile boolean saveBlocked = false;

    public static void init() {
        try {
            Path configDir = Minecraft.getInstance().gameDirectory.toPath().resolve("config");
            Files.createDirectories(configDir);
            configFile = configDir.resolve("duckeaddons.txt").toFile();
            loadConfig();
            try { Runtime.getRuntime().addShutdownHook(new Thread(DuckeAddonsConfig::flushNow, "DuckeSlayer-ConfigFlush")); }
            catch (Throwable ignored) {}
        } catch (Exception e) {
            System.out.println("[DuckeSlayer] Failed to initialize config: " + e.getMessage());
        }
    }

    /** Points the store at a file and reads it: for tests, which have no game directory. */
    static void initForTest(File file) {
        flushNow();
        configValues.clear();
        configFile = file;
        loaded = false;
        saveBlocked = false;
        loadConfig();
    }

    private static synchronized void loadConfig() {
        if (loaded) return;
        if (configFile == null) return;         // before init(): defaults apply, nothing is stored
        if (!configFile.exists()) { loaded = true; return; }
        try (BufferedReader reader = new BufferedReader(new FileReader(configFile))) {
            String line;
            while ((line = reader.readLine()) != null) {
                String[] parts = line.split("=", 2);
                if (parts.length == 2) configValues.put(parts[0].trim(), parseValue(parts[1].trim()));
            }
        } catch (Exception e) {
            saveBlocked = true;
            System.out.println("[DuckeSlayer] Error loading config: " + e.getMessage());
            System.out.println("[DuckeSlayer] Settings will not be saved this session, to keep the file as it is.");
        }
        loaded = true;
    }

    /**
     * A stored value from its text, exactly as the full mod reads it: "true" and "false"
     * are booleans, text with a dot that parses is a decimal, other text that parses is
     * a whole number, and everything else stays text.
     */
    static Object parseValue(String value) {
        if (value.equalsIgnoreCase("true") || value.equalsIgnoreCase("false")) {
            return Boolean.parseBoolean(value);
        }
        try {
            if (value.contains(".")) return Double.parseDouble(value);
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return value;
        }
    }

    // ─── saving: a moment after the last change, the whole file at once ──

    private static final long SAVE_DELAY_MS = 400;
    private static final Object SAVE_LOCK = new Object();
    private static volatile boolean dirty = false;
    private static volatile boolean flushScheduled = false;
    private static java.util.concurrent.ScheduledExecutorService saver;

    private static void saveConfig() {
        if (configFile == null) return;
        dirty = true;
        if (flushScheduled) return;
        synchronized (SAVE_LOCK) {
            if (flushScheduled) return;
            flushScheduled = true;
            try {
                if (saver == null) {
                    saver = java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> {
                        Thread t = new Thread(r, "DuckeSlayer-ConfigSave");
                        t.setDaemon(true);
                        return t;
                    });
                }
                saver.schedule(DuckeAddonsConfig::flushNow, SAVE_DELAY_MS, java.util.concurrent.TimeUnit.MILLISECONDS);
            } catch (Throwable t) {
                flushScheduled = false;
                flushNow();
            }
        }
    }

    /** Writes pending changes now. Safe from any thread; does nothing when nothing changed. */
    public static void flushNow() {
        synchronized (SAVE_LOCK) {
            flushScheduled = false;
            if (!dirty || configFile == null) return;
            if (saveBlocked || !loaded) return;
            dirty = false;
            try {
                StringBuilder sb = new StringBuilder(1 << 14);
                String nl = System.lineSeparator();
                TreeMap<String, String> sorted = new TreeMap<>();
                for (Map.Entry<String, Object> e : configValues.entrySet()) sorted.put(e.getKey(), String.valueOf(e.getValue()));
                for (Map.Entry<String, String> e : sorted.entrySet()) sb.append(e.getKey()).append('=').append(e.getValue()).append(nl);
                writeWhole(configFile.toPath(), sb.toString());
            } catch (Exception e) {
                dirty = true;
                System.out.println("[DuckeSlayer] Error saving config: " + e.getMessage());
            }
        }
    }

    /** A file written completely or not at all: the text goes to a neighbour first, which then takes the file's place. */
    private static void writeWhole(Path target, String content) throws IOException {
        Path tmp = target.resolveSibling(target.getFileName().toString() + ".tmp");
        Files.write(tmp, content.getBytes(java.nio.charset.Charset.defaultCharset()));
        try {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AtomicMoveNotSupportedException e) {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    // ─── reading and setting ─────────────────────────────────────────

    public static boolean getBoolean(String key, boolean defaultValue) {
        if (!loaded) loadConfig();
        Object value = configValues.get(key);
        return value instanceof Boolean b ? b : defaultValue;
    }

    public static int getInt(String key, int defaultValue) {
        if (!loaded) loadConfig();
        Object value = configValues.get(key);
        return value instanceof Number n ? n.intValue() : defaultValue;
    }

    public static String getString(String key, String defaultValue) {
        if (!loaded) loadConfig();
        Object value = configValues.get(key);
        return value == null ? defaultValue : String.valueOf(value);
    }

    public static double getDouble(String key, double defaultValue) {
        if (!loaded) loadConfig();
        Object value = configValues.get(key);
        return value instanceof Number n ? n.doubleValue() : defaultValue;
    }

    /** True when a value is stored under this key, whatever its type. */
    public static boolean hasKey(String key) {
        if (!loaded) loadConfig();
        return configValues.containsKey(key);
    }

    public static void setDouble(String key, double value) {
        if (!loaded) loadConfig();
        configValues.put(key, value);
        saveConfig();
    }

    public static void setBoolean(String key, boolean value) {
        if (!loaded) loadConfig();
        configValues.put(key, value);
        saveConfig();
    }

    public static void setInt(String key, int value) {
        if (!loaded) loadConfig();
        configValues.put(key, value);
        saveConfig();
    }

    public static void setString(String key, String value) {
        if (!loaded) loadConfig();
        if (value == null) configValues.remove(key);
        else configValues.put(key, value);
        saveConfig();
    }
}
