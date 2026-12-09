package com.duckeslayer.config.ui;

import com.duckeslayer.config.DuckeAddonsConfig;

/** The stored config as the settings screen reads and writes it: the values as they are saved, set through the normal setters. */
public final class Cfg {

    private Cfg() {}

    public static boolean bool(String key, boolean def) { return DuckeAddonsConfig.getBoolean(key, def); }

    public static void set(String key, boolean value) { DuckeAddonsConfig.setBoolean(key, value); }

    public static int num(String key, int def) { return DuckeAddonsConfig.getInt(key, def); }

    public static void set(String key, int value) { DuckeAddonsConfig.setInt(key, value); }

    public static double dbl(String key, double def) { return DuckeAddonsConfig.getDouble(key, def); }

    public static void set(String key, double value) { DuckeAddonsConfig.setDouble(key, value); }

    public static String str(String key, String def) { return DuckeAddonsConfig.getString(key, def); }

    public static void set(String key, String value) { DuckeAddonsConfig.setString(key, value); }

    public static boolean has(String key) { return DuckeAddonsConfig.hasKey(key); }
}
