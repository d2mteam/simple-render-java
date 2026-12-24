package com.simplerender.ui.viewport;

import com.simplerender.math.Matrix4f;
import com.simplerender.math.Transform;
import com.simplerender.math.Vector3f;

/**
 * A {@link Transform} that is changed in the world, although it is meant in another space: that of the parent of an
 * object, or the one of a bone.
 *
 * @param toWorld   matrix from the space that the transform is meant in to the world
 * @param fromWorld the way back
 * @param position  where the transform puts things in the world
 */
record WorldTransform(Transform transform, float[] toWorld, float[] fromWorld, Vector3f position) {

    static WorldTransform of(Transform transform, float[] toWorld) {
        float[] back;
        try {
            back = Matrix4f.invert(toWorld);
        } catch (ArithmeticException e) { // the space is scaled to nothing: nobody can see what happens in it
            toWorld = Matrix4f.identity();
            back = toWorld;
        }
        return new WorldTransform(transform, toWorld, back, Matrix4f.transformPoint(toWorld, transform.position()));
    }

    Transform moved(Vector3f delta) {
        return transform.withPosition(transform.position().add(Matrix4f.transformDirection(fromWorld, delta)));
    }

    /** @param turn a rotation matrix, around {@code center} */
    Transform rotated(Vector3f center, float[] turn) {
        // The same turn, seen from the space of the transform.
        float[] turnThere = Matrix4f.multiply(fromWorld, Matrix4f.multiply(turn, toWorld));
        Transform turned = Transform.of(Matrix4f.multiply(turnThere, rotation()), transform.rotationDegrees());
        return at(center.add(Matrix4f.transformDirection(turn, position.subtract(center))),
                transform.withRotation(turned.rotationDegrees()));
    }

    /** @param axis the direction to scale in, from {@code center}, or {@code null} for all of them */
    Transform scaled(Vector3f center, Vector3f axis, float factor) {
        // How much longer each side gets, wherever it points in the world.
        float[] sides = Matrix4f.multiply(toWorld, rotation());
        Vector3f scale = new Vector3f(
                transform.scale().x() * stretch(new Vector3f(sides[0], sides[1], sides[2]), axis, factor),
                transform.scale().y() * stretch(new Vector3f(sides[4], sides[5], sides[6]), axis, factor),
                transform.scale().z() * stretch(new Vector3f(sides[8], sides[9], sides[10]), axis, factor));
        return at(center.add(stretched(position.subtract(center), axis, factor)), transform.withScale(scale));
    }

    private float[] rotation() {
        return Matrix4f.compose(Vector3f.ZERO, transform.rotationDegrees(), Vector3f.ONE);
    }

    private Transform at(Vector3f place, Transform turnedOrScaled) {
        return turnedOrScaled.withPosition(Matrix4f.transformPoint(fromWorld, place));
    }

    private static float stretch(Vector3f side, Vector3f axis, float factor) {
        if (axis == null) {
            return factor;
        }
        Vector3f unit = side.normalize();
        Vector3f after = stretched(unit, axis, factor);
        return after.dot(unit) < 0.0f ? -after.length() : after.length();
    }

    /** A way from one place to another, made longer along {@code axis} or, if that is {@code null}, as a whole. */
    static Vector3f stretched(Vector3f way, Vector3f axis, float factor) {
        return axis == null ? way.scale(factor) : way.add(axis.scale((factor - 1.0f) * way.dot(axis)));
    }
}
