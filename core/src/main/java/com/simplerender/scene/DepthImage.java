package com.simplerender.scene;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * A picture of a part of the view, drawn without the GPU, that tells what can be seen there: for every pixel the
 * distance of the nearest surface, and a number that says which one it is.
 *
 * <p>Places in the view are given as x, y and w: the pixel (x / w, y / w) at the distance w from the camera, see
 * {@link ViewMapping#matrix}.
 */
final class DepthImage {
    /** The number of pixels that show nothing, or something without a number of its own. */
    static final int NOTHING = -1;

    /** Allows for rounding: a pixel exactly between two triangles must belong to at least one of them. */
    private static final double SLACK = 1e-6;
    /** What is less than this much farther away than a surface is on it, not behind it; as in edit_line.frag. */
    private static final double TOLERANCE = 1.005;

    /**
     * What is drawn of a surface.
     *
     * @param clockwiseFront whether the corners of a triangle go around clockwise when its front is seen
     * @param back           whether triangles are also drawn when their back is seen
     */
    record Sides(boolean clockwiseFront, boolean back) {
    }

    /** The middle of a triangle that no pixel shows, although its front is seen: it lies between their middles. */
    private record Speck(int number, double x, double y, double nearness) {
    }

    private final int left;
    private final int top;
    private final int width;
    private final int height;
    private final float near;
    private final float[] nearness; // 1 / distance; it changes evenly from pixel to pixel. 0: nothing there
    private final int[] numbers;
    private final List<Speck> specks = new ArrayList<>();

    /**
     * @param right  the first column after the image, like {@code bottom} the first row
     * @param near   surfaces closer to the camera than this are cut off
     */
    DepthImage(int left, int top, int right, int bottom, float near) {
        this.left = left;
        this.top = top;
        this.width = Math.max(right - left, 0);
        this.height = Math.max(bottom - top, 0);
        this.near = near;
        nearness = new float[width * height];
        numbers = new int[nearness.length];
        Arrays.fill(numbers, NOTHING);
    }

    // ---- Drawing ----------------------------------------------------------------------------

    /**
     * Draws the triangle between three of {@code places}, which holds x, y and w of each. Draw what has no number
     * first: a surface with a number then wins over one in the same place.
     */
    void draw(float[] places, int a, int b, int c, int number, Sides sides) {
        int[] corners = { a * 3, b * 3, c * 3 };
        double[] cut = new double[4 * 3]; // the part in front of the camera has up to four corners
        int count = 0;
        for (int i = 0; i < 3; i++) {
            int from = corners[i];
            int to = corners[(i + 1) % 3];
            double fromW = places[from + 2];
            double toW = places[to + 2];
            if (fromW >= near) {
                put(cut, count++, places[from], places[from + 1], fromW);
            }
            if (fromW >= near != toW >= near) {
                double t = (near - fromW) / (toW - fromW);
                put(cut, count++, places[from] + t * (places[to] - places[from]),
                        places[from + 1] + t * (places[to + 1] - places[from + 1]), near);
            }
        }
        for (int i = 1; i + 1 < count; i++) {
            fill(cut, i * 3, (i + 1) * 3, number, sides);
        }
    }

    /** Stores a corner as its pixel and nearness. */
    private static void put(double[] cut, int index, double x, double y, double w) {
        cut[index * 3] = x / w;
        cut[index * 3 + 1] = y / w;
        cut[index * 3 + 2] = 1.0 / w;
    }

    /** Fills the triangle between the first corner and two others. */
    private void fill(double[] corners, int b, int c, int number, Sides sides) {
        double ax = corners[0];
        double ay = corners[1];
        double bx = corners[b];
        double by = corners[b + 1];
        double cx = corners[c];
        double cy = corners[c + 1];
        double area = (bx - ax) * (cy - ay) - (by - ay) * (cx - ax); // positive: clockwise, because y runs down
        boolean front = area > 0.0 == sides.clockwiseFront();
        if (area == 0.0 || !front && !sides.back()) {
            return;
        }
        int firstRow = Math.max(top, (int) Math.ceil(Math.min(ay, Math.min(by, cy)) - 0.5));
        int lastRow = Math.min(top + height - 1, (int) Math.floor(Math.max(ay, Math.max(by, cy)) - 0.5));
        int firstColumn = Math.max(left, (int) Math.ceil(Math.min(ax, Math.min(bx, cx)) - 0.5));
        int lastColumn = Math.min(left + width - 1, (int) Math.floor(Math.max(ax, Math.max(bx, cx)) - 0.5));
        // Every corner has a weight: 1 at the corner, 0 on the line between the other two, negative beyond it.
        double stepA = (by - cy) / area;
        double stepB = (cy - ay) / area;
        double stepC = (ay - by) / area;
        double x = firstColumn + 0.5;
        boolean covered = false;
        for (int row = firstRow; row <= lastRow; row++) {
            double y = row + 0.5;
            double weightA = ((bx - x) * (cy - y) - (by - y) * (cx - x)) / area;
            double weightB = ((cx - x) * (ay - y) - (cy - y) * (ax - x)) / area;
            double weightC = 1.0 - weightA - weightB;
            double from = Math.max(0.0, Math.max(start(weightA, stepA),
                    Math.max(start(weightB, stepB), start(weightC, stepC))));
            double to = Math.min(lastColumn - firstColumn, Math.min(end(weightA, stepA),
                    Math.min(end(weightB, stepB), end(weightC, stepC))));
            double value = weightA * corners[2] + weightB * corners[b + 2] + weightC * corners[c + 2];
            double step = stepA * corners[2] + stepB * corners[b + 2] + stepC * corners[c + 2];
            int at = index(firstColumn, row);
            for (int i = (int) Math.ceil(from - SLACK); i <= to + SLACK; i++) {
                float here = (float) (value + step * i);
                boolean preferred = number != NOTHING && numbers[at + i] == NOTHING;
                if (here * (preferred ? TOLERANCE : 1.0) > nearness[at + i]) {
                    nearness[at + i] = here;
                    numbers[at + i] = number;
                }
                covered = true;
            }
        }
        if (!covered && front && number != NOTHING) {
            Speck speck = new Speck(number, (ax + bx + cx) / 3.0, (ay + by + cy) / 3.0,
                    (corners[2] + corners[b + 2] + corners[c + 2]) / 3.0);
            if (contains((int) Math.floor(speck.x()), (int) Math.floor(speck.y()))) {
                specks.add(speck);
            }
        }
    }

    /** From how many steps on a weight is no longer negative. */
    private static double start(double weight, double step) {
        return step > 0.0 ? -weight / step : step == 0.0 && weight < 0.0 ? Double.POSITIVE_INFINITY : 0.0;
    }

    /** Until how many steps a weight is not negative yet. */
    private static double end(double weight, double step) {
        return step < 0.0 ? -weight / step : Double.POSITIVE_INFINITY;
    }

    // ---- Asking -----------------------------------------------------------------------------

    /** The number of what a pixel shows. */
    int numberAt(double x, double y) {
        int column = (int) Math.floor(x);
        int row = (int) Math.floor(y);
        return contains(column, row) ? numbers[index(column, row)] : NOTHING;
    }

    /** The numbers of everything that can be seen, even if it is smaller than a pixel, without {@link #NOTHING}. */
    Set<Integer> allNumbers() {
        Set<Integer> all = new HashSet<>();
        int previous = NOTHING;
        for (int number : numbers) {
            if (number != previous && number != NOTHING) {
                all.add(number);
            }
            previous = number;
        }
        for (Speck speck : specks) {
            if (isVisible(speck.x(), speck.y(), speck.nearness())) {
                all.add(speck.number());
            }
        }
        return all;
    }

    /**
     * Whether a vertex, a point of an edge or something tiny can be seen: it is not behind all of the pixels around
     * it. One of them always shows the surface that it belongs to, or, at the outline of the shape, something farther
     * away.
     */
    boolean isVisible(double x, double y, double pointNearness) {
        int column = (int) Math.floor(x);
        int row = (int) Math.floor(y);
        float farthest = Float.POSITIVE_INFINITY;
        for (int r = row - 1; r <= row + 1; r++) {
            for (int c = column - 1; c <= column + 1; c++) {
                if (contains(c, r)) {
                    farthest = Math.min(farthest, nearness[index(c, r)]);
                }
            }
        }
        return pointNearness * TOLERANCE >= farthest;
    }

    private boolean contains(int column, int row) {
        return column >= left && column < left + width && row >= top && row < top + height;
    }

    private int index(int column, int row) {
        return (row - top) * width + column - left;
    }
}
