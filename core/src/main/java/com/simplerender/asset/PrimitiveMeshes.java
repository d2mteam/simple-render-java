package com.simplerender.asset;

import java.util.ArrayList;
import java.util.List;

/** Generates simple shapes, centred on the origin, with UVs. */
public final class PrimitiveMeshes {
    private PrimitiveMeshes() {
    }

    /** Horizontal square facing up (+Y). */
    public static MeshData plane(float size) {
        Builder b = new Builder();
        b.quad(size / 2, new float[] { 0, 1, 0 }, new float[] { 1, 0, 0 }, new float[] { 0, 0, -1 }, 0);
        return b.build();
    }

    public static MeshData cube(float size) {
        float h = size / 2;
        Builder b = new Builder();
        b.quad(h, new float[] { 0, 0, 1 }, new float[] { 1, 0, 0 }, new float[] { 0, 1, 0 }, h);
        b.quad(h, new float[] { 0, 0, -1 }, new float[] { -1, 0, 0 }, new float[] { 0, 1, 0 }, h);
        b.quad(h, new float[] { 1, 0, 0 }, new float[] { 0, 0, -1 }, new float[] { 0, 1, 0 }, h);
        b.quad(h, new float[] { -1, 0, 0 }, new float[] { 0, 0, 1 }, new float[] { 0, 1, 0 }, h);
        b.quad(h, new float[] { 0, 1, 0 }, new float[] { 1, 0, 0 }, new float[] { 0, 0, -1 }, h);
        b.quad(h, new float[] { 0, -1, 0 }, new float[] { 1, 0, 0 }, new float[] { 0, 0, 1 }, h);
        return b.build();
    }

    public static MeshData sphere(float radius) {
        int segments = 64;
        int rings = 32;
        Builder b = new Builder();
        for (int ring = 0; ring <= rings; ring++) {
            double polar = Math.PI * ring / rings; // 0 = top
            for (int segment = 0; segment <= segments; segment++) {
                double around = 2 * Math.PI * segment / segments;
                float nx = (float) (Math.sin(polar) * Math.sin(around));
                float ny = (float) Math.cos(polar);
                float nz = (float) (Math.sin(polar) * Math.cos(around));
                b.vertex(nx * radius, ny * radius, nz * radius, nx, ny, nz,
                        (float) segment / segments, (float) ring / rings);
            }
        }
        b.grid(0, rings, segments);
        return b.build();
    }

    /** Upright cylinder with closed ends. */
    public static MeshData cylinder(float radius, float height) {
        int segments = 64;
        Builder b = new Builder();
        for (int ring = 0; ring <= 1; ring++) {
            float y = ring == 0 ? height / 2 : -height / 2;
            for (int segment = 0; segment <= segments; segment++) {
                double around = 2 * Math.PI * segment / segments;
                float nx = (float) Math.sin(around);
                float nz = (float) Math.cos(around);
                b.vertex(nx * radius, y, nz * radius, nx, 0, nz, (float) segment / segments, ring);
            }
        }
        b.grid(0, 1, segments);
        for (int up = 1; up >= -1; up -= 2) {
            int center = b.vertex(0, up * height / 2, 0, 0, up, 0, 0.5f, 0.5f);
            for (int segment = 0; segment <= segments; segment++) {
                double around = 2 * Math.PI * segment / segments;
                float x = (float) Math.sin(around);
                float z = (float) Math.cos(around);
                b.vertex(x * radius, up * height / 2, z * radius, 0, up, 0, 0.5f + x / 2, 0.5f + up * z / 2);
            }
            for (int segment = 1; segment <= segments; segment++) {
                int next = center + segment + (up > 0 ? 1 : 0);
                int previous = center + segment + (up > 0 ? 0 : 1);
                b.triangle(center, previous, next);
            }
        }
        return b.build();
    }

    /** Ring lying flat. {@code radius} is measured to the middle of the tube. */
    public static MeshData torus(float radius, float tubeRadius) {
        int segments = 64;
        int sides = 32;
        Builder b = new Builder();
        for (int side = 0; side <= sides; side++) {
            double angle = -2 * Math.PI * side / sides;
            for (int segment = 0; segment <= segments; segment++) {
                double around = 2 * Math.PI * segment / segments;
                float nx = (float) (Math.cos(angle) * Math.sin(around));
                float ny = (float) Math.sin(angle);
                float nz = (float) (Math.cos(angle) * Math.cos(around));
                b.vertex((float) Math.sin(around) * radius + nx * tubeRadius, ny * tubeRadius,
                        (float) Math.cos(around) * radius + nz * tubeRadius, nx, ny, nz,
                        (float) segment / segments, (float) side / sides);
            }
        }
        b.grid(0, sides, segments);
        return b.build();
    }

    /** Collects vertices and triangles; triangles are counter-clockwise seen from outside. */
    private static final class Builder {
        private final List<float[]> vertices = new ArrayList<>(); // x y z  nx ny nz  u v
        private final List<Integer> indices = new ArrayList<>();

        int vertex(float x, float y, float z, float nx, float ny, float nz, float u, float v) {
            vertices.add(new float[] { x, y, z, nx, ny, nz, u, v });
            return vertices.size() - 1;
        }

        void triangle(int a, int b, int c) {
            indices.addAll(List.of(a, b, c));
        }

        /** A square facing {@code n}, {@code distance} away from the origin; image right and up are given. */
        void quad(float halfSize, float[] n, float[] right, float[] up, float distance) {
            int first = vertices.size();
            for (int corner = 0; corner < 4; corner++) {
                float r = corner == 1 || corner == 2 ? 1 : -1;
                float t = corner >= 2 ? 1 : -1;
                float[] p = new float[3];
                for (int axis = 0; axis < 3; axis++) {
                    p[axis] = n[axis] * distance + (right[axis] * r + up[axis] * t) * halfSize;
                }
                vertex(p[0], p[1], p[2], n[0], n[1], n[2], (r + 1) / 2, (1 - t) / 2);
            }
            triangle(first, first + 1, first + 2);
            triangle(first, first + 2, first + 3);
        }

        /** Connects rows of {@code columns + 1} vertices, listed from top to bottom. */
        void grid(int first, int rows, int columns) {
            for (int row = 0; row < rows; row++) {
                for (int column = 0; column < columns; column++) {
                    int a = first + row * (columns + 1) + column;
                    int below = a + columns + 1;
                    triangle(a, below, below + 1);
                    triangle(a, below + 1, a + 1);
                }
            }
        }

        MeshData build() {
            int n = vertices.size();
            float[] positions = new float[n * 3];
            float[] normals = new float[n * 3];
            float[] uvs = new float[n * 2];
            for (int i = 0; i < n; i++) {
                float[] v = vertices.get(i);
                System.arraycopy(v, 0, positions, i * 3, 3);
                System.arraycopy(v, 3, normals, i * 3, 3);
                System.arraycopy(v, 6, uvs, i * 2, 2);
            }
            return new MeshData(positions, normals, uvs, indices.stream().mapToInt(Integer::intValue).toArray());
        }
    }
}
