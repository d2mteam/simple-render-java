package com.simplerender.asset;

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
        float[] tangents = new float[positions.length];
        float[] bitangents = new float[positions.length];
        for (int i = 0; i + 2 < indices.length; i += 3) {
            addTriangle(positions, texCoords, indices[i], indices[i + 1], indices[i + 2], tangents, bitangents);
        }
        for (int vertex = 0; vertex < positions.length / 3; vertex++) {
            Vector3f normal = get(normals, vertex).normalize();
            Vector3f sum = get(tangents, vertex);
            Vector3f tangent = sum.subtract(normal.scale(normal.dot(sum)));
            tangent = tangent.length() > 1e-3f ? tangent.normalize() : anyPerpendicular(normal);
            Vector3f bitangent = normal.cross(tangent);
            boolean mirrored = bitangent.dot(get(bitangents, vertex)) < 0.0f;
            set(tangents, vertex, tangent);
            set(bitangents, vertex, mirrored ? bitangent.scale(-1.0f) : bitangent);
        }
        return new Tangents(tangents, bitangents);
    }

    /** Adds the image's right and up direction on one triangle, as unit vectors, to its three vertices. */
    private static void addTriangle(float[] positions, float[] texCoords, int a, int b, int c,
            float[] tangents, float[] bitangents) {
        Vector3f edge1 = get(positions, b).subtract(get(positions, a));
        Vector3f edge2 = get(positions, c).subtract(get(positions, a));
        float u1 = texCoords[b * 2] - texCoords[a * 2];
        float v1 = texCoords[b * 2 + 1] - texCoords[a * 2 + 1];
        float u2 = texCoords[c * 2] - texCoords[a * 2];
        float v2 = texCoords[c * 2 + 1] - texCoords[a * 2 + 1];
        float side = Math.signum(u1 * v2 - u2 * v1); // 0 if the triangle has no area in the image
        Vector3f right = edge1.scale(v2).subtract(edge2.scale(v1)).normalize().scale(side);
        Vector3f up = edge1.scale(u2).subtract(edge2.scale(u1)).normalize().scale(side);
        for (int vertex : new int[] { a, b, c }) {
            set(tangents, vertex, get(tangents, vertex).add(right));
            set(bitangents, vertex, get(bitangents, vertex).add(up));
        }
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
