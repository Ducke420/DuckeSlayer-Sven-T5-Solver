package com.duckeslayer.config;

import com.duckeslayer.config.ui.Category;
import com.duckeslayer.config.ui.SettingsRegistry;
import com.duckeslayer.config.ui.SettingsView;
import com.duckeslayer.config.ui.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/**
 * The DuckeSlayer settings screen: the full DuckeAddons' settings window, holding only
 * the settings of what is in this mod. Opened with /ds or /duckeslayer.
 *
 * <p>This class is only the screen's shell: it hands the game's graphics and input to
 * the settings window ({@link SettingsView}), which lays out the rows declared in
 * {@link SettingsRegistry}.
 */
public class DuckeSlayerSettingsScreen extends Screen implements Ui.Host, SettingsView.Shell {

    private final Screen parent;

    /** Where the player was: kept while the game runs, so reopening the screen lands on the same rows. */
    private static final SettingsView.State STATE = new SettingsView.State();

    private McGfx gfx;
    private Ui ui;
    private SettingsView view;
    private boolean rebuildWanted;

    public DuckeSlayerSettingsScreen(Screen parent) {
        super(Component.literal("DuckeSlayer Settings"));
        this.parent = parent;
    }

    public static void open() {
        Minecraft.getInstance().gui.setScreen(new DuckeSlayerSettingsScreen(Minecraft.getInstance().gui.screen()));
    }

    // ─── building the window ─────────────────────────────────────────

    @Override
    protected void init() {
        super.init();
        if (gfx == null) {
            gfx = new McGfx(this.font);
            ui = new Ui(gfx, this);
        }
        if (view == null) view = new SettingsView(ui, buildModel(), this, STATE);
    }

    private List<Category> buildModel() {
        try {
            return SettingsRegistry.build();
        } catch (Throwable t) {
            System.out.println("[DuckeSlayer/Settings] could not build the settings list: " + t);
            return new ArrayList<>();
        }
    }

    // ─── drawing ─────────────────────────────────────────────────────

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        try {
            if (rebuildWanted) {
                rebuildWanted = false;
                view.setModel(buildModel());
            }
            gfx.frame(g);
            ui.begin(mouseX, mouseY);
            view.draw(this.width, this.height);
        } catch (Throwable t) {
            reportOnce(t);
        }
        super.extractRenderState(g, mouseX, mouseY, partialTick);
    }

    private static long lastReport;

    private static void reportOnce(Throwable t) {
        long now = System.currentTimeMillis();
        if (now - lastReport < 5000) return;
        lastReport = now;
        System.out.println("[DuckeSlayer/Settings] screen error: " + t);
        t.printStackTrace();
    }

    // ─── input ───────────────────────────────────────────────────────

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        try {
            ui.mouseDown(event.button(), (int) event.x(), (int) event.y());
        } catch (Throwable t) { reportOnce(t); }
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        try { ui.mouseUp(); } catch (Throwable t) { reportOnce(t); }
        return true;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        try { ui.mouseMove((int) event.x(), (int) event.y()); } catch (Throwable t) { reportOnce(t); }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        try { ui.mouseScroll((int) mouseX, (int) mouseY, scrollY); } catch (Throwable t) { reportOnce(t); }
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        try {
            if (view.key(event.key(), event.modifiers())) return true;
            if (event.key() == GLFW.GLFW_KEY_ESCAPE) {
                onClose();
                return true;
            }
        } catch (Throwable t) { reportOnce(t); }
        return super.keyPressed(event);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        try {
            return view.typed(event.codepointAsString());
        } catch (Throwable t) { reportOnce(t); }
        return true;
    }

    @Override
    public boolean shouldCloseOnEsc() { return false; }          // Escape is handled above: it first clears a search

    @Override
    public void onClose() {
        try { if (ui != null) ui.reset(); } catch (Throwable ignored) {}
        try { DuckeAddonsConfig.flushNow(); } catch (Throwable ignored) {}
        Minecraft.getInstance().gui.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() { return false; }

    // ─── what the window asks of the screen (Ui.Host) ────────────────

    @Override
    public String clipboard() {
        try { return Minecraft.getInstance().keyboardHandler.getClipboard(); } catch (Throwable t) { return ""; }
    }

    @Override
    public void setClipboard(String s) {
        try { Minecraft.getInstance().keyboardHandler.setClipboard(s); } catch (Throwable ignored) {}
    }

    private static boolean keyDown(int key) {
        try {
            long w = GLFW.glfwGetCurrentContext();
            return w != 0 && GLFW.glfwGetKey(w, key) == GLFW.GLFW_PRESS;
        } catch (Throwable t) { return false; }
    }

    @Override
    public boolean shiftDown() { return keyDown(GLFW.GLFW_KEY_LEFT_SHIFT) || keyDown(GLFW.GLFW_KEY_RIGHT_SHIFT); }

    @Override
    public boolean ctrlDown() { return keyDown(GLFW.GLFW_KEY_LEFT_CONTROL) || keyDown(GLFW.GLFW_KEY_RIGHT_CONTROL); }

    @Override
    public void navigate(String categoryId, String sectionId) { if (view != null) view.navigate(categoryId, sectionId); }

    @Override
    public void toast(String message) { if (view != null) view.toast(message); }

    @Override
    public void rebuild() { rebuildWanted = true; }

    @Override
    public Object screen() { return this; }

    @Override
    public int screenWidth() { return this.width; }

    @Override
    public int screenHeight() { return this.height; }

    // ─── what the window shows around the rows (SettingsView.Shell) ──

    private static String version;

    @Override
    public String version() {
        if (version == null) {
            String v = "?";
            try {
                v = net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer("duckeslayer")
                        .map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("?");
            } catch (Throwable ignored) {}
            version = v;
        }
        return "v" + version;
    }

    @Override
    public String headerInfo() { return ""; }

    @Override
    public List<String> headerInfoTip() { return List.of(); }

    @Override
    public void close() { onClose(); }

    @Override
    public List<SettingsView.FootButton> buttons() { return List.of(); }
}
