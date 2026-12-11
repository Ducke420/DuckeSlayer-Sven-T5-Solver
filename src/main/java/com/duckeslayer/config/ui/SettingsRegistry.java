package com.duckeslayer.config.ui;

import com.duckeslayer.config.StatusEffectsSetting;
import com.duckeslayer.slayer.BossLine;
import com.duckeslayer.sven.SvenT5;

import java.util.ArrayList;
import java.util.List;

/**
 * Every setting the settings screen shows, as its list of categories.
 *
 * <p>Each row is the full DuckeAddons' row of the same name: it sits in the category and
 * section the full mod has it in (same ids, same order), has its label, and is stored
 * where the full mod stores it. So a setting changed here is the setting the full mod
 * shows, and a section folded here is folded there. The one row the full mod does not
 * have is "Line to Your Boss", in a section of its own.
 *
 * <p>Descriptions are one short line each, saying what the row does and nothing more
 * (user request). The full mod's "Profit Tab in Slayer Timer" row is not here: the split
 * button on the timer itself is that switch.
 */
public final class SettingsRegistry {

    private SettingsRegistry() {}

    /** A fresh list of categories. Cheap: rows are small objects, and values are read when drawn. */
    public static List<Category> build() {
        List<Category> out = new ArrayList<>();
        Category c;
        Section s;

        // ── General ──
        c = new Category("general", "General", "\u2699", 0xFFFF55FF).blurb("Camera and the small conveniences.");
        s = c.section("general.camera", "Camera & view").keywords("qol", "sneak", "crouch", "1.8");
        s.add(Toggle.of("oldCrouch", false, "1.8.9 Sneak", "1.8.9-style sneak camera."));
        out.add(c);

        // ── HUD & Overlays ──
        c = new Category("hud", "HUD & Overlays", "\u25A3", 0xFF55FFFF).blurb("What is drawn on the game screen.");
        s = c.section("hud.general", "General").keywords("misc", "qol", "potion", "effects");
        s.add(Toggle.of("Hide Status Effects", "Hides potion effects in the inventory and on screen.",
                StatusEffectsSetting::hide, StatusEffectsSetting::set));
        out.add(c);

        // ── Slayer ──
        c = new Category("slayer", "Slayer", "\u2694", 0xFFFF5555).blurb("Slayer quests and bosses.");

        s = c.section("slayer.slayertimerhud", "Slayer Timer HUD").keywords("slayers", "kill times", "panel");
        s.add(Toggle.of("slayerHudEnabled", true, "Slayer Timer HUD", "Boss kill timer with your best and last time."));

        s = c.section("slayer.profitpack", "Item Profit Tracker").keywords("slayers", "coins", "drops", "money");
        s.add(Toggle.of("slayerProfitEnabled", true, "Slayer Profit Tracker", "Tracks slayer drops and profit."));

        // not in the full mod (yet): a section of its own, so nothing of the full mod's is displaced
        s = c.section("slayer.bossline", "Boss Line").keywords("slayers", "tracer", "line", "find", "esp");
        s.add(Toggle.of(BossLine.KEY, BossLine.DEFAULT, "Line to Your Boss", "Draws a line from your crosshair to your own boss."));

        s = c.section("slayer.wolf", "Wolf Slayer (Sven)")
                .keywords("slayers", "sven", "packmaster", "wolf", "alpha chief", "possessed", "tier 5", "t5");
        s.add(Toggle.of("svenT5Solver", true, "T5 Possessed Wolf Solver", "Highlights the Alpha Chief to kill in Tier V."));
        s.add(Choice.ofString("svenT5Style", "glow", "Highlight Style", "How the wolf is highlighted.")
                .option("glow", "Glow").option("both", "Glow and box").option("box", "Box"));
        s.add(Toggle.of("svenT5Record", SvenT5.RECORD_DEFAULT, "Record T5 Sven Fights", "Saves Tier V fight recordings to your computer."));
        out.add(c);

        return out;
    }
}
