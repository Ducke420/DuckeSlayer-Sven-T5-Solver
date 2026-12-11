package com.duckeslayer.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import com.duckeslayer.render.MultiBufferSource;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.awt.Color;

/**
 * AABB box renderer for the Dungeon Mob ESP — filled quads + wireframe outline,
 * routed through the same {@link VertexConsumer} + {@link MultiBufferSource}
 * plumbing that {@code WaypointRenderer} uses successfully on 1.21.11.
 *
 * <p>Invoked from {@code LevelRendererMixin.submitEntities} via
 * the world-render hook.
 * The pose has the view rotation already applied by the mixin; we just need to
 * translate by -camera before emitting geometry.
 *
 * <p>{@code throughWalls} is a convenience flag — when true we wrap the passes
 * in {@link com.duckeslayer.render.DuckeRenderTypes#beginXray()}/
 * {@link com.duckeslayer.render.DuckeRenderTypes#endXray()} so the fills
 * render with depth test disabled. The outline follows the same rule so the
 * box reads as one coherent highlight.
 */
public final class BoxRender {

    private BoxRender() {}

    public static void renderFilled(PoseStack pose, MultiBufferSource.BufferSource buffers,
                                     Camera camera, AABB aabb, Color color,
                                     boolean throughWalls) {
        if (color.getAlpha() == 0) return;

        pose.pushPose();
        Vec3 cam = camera.position();
        pose.translate(-cam.x, -cam.y, -cam.z);
        Matrix4f m = pose.last().pose();

        float r = color.getRed()   / 255f;
        float g = color.getGreen() / 255f;
        float b = color.getBlue()  / 255f;
        float a = color.getAlpha() / 255f;

        // Through-walls lives in the RenderType now — the old GL toggle
        // is a dead no-op in the deferred 26.2 pipeline.
        VertexConsumer buf = buffers.getBuffer(throughWalls
                ? com.duckeslayer.render.DuckeRenderTypes.xrayFilledBox()
                : RenderTypes.debugFilledBox());
        float x1 = (float) aabb.minX, y1 = (float) aabb.minY, z1 = (float) aabb.minZ;
        float x2 = (float) aabb.maxX, y2 = (float) aabb.maxY, z2 = (float) aabb.maxZ;
        drawFilledBox(buf, m, x1, y1, z1, x2, y2, z2, r, g, b, a);
        buffers.endBatch(RenderTypes.debugFilledBox());

        pose.popPose();
    }

    public static void outline(PoseStack pose, MultiBufferSource.BufferSource buffers,
                                      Camera camera, AABB aabb, Color color,
                                      float lineWidth, boolean throughWalls) {
        if (color.getAlpha() == 0) return;

        pose.pushPose();
        Vec3 cam = camera.position();
        pose.translate(-cam.x, -cam.y, -cam.z);
        Matrix4f m = pose.last().pose();

        float r = color.getRed()   / 255f;
        float g = color.getGreen() / 255f;
        float b = color.getBlue()  / 255f;
        float a = color.getAlpha() / 255f;

        VertexConsumer buf = buffers.getBuffer(throughWalls
                ? com.duckeslayer.render.DuckeRenderTypes.xrayLinesType()
                : RenderTypes.lines());
        float x1 = (float) aabb.minX, y1 = (float) aabb.minY, z1 = (float) aabb.minZ;
        float x2 = (float) aabb.maxX, y2 = (float) aabb.maxY, z2 = (float) aabb.maxZ;
        drawOutline(buf, m, x1, y1, z1, x2, y2, z2, r, g, b, a, lineWidth);
        buffers.endBatch(RenderTypes.lines());

        pose.popPose();
    }

    /**
     * Draw a single arbitrary line segment in world space between two Vec3
     * points. Unlike {@link #renderOutline} this is not constrained to
     * axis-aligned edges — useful for visualizations like guardian lasers
     * that run along diagonal paths. The line renders as a single primitive
     * with the configured width; no AABB expansion, no bounding-box overdraw.
     */
    public static void renderLine(PoseStack pose, MultiBufferSource.BufferSource buffers,
                                   Camera camera, Vec3 start, Vec3 end,
                                   Color color, float lineWidth, boolean throughWalls) {
        if (color.getAlpha() == 0) return;

        pose.pushPose();
        Vec3 cam = camera.position();
        pose.translate(-cam.x, -cam.y, -cam.z);
        Matrix4f m = pose.last().pose();

        float r = color.getRed()   / 255f;
        float g = color.getGreen() / 255f;
        float b = color.getBlue()  / 255f;
        float a = color.getAlpha() / 255f;

        // through walls is in the render type, as for the boxes: the GL toggle does nothing in 26.2
        VertexConsumer buf = buffers.getBuffer(throughWalls
                ? com.duckeslayer.render.DuckeRenderTypes.xrayLinesType()
                : RenderTypes.lines());
        line(buf, m,
                (float) start.x, (float) start.y, (float) start.z,
                (float) end.x,   (float) end.y,   (float) end.z,
                r, g, b, a, lineWidth);
        buffers.endBatch(RenderTypes.lines());

        pose.popPose();
    }

    // ─── Vertex plumbing — mirrors WaypointRenderer's pattern exactly ───

    private static void drawFilledBox(VertexConsumer buf, Matrix4f m,
                                       float x1, float y1, float z1,
                                       float x2, float y2, float z2,
                                       float r, float g, float b, float a) {
        // Bottom
        buf.addVertex(m, x1, y1, z1).setColor(r, g, b, a);
        buf.addVertex(m, x2, y1, z1).setColor(r, g, b, a);
        buf.addVertex(m, x2, y1, z2).setColor(r, g, b, a);
        buf.addVertex(m, x1, y1, z2).setColor(r, g, b, a);
        // Top
        buf.addVertex(m, x1, y2, z2).setColor(r, g, b, a);
        buf.addVertex(m, x2, y2, z2).setColor(r, g, b, a);
        buf.addVertex(m, x2, y2, z1).setColor(r, g, b, a);
        buf.addVertex(m, x1, y2, z1).setColor(r, g, b, a);
        // North (-Z)
        buf.addVertex(m, x1, y1, z1).setColor(r, g, b, a);
        buf.addVertex(m, x1, y2, z1).setColor(r, g, b, a);
        buf.addVertex(m, x2, y2, z1).setColor(r, g, b, a);
        buf.addVertex(m, x2, y1, z1).setColor(r, g, b, a);
        // South (+Z)
        buf.addVertex(m, x2, y1, z2).setColor(r, g, b, a);
        buf.addVertex(m, x2, y2, z2).setColor(r, g, b, a);
        buf.addVertex(m, x1, y2, z2).setColor(r, g, b, a);
        buf.addVertex(m, x1, y1, z2).setColor(r, g, b, a);
        // West (-X)
        buf.addVertex(m, x1, y1, z2).setColor(r, g, b, a);
        buf.addVertex(m, x1, y2, z2).setColor(r, g, b, a);
        buf.addVertex(m, x1, y2, z1).setColor(r, g, b, a);
        buf.addVertex(m, x1, y1, z1).setColor(r, g, b, a);
        // East (+X)
        buf.addVertex(m, x2, y1, z1).setColor(r, g, b, a);
        buf.addVertex(m, x2, y2, z1).setColor(r, g, b, a);
        buf.addVertex(m, x2, y2, z2).setColor(r, g, b, a);
        buf.addVertex(m, x2, y1, z2).setColor(r, g, b, a);
    }

    /**
     * Render a doorway frame — the AABB drawn as just FOUR vertical
     * lines (one at each corner of the front face) plus FOUR
     * horizontal lines connecting them at top and bottom of the
     * front face. Skips the back face entirely AND the depth-axis
     * connectors. The result is a clean rectangular gate outline
     * matching the door's actual play-through plane, instead of the
     * 12-edge 3D box that looked like bread slices.
     *
     * <p>Use the longer horizontal axis as the "depth": for an
     * X-wider AABB (door faces north/south, player walks along X),
     * we render the front face on the Z=midpoint plane. For a
     * Z-wider AABB (door faces east/west), we use X=midpoint.
     * 1×1×1 cubes use the X-aligned plane as the default.
     */
    public static void renderFrame(PoseStack pose, MultiBufferSource.BufferSource buffers,
                                    Camera camera, AABB aabb, Color color,
                                    float lineWidth, boolean throughWalls) {
        if (color.getAlpha() == 0) return;

        pose.pushPose();
        Vec3 cam = camera.position();
        pose.translate(-cam.x, -cam.y, -cam.z);
        Matrix4f m = pose.last().pose();

        float r = color.getRed()   / 255f;
        float gC = color.getGreen() / 255f;
        float b = color.getBlue()  / 255f;
        float a = color.getAlpha() / 255f;

        if (throughWalls) com.duckeslayer.render.DuckeRenderTypes.beginXray();
        VertexConsumer buf = buffers.getBuffer(RenderTypes.lines());
        float x1 = (float) aabb.minX, y1 = (float) aabb.minY, z1 = (float) aabb.minZ;
        float x2 = (float) aabb.maxX, y2 = (float) aabb.maxY, z2 = (float) aabb.maxZ;
        // Pick which face of the AABB is the "doorway" — one frame
        // on each side of the gate (so player sees a frame walking
        // either direction). For each side, draw 4 edges: 2 vertical
        // (corners) + 2 horizontal (top + bottom rim).
        // For each pair of opposite faces, we draw both face-frames
        // since door visibility depends on viewer side. The "thin"
        // axis is hidden — no slices spanning depth.
        boolean wideX = (x2 - x1) >= (z2 - z1);
        if (wideX) {
            // Door on Z axis — frames are the two X-Y faces (z=z1, z=z2).
            // Front frame at z1
            line(buf, m, x1, y1, z1, x2, y1, z1, r, gC, b, a, lineWidth); // bottom
            line(buf, m, x1, y2, z1, x2, y2, z1, r, gC, b, a, lineWidth); // top
            line(buf, m, x1, y1, z1, x1, y2, z1, r, gC, b, a, lineWidth); // left
            line(buf, m, x2, y1, z1, x2, y2, z1, r, gC, b, a, lineWidth); // right
            // Back frame at z2
            line(buf, m, x1, y1, z2, x2, y1, z2, r, gC, b, a, lineWidth);
            line(buf, m, x1, y2, z2, x2, y2, z2, r, gC, b, a, lineWidth);
            line(buf, m, x1, y1, z2, x1, y2, z2, r, gC, b, a, lineWidth);
            line(buf, m, x2, y1, z2, x2, y2, z2, r, gC, b, a, lineWidth);
        } else {
            // Door on X axis — frames are the two Y-Z faces (x=x1, x=x2).
            line(buf, m, x1, y1, z1, x1, y1, z2, r, gC, b, a, lineWidth);
            line(buf, m, x1, y2, z1, x1, y2, z2, r, gC, b, a, lineWidth);
            line(buf, m, x1, y1, z1, x1, y2, z1, r, gC, b, a, lineWidth);
            line(buf, m, x1, y1, z2, x1, y2, z2, r, gC, b, a, lineWidth);
            line(buf, m, x2, y1, z1, x2, y1, z2, r, gC, b, a, lineWidth);
            line(buf, m, x2, y2, z1, x2, y2, z2, r, gC, b, a, lineWidth);
            line(buf, m, x2, y1, z1, x2, y2, z1, r, gC, b, a, lineWidth);
            line(buf, m, x2, y1, z2, x2, y2, z2, r, gC, b, a, lineWidth);
        }
        buffers.endBatch(RenderTypes.lines());
        if (throughWalls) com.duckeslayer.render.DuckeRenderTypes.endXray();

        pose.popPose();
    }

    private static void drawOutline(VertexConsumer buf, Matrix4f m,
                                     float x1, float y1, float z1,
                                     float x2, float y2, float z2,
                                     float r, float g, float b, float a, float lw) {
        line(buf, m, x1, y1, z1, x2, y1, z1, r, g, b, a, lw);
        line(buf, m, x2, y1, z1, x2, y1, z2, r, g, b, a, lw);
        line(buf, m, x2, y1, z2, x1, y1, z2, r, g, b, a, lw);
        line(buf, m, x1, y1, z2, x1, y1, z1, r, g, b, a, lw);

        line(buf, m, x1, y2, z1, x2, y2, z1, r, g, b, a, lw);
        line(buf, m, x2, y2, z1, x2, y2, z2, r, g, b, a, lw);
        line(buf, m, x2, y2, z2, x1, y2, z2, r, g, b, a, lw);
        line(buf, m, x1, y2, z2, x1, y2, z1, r, g, b, a, lw);

        line(buf, m, x1, y1, z1, x1, y2, z1, r, g, b, a, lw);
        line(buf, m, x2, y1, z1, x2, y2, z1, r, g, b, a, lw);
        line(buf, m, x2, y1, z2, x2, y2, z2, r, g, b, a, lw);
        line(buf, m, x1, y1, z2, x1, y2, z2, r, g, b, a, lw);
    }

    private static void line(VertexConsumer buf, Matrix4f m,
                              float x1, float y1, float z1,
                              float x2, float y2, float z2,
                              float r, float g, float b, float a, float lw) {
        float nx = x2 - x1, ny = y2 - y1, nz = z2 - z1;
        float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (len > 0) { nx /= len; ny /= len; nz /= len; }
        // 1.21.11's lines() vertex format requires an explicit LineWidth element.
        buf.addVertex(m, x1, y1, z1).setColor(r, g, b, a).setNormal(nx, ny, nz).setLineWidth(lw);
        buf.addVertex(m, x2, y2, z2).setColor(r, g, b, a).setNormal(nx, ny, nz).setLineWidth(lw);
    }
}
