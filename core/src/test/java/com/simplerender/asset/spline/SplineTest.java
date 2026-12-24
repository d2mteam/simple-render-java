package com.simplerender.asset.spline;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.simplerender.asset.polygon.Edited;
import com.simplerender.asset.polygon.Face;
import com.simplerender.asset.polygon.MeshSelection;
import com.simplerender.asset.polygon.MeshSelection.Kind;
import com.simplerender.asset.polygon.PolygonMesh;
import com.simplerender.math.Vector3f;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class SplineTest {
    private static final int STEPS = 10;
    /** Some points are much closer together than others. */
    private static final Spline CURVE = Spline.curve(List.of(new Vector3f(0, 0, 0), new Vector3f(3, 1, 0),
            new Vector3f(3.1f, 1.2f, 0), new Vector3f(2, 4, 1), new Vector3f(-1, 2, 0)), false, 0.1f);

    @Test
    void linesPassThroughTheirPoints() {
        for (Interpolation interpolation : Interpolation.values()) {
            for (boolean closed : new boolean[] { false, true }) {
                Spline curve = CURVE.with(d -> {
                    d.interpolation = interpolation;
                    d.closedU = closed;
                });
                List<Vector3f> line = curve.blend(interpolation.weights(curve.gapsU(), closed, STEPS),
                        new double[][] { { 1 } });
                assertEquals(closed ? 50 : 41, line.size());
                for (int i = 0; i < curve.columns(); i++) {
                    double miss = line.get(i * STEPS).subtract(curve.points().get(i)).length();
                    boolean isEnd = !closed && (i == 0 || i == 4) || interpolation == Interpolation.BEZIER && i == 0;
                    assertEquals(isEnd || interpolation.passesThroughPoints(), miss < 1e-5,
                            interpolation + (closed ? " closed" : "") + ", point " + i + " is missed by " + miss);
                }
            }
        }
    }

    @Test
    void cubicsHaveTheKnownWeights() {
        double[] gaps = { 1, 2, 3 };
        double[] halfway = Interpolation.BEZIER.weights(gaps, false, 2)[3];
        assertArrayEquals(new double[] { 1 / 8.0, 3 / 8.0, 3 / 8.0, 1 / 8.0 }, halfway, 1e-12);
        double[] nearSecond = Interpolation.B_SPLINE.weights(gaps, false, 2)[2];
        assertArrayEquals(new double[] { 1 / 6.0, 4 / 6.0, 1 / 6.0, 0 }, nearSecond, 1e-12);
    }

    @Test
    void aLoopIsASolidRing() {
        Spline ring = PrimitiveSplines.circle();
        double volume = 2 * Math.PI * Math.PI * 0.7 * 0.05 * 0.05;
        assertEquals(volume, solidVolume(ring.toPolygons()), volume * 0.02);
        // Out of its plane, the line also twists; the tube still fits together.
        Spline knot = CURVE.with(d -> d.closedU = true);
        assertTrue(solidVolume(knot.toPolygons()) > 0);
        assertTrue(solidVolume(CURVE.toPolygons()) > 0);
    }

    @Test
    void pointsComeAndGo() {
        Edited<Spline> longer = SplineOperations.extrude(CURVE, points(4)).orElseThrow();
        assertEquals(6, longer.shape().columns());
        assertEquals(Set.of(5), longer.selection().elements());
        assertEquals(Set.of(0), SplineOperations.extrude(CURVE, points(0)).orElseThrow().selection().elements());
        assertTrue(SplineOperations.extrude(CURVE, points(2)).isEmpty(), "not at an end");
        assertEquals(CURVE.points().subList(1, 5),
                SplineOperations.delete(CURVE, points(0)).orElseThrow().shape().points());
        assertTrue(SplineOperations.delete(CURVE, points(0, 1, 2, 3)).isEmpty(), "too few would be left");

        Spline patch = PrimitiveSplines.patch();
        Edited<Spline> wider = SplineOperations.extrude(patch, points(13, 14)).orElseThrow(); // in the last row
        assertEquals(5, wider.shape().rows());
        assertEquals(Set.of(16, 17, 18, 19), wider.selection().elements());
        assertEquals(patch, SplineOperations.delete(wider.shape(), wider.selection()).orElseThrow().shape());

        Edited<Spline> finer = SplineOperations.subdivide(patch, points(5, 6, 9, 10)).orElseThrow();
        assertEquals(List.of(5, 5), List.of(finer.shape().columns(), finer.shape().rows()));
        assertEquals(Set.of(6, 7, 8, 11, 12, 13, 16, 17, 18), finer.selection().elements());
        assertEquals(16, SplineOperations.subdivide(PrimitiveSplines.circle(), MeshSelection.all(Kind.VERTEX,
                PrimitiveSplines.circle().cage())).orElseThrow().shape().columns());
    }

    // ---- Helpers ----------------------------------------------------------------------------

    private static MeshSelection points(Integer... points) {
        return new MeshSelection(Kind.VERTEX, Set.of(points));
    }

    /** The enclosed volume; every edge must have two faces that run along it in opposite directions. */
    private static double solidVolume(PolygonMesh mesh) {
        Set<List<Integer>> directions = new HashSet<>();
        double volume = 0;
        for (Face face : mesh.faces()) {
            for (int i = 0; i < face.size(); i++) {
                assertTrue(directions.add(List.of(face.vertices()[i], face.vertexAfter(i))), "an edge is used twice");
            }
            for (int i = 1; i + 1 < face.size(); i++) {
                volume += mesh.corner(face, 0).dot(mesh.corner(face, i).cross(mesh.corner(face, i + 1))) / 6.0;
            }
        }
        directions.forEach(way -> assertTrue(directions.contains(way.reversed()), "an edge is open"));
        return volume;
    }
}
