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
 * The changes that can be made to a mesh in Edit Mode, except moving its vertices, {@link Inset},
 * {@link LoopCut} and {@link Bevel}. Each one returns the new mesh with what is selected afterwards, or nothing if
 * it cannot be done with this selection.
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

    // ---- Subdivide, merge, duplicate --------------------------------------------------------

    /**
     * Cuts every selected face into four-sided ones around a new vertex in its middle. Neighbours share the vertices
     * in the middle of the edges; a face that is not selected gets them as extra corners.
     */
    public static Optional<Edited<PolygonMesh>> subdivide(PolygonMesh mesh, MeshSelection selection) {
        Set<Integer> selected = selection.faces(mesh);
        if (selected.isEmpty()) {
            return Optional.empty();
        }
        List<Vector3f> vertices = new ArrayList<>(mesh.vertices());
        EdgeSplits splits = new EdgeSplits(mesh, vertices);
        for (int edge : new MeshSelection(Kind.FACE, selected).edges(mesh)) {
            splits.split(edge, mesh.edges().get(edge).a(), new float[] { 0.5f });
        }
        List<Face> faces = new ArrayList<>();
        for (int f = 0; f < mesh.faces().size(); f++) {
            faces.add(splits.expanded(f));
        }
        Set<Integer> pieces = new HashSet<>();
        for (int f : selected) {
            Face face = mesh.faces().get(f);
            int n = face.size();
            int middle = vertices.size();
            vertices.add(average(Arrays.stream(face.vertices()).mapToObj(mesh.vertices()::get).toList()));
            float[] middleUvs = averageUvs(face);
            for (int i = 0; i < n; i++) {
                int before = (i + n - 1) % n;
                Face piece = new FaceBuilder(face)
                        .corner(face.vertices()[i], i, face.sharp()[i])
                        .between(splits.vertex(f, i, 0), i, (i + 1) % n, 0.5f, face.isFlat())
                        .corner(middle, i, face.isFlat())
                        .between(splits.vertex(f, before, 0), before, i, 0.5f, face.sharp()[before])
                        .build();
                if (middleUvs != null) {
                    System.arraycopy(middleUvs, 0, piece.uvs(), 2 * Face.UV_SIZE, Face.UV_SIZE);
                }
                pieces.add(i == 0 ? f : faces.size());
                if (i == 0) {
                    faces.set(f, piece);
                } else {
                    faces.add(piece);
                }
            }
        }
        PolygonMesh result = new PolygonMesh(vertices, faces);
        return Optional.of(new Edited<>(result, new MeshSelection(Kind.FACE, pieces).to(selection.kind(), result)));
    }

    private static float[] averageUvs(Face face) {
        if (face.uvs() == null) {
            return null;
        }
        float[] average = new float[Face.UV_SIZE];
        for (int i = 0; i < face.uvs().length; i++) {
            average[i % Face.UV_SIZE] += face.uvs()[i] / face.size();
        }
        return average;
    }

    /**
     * Makes one vertex of the selected ones, in their middle. Faces that have fewer than three corners then are
     * gone. The new vertex is selected.
     */
    public static Optional<Edited<PolygonMesh>> mergeVertices(PolygonMesh mesh, MeshSelection selection) {
        Set<Integer> merged = selection.vertices(mesh);
        if (merged.size() < 2) {
            return Optional.empty();
        }
        int kept = merged.iterator().next();
        List<Vector3f> vertices = new ArrayList<>(mesh.vertices());
        vertices.set(kept, average(merged.stream().map(mesh.vertices()::get).toList()));
        List<Face> faces = new ArrayList<>();
        for (Face face : mesh.faces()) {
            if (Arrays.stream(face.vertices()).noneMatch(merged::contains)) {
                faces.add(face);
                continue;
            }
            Face moved = face.withVertices(vertex -> merged.contains(vertex) ? kept : vertex);
            List<Integer> corners = new ArrayList<>();
            for (int i = 0; i < face.size(); i++) {
                corners.add(i);
            }
            addLoops(faces, moved, corners);
        }
        if (faces.isEmpty()) {
            return Optional.empty();
        }
        PolygonMesh result = withoutUnusedVertices(vertices, faces);
        int number = result.vertices().indexOf(vertices.get(kept));
        return Optional.of(new Edited<>(result,
                new MeshSelection(Kind.VERTEX, number < 0 ? Set.of() : Set.of(number))));
    }

    /** Adds what is left of a face that may visit a vertex more than once: each loop with an area of its own. */
    private static void addLoops(List<Face> faces, Face face, List<Integer> corners) {
        for (int i = 0; i < corners.size(); i++) {
            for (int j = i + 1; j < corners.size(); j++) {
                if (face.vertices()[corners.get(i)] == face.vertices()[corners.get(j)]) {
                    List<Integer> outside = new ArrayList<>(corners.subList(0, i));
                    outside.addAll(corners.subList(j, corners.size()));
                    addLoops(faces, face, new ArrayList<>(corners.subList(i, j)));
                    addLoops(faces, face, outside);
                    return;
                }
            }
        }
        if (corners.size() >= 3) {
            FaceBuilder builder = new FaceBuilder(face);
            corners.forEach(i -> builder.corner(face.vertices()[i], i, face.sharp()[i]));
            faces.add(builder.build());
        }
    }

    /** Copies the selected faces as a loose part. The copy is selected, to be moved away from the original. */
    public static Optional<Edited<PolygonMesh>> duplicate(PolygonMesh mesh, MeshSelection selection) {
        Set<Integer> selected = selection.faces(mesh);
        if (selected.isEmpty()) {
            return Optional.empty();
        }
        List<Vector3f> vertices = new ArrayList<>(mesh.vertices());
        Map<Integer, Integer> copies =
                copyVertices(vertices, new MeshSelection(Kind.FACE, selected).vertices(mesh));
        List<Face> faces = new ArrayList<>(mesh.faces());
        Set<Integer> added = new HashSet<>();
        for (int f : selected.stream().sorted().toList()) {
            added.add(faces.size());
            faces.add(mesh.faces().get(f).withVertices(copies::get));
        }
        PolygonMesh result = new PolygonMesh(vertices, faces);
        return Optional.of(new Edited<>(result, new MeshSelection(Kind.FACE, added).to(selection.kind(), result)));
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
