package com.simplerender.trace;

/**
 * How carefully a picture is path traced.
 *
 * @param samples paths per pixel; four times as many halve the noise
 * @param denoise smooth the noise that is left, without blurring edges
 */
public record TraceSettings(int samples, boolean denoise) {
    public TraceSettings {
        if (samples < 1) {
            throw new IllegalArgumentException("A picture needs at least one sample");
        }
    }
}
