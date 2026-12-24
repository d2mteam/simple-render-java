package com.simplerender.asset.polygon;

import com.simplerender.asset.polygon.MeshSelection.Kind;
import com.simplerender.math.Vector3f;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The changes that can be made to a mesh in Edit Mode, except moving its vertices and {@link Inset}. Each one
 * returns the new mesh with what is selected afterwards, or nothing if it cannot be done with this selection.
 */
public final class MeshOperations {
    /** Neighbouring walls look like one round wall if the angle between them is less than this, 40 degrees. */
    private static final float ROUND_COSINE = 0.766f;

    private MeshOperations() {
    }

    // ---- Extrude ----------------------------------------------------------------------------

    /**
     * Pulls the selected faces out of the mesh: they get vertices of their own, and walls connect them with where
     * they were. Without a whole face, it does the same with the selected edges. Everything is still in the same
     * place afterwards; what is selected then has to be moved.
     */
    public static Optional<Edited<PolygonMesh>> extrude(PolygonMesh mesh, MeshSelection selection) {
        Set<Integer> faces = selection.faces(mesh);
        if (!faces.isEmpty()) {
            return Optional.of(extrudeFaces(mesh, new Region(mesh, faces), selection.kind()));
        }
        Set<Integer> edges = selection.edges(mesh);
        return edges.isEmpty() ? Optional.empty() : Optional.of(extrudeEdges(mesh, edges, selection.kind()));
    }

    private static Edited<PolygonMesh> extrudeFaces(PolygonMesh mesh, Region region, Kind kind) {
        MeshSelection pulled = new MeshSelection(Kind.FACE, region.faces);
        if (region.borders.isEmpty()) {
            return new Edited<>(mesh, pulled.to(kind, mesh)); // all of a closed shape: there is nothing to leave behind
        }
        // A sheet that is not part of anything stays where it is, turned around: together they enclose a solid.
        boolean sheet = !region.hasNeighbours;
        List<Vector3f> vertices = new ArrayList<>(mesh.vertices());
        Map<Integer, Integer> copies =
                copyVertices(vertices, sheet ? pulled.vertices(mesh) : region.borderVertices());
        List<Face> faces = new ArrayList<>(mesh.faces());
        for (int f : region.faces) {
            Face face = mesh.faces().get(f);
            faces.set(f, face.withVertices(vertex -> copies.getOrDefault(vertex, vertex)));
            if (sheet) {
                faces.add(face.reversed());
            }
        }
        for (Region.Border border : region.borders) {
            boolean[] sharp = {
                true, isCorner(mesh, region, border.to()), true, isCorner(mesh, region, border.from())
            };
            faces.add(new Face(new int[] { border.from(), border.to(), copies.get(border.to()),
                    copies.get(border.from()) }, null, sharp));
        }
        PolygonMesh result = new PolygonMesh(vertices, faces);
        return new Edited<>(result, pulled.to(kind, result));
    }

    /** Whether the line around a region turns so much at a vertex that the walls there meet at a sharp edge. */
    private static boolean isCorner(PolygonMesh mesh, Region region, int vertex) {
        Region.Border before = region.arriving.get(vertex);
        Region.Border after = region.leaving.get(vertex);
        return before == null || after == null
                || Region.direction(mesh, before).dot(Region.direction(mesh, after)) < ROUND_COSINE;
    }

    private static Edited<PolygonMesh> extrudeEdges(PolygonMesh mesh, Set<Integer> edges, Kind kind) {
        List<Vector3f> vertices = new ArrayList<>(mesh.vertices());
        Map<Integer, Integer> copies =
                copyVertices(vertices, new MeshSelection(Kind.EDGE, edges).vertices(mesh));
        List<Face> faces = new ArrayList<>(mesh.faces());
        Set<Integer> done = new HashSet<>();
        for (int f = 0; f < mesh.faces().size(); f++) {
            Face face = mesh.faces().get(f);
            for (int i = 0; i < face.size(); i++) {
                if (edges.contains(mesh.edgeAt(f, i)) && done.add(mesh.edgeAt(f, i))) {
                    int from = face.vertices()[i];
                    int to = face.vertexAfter(i);
                    // The other way along the edge, so that it looks to the same side as its neighbour.
                    faces.add(Face.flat(to, from, copies.get(from), copies.get(to)));
                }
            }
        }
        PolygonMesh result = new PolygonMesh(vertices, faces);
        MeshSelection pulled = new MeshSelection(Kind.VERTEX, new HashSet<>(copies.values()));
        return new Edited<>(result, pulled.to(kind, result));
    }

    /** Adds a second vertex at the place of each one. Returns the numbers of the new ones by those of the old ones. */
    static Map<Integer, Integer> copyVertices(List<Vector3f> vertices, Set<Integer> wanted) {
        Map<Integer, Integer> copies = new LinkedHashMap<>();
        for (int vertex : wanted) {
            copies.put(vertex, vertices.size());
            vertices.add(vertices.get(vertex));
        }
        return copies;
    }

    // ---- Delete -----------------------------------------------------------------------------

    /** Takes away the selected faces, or those at the selected vertices or edges. */
    public static Edited<PolygonMesh> delete(PolygonMesh mesh, MeshSelection selection) {
        List<Face> rest = new ArrayList<>();
        for (int f = 0; f < mesh.faces().size(); f++) {
            if (!touches(mesh, f, selection)) {
                rest.add(mesh.faces().get(f));
            }
        }
        return new Edited<>(withoutUnusedVertices(mesh.vertices(), rest), MeshSelection.none(selection.kind()));
    }

    private static boolean touches(PolygonMesh mesh, int f, MeshSelection selection) {
        if (selection.kind() == Kind.FACE) {
            return selection.elements().contains(f);
        }
        Face face = mesh.faces().get(f);
        for (int i = 0; i < face.size(); i++) {
            int element = selection.kind() == Kind.VERTEX ? face.vertices()[i] : mesh.edgeAt(f, i);
            if (selection.elements().contains(element)) {
                return true;
            }
        }
        return false;
    }

    static PolygonMesh withoutUnusedVertices(List<Vector3f> vertices, List<Face> faces) {
        int[] numbers = new int[vertices.size()];
        Arrays.fill(numbers, -1);
        for (Face face : faces) {
            for (int vertex : face.vertices()) {
                numbers[vertex] = 0;
            }
        }
        List<Vector3f> used = new ArrayList<>();
        for (int vertex = 0; vertex < numbers.length; vertex++) {
            if (numbers[vertex] == 0) {
                numbers[vertex] = used.size();
                used.add(vertices.get(vertex));
            }
        }
        if (used.size() == vertices.size()) {
            return new PolygonMesh(vertices, faces);
        }
        return new PolygonMesh(used, faces.stream().map(face -> face.withVertices(v -> numbers[v])).toList());
    }

    // ---- Fill -------------------------------------------------------------------------------

    /** Makes one new face: between the selected vertices or edges, or in place of the selected faces. */
    public static Optional<Edited<PolygonMesh>> fill(PolygonMesh mesh, MeshSelection selection) {
        return selection.kind() == Kind.FACE ? merge(mesh, selection.elements()) : connect(mesh, selection);
    }

    /** The faces have to be connected and must not have a hole. */
    private static Optional<Edited<PolygonMesh>> merge(PolygonMesh mesh, Set<Integer> merged) {
        Optional<List<Region.Border>> loop = merged.size() < 2 ? Optional.empty() : new Region(mesh, merged).loop();
        if (loop.isEmpty()) {
            return Optional.empty();
        }
        int size = loop.get().size();
        int[] corners = new int[size];
        float[] uvs = new float[size * Face.UV_SIZE];
        boolean[] sharp = new boolean[size];
        for (int i = 0; i < size; i++) {
            Region.Border border = loop.get().get(i);
            Face face = mesh.faces().get(border.face());
            corners[i] = border.from();
            sharp[i] = face.sharp()[border.corner()];
            if (face.uvs() == null) {
                uvs = null;
            } else if (uvs != null) {
                System.arraycopy(face.uvs(), border.corner() * Face.UV_SIZE, uvs, i * Face.UV_SIZE, Face.UV_SIZE);
            }
        }
        List<Face> faces = new ArrayList<>();
        for (int f = 0; f < mesh.faces().size(); f++) {
            if (!merged.contains(f)) {
                faces.add(mesh.faces().get(f));
            }
        }
        faces.add(new Face(corners, uvs, sharp));
        return Optional.of(new Edited<>(withoutUnusedVertices(mesh.vertices(), faces),
                new MeshSelection(Kind.FACE, Set.of(faces.size() - 1))));
    }

    private static Optional<Edited<PolygonMesh>> connect(PolygonMesh mesh, MeshSelection selection) {
        Set<Integer> corners = selection.vertices(mesh);
        if (corners.size() < 3 || mesh.faces().stream().anyMatch(face -> hasExactly(face, corners))) {
            return Optional.empty();
        }
        int[] order = aroundHole(mesh, selection).orElseGet(() -> aroundCenter(mesh, corners));
        List<Face> faces = new ArrayList<>(mesh.faces());
        faces.add(Face.flat(order));
        PolygonMesh result = new PolygonMesh(mesh.vertices(), faces);
        MeshSelection added = new MeshSelection(Kind.FACE, Set.of(faces.size() - 1));
        return Optional.of(new Edited<>(result, added.to(selection.kind(), result)));
    }

    private static boolean hasExactly(Face face, Set<Integer> corners) {
        return face.size() == corners.size() && Arrays.stream(face.vertices()).allMatch(corners::contains);
    }

    /** The selected vertices in order around a hole, if the selected edges with only one face enclose one. */
    private static Optional<int[]> aroundHole(PolygonMesh mesh, MeshSelection selection) {
        Set<Integer> edges = selection.edges(mesh);
        int[] uses = new int[mesh.edges().size()];
        Map<Integer, Integer> next = new HashMap<>(); // against the direction of the faces around the hole
        for (int pass = 0; pass < 2; pass++) {
            for (int f = 0; f < mesh.faces().size(); f++) {
                Face face = mesh.faces().get(f);
                for (int i = 0; i < face.size(); i++) {
                    int edge = mesh.edgeAt(f, i);
                    if (pass == 0) {
                        uses[edge]++;
                    } else if (uses[edge] == 1 && edges.contains(edge)) {
                        next.put(face.vertexAfter(i), face.vertices()[i]);
                    }
                }
            }
        }
        int size = selection.vertices(mesh).size();
        if (next.size() != size) {
            return Optional.empty();
        }
        int[] order = new int[size];
        int start = next.keySet().iterator().next();
        int vertex = start;
        for (int i = 0; i < size; i++) {
            order[i] = vertex;
            Integer following = next.get(vertex);
            if (following == null || (following == start) != (i == size - 1)) {
                return Optional.empty(); // not one closed line
            }
            vertex = following;
        }
        return Optional.of(order);
    }

    /** The vertices ordered by their angle around their centre: right for any shape without notches. */
    private static int[] aroundCenter(PolygonMesh mesh, Set<Integer> corners) {
        List<Vector3f> places = corners.stream().map(mesh.vertices()::get).toList();
        Vector3f center = average(places);
        // Two directions from the centre that span the face: the longest, and the one most across it.
        Vector3f right = places.stream().map(place -> place.subtract(center))
                .max(Comparator.comparingDouble(Vector3f::length)).orElseThrow().normalize();
        Vector3f normal = places.stream().map(place -> right.cross(place.subtract(center)))
                .max(Comparator.comparingDouble(Vector3f::length)).orElseThrow().normalize();
        Vector3f up = normal.cross(right);
        int[] order = corners.stream().sorted(Comparator.comparingDouble(vertex -> {
            Vector3f offset = mesh.vertices().get(vertex).subtract(center);
            return Math.atan2(offset.dot(up), offset.dot(right));
        })).mapToInt(Integer::intValue).toArray();

        // It has to look to the same side as its neighbours, or without any, away from the middle of the mesh.
        int agreeing = 0;
        for (Face face : mesh.faces()) {
            for (int i = 0; i < face.size(); i++) {
                agreeing += runsAlong(order, face.vertexAfter(i), face.vertices()[i]) ? 1 : 0;
                agreeing -= runsAlong(order, face.vertices()[i], face.vertexAfter(i)) ? 1 : 0;
            }
        }
        boolean outwards = normal.dot(center.subtract(average(mesh.vertices()))) >= 0.0f;
        return agreeing > 0 || agreeing == 0 && outwards ? order : Face.flat(order).reversed().vertices();
    }

    private static boolean runsAlong(int[] order, int from, int to) {
        for (int i = 0; i < order.length; i++) {
            if (order[i] == from && order[(i + 1) % order.length] == to) {
                return true;
            }
        }
        return false;
    }

    /** The middle of some points. */
    public static Vector3f average(List<Vector3f> places) {
        Vector3f sum = Vector3f.ZERO;
        for (Vector3f place : places) {
            sum = sum.add(place);
        }
        return places.isEmpty() ? sum : sum.scale(1.0f / places.size());
    }

    // ---- Shading ----------------------------------------------------------------------------

    /** Rounds off the edges between faces in the shading, or gives each of the faces its own flat shading again. */
    public static PolygonMesh shade(PolygonMesh mesh, Set<Integer> faces, boolean smooth) {
        List<Face> shaded = new ArrayList<>(mesh.faces());
        for (int f : faces) {
            shaded.set(f, shaded.get(f).withSmooth(smooth));
        }
        return new PolygonMesh(mesh.vertices(), shaded);
    }
}
