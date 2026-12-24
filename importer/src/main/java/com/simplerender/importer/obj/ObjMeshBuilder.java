package com.simplerender.importer.obj;

import com.simplerender.asset.MeshData;
import com.simplerender.asset.polygon.EarClipper;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * Turns the faces of one {@link ObjFile.Group} into a {@link MeshData}: cuts n-gons into triangles
 * (concave ones too, see {@link EarClipper}) and fills in what the file leaves out.
 *
 * <p>Missing normals are made from the faces: at a corner, the faces that meet there and are in the
 * same smoothing group ({@code s 1}, {@code s 2}, ...) are averaged. If the file has no smoothing
 * groups, faces whose angle is less than 60 degrees are averaged, which keeps hard edges of boxes
 * sharp and rounds off spheres. Missing texture coordinates are projected from the side of the
 * model that the face looks at, so that textures at least show up.
 */
final class ObjMeshBuilder {
    private static final float SMOOTH_ANGLE_COSINE = 0.5f; // 60 degrees

    /** Corners are the same vertex of the mesh if everything about them is equal. */
    private record Vertex(float x, float y, float z, float nx, float ny, float nz, float u, float v) {
    }

    private final ObjFile file;
    private final EarClipper earClipper = new EarClipper();
    private final float modelSize;
    /** For every position of the file: the first corner of the current group at it, or -1. */
    private final int[] firstCornerAt;

    ObjMeshBuilder(ObjFile file) {
        this.file = file;
        firstCornerAt = new int[file.positionCount()];
        Arrays.fill(firstCornerAt, -1);
        modelSize = largestSide(file.positions);
    }

    MeshData build(ObjFile.Group group) {
        int faceCount = group.faceSizes.size();
        int cornerCount = group.corners.size() / 3;
        int[] faceStart = new int[faceCount + 1];
        for (int face = 0; face < faceCount; face++) {
            faceStart[face + 1] = faceStart[face] + group.faceSizes.get(face);
        }
        float[] faceNormals = faceNormals(group, faceStart);
        int[] faceOfCorner = new int[cornerCount];
        int[] nextCornerAtPosition = new int[cornerCount];
        boolean needsNormals = false;
        for (int face = 0; face < faceCount; face++) {
            for (int corner = faceStart[face]; corner < faceStart[face + 1]; corner++) {
                faceOfCorner[corner] = face;
                needsNormals |= group.corners.get(corner * 3 + 2) < 0;
            }
        }
        if (needsNormals) {
            for (int corner = 0; corner < cornerCount; corner++) {
                int position = group.corners.get(corner * 3);
                nextCornerAtPosition[corner] = firstCornerAt[position];
                firstCornerAt[position] = corner;
            }
        }

        ObjFile.Floats positions = new ObjFile.Floats();
        ObjFile.Floats normals = new ObjFile.Floats();
        ObjFile.Floats texCoords = new ObjFile.Floats();
        ObjFile.Ints indices = new ObjFile.Ints();
        Map<Vertex, Integer> vertexIndex = new HashMap<>();
        int[] faceVertices = new int[16];
        float[] facePoints = new float[16 * 3];
        int[] triangles = new int[16 * 3];
        for (int face = 0; face < faceCount; face++) {
            int size = faceStart[face + 1] - faceStart[face];
            if (size > faceVertices.length) {
                faceVertices = new int[size];
                facePoints = new float[size * 3];
                triangles = new int[size * 3];
            }
            for (int k = 0; k < size; k++) {
                int corner = faceStart[face] + k;
                Vertex vertex = vertex(group, corner, face, faceNormals, faceOfCorner, nextCornerAtPosition);
                Integer index = vertexIndex.get(vertex);
                if (index == null) {
                    index = vertexIndex.size();
                    vertexIndex.put(vertex, index);
                    positions.add(vertex.x);
                    positions.add(vertex.y);
                    positions.add(vertex.z);
                    normals.add(vertex.nx);
                    normals.add(vertex.ny);
                    normals.add(vertex.nz);
                    texCoords.add(vertex.u);
                    texCoords.add(vertex.v);
                }
                faceVertices[k] = index;
                facePoints[k * 3] = vertex.x;
                facePoints[k * 3 + 1] = vertex.y;
                facePoints[k * 3 + 2] = vertex.z;
            }
            int count = earClipper.triangulate(facePoints, size, triangles);
            for (int t = 0; t < count; t++) {
                indices.add(faceVertices[triangles[t]]);
            }
        }
        if (needsNormals) {
            for (int corner = 0; corner < cornerCount; corner++) {
                firstCornerAt[group.corners.get(corner * 3)] = -1;
            }
        }
        return new MeshData(positions.toArray(), normals.toArray(), texCoords.toArray(), indices.toArray());
    }

    private Vertex vertex(ObjFile.Group group, int corner, int face, float[] faceNormals, int[] faceOfCorner,
            int[] nextCornerAtPosition) {
        int position = group.corners.get(corner * 3);
        int texCoord = group.corners.get(corner * 3 + 1);
        int normal = group.corners.get(corner * 3 + 2);
        float x = file.positions.get(position * 3);
        float y = file.positions.get(position * 3 + 1);
        float z = file.positions.get(position * 3 + 2);

        float[] n = normal >= 0
                ? new float[] { file.normals.get(normal * 3), file.normals.get(normal * 3 + 1),
                        file.normals.get(normal * 3 + 2) }
                : smoothNormal(group, face, position, faceNormals, faceOfCorner, nextCornerAtPosition);
        float u;
        float v;
        if (texCoord >= 0) {
            u = file.texCoords.get(texCoord * 2);
            v = 1.0f - file.texCoords.get(texCoord * 2 + 1); // OBJ counts V from the bottom of the image
        } else {
            float[] facing = unit(faceNormals, face);
            float ax = Math.abs(facing[0]);
            float ay = Math.abs(facing[1]);
            float az = Math.abs(facing[2]);
            if (az >= ax && az >= ay) {
                u = x / modelSize;
                v = -y / modelSize;
            } else if (ax >= ay) {
                u = z / modelSize;
                v = -y / modelSize;
            } else {
                u = x / modelSize;
                v = z / modelSize;
            }
        }
        return new Vertex(x, y, z, n[0], n[1], n[2], u, v);
    }

    /** Average of the faces at this position that belong together with {@code face}. */
    private float[] smoothNormal(ObjFile.Group group, int face, int position, float[] faceNormals,
            int[] faceOfCorner, int[] nextCornerAtPosition) {
        int smoothing = group.faceSmoothing.get(face);
        float[] own = unit(faceNormals, face);
        if (smoothing == 0) {
            return own;
        }
        float sumX = 0;
        float sumY = 0;
        float sumZ = 0;
        for (int corner = firstCornerAt[position]; corner >= 0; corner = nextCornerAtPosition[corner]) {
            int other = faceOfCorner[corner];
            boolean together = smoothing != ObjFile.Group.UNSET
                    ? group.faceSmoothing.get(other) == smoothing
                    : group.faceSmoothing.get(other) == ObjFile.Group.UNSET
                            && dot(own, unit(faceNormals, other)) >= SMOOTH_ANGLE_COSINE;
            if (together) { // not normalised: larger faces count more
                sumX += faceNormals[other * 3];
                sumY += faceNormals[other * 3 + 1];
                sumZ += faceNormals[other * 3 + 2];
            }
        }
        float length = (float) Math.sqrt(sumX * sumX + sumY * sumY + sumZ * sumZ);
        return length > 1e-12f ? new float[] { sumX / length, sumY / length, sumZ / length } : own;
    }

    /** Normal of every face, as the cross product of its edges (Newell's method): as long as the face is large. */
    private float[] faceNormals(ObjFile.Group group, int[] faceStart) {
        float[] normals = new float[faceStart.length * 3 - 3];
        for (int face = 0; face + 1 < faceStart.length; face++) {
            float x = 0;
            float y = 0;
            float z = 0;
            int size = faceStart[face + 1] - faceStart[face];
            for (int k = 0; k < size; k++) {
                int a = group.corners.get((faceStart[face] + k) * 3) * 3;
                int b = group.corners.get((faceStart[face] + (k + 1) % size) * 3) * 3;
                float ax = file.positions.get(a);
                float ay = file.positions.get(a + 1);
                float az = file.positions.get(a + 2);
                float bx = file.positions.get(b);
                float by = file.positions.get(b + 1);
                float bz = file.positions.get(b + 2);
                x += (ay - by) * (az + bz);
                y += (az - bz) * (ax + bx);
                z += (ax - bx) * (ay + by);
            }
            normals[face * 3] = x;
            normals[face * 3 + 1] = y;
            normals[face * 3 + 2] = z;
        }
        return normals;
    }

    /** The normal of a face with length 1; a face without area faces up. */
    private static float[] unit(float[] faceNormals, int face) {
        float x = faceNormals[face * 3];
        float y = faceNormals[face * 3 + 1];
        float z = faceNormals[face * 3 + 2];
        float length = (float) Math.sqrt(x * x + y * y + z * z);
        return length > 1e-12f ? new float[] { x / length, y / length, z / length } : new float[] { 0, 1, 0 };
    }

    private static float dot(float[] a, float[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    /** Length of the longest side of the box around all positions, at least a tiny amount. */
    private static float largestSide(ObjFile.Floats positions) {
        float[] min = { Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE };
        float[] max = { -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE };
        for (int i = 0; i < positions.size(); i++) {
            min[i % 3] = Math.min(min[i % 3], positions.get(i));
            max[i % 3] = Math.max(max[i % 3], positions.get(i));
        }
        float side = 0;
        for (int axis = 0; axis < 3; axis++) {
            side = Math.max(side, max[axis] - min[axis]);
        }
        return Math.max(side, 1e-6f);
    }
}
