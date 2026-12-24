package com.simplerender.math;

/** Immutable 3D vector. Also used for RGB colours, which are always <b>linear</b> (not sRGB). */
public record Vector3f(float x, float y, float z) {
    public static final Vector3f ZERO = new Vector3f(0.0f, 0.0f, 0.0f);
    public static final Vector3f ONE = new Vector3f(1.0f, 1.0f, 1.0f);

    public Vector3f add(Vector3f other) {
        return new Vector3f(x + other.x, y + other.y, z + other.z);
    }

    public Vector3f subtract(Vector3f other) {
        return new Vector3f(x - other.x, y - other.y, z - other.z);
    }

    public Vector3f scale(float scale) {
        return new Vector3f(x * scale, y * scale, z * scale);
    }

    public float dot(Vector3f other) {
        return x * other.x + y * other.y + z * other.z;
    }

    public Vector3f cross(Vector3f other) {
        return new Vector3f(
                y * other.z - z * other.y,
                z * other.x - x * other.z,
                x * other.y - y * other.x);
    }

    public float length() {
        return (float) Math.sqrt(dot(this));
    }

    /** Unit vector in the same direction; the zero vector stays zero. */
    public Vector3f normalize() {
        float length = length();
        return length == 0.0f ? ZERO : scale(1.0f / length);
    }

    /** Some unit vector at a right angle to this one, which must not be zero. */
    public Vector3f anyPerpendicular() {
        Vector3f axis = Math.abs(x) < 0.9f * length() ? new Vector3f(1.0f, 0.0f, 0.0f) : new Vector3f(0.0f, 1.0f, 0.0f);
        return axis.cross(this).normalize();
    }
}
