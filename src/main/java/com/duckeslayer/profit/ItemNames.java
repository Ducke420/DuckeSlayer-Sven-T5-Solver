package com.duckeslayer.profit;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The name of every SkyBlock item by its id, which is how the profit tracker gets from
 * "Hamster Wheel" in the inventory to HAMSTER_WHEEL in the price lists.
 *
 * <p>The full DuckeAddons reads this from the item files it downloads into
 * {@code config/duckeaddons/skyblock_items}. This mod downloads nothing of the kind: it
 * carries the list ({@code assets/duckeslayer/items.txt}, one {@code ID|Name} a line).
 * The list has names only, so an item's name is drawn in its rarity colour when that
 * folder is there to read the colour from (it is on any computer the full mod has run
 * on), and in white otherwise.
 */
public final class ItemNames {

    private ItemNames() {}

    private static volatile List<String> ids;
    private static final Map<String, String> names = new ConcurrentHashMap<>();

    private static synchronized void load() {
        if (ids != null) return;
        List<String> out = new ArrayList<>(8192);
        try (InputStream in = ItemNames.class.getResourceAsStream("/assets/duckeslayer/items.txt")) {
            if (in != null) {
                BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
                String line;
                while ((line = r.readLine()) != null) {
                    int bar = line.indexOf('|');
                    if (bar <= 0 || bar == line.length() - 1) continue;
                    String id = line.substring(0, bar);
                    names.put(id, line.substring(bar + 1));
                    out.add(id);
                }
            }
        } catch (Throwable t) {
            System.out.println("[DuckeSlayer] item list could not be read: " + t);
        }
        ids = out;
    }

    /** Every known item id. */
    public static List<String> allIds() {
        load();
        return ids;
    }

    /** The item's name, with its rarity colour when that is known; null for an id that is not in the list. */
    public static String displayName(String id) {
        load();
        String plain = names.get(id);
        if (plain == null) return null;
        String colored = fromItemFile(id, plain);
        return colored != null ? colored : plain;
    }

    /** The coloured name from the full mod's item file for this id, when there is one and it is the same name. */
    private static String fromItemFile(String id, String plain) {
        try {
            Path f = Minecraft.getInstance().gameDirectory.toPath()
                    .resolve("config").resolve("duckeaddons").resolve("skyblock_items").resolve(id + ".json");
            if (!Files.isRegularFile(f)) return null;
            JsonObject jo = JsonParser.parseString(Files.readString(f)).getAsJsonObject();
            if (!jo.has("displayname")) return null;
            String dn = jo.get("displayname").getAsString().trim();
            return dn.replaceAll("§.", "").trim().equalsIgnoreCase(plain.trim()) ? dn : null;
        } catch (Throwable t) {
            return null;
        }
    }
}
