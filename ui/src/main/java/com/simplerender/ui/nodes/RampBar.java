package com.simplerender.ui.nodes;

import com.simplerender.asset.node.NodeValue.Ramp;
import com.simplerender.math.Vector3f;
import com.simplerender.ui.widget.Colors;
import java.util.List;
import java.util.function.IntConsumer;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.input.MouseEvent;
import javafx.scene.paint.Color;

/** The gradient of a colour ramp with a marker under every stop. Press a marker to select it, drag to move it. */
final class RampBar extends Canvas {
    private static final double BAR_HEIGHT = 16;
    private static final double MARKER_HEIGHT = 11;
    private static final double GRAB_DISTANCE = 7;

    private Ramp ramp = Ramp.DEFAULT;
    private int selected;

    /** Both callbacks get the index of a stop; {@code selecting} on press, {@code moving} with the new position. */
    RampBar(IntConsumer selecting, MovedStop moving, Runnable done) {
        getStyleClass().add("node-widget");
        setHeight(BAR_HEIGHT + MARKER_HEIGHT);
        int[] grabbed = { -1 };
        addEventHandler(MouseEvent.MOUSE_PRESSED, event -> {
            grabbed[0] = nearest(event.getX());
            if (grabbed[0] >= 0) {
                selecting.accept(grabbed[0]);
            }
            event.consume();
        });
        addEventHandler(MouseEvent.MOUSE_DRAGGED, event -> {
            if (grabbed[0] >= 0) {
                grabbed[0] = moving.move(grabbed[0], Math.clamp(event.getX() / getWidth(), 0.0, 1.0));
            }
            event.consume();
        });
        addEventHandler(MouseEvent.MOUSE_RELEASED, event -> {
            if (grabbed[0] >= 0) {
                done.run();
            }
            grabbed[0] = -1;
            event.consume();
        });
    }

    /** Moves a stop and returns its index afterwards (stops stay sorted). */
    interface MovedStop {
        int move(int index, double position);
    }

    void show(Ramp ramp, int selected) {
        this.ramp = ramp;
        this.selected = selected;
        draw();
    }

    @Override
    public boolean isResizable() {
        return true;
    }

    @Override
    public double prefWidth(double height) {
        return 0;
    }

    @Override
    public double maxWidth(double height) {
        return Double.MAX_VALUE;
    }

    @Override
    public double prefHeight(double width) {
        return BAR_HEIGHT + MARKER_HEIGHT;
    }

    @Override
    public void resize(double width, double height) {
        setWidth(width);
        draw();
    }

    private int nearest(double x) {
        int best = -1;
        double distance = GRAB_DISTANCE;
        List<Ramp.Stop> stops = ramp.stops();
        for (int i = 0; i < stops.size(); i++) {
            double away = Math.abs(stops.get(i).position() * getWidth() - x);
            if (away <= distance) {
                best = i;
                distance = away;
            }
        }
        return best;
    }

    private void draw() {
        GraphicsContext g = getGraphicsContext2D();
        g.clearRect(0, 0, getWidth(), getHeight());
        for (int x = 0; x < getWidth(); x++) {
            g.setFill(Colors.toUi(sample(ramp, x / Math.max(1.0, getWidth() - 1))));
            g.fillRect(x, 0, 1, BAR_HEIGHT);
        }
        g.setStroke(Color.web("#141516"));
        g.strokeRect(0.5, 0.5, getWidth() - 1, BAR_HEIGHT - 1);
        for (int i = 0; i < ramp.stops().size(); i++) {
            double x = ramp.stops().get(i).position() * getWidth();
            g.setFill(i == selected ? Color.WHITE : Color.web("#8a8f96"));
            g.setStroke(Color.web("#141516"));
            double[] xs = { x, x - 4.5, x + 4.5 };
            double[] ys = { BAR_HEIGHT, BAR_HEIGHT + MARKER_HEIGHT, BAR_HEIGHT + MARKER_HEIGHT };
            g.fillPolygon(xs, ys, 3);
            g.strokePolygon(xs, ys, 3);
        }
    }

    /** The ramp's colour at a position, as the node documents it: only used to draw the bar. */
    static Vector3f sample(Ramp ramp, double position) {
        List<Ramp.Stop> stops = ramp.stops();
        if (position <= stops.getFirst().position()) {
            return stops.getFirst().color();
        }
        for (int i = 0; i + 1 < stops.size(); i++) {
            Ramp.Stop a = stops.get(i);
            Ramp.Stop b = stops.get(i + 1);
            if (position < b.position()) {
                if (ramp.interpolation().equals("Constant")) {
                    return a.color();
                }
                float t = (float) ((position - a.position()) / Math.max(1e-6, b.position() - a.position()));
                t = ramp.interpolation().equals("Ease") ? t * t * (3 - 2 * t) : t;
                return new Vector3f(a.color().x() + (b.color().x() - a.color().x()) * t,
                        a.color().y() + (b.color().y() - a.color().y()) * t,
                        a.color().z() + (b.color().z() - a.color().z()) * t);
            }
        }
        return stops.getLast().color();
    }
}
