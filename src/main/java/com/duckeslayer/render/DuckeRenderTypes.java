package com.duckeslayer.render;

import com.mojang.blaze3d.pipeline.DepthStencilState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Through-walls render types for the 26.2 deferred pipeline.
 *
 * <p>The old implementation flipped GL_DEPTH_TEST around immediate
 * draws — meaningless now that geometry replays later via
 * submitCustomGeometry. Depth state must live in the RenderType's
 * pipeline instead. Vanilla ships no no-depth box/line pipelines, so we
 * clone DEBUG_FILLED_BOX / LINES via reflection with the
 * DepthStencilState swapped to ALWAYS_PASS (test off, write off),
 * register the clone, and build a RenderType around it.
 *
 * <p>Everything is wrapped: if any reflective step breaks on a future
 * drop, the getters fall back to the vanilla depth-tested types and
 * log once — overlays degrade to "visible when not occluded" instead
 * of crashing.
 */
public final class DuckeRenderTypes {

    private DuckeRenderTypes() {}

    private static RenderType xrayFilled, xrayLines;
    private static boolean attempted = false;
    /** Through-walls = NO depth state at all (null), mirroring vanilla's
     *  own see-through world pipelines (text_see_through /
     *  text_background_see_through — the nameplate-through-walls path).
     *  Backend behavior, verified against 26.2 bytecode: GL's
     *  applyPipelineState hits the ifnull branch and calls
     *  _disableDepthTest() + _depthMask(false); the Vulkan backend bakes
     *  depthTestEnable(false) into the VkPipeline. The previous
     *  ALWAYS_PASS DepthStencilState was equivalent on paper (GL_ALWAYS
     *  depth func) but still occluded in-game — null is the convention
     *  vanilla actually ships and proves every frame, so we match it
     *  exactly. Mob overlap is handled by hiding the waypoint while its
     *  spawned mobs live. */
    private static final DepthStencilState NO_DEPTH = null;

    /** Legacy no-op (GL toggles are dead in the deferred pipeline). */
    public static void beginXray() {}
    /** Legacy no-op. */
    public static void endXray() {}
    public static void init() {}

    public static synchronized RenderType xrayFilledBox() {
        ensure();
        return xrayFilled != null ? xrayFilled : RenderTypes.debugFilledBox();
    }

    public static synchronized RenderType xrayLinesType() {
        ensure();
        return xrayLines != null ? xrayLines : RenderTypes.lines();
    }

    private static void ensure() {
        if (attempted) return;
        attempted = true;
        try {
            // .217: build the no-depth pipelines with the PUBLIC builder from
            // vanilla's own snippets (DEBUG_FILLED_SNIPPET / LINES_SNIPPET) and
            // an EMPTY DepthStencilState = no depth test, no depth write —
            // exactly what vanilla's see-through text pipelines do. The old
            // reflective constructor clone silently kept the DEFAULT depth
            // state on 26.2 (columns were occluded by cobblestone/water).
            RenderPipeline fbNoDepth = RenderPipelines.register(
                    RenderPipeline.builder(RenderPipelines.DEBUG_FILLED_SNIPPET)
                            .withLocation(net.minecraft.resources.Identifier.fromNamespaceAndPath("duckeslayer", "pipeline/xray_filled_box"))
                            .withDepthStencilState(java.util.Optional.empty())
                            .build());
            RenderPipeline lnNoDepth = RenderPipelines.register(
                    RenderPipeline.builder(RenderPipelines.LINES_SNIPPET)
                            .withLocation(net.minecraft.resources.Identifier.fromNamespaceAndPath("duckeslayer", "pipeline/xray_lines"))
                            .withDepthStencilState(java.util.Optional.empty())
                            .build());
            xrayFilled = createType("ducke_xray_filled_box", fbNoDepth);
            xrayLines = createType("ducke_xray_lines", lnNoDepth);
            System.out.println("[DuckeSlayer] Xray render types ready (builder, depth=" + fbNoDepth.getDepthStencilState() + ")");
        } catch (Throwable t) {
            System.out.println("[DuckeSlayer] Xray render types unavailable, falling back to depth-tested: " + t);
            xrayFilled = null;
            xrayLines = null;
        }
    }

    /**
     * Clone a pipeline with depth test forced off. Reads the protected
     * constructor's argument list off the instance: for each parameter
     * type, take the next unused declared field of an assignable type
     * (fields and ctor params are declared in the same order in the
     * vanilla class). The Identifier location is replaced so the clone
     * registers under its own key; the DepthStencilState is replaced
     * with ALWAYS_PASS.
     */
    private static RenderPipeline cloneNoDepth(RenderPipeline base, String name) throws Exception {
        Constructor<?> ctor = null;
        for (Constructor<?> c : RenderPipeline.class.getDeclaredConstructors()) {
            if (ctor == null || c.getParameterCount() > ctor.getParameterCount()) ctor = c;
        }
        ctor.setAccessible(true);
        Class<?>[] params = ctor.getParameterTypes();
        Field[] fields = RenderPipeline.class.getDeclaredFields();
        boolean[] used = new boolean[fields.length];
        Object[] args = new Object[params.length];
        Object newLocation = null;
        boolean locationReplaced = false;
        for (int i = 0; i < params.length; i++) {
            Object val = null;
            for (int f = 0; f < fields.length; f++) {
                if (used[f]) continue;
                if (java.lang.reflect.Modifier.isStatic(fields[f].getModifiers())) { used[f] = true; continue; }
                if (!boxed(params[i]).isAssignableFrom(boxed(fields[f].getType()))) continue;
                fields[f].setAccessible(true);
                val = fields[f].get(base);
                used[f] = true;
                break;
            }
            if (params[i] == DepthStencilState.class) {
                val = NO_DEPTH;
            } else if (params[i].getName().endsWith("resources.Identifier") && !locationReplaced) {
                // First Identifier parameter = the pipeline location.
                if (newLocation == null) newLocation = makeIdentifier("duckeslayer", name);
                if (newLocation != null) { val = newLocation; locationReplaced = true; }
            }
            args[i] = val;
        }
        RenderPipeline clone = (RenderPipeline) ctor.newInstance(args);
        // Register so the renderer's pipeline cache knows it (private
        // static register(RenderPipeline) — optional; lazy compilation
        // may cover unregistered pipelines, so failure is non-fatal).
        try {
            Method reg = RenderPipelines.class.getDeclaredMethod("register", RenderPipeline.class);
            reg.setAccessible(true);
            reg.invoke(null, clone);
        } catch (Throwable ignored) {}
        return clone;
    }

    private static Object makeIdentifier(String ns, String path) {
        try {
            Class<?> idc = Class.forName("net.minecraft.resources.Identifier");
            for (String m : new String[]{"fromNamespaceAndPath", "of", "tryBuild", "tryParse"}) {
                try {
                    if (m.equals("tryParse")) return idc.getMethod(m, String.class).invoke(null, ns + ":" + path);
                    return idc.getMethod(m, String.class, String.class).invoke(null, ns, path);
                } catch (NoSuchMethodException ignored) {}
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static RenderType createType(String name, RenderPipeline pipeline) throws Exception {
        RenderSetup setup = RenderSetup.builder(pipeline).createRenderSetup();
        // RenderTypes.create(String, RenderSetup) is package-private static.
        Method create = null;
        for (Method m : RenderTypes.class.getDeclaredMethods()) {
            if (m.getName().equals("create") && m.getParameterCount() == 2
                    && m.getParameterTypes()[0] == String.class
                    && m.getParameterTypes()[1] == RenderSetup.class) { create = m; break; }
        }
        if (create == null) {
            for (Method m : RenderType.class.getDeclaredMethods()) {
                if (m.getName().equals("create") && m.getParameterCount() == 2
                        && m.getParameterTypes()[0] == String.class
                        && m.getParameterTypes()[1] == RenderSetup.class) { create = m; break; }
            }
        }
        if (create == null) throw new NoSuchMethodException("RenderType(s).create(String, RenderSetup)");
        create.setAccessible(true);
        return (RenderType) create.invoke(null, name, setup);
    }

    private static Class<?> boxed(Class<?> c) {
        if (!c.isPrimitive()) return c;
        if (c == boolean.class) return Boolean.class;
        if (c == int.class) return Integer.class;
        if (c == float.class) return Float.class;
        if (c == long.class) return Long.class;
        if (c == double.class) return Double.class;
        return c;
    }
}
