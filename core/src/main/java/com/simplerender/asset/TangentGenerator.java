package com.simplerender.asset;

import com.simplerender.math.Parallel;
import com.simplerender.math.Vector3f;

/**
 * Computes per-vertex tangents and bitangents for normal mapping.
 *
 * <p>The tangent of a vertex is the average direction in which U grows on its triangles, made
 * perpendicular to the normal. The bitangent is perpendicular to both, on the side towards which V
 * shrinks (the top of the image); that side is the opposite one where the image is mirrored.
 * Vertices without usable UVs get any directions that are perpendicular to the normal.
 */
final class TangentGenerator {
    record Tangents(float[] tangents, float[] bitangents) {
    }

    private TangentGenerator() {
    }

    static Tangents generate(float[] positions, float[] normals, float[] texCoords, int[] indices) {
        int triangles = indices.length / 3;
        float[] rights = new float[triangles * 3];
        float[] ups = new float[triangles * 3];
        Parallel.inParts(triangles, (from, to) -> {
            for (int t = from; t < to; t++) {
                directions(positions, texCoords, indices, t, rights, ups);
            }
        });
        float[] tangents = new float[positions.length];
        float[] bitangents = new float[positions.length];
        for (int i = 0; i < triangles * 3; i++) {
            add(tangents, indices[i], rights, i / 3);
            add(bitangents, indices[i], ups, i / 3);
        }
        Parallel.inParts(positions.length / 3, (from, to) -> {
            for (int vertex = from; vertex < to; vertex++) {
                Vector3f normal = get(normals, vertex).normalize();
                Vector3f sum = get(tangents, vertex);
                Vector3f tangent = sum.subtract(normal.scale(normal.dot(sum)));
                tangent = tangent.length() > 1e-3f ? tangent.normalize() : anyPerpendicular(normal);
                Vector3f bitangent = normal.cross(tangent);
                boolean mirrored = bitangent.dot(get(bitangents, vertex)) < 0.0f;
                set(tangents, vertex, tangent);
                set(bitangents, vertex, mirrored ? bitangent.scale(-1.0f) : bitangent);
            }
        });
        return new Tangents(tangents, bitangents);
    }

    /** Writes the image's right and up direction on a triangle, as unit vectors. */
    private static void directions(float[] positions, float[] texCoords, int[] indices, int triangle,
            float[] rights, float[] ups) {
        int a = indices[triangle * 3];
        int b = indices[triangle * 3 + 1];
        int c = indices[triangle * 3 + 2];
        Vector3f edge1 = get(positions, b).subtract(get(positions, a));
        Vector3f edge2 = get(positions, c).subtract(get(positions, a));
        float u1 = texCoords[b * 2] - texCoords[a * 2];
        float v1 = texCoords[b * 2 + 1] - texCoords[a * 2 + 1];
        float u2 = texCoords[c * 2] - texCoords[a * 2];
        float v2 = texCoords[c * 2 + 1] - texCoords[a * 2 + 1];
        float side = Math.signum(u1 * v2 - u2 * v1); // 0 if the triangle has no area in the image
        set(rights, triangle, edge1.scale(v2).subtract(edge2.scale(v1)).normalize().scale(side));
        set(ups, triangle, edge1.scale(u2).subtract(edge2.scale(u1)).normalize().scale(side));
    }

    private static void add(float[] sums, int index, float[] values, int from) {
        sums[index * 3] += values[from * 3];
        sums[index * 3 + 1] += values[from * 3 + 1];
        sums[index * 3 + 2] += values[from * 3 + 2];
    }

    private static Vector3f anyPerpendicular(Vector3f normal) {
        Vector3f axis = Math.abs(normal.x()) < 0.9f ? new Vector3f(1, 0, 0) : new Vector3f(0, 0, 1);
        return axis.subtract(normal.scale(normal.dot(axis))).normalize();
    }

    private static Vector3f get(float[] data, int index) {
        return new Vector3f(data[index * 3], data[index * 3 + 1], data[index * 3 + 2]);
    }

    private static void set(float[] data, int index, Vector3f value) {
        data[index * 3] = value.x();
        data[index * 3 + 1] = value.y();
        data[index * 3 + 2] = value.z();
    }
}
