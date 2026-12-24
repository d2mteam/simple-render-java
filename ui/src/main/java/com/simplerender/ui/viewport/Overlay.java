package com.simplerender.ui.viewport;

import com.simplerender.animation.Bone;
import com.simplerender.asset.MeshData;
import com.simplerender.math.Matrix4f;
import com.simplerender.math.Vector3f;
import com.simplerender.scene.Light;
import com.simplerender.scene.ObjectContent;
import com.simplerender.scene.PlacedObject;
import com.simplerender.scene.SceneObject;
import com.simplerender.scene.SceneTree;
import com.simplerender.scene.ViewMapping;
import com.simplerender.ui.widget.Colors;
import java.nio.FloatBuffer;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.stream.Collectors;
import javafx.geometry.Rectangle2D;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

/**
 * What is drawn over the picture: icons for lights, emitters and empty objects, bones, a box around the selected
 * objects with what belongs to them, the axis line during a move, rotation or scaling, and the rectangle while one is
 * dragged to select something.
 *
 * <p>It uses the camera of the frame on screen, so everything stays glued to the picture.
 */
final class Overlay {
    private static final Color SELECTED = Color.web("#ffa21f");
    private static final Color ACTIVE = Color.web("#ffd27a");
    private static final Color EMITTER = Color.web("#ff7a59");
    private static final Color EMPTY = Color.web("#c4c7cb");
    private static final Color SHADOW = Color.color(0, 0, 0, 0.65);
    private static final double ICON_SIZE = 7.0;
    private static final float DIRECTION_LENGTH = 1.5f;
    private static final float CROSS_LENGTH = 0.25f;
    /** The longest part of an axis line that is worth drawing. */
    private static final float AXIS_LENGTH = 1000.0f;

    private final BoneTools boneTools;
    private final Canvas canvas = new Canvas();
    /** Smallest and largest corner of a mesh, found once: {minX, minY, minZ, maxX, maxY, maxZ}. */
    private final Map<MeshData, float[]> boxes = new WeakHashMap<>();

    /** @param boneTools knows which bones are selected */
    Overlay(BoneTools boneTools) {
        this.boneTools = boneTools;
        canvas.setMouseTransparent(true);
        canvas.setManaged(false);
    }

    Canvas node() {
        return canvas;
    }

    /** @param objects what can be seen in the scene */
    void draw(ViewMapping view, List<PlacedObject> objects, SceneTree tree, Set<Long> selected, long activeId,
            Transformation transformation) {
        GraphicsContext gc = canvas.getGraphicsContext2D();
        gc.clearRect(0, 0, canvas.getWidth(), canvas.getHeight());
        for (PlacedObject object : objects) {
            boolean isSelected = selected.contains(object.id());
            Color highlight = object.id() == activeId ? ACTIVE : SELECTED;
            boolean holdsOthers = !tree.children(object.id()).isEmpty();
            if (isSelected && (holdsOthers || object.content() instanceof ObjectContent.Mesh)) {
                drawBox(gc, view, object, holdsOthers ? branch(objects, tree, object) : List.of(object), highlight);
            }
            switch (object.content()) {
                case ObjectContent.Mesh mesh -> { }
                case ObjectContent.Lamp lamp -> drawLight(gc, view, object, lamp.light(),
                        isSelected ? highlight : Colors.toUi(lamp.light().color()));
                case ObjectContent.Emitter emitter -> drawEmitter(gc, view, object, isSelected ? highlight : EMITTER);
                case ObjectContent.Bones bones -> new BoneView(view, object, isAtRest(object)).draw(gc,
                        boneTools.look(object.id()).orElseGet(() -> look(bones, isSelected, holdsOthers, highlight)));
                case ObjectContent.Empty empty -> {
                    if (hasIcon(object, tree, isSelected)) {
                        drawCross(gc, view, object, isSelected ? highlight : EMPTY);
                    }
                }
            }
        }
        if (transformation != null) {
            transformation.axis().ifPresent(axis -> {
                Vector3f direction = axis.direction().scale(AXIS_LENGTH);
                line(gc, view, transformation.center().subtract(direction), transformation.center().add(direction),
                        axis.color(), 1.5);
            });
        }
    }

    private boolean isAtRest(PlacedObject object) {
        return boneTools.mode() == EditorMode.EDIT && boneTools.object().id() == object.id();
    }

    /** How the bones of an armature that is not being changed are drawn. Those in a mesh are hardly in the way. */
    private static BoneView.Look look(ObjectContent.Bones content, boolean selected, boolean holdsOthers,
            Color highlight) {
        Set<Integer> bones = content.armature().bones().stream().map(Bone::id).collect(Collectors.toSet());
        return new BoneView.Look(holdsOthers && !selected, selected ? bones : Set.of(), null, highlight);
    }

    /** Whether something is drawn at the place of the object. An empty one that holds others would only disturb. */
    static boolean hasIcon(PlacedObject object, SceneTree tree, boolean selected) {
        return switch (object.content()) {
            case ObjectContent.Mesh mesh -> false;
            case ObjectContent.Lamp lamp -> true;
            case ObjectContent.Emitter emitter -> true;
            case ObjectContent.Bones bones -> false;
            case ObjectContent.Empty empty -> selected || tree.children(object.id()).isEmpty();
        };
    }

    /** Draws a rectangle in pixels over everything else. */
    void drawSelectionBox(Rectangle2D box) {
        GraphicsContext gc = canvas.getGraphicsContext2D();
        gc.setFill(Color.color(1, 1, 1, 0.08));
        gc.fillRect(box.getMinX(), box.getMinY(), box.getWidth(), box.getHeight());
        stroke(gc, Color.color(1, 1, 1, 0.8), 1.0);
        // The middle of a pixel, where a thin line stays sharp.
        gc.strokeRect(Math.floor(box.getMinX()) + 0.5, Math.floor(box.getMinY()) + 0.5, box.getWidth(),
                box.getHeight());
    }

    // ---- Boxes around what is selected ------------------------------------------------------

    private static List<PlacedObject> branch(List<PlacedObject> objects, SceneTree tree, PlacedObject top) {
        Set<Long> ids = tree.branch(top.object()).stream().map(SceneObject::id).collect(Collectors.toSet());
        return objects.stream().filter(object -> ids.contains(object.id())).toList();
    }

    /** One box around all meshes among {@code content}, turned like {@code object}. */
    private void drawBox(GraphicsContext gc, ViewMapping view, PlacedObject object, List<PlacedObject> content,
            Color color) {
        float[] toObject;
        try {
            toObject = Matrix4f.invert(object.modelMatrix());
        } catch (ArithmeticException e) {
            return; // scaled to nothing
        }
        float[] around = { Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE,
            -Float.MAX_VALUE };
        for (PlacedObject part : content) {
            if (part.content() instanceof ObjectContent.Mesh mesh) {
                float[] box = boxes.computeIfAbsent(mesh.mesh(), Overlay::boundingBox);
                float[] matrix = Matrix4f.multiply(toObject, part.modelMatrix());
                for (int i = 0; i < 8; i++) {
                    extend(around, Matrix4f.transformPoint(matrix, corner(box, i)));
                }
            }
        }
        if (around[0] > around[3]) {
            return; // there is no mesh
        }
        Vector3f[] corners = new Vector3f[8];
        for (int i = 0; i < 8; i++) {
            corners[i] = Matrix4f.transformPoint(object.modelMatrix(), corner(around, i));
        }
        for (int i = 0; i < 8; i++) {
            for (int bit = 1; bit < 8; bit <<= 1) {
                if ((i & bit) == 0) { // each of the 12 edges once: from the corner without the bit to the one with it
                    line(gc, view, corners[i], corners[i | bit], color, 1.5);
                }
            }
        }
    }

    private static Vector3f corner(float[] box, int number) {
        return new Vector3f(box[(number & 1) == 0 ? 0 : 3], box[(number & 2) == 0 ? 1 : 4],
                box[(number & 4) == 0 ? 2 : 5]);
    }

    private static void extend(float[] box, Vector3f point) {
        float[] p = { point.x(), point.y(), point.z() };
        for (int axis = 0; axis < 3; axis++) {
            box[axis] = Math.min(box[axis], p[axis]);
            box[axis + 3] = Math.max(box[axis + 3], p[axis]);
        }
    }

    private static float[] boundingBox(MeshData mesh) {
        FloatBuffer positions = mesh.positionBuffer();
        float[] box = { Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE,
                -Float.MAX_VALUE };
        for (int i = 0; i + 2 < positions.limit(); i += 3) {
            for (int axis = 0; axis < 3; axis++) {
                box[axis] = Math.min(box[axis], positions.get(i + axis));
                box[axis + 3] = Math.max(box[axis + 3], positions.get(i + axis));
            }
        }
        return box;
    }

    // ---- Icons ------------------------------------------------------------------------------

    /** Three short lines along the axes of the object. */
    private void drawCross(GraphicsContext gc, ViewMapping view, PlacedObject object, Color color) {
        for (Vector3f axis : new Vector3f[] { new Vector3f(1, 0, 0), new Vector3f(0, 1, 0), new Vector3f(0, 0, 1) }) {
            Vector3f arm = direction(object, axis).scale(CROSS_LENGTH);
            line(gc, view, object.position().subtract(arm), object.position().add(arm), color, 1.5);
        }
    }

    private void drawLight(GraphicsContext gc, ViewMapping view, PlacedObject object, Light light, Color color) {
        Vector3f position = object.position();
        Vector3f down = direction(object, new Vector3f(0, -1, 0));
        switch (light.type()) {
            case SUN -> {
                view.project(position).ifPresent(p -> {
                    circle(gc, p, ICON_SIZE * 0.8, color);
                    for (int ray = 0; ray < 8; ray++) {
                        double angle = ray * Math.PI / 4;
                        double cos = Math.cos(angle) * ICON_SIZE;
                        double sin = Math.sin(angle) * ICON_SIZE;
                        segment(gc, p.x() + cos * 1.3, p.y() + sin * 1.3, p.x() + cos * 1.9, p.y() + sin * 1.9, color);
                    }
                });
                line(gc, view, position, position.add(down.scale(DIRECTION_LENGTH * 1.5f)), color, 1.5);
            }
            case POINT -> view.project(position).ifPresent(p -> {
                circle(gc, p, ICON_SIZE * 0.5, color);
                circle(gc, p, ICON_SIZE * 1.3, color);
            });
            case SPOT -> {
                view.project(position).ifPresent(p -> circle(gc, p, ICON_SIZE * 0.6, color));
                drawCone(gc, view, position, down, light.outerAngleDegrees(), color);
            }
            case AREA -> {
                view.project(position).ifPresent(p -> circle(gc, p, ICON_SIZE * 0.6, color));
                float[] model = object.world();
                float w = light.width() / 2;
                float h = light.height() / 2;
                Vector3f[] corners = {
                    Matrix4f.transformPoint(model, new Vector3f(-w, 0, -h)),
                    Matrix4f.transformPoint(model, new Vector3f(w, 0, -h)),
                    Matrix4f.transformPoint(model, new Vector3f(w, 0, h)),
                    Matrix4f.transformPoint(model, new Vector3f(-w, 0, h)),
                };
                for (int i = 0; i < 4; i++) {
                    line(gc, view, corners[i], corners[(i + 1) % 4], color, 1.5);
                }
                line(gc, view, position, position.add(down.scale(DIRECTION_LENGTH)), color, 1.5);
            }
        }
    }

    private void drawEmitter(GraphicsContext gc, ViewMapping view, PlacedObject object, Color color) {
        Vector3f position = object.position();
        view.project(position).ifPresent(p -> {
            circle(gc, p, ICON_SIZE * 0.45, color);
            for (int dot = 0; dot < 3; dot++) {
                double angle = Math.PI / 2 + dot * 2 * Math.PI / 3 + Math.PI / 3;
                circle(gc, new ViewMapping.Point(p.x() + Math.cos(angle) * ICON_SIZE * 1.4,
                        p.y() - Math.sin(angle) * ICON_SIZE * 1.4), 1.8, color);
            }
        });
        Vector3f up = direction(object, new Vector3f(0, 1, 0));
        line(gc, view, position, position.add(up.scale(DIRECTION_LENGTH)), color, 1.5);
    }

    /** Four edges and a ring that show how wide the beam of a spot light is. */
    private void drawCone(GraphicsContext gc, ViewMapping view, Vector3f apex, Vector3f axis, float outerDegrees,
            Color color) {
        Vector3f u = axis.anyPerpendicular();
        Vector3f v = axis.cross(u);
        float radius = (float) Math.tan(Math.toRadians(Math.min(outerDegrees, 80.0f))) * DIRECTION_LENGTH;
        Vector3f center = apex.add(axis.scale(DIRECTION_LENGTH));
        Vector3f previous = null;
        int steps = 24;
        for (int i = 0; i <= steps; i++) {
            double angle = 2 * Math.PI * i / steps;
            Vector3f rim = center.add(u.scale((float) Math.cos(angle) * radius))
                    .add(v.scale((float) Math.sin(angle) * radius));
            if (previous != null) {
                line(gc, view, previous, rim, color, 1.2);
            }
            if (i % (steps / 4) == 0) {
                line(gc, view, apex, rim, color, 1.2);
            }
            previous = rim;
        }
        line(gc, view, apex, center, color, 1.2);
    }

    /** The direction of a local axis of the object in the world. */
    private static Vector3f direction(PlacedObject object, Vector3f local) {
        return Matrix4f.transformDirection(object.world(), local).normalize();
    }

    // ---- Drawing ----------------------------------------------------------------------------

    private void line(GraphicsContext gc, ViewMapping view, Vector3f from, Vector3f to, Color color, double width) {
        view.projectLine(from, to).ifPresent(line -> {
            stroke(gc, SHADOW, width + 2);
            gc.strokeLine(line.from().x(), line.from().y(), line.to().x(), line.to().y());
            stroke(gc, color, width);
            gc.strokeLine(line.from().x(), line.from().y(), line.to().x(), line.to().y());
        });
    }

    private void segment(GraphicsContext gc, double x1, double y1, double x2, double y2, Color color) {
        stroke(gc, SHADOW, 3.5);
        gc.strokeLine(x1, y1, x2, y2);
        stroke(gc, color, 1.5);
        gc.strokeLine(x1, y1, x2, y2);
    }

    private void circle(GraphicsContext gc, ViewMapping.Point center, double radius, Color color) {
        stroke(gc, SHADOW, 3.5);
        gc.strokeOval(center.x() - radius, center.y() - radius, radius * 2, radius * 2);
        stroke(gc, color, 1.5);
        gc.strokeOval(center.x() - radius, center.y() - radius, radius * 2, radius * 2);
    }

    private static void stroke(GraphicsContext gc, Color color, double width) {
        gc.setStroke(color);
        gc.setLineWidth(width);
    }
}
