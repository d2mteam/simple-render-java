package com.simplerender.ui.nodes;

import com.simplerender.asset.node.NodeGraph;
import com.simplerender.asset.node.NodeLink;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.LongFunction;
import javafx.geometry.Point2D;
import javafx.scene.Group;
import javafx.scene.paint.Color;
import javafx.scene.shape.CubicCurve;

/** Draws the links of the graph as cubic Bézier curves, and finds the ones a knife stroke crosses. */
final class LinkLayer extends Group {
    private static final int SEGMENTS = 24;
    private static final Color NORMAL = Color.web("#8a8a8a");
    private static final Color STRONG = Color.web("#d8d8d8");
    private static final Color CUT = Color.web("#ff5a4a");

    private final Map<NodeLink, CubicCurve> curves = new HashMap<>();

    /** A curve that leaves {@code from} to the right and arrives at {@code to} from the left. */
    static CubicCurve curve(Point2D from, Point2D to) {
        double reach = Math.max(40, Math.abs(to.getX() - from.getX()) * 0.45);
        CubicCurve curve = new CubicCurve(from.getX(), from.getY(), from.getX() + reach, from.getY(),
                to.getX() - reach, to.getY(), to.getX(), to.getY());
        curve.setFill(null);
        curve.setStrokeWidth(2.2);
        curve.setMouseTransparent(true);
        return curve;
    }

    /**
     * Draws every link again.
     *
     * @param hidden   a link that is being pulled off and shown by the preview instead; may be {@code null}
     * @param strong   ids of the nodes whose links are drawn brighter (the selected ones)
     */
    void draw(NodeGraph graph, LongFunction<NodeView> views, NodeLink hidden, Set<Long> strong) {
        getChildren().clear();
        curves.clear();
        for (NodeLink link : graph.links()) {
            NodeView from = views.apply(link.fromNode());
            NodeView to = views.apply(link.toNode());
            if (link.equals(hidden) || from == null || to == null) {
                continue;
            }
            CubicCurve curve = curve(from.socketPoint(link.fromSocket(), true), to.socketPoint(link.toSocket(), false));
            curve.setStroke(strong.contains(link.fromNode()) || strong.contains(link.toNode()) ? STRONG : NORMAL);
            curves.put(link, curve);
            getChildren().add(curve);
        }
    }

    /** Paints the links red that the knife would cut. */
    void markCut(Set<NodeLink> cut) {
        curves.forEach((link, curve) -> {
            if (cut.contains(link)) {
                curve.setStroke(CUT);
            }
        });
    }

    /** The links whose curve crosses the straight line from {@code a} to {@code b}. */
    List<NodeLink> crossing(Point2D a, Point2D b) {
        List<NodeLink> hit = new ArrayList<>();
        curves.forEach((link, curve) -> {
            Point2D previous = at(curve, 0);
            for (int i = 1; i <= SEGMENTS; i++) {
                Point2D next = at(curve, i / (double) SEGMENTS);
                if (intersect(a, b, previous, next)) {
                    hit.add(link);
                    return;
                }
                previous = next;
            }
        });
        return hit;
    }

    private static Point2D at(CubicCurve c, double t) {
        double u = 1 - t;
        return new Point2D(
                u * u * u * c.getStartX() + 3 * u * u * t * c.getControlX1() + 3 * u * t * t * c.getControlX2()
                        + t * t * t * c.getEndX(),
                u * u * u * c.getStartY() + 3 * u * u * t * c.getControlY1() + 3 * u * t * t * c.getControlY2()
                        + t * t * t * c.getEndY());
    }

    private static boolean intersect(Point2D a, Point2D b, Point2D c, Point2D d) {
        return side(a, b, c) * side(a, b, d) < 0 && side(c, d, a) * side(c, d, b) < 0;
    }

    private static double side(Point2D from, Point2D to, Point2D point) {
        return (to.getX() - from.getX()) * (point.getY() - from.getY())
                - (to.getY() - from.getY()) * (point.getX() - from.getX());
    }
}
