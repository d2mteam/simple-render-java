package com.simplerender.trace.nodes;

import com.simplerender.math.Vector3f;
import com.simplerender.trace.Surface;

/**
 * The values of one run of a {@link Program}. A number takes one place of {@code values}, a colour or vector three in
 * a row; shaders are kept apart.
 */
record Registers(float[] values, Surface[] surfaces) {
    Surface surface(int slot) {
        return surfaces[slot];
    }

    float get(int slot) {
        return values[slot];
    }

    void set(int slot, float value) {
        values[slot] = value;
    }

    void set(int slot, float x, float y, float z) {
        values[slot] = x;
        values[slot + 1] = y;
        values[slot + 2] = z;
    }

    void set(int slot, Vector3f vector) {
        set(slot, vector.x(), vector.y(), vector.z());
    }

    Vector3f vector(int slot) {
        return new Vector3f(values[slot], values[slot + 1], values[slot + 2]);
    }
}
