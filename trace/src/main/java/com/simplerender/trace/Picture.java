package com.simplerender.trace;

import com.simplerender.asset.HdrImage;
import com.simplerender.math.Vector3f;

/** Adds up the samples of each pixel, with what the denoiser wants to know. Each pixel belongs to one thread. */
final class Picture {
    final int width;
    final int height;
    final float[] color;
    final float[] albedo;
    final float[] normal;
    final float[] distance; // sum over the samples that hit something
    final float[] squares;  // of the luminance of each sample
    final int[] hits;
    final int samples;      // of every pixel
    private final Denoiser denoiser;

    /** Takes all the memory that is needed until the end, so that a picture that is too large fails right away. */
    Picture(int width, int height, TraceSettings settings) {
        this.width = width;
        this.height = height;
        samples = settings.samples();
        int size = width * height;
        color = new float[size * 3];
        albedo = new float[size * 3];
        normal = new float[size * 3];
        distance = new float[size];
        squares = new float[size];
        hits = new int[size];
        denoiser = settings.denoise() && samples > 1 ? new Denoiser(this) : null;
    }

    void add(int pixel, PathSampler.Result result) {
        put(color, pixel, result.light);
        put(albedo, pixel, result.albedo);
        put(normal, pixel, result.normal);
        float brightness = Colors.luminance(result.light);
        squares[pixel] += brightness * brightness;
        if (result.distance >= 0.0f) {
            distance[pixel] += result.distance;
            hits[pixel]++;
        }
    }

    /** The average of the samples, denoised if wanted. Uses up what has been added. */
    HdrImage finish() {
        for (int i = 0; i < color.length; i++) {
            color[i] /= samples;
            albedo[i] /= samples;
            normal[i] /= samples;
        }
        return new HdrImage(width, height, denoiser != null ? denoiser.filter() : color);
    }

    private static void put(float[] sums, int pixel, Vector3f value) {
        sums[pixel * 3] += value.x();
        sums[pixel * 3 + 1] += value.y();
        sums[pixel * 3 + 2] += value.z();
    }
}
