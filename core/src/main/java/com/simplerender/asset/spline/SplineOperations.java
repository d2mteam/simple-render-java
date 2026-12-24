package com.simplerender.asset.spline;

import com.simplerender.asset.polygon.Edited;
import com.simplerender.asset.polygon.MeshSelection;
import com.simplerender.asset.polygon.MeshSelection.Kind;
import com.simplerender.math.Vector3f;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.IntPredicate;
import java.util.stream.IntStream;

/**
 * The changes that can be made to the control points of a curve or patch in Edit Mode, except moving them. Each one
 * returns the new spline with what is selected afterwards, or nothing if it cannot be done with this selection.
 *
 * <p>A patch stays a grid, so only whole rows and columns come and go. What can be done with columns is written down
 * only once: for the rows, the patch is turned so that they are columns.
 */
public final class SplineOperations {
    private interface Change {
        Optional<Edited<Spline>> apply(Spline spline, Set<Integer> selected);
    }

    private SplineOperations() {
    }

    // ---- Extrude ----------------------------------------------------------------------------

    /** Doubles the end of a curve, or the side of a patch, that has the selected points. The copy has to be moved. */
    public static Optional<Edited<Spline>> extrude(Spline spline, MeshSelection selection) {
        return extrudeColumn(spline, selection.elements())
                .or(() -> withRows(spline, selection.elements(), SplineOperations::extrudeColumn));
    }

    private static Optional<Edited<Spline>> extrudeColumn(Spline spline, Set<Integer> selected) {
        int columns = spline.columns();
        IntPredicate onlySelected = column -> selected.stream().allMatch(point -> point % columns == column);
        if (selected.isEmpty() || spline.closedU() || !onlySelected.test(0) && !onlySelected.test(columns - 1)) {
            return Optional.empty();
        }
        int end = onlySelected.test(0) ? 0 : columns - 1;
        List<Vector3f> points = new ArrayList<>();
        Set<Integer> copies = new HashSet<>();
        for (int i = 0; i < spline.points().size(); i++) {
            points.add(spline.points().get(i));
            if (i % columns == end) {
                copies.add(end == 0 ? points.size() - 1 : points.size()); // the outer one of the two
                points.add(spline.points().get(i));
            }
        }
        return Optional.of(edited(spline, columns + 1, points, copies));
    }

    // ---- Delete -----------------------------------------------------------------------------

    /** Takes away the selected points of a curve, or the rows and columns of a patch that are selected completely. */
    public static Optional<Edited<Spline>> delete(Spline spline, MeshSelection selection) {
        int columns = spline.columns();
        int rows = spline.rows();
        Set<Integer> selected = selection.elements();
        List<Integer> keptColumns = IntStream.range(0, columns).filter(column -> IntStream.range(0, rows)
                .anyMatch(row -> !selected.contains(row * columns + column))).boxed().toList();
        List<Integer> keptRows = IntStream.range(0, rows).filter(row -> spline.isCurve() || IntStream.range(0, columns)
                .anyMatch(column -> !selected.contains(row * columns + column))).boxed().toList();
        int count = keptColumns.size() * keptRows.size();
        if (count == columns * rows || keptColumns.size() < 2 || !spline.isCurve() && keptRows.size() < 2) {
            return Optional.empty();
        }
        List<Vector3f> points = new ArrayList<>();
        for (int row : keptRows) {
            for (int column : keptColumns) {
                points.add(spline.points().get(row * columns + column));
            }
        }
        return Optional.of(edited(spline, keptColumns.size(), points, Set.of()));
    }

    // ---- Subdivide --------------------------------------------------------------------------

    /** Puts a new point, row or column in the middle between selected neighbours, and selects it too. */
    public static Optional<Edited<Spline>> subdivide(Spline spline, MeshSelection selection) {
        Optional<Edited<Spline>> columns = splitColumns(spline, selection.elements());
        Edited<Spline> before = columns.orElse(new Edited<>(spline, selection));
        return withRows(before.shape(), before.selection().elements(), SplineOperations::splitColumns)
                .or(() -> columns);
    }

    private static Optional<Edited<Spline>> splitColumns(Spline spline, Set<Integer> selected) {
        int columns = spline.columns();
        // A new point on the line keeps its form. If the line passes its points by, the middle between two has to do.
        Interpolation way = spline.interpolation().passesThroughPoints() ? spline.interpolation()
                : Interpolation.LINEAR;
        double[][] halves = way.weights(spline.gapsU(), spline.closedU(), 2);
        double[][] sameRows = Interpolation.LINEAR.weights(spline.gapsV(), spline.closedV(), 1);
        List<Vector3f> places = spline.blend(halves, sameRows); // in every row the points and what is between them

        boolean[] split = new boolean[columns]; // the gap after each column
        for (int point : selected) {
            int column = point % columns;
            boolean hasNext = column + 1 < columns || spline.closedU();
            split[column] |= hasNext && selected.contains(next(point, columns));
        }
        List<Vector3f> points = new ArrayList<>();
        Set<Integer> newSelected = new HashSet<>();
        for (int i = 0; i < spline.points().size(); i++) {
            if (selected.contains(i)) {
                newSelected.add(points.size());
            }
            points.add(spline.points().get(i));
            if (split[i % columns]) {
                if (selected.contains(i) && selected.contains(next(i, columns))) {
                    newSelected.add(points.size());
                }
                points.add(places.get(i / columns * halves.length + i % columns * 2 + 1));
            }
        }
        int newColumns = points.size() / spline.rows();
        return newColumns == columns ? Optional.empty()
                : Optional.of(edited(spline, newColumns, points, newSelected));
    }

    /** The next point in a row; after the last one comes the first again. */
    private static int next(int point, int columns) {
        return (point + 1) % columns == 0 ? point + 1 - columns : point + 1;
    }

    // ---- Helpers ----------------------------------------------------------------------------

    private static Edited<Spline> edited(Spline spline, int columns, List<Vector3f> points, Set<Integer> selected) {
        return new Edited<>(spline.with(d -> {
            d.columns = columns;
            d.points = points;
        }), new MeshSelection(Kind.VERTEX, selected));
    }

    /** Applies a change of columns to the rows of a patch. */
    private static Optional<Edited<Spline>> withRows(Spline spline, Set<Integer> selected, Change change) {
        return spline.isCurve() ? Optional.empty()
                : change.apply(turned(spline), turned(spline, selected)).map(result -> new Edited<>(
                        turned(result.shape()), new MeshSelection(Kind.VERTEX,
                                turned(result.shape(), result.selection().elements()))));
    }

    /** The same patch with its rows as columns. */
    private static Spline turned(Spline spline) {
        List<Vector3f> points = new ArrayList<>();
        for (int column = 0; column < spline.columns(); column++) {
            for (int row = 0; row < spline.rows(); row++) {
                points.add(spline.points().get(row * spline.columns() + column));
            }
        }
        return spline.with(d -> {
            d.columns = spline.rows();
            d.points = points;
            d.closedU = spline.closedV();
            d.closedV = spline.closedU();
        });
    }

    /** The numbers that points of a patch have after it was turned. */
    private static Set<Integer> turned(Spline spline, Set<Integer> points) {
        Set<Integer> turned = new HashSet<>();
        for (int point : points) {
            turned.add(point % spline.columns() * spline.rows() + point / spline.columns());
        }
        return turned;
    }
}
