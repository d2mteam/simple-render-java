package com.simplerender.scene;

import com.simplerender.math.Matrix4f;
import com.simplerender.math.Rotations;
import com.simplerender.math.Vector3f;

/**
 * Where an object sits in its parent, or in the world. Immutable.
 *
 * @param rotationDegrees angles around X, Y and Z, applied in that order
 */
public record Transform(Vector3f position, Vector3f rotationDegrees, Vector3f scale) {
    public static final Transform IDENTITY = new Transform(Vector3f.ZERO, Vector3f.ZERO, Vector3f.ONE);
    /** Differences up to this, relative to the size of things, are only rounding. */
    private static final float ROUNDING = 1e-5f;

    public static Transform at(float x, float y, float z) {
        return IDENTITY.withPosition(new Vector3f(x, y, z));
    }

    /**
     * The transform with this matrix. If the matrix also slants things, that part is left out, see
     * {@link #remainder}.
     *
     * @param near of all angles with the same effect, the ones closest to these are used
     */
    public static Transform of(float[] matrix, Vector3f near) {
        Vector3f x = new Vector3f(matrix[0], matrix[1], matrix[2]);
        Vector3f y = new Vector3f(matrix[4], matrix[5], matrix[6]);
        Vector3f z = new Vector3f(matrix[8], matrix[9], matrix[10]);
        // Three directions at right angles, as close to the columns as possible; the last one shows a mirroring.
        Vector3f turnedX = x.length() > 0.0f ? x.normalize() : new Vector3f(1, 0, 0);
        Vector3f across = y.subtract(turnedX.scale(turnedX.dot(y)));
        Vector3f turnedY = across.length() > y.length() * ROUNDING ? across.normalize() : turnedX.anyPerpendicular();
        Vector3f turnedZ = turnedX.cross(turnedY);
        float[] rotation = {
            turnedX.x(), turnedX.y(), turnedX.z(), 0,
            turnedY.x(), turnedY.y(), turnedY.z(), 0,
            turnedZ.x(), turnedZ.y(), turnedZ.z(), 0,
            0, 0, 0, 1,
        };
        return new Transform(new Vector3f(matrix[12], matrix[13], matrix[14]),
                Rotations.toEulerDegrees(rotation, near),
                new Vector3f(x.length(), turnedY.dot(y), turnedZ.dot(z)));
    }

    /** What has to come before this transform to have the effect of {@code matrix}, or {@code null} if nothing. */
    float[] remainder(float[] matrix) {
        float[] rest;
        try {
            rest = Matrix4f.multiply(Matrix4f.invert(matrix()), matrix);
        } catch (ArithmeticException e) {
            return null; // scaled to nothing
        }
        float[] identity = Matrix4f.identity();
        for (int i = 0; i < 12; i++) { // the position is always right
            if (Math.abs(rest[i] - identity[i]) > ROUNDING) {
                rest[12] = 0.0f;
                rest[13] = 0.0f;
                rest[14] = 0.0f;
                return rest;
            }
        }
        return null;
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
