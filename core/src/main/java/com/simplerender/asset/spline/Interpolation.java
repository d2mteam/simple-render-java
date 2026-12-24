package com.simplerender.asset.spline;

import java.util.Arrays;

/**
 * How a line is led along a row of control points. Every place on the line is an average of the points with certain
 * weights, which add up to 1; the kinds only differ in these weights.
 */
public enum Interpolation {
    /** Straight from each point to the next. */
    LINEAR,
    /** A smooth line through all points (centripetal Catmull-Rom). A point only changes the line close to it. */
    CATMULL_ROM,
    /** Passes near the points, but bends more evenly (uniform cubic B-spline). It begins and ends at a point. */
    B_SPLINE,
    /** One Bézier curve for all points: each of them pulls at the whole line, which begins and ends at a point. */
    BEZIER;

    /** Whether the line touches every point, not only the first and the last. */
    boolean passesThroughPoints() {
        return this == LINEAR || this == CATMULL_ROM;
    }

    /**
     * The weights of the points at evenly spaced steps along the line.
     *
     * @param gaps   how far it is from each point to the next, more than 0 and in any measure; for a closed line, the
     *               last one leads back to the first point. None: there is only one point
     * @param closed whether the line is a loop
     * @param steps  how many there are from one point to the next
     * @return for every step the weight of every point; for a closed line without the end, which is the start again
     */
    double[][] weights(double[] gaps, boolean closed, int steps) {
        if (gaps.length == 0) {
            return new double[][] { { 1 } };
        }
        int points = closed ? gaps.length : gaps.length + 1;
        double[][] weights = new double[gaps.length * steps + (closed ? 0 : 1)][points];
        for (int i = 0; i < weights.length; i++) {
            int gap = Math.min(i / steps, gaps.length - 1);
            double t = (double) i / steps - gap; // from 0 to 1 on the way across the gap
            switch (this) {
                case LINEAR -> {
                    weights[i][gap] += 1 - t;
                    weights[i][(gap + 1) % points] += t;
                }
                case CATMULL_ROM -> addCatmullRom(weights[i], gaps, closed, gap, t);
                case B_SPLINE -> addBSpline(weights[i], closed, gap, t);
                case BEZIER -> addBezier(weights[i], closed, (double) i / (gaps.length * steps));
            }
        }
        return weights;
    }

    // ---- Catmull-Rom ------------------------------------------------------------------------

    /** The cubic that has the right place and direction at both points. */
    private static void addCatmullRom(double[] weights, double[] gaps, boolean closed, int gap, double t) {
        int next = (gap + 1) % weights.length;
        weights[gap] += (2 * t - 3) * t * t + 1;
        weights[next] += (3 - 2 * t) * t * t;
        addDirection(weights, gaps, closed, gap, ((t - 2) * t + 1) * t * gaps[gap]);
        addDirection(weights, gaps, closed, next, (t - 1) * t * t * gaps[gap]);
    }

    /** The direction of the parabola through the point and its two neighbours, or at an end, the next two points. */
    private static void addDirection(double[] weights, double[] gaps, boolean closed, int point, double factor) {
        if (gaps.length == 1) {
            addSlope(weights, gaps, 0, factor);
        } else if (!closed && (point == 0 || point == gaps.length)) {
            int outer = point == 0 ? 0 : point - 1;
            int inner = point == 0 ? 1 : point - 2;
            double share = gaps[outer] / (gaps[outer] + gaps[inner]);
            addSlope(weights, gaps, outer, factor * (1 + share));
            addSlope(weights, gaps, inner, factor * -share);
        } else {
            int before = Math.floorMod(point - 1, gaps.length);
            double share = gaps[before] / (gaps[before] + gaps[point]);
            addSlope(weights, gaps, before, factor * (1 - share));
            addSlope(weights, gaps, point, factor * share);
        }
    }

    /** From the point before a gap to the one after it, divided by its size. */
    private static void addSlope(double[] weights, double[] gaps, int gap, double factor) {
        weights[gap] -= factor / gaps[gap];
        weights[(gap + 1) % weights.length] += factor / gaps[gap];
    }

    // ---- B-spline and Bézier -----------------------------------------------------------------

    private static void addBSpline(double[] weights, boolean closed, int gap, double t) {
        double s = 1 - t;
        addPoint(weights, closed, gap - 1, s * s * s / 6);
        addPoint(weights, closed, gap, ((3 * t - 6) * t * t + 4) / 6);
        addPoint(weights, closed, gap + 1, ((3 * s - 6) * s * s + 4) / 6);
        addPoint(weights, closed, gap + 2, t * t * t / 6);
    }

    /** Beyond an end there is the mirror image of the point before it, which makes the line end at the last point. */
    private static void addPoint(double[] weights, boolean closed, int point, double weight) {
        if (closed) {
            weights[Math.floorMod(point, weights.length)] += weight;
        } else if (point < 0 || point >= weights.length) {
            int end = point < 0 ? 0 : weights.length - 1;
            weights[end] += 2 * weight;
            weights[2 * end - point] -= weight;
        } else {
            weights[point] += weight;
        }
    }

    /**
     * The Bernstein polynomials. Each follows from the one next to it; starting from the largest one, none gets lost
     * among many points. They have to add up to 1. A closed line has the first point at its end again.
     */
    private static void addBezier(double[] weights, boolean closed, double t) {
        int degree = closed ? weights.length : weights.length - 1;
        int largest = (int) (t * degree);
        double[] bernstein = new double[degree + 1];
        bernstein[largest] = 1;
        for (int i = largest; i < degree; i++) {
            bernstein[i + 1] = bernstein[i] * (degree - i) / (i + 1) * t / (1 - t);
        }
        for (int i = largest; i > 0; i--) {
            bernstein[i - 1] = bernstein[i] * i / (degree - i + 1) * (1 - t) / t;
        }
        double sum = Arrays.stream(bernstein).sum();
        for (int i = 0; i <= degree; i++) {
            weights[i % weights.length] += bernstein[i] / sum;
        }
    }
}
