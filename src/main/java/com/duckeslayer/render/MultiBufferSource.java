package com.duckeslayer.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import org.joml.Vector3fc;
import org.joml.Matrix4fc;

/**
 * <h3>26.2 compatibility shim for {@code net.minecraft.client.renderer.MultiBufferSource}.</h3>
 *
 * The vanilla {@code MultiBufferSource} (and its inner
 * {@code BufferSource}) was removed in MC 1.21.12 / Fabric 26.2 when
 * world rendering migrated to the submit/render two-phase pipeline
 * centred on {@code net.minecraft.client.renderer.SubmitNodeCollector}.
 *
 * <p>DuckeAddons has roughly thirty world-render features that were
 * written against the old buffer API:
 * {@code Feature.renderFromMixin(PoseStack, Camera, MultiBufferSource.BufferSource)}.
 * Porting each one to the new submit pipeline is per-file engineering
 * work, not a mechanical rename. To unblock the rest of the migration
 * (which is mostly green at this point) the affected features point
 * at this shim instead of vanilla. They COMPILE, they RUN, and every
 * draw call quietly does nothing — exactly the right behaviour while
 * each feature is being individually ported.
 *
 * <p>What the shim provides:
 * <ul>
 *   <li>{@link MultiBufferSource} as the outer interface, matching the
 *       old vanilla shape so {@code import ...MultiBufferSource} works
 *       and parameter types resolve.</li>
 *   <li>{@link BufferSource} as the inner concrete class, so
 *       {@code MultiBufferSource.BufferSource buffers} parameter
 *       declarations compile unchanged.</li>
 *   <li>{@link #noop()} static factory returning a singleton no-op
 *       {@code BufferSource}, used by {@code LevelRendererMixin} to
 *       replace the now-impossible
 *       {@code com.duckeslayer.render.MultiBufferSource.noop()} call.</li>
 *   <li>{@link NoopVertexConsumer} returned from
 *       {@code BufferSource.getBuffer(RenderType)} — a fluent-builder
 *       that returns itself from every setter, swallowing the entire
 *       vertex write sequence with no allocations after the first.</li>
 * </ul>
 *
 * <p>When porting a feature to the real submit pipeline, the per-file
 * change is to drop the {@code MultiBufferSource.BufferSource buffers}
 * parameter, switch to {@code SubmitNodeCollector collector}, and
 * rewrite the body to submit render nodes. Once every feature is
 * ported, this shim and the corresponding {@code LevelRendererMixin}
 * site that produces {@link #noop()} can be deleted.
 */
public interface MultiBufferSource {

    /**
     * Look up (or return) the {@link VertexConsumer} for a given
     * {@link RenderType}. The shim returns a singleton no-op consumer
     * regardless of the type.
     */
    VertexConsumer getBuffer(RenderType type);

    /**
     * Singleton no-op buffer source. Matches the vanilla
     * {@code MultiBufferSource.BufferSource} class shape so existing
     * parameter declarations and field types compile without edits.
     */
    final class BufferSource implements MultiBufferSource {
        /**
         * Shared no-op singleton (legacy). All draw calls through it are
         * discarded — kept for call sites that haven't been bridged.
         */
        public static final BufferSource INSTANCE = new BufferSource(false);

        private final boolean recording;
        /** RenderType -> recorded vertices, insertion-ordered. */
        private final java.util.LinkedHashMap<RenderType, java.util.ArrayList<float[]>> recorded;

        private BufferSource(boolean recording) {
            this.recording = recording;
            this.recorded = recording ? new java.util.LinkedHashMap<>() : null;
        }

        /**
         * THE FIX for invisible world overlays: a recording buffer
         * source. Features write vertices exactly as they did against
         * the old immediate API (they pre-transform positions through
         * their own pose/camera matrices, so the recorded floats are
         * final camera-relative coordinates); at the end of the render
         * hook, {@link #submitAll} hands each RenderType's vertex list
         * to {@code SubmitNodeCollector.submitCustomGeometry} under an
         * identity pose, replaying the geometry into the real 26.2
         * two-phase pipeline. This revives every legacy overlay —
         * waypoints, Diana boxes, AOTV highlight, ESPs — in one place.
         */
        public static BufferSource recording() {
            return new BufferSource(true);
        }

        @Override
        public VertexConsumer getBuffer(RenderType type) {
            if (!recording) return NoopVertexConsumer.INSTANCE;
            java.util.ArrayList<float[]> list = recorded.computeIfAbsent(type, t -> new java.util.ArrayList<>());
            return new RecordingVertexConsumer(list);
        }

        /** RenderTypes that crashed replay once — skipped + logged. */
        private static final java.util.Set<String> BAD_TYPES =
                java.util.concurrent.ConcurrentHashMap.newKeySet();

        /** Replay everything recorded this frame into the submit pipeline. */
        public void submitAll(net.minecraft.client.renderer.SubmitNodeCollector collector) {
            if (!recording || recorded.isEmpty()) return;
            for (var e : recorded.entrySet()) {
                final java.util.ArrayList<float[]> verts = e.getValue();
                if (verts.isEmpty()) continue;
                // Skip types that already blew up once this session —
                // "Missing elements in vertex" inside the deferred build
                // is a hard frame crash, so quarantine + one-shot log
                // beats killing the game. The log line names the type so
                // the exact format mismatch can be fixed properly.
                final String typeName = String.valueOf(e.getKey());
                if (BAD_TYPES.contains(typeName)) continue;
                // FORMAT-AWARE supply: 26.2 formats vary — lines carry a
                // per-vertex LineWidth element (this was the "Missing
                // elements" crash: sneak+AOTV etherwarp outline, Diana
                // closest-line, Nether entry all draw lines), while
                // position_color types reject nothing but need nothing.
                // Set exactly the elements the format contains.
                final com.mojang.blaze3d.vertex.VertexFormat fmt = e.getKey().format();
                final boolean fColor = fmt.contains("Color");
                final boolean fUv0 = fmt.contains("UV0");
                final boolean fUv1 = fmt.contains("UV1");
                final boolean fUv2 = fmt.contains("UV2");
                final boolean fNormal = fmt.contains("Normal");
                final boolean fLineW = fmt.contains("LineWidth");
                collector.submitCustomGeometry(new PoseStack(), e.getKey(), (pose, vc) -> {
                    try {
                    for (float[] v : verts) {
                        vc.addVertex(v[0], v[1], v[2]);
                        if (fColor) vc.setColor(v[3], v[4], v[5], v[6]);
                        if (fUv0) vc.setUv(v[11], v[12]);
                        if (fUv1) vc.setOverlay((int) v[13] == 0 ? 655360 : (int) v[13]);
                        if (fUv2) vc.setLight((int) v[14] == 0 ? 0xF000F0 : (int) v[14]);
                        if (fNormal) vc.setNormal(v[8], v[9], v[10]);
                        if (fLineW) vc.setLineWidth(v[15] > 0f ? v[15] : 2.0f);
                    }
                    } catch (Throwable t) {
                        if (BAD_TYPES.add(typeName)) {
                            System.out.println("[DuckeSlayer] Overlay replay failed for RenderType "
                                + typeName + " — quarantined for this session. Cause: " + t);
                        }
                        // The shared builder may hold a partial vertex now;
                        // nothing more we can write safely for this type.
                    }
                });
            }
            recorded.clear();
        }

        /** No-op replacement for the old {@code endBatch()} flush. */
        public void endBatch() {}

        /** No-op replacement for the old per-RenderType flush. */
        public void endBatch(RenderType type) {}

        /** No-op replacement for the old terminal batch flush. */
        public void endLastBatch() {}
    }

    /**
     * Records the legacy write sequence: addVertex starts a vertex,
     * setColor/setNormal mutate it, the next addVertex (or the end of
     * the frame) commits it. Positions arriving through the pose/matrix
     * variants are transformed to final floats at record time, so
     * replay under an identity pose reproduces them exactly.
     */
    final class RecordingVertexConsumer implements VertexConsumer {
        private final java.util.ArrayList<float[]> out;
        private float[] cur = null;

        RecordingVertexConsumer(java.util.ArrayList<float[]> out) { this.out = out; }

        /**
         * Vertices join the list immediately and setters mutate the
         * array in place — a commit-on-next-addVertex design would drop
         * the final vertex of every strip when the consumer goes out of
         * scope at the end of the feature call.
         */
        private float[] begin(float x, float y, float z) {
            // [0-2] pos, [3-6] rgba (white), [7] hasNormal flag (unused
            // in replay now, kept for layout stability), [8-10] normal
            // (up), [11-12] uv, [13] overlay (0 -> NO_OVERLAY default),
            // [14] packed light (0 -> full-bright default).
            cur = new float[]{x, y, z, 1f, 1f, 1f, 1f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, pendingLineWidth};
            out.add(cur);
            return cur;
        }

        /** Applied to vertices whose feature set width before addVertex. */
        private float pendingLineWidth = 0f;

        @Override public VertexConsumer addVertex(float x, float y, float z) { begin(x, y, z); return this; }
        @Override public VertexConsumer addVertex(Vector3fc v) { begin(v.x(), v.y(), v.z()); return this; }
        @Override public VertexConsumer addVertex(Matrix4fc m, float x, float y, float z) {
            org.joml.Vector3f t = m.transformPosition(new org.joml.Vector3f(x, y, z));
            begin(t.x, t.y, t.z); return this;
        }
        @Override public VertexConsumer addVertex(PoseStack.Pose pose, float x, float y, float z) {
            return addVertex(pose.pose(), x, y, z);
        }
        @Override public VertexConsumer addVertex(PoseStack.Pose pose, Vector3fc v) {
            return addVertex(pose.pose(), v.x(), v.y(), v.z());
        }
        @Override public VertexConsumer setColor(int r, int g, int b, int a) {
            if (cur != null) { cur[3] = r / 255f; cur[4] = g / 255f; cur[5] = b / 255f; cur[6] = a / 255f; }
            // Ordering note: the legacy API allows setColor before the
            // vertex is committed; commit happens lazily on next
            // addVertex, so mutation here is safe.
            return this;
        }
        @Override public VertexConsumer setColor(float r, float g, float b, float a) {
            if (cur != null) { cur[3] = r; cur[4] = g; cur[5] = b; cur[6] = a; }
            return this;
        }
        @Override public VertexConsumer setColor(int argb) {
            return setColor((argb >> 16) & 0xFF, (argb >> 8) & 0xFF, argb & 0xFF, (argb >>> 24) & 0xFF);
        }
        @Override public VertexConsumer setNormal(float nx, float ny, float nz) {
            if (cur != null) { cur[7] = 1f; cur[8] = nx; cur[9] = ny; cur[10] = nz; }
            return this;
        }
        @Override public VertexConsumer setUv(float u, float v) {
            if (cur != null) { cur[11] = u; cur[12] = v; }
            return this;
        }
        @Override public VertexConsumer setUv1(int u, int v) {
            if (cur != null) cur[13] = u; // overlay coords pack into u
            return this;
        }
        @Override public VertexConsumer setUv2(int u, int v) {
            if (cur != null) cur[14] = (u & 0xFFFF) | ((v & 0xFFFF) << 16);
            return this;
        }
        @Override public VertexConsumer setLineWidth(float w) {
            pendingLineWidth = w;
            if (cur != null) cur[15] = w;
            return this;
        }
        @Override public VertexConsumer setLight(int light) {
            if (cur != null) cur[14] = light;
            return this;
        }
        @Override public VertexConsumer setOverlay(int overlay) {
            if (cur != null) cur[13] = overlay;
            return this;
        }

    }

    /**
     * Convenience: get the singleton no-op {@link BufferSource}. Used
     * by the {@code LevelRendererMixin} to feed the legacy
     * {@code renderFromMixin(..., BufferSource)} entry points with
     * something type-correct that won't crash.
     */
    static BufferSource noop() {
        return BufferSource.INSTANCE;
    }

    /**
     * No-op {@link VertexConsumer} returned from
     * {@link BufferSource#getBuffer(RenderType)}. Every fluent setter
     * returns {@code this}, so chained call sites like
     * {@code consumer.setColor(255,0,0,255).addVertex(...)} compile
     * and run with zero side-effect.
     */
    final class NoopVertexConsumer implements VertexConsumer {
        static final NoopVertexConsumer INSTANCE = new NoopVertexConsumer();

        private NoopVertexConsumer() {}

        @Override public VertexConsumer addVertex(float x, float y, float z) { return this; }
        @Override public VertexConsumer setColor(int r, int g, int b, int a) { return this; }
        @Override public VertexConsumer setColor(int rgb) { return this; }
        @Override public VertexConsumer setUv(float u, float v) { return this; }
        @Override public VertexConsumer setUv1(int u, int v) { return this; }
        @Override public VertexConsumer setUv2(int u, int v) { return this; }
        @Override public VertexConsumer setNormal(float nx, float ny, float nz) { return this; }
        @Override public VertexConsumer setLineWidth(float w) { return this; }

        // Default-method overrides aren't required, but providing
        // a few of the most-called convenience forms keeps the
        // call graph fully no-op even if a feature uses them.
        @Override public VertexConsumer addVertex(Vector3fc v) { return this; }
        @Override public VertexConsumer addVertex(PoseStack.Pose pose, Vector3fc v) { return this; }
        @Override public VertexConsumer addVertex(PoseStack.Pose pose, float x, float y, float z) { return this; }
        @Override public VertexConsumer addVertex(Matrix4fc m, float x, float y, float z) { return this; }
        @Override public VertexConsumer setColor(float r, float g, float b, float a) { return this; }
        @Override public VertexConsumer setLight(int light) { return this; }
        @Override public VertexConsumer setOverlay(int overlay) { return this; }
    }
}
