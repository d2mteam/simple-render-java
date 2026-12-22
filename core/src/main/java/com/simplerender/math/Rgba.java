package com.simplerender.math;

/** Linear RGB colour with opacity. */
public record Rgba(float r, float g, float b, float a) {

    /** Blends from this colour ({@code t = 0}) to {@code other} ({@code t = 1}). */
    public Rgba mix(Rgba other, float t) {
        return new Rgba(
                r + (other.r - r) * t,
                g + (other.g - g) * t,
                b + (other.b - b) * t,
                a + (other.a - a) * t);
    }
}
