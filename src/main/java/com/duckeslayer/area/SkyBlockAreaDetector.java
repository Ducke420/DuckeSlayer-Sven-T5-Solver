package com.duckeslayer.area;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.DisplaySlot;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Determines the current SkyBlock area from the in-game scoreboard.
 *
 * <p>SkyBlock renders its HUD via a sidebar scoreboard. The first couple of lines typically read
 * something like:
 * <pre>
 * SKYBLOCK
 *  ⏣ Hub
 *  12/11/24
 *  ...
 * </pre>
 * We strip color codes, strip the world symbols, and match the line that begins with the area
 * glyph ({@code ⏣} for overworld, {@code ф} for the Rift). As a fallback we also consult the
 * player's team prefix/suffix (which Hypixel uses for the scoreboard header on some servers).
 *
 * <p>Detection is cached per-tick — there's no point re-reading the scoreboard every frame when
 * waypoints are rendered 60+ times a second.
 */
public final class SkyBlockAreaDetector {

    private SkyBlockAreaDetector() {}

    private static WaypointArea cachedArea = WaypointArea.UNKNOWN;
    private static WaypointArea lastKnownArea = WaypointArea.UNKNOWN;
    private static String cachedRawArea = "";
    private static long lastPollGameTime = -1L;
    private static boolean locrawDetected = false;

    /** Set area from the server's JSON locraw message (most reliable). */
    public static void setFromLocraw(String mode, String map) {
        WaypointArea area = WaypointArea.UNKNOWN;
        if (map != null && !map.isEmpty()) {
            area = WaypointArea.fromScoreboard(map);
        }
        if (area == WaypointArea.UNKNOWN && mode != null) {
            area = mapModeToArea(mode);
        }
        if (area != WaypointArea.UNKNOWN) {
            if (area != cachedArea) {
                System.out.println("[DuckeSlayer] Area set from locraw: " + area + " (mode=" + mode + " map=" + map + ")");
            }
            cachedArea = area;
            lastKnownArea = area;
            cachedRawArea = map != null ? map : mode;
            locrawDetected = true;
        }
    }

    /** Mark as a non-SkyBlock server (vanilla, other Hypixel game, etc.) */
    public static void setVanilla() {
        if (cachedArea != WaypointArea.VANILLA) {
            System.out.println("[DuckeSlayer] Non-SkyBlock server detected — using VANILLA area");
        }
        cachedArea = WaypointArea.VANILLA;
        lastKnownArea = WaypointArea.VANILLA;
        cachedRawArea = "vanilla";
        locrawDetected = true;
    }

    private static WaypointArea mapModeToArea(String mode) {
        if (mode == null) return WaypointArea.UNKNOWN;
        return switch (mode.toLowerCase(Locale.ROOT)) {
            case "hub" -> WaypointArea.HUB;
            case "combat_1" -> WaypointArea.CRIMSON_ISLE;
            case "combat_2" -> WaypointArea.THE_END;
            case "combat_3" -> WaypointArea.SPIDERS_DEN;
            case "mining_1" -> WaypointArea.GOLD_MINES;
            case "mining_2" -> WaypointArea.DEEP_CAVERNS;
            case "mining_3" -> WaypointArea.DWARVEN_MINES;
            case "crystal_hollows" -> WaypointArea.CRYSTAL_HOLLOWS;
            case "farming_1" -> WaypointArea.THE_FARM;
            case "foraging_1" -> WaypointArea.THE_PARK;
            case "garden" -> WaypointArea.GARDEN;
            case "dungeon_hub" -> WaypointArea.DUNGEON_HUB;
            case "dungeon" -> WaypointArea.CATACOMBS;
            case "dynamic" -> WaypointArea.PRIVATE_ISLAND;
            case "dark_auction" -> WaypointArea.DARK_AUCTION;
            case "winter" -> WaypointArea.JERRYS_WORKSHOP;
            case "rift" -> WaypointArea.THE_PARK;
            case "mineshaft" -> WaypointArea.MINESHAFT;
            case "glacite" -> WaypointArea.GLACITE_TUNNELS;
            case "backwater_bayou" -> WaypointArea.BACKWATER_BAYOU;
            default -> WaypointArea.UNKNOWN;
        };
    }

    /** Force a fresh read next call (e.g. after a server switch). */
    public static void invalidate() {
        cachedArea = WaypointArea.UNKNOWN;
        cachedRawArea = "";
        lastPollGameTime = -1L;
        locrawDetected = false;
        // NOTE: lastKnownArea is intentionally NOT reset — it persists across world changes
        // so waypoints don't go to UNKNOWN during the brief gap before the API/scoreboard reports
    }

    public static WaypointArea current() {
        refreshIfStale();
        // If current detection returned UNKNOWN, use last known area as fallback
        if (cachedArea == WaypointArea.UNKNOWN && lastKnownArea != WaypointArea.UNKNOWN) {
            return lastKnownArea;
        }
        return cachedArea;
    }

    public static String rawAreaName() {
        refreshIfStale();
        return cachedRawArea;
    }

    private static void refreshIfStale() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null || mc.player == null) return;
        long now = mc.level.getGameTime();
        if (now == lastPollGameTime) return;
        lastPollGameTime = now;

        // If the Hypixel Mod API (or a previous scoreboard read) already nailed the area,
        // skip. The API will push a fresh ClientboundLocationPacket on every island change.
        if (locrawDetected && cachedArea != WaypointArea.UNKNOWN) return;

        WaypointArea oldArea = cachedArea;

        // 1) Scoreboard sidebar lines — fallback for the brief window before the API fires,
        //    or for servers where the API isn't installed on the backend.
        String raw = readSidebarArea(mc);
        if (raw != null && !raw.isEmpty()) {
            cachedRawArea = raw;
            cachedArea = WaypointArea.fromScoreboard(raw);
            if (cachedArea != WaypointArea.UNKNOWN) {
                lastKnownArea = cachedArea;
                if (cachedArea != oldArea) {
                    System.out.println("[DuckeSlayer] Area changed: " + oldArea + " -> " + cachedArea + " (raw: " + raw + ")");
                }
                return;
            }
        }

        // 2) Team prefix/suffix fallback
        String teamRaw = readTeamArea(mc);
        if (teamRaw != null && !teamRaw.isEmpty()) {
            WaypointArea fromTeam = WaypointArea.fromScoreboard(teamRaw);
            if (fromTeam != WaypointArea.UNKNOWN) {
                cachedRawArea = teamRaw;
                cachedArea = fromTeam;
                lastKnownArea = fromTeam;
                if (cachedArea != oldArea) {
                    System.out.println("[DuckeSlayer] Area changed (team): " + oldArea + " -> " + cachedArea + " (raw: " + teamRaw + ")");
                }
            }
        }
    }

    private static String readSidebarArea(Minecraft mc) {
        Scoreboard board = mc.level.getScoreboard();
        if (board == null) return null;

        Objective sidebar = board.getDisplayObjective(DisplaySlot.SIDEBAR);
        if (sidebar == null) return null;

        List<PlayerScoreEntry> scores = new ArrayList<>(board.listPlayerScores(sidebar));
        scores.sort(Comparator.comparingInt(PlayerScoreEntry::value).reversed());

        // Collect ALL sidebar lines, stripping formatting
        List<String> allLines = new ArrayList<>();
        for (PlayerScoreEntry entry : scores) {
            String owner = entry.owner();
            if (owner == null) continue;

            PlayerTeam team = board.getPlayersTeam(owner);
            String display;
            if (team != null) {
                String pre = team.getPlayerPrefix().getString();
                String suf = team.getPlayerSuffix().getString();
                display = pre + owner + suf;
            } else {
                display = owner;
            }

            String stripped = ChatFormatting.stripFormatting(display);
            if (stripped == null) continue;
            // Also strip any remaining §X codes that ChatFormatting.stripFormatting misses
            stripped = stripped.replaceAll("§.", "").trim();
            if (!stripped.isEmpty()) {
                allLines.add(stripped);
            }
        }

        // First pass: check ALL lines for island name matches
        for (String line : allLines) {
            WaypointArea match = WaypointArea.fromScoreboard(line);
            if (match != WaypointArea.UNKNOWN) {
                return line.toLowerCase(Locale.ROOT);
            }
        }

        // Fallback: return first line with an area symbol
        for (String line : allLines) {
            if (line.contains("⏣") || line.contains("ф") || line.contains("⊙")
                    || line.contains("Ⓑ") || line.contains("ᛝ")) {
                return line.toLowerCase(Locale.ROOT);
            }
        }
        return null;
    }

    private static String readTeamArea(Minecraft mc) {
        Scoreboard board = mc.level.getScoreboard();
        if (board == null) return null;
        for (PlayerTeam team : board.getPlayerTeams()) {
            try {
                String pre = team.getPlayerPrefix().getString();
                String suf = team.getPlayerSuffix().getString();
                String combined = pre + suf;
                String stripped = ChatFormatting.stripFormatting(combined);
                if (stripped == null) continue;
                stripped = stripped.replaceAll("§.", "").trim();
                // Check for island match
                WaypointArea match = WaypointArea.fromScoreboard(stripped);
                if (match != WaypointArea.UNKNOWN) {
                    return stripped.toLowerCase(Locale.ROOT);
                }
            } catch (Exception ignored) {}
        }
        return null;
    }
}
