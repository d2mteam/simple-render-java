package com.simplerender.engine;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/**
 * A finished picture from {@link Engine#capture}.
 *
 * @param rgb one {@code 0xRRGGBB} value per pixel, top row first
 */
public record CapturedImage(int width, int height, int[] rgb) {

    /** Copies a frame as the renderer delivers it: BGRA bytes, bottom row first. */
    static CapturedImage copyOf(ByteBuffer bgraPixels, int width, int height) {
        int[] rgb = new int[width * height];
        var pixels = bgraPixels.duplicate().order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();
        for (int row = 0; row < height; row++) {
            pixels.get((height - 1 - row) * width, rgb, row * width, width);
        }
        return new CapturedImage(width, height, rgb);
    }

    /** Writes a PNG file. Slow for large pictures, so don't call it on the render or UI thread. */
    public void savePng(Path file) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB); // drops the alpha byte
        image.setRGB(0, 0, width, height, rgb, 0, width);
        if (!ImageIO.write(image, "png", file.toFile())) {
            throw new IOException("Could not write " + file);
        }
    }
}
