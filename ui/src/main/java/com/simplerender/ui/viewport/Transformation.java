package com.simplerender.ui.viewport;

import com.simplerender.math.Matrix4f;
import com.simplerender.math.Ray;
import com.simplerender.math.Rotations;
import com.simplerender.math.Vector3f;
import com.simplerender.scene.SceneObject;
import com.simplerender.scene.Transform;
import com.simplerender.scene.ViewMapping;
import com.simplerender.ui.edit.NumberText;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * A move, rotation or scaling that is in progress, like G, R and S in Blender: the mouse sets the
 * amount, X Y Z limit it to a world axis, typed digits set it exactly.
 *
 * <p>Always computed from the objects as they were at the start, so going back and forth does not
 * add up rounding errors. Several objects turn and scale around their common centre.
 */
final class Transformation {
    enum Kind {
        MOVE("Move"), ROTATE("Rotate"), SCALE("Scale");

        private final String label;

        Kind(String label) {
            this.label = label;
        }

        String label() {
            return label;
        }
    }

    enum Axis {
        X(new Vector3f(1, 0, 0)), Y(new Vector3f(0, 1, 0)), Z(new Vector3f(0, 0, 1));

        private final Vector3f direction;

        Axis(Vector3f direction) {
            this.direction = direction;
        }

        Vector3f direction() {
            return direction;
        }
    }

    /** Scaling is measured from the centre, but not closer than this, or a tiny start distance would blow it up. */
    private static final double MIN_SCALE_DISTANCE = 30.0;

    private final Kind kind;
    private final List<SceneObject> originals;
    private final ViewMapping view;
    private final Vector3f center;
    private final double startX;
    private final double startY;
    private double mouseX;
    private double mouseY;
    private Axis axis;
    private String typed = "";
    private double turned;      // degrees the mouse has gone around the centre on the screen
    private double lastAngle;

    Transformation(Kind kind, List<SceneObject> objects, ViewMapping view, double mouseX, double mouseY) {
        this.kind = kind;
        this.originals = List.copyOf(objects);
        this.view = view;
        this.startX = mouseX;
        this.startY = mouseY;
        this.mouseX = mouseX;
        this.mouseY = mouseY;
        Vector3f sum = Vector3f.ZERO;
        for (SceneObject object : objects) {
            sum = sum.add(object.transform().position());
        }
        this.center = sum.scale(1.0f / objects.size());
        this.lastAngle = screenAngle(mouseX, mouseY);
    }

    Kind kind() {
        return kind;
    }

    Vector3f center() {
        return center;
    }

    Optional<Axis> axis() {
        return Optional.ofNullable(axis);
    }

    List<SceneObject> originals() {
        return originals;
    }

    void mouseTo(double x, double y) {
        mouseX = x;
        mouseY = y;
        double angle = screenAngle(x, y);
        // The short way round, so that crossing 180 degrees is smooth.
        turned += Math.IEEEremainder(angle - lastAngle, 360.0);
        lastAngle = angle;
    }

    /** Pressing the key of the axis that is already set goes back to free movement. */
    void toggleAxis(Axis wanted) {
        axis = axis == wanted ? null : wanted;
    }

    /** Digits, a point or a minus sign: the exact amount. */
    void type(String text) {
        for (char c : text.toCharArray()) {
            if (c == '-') {
                typed = typed.startsWith("-") ? typed.substring(1) : "-" + typed;
            } else if (Character.isDigit(c) || c == '.' || c == ',') {
                typed += c;
            }
        }
    }

    void backspace() {
        typed = typed.isEmpty() ? typed : typed.substring(0, typed.length() - 1);
    }

    /** The objects with the transformation applied. */
    List<SceneObject> result() {
        List<SceneObject> moved = new ArrayList<>();
        switch (kind) {
            case MOVE -> {
                Vector3f delta = delta();
                originals.forEach(o -> moved.add(o.withTransform(o.transform().withPosition(
                        o.transform().position().add(delta)))));
            }
            case ROTATE -> {
                float[] turn = Rotations.axisAngle(rotationAxis(), degrees());
                originals.forEach(o -> moved.add(rotated(o, turn)));
            }
            case SCALE -> {
                double factor = factor();
                originals.forEach(o -> moved.add(scaled(o, factor)));
            }
        }
        return moved;
    }

    /** What the user sees in the status line while this goes on. */
    String describe() {
        String where = axis == null ? "" : " along " + axis;
        return switch (kind) {
            case MOVE -> {
                Vector3f d = delta();
                yield "Move" + where + ": " + NumberText.fixed(d.x(), 3) + "  " + NumberText.fixed(d.y(), 3) + "  "
                        + NumberText.fixed(d.z(), 3) + " m" + typedText();
            }
            case ROTATE -> "Rotate" + (axis == null ? " around the view" : where) + ": "
                    + NumberText.fixed(degrees(), 1) + "°" + typedText();
            case SCALE -> "Scale" + where + ": " + NumberText.fixed(factor(), 3) + "x" + typedText();
        };
    }

    // ---- The three kinds --------------------------------------------------------------------

    private Vector3f delta() {
        OptionalDouble exact = typedValue();
        if (exact.isPresent()) {
            return (axis == null ? Axis.X : axis).direction().scale((float) exact.getAsDouble());
        }
        if (axis == null) {
            return view.pointAtDepthOf(center, mouseX, mouseY).subtract(view.pointAtDepthOf(center, startX, startY));
        }
        return axis.direction().scale((float) (along(axis, mouseX, mouseY) - along(axis, startX, startY)));
    }

    /** How far along the axis (through the centre) the line of sight through a pixel comes closest to it. */
    private double along(Axis line, double x, double y) {
        Ray ray = view.rayThrough(x, y);
        Vector3f u = line.direction();
        Vector3f v = ray.direction();
        Vector3f toCenter = center.subtract(ray.origin());
        double b = u.dot(v);
        double denominator = 1.0 - b * b;
        if (denominator < 1e-6) {
            return 0.0; // looking along the axis: the mouse says nothing about the distance
        }
        return (b * v.dot(toCenter) - u.dot(toCenter)) / denominator;
    }

    private Vector3f rotationAxis() {
        return axis == null ? view.camera().forward().scale(-1.0f) : axis.direction();
    }

    private double degrees() {
        OptionalDouble exact = typedValue();
        if (exact.isPresent()) {
            return exact.getAsDouble();
        }
        // Counter-clockwise on the screen turns counter-clockwise around an axis that points at the viewer.
        boolean towardsViewer = rotationAxis().dot(view.camera().forward()) <= 0.0f;
        return towardsViewer ? turned : -turned;
    }

    private double factor() {
        OptionalDouble exact = typedValue();
        if (exact.isPresent()) {
            return exact.getAsDouble();
        }
        Optional<ViewMapping.Point> middle = view.project(center);
        if (middle.isEmpty()) {
            return 1.0;
        }
        double start = Math.max(Math.hypot(startX - middle.get().x(), startY - middle.get().y()), MIN_SCALE_DISTANCE);
        double now = Math.max(Math.hypot(mouseX - middle.get().x(), mouseY - middle.get().y()), 0.0);
        return now / start;
    }

    private SceneObject rotated(SceneObject object, float[] turn) {
        Transform t = object.transform();
        float[] own = Matrix4f.compose(Vector3f.ZERO, t.rotationDegrees(), Vector3f.ONE);
        Vector3f angles = Rotations.toEulerDegrees(Matrix4f.multiply(turn, own), t.rotationDegrees());
        Vector3f position = center.add(Matrix4f.transformDirection(turn, t.position().subtract(center)));
        return object.withTransform(t.withPosition(position).withRotation(angles));
    }

    private SceneObject scaled(SceneObject object, double factor) {
        Transform t = object.transform();
        float f = (float) factor;
        Vector3f offset = t.position().subtract(center);
        Vector3f size = t.scale();
        if (axis == null) {
            offset = offset.scale(f);
            size = size.scale(f);
        } else {
            Vector3f direction = axis.direction();
            offset = offset.add(direction.scale((f - 1.0f) * offset.dot(direction)));
            size = new Vector3f(
                    axis == Axis.X ? size.x() * f : size.x(),
                    axis == Axis.Y ? size.y() * f : size.y(),
                    axis == Axis.Z ? size.z() * f : size.z());
        }
        return object.withTransform(t.withPosition(center.add(offset)).withScale(size));
    }

    // ---- Helpers ----------------------------------------------------------------------------

    private OptionalDouble typedValue() {
        return typed.isEmpty() ? OptionalDouble.empty() : NumberText.parse(typed);
    }

    private String typedText() {
        return typed.isEmpty() ? "" : "   (typed: " + typed + ")";
    }

    /** Angle of a pixel around the centre on the screen, counter-clockwise, in degrees. */
    private double screenAngle(double x, double y) {
        return view.project(center)
                .map(middle -> Math.toDegrees(Math.atan2(middle.y() - y, x - middle.x())))
                .orElse(0.0);
    }
}
