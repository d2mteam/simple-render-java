package com.simplerender.trace.nodes;

import static com.simplerender.trace.nodes.GlslMath.clamp;
import static com.simplerender.trace.nodes.GlslMath.fract;
import static com.simplerender.trace.nodes.GlslMath.mix;

/** {@code shaders/nodes/noise.glsl}: hashed numbers, gradient noise in 3D and the fractal sum of it. */
final class Noise {
    private Noise() {
    }

    /** The first of the three numbers of {@link #hash}. */
    static float hashX(float x, float y, float z) {
        float px = fract(x * 0.1031f);
        float py = fract(y * 0.1030f);
        float pz = fract(z * 0.0973f);
        float d = px * (py + 33.33f) + py * (px + 33.33f) + pz * (pz + 33.33f);
        px += d;
        py += d;
        pz += d;
        return fract((px + py) * pz);
    }

    /** Three numbers from 0 to 1 for a place. */
    static void hash(float x, float y, float z, float[] result) {
        float px = fract(x * 0.1031f);
        float py = fract(y * 0.1030f);
        float pz = fract(z * 0.0973f);
        float d = px * (py + 33.33f) + py * (px + 33.33f) + pz * (pz + 33.33f);
        px += d;
        py += d;
        pz += d;
        result[0] = fract((px + py) * pz);
        result[1] = fract((px + px) * py);
        result[2] = fract((py + px) * px);
    }

    /** The dot product of the random direction of a corner of a cell and the way from it to the point. */
    private static float corner(float x, float y, float z, float fx, float fy, float fz) {
        float px = fract(x * 0.1031f);
        float py = fract(y * 0.1030f);
        float pz = fract(z * 0.0973f);
        float d = px * (py + 33.33f) + py * (px + 33.33f) + pz * (pz + 33.33f);
        px += d;
        py += d;
        pz += d;
        return (fract((px + py) * pz) * 2.0f - 1.0f) * fx + (fract((px + px) * py) * 2.0f - 1.0f) * fy
                + (fract((py + px) * px) * 2.0f - 1.0f) * fz;
    }

    private static float fade(float f) {
        return f * f * f * (f * (f * 6.0f - 15.0f) + 10.0f);
    }

    /** Perlin-style noise from -1 to 1; 0 at every whole-numbered position. */
    static float perlin(float x, float y, float z) {
        float cx = (float) Math.floor(x);
        float cy = (float) Math.floor(y);
        float cz = (float) Math.floor(z);
        float fx = x - cx;
        float fy = y - cy;
        float fz = z - cz;
        float ux = fade(fx);
        float near = mix(
                mix(corner(cx, cy, cz, fx, fy, fz), corner(cx + 1, cy, cz, fx - 1, fy, fz), ux),
                mix(corner(cx, cy + 1, cz, fx, fy - 1, fz), corner(cx + 1, cy + 1, cz, fx - 1, fy - 1, fz), ux),
                fade(fy));
        float far = mix(
                mix(corner(cx, cy, cz + 1, fx, fy, fz - 1), corner(cx + 1, cy, cz + 1, fx - 1, fy, fz - 1), ux),
                mix(corner(cx, cy + 1, cz + 1, fx, fy - 1, fz - 1),
                        corner(cx + 1, cy + 1, cz + 1, fx - 1, fy - 1, fz - 1), ux),
                fade(fy));
        return 1.5f * mix(near, far, fade(fz));
    }

    /** Octaves of noise, each weaker by roughness; a fraction of detail blends in the last one. About -1 to 1. */
    static float fbm(float x, float y, float z, float detail, float roughness) {
        float sum = 0.0f;
        float total = 0.0f;
        float amplitude = 1.0f;
        for (int i = 0; i < 16; i++) {
            float weight = clamp(detail - i + 1.0f, 0.0f, 1.0f);
            if (weight <= 0.0f) {
                break;
            }
            sum += weight * amplitude * perlin(x, y, z);
            total += weight * amplitude;
            amplitude *= roughness;
            x *= 2.0f;
            y *= 2.0f;
            z *= 2.0f;
        }
        return sum / total;
    }

    /** {@link #fbm} moved to around 0.5 within 0..1: one channel of the Noise Texture. */
    static float unit(float x, float y, float z, float detail, float roughness) {
        return clamp(0.5f + 0.5f * fbm(x, y, z, detail, roughness), 0.0f, 1.0f);
    }
}
