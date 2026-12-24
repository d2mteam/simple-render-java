package com.simplerender.ui.viewport;

import com.simplerender.math.Ray;
import com.simplerender.math.Rotations;
import com.simplerender.math.Vector3f;
import com.simplerender.scene.SceneObject;
import com.simplerender.scene.ViewMapping;
import com.simplerender.ui.edit.NumberText;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import javafx.scene.paint.Color;

/**
 * A move, rotation, scaling, inset, bevel or loop cut that is in progress, like G, R, S, I, Ctrl+B and Ctrl+R in
 * Blender: the mouse sets the amount, typed digits set it exactly. X Y Z limit the first three to a world axis; the
 * mouse wheel sets the segments of a bevel and the number of loop cuts.
 *
 * <p>Always computed from the {@link Target} as it was at the start, so going back and forth does not add up
 * rounding errors.
 */
final class Transformation {
    enum Kind {
        MOVE("Move"), ROTATE("Rotate"), SCALE("Scale"), INSET("Inset"), BEVEL("Bevel"), LOOP_CUT("Loop cut");

        private final String label;

        Kind(String label) {
            this.label = label;
        }

        String label() {
            return label;
        }
    }

    /** A direction in the world that a transformation can be limited to; a unit vector. */
    record Axis(String name, Vector3f direction, Color color) {
        static final Axis X = new Axis("X", new Vector3f(1, 0, 0), Color.web("#f0554b"));
        static final Axis Y = new Axis("Y", new Vector3f(0, 1, 0), Color.web("#7bd34f"));
        static final Axis Z = new Axis("Z", new Vector3f(0, 0, 1), Color.web("#4f8cf0"));

        /** The way a surface looks. */
        static Axis normal(Vector3f direction) {
            return new Axis("the normal", direction, Color.web("#e8e8e8"));
        }
    }

    /**
     * What is being transformed: objects, or a part of a mesh. Every change starts from the original again and
     * returns the objects with it. Places, directions and lengths are those of the world.
     */
    interface Target {
        /** The point to turn and scale around. */
        Vector3f center();

        /** The objects to go back to if the transformation is cancelled. */
        List<SceneObject> originals();

        List<SceneObject> moved(Vector3f delta);

        /** @param turn a rotation matrix */
        List<SceneObject> rotated(float[] turn);

        /** @param axis the direction to scale in, or {@code null} for all of them */
        List<SceneObject> scaled(Vector3f axis, float factor);

        /** Shrinks faces along the surface and puts a ring of this width around them. */
        default List<SceneObject> inset(float width) {
            return originals();
        }

        /** The widest inset there can be: 0 for anything but faces of a mesh. */
        default float maxInset() {
            return 0.0f;
        }

        /** Cuts off edges with strips of this width, rounded if there are several segments. */
        default List<SceneObject> bevel(float width, int segments) {
            return originals();
        }

        /** The widest bevel there can be: 0 for anything but edges of a mesh. */
        default float maxBevel() {
            return 0.0f;
        }

        /** Cuts loops of edges across faces; {@code slide} from -1 to 1 moves them along the crossed edges. */
        default List<SceneObject> loopCut(int cuts, float slide) {
            return originals();
        }

        /** The edge that a loop cut slides along, from one end to the other, through the centre. */
        default Vector3f slideWay() {
            return Vector3f.ZERO;
        }
    }

    /** Scaling is measured from the centre, but not closer than this, or a tiny start distance would blow it up. */
    private static final double MIN_SCALE_DISTANCE = 30.0;
    /** An edge that is seen nearly from its end slides as if it were this long on the screen, in pixels. */
    private static final double MIN_SLIDE_LENGTH = 30.0;
    private static final int MAX_SEGMENTS = 16;
    private static final int MAX_CUTS = 32;

    private final Kind kind;
    private final Target target;
    private final ViewMapping view;
    private final Vector3f center;
    private final double startX;
    private final double startY;
    private double mouseX;
    private double mouseY;
    private Axis axis; // null: free
    private String typed = "";
    private double turned;      // degrees the mouse has gone around the centre on the screen
    private double lastAngle;
    private Dial dial;          // the ring that the mouse holds, or null
    private int segments = 1;   // of a bevel
    private int cuts = 1;       // of a loop cut

    /** @param axis the axis to begin with, or {@code null} */
    Transformation(Kind kind, Target target, Axis axis, ViewMapping view, double mouseX, double mouseY) {
        this.kind = kind;
        this.target = target;
        this.axis = axis;
        this.view = view;
        this.startX = mouseX;
        this.startY = mouseY;
        this.mouseX = mouseX;
        this.mouseY = mouseY;
        this.center = target.center();
        this.lastAngle = screenAngle(mouseX, mouseY);
    }

    /** The mouse holds the ring of the axis, which has this radius in pixels, and turns it. */
    void holdRing(double radius) {
        dial = new Dial(view, center, axis.direction(), radius, mouseX, mouseY);
    }

    Vector3f center() {
        return center;
    }

    /** How far the centre has moved. */
    Vector3f shift() {
        return kind == Kind.MOVE ? delta() : Vector3f.ZERO;
    }

    Optional<Axis> axis() {
        return Optional.ofNullable(axis);
    }

    List<SceneObject> originals() {
        return target.originals();
    }

    void mouseTo(double x, double y) {
        mouseX = x;
        mouseY = y;
        double angle = screenAngle(x, y);
        // The short way round, so that crossing 180 degrees is smooth.
        turned += Math.IEEEremainder(angle - lastAngle, 360.0);
        lastAngle = angle;
        if (dial != null) {
            dial.turnTo(x, y);
        }
    }

    /** Pressing the key of the axis that is already set goes back to free movement. */
    void toggleAxis(Axis wanted) {
        if (kind == Kind.MOVE || kind == Kind.ROTATE || kind == Kind.SCALE) {
            axis = wanted.equals(axis) ? null : wanted;
            dial = null; // it was the ring of the old one
        }
    }

    /** The mouse wheel turned by some notches. Returns whether that changes anything. */
    boolean wheel(int notches) {
        if (kind == Kind.BEVEL) {
            segments = Math.clamp(segments + notches, 1, MAX_SEGMENTS);
        } else if (kind == Kind.LOOP_CUT) {
            cuts = Math.clamp(cuts + notches, 1, MAX_CUTS);
        }
        return kind == Kind.BEVEL || kind == Kind.LOOP_CUT;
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
        return switch (kind) {
            case MOVE -> target.moved(delta());
            case ROTATE -> target.rotated(Rotations.axisAngle(rotationAxis(), degrees()));
            case SCALE -> target.scaled(axis == null ? null : axis.direction(), (float) factor());
            case INSET -> target.inset((float) width());
            case BEVEL -> target.bevel((float) bevelWidth(), segments);
            case LOOP_CUT -> target.loopCut(cuts, (float) slide());
        };
    }

    /** Whether it leaves everything as it is. */
    boolean changesNothing() {
        return switch (kind) {
            case MOVE -> delta().length() == 0.0f;
            case ROTATE -> degrees() == 0.0;
            case SCALE -> factor() == 1.0;
            case INSET -> width() == 0.0;
            case BEVEL -> bevelWidth() == 0.0;
            case LOOP_CUT -> false; // even in the middle, the cut is there
        };
    }

    /** What the user sees in the status line while this goes on. */
    String describe() {
        String where = axis == null ? "" : " along " + axis.name();
        return switch (kind) {
            case MOVE -> {
                Vector3f d = delta();
                yield "Move" + where + ": " + NumberText.fixed(d.x(), 3) + "  " + NumberText.fixed(d.y(), 3) + "  "
                        + NumberText.fixed(d.z(), 3) + " m" + typedText();
            }
            case ROTATE -> "Rotate" + (axis == null ? " around the view" : " around " + axis.name()) + ": "
                    + NumberText.fixed(degrees(), 1) + "°" + typedText();
            case SCALE -> "Scale" + where + ": " + NumberText.fixed(factor(), 3) + "x" + typedText();
            case INSET -> "Inset: " + NumberText.fixed(width(), 3) + " m" + typedText();
            case BEVEL -> "Bevel: " + NumberText.fixed(bevelWidth(), 3) + " m, " + segments
                    + (segments == 1 ? " segment" : " segments") + typedText();
            case LOOP_CUT -> "Loop cut: " + cuts + (cuts == 1 ? " cut" : " cuts") + ", slide "
                    + NumberText.fixed(slide(), 2) + typedText();
        };
    }

    // ---- The amounts ------------------------------------------------------------------------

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
        if (dial != null) {
            return dial.degrees();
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
        double start = pixelsFromCenter(startX, startY);
        return 1.0 + (pixelsFromCenter(mouseX, mouseY) - start) / Math.max(start, MIN_SCALE_DISTANCE);
    }

    /** Going towards the centre with the mouse makes the ring of an inset wider. */
    private double width() {
        OptionalDouble exact = typedValue();
        double pixels = pixelsFromCenter(startX, startY) - pixelsFromCenter(mouseX, mouseY);
        double wanted = exact.isPresent() ? exact.getAsDouble() : pixels * view.pixelSizeAt(center);
        return Math.clamp(wanted, 0.0, target.maxInset());
    }

    /** Going away from the centre with the mouse makes a bevel wider. */
    private double bevelWidth() {
        double pixels = pixelsFromCenter(mouseX, mouseY) - pixelsFromCenter(startX, startY);
        double wanted = typedValue().orElse(pixels * view.pixelSizeAt(center));
        return Math.clamp(wanted, 0.0, target.maxBevel());
    }

    /** The cuts follow the mouse along the edge. */
    private double slide() {
        OptionalDouble exact = typedValue();
        if (exact.isPresent()) {
            return Math.clamp(exact.getAsDouble(), -1.0, 1.0);
        }
        Vector3f half = target.slideWay().scale(0.5f);
        Optional<ViewMapping.Point> from = view.project(center.subtract(half));
        Optional<ViewMapping.Point> to = view.project(center.add(half));
        if (from.isEmpty() || to.isEmpty()) {
            return 0.0;
        }
        double x = to.get().x() - from.get().x();
        double y = to.get().y() - from.get().y();
        double length = Math.max(Math.hypot(x, y), MIN_SLIDE_LENGTH);
        double moved = ((mouseX - startX) * x + (mouseY - startY) * y) / (length * length);
        // A slide of 1 moves a cut by the distance between two cuts.
        return Math.clamp(moved * (cuts + 1), -1.0, 1.0);
    }

    // ---- Helpers ----------------------------------------------------------------------------

    private OptionalDouble typedValue() {
        return typed.isEmpty() ? OptionalDouble.empty() : NumberText.parse(typed);
    }

    private String typedText() {
        return typed.isEmpty() ? "" : "   (typed: " + typed + ")";
    }

    private double pixelsFromCenter(double x, double y) {
        return view.project(center).map(middle -> Math.hypot(x - middle.x(), y - middle.y())).orElse(0.0);
    }

    /** Angle of a pixel around the centre on the screen, counter-clockwise, in degrees. */
    private double screenAngle(double x, double y) {
        return view.project(center)
                .map(middle -> Math.toDegrees(Math.atan2(middle.y() - y, x - middle.x())))
                .orElse(0.0);
    }
}
