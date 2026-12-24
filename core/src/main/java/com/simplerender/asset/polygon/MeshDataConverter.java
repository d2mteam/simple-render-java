package com.simplerender.asset.polygon;

import com.simplerender.asset.MeshData;
import com.simplerender.asset.Shape;
import com.simplerender.math.Parallel;
import com.simplerender.math.Vector3f;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Turns polygons into the triangles that are drawn, and triangles from a file into polygons.
 *
 * <p>Normals are averaged over the faces around a vertex, up to the sharp edges. Faces without UVs show an image
 * as it looks from the front, the side or the top, whichever the face looks at most, and as large as on the other
 * faces. That is also how a cube shows it, so a wall pulled out of a cube goes on with the same bricks.
 */
final class MeshDataConverter {
    /** Two normals closer than this (2.5 degrees) count as one: the shading does not break between them. */
    private static final float SAME_NORMAL = 0.999f;

    private MeshDataConverter() {
    }

    // ---- To triangles -----------------------------------------------------------------------

    /**
     * The corners of all faces, counted through. Moving vertices does not change any of this.
     *
     * @param first    the first corner of every face, and at the end the number of all corners
     * @param normal   the number of the normal at every corner; corners with the same one share it
     * @param vertex   where each of the normals is
     * @param lacksUvs whether there are faces without any
     */
    record Corners(int[] first, int[] normal, int[] vertex, boolean lacksUvs) {
    }

    /** @param shape what the triangles remember */
    static MeshData toTriangles(PolygonMesh mesh, Shape shape) {
        List<Face> faces = mesh.faces();
        Corners corners = mesh.corners();
        int cornerCount = corners.normal().length;
        float[] faceNormals = new float[cornerCount * 3];
        float[] uvs = new float[cornerCount * Face.UV_SIZE];
        float scale = corners.lacksUvs() ? imageScale(mesh) : 1.0f;
        Parallel.inParts(faces.size(), (from, to) -> {
            for (int f = from; f < to; f++) {
                Face face = faces.get(f);
                putNormals(mesh, face, faceNormals, corners.first()[f]);
                System.arraycopy(face.uvs() != null ? face.uvs() : projectedUvs(mesh, face, scale), 0,
                        uvs, corners.first()[f] * Face.UV_SIZE, face.size() * Face.UV_SIZE);
            }
        });

        float[] normalSums = new float[corners.vertex().length * 3];
        int[] vertexAt = new int[cornerCount];
        int[] cornerOf = new int[cornerCount]; // the corner that each vertex was made for
        int[] newest = new int[corners.vertex().length]; // for each normal: the last vertex with it, or -1
        int[] previous = new int[cornerCount]; // the vertex with the same normal that was made before
        Arrays.fill(newest, -1);
        int count = 0;
        for (int corner = 0; corner < cornerCount; corner++) {
            int normal = corners.normal()[corner];
            for (int i = 0; i < 3; i++) {
                normalSums[normal * 3 + i] += faceNormals[corner * 3 + i];
            }
            int vertex = newest[normal];
            while (vertex >= 0 && !sameUvs(uvs, corner, cornerOf[vertex])) {
                vertex = previous[vertex];
            }
            if (vertex < 0) {
                vertex = count++;
                cornerOf[vertex] = corner;
                previous[vertex] = newest[normal];
                newest[normal] = vertex;
            }
            vertexAt[corner] = vertex;
        }

        float[] positions = new float[count * 3];
        float[] normals = new float[count * 3];
        float[] uvs0 = new float[count * 2];
        float[] uvs1 = new float[count * 2];
        Parallel.inParts(count, (from, to) -> {
            for (int v = from; v < to; v++) {
                int normal = corners.normal()[cornerOf[v]];
                put(positions, v, mesh.vertices().get(corners.vertex()[normal]));
                put(normals, v, get(normalSums, normal).normalize());
                System.arraycopy(uvs, cornerOf[v] * Face.UV_SIZE, uvs0, v * 2, 2);
                System.arraycopy(uvs, cornerOf[v] * Face.UV_SIZE + 2, uvs1, v * 2, 2);
            }
        });
        PolygonMesh.Triangles triangles = mesh.triangles();
        int[] indices = new int[triangles.corners().length];
        for (int i = 0; i < indices.length; i++) {
            indices[i] = vertexAt[corners.first()[triangles.faces()[i / 3]] + triangles.corners()[i]];
        }
        return MeshData.takingOver(positions, normals, uvs0, uvs1, indices, innerSides(faces, triangles), shape);
    }

    /** See {@link MeshData#takingOver}: the sides of triangles that do not connect neighbouring corners of a face. */
    private static byte[] innerSides(List<Face> faces, PolygonMesh.Triangles triangles) {
        if (triangles.faces().length == faces.size()) {
            return null; // all faces are triangles
        }
        byte[] inner = new byte[triangles.faces().length];
        for (int i = 0; i < triangles.corners().length; i++) {
            int size = faces.get(triangles.faces()[i / 3]).size();
            int steps = Math.abs(triangles.corners()[i] - triangles.corners()[i % 3 == 2 ? i - 2 : i + 1]);
            if (steps != 1 && steps != size - 1) {
                inner[i / 3] |= (byte) (1 << i % 3);
            }
        }
        return inner;
    }

    static int[] firstCorners(List<Face> faces) {
        int[] first = new int[faces.size() + 1];
        for (int f = 0; f < faces.size(); f++) {
            first[f + 1] = first[f] + faces.get(f).size();
        }
        return first;
    }

    /** Corners on both sides of an edge share their normals, unless the edge is sharp. */
    static Corners corners(PolygonMesh mesh) {
        List<Face> faces = mesh.faces();
        int[] first = firstCorners(faces);
        int[] parent = new int[first[faces.size()]];
        Arrays.setAll(parent, corner -> corner);
        int[] faceAt = new int[mesh.edges().size()]; // the first face at each edge, or -1
        int[] cornerAt = new int[faceAt.length];
        Arrays.fill(faceAt, -1);
        for (int f = 0; f < faces.size(); f++) {
            Face face = faces.get(f);
            for (int i = 0; i < face.size(); i++) {
                int edge = mesh.edgeAt(f, i);
                int g = faceAt[edge];
                if (g < 0) {
                    faceAt[edge] = f;
                    cornerAt[edge] = i;
                    continue;
                }
                Face other = faces.get(g);
                int j = cornerAt[edge];
                // Faces that look to the same side run along their edge in opposite directions.
                boolean sameSide = face.vertices()[i] == other.vertexAfter(j);
                if (sameSide && !face.sharp()[i] && !other.sharp()[j]) {
                    join(parent, first[f] + i, first[g] + (j + 1) % other.size());
                    join(parent, first[f] + (i + 1) % face.size(), first[g] + j);
                }
            }
        }
        return numbered(mesh, first, parent);
    }

    /** Gives numbers to the groups of joined corners. */
    private static Corners numbered(PolygonMesh mesh, int[] first, int[] parent) {
        int[] normal = new int[parent.length];
        int[] vertex = new int[parent.length];
        int[] numbers = new int[parent.length]; // of the groups, plus 1
        int count = 0;
        boolean lacksUvs = false;
        for (int f = 0; f < mesh.faces().size(); f++) {
            Face face = mesh.faces().get(f);
            lacksUvs |= face.uvs() == null;
            for (int corner = first[f]; corner < first[f + 1]; corner++) {
                int group = find(parent, corner);
                if (numbers[group] == 0) {
                    vertex[count] = face.vertices()[corner - first[f]];
                    numbers[group] = ++count;
                }
                normal[corner] = numbers[group] - 1;
            }
        }
        return new Corners(first, normal, Arrays.copyOf(vertex, count), lacksUvs);
    }

    /** Writes the normal of a face for each of its corners. The wider the corner is, the more it counts. */
    private static void putNormals(PolygonMesh mesh, Face face, float[] normals, int firstCorner) {
        Vector3f normal = mesh.area(face).normalize();
        for (int i = 0; i < face.size(); i++) {
            Vector3f corner = mesh.corner(face, i);
            Vector3f before = mesh.corner(face, (i + face.size() - 1) % face.size()).subtract(corner);
            Vector3f after = mesh.corner(face, (i + 1) % face.size()).subtract(corner);
            float angle = (float) Math.atan2(before.cross(after).length(), before.dot(after));
            put(normals, firstCorner + i, normal.scale(angle));
        }
    }

    private static void join(int[] parent, int a, int b) {
        parent[find(parent, a)] = find(parent, b);
    }

    private static int find(int[] parent, int corner) {
        while (parent[corner] != corner) {
            parent[corner] = parent[parent[corner]]; // shortens the way for the next time
            corner = parent[corner];
        }
        return corner;
    }

    // ---- UVs for faces without any ----------------------------------------------------------

    /** How much of an image the faces that have UVs show on one unit of length, on average. */
    static float imageScale(PolygonMesh mesh) {
        double surface = 0;
        double image = 0;
        for (Face face : mesh.faces()) {
            float[] uvs = face.uvs();
            if (uvs == null) {
                continue;
            }
            double twice = 0;
            for (int i = 0; i < face.size(); i++) {
                int a = i * Face.UV_SIZE;
                int b = (i + 1) % face.size() * Face.UV_SIZE;
                twice += (double) uvs[a] * uvs[b + 1] - (double) uvs[b] * uvs[a + 1];
            }
            surface += mesh.area(face).length();
            image += Math.abs(twice) / 2;
        }
        return surface > 0 && image > 0 ? (float) Math.sqrt(image / surface) : 1.0f;
    }

    static float[] projectedUvs(PolygonMesh mesh, Face face, float scale) {
        Vector3f normal = mesh.area(face);
        float x = Math.abs(normal.x());
        float y = Math.abs(normal.y());
        float z = Math.abs(normal.z());
        float[] uvs = new float[face.size() * Face.UV_SIZE];
        for (int i = 0; i < face.size(); i++) {
            Vector3f p = mesh.corner(face, i);
            float right;
            float up;
            if (z >= x && z >= y) { // front or back
                right = Math.signum(normal.z()) * p.x();
                up = p.y();
            } else if (x >= y) { // a side
                right = -Math.signum(normal.x()) * p.z();
                up = p.y();
            } else { // top or bottom
                right = p.x();
                up = -Math.signum(normal.y()) * p.z();
            }
            int at = i * Face.UV_SIZE;
            uvs[at] = 0.5f + right * scale;
            uvs[at + 1] = 0.5f - up * scale;
            uvs[at + 2] = uvs[at];
            uvs[at + 3] = uvs[at + 1];
        }
        return uvs;
    }

    private static boolean sameUvs(float[] uvs, int a, int b) {
        for (int i = 0; i < Face.UV_SIZE; i++) {
            if (uvs[a * Face.UV_SIZE + i] != uvs[b * Face.UV_SIZE + i]) {
                return false;
            }
        }
        return true;
    }

    // ---- To polygons ------------------------------------------------------------------------

    /** Every triangle becomes a face. Vertices at the same place become one; where their normals differ is an edge. */
    static PolygonMesh toPolygons(MeshData mesh) {
        float[] positions = mesh.positions();
        float[] uvs0 = mesh.texCoords0();
        float[] uvs1 = mesh.texCoords1();
        int[] indices = mesh.indices();

        Map<Vector3f, Integer> places = new HashMap<>();
        List<Vector3f> vertices = new ArrayList<>(); // of the polygons
        int[] numbers = new int[mesh.vertexCount()]; // which of these each vertex becomes, plus 1; 0 if not known yet
        List<Face> faces = new ArrayList<>();
        int[] corners = new int[indices.length]; // the vertices of the triangles that become faces
        int[] triangle = new int[3];
        for (int t = 0; t + 2 < indices.length; t += 3) {
            for (int i = 0; i < 3; i++) {
                int index = indices[t + i];
                if (numbers[index] == 0) {
                    Vector3f p = get(positions, index);
                    Vector3f place = new Vector3f(p.x() + 0.0f, p.y() + 0.0f, p.z() + 0.0f); // makes a -0 a 0
                    Integer known = places.putIfAbsent(place, vertices.size());
                    if (known == null) {
                        vertices.add(place);
                    }
                    numbers[index] = known == null ? vertices.size() : known + 1;
                }
                triangle[i] = numbers[index] - 1;
            }
            if (triangle[0] == triangle[1] || triangle[1] == triangle[2] || triangle[2] == triangle[0]) {
                continue; // it has no area
            }
            System.arraycopy(indices, t, corners, faces.size() * 3, 3);
            float[] uvs = new float[3 * Face.UV_SIZE];
            for (int i = 0; i < 3; i++) {
                System.arraycopy(uvs0, indices[t + i] * 2, uvs, i * Face.UV_SIZE, 2);
                System.arraycopy(uvs1, indices[t + i] * 2, uvs, i * Face.UV_SIZE + 2, 2);
            }
            faces.add(new Face(triangle.clone(), uvs, new boolean[3]));
        }
        PolygonMesh polygons = MeshOperations.withoutUnusedVertices(vertices, faces);
        findSharpEdges(polygons, corners, mesh.normals());
        return polygons;
    }

    /**
     * Fills {@link Face#sharp} of new triangles.
     *
     * @param corners for each of their corners, the number of its normal
     */
    private static void findSharpEdges(PolygonMesh mesh, int[] corners, float[] normals) {
        int[] firstAt = new int[mesh.edges().size()]; // the corner where the first face at an edge has it, plus 1
        for (int f = 0; f < mesh.faces().size(); f++) {
            for (int i = 0; i < 3; i++) {
                int edge = mesh.edgeAt(f, i);
                if (firstAt[edge] == 0) {
                    firstAt[edge] = f * 3 + i + 1;
                    continue;
                }
                int other = firstAt[edge] - 1;
                // The neighbour runs the other way along the edge.
                mesh.faces().get(f).sharp()[i] = !sameNormal(normals, corners[f * 3 + i], corners[next(other)])
                        || !sameNormal(normals, corners[next(f * 3 + i)], corners[other]);
            }
        }
    }

    /** The next corner of the same triangle. */
    private static int next(int corner) {
        return corner % 3 == 2 ? corner - 2 : corner + 1;
    }

    private static boolean sameNormal(float[] normals, int a, int b) {
        return a == b || get(normals, a).normalize().dot(get(normals, b).normalize()) > SAME_NORMAL;
    }

    private static Vector3f get(float[] data, int index) {
        return new Vector3f(data[index * 3], data[index * 3 + 1], data[index * 3 + 2]);
    }

    private static void put(float[] data, int index, Vector3f value) {
        data[index * 3] = value.x();
        data[index * 3 + 1] = value.y();
        data[index * 3 + 2] = value.z();
    }
}
