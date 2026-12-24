package com.simplerender.asset;

import com.simplerender.asset.polygon.Face;
import com.simplerender.asset.polygon.PolygonMesh;
import com.simplerender.asset.polygon.QuadGrid;
import com.simplerender.math.Vector3f;
import java.util.ArrayList;
import java.util.List;

/** Generates simple shapes, centred on the origin, with UVs. They know their polygons, so they are easy to edit. */
public final class PrimitiveMeshes {
    private static final int SEGMENTS = 64;

    /** UVs of a face that shows the whole image; its corners start at the bottom left. */
    private static final float[] WHOLE_IMAGE = { 0, 1, 1, 1, 1, 0, 0, 0 };

    /**
     * The corners of a cube's faces, from the bottom left. Vertices are numbered in binary: 1 is right (+X), 2 is
     * up (+Y) and 4 is at the front (+Z).
     */
    private static final int[][] CUBE_FACES = {
        { 4, 5, 7, 6 }, { 1, 0, 2, 3 }, // front, back
        { 5, 1, 3, 7 }, { 0, 4, 6, 2 }, // right, left
        { 6, 7, 3, 2 }, { 0, 1, 5, 4 }, // top, bottom
    };

    private PrimitiveMeshes() {
    }

    /** Horizontal square facing up (+Y). */
    public static MeshData plane(float size) {
        double h = size / 2;
        Builder b = new Builder();
        b.vertex(-h, 0, h);
        b.vertex(h, 0, h);
        b.vertex(h, 0, -h);
        b.vertex(-h, 0, -h);
        b.face(false, WHOLE_IMAGE, 0, 1, 2, 3);
        return b.build();
    }

    public static MeshData cube(float size) {
        double h = size / 2;
        Builder b = new Builder();
        for (int i = 0; i < 8; i++) {
            b.vertex((i & 1) == 0 ? -h : h, (i & 2) == 0 ? -h : h, (i & 4) == 0 ? -h : h);
        }
        for (int[] corners : CUBE_FACES) {
            b.face(false, WHOLE_IMAGE, corners);
        }
        return b.build();
    }

    public static MeshData sphere(float radius) {
        int rings = SEGMENTS / 2;
        Builder b = new Builder();
        int top = b.vertex(0, radius, 0);
        int bottom = b.vertex(0, -radius, 0);
        for (int ring = 1; ring < rings; ring++) {
            double polar = Math.PI * ring / rings; // 0 = top
            b.ring(Math.sin(polar) * radius, Math.cos(polar) * radius);
        }
        for (int segment = 0; segment < SEGMENTS; segment++) {
            float left = (float) segment / SEGMENTS;
            float right = (float) (segment + 1) / SEGMENTS;
            float middle = (left + right) / 2;
            float edge = 1.0f / rings; // of the image, up to the first ring
            int first = 2 + segment;
            int next = 2 + (segment + 1) % SEGMENTS;
            int last = (rings - 2) * SEGMENTS;
            b.face(true, new float[] { middle, 0, left, edge, right, edge }, top, first, next);
            b.face(true, new float[] { middle, 1, right, 1 - edge, left, 1 - edge }, bottom, last + next, last + first);
        }
        b.grid(2, rings - 2, 1.0f / rings, 1.0f - 1.0f / rings, false);
        return b.build();
    }

    /** Upright cylinder with closed ends. */
    public static MeshData cylinder(float radius, float height) {
        Builder b = new Builder();
        b.ring(radius, height / 2);
        b.ring(radius, -height / 2);
        b.grid(0, 1, 0, 1, false);
        for (int up = 1; up >= -1; up -= 2) {
            int[] corners = new int[SEGMENTS];
            float[] uvs = new float[SEGMENTS * 2];
            for (int i = 0; i < SEGMENTS; i++) {
                int segment = up > 0 ? i : SEGMENTS - 1 - i; // counter-clockwise seen from outside
                double around = 2 * Math.PI * segment / SEGMENTS;
                corners[i] = up > 0 ? segment : SEGMENTS + segment;
                uvs[i * 2] = (float) (0.5 + Math.sin(around) / 2);
                uvs[i * 2 + 1] = (float) (0.5 + up * Math.cos(around) / 2);
            }
            b.face(false, uvs, corners);
        }
        return b.build();
    }

    /** Ring lying flat. {@code radius} is measured to the middle of the tube. */
    public static MeshData torus(float radius, float tubeRadius) {
        int sides = SEGMENTS / 2;
        Builder b = new Builder();
        for (int side = 0; side < sides; side++) {
            double angle = -2 * Math.PI * side / sides;
            b.ring(radius + Math.cos(angle) * tubeRadius, Math.sin(angle) * tubeRadius);
        }
        b.grid(0, sides, 0, 1, true);
        return b.build();
    }

    /** Collects vertices and faces; faces are counter-clockwise seen from outside. */
    private static final class Builder {
        private final List<Vector3f> vertices = new ArrayList<>();
        private final List<Face> faces = new ArrayList<>();

        int vertex(double x, double y, double z) {
            vertices.add(new Vector3f((float) x, (float) y, (float) z));
            return vertices.size() - 1;
        }

        /** A horizontal circle of vertices around the Y axis, starting at the front. */
        void ring(double radius, double y) {
            for (int segment = 0; segment < SEGMENTS; segment++) {
                double around = 2 * Math.PI * segment / SEGMENTS;
                vertex(Math.sin(around) * radius, y, Math.cos(around) * radius);
            }
        }

        void face(boolean smooth, float[] uvs, int... corners) {
            faces.add(Face.withImage(smooth, uvs, corners));
        }

        /**
         * Connects rings, listed from top to bottom, with rows of smooth squares.
         *
         * @param first    the first vertex of the first ring
         * @param top      where the first ring is in the image, 0 to 1; {@code bottom} is for the last one
         * @param endless  after the last ring comes the first one again
         */
        void grid(int first, int rows, float top, float bottom, boolean endless) {
            faces.addAll(QuadGrid.connect(first, SEGMENTS, endless ? rows : rows + 1, QuadGrid.lines(0, 1, SEGMENTS),
                    QuadGrid.lines(top, bottom, rows)));
        }

        MeshData build() {
            return new PolygonMesh(vertices, faces).toMeshData();
        }
    }
}
