package com.simplerender.asset.polygon;

import com.simplerender.asset.polygon.BevelCorners.Draft;
import com.simplerender.asset.polygon.BevelCorners.Hole;
import com.simplerender.asset.polygon.BevelCorners.Point;
import com.simplerender.asset.polygon.BevelCorners.Strip;
import com.simplerender.asset.polygon.MeshSelection.Kind;
import com.simplerender.math.Vector3f;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Cuts off edges of a mesh: each one becomes a strip of faces, flat or rounded, of any width.
 *
 * <p>It works corner by corner. A corner between two bevelled edges moves into its face; a corner with one of them
 * slides along the other edge, and the face on the other side of that edge gets the same vertex. Then the strips
 * connect the corners on both sides of the edges, and what is still open around an old vertex gets faces.
 *
 * <p>Every new vertex is an old one plus an offset times the width, so the faces are worked out once for a number
 * of segments, and {@link #at} only moves the vertices.
 */
public final class Bevel {
    /** Strips that meet at an angle of more than 40 degrees keep a sharp line between them on flat faces. */
    private static final float ROUND_COSINE = 0.766f;

    /** A face of the result for one number of segments. UVs are {@code uvs + width * uvWays}. */
    private record Piece(int[] points, float[] uvs, float[] uvWays, boolean[] sharp) {
    }

    /** The result for one number of segments, without the width. */
    private record Template(List<Point> points, int[] used, List<Face> kept, List<Piece> pieces, Set<Integer> added) {
    }

    private final PolygonMesh mesh;
    private final Kind kind;
    private final BevelCorners corners;
    private final Map<Integer, Vector3f[]> gradients = new HashMap<>();
    private int segments;
    private Template template;
    private Edited<PolygonMesh> last; // made from the template

    private Bevel(PolygonMesh mesh, Kind kind, Set<Integer> edges) {
        this.mesh = mesh;
        this.kind = kind;
        this.corners = new BevelCorners(mesh, edges);
    }

    /**
     * For the selected edges, or those of the selected faces. Only edges between two faces that look to the same side
     * can be bevelled, and only at vertices with one fan of faces around them; nothing if there is none of those.
     */
    public static Optional<Bevel> of(PolygonMesh mesh, MeshSelection selection) {
        Bevel bevel = new Bevel(mesh, selection.kind(), selection.edges(mesh));
        return bevel.corners.strips.isEmpty() ? Optional.empty() : Optional.of(bevel);
    }

    // ---- The width --------------------------------------------------------------------------

    /** The width at which the first edge between two old vertices gets so short that it vanishes. */
    public float maxWidth() {
        float max = Float.POSITIVE_INFINITY;
        for (Draft draft : corners.drafts) {
            for (int i = 0; i < draft.points().length; i++) {
                Point from = corners.points.get(draft.points()[i]);
                Point to = corners.points.get(draft.points()[(i + 1) % draft.points().length]);
                if (from.base() != to.base()) {
                    Vector3f way = mesh.vertices().get(to.base()).subtract(mesh.vertices().get(from.base()));
                    float loss = from.offset().subtract(to.offset()).dot(way.normalize());
                    if (loss > 0.0f) {
                        max = Math.min(max, way.length() / loss);
                    }
                }
            }
        }
        return max;
    }

    /**
     * The mesh with strips of this width; the new faces are selected.
     *
     * @param segments how many faces a strip has across; more than one rounds it
     */
    public Edited<PolygonMesh> at(float width, int segments) {
        if (template == null || this.segments != segments) {
            template = template(segments);
            this.segments = segments;
            last = null;
        }
        List<Vector3f> vertices = new ArrayList<>(template.used.length);
        for (int point : template.used) {
            Point p = template.points.get(point);
            vertices.add(mesh.vertices().get(p.base()).add(p.offset().scale(width)));
        }
        List<Face> faces = new ArrayList<>(template.kept);
        for (Piece piece : template.pieces) {
            float[] uvs = null;
            if (piece.uvs != null) {
                uvs = new float[piece.uvs.length];
                for (int i = 0; i < uvs.length; i++) {
                    uvs[i] = piece.uvs[i] + width * piece.uvWays[i];
                }
            }
            faces.add(new Face(piece.points, uvs, piece.sharp));
        }
        if (last == null) {
            PolygonMesh result = new PolygonMesh(vertices, faces);
            last = new Edited<>(result, new MeshSelection(Kind.FACE, template.added).to(kind, result));
        } else { // the same edges in other places
            last = new Edited<>(last.shape().with(vertices, faces), last.selection());
        }
        return last;
    }

    // ---- The faces for a number of segments -------------------------------------------------

    /** What goes along the lines between two points at the ends of strips and around holes. */
    private static final class Lines {
        /** By the two points, the smaller first: all points from there to the other one, both included. */
        private final Map<Edge, int[]> all = new HashMap<>();

        /** The points between two, and those between these, in order. */
        List<Integer> between(int from, int to) {
            List<Integer> found = new ArrayList<>();
            int[] line = from == to ? null : get(from, to);
            for (int k = 0; line != null && line.length > 2 && k + 1 < line.length; k++) {
                if (k > 0) {
                    found.add(line[k]);
                }
                found.addAll(between(line[k], line[k + 1]));
            }
            return found;
        }

        /** From one point to the other; {@code null} if nothing is between them. */
        int[] get(int from, int to) {
            int[] line = all.get(Edge.between(from, to));
            return line == null || line[0] == from ? line : reversed(line);
        }

        void put(int[] line) {
            boolean forwards = line[0] < line[line.length - 1];
            all.put(Edge.between(line[0], line[line.length - 1]), forwards ? line : reversed(line));
        }

        private static int[] reversed(int[] line) {
            int[] turned = new int[line.length];
            for (int i = 0; i < line.length; i++) {
                turned[i] = line[line.length - 1 - i];
            }
            return turned;
        }
    }

    private Template template(int segments) {
        List<Point> all = new ArrayList<>(corners.points);
        Lines lines = new Lines();
        Map<Edge, List<Vector3f>> ends = new HashMap<>(); // the ways along the old edges of the strips at a line
        for (Strip strip : corners.strips) {
            Vector3f along = mesh.vertices().get(strip.v2()).subtract(mesh.vertices().get(strip.v1())).normalize();
            arc(all, lines, ends, strip.a1(), strip.b1(), along, segments);
            arc(all, lines, ends, strip.a2(), strip.b2(), along.scale(-1), segments);
        }

        List<Piece> pieces = new ArrayList<>();
        Set<Integer> strung = new HashSet<>(); // the numbers of the new ones among the pieces
        List<Hole> caps = new ArrayList<>();
        for (Hole hole : corners.holes) {
            List<Integer> ring = hole.points();
            int arcs = 0;
            for (int i = 0; i < ring.size(); i++) {
                arcs += ends.containsKey(Edge.between(ring.get(i), ring.get((i + 1) % ring.size()))) ? 1 : 0;
            }
            if (flatten(all, lines, ring, segments)) {
                continue;
            }
            if (segments == 1 || arcs < 2) {
                caps.add(hole);
            } else {
                patch(all, lines, hole, segments, pieces);
            }
        }
        for (int i = 0; i < pieces.size(); i++) {
            strung.add(i);
        }
        for (Hole hole : caps) {
            int[] ring = expanded(lines, hole.points().stream().mapToInt(Integer::intValue).toArray());
            boolean[] sharp = new boolean[ring.length];
            Arrays.fill(sharp, hole.flat());
            addPiece(pieces, strung, all, hole.face(), ring, sharp);
        }
        for (Strip strip : corners.strips) {
            strip(all, lines, ends, strip, segments, pieces, strung);
        }
        for (Draft draft : corners.drafts) {
            List<Integer> corners = new ArrayList<>();
            List<Boolean> sharp = new ArrayList<>();
            for (int i = 0; i < draft.points().length; i++) {
                int from = draft.points()[i];
                int to = draft.points()[(i + 1) % draft.points().length];
                BevelCorners.add(corners, sharp, from, draft.sharp()[i]);
                for (int point : lines.between(from, to)) {
                    BevelCorners.add(corners, sharp, point, draft.sharp()[i]);
                }
            }
            boolean[] flags = new boolean[sharp.size()];
            for (int i = 0; i < flags.length; i++) {
                flags[i] = sharp.get(i);
            }
            addPiece(pieces, null, all, draft.face(), corners.stream().mapToInt(Integer::intValue).toArray(), flags);
        }
        return finish(all, pieces, strung);
    }

    /** The points across a strip at one of its ends, if they are not there from another strip. */
    private void arc(List<Point> all, Lines lines, Map<Edge, List<Vector3f>> ends, int a, int b, Vector3f along,
            int segments) {
        if (a == b) {
            return;
        }
        ends.computeIfAbsent(Edge.between(a, b), key -> new ArrayList<>(2)).add(along);
        if (lines.get(a, b) != null) {
            return;
        }
        Point start = all.get(a);
        Point end = all.get(b);
        // The arc leans on the old edge. Between two faces that both moved their corner in, that is the place
        // on the edge next to them; otherwise it is the old vertex, which also keeps it in the plane of a face
        // that ends the edge.
        Vector3f control = start.inner() && end.inner()
                ? along.scale(start.offset().add(end.offset()).scale(0.5f).dot(along)) : Vector3f.ZERO;
        Vector3f toStart = start.offset().subtract(control);
        Vector3f toEnd = end.offset().subtract(control);
        double angle = Math.atan2(toStart.cross(toEnd).length(), toStart.dot(toEnd));
        float weight = toStart.length() < 1e-6f || toEnd.length() < 1e-6f ? 1.0f : (float) Math.sin(angle / 2);
        int[] line = new int[segments + 1];
        line[0] = a;
        line[segments] = b;
        for (int k = 1; k < segments; k++) {
            float t = k / (float) segments;
            float first = (1 - t) * (1 - t);
            float middle = 2 * t * (1 - t) * weight;
            float last = t * t;
            Vector3f offset = start.offset().scale(first).add(control.scale(middle)).add(end.offset().scale(last))
                    .scale(1.0f / (first + middle + last));
            if (offset.length() < 1e-5f) {
                line[k] = start.base(); // the old vertex itself, on a flat part of the mesh
            } else {
                line[k] = all.size();
                all.add(new Point(start.base(), offset, false));
            }
        }
        lines.put(line);
    }

    /** For a hole without an area, all of its points on one line: no face is needed. */
    private boolean flatten(List<Point> all, Lines lines, List<Integer> ring, int segments) {
        List<Integer> around = new ArrayList<>();
        for (int i = 0; i < ring.size(); i++) {
            around.add(ring.get(i));
            around.addAll(lines.between(ring.get(i), ring.get((i + 1) % ring.size())));
        }
        Vector3f start = all.get(around.getFirst()).offset();
        Vector3f far = start;
        for (int point : around) {
            Vector3f offset = all.get(point).offset();
            far = offset.subtract(start).length() > far.subtract(start).length() ? offset : far;
        }
        Vector3f way = far.subtract(start).normalize();
        for (int point : around) {
            if (all.get(point).offset().subtract(start).cross(way).length() > 1e-4f) {
                return false;
            }
        }
        // Every face then gets the points that are on its edges.
        for (int i = 0; i < ring.size(); i++) {
            int from = ring.get(i);
            int to = ring.get((i + 1) % ring.size());
            int[] line = lines.get(from, to);
            int[] path = line != null ? line : new int[] { from, to };
            for (int k = 0; k + 1 < path.length; k++) {
                insert(all, lines, path[k], path[k + 1], around);
            }
        }
        return true;
    }

    /** Puts those of some points that are between two others on the line from the one to the other. */
    private static void insert(List<Point> all, Lines lines, int from, int to, List<Integer> candidates) {
        Vector3f a = all.get(from).offset();
        Vector3f ab = all.get(to).offset().subtract(a);
        List<Integer> line = new ArrayList<>();
        for (int point : candidates) {
            float at = all.get(point).offset().subtract(a).dot(ab) / ab.dot(ab);
            if (at > 1e-4f && at < 1 - 1e-4f && !line.contains(point)) {
                line.add(point);
            }
        }
        if (!line.isEmpty()) {
            line.sort((x, y) -> Float.compare(all.get(x).offset().subtract(a).dot(ab),
                    all.get(y).offset().subtract(a).dot(ab)));
            line.addFirst(from);
            line.add(to);
            lines.put(line.stream().mapToInt(Integer::intValue).toArray());
        }
    }

    private void patch(List<Point> all, Lines lines, Hole hole, int segments, List<Piece> pieces) {
        List<int[]> sides = new ArrayList<>();
        for (int i = 0; i < hole.points().size(); i++) {
            int from = hole.points().get(i);
            int to = hole.points().get((i + 1) % hole.points().size());
            int[] side = lines.get(from, to);
            if (side == null) { // straight: the face beside it gets the same points
                side = new int[segments + 1];
                side[0] = from;
                side[segments] = to;
                Vector3f a = all.get(from).offset();
                Vector3f b = all.get(to).offset();
                for (int k = 1; k < segments; k++) {
                    side[k] = all.size();
                    all.add(new Point(hole.vertex(), a.add(b.subtract(a).scale(k / (float) segments)), false));
                }
                lines.put(side);
            }
            sides.add(side);
        }
        List<Vector3f> boundary = new ArrayList<>();
        for (int[] side : sides) {
            for (int k = 0; k < segments; k++) {
                boundary.add(all.get(side[k]).offset());
            }
        }
        BevelPatch.Patch patch = BevelPatch.of(sides, boundary, all.size());
        patch.added().forEach(offset -> all.add(new Point(hole.vertex(), offset, false)));
        for (int[] face : patch.faces()) {
            boolean[] sharp = new boolean[face.length];
            Arrays.fill(sharp, hole.level());
            addPiece(pieces, null, all, hole.face(), face, sharp);
        }
    }

    private void strip(List<Point> all, Lines lines, Map<Edge, List<Vector3f>> ends, Strip strip, int segments,
            List<Piece> pieces, Set<Integer> strung) {
        Face f = mesh.faces().get(strip.f());
        Face g = mesh.faces().get(strip.g());
        boolean flat = f.isFlat() && g.isFlat();
        // Between two flat faces in one plane, nothing is round; smooth shading there would only bend their light.
        boolean level = flat && mesh.area(f).normalize().dot(mesh.area(g).normalize()) > BevelCorners.SAME_PLANE;
        boolean crease = segments == 1 && wasSharp(strip);
        boolean sharpStart = flat && (segments == 1 || isCorner(ends, strip.a1(), strip.b1()));
        boolean sharpEnd = flat && (segments == 1 || isCorner(ends, strip.a2(), strip.b2()));
        int[] start = row(lines, strip.a1(), strip.b1(), segments);
        int[] end = row(lines, strip.a2(), strip.b2(), segments);
        for (int k = 0; k < segments; k++) {
            int[] corners = { end[k], start[k], start[k + 1], end[k + 1] };
            boolean[] sharp = { crease && k == 0 || segments == 1 && flat || level, sharpStart || level,
                crease && k == segments - 1 || segments == 1 && flat || level, sharpEnd || level };
            // The points that a hole without an area has put between those of the ends.
            List<Integer> with = new ArrayList<>();
            List<Boolean> flags = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                int from = corners[i];
                int to = corners[(i + 1) % 4];
                BevelCorners.add(with, flags, from, sharp[i]);
                for (int point : i == 1 || i == 3 ? lines.between(from, to) : List.<Integer>of()) {
                    BevelCorners.add(with, flags, point, sharp[i]);
                }
            }
            boolean[] edges = new boolean[flags.size()];
            for (int i = 0; i < edges.length; i++) {
                edges[i] = flags.get(i);
            }
            // Each half of the strip goes on with the image of the face on its side.
            int source = 2 * k < segments ? strip.f() : strip.g();
            addPiece(pieces, strung, all, source, with.stream().mapToInt(Integer::intValue).toArray(), edges);
        }
    }

    private static int[] row(Lines lines, int a, int b, int segments) {
        int[] row = new int[segments + 1];
        if (a == b) {
            Arrays.fill(row, a);
        } else if (segments == 1) {
            row[0] = a;
            row[1] = b;
        } else {
            row = lines.get(a, b);
        }
        return row;
    }

    private boolean wasSharp(Strip strip) {
        for (int f : new int[] { strip.f(), strip.g() }) {
            Face face = mesh.faces().get(f);
            for (int i = 0; i < face.size(); i++) {
                if (face.sharp()[i] && Edge.between(face.vertices()[i], face.vertexAfter(i))
                        .equals(Edge.between(strip.v1(), strip.v2()))) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Whether two strips meet at the line between two points and turn there by more than a little. */
    private static boolean isCorner(Map<Edge, List<Vector3f>> ends, int a, int b) {
        List<Vector3f> ways = a == b ? null : ends.get(Edge.between(a, b));
        return ways != null && ways.size() == 2 && -ways.get(0).dot(ways.get(1)) < ROUND_COSINE;
    }

    private static int[] expanded(Lines lines, int[] ring) {
        List<Integer> corners = new ArrayList<>();
        for (int i = 0; i < ring.length; i++) {
            corners.add(ring[i]);
            corners.addAll(lines.between(ring[i], ring[(i + 1) % ring.length]));
        }
        return corners.stream().mapToInt(Integer::intValue).toArray();
    }

    /**
     * Adds a face if it has three different corners, with the UVs that the source face has at its places.
     *
     * @param strung gets the number of the piece; {@code null} if nothing wants to know
     */
    private void addPiece(List<Piece> pieces, Set<Integer> strung, List<Point> all, int source, int[] corners,
            boolean[] sharp) {
        int[] kept = new int[corners.length];
        boolean[] keptSharp = new boolean[corners.length];
        int size = 0;
        for (int i = 0; i < corners.length; i++) {
            if (corners[i] != corners[(i + 1) % corners.length]) {
                kept[size] = corners[i];
                keptSharp[size++] = sharp[i];
            }
        }
        if (size < 3) {
            return;
        }
        Face face = mesh.faces().get(source);
        float[] uvs = null;
        float[] ways = null;
        if (face.uvs() != null) {
            uvs = new float[size * Face.UV_SIZE];
            ways = new float[size * Face.UV_SIZE];
            for (int i = 0; i < size; i++) {
                uv(source, all.get(kept[i]), uvs, ways, i * Face.UV_SIZE);
            }
        }
        if (strung != null) {
            strung.add(pieces.size());
        }
        pieces.add(new Piece(Arrays.copyOf(kept, size), uvs, ways, Arrays.copyOf(keptSharp, size)));
    }

    /** The UVs of a face at a point, and how they change with the width. */
    private void uv(int f, Point point, float[] uvs, float[] ways, int at) {
        Face face = mesh.faces().get(f);
        int n = face.size();
        int corner = 0;
        double nearest = Double.MAX_VALUE;
        Vector3f place = mesh.vertices().get(point.base());
        for (int i = 0; i < n; i++) { // the corner at the vertex of the point, or else the closest one
            double away = face.vertices()[i] == point.base() ? -1 : mesh.corner(face, i).subtract(place).length();
            if (away < nearest) {
                nearest = away;
                corner = i;
            }
        }
        System.arraycopy(face.uvs(), corner * Face.UV_SIZE, uvs, at, Face.UV_SIZE);
        float length = point.offset().length();
        if (length == 0.0f) {
            return;
        }
        // Along an edge of the face the UVs are exactly those between its ends.
        for (int other : new int[] { (corner + 1) % n, (corner + n - 1) % n }) {
            Vector3f edge = mesh.corner(face, other).subtract(mesh.corner(face, corner));
            if (point.offset().dot(edge) > 0.9999f * length * edge.length()) {
                for (int c = 0; c < Face.UV_SIZE; c++) {
                    ways[at + c] = (face.uvs()[other * Face.UV_SIZE + c] - face.uvs()[corner * Face.UV_SIZE + c])
                            * length / edge.length();
                }
                return;
            }
        }
        Vector3f[] gradient = gradients.computeIfAbsent(f, key -> Inset.uvGradients(mesh, face));
        for (int c = 0; c < Face.UV_SIZE; c++) {
            ways[at + c] = gradient[c].dot(point.offset());
        }
    }

    /** Numbers the vertices that are used, and puts the faces that stay as they were first. */
    private Template finish(List<Point> all, List<Piece> pieces, Set<Integer> strung) {
        List<Face> kept = new ArrayList<>();
        Set<Integer> drafted = new HashSet<>();
        corners.drafts.forEach(draft -> drafted.add(draft.face()));
        int[] numbers = new int[all.size()];
        Arrays.fill(numbers, -1);
        for (int f = 0; f < mesh.faces().size(); f++) {
            if (!drafted.contains(f)) {
                for (int vertex : mesh.faces().get(f).vertices()) {
                    numbers[vertex] = 0;
                }
            }
        }
        pieces.forEach(piece -> Arrays.stream(piece.points).forEach(point -> numbers[point] = 0));
        int[] used = new int[all.size()];
        int count = 0;
        for (int point = 0; point < all.size(); point++) {
            if (numbers[point] == 0) {
                numbers[point] = count;
                used[count++] = point;
            }
        }
        for (int f = 0; f < mesh.faces().size(); f++) {
            if (!drafted.contains(f)) {
                kept.add(mesh.faces().get(f).withVertices(vertex -> numbers[vertex]));
            }
        }
        List<Piece> renumbered = new ArrayList<>(pieces.size());
        for (Piece piece : pieces) {
            renumbered.add(new Piece(Arrays.stream(piece.points).map(point -> numbers[point]).toArray(), piece.uvs,
                    piece.uvWays, piece.sharp));
        }
        Set<Integer> added = new HashSet<>();
        strung.forEach(piece -> added.add(kept.size() + piece));
        return new Template(all, Arrays.copyOf(used, count), kept, renumbered, added);
    }
}
