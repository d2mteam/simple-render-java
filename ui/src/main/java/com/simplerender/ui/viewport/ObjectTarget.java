package com.simplerender.ui.viewport;

import com.simplerender.math.Matrix4f;
import com.simplerender.math.Vector3f;
import com.simplerender.scene.SceneObject;
import com.simplerender.scene.SceneTree;
import com.simplerender.scene.Transform;
import java.util.List;

/**
 * Whole objects that are transformed together. Several objects turn and scale around their common centre. What
 * belongs to them follows by itself.
 */
record ObjectTarget(List<Item> items, Vector3f center) implements Transformation.Target {

    /**
     * One of the objects.
     *
     * @param toWorld  matrix from the space of its parent, which its transform is meant in
     * @param toParent the way back
     * @param position in the world
     */
    private record Item(SceneObject object, float[] toWorld, float[] toParent, Vector3f position) {
        static Item of(SceneTree tree, SceneObject object) {
            float[] toWorld = tree.world(object.parent());
            float[] toParent;
            try {
                toParent = Matrix4f.invert(toWorld);
            } catch (ArithmeticException e) { // the parent is scaled to nothing: nobody can see what happens in it
                toWorld = Matrix4f.identity();
                toParent = toWorld;
            }
            return new Item(object, toWorld, toParent,
                    Matrix4f.transformPoint(toWorld, object.transform().position()));
        }

        SceneObject at(Vector3f place, Transform turnedOrScaled) {
            return object.withTransform(turnedOrScaled.withPosition(Matrix4f.transformPoint(toParent, place)));
        }
    }

    /** @param objects not empty */
    static ObjectTarget of(SceneTree tree, List<SceneObject> objects) {
        List<Item> items = tree.topmost(objects).stream().map(object -> Item.of(tree, object)).toList();
        Vector3f sum = Vector3f.ZERO;
        for (Item item : items) {
            sum = sum.add(item.position());
        }
        return new ObjectTarget(items, sum.scale(1.0f / items.size()));
    }

    @Override
    public List<SceneObject> originals() {
        return items.stream().map(Item::object).toList();
    }

    @Override
    public List<SceneObject> moved(Vector3f delta) {
        return items.stream().map(item -> {
            Transform t = item.object().transform();
            return item.object().withTransform(
                    t.withPosition(t.position().add(Matrix4f.transformDirection(item.toParent(), delta))));
        }).toList();
    }

    @Override
    public List<SceneObject> rotated(float[] turn) {
        return items.stream().map(item -> {
            Transform t = item.object().transform();
            float[] own = Matrix4f.compose(Vector3f.ZERO, t.rotationDegrees(), Vector3f.ONE);
            // The same turn, seen from the parent.
            float[] turnInParent = Matrix4f.multiply(item.toParent(), Matrix4f.multiply(turn, item.toWorld()));
            Transform turned = Transform.of(Matrix4f.multiply(turnInParent, own), t.rotationDegrees());
            Vector3f offset = item.position().subtract(center);
            return item.at(center.add(Matrix4f.transformDirection(turn, offset)),
                    t.withRotation(turned.rotationDegrees()));
        }).toList();
    }

    @Override
    public List<SceneObject> scaled(Vector3f axis, float factor) {
        return items.stream().map(item -> {
            Transform t = item.object().transform();
            float[] own = Matrix4f.compose(Vector3f.ZERO, t.rotationDegrees(), Vector3f.ONE);
            // How much longer each side of the object gets, wherever it points in the world.
            float[] sides = Matrix4f.multiply(item.toWorld(), own);
            Vector3f longer = new Vector3f(
                    stretch(new Vector3f(sides[0], sides[1], sides[2]), axis, factor),
                    stretch(new Vector3f(sides[4], sides[5], sides[6]), axis, factor),
                    stretch(new Vector3f(sides[8], sides[9], sides[10]), axis, factor));
            Vector3f scale = new Vector3f(t.scale().x() * longer.x(), t.scale().y() * longer.y(),
                    t.scale().z() * longer.z());
            return item.at(center.add(scaled(item.position().subtract(center), axis, factor)), t.withScale(scale));
        }).toList();
    }

    private static float stretch(Vector3f side, Vector3f axis, float factor) {
        if (axis == null) {
            return factor;
        }
        Vector3f unit = side.normalize();
        Vector3f after = scaled(unit, axis, factor);
        return after.dot(unit) < 0.0f ? -after.length() : after.length();
    }

    private static Vector3f scaled(Vector3f offset, Vector3f axis, float factor) {
        return axis == null ? offset.scale(factor)
                : offset.add(axis.scale((factor - 1.0f) * offset.dot(axis)));
    }
}
