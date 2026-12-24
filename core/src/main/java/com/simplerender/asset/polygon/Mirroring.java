package com.simplerender.asset.polygon;

import com.simplerender.math.Vector3f;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Reflects polygons at a plane through the origin, square to one axis: 0 for X, 1 for Y, 2 for Z. */
final class Mirroring {
    /** Vertices closer to the plane than this part of the size of the mesh are on it. */
    private static final float TOLERANCE = 1e-4f;

    /** A corner of a face that is being cut. {@code side}: -1, 0 (on the plane) or 1. */
    private record Corner(int vertex, int side, float[] uvs, boolean sharp) {
    }

    private Mirroring() {
    }

    /**
     * The polygons and their reflection, joined along the plane. Faces that lie in the plane would be inside of the
     * result and are left out, unless there is nothing else.
     */
    static PolygonMesh mirrored(PolygonMesh mesh, int axis) {
        float tolerance = tolerance(mesh);
        List<Vector3f> vertices = new ArrayList<>(mesh.vertices());
        int[] twins = new int[vertices.size()];
        for (int v = 0; v < twins.length; v++) {
            Vector3f vertex = vertices.get(v);
            if (Math.abs(get(vertex, axis)) <= tolerance) {
                vertices.set(v, with(vertex, axis, 0.0f));
                twins[v] = v;
            } else {
                twins[v] = vertices.size();
                vertices.add(with(vertex, axis, -get(vertex, axis)));
            }
        }
        List<Face> faces = new ArrayList<>(mesh.faces().size() * 2);
        for (Face face : mesh.faces()) {
            if (Arrays.stream(face.vertices()).anyMatch(v -> twins[v] != v)) {
                faces.add(face);
            }
        }
        if (faces.isEmpty()) {
            return mesh;
        }
        int half = faces.size();
        for (int f = 0; f < half; f++) {
            faces.add(faces.get(f).withVertices(v -> twins[v]).reversed());
        }
        return MeshOperations.withoutUnusedVertices(vertices, faces);
    }

    /** New places for the vertices of a mirrored mesh: none leaves the plane, and none crosses it. */
    static List<Vector3f> clipped(PolygonMesh before, List<Vector3f> moved, int axis) {
        float tolerance = tolerance(before);
        List<Vector3f> vertices = new ArrayList<>(moved);
        for (int v = 0; v < vertices.size(); v++) {
            float old = get(before.vertices().get(v), axis);
            if (Math.abs(old) <= tolerance || get(vertices.get(v), axis) * Math.signum(old) <= tolerance) {
                vertices.set(v, with(vertices.get(v), axis, 0.0f));
            }
        }
        return vertices;
    }

    /**
     * What lies on the positive side of the plane, if the polygons lie on both sides; otherwise all of them. Faces
     * that cross the plane are cut there, and a concave one may come apart into several.
     */
    static PolygonMesh positiveHalf(PolygonMesh mesh, int axis) {
        float tolerance = tolerance(mesh);
        List<Vector3f> vertices = new ArrayList<>(mesh.vertices());
        int[] sides = new int[vertices.size()];
        for (int v = 0; v < sides.length; v++) {
            float place = get(vertices.get(v), axis);
            sides[v] = Math.abs(place) <= tolerance ? 0 : place > 0 ? 1 : -1;
        }
        if (Arrays.stream(sides).allMatch(side -> side >= 0) || Arrays.stream(sides).allMatch(side -> side <= 0)) {
            return mesh;
        }
        for (int v = 0; v < sides.length; v++) {
            if (sides[v] == 0) {
                vertices.set(v, with(vertices.get(v), axis, 0.0f));
            }
        }
        Map<Integer, Integer> cuts = new HashMap<>(); // the new vertex on an edge, by the number of the edge
        List<Face> faces = new ArrayList<>();
        for (int f = 0; f < mesh.faces().size(); f++) {
            Face face = mesh.faces().get(f);
            boolean above = Arrays.stream(face.vertices()).anyMatch(v -> sides[v] > 0);
            boolean below = Arrays.stream(face.vertices()).anyMatch(v -> sides[v] < 0);
            if (!below) {
                faces.add(face);
            } else if (above) {
                cut(mesh, f, axis, sides, vertices, cuts, faces);
            }
        }
        return MeshOperations.withoutUnusedVertices(vertices, faces);
    }

    private static void cut(PolygonMesh mesh, int f, int axis, int[] sides, List<Vector3f> vertices,
            Map<Integer, Integer> cuts, List<Face> into) {
        Face face = mesh.faces().get(f);
        // The corners, with one more where an edge crosses the plane.
        List<Corner> ring = new ArrayList<>();
        for (int i = 0; i < face.size(); i++) {
            int a = face.vertices()[i];
            int b = face.vertexAfter(i);
            ring.add(new Corner(a, sides[a], uvs(face, i), face.sharp()[i]));
            if (sides[a] * sides[b] < 0) {
                Vector3f from = vertices.get(Math.min(a, b)); // the same for both faces at the edge
                Vector3f to = vertices.get(Math.max(a, b));
                float way = get(from, axis) / (get(from, axis) - get(to, axis));
                int vertex = cuts.computeIfAbsent(mesh.edgeAt(f, i), edge -> {
                    vertices.add(with(from.add(to.subtract(from).scale(way)), axis, 0.0f));
                    return vertices.size() - 1;
                });
                float[] uvs = null;
                if (face.uvs() != null) {
                    float wayOfFace = a < b ? way : 1.0f - way;
                    uvs = uvs(face, i);
                    float[] next = uvs(face, (i + 1) % face.size());
                    for (int k = 0; k < uvs.length; k++) {
                        uvs[k] += (next[k] - uvs[k]) * wayOfFace;
                    }
                }
                ring.add(new Corner(vertex, 0, uvs, face.sharp()[i]));
            }
        }
        // The parts of the ring between the corners below the plane. Each starts and ends on the plane.
        int below = 0;
        while (ring.get(below).side >= 0) {
            below++;
        }
        List<List<Corner>> chains = new ArrayList<>();
        List<Corner> chain = new ArrayList<>();
        for (int i = 1; i <= ring.size(); i++) {
            Corner corner = ring.get((below + i) % ring.size());
            if (corner.side >= 0) {
                chain.add(corner);
            } else if (!chain.isEmpty()) {
                if (chain.stream().anyMatch(c -> c.side > 0)) {
                    chains.add(chain);
                }
                chain = new ArrayList<>();
            }
        }
        // Along the cut, with the face on the left, the end of one part is followed by the start of the next.
        Vector3f direction = with(Vector3f.ZERO, axis, 1.0f).cross(mesh.area(face));
        Comparator<List<Corner>> byStart = Comparator.comparingDouble(
                c -> vertices.get(c.getFirst().vertex).dot(direction));
        List<List<Corner>> open = new ArrayList<>(chains);
        open.sort(byStart);
        while (!open.isEmpty()) {
            List<Corner> first = open.removeFirst();
            List<Corner> loop = new ArrayList<>(first);
            while (true) {
                double end = vertices.get(loop.getLast().vertex).dot(direction);
                List<Corner> next = null;
                for (List<Corner> candidate : chains) {
                    if (vertices.get(candidate.getFirst().vertex).dot(direction) >= end
                            && (candidate == first || open.contains(candidate))
                            && (next == null || byStart.compare(candidate, next) < 0)) {
                        next = candidate;
                    }
                }
                Corner last = loop.removeLast();
                // The edge along the cut; it will be shared with the reflection of this face.
                loop.add(new Corner(last.vertex, last.side, last.uvs, face.isFlat()));
                if (next == null || next == first) {
                    break;
                }
                open.remove(next);
                loop.addAll(next);
            }
            into.add(face(loop));
        }
    }

    private static Face face(List<Corner> corners) {
        int[] vertices = new int[corners.size()];
        boolean[] sharp = new boolean[vertices.length];
        float[] uvs = corners.getFirst().uvs == null ? null : new float[vertices.length * Face.UV_SIZE];
        for (int i = 0; i < vertices.length; i++) {
            Corner corner = corners.get(i);
            vertices[i] = corner.vertex;
            sharp[i] = corner.sharp;
            if (uvs != null) {
                System.arraycopy(corner.uvs, 0, uvs, i * Face.UV_SIZE, Face.UV_SIZE);
            }
        }
        return new Face(vertices, uvs, sharp);
    }

    private static float[] uvs(Face face, int corner) {
        return face.uvs() == null ? null
                : Arrays.copyOfRange(face.uvs(), corner * Face.UV_SIZE, (corner + 1) * Face.UV_SIZE);
    }

    private static float tolerance(PolygonMesh mesh) {
        float[] low = new float[3];
        float[] high = new float[3];
        Arrays.fill(low, Float.POSITIVE_INFINITY);
        Arrays.fill(high, Float.NEGATIVE_INFINITY);
        for (Vector3f vertex : mesh.vertices()) {
            for (int axis = 0; axis < 3; axis++) {
                low[axis] = Math.min(low[axis], get(vertex, axis));
                high[axis] = Math.max(high[axis], get(vertex, axis));
            }
        }
        return TOLERANCE * Math.max(0.0f, Math.max(high[0] - low[0], Math.max(high[1] - low[1], high[2] - low[2])));
    }

    private static float get(Vector3f v, int axis) {
        return axis == 0 ? v.x() : axis == 1 ? v.y() : v.z();
    }

    private static Vector3f with(Vector3f v, int axis, float value) {
        return new Vector3f(axis == 0 ? value : v.x(), axis == 1 ? value : v.y(), axis == 2 ? value : v.z());
    }
}
