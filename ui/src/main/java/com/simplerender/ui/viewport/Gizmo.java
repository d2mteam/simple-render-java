package com.simplerender.ui.viewport;

import com.simplerender.math.Vector3f;
import com.simplerender.scene.ViewMapping;
import com.simplerender.scene.ViewMapping.Point;
import com.simplerender.ui.viewport.Transformation.Axis;
import com.simplerender.ui.viewport.Transformation.Kind;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.DoubleFunction;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.shape.StrokeLineCap;

/**
 * Handles around the selection that can be dragged, like Blender's: arrows move it along an axis, boxes scale it and
 * rings turn it. They have the same size on the screen wherever the selection is. Draws them, and finds the one at the
 * mouse.
 */
final class Gizmo {
    /**
     * Something that can be dragged.
     *
     * @param axis {@code null} for the small circle, which moves freely, and for the large one, which turns around the
     *             view or scales evenly
     */
    record Handle(Kind kind, Axis axis) {
    }

    private enum End {
        NONE, ARROW, BOX
    }

    /**
     * A handle in the picture.
     *
     * @param line     what can be taken
     * @param behind   the far side of a ring, which is only hinted at
     * @param nearness what is drawn over what: larger is closer to the viewer
     */
    private record Drawn(Handle handle, List<Point> line, List<Point> behind, End end, float nearness) {
    }

    /** All sizes are pixels. */
    static final double RING = 70.0;
    private static final double OUTER_RING = 86.0;
    private static final double INNER_RING = 8.0;
    private static final double GAP = 17.0; // from the centre to where arrows and boxes begin
    private static final double CLICK_RADIUS = 8.0;
    /** How much closer to the mouse a ring has to be than an arrow or a box, which often lie across it. */
    private static final double RING_PENALTY = 2.0;
    private static final double WIDTH = 2.4;
    private static final int STEPS = 48;
    /** An axis that points at the viewer more than this has no arrow and no box: they would only be dots. */
    private static final float TOO_STEEP = 0.95f;
    /** The far side of a ring begins a little behind the middle, so that the near one is never less than half. */
    private static final double FAR_SIDE = 0.2;
    private static final Color FREE = Color.web("#e4e6ea");
    private static final Color SHADOW = Color.color(0, 0, 0, 0.5);

    private final ViewMapping view;
    private final Vector3f center;
    private final List<Drawn> handles = new ArrayList<>(); // the closest ones last

    /** @param kinds what there are handles for */
    Gizmo(ViewMapping view, Vector3f center, Set<Kind> kinds) {
        this.view = view;
        this.center = center;
        if (view.project(center).isEmpty()) {
            return; // behind the camera
        }
        boolean rings = kinds.contains(Kind.ROTATE);
        boolean alone = kinds.size() == 1;
        Vector3f toViewer = Dial.toViewer(view, center);
        for (Axis axis : List.of(Axis.X, Axis.Y, Axis.Z)) {
            float nearness = axis.direction().dot(toViewer);
            if (rings) {
                addRing(axis, nearness);
            }
            if (Math.abs(nearness) > TOO_STEEP) {
                continue;
            }
            if (kinds.contains(Kind.SCALE)) {
                addStraight(new Handle(Kind.SCALE, axis), GAP, alone ? 70.0 : 46.0, End.BOX, nearness);
            }
            if (kinds.contains(Kind.MOVE)) {
                addStraight(new Handle(Kind.MOVE, axis), alone ? GAP : RING + 5, alone ? 88.0 : 118.0, End.ARROW,
                        nearness);
            }
        }
        if (rings || kinds.contains(Kind.SCALE)) {
            addCircle(new Handle(rings ? Kind.ROTATE : Kind.SCALE, null), OUTER_RING);
        }
        if (kinds.contains(Kind.MOVE)) {
            addCircle(new Handle(Kind.MOVE, null), INNER_RING);
        }
        handles.sort(Comparator.comparingDouble(Drawn::nearness));
    }

    private void addStraight(Handle handle, double from, double to, End end, float nearness) {
        DoubleFunction<Vector3f> place = pixels ->
                center.add(handle.axis().direction().scale((float) (pixels * view.pixelSizeAt(center))));
        handles.add(new Drawn(handle, points(from, to, 1, place), List.of(), end, nearness));
    }

    /** @param nearness of the axis: 0 if the ring is seen from its edge */
    private void addRing(Axis axis, float nearness) {
        float radius = (float) (RING * view.pixelSizeAt(center));
        Vector3f front = Dial.front(view, center, axis.direction()).scale(radius);
        Vector3f next = axis.direction().cross(front);
        DoubleFunction<Vector3f> place = angle ->
                center.add(front.scale((float) Math.cos(angle))).add(next.scale((float) Math.sin(angle)));
        double depth = Math.sqrt(Math.max(1.0 - nearness * nearness, 0.0)); // of the ring, compared to its radius
        double border = depth <= FAR_SIDE ? Math.PI : Math.acos(-FAR_SIDE / depth);
        handles.add(new Drawn(new Handle(Kind.ROTATE, axis), points(-border, border, STEPS, place),
                points(border, 2 * Math.PI - border, STEPS, place), End.NONE, -0.01f)); // below what lies across it
    }

    /** Around the centre, always seen straight from the front. */
    private void addCircle(Handle handle, double pixels) {
        float radius = (float) (pixels * view.pixelSizeAt(center));
        Vector3f right = view.camera().screenRight().scale(radius);
        Vector3f up = view.camera().screenUp().scale(radius);
        handles.add(new Drawn(handle, points(0, 2 * Math.PI, STEPS, angle ->
                center.add(right.scale((float) Math.cos(angle))).add(up.scale((float) Math.sin(angle)))),
                List.of(), End.NONE, 0.01f));
    }

    private List<Point> points(double from, double to, int steps, DoubleFunction<Vector3f> place) {
        List<Point> points = new ArrayList<>();
        for (int i = 0; i <= steps; i++) {
            view.project(place.apply(from + (to - from) * i / steps)).ifPresent(points::add);
        }
        return points;
    }

    // ---- Finding ----------------------------------------------------------------------------

    /** The handle closest to a pixel, if it is close enough to be meant. Nothing covers the small circle. */
    Optional<Handle> handleAt(double x, double y) {
        Handle free = new Handle(Kind.MOVE, null);
        boolean inside = view.project(center).filter(middle ->
                Math.hypot(middle.x() - x, middle.y() - y) <= INNER_RING).isPresent();
        if (inside && handles.stream().anyMatch(drawn -> drawn.handle().equals(free))) {
            return Optional.of(free);
        }
        return handles.stream().filter(drawn -> pixels(drawn, x, y) <= CLICK_RADIUS)
                .min(Comparator.comparingDouble(drawn -> pixels(drawn, x, y))).map(Drawn::handle);
    }

    /** How far a handle is from a pixel. */
    private static double pixels(Drawn drawn, double x, double y) {
        double closest = Double.MAX_VALUE;
        for (int i = 0; i + 1 < drawn.line().size(); i++) {
            Point a = drawn.line().get(i);
            Point b = drawn.line().get(i + 1);
            double dx = b.x() - a.x();
            double dy = b.y() - a.y();
            double squared = dx * dx + dy * dy;
            double t = squared == 0.0 ? 0.0 : Math.clamp(((x - a.x()) * dx + (y - a.y()) * dy) / squared, 0.0, 1.0);
            closest = Math.min(closest, Math.hypot(a.x() + dx * t - x, a.y() + dy * t - y));
        }
        return closest + (drawn.end() == End.NONE ? RING_PENALTY : 0.0);
    }

    // ---- Drawing ----------------------------------------------------------------------------

    /** @param highlighted the handle at the mouse, or {@code null} */
    void draw(GraphicsContext gc, Handle highlighted) {
        gc.setLineCap(StrokeLineCap.ROUND);
        for (Drawn drawn : handles) {
            stroke(gc, drawn.behind(), color(drawn.handle()).deriveColor(0, 1, 1, 0.22), WIDTH - 1);
        }
        for (Drawn drawn : handles) {
            draw(gc, drawn, drawn.handle().equals(highlighted));
        }
        gc.setLineCap(StrokeLineCap.SQUARE);
    }

    /** Draws only the handle that is being dragged. */
    void drawOnly(GraphicsContext gc, Handle held) {
        handles.removeIf(drawn -> !drawn.handle().equals(held));
        draw(gc, held);
    }

    private static Color color(Handle handle) {
        return handle.axis() == null ? FREE : handle.axis().color();
    }

    private static void draw(GraphicsContext gc, Drawn drawn, boolean highlighted) {
        Color color = highlighted ? color(drawn.handle()).interpolate(Color.WHITE, 0.55) : color(drawn.handle());
        double width = highlighted ? WIDTH + 1.4 : drawn.handle().axis() == null ? WIDTH - 0.8 : WIDTH;
        List<Point> line = drawn.line();
        stroke(gc, line, SHADOW, width + 1.6);
        stroke(gc, line, color, width);
        if (drawn.end() == End.NONE || line.size() < 2) {
            return;
        }
        Point tip = line.getLast();
        double length = Math.hypot(tip.x() - line.getFirst().x(), tip.y() - line.getFirst().y());
        double dx = length == 0.0 ? 0.0 : (tip.x() - line.getFirst().x()) / length;
        double dy = length == 0.0 ? 0.0 : (tip.y() - line.getFirst().y()) / length;
        // From the tip: along the line, and to the side.
        double[][] corners = drawn.end() == End.BOX ? new double[][] { { 5, 5 }, { 5, -5 }, { -5, -5 }, { -5, 5 } }
                : new double[][] { { 6, 0 }, { -9, 6 }, { -9, -6 } };
        double[] x = new double[corners.length];
        double[] y = new double[corners.length];
        for (int i = 0; i < corners.length; i++) {
            x[i] = tip.x() + dx * corners[i][0] - dy * corners[i][1];
            y[i] = tip.y() + dy * corners[i][0] + dx * corners[i][1];
        }
        gc.setStroke(SHADOW);
        gc.setLineWidth(1.6);
        gc.strokePolygon(x, y, x.length);
        gc.setFill(color);
        gc.fillPolygon(x, y, x.length);
    }

    private static void stroke(GraphicsContext gc, List<Point> line, Color color, double width) {
        gc.setStroke(color);
        gc.setLineWidth(width);
        gc.strokePolyline(line.stream().mapToDouble(Point::x).toArray(), line.stream().mapToDouble(Point::y).toArray(),
                line.size());
    }
}
