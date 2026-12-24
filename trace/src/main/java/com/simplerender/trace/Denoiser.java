package com.simplerender.trace;

import java.util.stream.IntStream;

/**
 * Smooths the noise that is left after the samples, with an edge-avoiding à-trous wavelet filter (Dammertz et al.,
 * 2010) guided as in SVGF (Schied et al., 2017). It averages a pixel with neighbours that show the same: a surface
 * that faces the same way at about the same distance. The light is divided by the colour of the surface first, so
 * that textures stay sharp, and pixels count as different when they differ more than their noise explains, so that
 * the edges of shadows and reflections stay.
 */
final class Denoiser {
    private static final float[] KERNEL = { 3.0f / 8, 1.0f / 4, 1.0f / 16 };
    private static final int PASSES = 5;
    /** Added to the colour of the surface before dividing by it. */
    private static final float DARKEST = 0.02f;
    /** How many times the noise two pixels may differ by. */
    private static final float TOLERANCE = 2.0f;

    private final Picture picture;
    private final float[] slope;
    // Every pass reads from two arrays and writes to two others; one pair are those of the picture.
    private final float[] otherLight;
    private final float[] otherVariance;

    Denoiser(Picture picture) {
        this.picture = picture;
        int size = picture.width * picture.height;
        slope = new float[size];
        otherLight = new float[size * 3];
        otherVariance = new float[size];
    }

    /** The smoothed colours. The numbers in the picture are not what they were afterwards, which saves memory. */
    float[] filter() {
        int width = picture.width;
        int height = picture.height;
        int size = width * height;
        float[] light = picture.color;
        float[] variance = picture.squares;
        float[] distance = picture.distance;
        IntStream.range(0, size).parallel().forEach(i -> {
            float brightness = 0.0f;
            float colorOfSurface = 0.0f;
            float[] weights = { 0.2126f, 0.7152f, 0.0722f };
            for (int c = 0; c < 3; c++) {
                float surface = picture.albedo[i * 3 + c] + DARKEST;
                brightness += weights[c] * light[i * 3 + c];
                colorOfSurface += weights[c] * surface;
                light[i * 3 + c] /= surface;
            }
            int n = picture.samples;
            float spread = Math.max(variance[i] / n - brightness * brightness, 0.0f);
            variance[i] = spread / (n - 1) / (colorOfSurface * colorOfSurface);
            distance[i] = picture.hits[i] > 0 ? distance[i] / picture.hits[i] : -1.0f;
        });
        // How fast the distance changes from pixel to pixel, on surfaces seen at a slant.
        IntStream.range(0, size).parallel().forEach(i -> {
            int x = i % width;
            int y = i / width;
            float across = Math.min(x > 0 ? Math.abs(distance[i] - distance[i - 1]) : Float.MAX_VALUE,
                    x + 1 < width ? Math.abs(distance[i] - distance[i + 1]) : Float.MAX_VALUE);
            float down = Math.min(y > 0 ? Math.abs(distance[i] - distance[i - width]) : Float.MAX_VALUE,
                    y + 1 < height ? Math.abs(distance[i] - distance[i + width]) : Float.MAX_VALUE);
            slope[i] = Math.max(across == Float.MAX_VALUE ? 0 : across, down == Float.MAX_VALUE ? 0 : down);
        });

        for (int pass = 0; pass < PASSES; pass++) {
            int step = 1 << pass;
            boolean back = pass % 2 == 1;
            IntStream.range(0, height).parallel().forEach(y -> {
                for (int x = 0; x < width; x++) {
                    pixel(x, y, step, back ? otherLight : light, back ? otherVariance : variance,
                            back ? light : otherLight, back ? variance : otherVariance);
                }
            });
        }
        float[] result = PASSES % 2 == 1 ? otherLight : light;
        IntStream.range(0, size * 3).parallel().forEach(i -> result[i] *= picture.albedo[i] + DARKEST);
        return result;
    }

    private void pixel(int x, int y, int step, float[] light, float[] variance, float[] to, float[] toVariance) {
        float[] distance = picture.distance;
        int width = picture.width;
        int p = y * width + x;
        float red = light[p * 3];
        float green = light[p * 3 + 1];
        float blue = light[p * 3 + 2];
        if (distance[p] < 0.0f) { // the environment has no noise worth mentioning
            to[p * 3] = red;
            to[p * 3 + 1] = green;
            to[p * 3 + 2] = blue;
            toVariance[p] = variance[p];
            return;
        }
        float brightness = 0.2126f * red + 0.7152f * green + 0.0722f * blue;
        float tolerance = TOLERANCE * (float) Math.sqrt(around(variance, width, picture.height, x, y)) + 1e-4f;
        float[] normal = picture.normal;
        float sum = 0.0f;
        float sumRed = 0.0f;
        float sumGreen = 0.0f;
        float sumBlue = 0.0f;
        float sumVariance = 0.0f;
        for (int dy = -2; dy <= 2; dy++) {
            int qy = y + dy * step;
            if (qy < 0 || qy >= picture.height) {
                continue;
            }
            for (int dx = -2; dx <= 2; dx++) {
                int qx = x + dx * step;
                if (qx < 0 || qx >= width) {
                    continue;
                }
                int q = qy * width + qx;
                if (distance[q] < 0.0f) {
                    continue;
                }
                float weight = KERNEL[Math.abs(dx)] * KERNEL[Math.abs(dy)];
                if (q != p) {
                    float facing = normal[p * 3] * normal[q * 3] + normal[p * 3 + 1] * normal[q * 3 + 1]
                            + normal[p * 3 + 2] * normal[q * 3 + 2];
                    if (facing <= 0.0f) {
                        continue;
                    }
                    float squared = facing * facing;
                    squared *= squared;
                    squared *= squared;
                    squared *= squared;
                    squared *= squared;
                    squared *= squared; // the 64th power
                    float other = 0.2126f * light[q * 3] + 0.7152f * light[q * 3 + 1] + 0.0722f * light[q * 3 + 2];
                    float apart = step * (float) Math.sqrt(dx * dx + dy * dy);
                    float depth = Math.abs(distance[p] - distance[q])
                            / (slope[p] * apart + 0.005f * distance[p] + 1e-6f);
                    float colors = 0.0f;
                    for (int c = 0; c < 3; c++) {
                        float difference = picture.albedo[p * 3 + c] - picture.albedo[q * 3 + c];
                        colors += difference * difference;
                    }
                    weight *= squared * (float) Math.exp(-depth - Math.abs(brightness - other) / tolerance
                            - colors * 10);
                }
                sum += weight;
                sumRed += weight * light[q * 3];
                sumGreen += weight * light[q * 3 + 1];
                sumBlue += weight * light[q * 3 + 2];
                sumVariance += weight * weight * variance[q];
            }
        }
        to[p * 3] = sumRed / sum;
        to[p * 3 + 1] = sumGreen / sum;
        to[p * 3 + 2] = sumBlue / sum;
        toVariance[p] = sumVariance / (sum * sum);
    }

    /** The variance of a pixel, smoothed over its neighbours: it is itself only an estimate. */
    private static float around(float[] variance, int width, int height, int x, int y) {
        float sum = 0.0f;
        for (int dy = -1; dy <= 1; dy++) {
            int row = Math.clamp(y + dy, 0, height - 1) * width;
            for (int dx = -1; dx <= 1; dx++) {
                sum += variance[row + Math.clamp(x + dx, 0, width - 1)] * (2 - Math.abs(dx)) * (2 - Math.abs(dy));
            }
        }
        return sum / 16;
    }
}
