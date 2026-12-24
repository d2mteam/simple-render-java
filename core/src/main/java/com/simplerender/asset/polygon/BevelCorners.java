package com.simplerender.asset.polygon;

import com.simplerender.asset.polygon.MeshSelection.Kind;
import com.simplerender.math.Vector3f;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;

/**
 * The part of a {@link Bevel} that does not depend on the width or the number of segments: where the corners of the
 * faces go, which strips there are, and what stays open around the old vertices.
 */
final class BevelCorners {
    /** Where two edges of a face meet at a narrow tip, the new vertex would fly far away; this limits it. */
    private static final float MIN_TIP = 0.2f;
    /**
     * A corner does not slide along an edge that goes off from the bevelled one at less than 11 degrees, or away
     * from the face: it moves straight into the face instead.
     */
    private static final float MIN_SLIDE_SINE = 0.2f;
    /** Faces whose normals are closer than this, 0.8 degrees, count as one plane. */
    static final float SAME_PLANE = 0.9999f;

    /**
     * A vertex of the result.
     *
     * @param base   the old vertex it comes from
     * @param offset where it is from there, for a width of 1
     * @param inner  whether it is the corner of a face between two bevelled edges
     */
    record Point(int base, Vector3f offset, boolean inner) {
    }

    /** What is left of an old face, as numbers of points. */
    record Draft(int face, int[] points, boolean[] sharp) {
    }

    /**
     * The strip that replaces an edge. Face {@code f} runs from {@code a1} to {@code a2} along it, face {@code g}
     * from {@code b2} to {@code b1}; the edge went from vertex 1 to vertex 2.
     */
    record Strip(int f, int g, int v1, int v2, int a1, int a2, int b1, int b2) {
    }

    /**
     * What is open around an old vertex: the points around it, and a face there for the UVs.
     *
     * @param flat  whether all faces at the vertex are flat
     * @param level whether they are also in one plane
     */
    record Hole(int vertex, int face, boolean flat, boolean level, List<Integer> points) {
    }

    final List<Point> points = new ArrayList<>(); // the vertices of the mesh, then the new ones
    final List<Draft> drafts = new ArrayList<>();
    final List<Strip> strips = new ArrayList<>();
    final List<Hole> holes = new ArrayList<>();
    private final PolygonMesh mesh;
    private final Map<Integer, Draft> draftsByFace = new HashMap<>();

    /** @param edges those to bevel; some may not be possible, see {@link Bevel#of} */
    BevelCorners(PolygonMesh mesh, Set<Integer> edges) {
        this.mesh = mesh;
        for (int v = 0; v < mesh.vertices().size(); v++) {
            points.add(new Point(v, Vector3f.ZERO, false));
        }
        build(edges);
    }

    // ---- What does not depend on the number of segments --------------------------------------

    private void build(Set<Integer> selected) {
        EdgeUses uses = new EdgeUses(mesh);
        Map<Integer, List<EdgeUses.Use>> corners = cornersAt(new MeshSelection(Kind.EDGE, selected).vertices(mesh));
        Set<Integer> bevelled = new HashSet<>();
        Map<Integer, List<EdgeUses.Use>> fans = new HashMap<>();
        for (int edge : selected.stream().sorted().toList()) {
            List<EdgeUses.Use> two = uses.get(edge);
            Edge ends = mesh.edges().get(edge);
            if (two.size() != 2 || start(two.get(0)) == start(two.get(1))
                    || mesh.vertices().get(ends.a()).equals(mesh.vertices().get(ends.b()))) {
                continue;
            }
            List<EdgeUses.Use> first = fans.computeIfAbsent(ends.a(), v -> fan(corners.get(v)));
            List<EdgeUses.Use> second = fans.computeIfAbsent(ends.b(), v -> fan(corners.get(v)));
            if (!first.isEmpty() && !second.isEmpty()) {
                bevelled.add(edge);
            }
        }

        Set<Integer> affected = new HashSet<>();
        for (int edge : bevelled) {
            affected.add(mesh.edges().get(edge).a());
            affected.add(mesh.edges().get(edge).b());
        }
        List<Integer> vertices = affected.stream().sorted().toList();
        Map<Integer, Integer> inner = new HashMap<>(); // the point of a corner, by its number among all corners
        Map<Long, Integer> slid = new HashMap<>();     // the point on a spoke, by vertex and edge
        int[] first = mesh.corners().first();
        Map<Long, List<Vector3f>> wishes = new HashMap<>();
        for (int v : vertices) {
            for (EdgeUses.Use corner : fans.get(v)) {
                corner(v, corner, bevelled, inner, wishes, first);
            }
        }
        wishes.keySet().stream().sorted().forEach(key -> {
            slid.put(key, points.size());
            points.add(new Point((int) (key >>> 32), MeshOperations.average(wishes.get(key)), false));
        });
        SortedSet<Integer> faces = new TreeSet<>();
        affected.forEach(v -> corners.get(v).forEach(corner -> faces.add(corner.face())));
        draftFaces(faces, affected, bevelled, inner, slid, first);
        for (int edge : bevelled.stream().sorted().toList()) {
            EdgeUses.Use f = uses.get(edge).get(0);
            EdgeUses.Use g = uses.get(edge).get(1);
            int v1 = start(f);
            int v2 = start(g);
            strips.add(new Strip(f.face(), g.face(), v1, v2,
                    pointAt(f.face(), f.corner(), bevelled, inner, slid, first),
                    pointAt(f.face(), f.corner() + 1, bevelled, inner, slid, first),
                    pointAt(g.face(), g.corner() + 1, bevelled, inner, slid, first),
                    pointAt(g.face(), g.corner(), bevelled, inner, slid, first)));
        }
        findHoles(vertices, fans);
    }

    /** For each of some vertices, the corners of the faces there. */
    private Map<Integer, List<EdgeUses.Use>> cornersAt(Set<Integer> vertices) {
        Map<Integer, List<EdgeUses.Use>> corners = new HashMap<>();
        for (int f = 0; f < mesh.faces().size(); f++) {
            for (int i = 0; i < mesh.faces().get(f).size(); i++) {
                int vertex = mesh.faces().get(f).vertices()[i];
                if (vertices.contains(vertex)) {
                    corners.computeIfAbsent(vertex, v -> new ArrayList<>(4)).add(new EdgeUses.Use(f, i));
                }
            }
        }
        return corners;
    }

    private int start(EdgeUses.Use use) {
        return mesh.faces().get(use.face()).vertices()[use.corner()];
    }

    /**
     * The corners at a vertex in order, each face sharing an edge with the one before; nothing if they are not one
     * such fan. For a fan that is not closed, the first and last face are at the border.
     */
    private List<EdgeUses.Use> fan(List<EdgeUses.Use> corners) {
        Map<Integer, EdgeUses.Use> leaving = new HashMap<>();
        Set<Integer> arriving = new HashSet<>();
        Set<Integer> faces = new HashSet<>();
        for (EdgeUses.Use corner : corners) {
            if (leaving.put(out(corner), corner) != null || !arriving.add(in(corner))
                    || !faces.add(corner.face())) {
                return List.of();
            }
        }
        EdgeUses.Use start = corners.stream().filter(c -> !arriving.contains(out(c))).findFirst()
                .orElse(corners.getFirst());
        List<EdgeUses.Use> fan = new ArrayList<>();
        for (EdgeUses.Use at = start; at != null && fan.size() < corners.size(); at = leaving.get(in(at))) {
            fan.add(at);
            if (leaving.get(in(at)) == start) {
                break;
            }
        }
        return fan.size() == corners.size() ? fan : List.of();
    }

    /** The edge that starts at a corner. */
    private int out(EdgeUses.Use corner) {
        return mesh.edgeAt(corner.face(), corner.corner());
    }

    /** The edge that ends at a corner. */
    private int in(EdgeUses.Use corner) {
        int size = mesh.faces().get(corner.face()).size();
        return mesh.edgeAt(corner.face(), (corner.corner() + size - 1) % size);
    }

    private void corner(int v, EdgeUses.Use corner, Set<Integer> bevelled, Map<Integer, Integer> inner,
            Map<Long, List<Vector3f>> wishes, int[] first) {
        boolean outgoing = bevelled.contains(out(corner));
        boolean incoming = bevelled.contains(in(corner));
        if (!outgoing && !incoming) {
            return;
        }
        Face face = mesh.faces().get(corner.face());
        int n = face.size();
        Vector3f place = mesh.vertices().get(v);
        Vector3f toNext = mesh.corner(face, (corner.corner() + 1) % n).subtract(place).normalize();
        Vector3f toBefore = mesh.corner(face, (corner.corner() + n - 1) % n).subtract(place).normalize();
        Vector3f normal = mesh.area(face).normalize();
        // Into the face from each of the two edges.
        Vector3f fromOut = normal.cross(toNext).normalize();
        Vector3f fromIn = toBefore.cross(normal).normalize();
        if (outgoing && incoming) {
            float tip = Math.max(1.0f + fromOut.dot(fromIn), MIN_TIP);
            inner.put(first[corner.face()] + corner.corner(), points.size());
            points.add(new Point(v, fromOut.add(fromIn).scale(1.0f / tip), true));
        } else {
            Vector3f across = outgoing ? fromOut : fromIn;
            Vector3f other = outgoing ? toBefore : toNext;
            float sine = other.dot(across);
            wishes.computeIfAbsent(spoke(v, outgoing ? in(corner) : out(corner)), key -> new ArrayList<>(2))
                    .add(sine > MIN_SLIDE_SINE ? other.scale(1.0f / sine) : across);
        }
    }

    private static long spoke(int vertex, int edge) {
        return (long) vertex << 32 | edge;
    }

    /** The point of a corner that a bevelled edge touches. */
    private int pointAt(int f, int corner, Set<Integer> bevelled, Map<Integer, Integer> inner,
            Map<Long, Integer> slid, int[] first) {
        Face face = mesh.faces().get(f);
        int i = corner % face.size();
        Integer own = inner.get(first[f] + i);
        if (own != null) {
            return own;
        }
        EdgeUses.Use use = new EdgeUses.Use(f, i);
        return slid.get(spoke(face.vertices()[i], bevelled.contains(out(use)) ? in(use) : out(use)));
    }

    /** @param faces all those that have an affected vertex */
    private void draftFaces(SortedSet<Integer> faces, Set<Integer> affected, Set<Integer> bevelled,
            Map<Integer, Integer> inner, Map<Long, Integer> slid, int[] first) {
        for (int f : faces) {
            Face face = mesh.faces().get(f);
            List<Integer> corners = new ArrayList<>();
            List<Boolean> sharp = new ArrayList<>();
            boolean flat = face.isFlat();
            for (int i = 0; i < face.size(); i++) {
                int v = face.vertices()[i];
                EdgeUses.Use use = new EdgeUses.Use(f, i);
                int out = out(use);
                int in = in(use);
                boolean outgoing = bevelled.contains(out);
                if (!affected.contains(v)) {
                    add(corners, sharp, v, face.sharp()[i]);
                } else if (outgoing || bevelled.contains(in)) {
                    add(corners, sharp, pointAt(f, i, bevelled, inner, slid, first),
                            outgoing ? flat : face.sharp()[i]);
                } else {
                    Integer before = slid.get(spoke(v, in));
                    Integer after = slid.get(spoke(v, out));
                    boolean keep = before == null || after == null;
                    if (before != null) {
                        add(corners, sharp, before, keep ? face.sharp()[(i + face.size() - 1) % face.size()] : flat);
                    }
                    if (keep) {
                        add(corners, sharp, v, face.sharp()[i]);
                    }
                    if (after != null) {
                        add(corners, sharp, after, face.sharp()[i]);
                    }
                }
            }
            boolean[] flags = new boolean[sharp.size()];
            for (int i = 0; i < flags.length; i++) {
                flags[i] = sharp.get(i);
            }
            Draft draft = new Draft(f, corners.stream().mapToInt(Integer::intValue).toArray(), flags);
            drafts.add(draft);
            draftsByFace.put(f, draft);
        }
    }

    static void add(List<Integer> corners, List<Boolean> sharp, int point, boolean edge) {
        corners.add(point);
        sharp.add(edge);
    }

    private void findHoles(List<Integer> vertices, Map<Integer, List<EdgeUses.Use>> fans) {
        Set<Edge> directed = new HashSet<>(); // here an Edge goes from a to b
        for (Draft draft : drafts) {
            addEdges(directed, draft.points);
        }
        for (Strip strip : strips) {
            addEdges(directed, new int[] { strip.a2, strip.a1, strip.b1, strip.b2 });
        }
        Map<Integer, List<Edge>> open = new HashMap<>(); // by the old vertex
        for (Edge way : directed) {
            int base = points.get(way.a()).base;
            if (way.a() != way.b() && base == points.get(way.b()).base
                    && !directed.contains(new Edge(way.b(), way.a()))) {
                open.computeIfAbsent(base, v -> new ArrayList<>()).add(way);
            }
        }
        for (int v : vertices) {
            List<Edge> ways = open.get(v);
            if (ways == null) {
                continue;
            }
            List<EdgeUses.Use> fan = fans.get(v);
            Set<Integer> border = borderNeighbours(v, fan);
            // A hole runs against the faces around it. What was the border of a sheet stays open.
            Map<Integer, List<Integer>> next = new HashMap<>();
            ways.stream().sorted((x, y) -> x.a() != y.a() ? x.a() - y.a() : x.b() - y.b())
                    .filter(way -> !(way.a() == v && border.contains(way.b())
                            || way.b() == v && border.contains(way.a())))
                    .forEach(way -> next.computeIfAbsent(way.b(), p -> new ArrayList<>(1)).add(way.a()));
            trace(v, fan, next);
        }
    }

    private static void addEdges(Set<Edge> directed, int[] corners) {
        for (int i = 0; i < corners.length; i++) {
            directed.add(new Edge(corners[i], corners[(i + 1) % corners.length]));
        }
    }

    /** The points on the edges at a vertex that have only one face. */
    private Set<Integer> borderNeighbours(int v, List<EdgeUses.Use> fan) {
        Set<Integer> found = new HashSet<>();
        int first = out(fan.getFirst());
        int last = in(fan.getLast());
        if (first == last) {
            return found;
        }
        for (EdgeUses.Use corner : fan) {
            Draft draft = draftsByFace.get(corner.face());
            for (int i = 0; i < draft.points.length; i++) {
                int point = draft.points[i];
                if (points.get(point).base == v && point != v
                        && (onEdge(v, point, first) || onEdge(v, point, last))) {
                    found.add(point);
                }
            }
        }
        return found;
    }

    private boolean onEdge(int v, int point, int edge) {
        Edge ends = mesh.edges().get(edge);
        Vector3f way = mesh.vertices().get(ends.a() == v ? ends.b() : ends.a()).subtract(mesh.vertices().get(v));
        Vector3f offset = points.get(point).offset;
        return offset.dot(way) > 0 && offset.cross(way).length() <= 1e-4f * offset.length() * way.length();
    }

    /** Splits the open edges into lines that visit no point twice; each becomes a hole. */
    private void trace(int vertex, List<EdgeUses.Use> fan, Map<Integer, List<Integer>> next) {
        int face = fan.getFirst().face();
        boolean flat = fan.stream().allMatch(corner -> mesh.faces().get(corner.face()).isFlat());
        Vector3f normal = mesh.area(mesh.faces().get(face)).normalize();
        boolean level = flat && fan.stream().allMatch(corner ->
                mesh.area(mesh.faces().get(corner.face())).normalize().dot(normal) > SAME_PLANE);
        while (!next.isEmpty()) {
            Set<Integer> reached = new HashSet<>();
            next.values().forEach(reached::addAll);
            int start = next.keySet().stream().filter(p -> !reached.contains(p)).min(Integer::compare)
                    .orElseGet(() -> next.keySet().stream().min(Integer::compare).orElseThrow());
            List<Integer> path = new ArrayList<>(List.of(start));
            for (Integer at = start; next.containsKey(at);) {
                List<Integer> ways = next.get(at);
                Integer to = ways.removeLast();
                if (ways.isEmpty()) {
                    next.remove(at);
                }
                int seen = path.indexOf(to);
                if (seen < 0) {
                    path.add(to);
                } else {
                    List<Integer> loop = path.subList(seen, path.size());
                    if (loop.size() >= 3) {
                        holes.add(new Hole(vertex, face, flat, level, List.copyOf(loop)));
                    }
                    path.subList(seen + 1, path.size()).clear();
                }
                at = to;
            }
            if (path.size() >= 3) { // open: the line across it becomes the new border
                holes.add(new Hole(vertex, face, flat, level, List.copyOf(path)));
            }
        }
    }
}
