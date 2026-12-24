package com.simplerender.ui.viewport;

import com.simplerender.animation.Armature;
import com.simplerender.animation.Armature.Joint;
import com.simplerender.animation.Bone;
import com.simplerender.math.Matrix4f;
import com.simplerender.math.Vector3f;
import com.simplerender.scene.ObjectContent;
import com.simplerender.scene.PlacedObject;
import com.simplerender.scene.ViewMapping;
import com.simplerender.scene.ViewMapping.Point;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

/**
 * The bones of an armature in the picture: long double pyramids over everything else, as in Blender. Draws them, and
 * finds the one at the mouse.
 */
final class BoneView {
    /**
     * How bones are drawn.
     *
     * @param faint     only thin lines, which do not hide the mesh around them
     * @param bones     the ids of those that are selected
     * @param joints    the selected joints, or {@code null} if joints are not shown
     * @param highlight the colour of what is selected
     */
    record Look(boolean faint, Set<Integer> bones, Set<Joint> joints, Color highlight) {
    }

    /** One bone in the world: its head, the four corners of a ring close to it, and its tail. */
    private record Shape(Bone bone, Vector3f[] corners) {
        Vector3f middle() {
            return corners[0].add(corners[5]).scale(0.5f);
        }
    }

    private static final int[][] FACES = {
        { 0, 1, 2 }, { 0, 2, 3 }, { 0, 3, 4 }, { 0, 4, 1 }, { 5, 1, 2 }, { 5, 2, 3 }, { 5, 3, 4 }, { 5, 4, 1 } };
    /** Where the ring is and how wide, compared to the length of the bone. */
    private static final float RING = 0.1f;
    private static final double JOINT_RADIUS = 4.5; // pixels, like those below
    private static final double JOINT_CLICK_RADIUS = 10.0;
    private static final double BONE_CLICK_RADIUS = 7.0;
    private static final Color BONE = Color.web("#c9cdd3");
    private static final Color OUTLINE = Color.color(0.06, 0.06, 0.07, 0.9);
    private static final Color THREAD = Color.color(0.79, 0.8, 0.83, 0.45);

    private final ViewMapping view;
    private final Armature armature;
    private final float[] world;
    private final List<Shape> shapes = new ArrayList<>(); // the closest ones last

    /** @param atRest whether the bones are shown as they were built, without their pose */
    BoneView(ViewMapping view, PlacedObject placed, boolean atRest) {
        this.view = view;
        this.armature = ((ObjectContent.Bones) placed.content()).armature();
        this.world = placed.world();
        float[][] moves = armature.moves();
        for (int i = 0; i < moves.length; i++) {
            shapes.add(shape(armature.bones().get(i),
                    atRest ? world : Matrix4f.multiply(world, moves[i])));
        }
        Vector3f eye = view.camera().position();
        shapes.sort(Comparator.comparingDouble(shape -> -shape.middle().subtract(eye).length()));
    }

    private static Shape shape(Bone bone, float[] matrix) {
        Vector3f way = bone.tail().subtract(bone.head());
        Vector3f across = way.length() > 0.0f ? way.normalize().anyPerpendicular().scale(way.length() * RING)
                : Vector3f.ZERO;
        Vector3f other = way.length() > 0.0f ? way.normalize().cross(across) : Vector3f.ZERO;
        Vector3f middle = bone.head().add(way.scale(RING));
        Vector3f[] corners = { bone.head(), middle.add(across), middle.add(other), middle.subtract(across),
            middle.subtract(other), bone.tail() };
        for (int i = 0; i < corners.length; i++) {
            corners[i] = Matrix4f.transformPoint(matrix, corners[i]);
        }
        return new Shape(bone, corners);
    }

    // ---- Drawing ----------------------------------------------------------------------------

    void draw(GraphicsContext gc, Look look) {
        if (look.faint()) {
            shapes.forEach(shape -> line(gc, shape.corners()[0], shape.corners()[5], THREAD, 2.0));
            return;
        }
        drawThreads(gc);
        for (Shape shape : shapes) {
            boolean selected = look.bones().contains(shape.bone().id());
            draw(gc, shape, selected ? BONE.interpolate(look.highlight(), 0.6) : BONE,
                    selected ? look.highlight() : OUTLINE);
        }
        if (look.joints() != null) {
            for (Joint joint : armature.joints()) {
                place(joint).ifPresent(p -> {
                    boolean selected = look.joints().contains(joint);
                    gc.setFill(selected ? look.highlight() : OUTLINE);
                    gc.fillOval(p.x() - JOINT_RADIUS, p.y() - JOINT_RADIUS, 2 * JOINT_RADIUS, 2 * JOINT_RADIUS);
                    gc.setStroke(selected ? Color.WHITE : BONE);
                    gc.setLineWidth(1.2);
                    gc.strokeOval(p.x() - JOINT_RADIUS, p.y() - JOINT_RADIUS, 2 * JOINT_RADIUS, 2 * JOINT_RADIUS);
                });
            }
        }
    }

    /** From each bone that begins somewhere else to the end of the one that takes it along. */
    private void drawThreads(GraphicsContext gc) {
        gc.setLineDashes(4, 4);
        for (Shape shape : shapes) {
            if (shape.bone().parent() != Bone.NO_PARENT && !armature.isConnected(shape.bone())) {
                shapes.stream().filter(parent -> parent.bone().id() == shape.bone().parent())
                        .forEach(parent -> line(gc, parent.corners()[5], shape.corners()[0], THREAD, 1.5));
            }
        }
        gc.setLineDashes();
    }

    /** The sides that face the camera, lit from there. */
    private void draw(GraphicsContext gc, Shape shape, Color fill, Color outline) {
        Vector3f eye = view.camera().position();
        for (int[] face : FACES) {
            Vector3f[] corners = { shape.corners()[face[0]], shape.corners()[face[1]], shape.corners()[face[2]] };
            Vector3f center = corners[0].add(corners[1]).add(corners[2]).scale(1 / 3.0f);
            Vector3f normal = corners[1].subtract(corners[0]).cross(corners[2].subtract(corners[0]));
            Vector3f toEye = eye.subtract(center);
            // The middle of the bone tells which side is the inner one, also if the armature is mirrored.
            float side = Math.signum(normal.dot(center.subtract(shape.middle())));
            float light = side * normal.dot(toEye) / Math.max(normal.length() * toEye.length(), Float.MIN_NORMAL);
            List<Point> points = project(corners);
            if (light > 0.0f && points.size() == 3) {
                double[] x = points.stream().mapToDouble(Point::x).toArray();
                double[] y = points.stream().mapToDouble(Point::y).toArray();
                gc.setFill(fill.deriveColor(0, 1, 0.45 + 0.55 * light, 0.9));
                gc.fillPolygon(x, y, 3);
                gc.setStroke(outline);
                gc.setLineWidth(1.0);
                gc.strokePolygon(x, y, 3);
            }
        }
    }

    private void line(GraphicsContext gc, Vector3f from, Vector3f to, Color color, double width) {
        view.projectLine(from, to).ifPresent(line -> {
            gc.setStroke(color);
            gc.setLineWidth(width);
            gc.strokeLine(line.from().x(), line.from().y(), line.to().x(), line.to().y());
        });
    }

    private List<Point> project(Vector3f... places) {
        return Arrays.stream(places).map(view::project).flatMap(Optional::stream).toList();
    }

    // ---- Finding ----------------------------------------------------------------------------

    /** Where a joint is in the picture; only for bones at rest. */
    Optional<Point> place(Joint joint) {
        return view.project(Matrix4f.transformPoint(world, armature.place(joint)));
    }

    /** The joint at a pixel. */
    Optional<Joint> jointAt(double x, double y) {
        return armature.joints().stream().filter(joint -> pixels(joint, x, y) < JOINT_CLICK_RADIUS)
                .min(Comparator.comparingDouble(joint -> pixels(joint, x, y)));
    }

    private double pixels(Joint joint, double x, double y) {
        return place(joint).map(p -> Math.hypot(p.x() - x, p.y() - y)).orElse(Double.MAX_VALUE);
    }

    /** The bone at a pixel: of several, the one that is drawn over the others. */
    Optional<Bone> boneAt(double x, double y) {
        return shapes.stream().filter(shape -> pixels(shape, x, y) < BONE_CLICK_RADIUS)
                .min(Comparator.comparingDouble((Shape shape) -> pixels(shape, x, y) - shapes.indexOf(shape) * 1e-6))
                .map(Shape::bone);
    }

    /** The bones that a rectangle touches. */
    List<Bone> bonesIn(double left, double top, double right, double bottom) {
        return shapes.stream().filter(shape -> {
            List<Point> ends = project(shape.corners()[0], shape.corners()[5]);
            for (int i = 0; i <= 20 && ends.size() == 2; i++) {
                double x = ends.get(0).x() + (ends.get(1).x() - ends.get(0).x()) * i / 20;
                double y = ends.get(0).y() + (ends.get(1).y() - ends.get(0).y()) * i / 20;
                if (x >= left && x <= right && y >= top && y <= bottom) {
                    return true;
                }
            }
            return false;
        }).map(Shape::bone).toList();
    }

    /** From a pixel to the line in the middle of a bone, but 0 as far as the bone is thick there. */
    private double pixels(Shape shape, double x, double y) {
        List<Point> ends = project(shape.corners()[0], shape.corners()[5]);
        if (ends.size() < 2) {
            return Double.MAX_VALUE;
        }
        double dx = ends.get(1).x() - ends.get(0).x();
        double dy = ends.get(1).y() - ends.get(0).y();
        double length = Math.hypot(dx, dy);
        double t = length == 0.0 ? 0.0 : Math.clamp(
                ((x - ends.get(0).x()) * dx + (y - ends.get(0).y()) * dy) / (length * length), 0.0, 1.0);
        double distance = Math.hypot(ends.get(0).x() + dx * t - x, ends.get(0).y() + dy * t - y);
        double thickness = length * RING * Math.min(t / RING, (1.0 - t) / (1.0 - RING));
        return Math.max(distance - thickness, 0.0);
    }
}
