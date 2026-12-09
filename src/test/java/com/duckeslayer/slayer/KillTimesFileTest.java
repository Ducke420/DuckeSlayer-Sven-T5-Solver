package com.duckeslayer.slayer;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Personal kill times live in the file the full DuckeAddons keeps them in, in its format.
 * The test runs in the build's own working folder, so the path below is not a player's.
 */
class KillTimesFileTest {

    @Test
    void readsAFileOfTheFullModAndAddsToItInTheSameFormat() throws Exception {
        Path file = Paths.get("config", "duckeaddons", "slayer_times.json");
        Files.createDirectories(file.getParent());
        // exactly what DuckeAddons 0.16 writes
        Files.writeString(file, """
                {
                  "SVEN_PACKMASTER:4": [
                    {
                      "durationMs": 41250,
                      "killedAtEpochMs": 1765200000000
                    },
                    {
                      "durationMs": 38900,
                      "killedAtEpochMs": 1765100000000
                    }
                  ],
                  "REVENANT_HORROR:5": [
                    {
                      "durationMs": 67523,
                      "killedAtEpochMs": 1765000000000
                    }
                  ]
                }
                """);
        try {
            SlayerKillStore.load();
            assertEquals(2, SlayerKillStore.getKillCount(SlayerBoss.SVEN_PACKMASTER, 4));
            assertEquals(38900, SlayerKillStore.getFastest(SlayerBoss.SVEN_PACKMASTER, 4).durationMs());
            assertEquals("1:07.523", SlayerKillStore.formatDuration(
                    SlayerKillStore.getFastest(SlayerBoss.REVENANT_HORROR, 5).durationMs()));

            SlayerKillStore.AddResult slower = SlayerKillStore.addKill(SlayerBoss.SVEN_PACKMASTER, 4, 40000);
            assertFalse(slower.wasNewPB());
            SlayerKillStore.AddResult faster = SlayerKillStore.addKill(SlayerBoss.SVEN_PACKMASTER, 4, 30000);
            assertTrue(faster.wasNewPB());
            assertEquals(38900, faster.previousBestMs());

            JsonObject root = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            JsonArray sven = root.getAsJsonArray("SVEN_PACKMASTER:4");
            assertEquals(4, sven.size());
            assertEquals(30000, sven.get(0).getAsJsonObject().get("durationMs").getAsLong()); // newest first
            assertTrue(sven.get(0).getAsJsonObject().has("killedAtEpochMs"));
            assertEquals(1, root.getAsJsonArray("REVENANT_HORROR:5").size());                 // untouched
        } finally {
            Files.deleteIfExists(file);
        }
    }
}
