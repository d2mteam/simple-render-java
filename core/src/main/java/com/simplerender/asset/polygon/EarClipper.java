package com.simplerender.asset.polygon;

/**
 * Cuts polygons into triangles by clipping ears, which also gets concave polygons right. A fan of
 * triangles around one corner only works if that corner can see all the others: in an L or an arrow
 * it cannot, and the fan covers the notch and turns triangles inside out.
 *
 * <p>The polygon is laid flat on the axis plane that it faces most. Then, again and again, a corner
 * that bends the same way as the whole polygon and whose triangle with its two neighbours holds no
 * other corner (an ear) is cut off. A convex polygon comes out as the same fan around its first
 * corner as before. A polygon that crosses itself or has no area may run out of ears; what is left
 * of it is then cut as a fan. The result is always size - 2 triangles that turn the same way as the
 * polygon. An instance reuses its buffers, so it is for one thread.
 */
public final class EarClipper {
    private double[] xs = new double[0];
    private double[] ys = new double[0];
    private int[] before = new int[0];
    private int[] after = new int[0];

    /**
     * Writes the triangles of a polygon into {@code triangles} as numbers of its corners (0 to
     * size - 1), three per triangle, and returns how many numbers were written.
     *
     * @param points x, y and z of every corner, in order around the polygon
     */
    public int triangulate(float[] points, int size, int[] triangles) {
        if (size < 3) {
            return 0;
        }
        if (size == 3) {
            triangles[0] = 0;
            triangles[1] = 1;
            triangles[2] = 2;
            return 3;
        }
        double turn = flatten(points, size);
        for (int k = 0; k < size; k++) {
            before[k] = k == 0 ? size - 1 : k - 1;
            after[k] = k == size - 1 ? 0 : k + 1;
        }
        int written = 0;
        int left = size;
        int corner = 1; // so that a convex polygon becomes the fan around corner 0
        int misses = 0; // corners looked at since the last ear
        while (left > 3 && turn != 0 && misses < left) {
            int previous = before[corner];
            int next = after[corner];
            if (isEar(previous, corner, next, turn)) {
                triangles[written++] = previous;
                triangles[written++] = corner;
                triangles[written++] = next;
                after[previous] = next;
                before[next] = previous;
                left--;
                misses = 0;
            } else {
                misses++;
            }
            corner = next;
        }
        int first = before[corner]; // three corners left, or no ear anywhere: a fan does the rest
        for (int k = after[first]; after[k] != first; k = after[k]) {
            triangles[written++] = first;
            triangles[written++] = k;
            triangles[written++] = after[k];
        }
        return written;
    }

    /**
     * Copies the corners onto the axis plane the polygon faces most and returns 1 or -1 for the way
     * the polygon turns there, or 0 if it has no area.
     */
    private double flatten(float[] points, int size) {
        if (xs.length < size) {
            xs = new double[size];
            ys = new double[size];
            before = new int[size];
            after = new int[size];
        }
        double alongX = 0; // twice the area the polygon shows when seen along each axis (Newell)
        double alongY = 0;
        double alongZ = 0;
        for (int k = 0; k < size; k++) {
            int a = k * 3;
            int b = (k + 1 == size ? 0 : k + 1) * 3;
            alongX += (double) points[a + 1] * points[b + 2] - (double) points[a + 2] * points[b + 1];
            alongY += (double) points[a + 2] * points[b] - (double) points[a] * points[b + 2];
            alongZ += (double) points[a] * points[b + 1] - (double) points[a + 1] * points[b];
        }
        int u; // the two axes kept are u and u + 1, in the order their area was summed in above
        double area;
        if (Math.abs(alongZ) >= Math.abs(alongX) && Math.abs(alongZ) >= Math.abs(alongY)) {
            u = 0;
            area = alongZ;
        } else if (Math.abs(alongX) >= Math.abs(alongY)) {
            u = 1;
            area = alongX;
        } else {
            u = 2;
            area = alongY;
        }
        int v = (u + 1) % 3;
        for (int k = 0; k < size; k++) {
            xs[k] = points[k * 3 + u];
            ys[k] = points[k * 3 + v];
        }
        return Math.signum(area);
    }

    /**
     * Whether the corner b, between a and c, can be cut off: it bends the way the polygon turns and
     * no corner that bends the other way lies in or on its triangle. (If any corner lies inside, one
     * of those does.) Corners at the same place as a, b or c do not count.
     */
    private boolean isEar(int a, int b, int c, double turn) {
        if (turn * cross(a, b, c) <= 0) {
            return false;
        }
        for (int p = after[c]; p != a; p = after[p]) {
            if (samePlace(p, a) || samePlace(p, b) || samePlace(p, c)) {
                continue;
            }
            boolean inside = turn * cross(a, b, p) >= 0 && turn * cross(b, c, p) >= 0
                    && turn * cross(c, a, p) >= 0;
            if (inside && turn * cross(before[p], p, after[p]) <= 0) {
                return false;
            }
        }
        return true;
    }

    /** Twice the area of the triangle a, b, c: above 0 if it turns counter-clockwise. */
    private double cross(int a, int b, int c) {
        return (xs[b] - xs[a]) * (ys[c] - ys[a]) - (ys[b] - ys[a]) * (xs[c] - xs[a]);
    }

    private boolean samePlace(int p, int q) {
        return xs[p] == xs[q] && ys[p] == ys[q];
    }
}
