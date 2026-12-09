package com.duckeslayer.profit;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * What an item is worth, for the profit tracker. Two public price lists, both read in
 * the background and kept for a minute or so; a lookup never waits for the network:
 * <ul>
 *   <li>the Bazaar, from Hypixel's own public API (no key needed);</li>
 *   <li>the lowest BIN of each Auction House item, from eliteskyblock.com's list, the
 *       one SkyHanni uses.</li>
 * </ul>
 * Both requests are plain downloads of a public list. Nothing about the player is sent.
 *
 * <p>The rule is the full DuckeAddons' one: what buying the item on the Bazaar right now
 * costs; when nobody is selling it there, what selling it there pays; and for what the
 * Bazaar does not carry, the lowest BIN. (The full mod asks Coflnet for a live lowest
 * BIN before it falls back to that list; this mod goes to the list directly, so an
 * Auction House item can be priced a little differently here.)
 */
public final class Prices {

    private Prices() {}

    private static final String BAZAAR_URL = "https://api.hypixel.net/v2/skyblock/bazaar";
    private static final String LOWEST_BIN_URL = "https://api.eliteskyblock.com/resources/auctions/neu";

    /** {what buying one costs, what selling one pays}, by item id. */
    private static final PriceList<double[]> bazaar = new PriceList<>(BAZAAR_URL, 60_000L, "bazaar") {
        @Override Map<String, double[]> parse(JsonObject root) {
            Map<String, double[]> out = new HashMap<>();
            JsonObject products = root.getAsJsonObject("products");
            if (products == null) return out;
            for (Map.Entry<String, JsonElement> e : products.entrySet()) {
                JsonObject quick = e.getValue().getAsJsonObject().getAsJsonObject("quick_status");
                if (quick == null) continue;
                // Hypixel's names read backwards: "buyPrice" is the lowest sell offer (what
                // buying costs), "sellPrice" the highest buy order (what selling pays).
                double[] d = {num(quick, "buyPrice"), num(quick, "sellPrice")};
                String key = e.getKey();
                out.put(key, d);
                // An enchanted book is ENCHANTMENT_ULTIMATE_CHIMERA_1 on the Bazaar and
                // ULTIMATE_CHIMERA;1 everywhere else in the mod.
                if (key.startsWith("ENCHANTMENT_")) {
                    int cut = key.lastIndexOf('_');
                    String tail = key.substring(cut + 1);
                    if (cut > 0 && !tail.isEmpty() && tail.chars().allMatch(Character::isDigit)) {
                        String semi = key.substring(0, cut) + ";" + tail;
                        out.put(semi, d);
                        out.put(semi.substring("ENCHANTMENT_".length()), d);
                    }
                }
            }
            return out;
        }
    };

    private static final PriceList<Double> lowestBin = new PriceList<>(LOWEST_BIN_URL, 90_000L, "lowest BIN") {
        @Override Map<String, Double> parse(JsonObject root) {
            Map<String, Double> out = new HashMap<>();
            for (Map.Entry<String, JsonElement> e : root.entrySet()) {
                try {
                    double v = e.getValue().getAsDouble();
                    if (v > 0) out.put(e.getKey(), v);
                } catch (Exception ignored) {}
            }
            return out;
        }
    };

    private static double num(JsonObject o, String key) {
        try { return o.has(key) ? o.get(key).getAsDouble() : 0; } catch (Exception e) { return 0; }
    }

    private static String norm(String id) {
        return id.toUpperCase(java.util.Locale.ROOT).replace(' ', '_');
    }

    /** One item's price by its SkyBlock id; 0 while it is not known. */
    public static double unitPrice(String sbId) {
        try {
            String id = norm(sbId);
            double[] bz = bazaar.get(id);
            if (bz != null && bz[0] > 0) return bz[0];
            if (bz != null && bz[1] > 0) return bz[1];
            Double bin = lowestBin.get(id);
            return bin == null ? 0 : bin;
        } catch (Throwable t) {
            return 0;
        }
    }

    /** True once the Bazaar list is here. Asking starts the download when it is not. */
    public static boolean bazaarWarm() {
        return bazaar.ready();
    }

    /** True while the item is not on the Bazaar and the lowest-BIN list has not arrived yet. */
    public static boolean lowestBinPending(String sbId) {
        try {
            return bazaar.get(norm(sbId)) == null && !lowestBin.ready();
        } catch (Throwable t) {
            return false;
        }
    }

    /** A price list from one address: downloaded off the game's threads, kept for a while, replaced when stale. */
    private abstract static class PriceList<V> {
        private final String url, what;
        private final long ttlMs;
        private volatile Map<String, V> data = Map.of();
        private volatile long fetchedAt = 0, triedAt = 0;
        private volatile boolean fetching = false;

        PriceList(String url, long ttlMs, String what) {
            this.url = url; this.ttlMs = ttlMs; this.what = what;
        }

        abstract Map<String, V> parse(JsonObject root);

        V get(String id) {
            if (System.currentTimeMillis() - fetchedAt > ttlMs) refresh();
            return data.get(id);
        }

        boolean ready() {
            if (System.currentTimeMillis() - fetchedAt > ttlMs) refresh();
            return !data.isEmpty();
        }

        private void refresh() {
            long now = System.currentTimeMillis();
            // one download at a time, and after a failed one not again for 15 seconds
            if (fetching || now - triedAt < 15_000L) return;
            synchronized (this) {
                if (fetching || System.currentTimeMillis() - triedAt < 15_000L) return;
                fetching = true;
                triedAt = System.currentTimeMillis();
            }
            Thread t = new Thread(() -> {
                HttpURLConnection conn = null;
                try {
                    conn = (HttpURLConnection) URI.create(url).toURL().openConnection();
                    conn.setRequestMethod("GET");
                    conn.setConnectTimeout(5_000);
                    conn.setReadTimeout(15_000);
                    conn.setRequestProperty("User-Agent", "DuckeSlayer");
                    if (conn.getResponseCode() != 200) {
                        System.out.println("[DuckeSlayer/Price] " + what + ": HTTP " + conn.getResponseCode());
                        return;
                    }
                    Map<String, V> fresh;
                    try (InputStreamReader in = new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8)) {
                        fresh = parse(JsonParser.parseReader(in).getAsJsonObject());
                    }
                    if (!fresh.isEmpty()) {
                        data = fresh;
                        fetchedAt = System.currentTimeMillis();
                    }
                } catch (Throwable e) {
                    System.out.println("[DuckeSlayer/Price] " + what + " could not be read: " + e);
                } finally {
                    if (conn != null) conn.disconnect();
                    fetching = false;
                }
            }, "DuckeSlayer-Prices");
            t.setDaemon(true);
            t.start();
        }
    }
}
