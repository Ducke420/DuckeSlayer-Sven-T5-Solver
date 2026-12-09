package com.duckeslayer.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The settings file is the full DuckeAddons' file too: what this mod does not know must come through untouched. */
class SharedConfigTest {

    @Test
    void keepsEverySettingOfTheFullMod(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("duckeaddons.txt");
        // a slice of a real DuckeAddons file: booleans, whole numbers, decimals, text, text with '=' in it
        Files.write(file, List.of(
                "bazaarTaxPct=1.25",
                "buttonColorHex=333344",
                "dianaWarpKey=82",
                "masterEnabled=false",
                "priceIdOverrides={\"chimera i\":\"ULTIMATE_CHIMERA;1\"}",
                "ratPetEnabled=true",
                "searchBarBorder=32099C",
                "slayerHudX=40",
                "someNote=a=b=c",
                "tooltipScaleValue=0.7"));
        DuckeAddonsConfig.initForTest(file.toFile());

        assertEquals(40, DuckeAddonsConfig.getInt("slayerHudX", 5));
        assertEquals("a=b=c", DuckeAddonsConfig.getString("someNote", ""));

        DuckeAddonsConfig.setInt("slayerHudX", 77);
        DuckeAddonsConfig.setBoolean("svenT5Solver", false);
        DuckeAddonsConfig.flushNow();

        List<String> after = Files.readAllLines(file);
        assertEquals(List.of(
                "bazaarTaxPct=1.25",
                "buttonColorHex=333344",
                "dianaWarpKey=82",
                "masterEnabled=false",
                "priceIdOverrides={\"chimera i\":\"ULTIMATE_CHIMERA;1\"}",
                "ratPetEnabled=true",
                "searchBarBorder=32099C",
                "slayerHudX=77",
                "someNote=a=b=c",
                "svenT5Solver=false",
                "tooltipScaleValue=0.7"), after);
    }

    @Test
    void theFullModsMainSwitchDoesNotSwitchThisModOff(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("duckeaddons.txt");
        Files.write(file, List.of("masterEnabled=false", "slayerHudEnabled=true"));
        DuckeAddonsConfig.initForTest(file.toFile());
        assertTrue(DuckeAddonsConfig.getBoolean("slayerHudEnabled", true));
        assertTrue(DuckeAddonsConfig.getBoolean("svenT5Solver", true));
    }

    @Test
    void nothingIsWrittenWhenNothingChanged(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("duckeaddons.txt");
        DuckeAddonsConfig.initForTest(file.toFile());
        assertEquals(5, DuckeAddonsConfig.getInt("slayerHudX", 5));
        DuckeAddonsConfig.flushNow();
        assertFalse(Files.exists(file), "reading a setting must not create the file");
    }
}
