package com.simplerender.trace;

/**
 * The random numbers of one path: a Sobol sequence with Owen scrambling, a new pair of dimensions for every decision
 * (Burley, "Practical Hash-based Owen Scrambling", 2020). The samples of a pixel cover each decision evenly, which
 * gives much less noise than independent numbers. The numbers depend only on the pixel and the sample.
 */
final class SampleSequence {
    private int pixelSeed;
    private int index;
    private int dimension;
    private float second;

    void start(int pixel, int sample) {
        pixelSeed = hash(pixel + 0x2545f491);
        index = sample;
        dimension = 0;
    }

    /** The next number, from 0 to less than 1. */
    float next() {
        int seed = hash(pixelSeed + dimension++ * 0x9e3779b9);
        int shuffled = scramble(index, seed);
        return toFloat(scramble(Integer.reverse(shuffled), hash(seed + 1)));
    }

    /** The first of the next pair of numbers that cover the square evenly; {@link #second()} has the other one. */
    float first() {
        int seed = hash(pixelSeed + dimension++ * 0x9e3779b9);
        int shuffled = scramble(index, seed);
        int y = 0;
        for (int bits = shuffled, direction = 0x80000000; bits != 0; bits >>>= 1, direction ^= direction >>> 1) {
            if ((bits & 1) != 0) {
                y ^= direction;
            }
        }
        second = toFloat(scramble(y, hash(seed + 2)));
        return toFloat(scramble(Integer.reverse(shuffled), hash(seed + 1)));
    }

    float second() {
        return second;
    }

    private static int scramble(int value, int seed) {
        int x = Integer.reverse(value) + seed;
        x ^= x * 0x6c50b47c;
        x ^= x * 0xb82f1e52;
        x ^= x * 0xc7afe638;
        x ^= x * 0x8d22f6e6;
        return Integer.reverse(x);
    }

    private static int hash(int value) {
        int x = value ^ value >>> 16;
        x *= 0x7feb352d;
        x ^= x >>> 15;
        x *= 0x846ca68b;
        return x ^ x >>> 16;
    }

    private static float toFloat(int bits) {
        return (bits >>> 8) * 0x1.0p-24f;
    }
}
