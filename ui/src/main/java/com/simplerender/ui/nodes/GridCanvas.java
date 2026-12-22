package com.simplerender.ui.nodes;

import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

/** The dark grid behind the nodes. It follows the pan and zoom of the editor. */
final class GridCanvas extends Canvas {
    private static final double MINOR = 20;
    private static final double MAJOR = 100;

    private double panX;
    private double panY;
    private double zoom = 1;

    @Override
    public boolean isResizable() {
        return true;
    }

    @Override
    public double prefWidth(double height) {
        return 0;
    }

    @Override
    public double prefHeight(double width) {
        return 0;
    }

    @Override
    public void resize(double width, double height) {
        setWidth(width);
        setHeight(height);
        draw();
    }

    void show(double panX, double panY, double zoom) {
        this.panX = panX;
        this.panY = panY;
        this.zoom = zoom;
        draw();
    }

    private void draw() {
        GraphicsContext g = getGraphicsContext2D();
        g.setFill(Color.web("#1d1d1f"));
        g.fillRect(0, 0, getWidth(), getHeight());
        g.setLineWidth(1);
        if (MINOR * zoom >= 8) {
            lines(g, MINOR, Color.web("#252528"));
        }
        lines(g, MAJOR, Color.web("#2d2d31"));
    }

    private void lines(GraphicsContext g, double spacing, Color color) {
        g.setStroke(color);
        double step = spacing * zoom;
        for (double x = wrap(panX, step); x < getWidth(); x += step) {
            g.strokeLine(Math.floor(x) + 0.5, 0, Math.floor(x) + 0.5, getHeight());
        }
        for (double y = wrap(panY, step); y < getHeight(); y += step) {
            g.strokeLine(0, Math.floor(y) + 0.5, getWidth(), Math.floor(y) + 0.5);
        }
    }

    private static double wrap(double value, double step) {
        double rest = value % step;
        return rest < 0 ? rest + step : rest;
    }
}
