package com.simplerender.asset.polygon;

import java.util.Arrays;
import java.util.function.IntUnaryOperator;

/**
 * One polygon of a {@link PolygonMesh}. Immutable: treat the arrays as read-only.
 *
 * @param vertices its corners, as numbers of vertices of the mesh, counter-clockwise seen from the front
 * @param uvs      {@value #UV_SIZE} numbers for each corner: u and v of UV set 0, then of UV set 1. {@code null}:
 *                 images are projected onto the face from the side it looks at, see {@link MeshDataConverter}
 * @param sharp    for the edge from each corner to the next one, whether the shading breaks there. It does if
 *                 either of the two faces at the edge says so; a flat face says it of all its edges
 */
public record Face(int[] vertices, float[] uvs, boolean[] sharp) {
    public static final int UV_SIZE = 4;

    /** A face without UVs of its own. */
    public static Face flat(int... vertices) {
        return new Face(vertices, null, allEdges(vertices.length, true));
    }

    /** @param uvs where each corner is in an image, u and v by turns; the same for both UV sets */
    public static Face withImage(boolean smooth, float[] uvs, int... vertices) {
        float[] bothSets = new float[vertices.length * UV_SIZE];
        for (int i = 0; i < bothSets.length; i++) {
            bothSets[i] = uvs[i / UV_SIZE * 2 + i % 2];
        }
        return new Face(vertices, bothSets, allEdges(vertices.length, !smooth));
    }

    public int size() {
        return vertices.length;
    }

    /** The number of the vertex after a corner, going around the face. */
    public int vertexAfter(int corner) {
        return vertices[(corner + 1) % vertices.length];
    }

    public boolean isFlat() {
        for (boolean edge : sharp) {
            if (!edge) {
                return false;
            }
        }
        return true;
    }

    public Face withSmooth(boolean smooth) {
        return new Face(vertices, uvs, allEdges(vertices.length, !smooth));
    }

    /** The same face with other vertices: {@code renumbered} gets the old number and returns the new one. */
    public Face withVertices(IntUnaryOperator renumbered) {
        int[] others = new int[vertices.length];
        Arrays.setAll(others, corner -> renumbered.applyAsInt(vertices[corner]));
        return new Face(others, uvs, sharp);
    }

    /** The same face seen from behind. */
    public Face reversed() {
        int n = vertices.length;
        int[] turned = new int[n];
        float[] turnedUvs = uvs == null ? null : new float[uvs.length];
        boolean[] turnedSharp = new boolean[n];
        for (int i = 0; i < n; i++) {
            int from = n - 1 - i;
            turned[i] = vertices[from];
            turnedSharp[i] = sharp[(from + n - 1) % n]; // the edge to the corner that used to come before
            if (uvs != null) {
                System.arraycopy(uvs, from * UV_SIZE, turnedUvs, i * UV_SIZE, UV_SIZE);
            }
        }
        return new Face(turned, turnedUvs, turnedSharp);
    }

    private static boolean[] allEdges(int count, boolean value) {
        boolean[] edges = new boolean[count];
        Arrays.fill(edges, value);
        return edges;
    }
}
