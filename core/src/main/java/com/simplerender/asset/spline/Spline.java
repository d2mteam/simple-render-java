package com.simplerender.asset.spline;

import com.simplerender.asset.MeshData;
import com.simplerender.asset.Shape;
import com.simplerender.asset.polygon.Face;
import com.simplerender.asset.polygon.PolygonMesh;
import com.simplerender.asset.polygon.QuadGrid;
import com.simplerender.math.Vector3f;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * A curve or a curved patch. Only its control points are given; an {@link Interpolation} fills in what is between
 * them. Immutable.
 *
 * <p>The points of a patch form a grid: U runs along each row, from column to column, and V from row to row. A curve
 * is a single row, and is drawn as a round tube.
 *
 * @param columns    how many points a row has, at least 2
 * @param points     row by row
 * @param resolution steps from one point to the next; fewer are made if there would be too many faces
 * @param closedU    whether the rows are loops; that takes at least 3 columns
 * @param closedV    whether the last row is connected to the first one; that takes at least 3 rows
 * @param radius     of the tube; not used by a patch
 */
public record Spline(int columns, List<Vector3f> points, Interpolation interpolation, int resolution,
        boolean closedU, boolean closedV, float radius) implements Shape {
    private static final int MAX_FACES = 100_000;

    public Spline {
        points = List.copyOf(points);
        closedU = closedU && columns > 2;
        closedV = closedV && points.size() / columns > 2;
    }

    public static Spline curve(List<Vector3f> points, boolean closed, float radius) {
        return new Spline(points.size(), points, Interpolation.CATMULL_ROM, 12, closed, false, radius);
    }

    public static Spline patch(int columns, List<Vector3f> points, boolean closedU) {
        return new Spline(columns, points, Interpolation.CATMULL_ROM, 8, closedU, false, 0.0f);
    }

    public int rows() {
        return points.size() / columns;
    }

    public boolean isCurve() {
        return rows() == 1;
    }

    // ---- Shape ------------------------------------------------------------------------------

    @Override
    public MeshData toMeshData() {
        return toPolygons().toMeshData(this);
    }

    /** The lines of a curve are faces with only two corners, which cover nothing. */
    @Override
    public PolygonMesh cage() {
        if (!isCurve()) {
            return new PolygonMesh(points, connect(columns, rows()));
        }
        List<Face> lines = new ArrayList<>();
        for (int i = 0; i < (closedU ? columns : columns - 1); i++) {
            lines.add(Face.flat(i, (i + 1) % columns));
        }
        return new PolygonMesh(points, lines);
    }

    @Override
    public Spline withVertices(List<Vector3f> moved) {
        return with(d -> d.points = moved);
    }

    /** The curve as a tube, or the patch as a sheet, made of many small faces. */
    public PolygonMesh toPolygons() {
        double[] gapsU = gapsU();
        double[] gapsV = gapsV();
        double most = isCurve() ? (double) MAX_FACES / Tube.SIDES / gapsU.length
                : Math.sqrt((double) MAX_FACES / gapsU.length / gapsV.length);
        int steps = Math.clamp((int) most, 1, resolution);
        double[][] u = interpolation.weights(gapsU, closedU, steps);
        double[][] v = interpolation.weights(gapsV, closedV, steps);
        List<Vector3f> places = blend(u, v);
        return isCurve() ? Tube.along(places, closedU, radius)
                : new PolygonMesh(places, connect(u.length, v.length));
    }

    private List<Face> connect(int columns, int rows) {
        return QuadGrid.connect(0, columns, rows, QuadGrid.lines(0, 1, closedU ? columns : columns - 1),
                QuadGrid.lines(0, 1, closedV ? rows : rows - 1));
    }

    // ---- Between the points -----------------------------------------------------------------

    /** Averages of the points, row by row: one for each combination of the weights of the columns and of the rows. */
    List<Vector3f> blend(double[][] u, double[][] v) {
        double[][][] inRows = new double[rows()][u.length][3];
        for (int row = 0; row < inRows.length; row++) {
            for (int i = 0; i < u.length; i++) {
                for (int column = 0; column < columns; column++) {
                    Vector3f point = point(row, column);
                    inRows[row][i][0] += u[i][column] * point.x();
                    inRows[row][i][1] += u[i][column] * point.y();
                    inRows[row][i][2] += u[i][column] * point.z();
                }
            }
        }
        List<Vector3f> places = new ArrayList<>(u.length * v.length);
        for (double[] weights : v) {
            for (int i = 0; i < u.length; i++) {
                double x = 0;
                double y = 0;
                double z = 0;
                for (int row = 0; row < inRows.length; row++) {
                    x += weights[row] * inRows[row][i][0];
                    y += weights[row] * inRows[row][i][1];
                    z += weights[row] * inRows[row][i][2];
                }
                places.add(new Vector3f((float) x, (float) y, (float) z));
            }
        }
        return places;
    }

    /** How far it is from each column to the next, for {@link Interpolation#weights}. */
    double[] gapsU() {
        double[] gaps = new double[closedU ? columns : columns - 1];
        for (int column = 0; column < gaps.length; column++) {
            for (int row = 0; row < rows(); row++) {
                gaps[column] += gap(point(row, column), point(row, (column + 1) % columns)) / rows();
            }
        }
        return gaps;
    }

    /** How far it is from each row to the next. */
    double[] gapsV() {
        double[] gaps = new double[closedV ? rows() : rows() - 1];
        for (int row = 0; row < gaps.length; row++) {
            for (int column = 0; column < columns; column++) {
                gaps[row] += gap(point(row, column), point((row + 1) % rows(), column)) / columns;
            }
        }
        return gaps;
    }

    /** With the root of the distance, a line makes no loops where points are close together ("centripetal"). */
    private static double gap(Vector3f a, Vector3f b) {
        return Math.max(Math.sqrt(b.subtract(a).length()), 1e-6);
    }

    private Vector3f point(int row, int column) {
        return points.get(row * columns + column);
    }

    // ---- Changing ---------------------------------------------------------------------------

    /** Copy with some values changed: {@code spline.with(d -> d.resolution = 20)}. */
    public Spline with(Consumer<Draft> change) {
        Draft draft = new Draft(this);
        change.accept(draft);
        return new Spline(draft.columns, draft.points, draft.interpolation, draft.resolution, draft.closedU,
                draft.closedV, draft.radius);
    }

    /** Editable copy used by {@link #with}. */
    public static final class Draft {
        public int columns;
        public List<Vector3f> points;
        public Interpolation interpolation;
        public int resolution;
        public boolean closedU;
        public boolean closedV;
        public float radius;

        private Draft(Spline spline) {
            columns = spline.columns;
            points = spline.points;
            interpolation = spline.interpolation;
            resolution = spline.resolution;
            closedU = spline.closedU;
            closedV = spline.closedV;
            radius = spline.radius;
        }
    }
}
