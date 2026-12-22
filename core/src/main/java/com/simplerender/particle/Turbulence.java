package com.simplerender.particle;

/**
 * Swirling air: a smooth field of eddies that slowly changes, so particles close to each other are
 * pushed the same way.
 *
 * <p>It is a sum of sine waves known as an "ABC flow". Nothing flows into or out of any point of
 * it, so it stirs particles around without collecting them anywhere.
 */
final class Turbulence {
    private static final int SINE_STEPS = 4096; // a power of two
    private static final float[] SINE = new float[SINE_STEPS]; // much faster than Math.sin

    static {
        for (int i = 0; i < SINE_STEPS; i++) {
            SINE[i] = (float) Math.sin(2.0 * Math.PI * i / SINE_STEPS);
        }
    }

    private Turbulence() {
    }

    /**
     * Adds the swirl at a position to a velocity.
     *
     * @param data     holds both: x, y, z at the index {@code position} and at the index {@code velocity}
     * @param strength roughly the length of what is added
     * @param time     in seconds
     */
    static void push(float[] data, int position, int velocity, float strength, double time) {
        // Large eddies, about 2.5 units wide, and smaller ones of about 0.9 units on top.
        swirl(data, position, velocity, 0.4f, (float) (time * 0.13), strength * 0.5f);
        swirl(data, position, velocity, 1.1f, (float) (time * 0.37), strength * 0.35f);
    }

    private static void swirl(float[] data, int position, int velocity, float eddiesPerUnit, float shift,
            float strength) {
        float x = data[position] * eddiesPerUnit + shift;
        float y = data[position + 1] * eddiesPerUnit - shift;
        float z = data[position + 2] * eddiesPerUnit + shift * 0.7f;
        data[velocity] += (sine(z) + sine(y + 0.25f)) * strength;
        data[velocity + 1] += (sine(x) + sine(z + 0.25f)) * strength;
        data[velocity + 2] += (sine(y) + sine(x + 0.25f)) * strength;
    }

    /** Sine of an angle given in full turns. */
    private static float sine(float turns) {
        return SINE[(int) (turns * SINE_STEPS) & (SINE_STEPS - 1)];
    }
}
