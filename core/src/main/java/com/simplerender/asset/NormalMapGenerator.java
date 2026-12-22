package com.simplerender.asset;

import java.util.stream.IntStream;

/**
 * Turns height images (bright = high) into tangent-space normal maps, OpenGL convention: red
 * points to the right side of the image and green to its top.
 */
public final class NormalMapGenerator {
    private NormalMapGenerator() {
    }

    /**
     * @param heights one height per pixel, 0 to 1, starting with the top row. Opposite edges of the
     *                image are treated as neighbours, so a tileable image gives a tileable normal map.
     * @param depth   distance between height 0 and height 1, in pixels
     */
    public static TextureData fromHeights(float[] heights, int width, int height, float depth) {
        byte[] rgba = new byte[width * height * 4];
        IntStream.range(0, height).parallel().forEach(y -> {
            int row = y * width;
            int rowAbove = (y + height - 1) % height * width;
            int rowBelow = (y + 1) % height * width;
            for (int x = 0; x < width; x++) {
                float left = heights[row + (x + width - 1) % width];
                float right = heights[row + (x + 1) % width];
                float normalX = (left - right) * 0.5f * depth;
                float normalY = (heights[rowBelow + x] - heights[rowAbove + x]) * 0.5f * depth;
                float inverseLength = 1.0f / (float) Math.sqrt(normalX * normalX + normalY * normalY + 1.0f);
                int i = (row + x) * 4;
                rgba[i] = encode(normalX * inverseLength);
                rgba[i + 1] = encode(normalY * inverseLength);
                rgba[i + 2] = encode(inverseLength);
                rgba[i + 3] = (byte) 255;
            }
        });
        return new TextureData(width, height, rgba, TextureColorSpace.LINEAR);
    }

    private static byte encode(float component) {
        return (byte) Math.round((component * 0.5f + 0.5f) * 255.0f);
    }
}
