package com.simplerender.ui.viewport;

import com.simplerender.math.Matrix4f;
import com.simplerender.math.Rotations;
import com.simplerender.math.Vector3f;
import com.simplerender.scene.SceneObject;
import com.simplerender.scene.Transform;
import java.util.List;

/** Whole objects that are transformed together. Several objects turn and scale around their common centre. */
record ObjectTarget(List<SceneObject> originals, Vector3f center) implements Transformation.Target {

    static ObjectTarget of(List<SceneObject> objects) {
        Vector3f sum = Vector3f.ZERO;
        for (SceneObject object : objects) {
            sum = sum.add(object.transform().position());
        }
        return new ObjectTarget(List.copyOf(objects), sum.scale(1.0f / objects.size()));
    }

    @Override
    public List<SceneObject> moved(Vector3f delta) {
        return originals.stream()
                .map(o -> o.withTransform(o.transform().withPosition(o.transform().position().add(delta))))
                .toList();
    }

    @Override
    public List<SceneObject> rotated(float[] turn) {
        return originals.stream().map(object -> {
            Transform t = object.transform();
            float[] own = Matrix4f.compose(Vector3f.ZERO, t.rotationDegrees(), Vector3f.ONE);
            Vector3f angles = Rotations.toEulerDegrees(Matrix4f.multiply(turn, own), t.rotationDegrees());
            Vector3f position = center.add(Matrix4f.transformDirection(turn, t.position().subtract(center)));
            return object.withTransform(t.withPosition(position).withRotation(angles));
        }).toList();
    }

    @Override
    public List<SceneObject> scaled(Vector3f axis, float factor) {
        // How much larger everything gets along X, Y and Z. Objects are only ever limited to one of these.
        Vector3f along = axis == null ? new Vector3f(factor, factor, factor)
                : Vector3f.ONE.add(axis.scale(factor - 1.0f));
        return originals.stream().map(object -> {
            Transform t = object.transform();
            Vector3f offset = multiply(t.position().subtract(center), along);
            return object.withTransform(t.withPosition(center.add(offset)).withScale(multiply(t.scale(), along)));
        }).toList();
    }

    private static Vector3f multiply(Vector3f a, Vector3f b) {
        return new Vector3f(a.x() * b.x(), a.y() * b.y(), a.z() * b.z());
    }
}
