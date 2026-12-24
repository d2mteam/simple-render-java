package com.simplerender.asset.polygon;

import com.simplerender.math.Vector3f;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The rounded patch where three or more strips of a {@link Bevel} meet: four-sided faces in rings around the
 * middle, and a polygon or a point in the middle for an odd or even number of segments.
 */
final class BevelPatch {
    /** A boundary is on a sphere if its points are this close to it, measured in radii. Further off, it blends. */
    private static final double ON_SPHERE = 0.02;
    private static final double OFF_SPHERE = 0.06;

    /** The new points, numbered after those that were there, and the faces. */
    record Patch(List<Vector3f> added, List<int[]> faces) {
    }

    private BevelPatch() {
    }

    /**
     * @param sides    for each side of the hole the points along it, {@code segments + 1} each; the last one of a
     *                 side is the first one of the next
     * @param boundary the places of the points of the sides, all sides one after another without their last points
     * @param first    the number of the first new point
     */
    static Patch of(List<int[]> sides, List<Vector3f> boundary, int first) {
        int n = sides.size();
        int segments = sides.getFirst().length - 1;
        int boundaryCount = n * segments;
        List<int[]> faces = new ArrayList<>();
        int[][] outer = sides.toArray(int[][]::new);
        int next = 0; // new points so far
        List<int[]> grid = new ArrayList<>(); // where the new points are, if there are four sides
        for (int s = segments; s >= 2; s -= 2) {
            int inner = s - 2;
            int[][] ring = new int[n][inner + 1];
            int depth = (segments - inner) / 2; // of the new ring, from the boundary
            for (int j = 0; n == 4 && j < (inner == 0 ? 1 : n); j++) {
                for (int i = 0; i < Math.max(inner, 1); i++) {
                    grid.add(gridPlace(j, i, depth, segments));
                }
            }
            if (inner == 0) {
                for (int[] side : ring) {
                    side[0] = first + next;
                }
                next++;
            } else {
                for (int j = 0; j < n; j++) {
                    for (int i = 0; i < inner; i++) {
                        ring[j][i] = first + next + j * inner + i;
                    }
                }
                for (int j = 0; j < n; j++) {
                    ring[j][inner] = ring[(j + 1) % n][0];
                }
                next += n * inner;
            }
            for (int j = 0; j < n; j++) {
                faces.add(new int[] { outer[(j + n - 1) % n][s - 1], outer[j][0], outer[j][1], ring[j][0] });
                for (int i = 1; i + 1 < s; i++) {
                    faces.add(new int[] { outer[j][i], outer[j][i + 1], ring[j][i], ring[j][i - 1] });
                }
            }
            outer = ring;
        }
        if (segments % 2 == 1) {
            int[][] last = outer;
            faces.add(Arrays.stream(last).mapToInt(side -> side[0]).toArray());
        }
        Vector3f[] places = n == 4 ? between(boundary, grid, segments)
                : relaxed(sides, boundary, faces, first, next);
        onSphere(boundary, places);
        return new Patch(List.of(places), faces);
    }

    /** Where in a square grid the point {@code i} of side {@code j} of a ring is. */
    private static int[] gridPlace(int j, int i, int depth, int segments) {
        int near = depth + i;
        int far = segments - depth;
        return switch (j) {
            case 0 -> new int[] { near, depth };
            case 1 -> new int[] { far, near };
            case 2 -> new int[] { segments - near, far };
            default -> new int[] { depth, segments - near };
        };
    }

    /**
     * The points of a grid between four sides, blended from the sides across from each other (a Coons patch). Between
     * two equal arcs, that is the surface which the strips have too.
     */
    private static Vector3f[] between(List<Vector3f> boundary, List<int[]> grid, int segments) {
        int m = segments;
        return grid.stream().map(place -> {
            int i = place[0];
            int j = place[1];
            float u = i / (float) m;
            float v = j / (float) m;
            Vector3f across = boundary.get(i).scale(1 - v).add(boundary.get(3 * m - i).scale(v))
                    .add(boundary.get((4 * m - j) % (4 * m)).scale(1 - u)).add(boundary.get(m + j).scale(u));
            Vector3f corners = boundary.get(0).scale((1 - u) * (1 - v)).add(boundary.get(m).scale(u * (1 - v)))
                    .add(boundary.get(2 * m).scale(u * v)).add(boundary.get(3 * m).scale((1 - u) * v));
            return across.subtract(corners);
        }).toArray(Vector3f[]::new);
    }

    /** Stretched evenly between the boundary: each point in the middle of its neighbours. */
    private static Vector3f[] relaxed(List<int[]> sides, List<Vector3f> boundary, List<int[]> faces, int first,
            int count) {
        int boundaryCount = boundary.size();
        Vector3f[] places = new Vector3f[count];
        Arrays.fill(places, MeshOperations.average(boundary));
        int[] numbers = new int[boundaryCount];
        int segments = sides.getFirst().length - 1;
        for (int i = 0; i < boundaryCount; i++) {
            numbers[i] = sides.get(i / segments)[i % segments];
        }
        List<List<Integer>> neighbours = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            neighbours.add(new ArrayList<>());
        }
        for (int[] face : faces) {
            for (int i = 0; i < face.length; i++) {
                int a = face[i];
                int b = face[(i + 1) % face.length];
                if (a >= first) {
                    neighbours.get(a - first).add(b);
                }
                if (b >= first) {
                    neighbours.get(b - first).add(a);
                }
            }
        }
        Vector3f[] edge = new Vector3f[first];
        for (int i = 0; i < boundaryCount; i++) {
            edge[numbers[i]] = boundary.get(i);
        }
        for (int pass = 0; pass < 20 + 2 * segments * segments; pass++) {
            for (int i = 0; i < count; i++) {
                Vector3f sum = Vector3f.ZERO;
                for (int other : neighbours.get(i)) {
                    sum = sum.add(other >= first ? places[other - first] : edge[other]);
                }
                places[i] = sum.scale(1.0f / neighbours.get(i).size());
            }
        }
        return places;
    }

    /** Pushes the points out onto the sphere that the boundary lies on, if it lies on one. */
    private static void onSphere(List<Vector3f> boundary, Vector3f[] places) {
        Vector3f middle = MeshOperations.average(boundary);
        double size = 0;
        for (Vector3f point : boundary) {
            size = Math.max(size, point.subtract(middle).length());
        }
        // Least squares for |x|² = 2 c·x + k, with x measured from the middle in units of the size.
        double[][] system = new double[4][5];
        for (Vector3f point : boundary) {
            double x = (point.x() - middle.x()) / size;
            double y = (point.y() - middle.y()) / size;
            double z = (point.z() - middle.z()) / size;
            double[] row = { 2 * x, 2 * y, 2 * z, 1, x * x + y * y + z * z };
            for (int i = 0; i < 4; i++) {
                for (int j = 0; j < 5; j++) {
                    system[i][j] += row[i] * row[j] / boundary.size();
                }
            }
        }
        double[] solved = solve(system);
        if (solved == null) {
            return; // the boundary is flat
        }
        Vector3f center = middle.add(
                new Vector3f((float) solved[0], (float) solved[1], (float) solved[2]).scale((float) size));
        double radius = 0;
        for (Vector3f point : boundary) {
            radius += point.subtract(center).length() / (double) boundary.size();
        }
        double error = 0;
        for (Vector3f point : boundary) {
            double off = point.subtract(center).length() / radius - 1;
            error += off * off / boundary.size();
        }
        float share = (float) Math.clamp((OFF_SPHERE - Math.sqrt(error)) / (OFF_SPHERE - ON_SPHERE), 0, 1);
        if (share == 0 || radius > 10 * size) {
            return;
        }
        for (int i = 0; i < places.length; i++) {
            Vector3f out = center.add(places[i].subtract(center).normalize().scale((float) radius));
            places[i] = places[i].add(out.subtract(places[i]).scale(share));
        }
    }

    /** Gaussian elimination; {@code null} if the equations do not say enough. */
    private static double[] solve(double[][] system) {
        for (int column = 0; column < 4; column++) {
            int best = column;
            for (int row = column + 1; row < 4; row++) {
                best = Math.abs(system[row][column]) > Math.abs(system[best][column]) ? row : best;
            }
            double[] pivot = system[best];
            system[best] = system[column];
            system[column] = pivot;
            if (Math.abs(pivot[column]) < 1e-5) {
                return null;
            }
            for (int row = 0; row < 4; row++) {
                if (row != column) {
                    double factor = system[row][column] / pivot[column];
                    for (int j = column; j < 5; j++) {
                        system[row][j] -= factor * pivot[j];
                    }
                }
            }
        }
        return new double[] { system[0][4] / system[0][0], system[1][4] / system[1][1],
            system[2][4] / system[2][2], system[3][4] / system[3][3] };
    }
}
