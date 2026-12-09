package com.duckeslayer.area;

import java.util.Locale;

/**
 * Enumerates SkyBlock areas recognised by the waypoint system. Each entry carries the canonical
 * display label and a storage key used for the per-area JSON file.
 *
 * <p>{@link #UNKNOWN} is the fallback bucket when no match is found — waypoints created there are
 * still persisted and re-shown when the player returns to the unknown area, but the system won't
 * confuse them with a properly-detected area.
 *
 * <p>The match strings are intentionally loose — they're compared against the scoreboard sidebar
 * using {@link String#contains} on a normalised (lowercased, symbol-stripped) string so both
 * {@code "⏣ Crimson Isle"} and {@code "Crimson Isle"} hit the same bucket.
 */
public enum WaypointArea {

    HUB               ("Hub",               "hub",              "hub"),
    PRIVATE_ISLAND    ("Private Island",    "private_island",   "private island", "your island"),
    GARDEN            ("Garden",            "garden",           "garden"),
    THE_FARM          ("The Farming Islands","farming_islands",  "farming islands", "the farm"),
    SPIDERS_DEN       ("Spider's Den",      "spiders_den",      "spider's den", "spiders den"),
    THE_END           ("The End",           "the_end",          "the end"),
    CRIMSON_ISLE      ("Crimson Isle",      "crimson_isle",     "crimson isle"),
    DUNGEON_HUB       ("Dungeon Hub",       "dungeon_hub",      "dungeon hub"),
    CATACOMBS         ("The Catacombs",     "catacombs",        "the catacombs", "catacombs"),
    GOLD_MINES        ("Gold Mine",         "gold_mines",       "gold mine"),
    DEEP_CAVERNS      ("Deep Caverns",      "deep_caverns",     "deep caverns"),
    DWARVEN_MINES     ("Dwarven Mines",     "dwarven_mines",    "dwarven mines"),
    CRYSTAL_HOLLOWS   ("Crystal Hollows",   "crystal_hollows",  "crystal hollows"),
    MINESHAFT         ("Mineshaft",         "mineshaft",        "mineshaft"),
    GLACITE_TUNNELS   ("Glacite Tunnels",   "glacite_tunnels",  "glacite tunnels"),
    GLACITE_MINESHAFT ("Glacite Mineshaft", "glacite_mineshaft","glacite mineshaft"),
    THE_PARK          ("The Park",          "the_park",         "the park"),
    DARK_AUCTION      ("Dark Auction",      "dark_auction",     "dark auction"),
    JERRYS_WORKSHOP   ("Jerry's Workshop",  "jerrys_workshop",  "jerry's workshop", "jerrys workshop"),
    RIFT              ("The Rift",          "rift",             "the rift"),
    BACKWATER_BAYOU   ("Backwater Bayou",   "backwater_bayou",  "backwater bayou"),

    VANILLA           ("Vanilla",           "vanilla",          ""),
    UNKNOWN           ("Unknown",           "unknown",          "");

    private final String displayName;
    private final String storageKey;
    private final String[] matchKeywords;

    WaypointArea(String displayName, String storageKey, String... matchKeywords) {
        this.displayName = displayName;
        this.storageKey = storageKey;
        this.matchKeywords = matchKeywords;
    }

    public String displayName() { return displayName; }
    public String storageKey()  { return storageKey; }

    /**
     * Match a normalised scoreboard-area string against this area's keywords.
     * {@code scoreboardArea} should already be lowercased with color codes and symbols stripped.
     */
    public boolean matches(String scoreboardArea) {
        if (scoreboardArea == null || scoreboardArea.isEmpty()) return false;
        for (String keyword : matchKeywords) {
            if (keyword.isEmpty()) continue;
            if (scoreboardArea.contains(keyword)) return true;
        }
        return false;
    }

    /** Reverse lookup: given a normalised scoreboard string, return the first matching area.
     * Uses longest-keyword-wins to handle overlapping keywords like "hub" vs "dungeon hub". */
    public static WaypointArea fromScoreboard(String rawArea) {
        if (rawArea == null) return UNKNOWN;
        String norm = rawArea.toLowerCase(Locale.ROOT)
                .replaceAll("§.", "")
                .replace("⏣", "").replace("ф", "")
                .replace("⊙", "").replace("Ⓑ", "").replace("ᛝ", "")
                .trim();
        if (norm.isEmpty()) return UNKNOWN;
        
        // Primary: match against island-level keywords
        WaypointArea best = UNKNOWN;
        int bestLen = 0;
        for (WaypointArea area : values()) {
            if (area == UNKNOWN) continue;
            for (String keyword : area.matchKeywords) {
                if (keyword.isEmpty()) continue;
                if (norm.contains(keyword) && keyword.length() > bestLen) {
                    best = area;
                    bestLen = keyword.length();
                }
            }
        }
        if (best != UNKNOWN) return best;
        
        // Fallback: map known sub-area names to their parent island
        return SUB_AREA_MAP.getOrDefault(norm, UNKNOWN);
    }

    /** Sub-area name → parent island. Used as fallback when scoreboard only shows the sub-area. */
    private static final java.util.Map<String, WaypointArea> SUB_AREA_MAP = new java.util.HashMap<>();
    static {
        // Hub sub-areas
        for (String s : new String[]{"village", "colosseum", "ruins", "graveyard", "wilderness",
                "farm", "coal mine", "bazaar alley", "auction house", "community center",
                "election room", "canvas room", "mountain", "high level",
                "museum", "flower house", "fashion shop", "builder's house", 
                "library", "archery range", "tavern", "bank", "combat settlement"}) {
            SUB_AREA_MAP.put(s, HUB);
        }
        // Crimson Isle sub-areas
        for (String s : new String[]{"stronghold", "crimson fields", "the bastion", "bastion",
                "magma fields", "smoldering tomb", "dragontail", "scarleton",
                "forgotten skull", "overgrown mushroom cave", "wasteland",
                "burning desert", "barbarian outpost", "mage outpost",
                "barrier street", "kuudra", "blazing volcano", "aura's lab",
                "belly of the beast", "chief's hut", "courtyard", "dojo",
                "plhlegblast pool", "mystic marsh", "odger's hut", "ruins of ashfang",
                "skull's eye", "the wasteland", "mage council"}) {
            SUB_AREA_MAP.put(s, CRIMSON_ISLE);
        }
        // The End sub-areas
        for (String s : new String[]{"dragon's nest", "zealot bruiser hideout", "void sepulture",
                "void slate", "the void"}) {
            SUB_AREA_MAP.put(s, THE_END);
        }
        // Spider's Den sub-areas
        for (String s : new String[]{"spider mound", "top of nest", "arachne's sanctuary",
                "arachne's burrow", "grandma's house"}) {
            SUB_AREA_MAP.put(s, SPIDERS_DEN);
        }
        // Park sub-areas
        for (String s : new String[]{"howling cave", "birch park", "spruce woods", "dark thicket",
                "savanna woodland", "jungle island", "viking longhouse"}) {
            SUB_AREA_MAP.put(s, THE_PARK);
        }
        // Dwarven Mines sub-areas
        for (String s : new String[]{"palace bridge", "royal palace", "dwarven village",
                "dwarven base camp", "the forge", "the lift", "cliffside veins",
                "rampart's quarry", "great ice wall", "goblin burrows", "upper mines",
                "fallen star camp", "aristocrat passage", "dwarven tavern",
                "miner's guild", "far reserve", "gates to the mines"}) {
            SUB_AREA_MAP.put(s, DWARVEN_MINES);
        }
        // Crystal Hollows sub-areas
        for (String s : new String[]{"jungle", "jungle temple", "mithril deposits",
                "goblin holdout", "fairy grotto", "precursor remnants",
                "lost precursor city", "crystal nucleus", "nucleus",
                "goblin queen's den", "khazad-dum"}) {
            SUB_AREA_MAP.put(s, CRYSTAL_HOLLOWS);
        }
        // Deep Caverns sub-areas
        for (String s : new String[]{"gunpowder mines", "lapis quarry", "pigmen's den",
                "slimehill", "diamond reserve", "obsidian sanctuary"}) {
            SUB_AREA_MAP.put(s, DEEP_CAVERNS);
        }
        // Rift sub-areas
        for (String s : new String[]{"wyld woods", "stillgore chateau", "dreadfarm",
                "west village", "living cave", "lagoon cave", "black lagoon",
                "wizard tower", "broken hearts", "oubliette"}) {
            SUB_AREA_MAP.put(s, RIFT);
        }
    }

    /** Reverse lookup by storage key (for loading saved files). */
    public static WaypointArea fromStorageKey(String key) {
        if (key == null) return UNKNOWN;
        for (WaypointArea a : values()) {
            if (a.storageKey.equalsIgnoreCase(key)) return a;
        }
        return UNKNOWN;
    }
}
