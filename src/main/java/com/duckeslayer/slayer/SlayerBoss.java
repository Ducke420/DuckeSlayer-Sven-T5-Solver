package com.duckeslayer.slayer;

/**
 * The six SkyBlock slayer bosses in the order the kill-times screen lists them.
 *
 * <p>Each boss has up to 5 tiers (I–V). The internal name is what appears in the
 * tab-list / scoreboard (e.g. "Sven Packmaster"); the tier is appended as roman numerals
 * when reading quest status.
 */
public enum SlayerBoss {
    REVENANT_HORROR      ("Revenant Horror",      "Zombie"),
    TARANTULA_BROODFATHER("Tarantula Broodfather","Spider"),
    SVEN_PACKMASTER      ("Sven Packmaster",      "Wolf"),
    VOIDGLOOM_SERAPH     ("Voidgloom Seraph",     "Enderman"),
    RIFTSTALKER_BLOODFIEND("Riftstalker Bloodfiend","Blaze"), // blood slayer
    INFERNO_DEMONLORD    ("Inferno Demonlord",    "Blaze");  // blaze slayer

    /** The exact name as it appears in the tab list, e.g. "Sven Packmaster". */
    public final String displayName;
    /** The vanilla mob family this slayer uses — informational only. */
    public final String mobFamily;

    SlayerBoss(String displayName, String mobFamily) {
        this.displayName = displayName;
        this.mobFamily = mobFamily;
    }

    /** Max tier for this boss (IV for most, V for the newer ones). */
    public int maxTier() {
        return switch (this) {
            case REVENANT_HORROR, TARANTULA_BROODFATHER, SVEN_PACKMASTER,
                 VOIDGLOOM_SERAPH, INFERNO_DEMONLORD -> 5;
            case RIFTSTALKER_BLOODFIEND -> 5;
        };
    }

    /** Match the boss whose displayName is a substring of the given tablist line. */
    public static SlayerBoss match(String tablistLine) {
        if (tablistLine == null) return null;
        String lower = tablistLine.toLowerCase();
        for (SlayerBoss b : values()) {
            if (lower.contains(b.displayName.toLowerCase())) return b;
        }
        return null;
    }

    /** Parse a roman numeral tier ("I"–"V") → 1..5. Returns -1 if no match. */
    public static int parseTier(String tablistLine) {
        if (tablistLine == null) return -1;
        // Walk tokens right to left — tier is the last roman numeral on the line
        String[] tokens = tablistLine.trim().split("\\s+");
        for (int i = tokens.length - 1; i >= 0; i--) {
            String t = tokens[i].replaceAll("[^IVX]", "");
            switch (t) {
                case "I":   return 1;
                case "II":  return 2;
                case "III": return 3;
                case "IV":  return 4;
                case "V":   return 5;
            }
        }
        return -1;
    }

    public String displayWithTier(int tier) {
        String[] roman = {"I", "II", "III", "IV", "V"};
        if (tier < 1 || tier > 5) return displayName;
        return displayName + " " + roman[tier - 1];
    }

    /**
     * Short canonical abbreviation used in the chat PB message.
     *   Rev, Tara, Sven, Eman, Riftstalker, Blaze
     * Uses the "name" of the vanilla mob family where that matches what the community
     * says; explicit per-boss mapping where it doesn't (Voidgloom Seraph → "Eman", etc).
     */
    public String abbreviated() {
        return switch (this) {
            case REVENANT_HORROR       -> "Rev";
            case TARANTULA_BROODFATHER -> "Tara";
            case SVEN_PACKMASTER       -> "Sven";
            case VOIDGLOOM_SERAPH      -> "Eman";
            case RIFTSTALKER_BLOODFIEND -> "Vamp";
            case INFERNO_DEMONLORD     -> "Blaze";
        };
    }

    /**
     * Abbreviated form + ARABIC tier — "Rev 5", "Eman 4", etc.
     * Used by the boss-spawn-waypoint label. Distinct from
     * {@link #abbreviatedWithTier} (which uses Roman numerals)
     * because the in-world waypoint label uses Arabic for
     * brevity and readability at small font sizes.
     */
    public String abbreviatedWithArabicTier(int tier) {
        if (tier < 1 || tier > 5) return abbreviated();
        return abbreviated() + " " + tier;
    }

    /** Abbreviated form + roman tier — "Rev V", "Eman IV", etc. */
    public String abbreviatedWithTier(int tier) {
        String[] roman = {"I", "II", "III", "IV", "V"};
        if (tier < 1 || tier > 5) return abbreviated();
        return abbreviated() + " " + roman[tier - 1];
    }

    /**
     * True when the given entity is of the vanilla mob family this slayer uses.
     * Uses {@link net.minecraft.world.entity.EntityType} identity comparisons,
     * which are stable references regardless of how Mojang reorganizes mob
     * classes into sub-packages. This avoids the compile-time breakage we
     * hit with {@code instanceof net.minecraft.world.entity.monster.Zombie}
     * when Zombie moved out of that package in 1.21.11.
     */
    public boolean matchesEntity(net.minecraft.world.entity.Entity e) {
        if (e == null) return false;
        var t = e.getType();
        return switch (this) {
            case REVENANT_HORROR -> t == net.minecraft.world.entity.EntityTypes.ZOMBIE
                                 || t == net.minecraft.world.entity.EntityTypes.ZOMBIE_VILLAGER
                                 || t == net.minecraft.world.entity.EntityTypes.HUSK
                                 || t == net.minecraft.world.entity.EntityTypes.DROWNED;
            case TARANTULA_BROODFATHER -> t == net.minecraft.world.entity.EntityTypes.SPIDER
                                       || t == net.minecraft.world.entity.EntityTypes.CAVE_SPIDER;
            case SVEN_PACKMASTER   -> t == net.minecraft.world.entity.EntityTypes.WOLF;
            case VOIDGLOOM_SERAPH  -> t == net.minecraft.world.entity.EntityTypes.ENDERMAN;
            case RIFTSTALKER_BLOODFIEND,
                 INFERNO_DEMONLORD -> t == net.minecraft.world.entity.EntityTypes.BLAZE;
        };
    }
}
