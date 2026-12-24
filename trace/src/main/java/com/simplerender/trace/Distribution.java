package com.simplerender.trace;

/** Chooses one of several things, each as often as its weight says. */
final class Distribution {
    private final float[] below; // below[i] = the share of the things before i
    private final float total;

    Distribution(float[] weights) {
        below = new float[weights.length + 1];
        double sum = 0.0;
        for (float weight : weights) {
            sum += weight;
        }
        total = (float) sum;
        double running = 0.0;
        for (int i = 0; i < weights.length; i++) {
            running += weights[i];
            below[i + 1] = sum > 0.0 ? (float) (running / sum) : (float) (i + 1) / weights.length;
        }
        below[weights.length] = 1.0f;
    }

    /** The sum of all weights. */
    float total() {
        return total;
    }

    /** The thing that {@code random}, from 0 to less than 1, stands for. */
    int choose(float random) {
        int low = 0;
        int high = below.length - 1;
        while (high - low > 1) {
            int middle = (low + high) >>> 1;
            if (below[middle] <= random) {
                low = middle;
            } else {
                high = middle;
            }
        }
        return low;
    }

    float probability(int index) {
        return below[index + 1] - below[index];
    }

    /** Where {@code random} lies within the share of the thing it chose, from 0 to 1: a new random number. */
    float within(int index, float random) {
        float share = probability(index);
        return share > 0.0f ? Math.min((random - below[index]) / share, 0.99999994f) : 0.5f;
    }
}
