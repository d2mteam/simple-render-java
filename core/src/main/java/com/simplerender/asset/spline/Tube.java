package com.simplerender.asset.spline;

import com.simplerender.asset.polygon.Face;
import com.simplerender.asset.polygon.PolygonMesh;
import com.simplerender.asset.polygon.QuadGrid;
import com.simplerender.math.Vector3f;
import java.util.ArrayList;
import java.util.List;

/** Makes a round tube along a line, with flat ends unless the line is a loop. */
final class Tube {
    static final int SIDES = 24;

    /** Where the line turns back sharply, the joint of the tube would become very long; this limits it. */
    private static final float MIN_JOINT = 0.3f;
    /** Places closer together than this count as one. */
    private static final float SAME_PLACE = 1e-6f;

    private Tube() {
    }

    static PolygonMesh along(List<Vector3f> line, boolean closed, float radius) {
        List<Vector3f> places = withoutRepeats(line, closed);
        int rings = places.size();
        int pieces = closed ? rings : rings - 1; // straight ones, from ring to ring
        Vector3f[] ways = new Vector3f[pieces];
        for (int i = 0; i < pieces; i++) {
            ways[i] = places.get((i + 1) % rings).subtract(places.get(i)).normalize();
        }
        // A direction across every piece that turns with the line, but not around it, so that the tube is not twisted.
        Vector3f[] sides = new Vector3f[pieces];
        sides[0] = across(ways[0]);
        for (int i = 1; i < pieces; i++) {
            sides[i] = turn(sides[i - 1], ways[i - 1], ways[i]);
        }
        // Around a loop, it may still come back turned by some angle, which is then spread over all rings.
        double twist = 0;
        if (closed) {
            Vector3f back = turn(sides[pieces - 1], ways[pieces - 1], ways[0]);
            twist = Math.atan2(back.cross(sides[0]).dot(ways[0]), back.dot(sides[0]));
        }

        List<Vector3f> vertices = new ArrayList<>();
        for (int ring = 0; ring < rings; ring++) {
            Vector3f way = ways[Math.min(ring, pieces - 1)];
            Vector3f side = sides[Math.min(ring, pieces - 1)];
            Vector3f before = ring > 0 ? ways[ring - 1] : closed ? ways[pieces - 1] : way;
            Vector3f joint = before.add(way).normalize(); // the ring stands across this direction
            for (int i = 0; i < SIDES; i++) {
                double angle = 2 * Math.PI * i / SIDES - twist * ring / pieces;
                Vector3f offset = side.scale((float) Math.cos(angle) * radius)
                        .add(side.cross(way).scale((float) Math.sin(angle) * radius));
                offset = offset.subtract(way.scale(offset.dot(joint) / Math.max(way.dot(joint), MIN_JOINT)));
                vertices.add(places.get(ring).add(offset));
            }
        }
        List<Face> faces = new ArrayList<>(QuadGrid.connect(0, SIDES, rings, QuadGrid.lines(0, 1, SIDES),
                imageLines(places, closed, radius)));
        if (!closed) {
            faces.add(end(0, false));
            faces.add(end((rings - 1) * SIDES, true));
        }
        return new PolygonMesh(vertices, faces);
    }

    private static List<Vector3f> withoutRepeats(List<Vector3f> line, boolean closed) {
        List<Vector3f> places = new ArrayList<>();
        for (Vector3f place : line) {
            if (places.isEmpty() || !isSame(places.getLast(), place)) {
                places.add(place);
            }
        }
        while (closed && places.size() > 1 && isSame(places.getLast(), places.getFirst())) {
            places.removeLast();
        }
        while (places.size() < (closed ? 3 : 2)) { // all in one place: a tiny piece instead of nothing
            places.add(places.getLast().add(new Vector3f(places.size() * 1e-4f, 1e-4f, 0)));
        }
        return places;
    }

    private static boolean isSame(Vector3f a, Vector3f b) {
        return a.subtract(b).length() < SAME_PLACE;
    }

    /** Any direction at a right angle to this one. */
    private static Vector3f across(Vector3f way) {
        Vector3f other = Math.abs(way.y()) < 0.9f ? new Vector3f(0, 1, 0) : new Vector3f(1, 0, 0);
        return other.subtract(way.scale(other.dot(way))).normalize();
    }

    /** Applies the shortest turn from one way to another to a direction across the first. */
    private static Vector3f turn(Vector3f side, Vector3f from, Vector3f to) {
        float half = 1.0f + from.dot(to);
        if (half < 1e-4f) {
            return side; // straight back
        }
        return side.subtract(from.add(to).scale(side.dot(to) / half)).normalize();
    }

    /** Along the line, an image is repeated as often as it takes to look as large as around the tube. */
    private static float[] imageLines(List<Vector3f> places, boolean closed, float radius) {
        float[] lines = new float[places.size() + (closed ? 1 : 0)];
        for (int i = 1; i < lines.length; i++) {
            lines[i] = lines[i - 1] + places.get(i % places.size()).subtract(places.get(i - 1)).length();
        }
        float length = lines[lines.length - 1];
        double repeats = Math.max(Math.round(length / (2 * Math.PI * radius)), 1);
        for (int i = 0; i < lines.length; i++) {
            lines[i] *= (float) (repeats / length);
        }
        return lines;
    }

    /** The flat face that closes the tube at a ring. */
    private static Face end(int firstVertex, boolean last) {
        int[] corners = new int[SIDES];
        float[] uvs = new float[SIDES * 2];
        for (int i = 0; i < SIDES; i++) {
            int side = last ? SIDES - 1 - i : i; // counter-clockwise seen from outside
            double angle = 2 * Math.PI * i / SIDES;
            corners[i] = firstVertex + side;
            uvs[i * 2] = (float) (0.5 + Math.sin(angle) / 2);
            uvs[i * 2 + 1] = (float) (0.5 + Math.cos(angle) / 2);
        }
        return Face.withImage(false, uvs, corners);
    }
}
