package com.simplerender.animation;

import java.util.Arrays;

/**
 * How one property of one node changes over time. The arrays must not be changed.
 *
 * @param node   index in {@link Rig#nodes()}
 * @param times  the key times in seconds, ascending
 * @param values the values of the keys one after another; with {@link Interpolation#CUBICSPLINE} every key has an
 *               incoming tangent, a value and an outgoing tangent
 */
public record Channel(int node, Path path, Interpolation interpolation, float[] times, float[] values) {

    /** The property that moves. */
    public enum Path {
        TRANSLATION, ROTATION, SCALE, WEIGHTS
    }

    /** How the values between two keys are found, as in glTF 2.0. */
    public enum Interpolation {
        STEP, LINEAR, CUBICSPLINE
    }

    /** Numbers in one value: 3, 4 for a rotation, or the number of morph targets. */
    public int width() {
        return values.length / (times.length * (interpolation == Interpolation.CUBICSPLINE ? 3 : 1));
    }

    /** The value at a time; before the first key and after the last one it is the value of that key. */
    public float[] sample(float time) {
        int width = width();
        int stride = interpolation == Interpolation.CUBICSPLINE ? width * 3 : width;
        int first = interpolation == Interpolation.CUBICSPLINE ? width : 0; // where the value of a key starts
        int found = Arrays.binarySearch(times, time);
        int key = found >= 0 ? found : -found - 2; // the last key that is not after the time
        if (key < 0 || key >= times.length - 1 || interpolation == Interpolation.STEP) {
            int start = Math.clamp(key, 0, times.length - 1) * stride + first;
            return Arrays.copyOfRange(values, start, start + width);
        }
        float duration = times[key + 1] - times[key];
        float t = duration > 0 ? (time - times[key]) / duration : 1; // two keys at one time: the later one counts
        int from = key * stride + first;
        int to = from + stride;
        float[] result = new float[width];
        if (interpolation == Interpolation.CUBICSPLINE) {
            float t2 = t * t;
            float t3 = t2 * t;
            for (int i = 0; i < width; i++) {
                result[i] = (2 * t3 - 3 * t2 + 1) * values[from + i]
                        + duration * (t3 - 2 * t2 + t) * values[from + width + i]
                        + (-2 * t3 + 3 * t2) * values[to + i]
                        + duration * (t3 - t2) * values[to - width + i];
            }
        } else if (path == Path.ROTATION) {
            slerp(from, to, t, result);
        } else {
            for (int i = 0; i < width; i++) {
                result[i] = values[from + i] + (values[to + i] - values[from + i]) * t;
            }
        }
        if (path == Path.ROTATION) {
            normalize(result);
        }
        return result;
    }

    /** Turns from one quaternion to the other at an even speed, the short way round. */
    private void slerp(int from, int to, float t, float[] result) {
        double dot = 0;
        for (int i = 0; i < 4; i++) {
            dot += values[from + i] * values[to + i];
        }
        double sign = dot < 0 ? -1 : 1; // q and -q are the same rotation
        double angle = Math.acos(Math.min(Math.abs(dot), 1.0));
        double a = 1 - t;
        double b = t;
        if (angle > 1e-3) {
            a = Math.sin(a * angle) / Math.sin(angle);
            b = Math.sin(b * angle) / Math.sin(angle);
        }
        for (int i = 0; i < 4; i++) {
            result[i] = (float) (a * values[from + i] + sign * b * values[to + i]);
        }
    }

    private static void normalize(float[] quaternion) {
        float length = (float) Math.sqrt(quaternion[0] * quaternion[0] + quaternion[1] * quaternion[1]
                + quaternion[2] * quaternion[2] + quaternion[3] * quaternion[3]);
        if (length > 0) {
            for (int i = 0; i < 4; i++) {
                quaternion[i] /= length;
            }
        }
    }
}
