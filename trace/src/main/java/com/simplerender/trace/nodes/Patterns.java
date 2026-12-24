package com.simplerender.trace.nodes;

import static com.simplerender.trace.nodes.GlslMath.clamp;

/** The patterns of {@code shaders/nodes/patterns.glsl} that both Fac and Color come from. */
final class Patterns {
    private Patterns() {
    }

    /** 1 on the cubes of Color1. */
    static float checker(float x, float y, float z) {
        float sum = (float) Math.floor(x) + (float) Math.floor(y) + (float) Math.floor(z);
        return GlslMath.mod(sum, 2.0f) == 0.0f ? 0.0f : 1.0f;
    }

    /** @param type the position of the gradient type in the node's list of options */
    static float gradient(int type, float x, float y, float z) {
        float f = switch (type) {
            case 1 -> x * x;
            case 2 -> {
                float t = clamp(x, 0.0f, 1.0f);
                yield t * t * (3.0f - 2.0f * t);
            }
            case 3 -> (x + y) * 0.5f;
            case 4 -> 1.0f - (float) Math.sqrt(x * x + y * y + z * z);
            case 5 -> (float) Math.atan2(y, x) / 6.2831853f + 0.5f;
            default -> x;
        };
        return clamp(f, 0.0f, 1.0f);
    }

    /** @param profile 0 = Sine, 1 = Saw, 2 = Triangle */
    static float wave(float x, float y, float z, float distortion, float detail, float detailScale, boolean rings,
            int profile) {
        float n = (rings ? (float) Math.sqrt(x * x + y * y + z * z) : x) * 20.0f;
        if (distortion != 0.0f) {
            n += distortion * Noise.fbm(x * detailScale, y * detailScale, z * detailScale, detail, 0.5f);
        }
        float t = n / 6.2831853f;
        if (profile == 1) {
            return t - (float) Math.floor(t);
        }
        if (profile == 2) {
            return Math.abs(2.0f * (t - (float) Math.floor(t + 0.5f)));
        }
        return 0.5f + 0.5f * (float) Math.sin(n - 1.5707963f);
    }
}
