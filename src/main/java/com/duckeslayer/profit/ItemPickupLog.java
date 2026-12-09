package com.duckeslayer.profit;

import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

import java.util.HashMap;
import java.util.Map;

/**
 * Notices what the player picks up: every tick the inventory is counted by item name,
 * and whatever there is more of than a tick ago, with no screen open, is handed to the
 * profit tracker as a gain. (The full DuckeAddons' class of this name also draws a
 * "+3 Enchanted Bread" log on screen and feeds its other trackers; here it only feeds
 * the slayer profit tracker.)
 *
 * <p>Nothing is counted while a screen is open or just after one closed, so buying from
 * the Bazaar, taking from a chest or pulling from a sack is never a drop.
 */
public final class ItemPickupLog {

    private ItemPickupLog() {}

    private static Map<String, Integer> lastCounts = new HashMap<>();
    private static long suppressUntil = 0;
    private static boolean screenWasOpen = false;
    private static long postCloseGraceUntil = 0;

    private static final java.util.Set<String> JUNK_NAMES = java.util.Set.of(
            "Close", "Go Back", "Next Page", "Previous Page", "SkyBlock Menu", "Click to view!");

    private static boolean isJunkName(String n) {
        if (n == null) return true;
        String t = n.trim();
        if (t.isEmpty()) return true;
        for (String j : JUNK_NAMES) if (t.startsWith(j)) return true;
        return false;
    }

    public static void tick(Minecraft mc) {
        if (!SlayerProfitTracker.enabled()) return;
        if (mc.player == null) { lastCounts.clear(); return; }
        try {
            Map<String, Integer> counts = new HashMap<>();
            for (ItemStack st : mc.player.getInventory().getNonEquipmentItems()) {
                if (st == null || st.isEmpty()) continue;
                // Arrows leave and re-enter the inventory with every shot.
                if (st.getItem() instanceof net.minecraft.world.item.ArrowItem) continue;
                String name = st.getHoverName().getString().replaceAll("§.", "");
                if (name.equals("Enchanted Book")) {
                    // every book has this name; which enchantment it is stands in its data
                    String[] r = resolveEnchantBook(st);
                    if (r != null) {
                        name = r[0];
                        SlayerProfitTracker.registerId(r[0], r[1]);
                    }
                }
                counts.merge(name, st.getCount(), Integer::sum);
            }
            // a stack held on the cursor has not left the inventory
            try {
                ItemStack carried = mc.player.containerMenu != null
                        ? mc.player.containerMenu.getCarried() : ItemStack.EMPTY;
                if (carried != null && !carried.isEmpty()) {
                    counts.merge(carried.getHoverName().getString().replaceAll("§.", ""),
                            carried.getCount(), Integer::sum);
                }
            } catch (Throwable ignored) {}
            long now = System.currentTimeMillis();
            if (lastCounts.isEmpty() || now < suppressUntil) {
                lastCounts = counts;
                return;
            }
            if (mc.gui.screen() != null) {
                lastCounts = counts;
                screenWasOpen = true;
                return;
            }
            if (screenWasOpen) {
                screenWasOpen = false;
                postCloseGraceUntil = now + 600;
            }
            if (now < postCloseGraceUntil) {
                lastCounts = counts;
                return;
            }
            for (var e : counts.entrySet()) {
                if (isJunkName(e.getKey())) continue;
                int prev = lastCounts.getOrDefault(e.getKey(), 0);
                if (e.getValue() > prev) {
                    try { SlayerProfitTracker.onItemGain(e.getKey(), e.getValue() - prev); } catch (Throwable ignored) {}
                }
            }
            lastCounts = counts;
        } catch (Throwable ignored) {}
    }

    public static String[] resolveEnchantBookPublic(ItemStack st) {
        return resolveEnchantBook(st);
    }

    /** {name as "Sharpness VII", id as "SHARPNESS;7", "1" for an ultimate enchantment else "0"}, or null. */
    private static String[] resolveEnchantBook(ItemStack st) {
        try {
            CustomData data = st.get(DataComponents.CUSTOM_DATA);
            CompoundTag custom = data == null ? null : data.copyTag();
            if (custom == null) return null;
            java.util.Optional<CompoundTag> ench = custom.getCompound("enchantments");
            if (ench.isEmpty()) {
                java.util.Optional<CompoundTag> wrap = custom.getCompound("ExtraAttributes");
                if (wrap.isPresent()) ench = wrap.get().getCompound("enchantments");
            }
            if (ench.isEmpty()) return null;
            for (var e : ench.get().entrySet()) {
                String rawKey = e.getKey();
                int tier = ench.get().getInt(rawKey).orElse(0);
                boolean ultimate = rawKey.startsWith("ultimate_");
                String words = (ultimate ? rawKey.substring("ultimate_".length()) : rawKey)
                        .replace('_', ' ').toLowerCase(java.util.Locale.ROOT).trim();
                if (words.isEmpty()) continue;
                StringBuilder sb = new StringBuilder();
                for (String w : words.split(" ")) {
                    if (w.isEmpty()) continue;
                    if (sb.length() > 0) sb.append(' ');
                    sb.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
                }
                String[] roman = {"", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"};
                if (tier > 0) sb.append(' ').append(tier < roman.length ? roman[tier] : String.valueOf(tier));
                String neuId = rawKey.toUpperCase(java.util.Locale.ROOT) + ";" + tier;
                return new String[]{sb.toString(), neuId, ultimate ? "1" : "0"};
            }
        } catch (Throwable ignored) {}
        return null;
    }

    /** Joining a server: the inventory arrives a slot at a time, which must not read as pickups. */
    public static void resetBaseline() {
        lastCounts.clear();
        suppressUntil = System.currentTimeMillis() + 2000;
    }
}
