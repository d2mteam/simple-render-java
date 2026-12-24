package com.simplerender.asset;

import com.simplerender.asset.polygon.ModifiedMesh;
import com.simplerender.asset.polygon.PolygonMesh;
import com.simplerender.math.Vector3f;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.Arrays;

/**
 * Immutable triangle mesh on the CPU: vertex attributes, indices and a bounding sphere.
 *
 * <p>Every vertex has a position, normal, two UV sets, tangent and bitangent. Missing UVs
 * are filled with a constant and missing tangents are generated, so the renderer can
 * always upload the same vertex layout. The bounding sphere is used for frustum culling.
 *
 * <p>(0, 0) in UV space is the top left corner of an image, as in glTF. The tangent points to
 * the right side of the image, the bitangent to its top.
 *
 * <p>A mesh that was made in the editor also remembers its {@link #shape}; without it, editing the mesh again would
 * start from loose triangles.
 */
public final class MeshData {
    private final float[] positions;
    private final float[] normals;
    private final float[] texCoords0;
    private final float[] texCoords1;
    private final float[] tangents;
    private final float[] bitangents;
    private final int[] indices;
    private final Vector3f boundsCenter;
    private final float boundsRadius;
    private final byte[] innerSides; // see takingOver
    private final Shape shape;
    private final Object key;

    /** Mesh with one UV set; tangents are generated. */
    public MeshData(float[] positions, float[] normals, float[] texCoords, int[] indices) {
        this(positions, normals, texCoords, null, indices);
    }

    /** Mesh with up to two UV sets; tangents are generated from UV set 0. */
    public MeshData(float[] positions, float[] normals, float[] texCoords0, float[] texCoords1, int[] indices) {
        this(positions, normals, null, null, texCoords0, texCoords1, indices);
    }

    /**
     * Mesh with explicit tangents. Pass {@code null} tangents/bitangents to generate them.
     */
    public MeshData(
            float[] positions,
            float[] normals,
            float[] tangents,
            float[] bitangents,
            float[] texCoords0,
            float[] texCoords1,
            int[] indices) {
        this(positions, normals, tangents, bitangents, texCoords0, texCoords1, indices, null);
    }

    /** As the others, and {@code shape} is what the triangles were made from, or {@code null}. */
    public MeshData(
            float[] positions,
            float[] normals,
            float[] tangents,
            float[] bitangents,
            float[] texCoords0,
            float[] texCoords1,
            int[] indices,
            Shape shape) {
        this(positions.clone(), normals.clone(), tangents == null ? null : tangents.clone(),
                bitangents == null ? null : bitangents.clone(), uvSetOrFallback(texCoords0, positions.length / 3, null),
                uvSetOrFallback(texCoords1, positions.length / 3, texCoords0), indices.clone(), null, shape, null);
    }

    /** Takes over the arrays; missing tangents are generated. */
    private MeshData(float[] positions, float[] normals, float[] tangents, float[] bitangents, float[] texCoords0,
            float[] texCoords1, int[] indices, byte[] innerSides, Shape shape, Object key) {
        replaceZeroVectors(normals);
        this.positions = positions;
        this.normals = normals;
        this.texCoords0 = texCoords0;
        this.texCoords1 = texCoords1;
        this.indices = indices;
        this.innerSides = innerSides;
        this.shape = shape;
        this.key = key;
        if (tangents != null && bitangents != null) {
            this.tangents = tangents;
            this.bitangents = bitangents;
        } else {
            TangentGenerator.Tangents generated =
                    TangentGenerator.generate(positions, normals, texCoords0, indices);
            this.tangents = generated.tangents();
            this.bitangents = generated.bitangents();
        }
        this.boundsCenter = computeBoundsCenter(positions);
        this.boundsRadius = computeBoundsRadius(positions, boundsCenter);
    }

    /**
     * A mesh of these arrays themselves: they are not copied, so the caller must not change them afterwards. Tangents
     * are generated.
     *
     * @param innerSides for every triangle, which of its sides are only cuts through a polygon: bit 0 is the side from
     *                   its first corner to the second, and so on. {@code null} if there are none
     * @param shape      what the triangles were made from
     */
    public static MeshData takingOver(float[] positions, float[] normals, float[] texCoords0, float[] texCoords1,
            int[] indices, byte[] innerSides, Shape shape) {
        return new MeshData(positions, normals, null, null, texCoords0, texCoords1, indices, innerSides, shape, null);
    }

    /**
     * This mesh with its vertices somewhere else, as in a frame of an animation. UVs and indices are shared, and the
     * arrays are taken over without copying them, so the caller must not change them afterwards.
     *
     * @param key see {@link #key()}
     */
    public MeshData deformed(float[] positions, float[] normals, float[] tangents, float[] bitangents, Object key) {
        return new MeshData(positions, normals, tangents, bitangents, texCoords0, texCoords1, indices, innerSides,
                null, key);
    }

    /** The same mesh with another {@link #key}. */
    public MeshData withKey(Object key) {
        return key == this.key ? this : new MeshData(positions, normals, tangents, bitangents, texCoords0, texCoords1,
                indices, innerSides, shape, key);
    }

    /**
     * What versions of a mesh have in common that take turns quickly, such as the frames of an animation, or the
     * shapes while a vertex is dragged; else {@code null}. The renderer only keeps the last mesh with the same key.
     */
    public Object key() {
        return key;
    }

    public float[] positions() {
        return Arrays.copyOf(positions, positions.length);
    }

    public float[] normals() {
        return Arrays.copyOf(normals, normals.length);
    }

    public float[] texCoords0() {
        return Arrays.copyOf(texCoords0, texCoords0.length);
    }

    public float[] texCoords1() {
        return Arrays.copyOf(texCoords1, texCoords1.length);
    }

    public float[] tangents() {
        return Arrays.copyOf(tangents, tangents.length);
    }

    public float[] bitangents() {
        return Arrays.copyOf(bitangents, bitangents.length);
    }

    public int[] indices() {
        return Arrays.copyOf(indices, indices.length);
    }

    /**
     * All attributes vertex after vertex, 16 numbers each: position, normal, UV 0, UV 1, tangent, bitangent. This is
     * what a vertex buffer holds; it is made in one go because animated meshes need it in every frame.
     */
    public float[] interleaved() {
        float[] data = new float[vertexCount() * 16];
        for (int v = 0, d = 0; v < vertexCount(); v++) {
            for (int i = v * 3; i < v * 3 + 3; i++, d++) {
                data[d] = positions[i];
                data[d + 3] = normals[i];
                data[d + 10] = tangents[i];
                data[d + 13] = bitangents[i];
            }
            for (int i = v * 2; i < v * 2 + 2; i++, d++) {
                data[d + 3] = texCoords0[i];
                data[d + 5] = texCoords1[i];
            }
            d += 11;
        }
        return data;
    }

    /** Read-only view of {@link #positions()} that does not copy them. */
    public FloatBuffer positionBuffer() {
        return FloatBuffer.wrap(positions).asReadOnlyBuffer();
    }

    /** Read-only view of {@link #indices()} that does not copy them. */
    public IntBuffer indexBuffer() {
        return IntBuffer.wrap(indices).asReadOnlyBuffer();
    }

    /**
     * The edges, for drawing the mesh as wires: the vertices at both ends of each. Of a polygon, that is only its
     * outline, not how it is cut into triangles.
     */
    public int[] lines() {
        int vertices = positions.length / 3;
        // The sides of all triangles, by their end with the lower number: those of vertex v are from starts[v] on.
        int[] starts = new int[vertices + 1];
        for (int i = 0; i < indices.length; i++) {
            if (isOuterSide(i)) {
                starts[Math.min(indices[i], indices[nextCorner(i)]) + 1]++;
            }
        }
        for (int v = 0; v < vertices; v++) {
            starts[v + 1] += starts[v];
        }
        int[] next = starts.clone();
        int[] ends = new int[starts[vertices]];
        for (int i = 0; i < indices.length; i++) {
            if (isOuterSide(i)) {
                int end = indices[nextCorner(i)];
                ends[next[Math.min(indices[i], end)]++] = Math.max(indices[i], end);
            }
        }
        int[] lines = new int[ends.length * 2];
        int length = 0;
        for (int v = 0; v < vertices; v++) {
            Arrays.sort(ends, starts[v], starts[v + 1]); // brings the same side of two triangles together
            for (int i = starts[v]; i < starts[v + 1]; i++) {
                if (i == starts[v] || ends[i] != ends[i - 1]) {
                    lines[length++] = v;
                    lines[length++] = ends[i];
                }
            }
        }
        return Arrays.copyOf(lines, length);
    }

    private static int nextCorner(int i) {
        return i % 3 == 2 ? i - 2 : i + 1;
    }

    /** Whether the side of a triangle that begins at the corner {@code i} is also one of the polygon. */
    private boolean isOuterSide(int i) {
        return innerSides == null || (innerSides[i / 3] >> i % 3 & 1) == 0;
    }

    /** Whether the triangles connect the same vertices as those of another mesh, wherever these are. */
    public boolean hasIndicesOf(MeshData other) {
        return Arrays.equals(indices, other.indices);
    }

    public int vertexCount() {
        return positions.length / 3;
    }

    /** What the triangles were made from, or {@code null} if it is not known, as for a mesh from a file. */
    public Shape shape() {
        return shape;
    }

    /** Roughly how much memory the mesh takes, with its shape. */
    public long bytes() {
        int triangles = indices.length / 3;
        long polygons = shape instanceof PolygonMesh ? triangles
                : shape instanceof ModifiedMesh modified ? modified.base().faces().size() * 2L : 0;
        return vertexCount() * 64L + triangles * 12L + polygons * 250L;
    }

    /** Centre of the bounding sphere, in the mesh's local space. */
    public Vector3f boundsCenter() {
        return boundsCenter;
    }

    public float boundsRadius() {
        return boundsRadius;
    }

    /** Some files contain normals of length zero. They point nowhere, so shading them gives garbage. */
    private static void replaceZeroVectors(float[] normals) {
        for (int i = 0; i + 2 < normals.length; i += 3) {
            float x = normals[i];
            float y = normals[i + 1];
            float z = normals[i + 2];
            if (!(x * x + y * y + z * z > 1e-12f)) { // written this way to also replace NaN
                normals[i] = 0.0f;
                normals[i + 1] = 1.0f;
                normals[i + 2] = 0.0f;
            }
        }
    }

    /**
     * Returns a copy of {@code texCoords} if it has one UV per vertex; otherwise a copy of
     * {@code fallbackSource} (if valid) or a constant (0.5, 0.5) for every vertex.
     */
    private static float[] uvSetOrFallback(float[] texCoords, int vertexCount, float[] fallbackSource) {
        int expectedLength = vertexCount * 2;
        if (texCoords != null && texCoords.length == expectedLength) {
            return Arrays.copyOf(texCoords, texCoords.length);
        }
        if (fallbackSource != null && fallbackSource.length == expectedLength) {
            return Arrays.copyOf(fallbackSource, expectedLength);
        }
        float[] fallback = new float[expectedLength];
        Arrays.fill(fallback, 0.5f);
        return fallback;
    }

    /** Centre of the axis-aligned bounding box. */
    private static Vector3f computeBoundsCenter(float[] positions) {
        if (positions.length < 3) {
            return new Vector3f(0.0f, 0.0f, 0.0f);
        }
        float minX = positions[0];
        float minY = positions[1];
        float minZ = positions[2];
        float maxX = positions[0];
        float maxY = positions[1];
        float maxZ = positions[2];
        for (int i = 3; i < positions.length; i += 3) {
            minX = Math.min(minX, positions[i]);
            minY = Math.min(minY, positions[i + 1]);
            minZ = Math.min(minZ, positions[i + 2]);
            maxX = Math.max(maxX, positions[i]);
            maxY = Math.max(maxY, positions[i + 1]);
            maxZ = Math.max(maxZ, positions[i + 2]);
        }
        return new Vector3f(
                (minX + maxX) * 0.5f,
                (minY + maxY) * 0.5f,
                (minZ + maxZ) * 0.5f);
    }

    /** Distance from {@code center} to the farthest vertex. */
    private static float computeBoundsRadius(float[] positions, Vector3f center) {
        float maxDistanceSq = 0.0f;
        for (int i = 0; i + 2 < positions.length; i += 3) {
            float dx = positions[i] - center.x();
            float dy = positions[i + 1] - center.y();
            float dz = positions[i + 2] - center.z();
            maxDistanceSq = Math.max(maxDistanceSq, dx * dx + dy * dy + dz * dz);
        }
        return (float) Math.sqrt(maxDistanceSq);
    }
}
