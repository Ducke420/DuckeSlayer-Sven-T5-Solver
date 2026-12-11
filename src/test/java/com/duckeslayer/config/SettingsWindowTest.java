package com.duckeslayer.config;

import com.duckeslayer.config.ui.Category;
import com.duckeslayer.config.ui.Gfx;
import com.duckeslayer.config.ui.Section;
import com.duckeslayer.config.ui.Setting;
import com.duckeslayer.config.ui.SettingsRegistry;
import com.duckeslayer.config.ui.SettingsView;
import com.duckeslayer.config.ui.Ui;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The settings window, drawn into a recorder instead of the game: what it shows, and that its rows change what is stored. */
class SettingsWindowTest {

    /** Remembers every piece of text drawn and where. Six pixels a character, as near the game's font as a test needs. */
    private static final class Recorder implements Gfx {
        record Text(String s, int x, int y) {}
        final List<Text> texts = new ArrayList<>();

        static String plain(String s) { return s.replaceAll("§.", ""); }

        @Override public void fill(int x0, int y0, int x1, int y1, int argb) {}
        @Override public void text(String s, int x, int y, int argb, boolean shadow) { texts.add(new Text(plain(s), x, y)); }
        @Override public int width(String s) { return s == null ? 0 : plain(s).length() * 6; }
        @Override public void pushClip(int x0, int y0, int x1, int y1) {}
        @Override public void popClip() {}
        @Override public void pushScale(float scale, float px, float py) {}
        @Override public void popScale() {}

        Text find(String exact) {
            for (Text t : texts) if (t.s().equals(exact)) return t;
            return null;
        }

        boolean shows(String part) {
            for (Text t : texts) if (t.s().contains(part)) return true;
            return false;
        }
    }

    private static final class Host implements Ui.Host, SettingsView.Shell {
        @Override public String clipboard() { return ""; }
        @Override public void setClipboard(String s) {}
        @Override public boolean shiftDown() { return false; }
        @Override public boolean ctrlDown() { return false; }
        @Override public void navigate(String categoryId, String sectionId) {}
        @Override public void toast(String message) {}
        @Override public void rebuild() {}
        @Override public Object screen() { return null; }
        @Override public int screenWidth() { return 854; }
        @Override public int screenHeight() { return 480; }
        @Override public String version() { return "v1.1.0"; }
        @Override public String headerInfo() { return ""; }
        @Override public List<String> headerInfoTip() { return List.of(); }
        @Override public void close() {}
        @Override public List<SettingsView.FootButton> buttons() { return List.of(); }
    }

    private Recorder gfx;
    private Ui ui;
    private SettingsView view;
    private Path file, pvFile;

    @BeforeEach
    void open(@TempDir Path dir) {
        file = dir.resolve("duckeaddons.txt");
        DuckeAddonsConfig.initForTest(file.toFile());
        pvFile = dir.resolve("pv_config.json");
        StatusEffectsSetting.useFileForTest(pvFile);
        gfx = new Recorder();
        Host host = new Host();
        ui = new Ui(gfx, host);
        view = new SettingsView(ui, SettingsRegistry.build(), host, new SettingsView.State());
        frame();
    }

    private void frame() {
        gfx.texts.clear();
        ui.begin(0, 0);
        view.draw(854, 480);
    }

    /** Opens a category by its name in the sidebar. */
    private void category(String name) {
        click(gfx.find(name));
    }

    private void click(Recorder.Text at) {
        assertNotNull(at, "the thing to click is on screen");
        ui.mouseDown(0, at.x() + 2, at.y() + 2);
        ui.mouseUp();
        frame();
    }

    @Test
    void theListIsTheSameSectionsAsTheFullModWithOnlyThisModsRows() {
        List<String> seen = new ArrayList<>();
        for (Category c : SettingsRegistry.build()) {
            for (Section sec : c.sections()) {
                for (Setting<?> st : sec.settings()) seen.add(c.id + " / " + sec.id + " / " + st.label);
            }
        }
        assertEquals(List.of(
                "general / general.camera / 1.8.9 Sneak",
                "hud / hud.general / Hide Status Effects",
                "slayer / slayer.slayertimerhud / Slayer Timer HUD",
                "slayer / slayer.profitpack / Slayer Profit Tracker",
                "slayer / slayer.bossline / Line to Your Boss",   // this mod's own: the full mod has no such row
                "slayer / slayer.wolf / T5 Possessed Wolf Solver",
                "slayer / slayer.wolf / Highlight Style",
                "slayer / slayer.wolf / Record T5 Sven Fights"), seen);
    }

    @Test
    void theWindowShowsTheCategoriesAndTheOpenOnesRows() {
        assertTrue(gfx.shows("DuckeSlayer"), "title");
        assertNotNull(gfx.find("General"), "sidebar");
        assertNotNull(gfx.find("HUD & Overlays"), "sidebar");
        assertNotNull(gfx.find("Slayer"), "sidebar");
        assertTrue(gfx.shows("Camera & view"), "the first category is the one open");
        assertTrue(gfx.shows("1.8.9 Sneak"));
        assertTrue(gfx.shows("Made by Ducke420"));
        assertTrue(gfx.shows("v1.1.0"));
        // what belongs to the whole of DuckeAddons is not here
        assertFalse(gfx.shows("DuckeAddons"));
        assertFalse(gfx.shows("Mayor"));

        category("Slayer");
        assertTrue(gfx.shows("Item Profit Tracker"), "a section");
        assertTrue(gfx.shows("Wolf Slayer (Sven)"), "the section");
        assertTrue(gfx.shows("3 settings"));
        assertTrue(gfx.shows("T5 Possessed Wolf Solver"));
        assertTrue(gfx.shows("Highlight Style"));
        assertTrue(gfx.shows("Record T5 Sven Fights"));
        assertFalse(gfx.shows("1.8.9 Sneak"), "another category's row");
    }

    @Test
    void sneakIsOffUntilSwitchedOnAndIsStoredUnderTheFullModsKey() throws Exception {
        assertFalse(DuckeAddonsConfig.getBoolean("oldCrouch", false));
        click(gfx.find("1.8.9 Sneak"));
        assertTrue(DuckeAddonsConfig.getBoolean("oldCrouch", false));
        DuckeAddonsConfig.flushNow();
        assertTrue(Files.readAllLines(file).contains("oldCrouch=true"));
    }

    @Test
    void statusEffectsAreHiddenUntilSwitchedOffAndTheChoiceIsRemembered() throws Exception {
        assertTrue(StatusEffectsSetting.hide(), "hidden from the start, as in the full mod");
        assertFalse(Files.exists(pvFile), "asking does not create the file");
        category("HUD & Overlays");
        click(gfx.find("Hide Status Effects"));
        assertFalse(StatusEffectsSetting.hide());
        StatusEffectsSetting.useFileForTest(pvFile);          // as after a restart: read from the file again
        assertFalse(StatusEffectsSetting.hide());
    }

    @Test
    void theProfileViewersOtherSettingsInThatFileAreKept() throws Exception {
        // a slice of the full mod's pv_config.json
        Files.writeString(pvFile, """
                {
                  "showProfileButton": true,
                  "searchHistorySize": 50,
                  "crouchReduction": 0.77,
                  "hideStatusEffects": false,
                  "rarityHaloOptInMigrated": true,
                  "hypixelApiKey": "",
                  "lastViewedPlayer": "Someone"
                }
                """);
        StatusEffectsSetting.useFileForTest(pvFile);
        assertFalse(StatusEffectsSetting.hide(), "what the full mod stored is what holds here");
        StatusEffectsSetting.set(true);
        com.google.gson.JsonObject o = com.google.gson.JsonParser.parseString(Files.readString(pvFile)).getAsJsonObject();
        assertTrue(o.get("hideStatusEffects").getAsBoolean());
        assertEquals(7, o.size());
        assertEquals("Someone", o.get("lastViewedPlayer").getAsString());
        assertEquals(50, o.get("searchHistorySize").getAsInt());
        assertEquals(0.77, o.get("crouchReduction").getAsDouble(), 1e-9);
        assertTrue(o.get("rarityHaloOptInMigrated").getAsBoolean());
    }

    @Test
    void aFileThatIsNotSettingsIsLeftAlone() throws Exception {
        Files.writeString(pvFile, "[1, 2, 3]");
        StatusEffectsSetting.useFileForTest(pvFile);
        assertTrue(StatusEffectsSetting.hide());
        StatusEffectsSetting.set(false);
        assertFalse(StatusEffectsSetting.hide(), "the choice holds for the session");
        assertEquals("[1, 2, 3]", Files.readString(pvFile));
    }

    @Test
    void theTimerAndTheProfitTrackerAreSwitchedFromTheSlayerPage() throws Exception {
        category("Slayer");
        assertTrue(DuckeAddonsConfig.getBoolean("slayerHudEnabled", true));
        click(gfx.find("Slayer Timer HUD"));                   // the row: its section's header reads with an arrow in front
        assertFalse(DuckeAddonsConfig.getBoolean("slayerHudEnabled", true));
        assertTrue(DuckeAddonsConfig.getBoolean("slayerProfitEnabled", true));
        click(gfx.find("Slayer Profit Tracker"));
        assertFalse(DuckeAddonsConfig.getBoolean("slayerProfitEnabled", true));
        DuckeAddonsConfig.flushNow();
        assertTrue(Files.readAllLines(file).containsAll(List.of("slayerHudEnabled=false", "slayerProfitEnabled=false")));
    }

    @Test
    void splittingIsTheButtonsAloneAndIsStoredUnderTheFullModsKey() {
        category("Slayer");
        assertFalse(gfx.shows("Profit Tab in Slayer Timer"), "no row for it: the button on the timer is the switch");
        assertFalse(com.duckeslayer.slayer.SlayerHud.split(), "a tab of the timer from the start");
        com.duckeslayer.slayer.SlayerHud.setSplit(true);        // what the button does
        assertFalse(DuckeAddonsConfig.getBoolean("slayerProfitInTimer", true));
        assertTrue(com.duckeslayer.slayer.SlayerHud.split());
        com.duckeslayer.slayer.SlayerHud.setSplit(false);
        assertTrue(DuckeAddonsConfig.getBoolean("slayerProfitInTimer", true));
        assertFalse(com.duckeslayer.slayer.SlayerHud.split());
    }

    @Test
    void everyDescriptionIsOneShortLine() {
        for (Category c : SettingsRegistry.build()) {
            for (Section sec : c.sections()) {
                for (Setting<?> st : sec.settings()) {
                    String d = st.description;
                    assertNotNull(d, st.label);
                    assertTrue(d.length() <= 60, st.label + ": \"" + d + "\"");
                    assertTrue(d.endsWith(".") && !d.contains(". "), st.label + " is one sentence: " + d);
                }
            }
        }
    }

    @Test
    void theCreditLineSaysWhoWasHere() {
        Recorder.Text credit = gfx.find("Made by Ducke420");
        assertNotNull(credit);
        gfx.texts.clear();
        ui.begin(credit.x() + 3, credit.y() + 3);               // the mouse on the credit
        view.draw(854, 480);
        assertTrue(gfx.shows("IDontIRLTrade was here"));
        assertFalse(gfx.shows("Sybauner"));
    }

    @Test
    void clickingTheSolverRowSwitchesItOffAndOnAgain() throws Exception {
        assertTrue(DuckeAddonsConfig.getBoolean("svenT5Solver", true));
        category("Slayer");
        click(gfx.find("T5 Possessed Wolf Solver"));
        assertFalse(DuckeAddonsConfig.getBoolean("svenT5Solver", true));
        DuckeAddonsConfig.flushNow();
        assertTrue(Files.readAllLines(file).contains("svenT5Solver=false"), "stored under the full mod's key");
        click(gfx.find("T5 Possessed Wolf Solver"));
        assertTrue(DuckeAddonsConfig.getBoolean("svenT5Solver", true));
    }

    @Test
    void theHighlightStyleIsPickedByClickingIt() {
        assertEquals("glow", DuckeAddonsConfig.getString("svenT5Style", "glow"));
        category("Slayer");
        click(gfx.find("Box"));
        assertEquals("box", DuckeAddonsConfig.getString("svenT5Style", "glow"));
        click(gfx.find("Glow and box"));
        assertEquals("both", DuckeAddonsConfig.getString("svenT5Style", "glow"));
    }

    @Test
    void recordingIsOffUntilSwitchedOn() {
        assertFalse(DuckeAddonsConfig.getBoolean("svenT5Record", false));
        category("Slayer");
        click(gfx.find("Record T5 Sven Fights"));
        assertTrue(DuckeAddonsConfig.getBoolean("svenT5Record", false));
    }

    @Test
    void typingSearchesAndEscapeClearsIt() {
        for (char c : "record".toCharArray()) view.typed(String.valueOf(c));
        frame();
        assertEquals("record", view.query());
        assertTrue(gfx.shows("Record T5 Sven Fights"), "found from another category than the open one");
        assertFalse(gfx.shows("Highlight Style"), "rows that do not match are not listed");
        assertFalse(gfx.shows("1.8.9 Sneak"));
        assertTrue(view.key(256, 0), "Escape is taken by the search while there is one");
        frame();
        assertEquals("", view.query());
        assertTrue(gfx.shows("1.8.9 Sneak"), "back on the page that was open");
    }
}
