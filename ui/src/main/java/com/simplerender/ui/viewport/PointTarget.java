package com.simplerender.ui.viewport;

import com.simplerender.math.Matrix4f;
import com.simplerender.math.Vector3f;
import com.simplerender.scene.SceneObject;
import java.util.List;
import java.util.function.UnaryOperator;

/** Some points of an object, such as vertices, that are transformed in the world while the others stay. */
abstract class PointTarget implements Transformation.Target {
    private final SceneObject original;
    private final float[] toWorld;
    private final float[] toLocal;
    private final Vector3f center;

    /**
     * @param original the object to go back to
     * @param toWorld  matrix from the space of the points to the world
     * @param center   in the space of the points
     */
    PointTarget(SceneObject original, float[] toWorld, Vector3f center) {
        this.original = original;
        this.toWorld = toWorld;
        this.toLocal = Matrix4f.invert(toWorld);
        this.center = Matrix4f.transformPoint(toWorld, center);
    }

    /** The object with some points at other places. {@code change} gets and returns them in their own space. */
    protected abstract SceneObject changed(UnaryOperator<Vector3f> change);

    protected float[] toWorld() {
        return toWorld;
    }

    protected float[] toLocal() {
        return toLocal;
    }

    @Override
    public Vector3f center() {
        return center;
    }

    @Override
    public List<SceneObject> originals() {
        return List.of(original);
    }

    @Override
    public List<SceneObject> moved(Vector3f delta) {
        Vector3f local = Matrix4f.transformDirection(toLocal, delta);
        return List.of(changed(point -> point.add(local)));
    }

    @Override
    public List<SceneObject> rotated(float[] turn) {
        return changedInWorld(offset -> Matrix4f.transformDirection(turn, offset));
    }

    @Override
    public List<SceneObject> scaled(Vector3f axis, float factor) {
        return changedInWorld(offset -> WorldTransform.stretched(offset, axis, factor));
    }

    /** @param change gets the place of a point relative to the centre, in the world, and returns the new one */
    private List<SceneObject> changedInWorld(UnaryOperator<Vector3f> change) {
        return List.of(changed(point -> {
            Vector3f offset = Matrix4f.transformPoint(toWorld, point).subtract(center);
            return Matrix4f.transformPoint(toLocal, center.add(change.apply(offset)));
        }));
    }
}
