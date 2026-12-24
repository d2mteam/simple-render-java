package com.simplerender.engine;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.awt.image.DirectColorModel;
import java.awt.image.Raster;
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
        // An image around the same numbers, because a copy of a large one takes much memory. It ignores the alpha byte.
        int[] masks = { 0xFF0000, 0xFF00, 0xFF };
        BufferedImage image = new BufferedImage(new DirectColorModel(24, masks[0], masks[1], masks[2]),
                Raster.createPackedRaster(new DataBufferInt(rgb, rgb.length), width, height, width, masks, null),
                false, null);
        if (!ImageIO.write(image, "png", file.toFile())) {
            throw new IOException("Could not write " + file);
        }
    }
}
