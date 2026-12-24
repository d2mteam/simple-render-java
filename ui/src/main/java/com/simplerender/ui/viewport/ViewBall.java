package com.simplerender.ui.viewport;

import com.simplerender.math.Vector3f;
import com.simplerender.scene.CameraSnapshot;
import com.simplerender.ui.viewport.Transformation.Axis;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import javafx.event.EventHandler;
import javafx.geometry.VPos;
import javafx.scene.Node;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;

/**
 * The axes of the world in a corner of the picture, as the camera sees them. Dragging them turns the view, and a click
 * on the end of one looks at the scene from there, like in Blender.
 */
final class ViewBall {
    /** What it does with the camera. */
    interface Navigation {
        /** The mouse has taken the ball. */
        void begin();

        /** Turns the view by a movement of the mouse in pixels, or shifts it sideways. */
        void turn(double dx, double dy, boolean shift);

        /** Looks at the scene from the side that a unit vector points to. */
        void lookFrom(Vector3f direction);
    }

    /** One end of an axis; {@code nearness} is 1 if it points at the viewer. */
    private record End(Axis axis, boolean positive, double x, double y, double nearness) {
        Vector3f direction() {
            return axis.direction().scale(positive ? 1.0f : -1.0f);
        }
    }

    private static final double SIZE = 96.0; // pixels, like those below
    private static final double REACH = 35.0; // from the middle to the ends
    private static final double END = 9.0;
    private static final double CLICK = 3.0; // the most that the mouse may move for a click
    /** An axis that points at the viewer this much is already looked along; a click shows the other side. */
    private static final double FACING = 0.999;
    private static final Font LETTERS = Font.font("System", FontWeight.BOLD, 11);
    private static final Color SHADED = Color.web("#26282b");

    private final Canvas canvas = new Canvas(SIZE, SIZE);
    private final Navigation navigation;
    private List<End> ends = List.of(); // the closest ones last
    private double startX;
    private double startY;
    private double lastX;
    private double lastY;
    private boolean dragged;

    ViewBall(Navigation navigation) {
        this.navigation = navigation;
        // Other buttons mean the same as beside the ball.
        canvas.setOnMousePressed(primary(event -> {
            startX = event.getX();
            startY = event.getY();
            dragged = false;
            navigation.begin();
        }));
        canvas.setOnMouseDragged(primary(event -> {
            dragged |= Math.hypot(event.getX() - startX, event.getY() - startY) > CLICK;
            if (dragged) {
                navigation.turn(event.getX() - lastX, event.getY() - lastY, event.isShiftDown());
            }
        }));
        canvas.setOnMouseReleased(primary(event -> {
            if (!dragged) {
                endAtMouse().ifPresent(end -> navigation.lookFrom(
                        end.direction().scale(end.nearness() > FACING ? -1.0f : 1.0f)));
            }
        }));
        canvas.setOnMouseMoved(this::remember);
    }

    private EventHandler<MouseEvent> primary(EventHandler<MouseEvent> handler) {
        return event -> {
            if (event.getButton() == MouseButton.PRIMARY) {
                handler.handle(event);
                event.consume();
            }
            remember(event);
        };
    }

    private void remember(MouseEvent event) {
        lastX = event.getX();
        lastY = event.getY();
    }

    Node node() {
        return canvas;
    }

    private Optional<End> endAtMouse() {
        return ends.reversed().stream().filter(end -> Math.hypot(end.x() - lastX, end.y() - lastY) <= END + 1)
                .findFirst();
    }

    /** Draws the axes as {@code camera} sees them. */
    void show(CameraSnapshot camera) {
        ends = ends(camera);
        GraphicsContext gc = canvas.getGraphicsContext2D();
        gc.clearRect(0, 0, SIZE, SIZE);
        if (canvas.isHover()) {
            gc.setFill(Color.color(1, 1, 1, 0.12));
            gc.fillOval(0, 0, SIZE, SIZE);
        }
        End atMouse = canvas.isHover() ? endAtMouse().orElse(null) : null;
        gc.setFont(LETTERS);
        gc.setTextAlign(TextAlignment.CENTER);
        gc.setTextBaseline(VPos.CENTER);
        for (End end : ends) {
            Color color = end.axis().color().interpolate(SHADED, 0.25 * (1.0 - end.nearness()));
            if (end.positive()) {
                gc.setStroke(color);
                gc.setLineWidth(2.5);
                gc.strokeLine(SIZE / 2, SIZE / 2, end.x(), end.y());
            }
            gc.setFill(end.positive() ? color : color.interpolate(SHADED, 0.7));
            gc.fillOval(end.x() - END, end.y() - END, 2 * END, 2 * END);
            gc.setStroke(end == atMouse ? Color.WHITE : color);
            gc.setLineWidth(1.5);
            gc.strokeOval(end.x() - END, end.y() - END, 2 * END, 2 * END);
            if (end.positive() || end == atMouse) {
                gc.setFill(end.positive() ? SHADED : Color.WHITE);
                gc.fillText((end.positive() ? "" : "-") + end.axis().name(), end.x(), end.y());
            }
        }
    }

    private static List<End> ends(CameraSnapshot camera) {
        List<End> ends = new ArrayList<>();
        for (Axis axis : List.of(Axis.X, Axis.Y, Axis.Z)) {
            for (int side : new int[] { 1, -1 }) {
                Vector3f way = axis.direction().scale(side);
                ends.add(new End(axis, side == 1, SIZE / 2 + way.dot(camera.screenRight()) * REACH,
                        SIZE / 2 - way.dot(camera.screenUp()) * REACH, -way.dot(camera.forward())));
            }
        }
        ends.sort(Comparator.comparingDouble(End::nearness));
        return ends;
    }
}
