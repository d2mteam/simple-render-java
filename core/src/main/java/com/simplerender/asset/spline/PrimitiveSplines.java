package com.simplerender.asset.spline;

import com.simplerender.math.Vector3f;
import java.util.ArrayList;
import java.util.List;

/** Simple curves and patches to start from. Their lowest place is at a height of about 0. */
public final class PrimitiveSplines {
    private static final int POINTS_AROUND = 8;
    /** Radius and height of every ring of the vase, from the rim to the middle of the bottom. */
    private static final double[][] VASE = {
        { 0.30, 1.20 }, { 0.19, 1.00 }, { 0.42, 0.55 }, { 0.36, 0.20 }, { 0.22, 0.03 }, { 0.00, 0.03 },
    };

    private PrimitiveSplines() {
    }

    /** An open, upright wave. */
    public static Spline curve() {
        return Spline.curve(List.of(new Vector3f(-1.0f, 0.1f, 0), new Vector3f(-0.35f, 0.9f, 0),
                new Vector3f(0.35f, 0.3f, 0), new Vector3f(1.0f, 1.1f, 0)), false, 0.05f);
    }

    /** A ring lying flat. */
    public static Spline circle() {
        List<Vector3f> points = new ArrayList<>();
        addRing(points, 0.7, 0.05);
        return Spline.curve(points, true, 0.05f);
    }

    /** A square sheet with a hill in the middle. */
    public static Spline patch() {
        List<Vector3f> points = new ArrayList<>();
        for (int row = 0; row < 4; row++) {
            for (int column = 0; column < 4; column++) {
                boolean inside = row % 3 != 0 && column % 3 != 0;
                points.add(new Vector3f(column * 2.0f / 3 - 1, inside ? 0.6f : 0.0f, row * 2.0f / 3 - 1));
            }
        }
        return Spline.patch(4, points, false);
    }

    /** A patch whose rows are rings around the Y axis. */
    public static Spline vase() {
        List<Vector3f> points = new ArrayList<>();
        for (double[] ring : VASE) {
            addRing(points, ring[0], ring[1]);
        }
        return Spline.patch(POINTS_AROUND, points, true);
    }

    private static void addRing(List<Vector3f> points, double radius, double height) {
        for (int i = 0; i < POINTS_AROUND; i++) {
            double around = 2 * Math.PI * i / POINTS_AROUND;
            points.add(new Vector3f((float) (Math.sin(around) * radius), (float) height,
                    (float) (Math.cos(around) * radius)));
        }
    }
}
