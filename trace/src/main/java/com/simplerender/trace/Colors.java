package com.simplerender.trace;

import com.simplerender.math.Vector3f;

/** What colours need beyond the vector operations. */
final class Colors {
    private Colors() {
    }

    static Vector3f multiply(Vector3f a, Vector3f b) {
        return new Vector3f(a.x() * b.x(), a.y() * b.y(), a.z() * b.z());
    }

    static float luminance(Vector3f color) {
        return 0.2126f * color.x() + 0.7152f * color.y() + 0.0722f * color.z();
    }

    static float largest(Vector3f color) {
        return Math.max(color.x(), Math.max(color.y(), color.z()));
    }

    static boolean isBlack(Vector3f color) {
        return !(largest(color) > 0.0f);
    }
}
