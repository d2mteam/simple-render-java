package com.simplerender.scene;

import com.simplerender.math.Matrix4f;
import com.simplerender.math.Vector3f;

/**
 * Where an object sits in the world. Immutable.
 *
 * @param rotationDegrees angles around X, Y and Z, applied in that order
 */
public record Transform(Vector3f position, Vector3f rotationDegrees, Vector3f scale) {
    public static final Transform IDENTITY = new Transform(Vector3f.ZERO, Vector3f.ZERO, Vector3f.ONE);

    public static Transform at(float x, float y, float z) {
        return IDENTITY.withPosition(new Vector3f(x, y, z));
    }

    public Transform withPosition(Vector3f position) {
        return new Transform(position, rotationDegrees, scale);
    }

    public Transform withRotation(Vector3f rotationDegrees) {
        return new Transform(position, rotationDegrees, scale);
    }

    public Transform withScale(Vector3f scale) {
        return new Transform(position, rotationDegrees, scale);
    }

    /** Column-major model matrix. */
    public float[] matrix() {
        return Matrix4f.compose(position, rotationDegrees, scale);
    }
}
