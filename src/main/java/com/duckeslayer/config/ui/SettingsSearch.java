package com.duckeslayer.config.ui;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Finding a setting by typing.
 *
 * <p>The old search compared the whole typed phrase against a hand-kept keyword list
 * per section, so a setting could only be found by the exact words someone had
 * remembered to list, sliders only by their exact label, and typing two words in a
 * different order found nothing. Here every row is searchable by everything known
 * about it, and the rules are:
 * <ul>
 *   <li>the query is split into words; a row matches when EVERY word is found
 *       somewhere in it (its label, description, keywords, its section's and
 *       category's names, its config key), in any order;</li>
 *   <li>where a word is found decides how high the row ranks: the label first, then
 *       keywords, then the section, then the config key, then the description;</li>
 *   <li>common abbreviations work ("ah", "bz", "eiv", "eman", "hud"): see
 *       {@link #ALIASES};</li>
 *   <li>a word of four letters or more that is found nowhere still matches a label or
 *       keyword word that is one typing mistake away ("slyer", "crosshiar").</li>
 * </ul>
 */
public final class SettingsSearch {

    private SettingsSearch() {}

    /** What the search knows about one row, lower-cased once. */
    public static final class Entry {
        public final Setting<?> setting;
        public final int order;
        final String label, description, keywords, section, category, keys;
        final String[] labelWords, keywordWords;

        public Entry(Setting<?> setting, int order, String sectionTitle, String categoryName, List<String> sectionKeywords) {
            this.setting = setting;
            this.order = order;
            this.label = norm(setting.label);
            this.description = norm(setting.description);
            StringBuilder kw = new StringBuilder();
            for (String k : setting.keywords()) kw.append(norm(k)).append(' ');
            if (sectionKeywords != null) for (String k : sectionKeywords) kw.append(norm(k)).append(' ');
            this.keywords = kw.toString().trim();
            this.section = norm(sectionTitle);
            this.category = norm(categoryName);
            StringBuilder ks = new StringBuilder();
            for (String k : setting.keys()) ks.append(k.toLowerCase(Locale.ROOT)).append(' ').append(norm(splitCamel(k))).append(' ');
            this.keys = ks.toString().trim();
            this.labelWords = words(label);
            this.keywordWords = words(keywords);
        }
    }

    /** One found row and how well it matched. */
    public record Hit(Setting<?> setting, int score, int order) {}

    /**
     * What players type for what the settings call something else. Each entry maps a
     * typed word to phrases that count as that word too.
     */
    static final Map<String, String[]> ALIASES = new HashMap<>();

    private static void alias(String word, String... means) { ALIASES.put(word, means); }

    static {
        alias("ah", "auction house", "auction");
        alias("bz", "bazaar");
        alias("eiv", "estimated item value", "item value");
        alias("pv", "profile viewer", "networth");
        alias("nw", "networth");
        alias("lbin", "lowest bin");
        alias("hud", "overlay", "display");
        alias("gui", "hud", "menu");
        alias("overlay", "hud");
        alias("wp", "waypoint");
        alias("waypoints", "waypoint");
        alias("esp", "glow", "highlight");
        alias("glow", "esp", "highlight");
        alias("highlight", "glow", "esp");
        alias("dmg", "damage");
        alias("inv", "inventory");
        alias("dungeon", "dungeons", "catacombs", "doogen");
        alias("dungeons", "dungeon", "catacombs", "doogen");
        alias("cata", "catacombs", "dungeon");
        alias("doogens", "dungeon", "doogen");
        alias("eman", "enderman", "voidgloom");
        alias("enderman", "voidgloom");
        alias("voidgloom", "enderman");
        alias("rev", "revenant", "zombie");
        alias("zombie", "revenant");
        alias("tara", "tarantula", "spider");
        alias("spider", "tarantula");
        alias("sven", "wolf");
        alias("blaze", "inferno", "demonlord");
        alias("vamp", "vampire", "bloodfiend");
        alias("vampire", "bloodfiend");
        alias("mytho", "diana", "mythological");
        alias("mythological", "diana");
        alias("inq", "inquisitor");
        alias("ch", "crystal hollows");
        alias("xp", "exp", "experience");
        alias("exp", "xp", "experience");
        alias("msg", "message", "chat");
        alias("kb", "keybind", "key", "hotkey");
        alias("keybind", "key", "hotkey", "shortcut");
        alias("hotkey", "key", "keybind", "shortcut");
        alias("colour", "color");
        alias("colours", "color");
        alias("color", "colour");
        alias("cd", "cooldown");
        alias("tt", "tooltip");
        alias("sb", "skyblock");
        alias("fov", "field of view");
        alias("sound", "sounds", "volume", "mute");
        alias("volume", "sound");
        alias("mute", "sound", "silence");
        alias("hide", "disable", "remove");
        alias("timer", "countdown", "cooldown");
        alias("backup", "export", "import", "restore");
        alias("export", "backup", "copy config");
        alias("import", "paste", "restore");
        alias("pet", "pets");
        alias("pets", "pet");
        alias("fish", "fishing");
        alias("farm", "farming", "garden");
        alias("garden", "farming");
        alias("mine", "mining");
        alias("kuudra", "crimson");
        alias("crosshair", "cursor", "reticle");
        alias("particle", "particles");
        alias("particles", "particle");
    }

    static String norm(String s) {
        if (s == null) return "";
        return s.replaceAll("§.", "").toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9%+']+", " ").trim();
    }

    /** "slayerHudEnabled" as "slayer Hud Enabled", so a config key is searchable by its words. */
    static String splitCamel(String key) {
        return key.replaceAll("([a-z0-9])([A-Z])", "$1 $2").replace('_', ' ');
    }

    private static String[] words(String s) { return s.isEmpty() ? new String[0] : s.split(" "); }

    /** The words of a query: lower-case, punctuation dropped, at most eight. */
    public static List<String> tokens(String query) {
        List<String> out = new ArrayList<>();
        for (String w : norm(query).split(" ")) {
            if (w.isEmpty()) continue;
            out.add(w);
            if (out.size() == 8) break;
        }
        return out;
    }

    /** How well one word (or alias phrase) is found in a row, without typo tolerance. 0 = not found. */
    static int exact(Entry e, String t) {
        int best = 0;
        for (String w : e.labelWords) {
            if (w.equals(t)) best = Math.max(best, 100);
            else if (w.startsWith(t)) best = Math.max(best, 85);
        }
        if (best < 65 && e.label.contains(t)) best = 65;
        if (best < 70) {
            for (String w : e.keywordWords) {
                if (w.equals(t)) best = Math.max(best, 70);
                else if (w.startsWith(t)) best = Math.max(best, 60);
            }
            if (best < 45 && e.keywords.contains(t)) best = 45;
        }
        if (best < 42 && wordStarts(e.section, t)) best = 42;
        if (best < 32 && e.section.contains(t)) best = 32;
        if (best < 35 && e.keys.contains(t)) best = 35;
        if (best < 30 && wordStarts(e.category, t)) best = 30;
        if (best < 25 && wordStarts(e.description, t)) best = 25;
        if (best < 15 && e.description.contains(t)) best = 15;
        return best;
    }

    private static boolean wordStarts(String text, String t) {
        return text.startsWith(t) || text.contains(" " + t);
    }

    /** A word that is nowhere to be found may still be a typing mistake away from a label or keyword word. */
    static int fuzzy(Entry e, String t) {
        if (t.length() < 4) return 0;
        int allowed = t.length() >= 8 ? 2 : 1;
        for (String w : e.labelWords) if (close(w, t, allowed)) return 28;
        for (String w : e.keywordWords) if (close(w, t, allowed)) return 20;
        return 0;
    }

    private static boolean close(String word, String typed, int allowed) {
        if (Math.abs(word.length() - typed.length()) > allowed) {
            // the typed word may be the start of a longer one: compare with its beginning
            if (word.length() > typed.length()) return distance(word.substring(0, typed.length()), typed, allowed) <= allowed;
            return false;
        }
        return distance(word, typed, allowed) <= allowed;
    }

    /** Edit distance where a swap of two neighbouring letters counts once; stops caring above max. */
    static int distance(String a, String b, int max) {
        int n = a.length(), m = b.length();
        if (Math.abs(n - m) > max) return max + 1;
        int[][] d = new int[n + 1][m + 1];
        for (int i = 0; i <= n; i++) d[i][0] = i;
        for (int j = 0; j <= m; j++) d[0][j] = j;
        for (int i = 1; i <= n; i++) {
            int rowMin = Integer.MAX_VALUE;
            for (int j = 1; j <= m; j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                int v = Math.min(Math.min(d[i - 1][j] + 1, d[i][j - 1] + 1), d[i - 1][j - 1] + cost);
                if (i > 1 && j > 1 && a.charAt(i - 1) == b.charAt(j - 2) && a.charAt(i - 2) == b.charAt(j - 1))
                    v = Math.min(v, d[i - 2][j - 2] + 1);
                d[i][j] = v;
                rowMin = Math.min(rowMin, v);
            }
            if (rowMin > max) return max + 1;
        }
        return d[n][m];
    }

    /** The score of one typed word against a row, aliases and typos included. 0 = the row does not have it. */
    static int score(Entry e, String token) {
        int best = exact(e, token);
        String[] means = ALIASES.get(token);
        if (means != null) {
            for (String m : means) best = Math.max(best, exact(e, m) * 9 / 10);
        }
        if (best == 0) best = fuzzy(e, token);
        return best;
    }

    /**
     * The rows that match a query, best first. An empty query matches nothing (the
     * screen shows its normal pages then).
     */
    public static List<Hit> search(List<Entry> index, String query) {
        List<String> tokens = tokens(query);
        List<Hit> out = new ArrayList<>();
        if (tokens.isEmpty()) return out;
        String whole = String.join(" ", tokens);
        for (Entry e : index) {
            if (!reachable(e)) continue;
            int total = 0;
            boolean all = true;
            for (String t : tokens) {
                int s = score(e, t);
                if (s == 0) { all = false; break; }
                total += s;
            }
            if (!all) continue;
            if (tokens.size() > 1 && e.label.contains(whole)) total += 60;          // the words in order, in the label
            if (e.label.equals(whole)) total += 100;
            out.add(new Hit(e.setting, total, e.order));
        }
        out.sort(Comparator.comparingInt((Hit h) -> -h.score()).thenComparingInt(Hit::order));
        return out;
    }

    /** The label words nearest to a query that found nothing, to suggest: up to three. */
    /** False for a row the player cannot get to right now: a locked page, a section that is still a surprise. */
    static boolean reachable(Entry e) {
        Setting<?> st = e.setting;
        Section sec = st.section();
        if (sec == null) return true;
        if (!sec.available()) return false;
        if (sec.category() != null && !sec.category().available()) return false;
        return st.available();
    }

    public static List<String> suggestions(List<Entry> index, String query) {
        List<String> tokens = tokens(query);
        List<String> out = new ArrayList<>();
        if (tokens.isEmpty()) return out;
        String t = tokens.get(0);
        int bestD = 3;
        for (Entry e : index) {
            if (!reachable(e)) continue;
            for (String w : e.labelWords) {
                if (w.length() < 4 || out.contains(w)) continue;
                int d = distance(w, t, 2);
                if (d <= 2 && d <= bestD) {
                    if (d < bestD) { out.clear(); bestD = d; }
                    if (out.size() < 3) out.add(w);
                }
            }
        }
        return out;
    }
}
