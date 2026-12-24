package com.simplerender.asset.polygon;

import com.simplerender.asset.polygon.MeshSelection.Kind;
import com.simplerender.math.Vector3f;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Cuts new lines of edges across a row of four-sided faces: from an edge to the opposite one and on, both ways,
 * until the row closes, reaches an open border or meets a face that does not have four corners.
 */
public final class LoopCut {
    /** The furthest the cuts slide, so that no edge vanishes. */
    private static final float MAX_SLIDE = 0.99f;

    /** A face of the row and the corner where the edge starts through which the row enters it. */
    record Step(int face, int corner) {
    }

    /**
     * @param steps the faces that are cut
     * @param edges the edges that are cut, each with the end that is on the same side for all of them
     */
    record Row(List<Step> steps, Map<Integer, Integer> edges) {
    }

    private final PolygonMesh mesh;
    private final Row row;
    private int lastCuts;
    private Edited<PolygonMesh> last;

    private LoopCut(PolygonMesh mesh, Row row) {
        this.mesh = mesh;
        this.row = row;
    }

    /** Nothing if there is no four-sided face at the edge. */
    public static Optional<LoopCut> of(PolygonMesh mesh, int edge) {
        Row row = row(mesh, edge);
        return row.steps.isEmpty() ? Optional.empty() : Optional.of(new LoopCut(mesh, row));
    }

    /** The row through an edge. Slides towards the {@code b} end of that edge are positive. */
    static Row row(PolygonMesh mesh, int edge) {
        EdgeUses uses = new EdgeUses(mesh);
        List<Step> steps = new ArrayList<>();
        Map<Integer, Integer> edges = new LinkedHashMap<>();
        edges.put(edge, mesh.edges().get(edge).a());
        Set<Integer> visited = new HashSet<>();
        if (uses.count(edge) <= 2) {
            for (EdgeUses.Use start : uses.get(edge)) {
                EdgeUses.Use use = start;
                int current = edge;
                while (use != null && mesh.faces().get(use.face()).size() == 4 && visited.add(use.face())) {
                    Face face = mesh.faces().get(use.face());
                    int i = use.corner();
                    steps.add(new Step(use.face(), i));
                    int next = mesh.edgeAt(use.face(), (i + 2) % 4);
                    boolean along = edges.get(current) == face.vertices()[i];
                    int from = face.vertices()[(i + (along ? 3 : 2)) % 4];
                    if (edges.putIfAbsent(next, from) != null) {
                        break; // closed
                    }
                    List<EdgeUses.Use> there = uses.get(next);
                    int entered = use.face();
                    use = there.size() == 2 ? there.get(there.get(0).face() == entered ? 1 : 0) : null;
                    current = next;
                }
            }
        }
        return new Row(steps, edges);
    }

    /**
     * The mesh with {@code cuts} new lines of edges, which are selected.
     *
     * @param slide shifts them towards one end of the crossed edges or the other, from -1 to 1
     */
    public Edited<PolygonMesh> at(int cuts, float slide) {
        float shift = Math.clamp(slide, -MAX_SLIDE, MAX_SLIDE);
        float[] places = new float[cuts];
        for (int i = 0; i < cuts; i++) {
            places[i] = (i + 1 + shift) / (cuts + 1);
        }
        List<Vector3f> vertices = new ArrayList<>(mesh.vertices());
        EdgeSplits splits = new EdgeSplits(mesh, vertices);
        row.edges.forEach((edge, from) -> splits.split(edge, from, places));

        List<Face> faces = new ArrayList<>();
        for (int f = 0; f < mesh.faces().size(); f++) {
            faces.add(splits.expanded(f));
        }
        Set<Edge> added = new HashSet<>();
        for (Step step : row.steps) {
            List<Face> strips = strips(splits, step, cuts, places, added);
            faces.set(step.face, strips.getFirst());
            faces.addAll(strips.subList(1, strips.size()));
        }
        if (last != null && lastCuts == cuts) { // the same edges in other places
            last = new Edited<>(last.shape().with(vertices, faces), last.selection());
            return last;
        }
        PolygonMesh result = new PolygonMesh(vertices, faces);
        Set<Integer> selected = new HashSet<>();
        for (int e = 0; e < result.edges().size(); e++) {
            if (added.contains(result.edges().get(e))) {
                selected.add(e);
            }
        }
        lastCuts = cuts;
        last = new Edited<>(result, new MeshSelection(Kind.EDGE, selected));
        return last;
    }

    /** The pieces of one face of the row. */
    private List<Face> strips(EdgeSplits splits, Step step, int cuts, float[] places, Set<Edge> added) {
        Face face = mesh.faces().get(step.face);
        // The corners a, b, c, d: the row enters between a and b and leaves between c and d.
        int a = step.corner;
        int b = (a + 1) % 4;
        int c = (a + 2) % 4;
        int d = (a + 3) % 4;
        boolean flat = face.isFlat();
        boolean[] sharp = face.sharp();
        List<Face> strips = new ArrayList<>();
        for (int k = 0; k <= cuts; k++) {
            FaceBuilder strip = new FaceBuilder(face);
            // Along a to b, then along c to d.
            if (k == 0) {
                strip.corner(face.vertices()[a], a, sharp[a]);
            } else {
                strip.between(splits.vertex(step.face, a, k - 1), a, b, along(step.face, a, places, k - 1),
                        sharp[a]);
            }
            if (k == cuts) {
                strip.corner(face.vertices()[b], b, sharp[b]);
                splits.addTo(strip, step.face, b);
                strip.corner(face.vertices()[c], c, sharp[c]);
            } else {
                int first = splits.vertex(step.face, a, k);
                int second = splits.vertex(step.face, c, cuts - 1 - k);
                added.add(Edge.between(first, second));
                strip.between(first, a, b, along(step.face, a, places, k), flat);
                strip.between(second, c, d, along(step.face, c, places, cuts - 1 - k), sharp[c]);
            }
            if (k == 0) {
                strip.corner(face.vertices()[d], d, sharp[d]);
                splits.addTo(strip, step.face, d);
            } else {
                strip.between(splits.vertex(step.face, c, cuts - k), c, d,
                        along(step.face, c, places, cuts - k), flat);
            }
            strips.add(strip.build());
        }
        return strips;
    }

    /** How far the {@code i}-th new vertex of an edge is from the corner where the face starts it. */
    private float along(int face, int corner, float[] places, int i) {
        boolean same = row.edges.get(mesh.edgeAt(face, corner)) == mesh.faces().get(face).vertices()[corner];
        return same ? places[i] : 1.0f - places[places.length - 1 - i];
    }
}
