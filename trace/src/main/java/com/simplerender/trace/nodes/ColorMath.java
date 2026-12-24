package com.simplerender.trace.nodes;

import static com.simplerender.trace.nodes.GlslMath.clamp;
import static com.simplerender.trace.nodes.GlslMath.fract;
import static com.simplerender.trace.nodes.GlslMath.mix;

/** {@code shaders/nodes/color.glsl}: HSV and the blending modes of the Mix Color node. */
final class ColorMath {
    private ColorMath() {
    }

    static float luminance(float r, float g, float b) {
        return r * 0.2126f + g * 0.7152f + b * 0.0722f;
    }

    /** One channel of B over A; {@code mode} is the position of the blending mode in the node's list of options. */
    static float blend(int mode, float a, float b) {
        return switch (mode) {
            case 1 -> Math.min(a, b);
            case 2 -> a * b;
            case 3 -> b < 1e-6f ? 0.0f : 1.0f - (1.0f - a) / Math.max(b, 1e-6f);
            case 4 -> Math.max(a, b);
            case 5 -> 1.0f - (1.0f - a) * (1.0f - b);
            case 6 -> b <= 0.999999f ? Math.min(a / Math.max(1.0f - b, 1e-6f), 1.0f) : 1.0f;
            case 7 -> a + b;
            case 8 -> a < 0.5f ? 2.0f * a * b : 1.0f - 2.0f * (1.0f - a) * (1.0f - b);
            case 9 -> (1.0f - a) * b * a + a * (1.0f - (1.0f - b) * (1.0f - a));
            case 10 -> a + 2.0f * b - 1.0f;
            case 11 -> Math.abs(a - b);
            case 12 -> a - b;
            case 13 -> b < 1e-6f ? a : a / Math.max(b, 1e-6f);
            default -> b;
        };
    }

    /** Hue, saturation and value of a colour. */
    static void rgbToHsv(float r, float g, float b, float[] result) {
        boolean greenFirst = g >= b;
        float px = greenFirst ? g : b;
        float py = greenFirst ? b : g;
        float pz = greenFirst ? 0.0f : -1.0f;
        float pw = greenFirst ? -1.0f / 3.0f : 2.0f / 3.0f;
        boolean redFirst = r >= px;
        float qx = redFirst ? r : px;
        float qy = py;
        float qz = redFirst ? pz : pw;
        float qw = redFirst ? px : r;
        float d = qx - Math.min(qw, qy);
        result[0] = Math.abs(qz + (qw - qy) / (6.0f * d + 1e-10f));
        result[1] = d / (qx + 1e-10f);
        result[2] = qx;
    }

    /** One channel of a colour; {@code channel} is 0 for red, 1 for green, 2 for blue. */
    static float hsvToRgb(float hue, float saturation, float value, int channel) {
        float offset = channel == 0 ? 0.0f : channel == 1 ? 2.0f / 3.0f : 1.0f / 3.0f;
        float p = Math.abs(fract(hue + offset) * 6.0f - 3.0f);
        return value * mix(1.0f, clamp(p - 1.0f, 0.0f, 1.0f), saturation);
    }
}
