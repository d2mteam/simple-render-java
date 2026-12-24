package com.simplerender.trace.nodes;

import com.simplerender.math.Vector3f;

/** The functions of GLSL that Java has not, or has with other results. */
final class GlslMath {
    private GlslMath() {
    }

    /** {@code min(max(x, low), high)}, also where low lies above high; {@code low} for not a number. */
    static float clamp(float x, float low, float high) {
        float raised = x > low ? x : low;
        return raised < high ? raised : high;
    }

    static float mix(float a, float b, float t) {
        return a * (1.0f - t) + b * t;
    }

    static Vector3f mix(Vector3f a, Vector3f b, float t) {
        return new Vector3f(mix(a.x(), b.x(), t), mix(a.y(), b.y(), t), mix(a.z(), b.z(), t));
    }

    static float fract(float x) {
        return x - (float) Math.floor(x);
    }

    /** Takes the sign of {@code y}, unlike Java's {@code %}. */
    static float mod(float x, float y) {
        return x - y * (float) Math.floor(x / y);
    }
}
