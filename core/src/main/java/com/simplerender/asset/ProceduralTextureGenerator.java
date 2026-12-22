package com.simplerender.asset;

import com.simplerender.math.Vector3f;
import java.util.stream.IntStream;

/** Computes the pixels of a {@link ProceduralTexture}: its {@link ProceduralPattern} in colour, or as bumps. */
final class ProceduralTextureGenerator {
    /** Depth of the bumps, and width of their slopes, relative to one cell of the pattern. */
    private static final float BUMP_DEPTH = 0.1f;
    private static final Vector3f LUMINANCE = new Vector3f(0.2126f, 0.7152f, 0.0722f);

    private ProceduralTextureGenerator() {
    }

    static TextureData generateColors(ProceduralTexture settings, TextureColorSpace colorSpace) {
        int size = settings.resolution();
        ProceduralPattern pattern = ProceduralPattern.of(settings, 1.0f / size);
        byte[] rgba = new byte[size * size * 4];
        forEachPixel(size, (i, u, v) -> {
            float mix = pattern.mixAt(u, v);
            Vector3f color = settings.colorA().scale(pattern.shadeAt(u, v) * (1.0f - mix))
                    .add(settings.colorB().scale(mix));
            rgba[i * 4] = encode(color.x(), colorSpace);
            rgba[i * 4 + 1] = encode(color.y(), colorSpace);
            rgba[i * 4 + 2] = encode(color.z(), colorSpace);
            rgba[i * 4 + 3] = (byte) 255;
        });
        return new TextureData(size, size, rgba, colorSpace);
    }

    static TextureData generateNormals(ProceduralTexture settings) {
        int size = settings.resolution();
        boolean brick = settings.kind() == ProceduralTexture.Kind.BRICK;
        float heightA = brick ? 1.0f : settings.colorA().dot(LUMINANCE);
        float heightB = brick ? 0.0f : settings.colorB().dot(LUMINANCE);
        ProceduralPattern pattern =
                ProceduralPattern.of(settings, Math.max(BUMP_DEPTH / settings.scale(), 2.0f / size));
        float[] heights = new float[size * size];
        forEachPixel(size, (i, u, v) -> heights[i] = heightA + (heightB - heightA) * pattern.mixAt(u, v));
        return NormalMapGenerator.fromHeights(heights, size, size, BUMP_DEPTH * size / settings.scale());
    }

    private interface PixelTask {
        /** @param u position of the pixel's centre, 0 to 1 */
        void run(int index, float u, float v);
    }

    private static void forEachPixel(int size, PixelTask task) {
        IntStream.range(0, size).parallel().forEach(y -> {
            for (int x = 0; x < size; x++) {
                task.run(y * size + x, (x + 0.5f) / size, (y + 0.5f) / size);
            }
        });
    }

    private static byte encode(float linear, TextureColorSpace colorSpace) {
        double value = Math.clamp(linear, 0.0f, 1.0f);
        if (colorSpace == TextureColorSpace.SRGB) {
            value = value <= 0.0031308 ? value * 12.92 : 1.055 * Math.pow(value, 1.0 / 2.4) - 0.055;
        }
        return (byte) Math.round(value * 255.0);
    }
}
