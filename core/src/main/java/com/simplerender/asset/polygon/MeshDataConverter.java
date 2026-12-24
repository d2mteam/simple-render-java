package com.simplerender.asset.polygon;

import com.simplerender.asset.MeshData;
import com.simplerender.asset.Shape;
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

    /** @param shape what the triangles remember */
    static MeshData toTriangles(PolygonMesh mesh, Shape shape) {
        List<Face> faces = mesh.faces();
        int[] first = new int[faces.size() + 1]; // the corners of all faces are counted through
        for (int f = 0; f < faces.size(); f++) {
            first[f + 1] = first[f] + faces.get(f).size();
        }
        int cornerCount = first[faces.size()];
        int[] smooth = smoothCorners(mesh, first);
        float[] normalSums = normalSums(mesh, first, smooth);
        float scale = imageScale(mesh);

        float[] positions = new float[cornerCount * 3];
        float[] normals = new float[cornerCount * 3];
        float[] uvs0 = new float[cornerCount * 2];
        float[] uvs1 = new float[cornerCount * 2];
        int[] vertexAt = new int[cornerCount];
        int[] newest = new int[cornerCount];   // for corners with one normal: the last vertex made for them, or -1
        int[] previous = new int[cornerCount]; // the vertex with the same normal that was made before
        Arrays.fill(newest, -1);
        int count = 0;
        for (int f = 0; f < faces.size(); f++) {
            Face face = faces.get(f);
            float[] uvs = face.uvs() != null ? face.uvs() : projectedUvs(mesh, face, scale);
            for (int i = 0; i < face.size(); i++) {
                int same = find(smooth, first[f] + i);
                int vertex = newest[same];
                while (vertex >= 0 && !hasUvs(vertex, uvs0, uvs1, uvs, i * Face.UV_SIZE)) {
                    vertex = previous[vertex];
                }
                if (vertex < 0) {
                    vertex = count++;
                    put(positions, vertex, mesh.corner(face, i));
                    put(normals, vertex, get(normalSums, same).normalize());
                    System.arraycopy(uvs, i * Face.UV_SIZE, uvs0, vertex * 2, 2);
                    System.arraycopy(uvs, i * Face.UV_SIZE + 2, uvs1, vertex * 2, 2);
                    previous[vertex] = newest[same];
                    newest[same] = vertex;
                }
                vertexAt[first[f] + i] = vertex;
            }
        }
        PolygonMesh.Triangles triangles = mesh.triangles();
        int[] indices = new int[triangles.corners().length];
        for (int i = 0; i < indices.length; i++) {
            indices[i] = vertexAt[first[triangles.faces()[i / 3]] + triangles.corners()[i]];
        }
        return new MeshData(Arrays.copyOf(positions, count * 3), Arrays.copyOf(normals, count * 3), null, null,
                Arrays.copyOf(uvs0, count * 2), Arrays.copyOf(uvs1, count * 2), indices, shape);
    }

    /** Joins corners that share a normal: those on both sides of every edge that is not sharp. */
    private static int[] smoothCorners(PolygonMesh mesh, int[] first) {
        List<Face> faces = mesh.faces();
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
        return parent;
    }

    /** The normals of the faces at joined corners, added up; faces count more the wider their corner is. */
    private static float[] normalSums(PolygonMesh mesh, int[] first, int[] smooth) {
        float[] sums = new float[smooth.length * 3];
        for (int f = 0; f < mesh.faces().size(); f++) {
            Face face = mesh.faces().get(f);
            Vector3f normal = mesh.area(face).normalize();
            for (int i = 0; i < face.size(); i++) {
                Vector3f corner = mesh.corner(face, i);
                Vector3f before = mesh.corner(face, (i + face.size() - 1) % face.size()).subtract(corner);
                Vector3f after = mesh.corner(face, (i + 1) % face.size()).subtract(corner);
                float angle = (float) Math.atan2(before.cross(after).length(), before.dot(after));
                int same = find(smooth, first[f] + i);
                put(sums, same, get(sums, same).add(normal.scale(angle)));
            }
        }
        return sums;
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
    private static float imageScale(PolygonMesh mesh) {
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

    private static float[] projectedUvs(PolygonMesh mesh, Face face, float scale) {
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

    private static boolean hasUvs(int vertex, float[] uvs0, float[] uvs1, float[] wanted, int at) {
        return uvs0[vertex * 2] == wanted[at] && uvs0[vertex * 2 + 1] == wanted[at + 1]
                && uvs1[vertex * 2] == wanted[at + 2] && uvs1[vertex * 2 + 1] == wanted[at + 3];
    }

    // ---- To polygons ------------------------------------------------------------------------

    /** Every triangle becomes a face. Vertices at the same place become one; where their normals differ is an edge. */
    static PolygonMesh toPolygons(MeshData mesh) {
        float[] positions = mesh.positions();
        float[] normals = mesh.normals();
        float[] uvs0 = mesh.texCoords0();
        float[] uvs1 = mesh.texCoords1();
        int[] indices = mesh.indices();

        Map<Vector3f, Integer> numbers = new HashMap<>();
        List<Vector3f> vertices = new ArrayList<>();
        List<Face> faces = new ArrayList<>();
        Map<Edge, int[]> firstAt = new HashMap<>(); // where the first triangle at an edge starts and ends on it
        int[] triangle = new int[3];
        for (int t = 0; t + 2 < indices.length; t += 3) {
            for (int i = 0; i < 3; i++) {
                int index = indices[t + i];
                Vector3f p = get(positions, index);
                Vector3f place = new Vector3f(p.x() + 0.0f, p.y() + 0.0f, p.z() + 0.0f); // makes a -0 a 0
                Integer number = numbers.putIfAbsent(place, vertices.size());
                if (number == null) {
                    number = vertices.size();
                    vertices.add(place);
                }
                triangle[i] = number;
            }
            if (triangle[0] == triangle[1] || triangle[1] == triangle[2] || triangle[2] == triangle[0]) {
                continue; // it has no area
            }
            float[] uvs = new float[3 * Face.UV_SIZE];
            boolean[] sharp = new boolean[3];
            for (int i = 0; i < 3; i++) {
                int from = indices[t + i];
                int to = indices[t + (i + 1) % 3];
                System.arraycopy(uvs0, from * 2, uvs, i * Face.UV_SIZE, 2);
                System.arraycopy(uvs1, from * 2, uvs, i * Face.UV_SIZE + 2, 2);
                int[] other = firstAt.putIfAbsent(Edge.between(triangle[i], triangle[(i + 1) % 3]),
                        new int[] { from, to });
                // The neighbour runs the other way along the edge.
                sharp[i] = other != null && !(sameNormal(normals, from, other[1]) && sameNormal(normals, to, other[0]));
            }
            faces.add(new Face(triangle.clone(), uvs, sharp));
        }
        return MeshOperations.withoutUnusedVertices(vertices, faces);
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
